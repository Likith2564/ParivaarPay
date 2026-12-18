// Package safety implements standalone safety alerts and fraud reports
// (docs/PRODUCT.md §11.4, §5.7; docs/BACKEND.md D-5, D-6).
package safety

import (
	"context"
	"encoding/json"
	"errors"
	"strings"
	"time"

	"github.com/google/uuid"
	"github.com/jackc/pgx/v5"
	"github.com/jackc/pgx/v5/pgxpool"

	"parivaarpay/internal/apperr"
	"parivaarpay/internal/platform/clock"
	"parivaarpay/internal/platform/ids"
	"parivaarpay/internal/platform/pagination"
)

const (
	KindPaymentAppDuringRiskyCall = "PAYMENT_APP_DURING_RISKY_CALL"
	KindScreenShareDetected       = "SCREEN_SHARE_DETECTED"
	KindUnknownCallLong           = "UNKNOWN_CALL_LONG"
	KindOther                     = "OTHER"

	maxContextBytes = 16 * 1024
	maxDetailsBytes = 16 * 1024
)

var validKinds = map[string]bool{
	KindPaymentAppDuringRiskyCall: true,
	KindScreenShareDetected:       true,
	KindUnknownCallLong:           true,
	KindOther:                     true,
}

type Service struct {
	Pool  *pgxpool.Pool
	Clock clock.Clock
}

type Event struct {
	ID             uuid.UUID       `json:"id"`
	FamilyID       uuid.UUID       `json:"familyId"`
	MemberID       uuid.UUID       `json:"memberId"`
	Kind           string          `json:"kind"`
	Context        json.RawMessage `json:"context"`
	AcknowledgedAt *time.Time      `json:"acknowledgedAt"`
	AcknowledgedBy *uuid.UUID      `json:"acknowledgedBy"`
	CreatedAt      time.Time       `json:"createdAt"`
}

type FraudReport struct {
	ID         uuid.UUID       `json:"id"`
	FamilyID   uuid.UUID       `json:"familyId"`
	RequestID  *uuid.UUID      `json:"requestId"`
	ReportedBy uuid.UUID       `json:"reportedBy"`
	Details    json.RawMessage `json:"details"`
	CreatedAt  time.Time       `json:"createdAt"`
}

type Actor struct {
	MemberID uuid.UUID
	FamilyID uuid.UUID
	Role     string
}

func audit(ctx context.Context, tx pgx.Tx, familyID uuid.UUID, actorID *uuid.UUID, action string, details map[string]any) error {
	if details == nil {
		details = map[string]any{}
	}
	raw, err := json.Marshal(details)
	if err != nil {
		return err
	}
	_, err = tx.Exec(ctx, `
		INSERT INTO audit_log (family_id, actor_id, action, details)
		VALUES ($1, $2, $3, $4)`, familyID, actorID, action, raw)
	return err
}

func emitEvent(ctx context.Context, tx pgx.Tx, familyID uuid.UUID, eventType string, entityID *uuid.UUID, version int, data any) error {
	raw, err := json.Marshal(data)
	if err != nil {
		return err
	}
	_, err = tx.Exec(ctx, `
		INSERT INTO events_outbox (family_id, event_type, entity_id, version, payload)
		VALUES ($1, $2, $3, $4, $5)`, familyID, eventType, entityID, version, raw)
	return err
}

// CreateEventTx inserts a standalone safety alert, bumps family_version and
// emits safety.alert in the caller's idempotency transaction (D-5).
func (s *Service) CreateEventTx(ctx context.Context, tx pgx.Tx, actor Actor, kind string, contextRaw json.RawMessage) (Event, error) {
	kind = strings.TrimSpace(kind)
	if !validKinds[kind] {
		return Event{}, apperr.Field("kind", "must be a supported safety event kind")
	}
	if len(contextRaw) == 0 {
		contextRaw = json.RawMessage(`{}`)
	}
	if len(contextRaw) > maxContextBytes {
		return Event{}, apperr.Field("context", "is too large")
	}
	if !isJSONObject(contextRaw) {
		return Event{}, apperr.Field("context", "must be a JSON object")
	}
	now := s.Clock.Now()
	ev := Event{
		ID:        ids.New(),
		FamilyID:  actor.FamilyID,
		MemberID:  actor.MemberID,
		Kind:      kind,
		Context:   contextRaw,
		CreatedAt: now,
	}
	if _, err := tx.Exec(ctx, `
		INSERT INTO safety_events (id, family_id, member_id, kind, context, created_at)
		VALUES ($1, $2, $3, $4, $5, $6)`,
		ev.ID, ev.FamilyID, ev.MemberID, ev.Kind, []byte(ev.Context), now); err != nil {
		return Event{}, err
	}
	actorID := actor.MemberID
	if err := audit(ctx, tx, actor.FamilyID, &actorID, "SAFETY_ALERT", map[string]any{
		"safetyEventId": ev.ID.String(), "kind": kind,
	}); err != nil {
		return Event{}, err
	}
	var version int
	if err := tx.QueryRow(ctx, `UPDATE families SET family_version = family_version + 1 WHERE id = $1 RETURNING family_version`,
		actor.FamilyID).Scan(&version); err != nil {
		return Event{}, err
	}
	if err := emitEvent(ctx, tx, actor.FamilyID, "safety.alert", &ev.ID, version, map[string]any{
		"safetyEventId": ev.ID.String(), "kind": kind, "memberId": ev.MemberID.String(),
	}); err != nil {
		return Event{}, err
	}
	return ev, nil
}

