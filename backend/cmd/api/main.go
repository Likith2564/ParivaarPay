// Command api is the ParivaarPay backend server.
package main

import (
	"context"
	"errors"
	"log/slog"
	"net/http"
	"os"
	"os/signal"
	"syscall"
	"time"

	"parivaarpay/internal/auth"
	"parivaarpay/internal/family"
	"parivaarpay/internal/httpapi"
	"parivaarpay/internal/jobs"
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
	pusher := push.NewStub() // M1b FCM sender stub; swap for real FCM HTTP v1 sender
	dispatcher := &outbox.Dispatcher{Pool: pool, Clock: clk, Hub: hub, Push: pusher, Logger: log}

	// Realtime outbox dispatcher polls every 250 ms (BACKEND §7).
	go dispatcher.Run(ctx)
	go func() {
		<-ctx.Done()
		hub.CloseAll()
	}()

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
		}),
		ReadHeaderTimeout: 5 * time.Second,
		// Read/WriteTimeout are 0 so long-lived WebSocket connections are not
		// killed by server-level deadlines; API handlers use context timeouts.
		IdleTimeout: 60 * time.Second,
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
	return srv.Shutdown(shutdownCtx)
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
