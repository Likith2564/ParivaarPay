// Package outbox delivers events_outbox rows to the WebSocket hub and the
// push sender (docs/BACKEND.md §4, §7; PRODUCT §9.6). Outbox rows are written
// in the same transaction as the mutation, giving at-least-once delivery after
// commit; clients are idempotent via version.
package outbox

import (
	"context"
	"encoding/json"
	"log/slog"
	"strconv"
	"time"

	"github.com/google/uuid"
	"github.com/jackc/pgx/v5/pgxpool"

	"parivaarpay/internal/platform/clock"
	"parivaarpay/internal/push"
	"parivaarpay/internal/realtime"
)

type Dispatcher struct {
	Pool   *pgxpool.Pool
	Clock  clock.Clock
	Hub    *realtime.Hub
	Push   push.Sender
	Logger *slog.Logger
	Poll   time.Duration
	// OnDelivered is called after a committed batch with the row count (metrics).
	OnDelivered func(int)
}

// Run polls the outbox until ctx is canceled (default every 250 ms, §7).
func (d *Dispatcher) Run(ctx context.Context) {
	interval := d.Poll
	if interval <= 0 {
		interval = 250 * time.Millisecond
	}
	t := time.NewTicker(interval)
	defer t.Stop()
	for {
		select {
		case <-ctx.Done():
			return
		case <-t.C:
			if _, err := d.DispatchOnce(ctx); err != nil && ctx.Err() == nil && d.Logger != nil {
				d.Logger.Error("outbox_dispatch_failed", "error_type", typeName(err))
			}
		}
	}
}

type outboxRow struct {
	id        int64
	familyID  uuid.UUID
	eventType string
	entityID  *uuid.UUID
	version   int
	payload   []byte
}

// DispatchOnce delivers one batch of undelivered outbox rows in id order.
// A transaction-scoped advisory lock prevents two API instances from
// dispatching the same rows concurrently; rows are locked with SKIP LOCKED.
// Rows are marked delivered only after publish, giving at-least-once delivery
// after commit (clients are idempotent via version).
func (d *Dispatcher) DispatchOnce(ctx context.Context) (int, error) {
	tx, err := d.Pool.Begin(ctx)
	if err != nil {
		return 0, err
	}
	defer tx.Rollback(ctx) //nolint:errcheck
	var locked bool
	if err := tx.QueryRow(ctx, `SELECT pg_try_advisory_xact_lock(hashtext('job:outbox-dispatch'))`).Scan(&locked); err != nil {
		return 0, err
	}
	if !locked {
		return 0, nil
	}
	rows, err := tx.Query(ctx, `
		SELECT id, family_id, event_type, entity_id, version, payload
		FROM events_outbox
		WHERE delivered_at IS NULL
		ORDER BY id ASC LIMIT 200
		FOR UPDATE SKIP LOCKED`)
	if err != nil {
		return 0, err
	}
	var batch []outboxRow
	for rows.Next() {
		var r outboxRow
		if err := rows.Scan(&r.id, &r.familyID, &r.eventType, &r.entityID, &r.version, &r.payload); err != nil {
			rows.Close()
			return 0, err
		}
		batch = append(batch, r)
	}
	rows.Close()
	if err := rows.Err(); err != nil {
		return 0, err
	}

	delivered := 0
	for _, r := range batch {
		data := json.RawMessage(r.payload)
		if len(data) == 0 {
			data = json.RawMessage(`{}`)
		}
		ev := realtime.Event{
			Type:     r.eventType,
			FamilyID: r.familyID,
			EntityID: r.entityID,
			Version:  r.version,
			Data:     data,
		}
		if d.Hub != nil {
			d.Hub.Publish(r.familyID, ev)
		}
		if err := d.sendPush(ctx, r, ev); err != nil && d.Logger != nil {
			d.Logger.Error("push_send_failed", "event_type", r.eventType, "error_type", typeName(err))
		}
		now := d.Clock.Now()
		if _, err := tx.Exec(ctx, `UPDATE events_outbox SET delivered_at = $1 WHERE id = $2`, now, r.id); err != nil {
			return delivered, err
		}
		delivered++
	}
	if err := tx.Commit(ctx); err != nil {
		return delivered, err
	}
	if delivered > 0 && d.OnDelivered != nil {
		d.OnDelivered(delivered)
	}
	return delivered, nil
}

