// Package jobs runs the in-process scheduled jobs (docs/BACKEND.md §10).
// Each job first takes a Postgres session advisory lock on a dedicated pooled
// connection, so a second API instance never runs the same job concurrently.
package jobs

import (
	"context"
	"fmt"
	"log/slog"
	"time"

	"github.com/jackc/pgx/v5/pgxpool"
)

type Job struct {
	name string
	run  func(ctx context.Context) error
}

type Scheduler struct {
	pool     *pgxpool.Pool
	log      *slog.Logger
	interval time.Duration
	jobs     []Job
}

func New(pool *pgxpool.Pool, log *slog.Logger, interval time.Duration) *Scheduler {
	if interval <= 0 {
		interval = 15 * time.Second
	}
	if log == nil {
		log = slog.Default()
	}
	return &Scheduler{pool: pool, log: log, interval: interval}
}

func (s *Scheduler) Add(name string, run func(ctx context.Context) error) {
	s.jobs = append(s.jobs, Job{name: name, run: run})
}

// Run ticks until ctx is canceled.
func (s *Scheduler) Run(ctx context.Context) {
	t := time.NewTicker(s.interval)
	defer t.Stop()
	for {
		select {
		case <-ctx.Done():
			return
		case <-t.C:
			s.RunOnce(ctx)
		}
	}
}

// RunOnce executes every job once; exported for tests.
func (s *Scheduler) RunOnce(ctx context.Context) {
	for _, j := range s.jobs {
		if ctx.Err() != nil {
			return
		}
		s.runJob(ctx, j)
	}
}

func (s *Scheduler) runJob(ctx context.Context, j Job) {
	conn, err := s.pool.Acquire(ctx)
	if err != nil {
		if ctx.Err() == nil {
			s.log.Error("job_acquire_failed", "job", j.name, "error_type", fmt.Sprintf("%T", err))
		}
		return
	}
	defer conn.Release()

	lockKey := "job:" + j.name
	var got bool
	if err := conn.QueryRow(ctx, `SELECT pg_try_advisory_lock(hashtext($1))`, lockKey).Scan(&got); err != nil {
		if ctx.Err() == nil {
			s.log.Error("job_lock_failed", "job", j.name, "error_type", fmt.Sprintf("%T", err))
		}
		return
	}
	if !got {
		return // another instance is running this job
	}
	defer func() {
		unlockCtx, cancel := context.WithTimeout(context.Background(), 5*time.Second)
		defer cancel()
		if _, err := conn.Exec(unlockCtx, `SELECT pg_advisory_unlock(hashtext($1))`, lockKey); err != nil {
			// Connection release resets session state; log type only.
			s.log.Error("job_unlock_failed", "job", j.name, "error_type", fmt.Sprintf("%T", err))
		}
	}()

	if err := j.run(ctx); err != nil && ctx.Err() == nil {
		s.log.Error("job_failed", "job", j.name, "error_type", fmt.Sprintf("%T", err))
	}
}