// ListEvents returns safety events newest-first with keyset pagination.
func (s *Service) ListEvents(ctx context.Context, familyID uuid.UUID, cursor string, limit int) ([]Event, *string, error) {
	if limit <= 0 {
		limit = 50
	}
	if limit > 100 {
		limit = 100
	}
	args := []any{familyID}
	where := "family_id = $1"
	if cursor != "" {
		t, id, err := pagination.Decode(cursor)
		if err != nil {
			return nil, nil, apperr.Field("cursor", "invalid cursor")
		}
		args = append(args, t, id)
		where += " AND (created_at, id) < ($2, $3)"
	}
	args = append(args, limit+1)
	rows, err := s.Pool.Query(ctx, `
		SELECT id, family_id, member_id, kind, context, acknowledged_at, acknowledged_by, created_at
		FROM safety_events WHERE `+where+`
		ORDER BY created_at DESC, id DESC LIMIT $`+itoa(len(args)), args...)
	if err != nil {
		return nil, nil, err
	}
	defer rows.Close()
	out := []Event{}
	var next *string
	for rows.Next() {
		var e Event
		var raw []byte
		if err := rows.Scan(&e.ID, &e.FamilyID, &e.MemberID, &e.Kind, &raw, &e.AcknowledgedAt, &e.AcknowledgedBy, &e.CreatedAt); err != nil {
			return nil, nil, err
		}
		if raw == nil {
			raw = []byte(`{}`)
		}
		e.Context = raw
		if len(out) == limit {
			last := out[len(out)-1]
			c := pagination.Encode(last.CreatedAt, last.ID)
			next = &c
			break
		}
		out = append(out, e)
	}
	if err := rows.Err(); err != nil {
		return nil, nil, err
	}
	return out, next, nil
}

// AckEvent acknowledges a safety event (idempotent).
func (s *Service) AckEvent(ctx context.Context, actor Actor, id uuid.UUID) (Event, error) {
	now := s.Clock.Now()
	tx, err := s.Pool.Begin(ctx)
	if err != nil {
		return Event{}, err
	}
	defer tx.Rollback(ctx) //nolint:errcheck
	var e Event
	var raw []byte
	err = tx.QueryRow(ctx, `
		SELECT id, family_id, member_id, kind, context, acknowledged_at, acknowledged_by, created_at
		FROM safety_events WHERE id = $1 AND family_id = $2 FOR UPDATE`, id, actor.FamilyID).
		Scan(&e.ID, &e.FamilyID, &e.MemberID, &e.Kind, &raw, &e.AcknowledgedAt, &e.AcknowledgedBy, &e.CreatedAt)
	if errors.Is(err, pgx.ErrNoRows) {
		return Event{}, apperr.NotFound("NOT_FOUND", "Safety event not found")
	}
	if err != nil {
		return Event{}, err
	}
	if raw == nil {
		raw = []byte(`{}`)
	}
	e.Context = raw
	if e.AcknowledgedAt == nil {
		by := actor.MemberID
		e.AcknowledgedAt = &now
		e.AcknowledgedBy = &by
		if _, err := tx.Exec(ctx, `
			UPDATE safety_events SET acknowledged_at = $1, acknowledged_by = $2 WHERE id = $3`,
			now, by, e.ID); err != nil {
			return Event{}, err
		}
		actorID := actor.MemberID
		if err := audit(ctx, tx, actor.FamilyID, &actorID, "SAFETY_EVENT_ACKNOWLEDGED", map[string]any{
			"safetyEventId": e.ID.String(),
		}); err != nil {
			return Event{}, err
		}
		if err := tx.Commit(ctx); err != nil {
			return Event{}, err
		}
	}
	return e, nil
}

