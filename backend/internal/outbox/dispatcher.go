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
	// OnPushSent/OnPushFailed feed push metrics (never labels/tokens).
	OnPushSent   func(int)
	OnPushFailed func(int)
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
		res, err := d.sendPush(ctx, r, ev)
		if len(res.InvalidTokens) > 0 {
			if clearErr := d.clearInvalidTokens(ctx, res.InvalidTokens); clearErr != nil && d.Logger != nil {
				d.Logger.Error("push_token_cleanup_failed", "error_type", typeName(clearErr))
			}
		}
		if res.Delivered > 0 && d.OnPushSent != nil {
			d.OnPushSent(res.Delivered)
		}
		if res.Failed > 0 && d.OnPushFailed != nil {
			d.OnPushFailed(res.Failed)
		}
		if err != nil && d.Logger != nil {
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

func (d *Dispatcher) sendPush(ctx context.Context, r outboxRow, ev realtime.Event) (push.Result, error) {
	if d.Push == nil {
		return push.Result{}, nil
	}
	var res push.Result
	// Notification matrix: PRODUCT §13, high-priority set §9.5.
	switch r.eventType {
	case "request.created":
		// Approvers (and admins who can approve): high priority.
		tokens, err := d.familyTokens(ctx, r.familyID, []string{"APPROVER", "ADMIN"}, nil)
		if err != nil {
			return res, err
		}
		if len(tokens) == 0 {
			return res, nil
		}
		return d.pushEvent(ctx, r, ev, tokens, true)

	case "request.updated":
		var payload struct {
			Status      string `json:"status"`
			RequesterID string `json:"requesterId"`
		}
		if json.Unmarshal(r.payload, &payload) != nil {
			return res, nil
		}
		switch payload.Status {
		case "PAID", "FAILED", "DECLINED", "EXPIRED":
			// Parent: high-priority result; approvers: low-priority WS mirror
			// (PRODUCT §13).
			requesterID, err := d.requesterID(ctx, r.entityID, payload.RequesterID)
			if err != nil {
				return res, err
			}
			var parentTokens []string
			if requesterID != nil {
				parentTokens, err = d.familyTokens(ctx, r.familyID, nil, requesterID)
				if err != nil {
					return res, err
				}
			}
			if len(parentTokens) > 0 {
				part, pErr := d.pushEvent(ctx, r, ev, parentTokens, true)
				mergePush(&res, part)
				if pErr != nil {
					return res, pErr
				}
			}
			approverTokens, err := d.familyTokens(ctx, r.familyID, []string{"APPROVER", "ADMIN"}, nil)
			if err != nil {
				return res, err
			}
			if len(approverTokens) > 0 {
				part, pErr := d.pushEvent(ctx, r, ev, approverTokens, false)
				mergePush(&res, part)
				if pErr != nil {
					return res, pErr
				}
			}
			return res, nil
		case "UNCONFIRMED":
			// Approvers must answer "Did the payment go through?" (BACKEND §4,
			// D-7). Parent gets the WebSocket status update only.
			tokens, err := d.familyTokens(ctx, r.familyID, []string{"APPROVER", "ADMIN"}, nil)
			if err != nil || len(tokens) == 0 {
				return res, err
			}
			return d.pushEvent(ctx, r, ev, tokens, true)
		default:
			// Claim/lock/release/launch/cancel/cosign transitions stay WebSocket-only.
			return res, nil
		}

	case "safety.alert":
		tokens, err := d.familyTokens(ctx, r.familyID, []string{"APPROVER", "ADMIN"}, nil)
		if err != nil || len(tokens) == 0 {
			return res, err
		}
		return d.pushEvent(ctx, r, ev, tokens, true)

	case "fraud.reported":
		tokens, err := d.familyTokens(ctx, r.familyID, []string{"APPROVER", "ADMIN"}, nil)
		if err != nil || len(tokens) == 0 {
			return res, err
		}
		return d.pushEvent(ctx, r, ev, tokens, false)

	case "member.changed":
		var payload struct {
			Pending bool `json:"pending"`
		}
		_ = json.Unmarshal(r.payload, &payload)
		if payload.Pending {
			// Member awaiting confirmation: admin only.
			tokens, err := d.familyTokens(ctx, r.familyID, []string{"ADMIN"}, nil)
			if err != nil || len(tokens) == 0 {
				return res, err
			}
			return d.pushEvent(ctx, r, ev, tokens, false)
		}
		tokens, err := d.familyTokens(ctx, r.familyID, nil, nil)
		if err != nil || len(tokens) == 0 {
			return res, err
		}
		return d.pushEvent(ctx, r, ev, tokens, false)

	case "rules.changed":
		tokens, err := d.familyTokens(ctx, r.familyID, nil, nil)
		if err != nil || len(tokens) == 0 {
			return res, err
		}
		return d.pushEvent(ctx, r, ev, tokens, false)

	default:
		return res, nil
	}
}

func mergePush(dst *push.Result, src push.Result) {
	dst.Delivered += src.Delivered
	dst.Failed += src.Failed
	dst.InvalidTokens = append(dst.InvalidTokens, src.InvalidTokens...)
}

func (d *Dispatcher) pushEvent(ctx context.Context, r outboxRow, ev realtime.Event, tokens []string, high bool) (push.Result, error) {
	data := map[string]string{
		"type":     r.eventType,
		"familyId": r.familyID.String(),
		"version":  strconv.Itoa(r.version),
		"priority": "normal",
	}
	if high {
		data["priority"] = "high"
	}
	if r.entityID != nil {
		data["entityId"] = r.entityID.String()
	}
	if len(ev.Data) > 0 {
		// Carry selected fields (no VPAs/amounts) so the client can localize a
		// notification without an immediate network round-trip.
		var payload map[string]any
		if json.Unmarshal(ev.Data, &payload) == nil {
			if status, ok := payload["status"].(string); ok && status != "" {
				data["status"] = status
			}
			if level, ok := payload["riskLevel"].(string); ok && level != "" {
				data["riskLevel"] = level
			}
		}
	}
	return d.Push.Send(ctx, push.Message{Tokens: tokens, Data: data, HighPriority: high})
}

func (d *Dispatcher) requesterID(ctx context.Context, entityID *uuid.UUID, fromPayload string) (*uuid.UUID, error) {
	if fromPayload != "" {
		if id, err := uuid.Parse(fromPayload); err == nil {
			return &id, nil
		}
	}
	if entityID == nil {
		return nil, nil
	}
	var id uuid.UUID
	err := d.Pool.QueryRow(ctx, `SELECT requester_id FROM payment_requests WHERE id = $1`, *entityID).Scan(&id)
	if err != nil {
		return nil, nil
	}
	return &id, nil
}

func (d *Dispatcher) clearInvalidTokens(ctx context.Context, tokens []string) error {
	_, err := d.Pool.Exec(ctx, `UPDATE devices SET push_token = NULL WHERE push_token = ANY($1)`, tokens)
	return err
}

func (d *Dispatcher) familyTokens(ctx context.Context, familyID uuid.UUID, roles []string, memberID *uuid.UUID) ([]string, error) {
	var rows pgxRows
	var err error
	switch {
	case memberID != nil:
		rows, err = d.Pool.Query(ctx, `
			SELECT d.push_token FROM devices d
			JOIN members m ON m.device_id = d.id
			WHERE m.family_id = $1 AND m.id = $2 AND m.status = 'ACTIVE'
			  AND d.revoked_at IS NULL AND d.push_token IS NOT NULL AND d.push_token <> ''`, familyID, *memberID)
	case roles != nil:
		rows, err = d.Pool.Query(ctx, `
			SELECT d.push_token FROM devices d
			JOIN members m ON m.device_id = d.id
			WHERE m.family_id = $1 AND m.status = 'ACTIVE' AND m.role::text = ANY($2)
			  AND d.revoked_at IS NULL AND d.push_token IS NOT NULL AND d.push_token <> ''`, familyID, roles)
	default:
		rows, err = d.Pool.Query(ctx, `
			SELECT d.push_token FROM devices d
			JOIN members m ON m.device_id = d.id
			WHERE m.family_id = $1 AND m.status = 'ACTIVE'
			  AND d.revoked_at IS NULL AND d.push_token IS NOT NULL AND d.push_token <> ''`, familyID)
	}
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	return scanTokens(rows)
}

func scanTokens(rows pgxRows) ([]string, error) {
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

// Cleanup removes expired idempotency keys and one-time WS tickets
// (docs/BACKEND.md §10), delivered outbox history and old retention windows.
func (d *Dispatcher) Cleanup(ctx context.Context) error {
	now := d.Clock.Now()
	stmts := []struct {
		q    string
		args []any
	}{
		{`DELETE FROM idempotency_keys WHERE expires_at < $1`, []any{now}},
		{`DELETE FROM ws_tickets WHERE expires_at < $1`, []any{now}},
		{`DELETE FROM auth_challenges WHERE expires_at < $1`, []any{now}},
		{`DELETE FROM events_outbox WHERE delivered_at IS NOT NULL AND delivered_at < $1`, []any{now.Add(-30 * 24 * time.Hour)}},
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
