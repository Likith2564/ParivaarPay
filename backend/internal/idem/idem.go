// Package idem implements the generic Idempotency-Key store (D-5).
//
// Usage: handler computes a hash of the canonical request body, then calls Do.
// Do runs fn inside a transaction that also records the response. Replays with
// the same key+hash return the stored response; different hash returns
// IDEMPOTENCY_KEY_REUSED. fn must not commit/rollback the tx itself.
package idem

import (
	"bytes"
	"context"
	"crypto/sha256"
	"database/sql"
	"encoding/json"
	"errors"
	"time"

	"github.com/jackc/pgx/v5"
	"github.com/jackc/pgx/v5/pgxpool"

	"parivaarpay/internal/apperr"
	"parivaarpay/internal/platform/clock"
	"parivaarpay/internal/platform/ids"
)

const TTL = 24 * time.Hour

type Result struct {
	Status int
	Body   json.RawMessage
	Replay bool
}

func HashBody(body []byte) []byte {
	h := sha256.Sum256(body)
	return h[:]
}

// Do executes fn idempotently under (actorKey, endpoint, key).
func Do(
	ctx context.Context,
	pool *pgxpool.Pool,
	clk clock.Clock,
	actorKey, endpoint, key string,
	requestHash []byte,
	fn func(tx pgx.Tx) (status int, body any, err error),
) (Result, error) {
	if key == "" {
		return Result{}, apperr.BadRequest("IDEMPOTENCY_KEY_REQUIRED", "Idempotency-Key header is required")
	}
	if len(key) > 128 {
		return Result{}, apperr.BadRequest("VALIDATION_FAILED", "Idempotency-Key too long")
	}
	now := clk.Now()

	tx, err := pool.Begin(ctx)
	if err != nil {
		return Result{}, err
	}
	defer tx.Rollback(ctx) //nolint:errcheck // rollback after commit is a no-op

	id := ids.New()
	var insertedID string
	err = tx.QueryRow(ctx, `
		INSERT INTO idempotency_keys (id, actor_key, endpoint, key, request_hash, expires_at)
		VALUES ($1, $2, $3, $4, $5, $6)
		ON CONFLICT (actor_key, endpoint, key) DO NOTHING
		RETURNING id::text`,
		id, actorKey, endpoint, key, requestHash, now.Add(TTL),
	).Scan(&insertedID)

	if errors.Is(err, pgx.ErrNoRows) {
		// Key already exists (committed). Roll back our empty tx and replay.
		tx.Rollback(ctx) //nolint:errcheck
		return replay(ctx, pool, actorKey, endpoint, key, requestHash)
	}
	if err != nil {
		return Result{}, err
	}

	status, body, err := fn(tx)
	if err != nil {
		return Result{}, err
	}
	raw, err := json.Marshal(body)
	if err != nil {
		return Result{}, err
	}
	if _, err := tx.Exec(ctx, `
		UPDATE idempotency_keys SET status_code = $1, response_body = $2 WHERE id = $3`,
		status, raw, id,
	); err != nil {
		return Result{}, err
	}
	if err := tx.Commit(ctx); err != nil {
		return Result{}, err
	}
	return Result{Status: status, Body: raw}, nil
}

func replay(ctx context.Context, pool *pgxpool.Pool, actorKey, endpoint, key string, requestHash []byte) (Result, error) {
	var storedHash []byte
	var status sql.NullInt64
	var body []byte
	err := pool.QueryRow(ctx, `
		SELECT request_hash, status_code, response_body
		FROM idempotency_keys
		WHERE actor_key = $1 AND endpoint = $2 AND key = $3`,
		actorKey, endpoint, key,
	).Scan(&storedHash, &status, &body)
	if errors.Is(err, pgx.ErrNoRows) {
		return Result{}, apperr.Conflict("IDEMPOTENCY_IN_PROGRESS", "Request with this idempotency key is in progress; retry shortly")
	}
	if err != nil {
		return Result{}, err
	}
	if !bytes.Equal(storedHash, requestHash) {
		return Result{}, apperr.Conflict("IDEMPOTENCY_KEY_REUSED", "Idempotency-Key was already used with a different request body")
	}
	if !status.Valid || len(body) == 0 {
		return Result{}, apperr.Conflict("IDEMPOTENCY_IN_PROGRESS", "Request with this idempotency key is in progress; retry shortly")
	}
	return Result{Status: int(status.Int64), Body: body, Replay: true}, nil
}