// CreateFraudReportTx logs a fraud report in the caller's transaction (D-5).
func (s *Service) CreateFraudReportTx(ctx context.Context, tx pgx.Tx, actor Actor, requestIDRaw string, detailsRaw json.RawMessage) (FraudReport, error) {
	var requestID *uuid.UUID
	if strings.TrimSpace(requestIDRaw) != "" {
		parsed, err := uuid.Parse(strings.TrimSpace(requestIDRaw))
		if err != nil {
			return FraudReport{}, apperr.Field("requestId", "must be a valid request id")
		}
		var exists bool
		if err := tx.QueryRow(ctx, `
			SELECT EXISTS(SELECT 1 FROM payment_requests WHERE id = $1 AND family_id = $2)`,
			parsed, actor.FamilyID).Scan(&exists); err != nil {
			return FraudReport{}, err
		}
		if !exists {
			return FraudReport{}, apperr.NotFound("NOT_FOUND", "Request not found")
		}
		requestID = &parsed
	}
	if len(detailsRaw) == 0 {
		detailsRaw = json.RawMessage(`{}`)
	}
	if len(detailsRaw) > maxDetailsBytes {
		return FraudReport{}, apperr.Field("details", "is too large")
	}
	if !isJSONObject(detailsRaw) {
		return FraudReport{}, apperr.Field("details", "must be a JSON object")
	}
	now := s.Clock.Now()
	fr := FraudReport{
		ID:         ids.New(),
		FamilyID:   actor.FamilyID,
		RequestID:  requestID,
		ReportedBy: actor.MemberID,
		Details:    detailsRaw,
		CreatedAt:  now,
	}
	if _, err := tx.Exec(ctx, `
		INSERT INTO fraud_reports (id, family_id, request_id, reported_by, details, created_at)
		VALUES ($1, $2, $3, $4, $5, $6)`,
		fr.ID, fr.FamilyID, fr.RequestID, fr.ReportedBy, []byte(fr.Details), now); err != nil {
		return FraudReport{}, err
	}
	actorID := actor.MemberID
	if err := audit(ctx, tx, actor.FamilyID, &actorID, "FRAUD_REPORTED", map[string]any{
		"fraudReportId": fr.ID.String(),
	}); err != nil {
		return FraudReport{}, err
	}
	var version int
	if err := tx.QueryRow(ctx, `SELECT family_version FROM families WHERE id = $1`, actor.FamilyID).Scan(&version); err != nil {
		return FraudReport{}, err
	}
	if err := emitEvent(ctx, tx, actor.FamilyID, "fraud.reported", &fr.ID, version, map[string]any{
		"fraudReportId": fr.ID.String(),
	}); err != nil {
		return FraudReport{}, err
	}
	return fr, nil
}

// ListFraudReports returns fraud reports newest-first with keyset pagination.
func (s *Service) ListFraudReports(ctx context.Context, familyID uuid.UUID, cursor string, limit int) ([]FraudReport, *string, error) {
	if limit <= 0 {
		limit = 50
	}
	if limit > 100 {
		limit = 100
	}
	args := []any{familyID}
	where := "family_id = $1"
	if cursor != "" {
		t, id, err := pagination.Decode(cursor)
		if err != nil {
			return nil, nil, apperr.Field("cursor", "invalid cursor")
		}
		args = append(args, t, id)
		where += " AND (created_at, id) < ($2, $3)"
	}
	args = append(args, limit+1)
	rows, err := s.Pool.Query(ctx, `
		SELECT id, family_id, request_id, reported_by, details, created_at
		FROM fraud_reports WHERE `+where+`
		ORDER BY created_at DESC, id DESC LIMIT $`+itoa(len(args)), args...)
	if err != nil {
		return nil, nil, err
	}
	defer rows.Close()
	out := []FraudReport{}
	var next *string
	for rows.Next() {
		var f FraudReport
		var raw []byte
		if err := rows.Scan(&f.ID, &f.FamilyID, &f.RequestID, &f.ReportedBy, &raw, &f.CreatedAt); err != nil {
			return nil, nil, err
		}
		if raw == nil {
			raw = []byte(`{}`)
		}
		f.Details = raw
		if len(out) == limit {
			last := out[len(out)-1]
			c := pagination.Encode(last.CreatedAt, last.ID)
			next = &c
			break
		}
		out = append(out, f)
	}
	if err := rows.Err(); err != nil {
		return nil, nil, err
	}
	return out, next, nil
}

func isJSONObject(raw json.RawMessage) bool {
	trimmed := strings.TrimSpace(string(raw))
	if !strings.HasPrefix(trimmed, "{") {
		return false
	}
	var obj map[string]any
	return json.Unmarshal(raw, &obj) == nil
}

func itoa(n int) string {
	if n == 0 {
		return "0"
	}
	var b [20]byte
	i := len(b)
	for n > 0 {
		i--
		b[i] = byte('0' + n%10)
		n /= 10
	}
	return string(b[i:])
}
