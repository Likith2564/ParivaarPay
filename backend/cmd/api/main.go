// Command api is the ParivaarPay backend server.
package main

import (
	"context"
	"errors"
	"fmt"
	"log/slog"
	"net"
	"net/http"
	"os"
	"os/signal"
	"syscall"
	"time"

	"parivaarpay/internal/auth"
	"parivaarpay/internal/family"
	"parivaarpay/internal/httpapi"
	"parivaarpay/internal/jobs"
	"parivaarpay/internal/metrics"
	"parivaarpay/internal/outbox"
	"parivaarpay/internal/platform/clock"
	"parivaarpay/internal/platform/config"
	"parivaarpay/internal/platform/db"
	"parivaarpay/internal/push"
	"parivaarpay/internal/realtime"
	"parivaarpay/internal/request"
)

func main() {
	if err := run(); err != nil {
		slog.Error("fatal", "error", err)
		os.Exit(1)
	}
}

func run() error {
	cfg, err := config.Load()
	if err != nil {
		return err
	}
	log := newLogger(cfg.LogLevel)
	slog.SetDefault(log)

	ctx, stop := signal.NotifyContext(context.Background(), os.Interrupt, syscall.SIGTERM)
	defer stop()

	pool, err := db.Open(ctx, cfg.DatabaseURL)
	if err != nil {
		return err
	}
	defer pool.Close()

	tokens, err := auth.NewTokenService(cfg.JWTSeed)
	if err != nil {
		return err
	}

	clk := clock.System{}
	famSvc := &family.Service{Pool: pool, Clock: clk, Tokens: tokens, BaseURL: cfg.PublicBaseURL}
	reqSvc := &request.Service{Pool: pool, Clock: clk}
	hub := realtime.NewHub()
	reg := metrics.New()
	reg.SetGauge("parivaarpay_ws_connections", hub.Count)
	var pusher push.Sender
	if len(cfg.FCMCredentials) > 0 {
		fcm, err := push.NewFCMSender(cfg.FCMCredentials, push.FCMOptions{})
		if err != nil {
			return err
		}
		pusher = fcm
		log.Info("push_sender_configured", "provider", "fcm_http_v1")
	} else {
		pusher = push.NewStub() // no FCM credentials: local/stub mode (never logged as sent externally)
		log.Warn("push_sender_stub", "reason", "FCM_SERVICE_ACCOUNT_JSON/FILE not set")
	}
	dispatcher := &outbox.Dispatcher{
		Pool: pool, Clock: clk, Hub: hub, Push: pusher, Logger: log,
		OnDelivered:  reg.AddOutboxDelivered,
		OnPushSent:   reg.AddPushSent,
		OnPushFailed: reg.AddPushFailed,
	}

	// Realtime outbox dispatcher polls every 250 ms (BACKEND §7).
	go dispatcher.Run(ctx)

	// Scheduled jobs: admin transfer/recovery cool-down (D-11, D-16), request
	// expiry/locks/unconfirmed (D-7), cleanup/retention (BACKEND §10). Each job
	// holds a Postgres advisory lock so only one instance runs it.
	sched := jobs.New(pool, log, 15*time.Second)
	sched.Add("admin-transfers", func(ctx context.Context) error {
		_, err := famSvc.ApplyDueAdminTransfers(ctx, 100)
		return err
	})
	sched.Add("recovery-requests", func(ctx context.Context) error {
		_, err := famSvc.ApplyDueRecoveries(ctx, 100)
		return err
	})
	sched.Add("request-expiry", func(ctx context.Context) error {
		_, err := reqSvc.ExpirePending(ctx, 200)
		return err
	})
	sched.Add("request-lock-expiry", func(ctx context.Context) error {
		_, err := reqSvc.ExpireLocks(ctx, 200)
		return err
	})
	sched.Add("request-unconfirmed-expiry", func(ctx context.Context) error {
		_, err := reqSvc.ExpireUnconfirmed(ctx, 200)
		return err
	})
	sched.Add("outbox-dispatch", func(ctx context.Context) error {
		_, err := dispatcher.DispatchOnce(ctx)
		return err
	})
	sched.Add("cleanup", func(ctx context.Context) error {
		return dispatcher.Cleanup(ctx)
	})
	go sched.Run(ctx)

	srv := &http.Server{
		Addr: cfg.HTTPAddr,
		Handler: httpapi.NewRouter(httpapi.Deps{
			Pool:           pool,
			Logger:         log,
			Clock:          clk,
			Tokens:         tokens,
			BaseURL:        cfg.PublicBaseURL,
			TrustedProxies: cfg.TrustedProxies,
			Hub:            hub,
			Push:           pusher,
			Outbox:         dispatcher,
			Metrics:        reg,
			MetricsToken:   cfg.MetricsToken,

			AndroidPackageName: cfg.AndroidPackageName,
			AndroidCertSHA256:  cfg.AndroidCertSHA256,
		}),
		ReadHeaderTimeout: 5 * time.Second,
		// Read/WriteTimeout are 0 so long-lived WebSocket connections are not
		// killed by server-level deadlines; API handlers use context timeouts.
		IdleTimeout: 60 * time.Second,
	}

	// Optional separate listener for /metrics (BACKEND §10: bearer token on
	// the main listener via METRICS_TOKEN, or bind /metrics separately via
	// METRICS_ADDR).
	var metricsSrv *http.Server
	if cfg.MetricsAddr != "" {
		ln, err := net.Listen("tcp", cfg.MetricsAddr)
		if err != nil {
			return err
		}
		metricsSrv = &http.Server{
			Handler:           httpapi.NewMetricsHandler(reg, cfg.MetricsToken),
			ReadHeaderTimeout: 5 * time.Second,
		}
		go func() {
			log.Info("metrics_started", "addr", cfg.MetricsAddr)
			if err := metricsSrv.Serve(ln); err != nil && !errors.Is(err, http.ErrServerClosed) {
				log.Error("metrics_server_failed", "error_type", fmt.Sprintf("%T", err))
			}
		}()
	}

	errCh := make(chan error, 1)
	go func() {
		log.Info("server_started", "addr", cfg.HTTPAddr)
		if err := srv.ListenAndServe(); err != nil && !errors.Is(err, http.ErrServerClosed) {
			errCh <- err
		}
		close(errCh)
	}()

	select {
	case err := <-errCh:
		return err
	case <-ctx.Done():
	}

	log.Info("server_stopping")
	shutdownCtx, cancel := context.WithTimeout(context.Background(), 10*time.Second)
	defer cancel()
	// Stop new work, close every WebSocket, then wait for in-flight requests
	// and WS pump goroutines to drain within the 10 s budget (BACKEND §10).
	hub.CloseAll()
	var shutdownErr error
	if metricsSrv != nil {
		if err := metricsSrv.Shutdown(shutdownCtx); err != nil && !errors.Is(err, http.ErrServerClosed) {
			shutdownErr = err
		}
	}
	if err := srv.Shutdown(shutdownCtx); err != nil && !errors.Is(err, http.ErrServerClosed) && shutdownErr == nil {
		shutdownErr = err
	}
	for hub.ActiveCount() > 0 && shutdownCtx.Err() == nil {
		time.Sleep(10 * time.Millisecond)
	}
	if n := hub.ActiveCount(); n > 0 {
		log.Warn("ws_drain_incomplete", "active", n)
	}
	return shutdownErr
}

func newLogger(level string) *slog.Logger {
	var l slog.Level
	switch level {
	case "debug":
		l = slog.LevelDebug
	case "warn":
		l = slog.LevelWarn
	case "error":
		l = slog.LevelError
	default:
		l = slog.LevelInfo
	}
	return slog.New(slog.NewJSONHandler(os.Stdout, &slog.HandlerOptions{
		Level: l,
		ReplaceAttr: func(_ []string, a slog.Attr) slog.Attr {
			if a.Key == slog.TimeKey {
				return slog.Time(slog.TimeKey, a.Value.Time().UTC())
			}
			return a
		},
	}))
}
