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
	"parivaarpay/internal/platform/clock"
	"parivaarpay/internal/platform/config"
	"parivaarpay/internal/platform/db"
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

	// Scheduled jobs: admin transfer and recovery cool-down (D-11, D-16).
	// Each job holds a Postgres advisory lock so only one instance runs it.
	sched := jobs.New(pool, log, 15*time.Second)
	sched.Add("admin-transfers", func(ctx context.Context) error {
		_, err := famSvc.ApplyDueAdminTransfers(ctx, 100)
		return err
	})
	sched.Add("recovery-requests", func(ctx context.Context) error {
		_, err := famSvc.ApplyDueRecoveries(ctx, 100)
		return err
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
		}),
		ReadHeaderTimeout: 5 * time.Second,
		ReadTimeout:       15 * time.Second,
		WriteTimeout:      30 * time.Second,
		IdleTimeout:       60 * time.Second,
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