func (d *Dispatcher) sendPush(ctx context.Context, r outboxRow, ev realtime.Event) error {
	if d.Push == nil {
		return nil
	}
	var targetAll bool
	roles := []string{"APPROVER", "ADMIN"}
	high := false
	switch r.eventType {
	case "request.created":
		high = true
	case "request.updated":
		targetAll = true
		high = pushHighForRequestUpdate(r.payload)
	case "safety.alert", "fraud.reported":
		high = true
	case "member.changed", "rules.changed":
		targetAll = true
	default:
		return nil
	}
	var tokens []string
	var err error
	if targetAll {
		tokens, err = d.familyTokens(ctx, r.familyID, nil)
	} else {
		tokens, err = d.familyTokens(ctx, r.familyID, roles)
	}
	if err != nil || len(tokens) == 0 {
		return err
	}
	data := map[string]string{
		"type":     r.eventType,
		"familyId": r.familyID.String(),
		"version":  strconv.Itoa(r.version),
	}
	if r.entityID != nil {
		data["entityId"] = r.entityID.String()
	}
	return d.Push.Send(ctx, push.Message{Tokens: tokens, Data: data, HighPriority: high})
}

func pushHighForRequestUpdate(payload []byte) bool {
	var d struct {
		Status string `json:"status"`
	}
	if json.Unmarshal(payload, &d) != nil {
		return false
	}
	switch d.Status {
	case "PAID", "FAILED", "UNCONFIRMED", "DECLINED", "EXPIRED":
		return true
	}
	return false
}

func (d *Dispatcher) familyTokens(ctx context.Context, familyID uuid.UUID, roles []string) ([]string, error) {
	var rows pgxRows
	var err error
	if roles == nil {
		rows, err = d.Pool.Query(ctx, `
			SELECT d.push_token FROM devices d
			JOIN members m ON m.device_id = d.id
			WHERE m.family_id = $1 AND m.status = 'ACTIVE'
			  AND d.revoked_at IS NULL AND d.push_token IS NOT NULL AND d.push_token <> ''`, familyID)
	} else {
		rows, err = d.Pool.Query(ctx, `
			SELECT d.push_token FROM devices d
			JOIN members m ON m.device_id = d.id
			WHERE m.family_id = $1 AND m.status = 'ACTIVE' AND m.role::text = ANY($2)
			  AND d.revoked_at IS NULL AND d.push_token IS NOT NULL AND d.push_token <> ''`, familyID, roles)
	}
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	var tokens []string
	for rows.Next() {
		var t string
		if err := rows.Scan(&t); err != nil {
			return nil, err
		}
		tokens = append(tokens, t)
	}
	return tokens, rows.Err()
}

type pgxRows interface {
	Next() bool
	Scan(dest ...any) error
	Close()
	Err() error
}

func typeName(err error) string {
	if err == nil {
		return ""
	}
	return "error"
}

// Cleanup removes expired idempotency keys and expired one-time WS tickets
// (docs/BACKEND.md §10). Also clears raw UPI responses older than 30 days and
// requests/safety events older than 180 days per retention (PRODUCT §12.5).
func (d *Dispatcher) Cleanup(ctx context.Context) error {
	now := d.Clock.Now()
	stmts := []struct {
		q    string
		args []any
	}{
		{`DELETE FROM idempotency_keys WHERE expires_at < $1`, []any{now}},
		{`DELETE FROM ws_tickets WHERE expires_at < $1`, []any{now}},
		{`DELETE FROM auth_challenges WHERE expires_at < $1`, []any{now}},
		{`UPDATE payment_requests SET upi_raw_response = NULL WHERE upi_raw_response IS NOT NULL AND created_at < $1`, []any{now.Add(-30 * 24 * time.Hour)}},
		{`DELETE FROM payment_requests WHERE created_at < $1`, []any{now.Add(-180 * 24 * time.Hour)}},
		{`DELETE FROM safety_events WHERE created_at < $1`, []any{now.Add(-180 * 24 * time.Hour)}},
		{`DELETE FROM audit_log WHERE created_at < $1`, []any{now.Add(-365 * 24 * time.Hour)}},
	}
	for _, s := range stmts {
		if _, err := d.Pool.Exec(ctx, s.q, s.args...); err != nil {
			return err
		}
	}
	return nil
}
