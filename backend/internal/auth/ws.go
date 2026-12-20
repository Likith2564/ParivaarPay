package auth

import (
	"context"
	"crypto/rand"
	"encoding/base64"
	"errors"
	"time"

	"github.com/google/uuid"
	"github.com/jackc/pgx/v5"

	"parivaarpay/internal/apperr"
	"parivaarpay/internal/platform/ids"
)

const WSTicketTTL = 30 * time.Second

// IssueWSTicket creates a one-time, member-bound WebSocket ticket valid for
// 30 s (docs/BACKEND.md §7, D-13). Only the SHA-256 hash is stored.
func (s *Service) IssueWSTicket(ctx context.Context, p Principal) (string, time.Time, error) {
	if !p.HasMember {
		return "", time.Time{}, apperr.Forbidden("FORBIDDEN", "This device has not joined a family")
	}
	b := make([]byte, 32)
	if _, err := rand.Read(b); err != nil {
		return "", time.Time{}, err
	}
	plain := base64.RawURLEncoding.EncodeToString(b)
	now := s.Clock.Now()
	expires := now.Add(WSTicketTTL)
	if _, err := s.Pool.Exec(ctx, `
		INSERT INTO ws_tickets (id, ticket_hash, device_id, member_id, family_id, expires_at)
		VALUES ($1, $2, $3, $4, $5, $6)`,
		ids.New(), HashToken(plain), p.DeviceID, p.MemberID, p.FamilyID, expires); err != nil {
		return "", time.Time{}, err
	}
	return plain, expires, nil
}

// ConsumeWSTicket atomically consumes a ticket and re-verifies the member and
// device against the database (D-3).
func (s *Service) ConsumeWSTicket(ctx context.Context, plain string) (Principal, error) {
	if plain == "" {
		return Principal{}, apperr.Unauthorized("UNAUTHENTICATED", "Invalid or expired WebSocket ticket")
	}
	now := s.Clock.Now()
	var deviceID, memberID, familyID uuid.UUID
	err := s.Pool.QueryRow(ctx, `
		UPDATE ws_tickets SET used_at = $1
		WHERE ticket_hash = $2 AND used_at IS NULL AND expires_at > $1
		RETURNING device_id, member_id, family_id`,
		now, HashToken(plain)).Scan(&deviceID, &memberID, &familyID)
	if errors.Is(err, pgx.ErrNoRows) {
		return Principal{}, apperr.Unauthorized("UNAUTHENTICATED", "Invalid or expired WebSocket ticket")
	}
	if err != nil {
		return Principal{}, err
	}
	var revokedAt *time.Time
	var deviceTV int
	err = s.Pool.QueryRow(ctx, `SELECT revoked_at, token_version FROM devices WHERE id = $1`, deviceID).Scan(&revokedAt, &deviceTV)
	if errors.Is(err, pgx.ErrNoRows) {
		return Principal{}, apperr.Unauthorized("UNAUTHENTICATED", "Device not found")
	}
	if err != nil {
		return Principal{}, err
	}
	if revokedAt != nil {
		return Principal{}, apperr.Forbidden("DEVICE_REVOKED", "This device has been revoked")
	}
	var role, status string
	var memberTV int
	err = s.Pool.QueryRow(ctx, `
		SELECT role::text, status::text, token_version, family_id FROM members
		WHERE id = $1 AND device_id = $2`, memberID, deviceID).Scan(&role, &status, &memberTV, &familyID)
	if errors.Is(err, pgx.ErrNoRows) {
		return Principal{}, apperr.Unauthorized("UNAUTHENTICATED", "Membership not found")
	}
	if err != nil {
		return Principal{}, err
	}
	if status != "ACTIVE" || memberTV != deviceTV {
		return Principal{}, apperr.Unauthorized("UNAUTHENTICATED", "Membership is no longer active")
	}
	return Principal{
		DeviceID:     deviceID,
		HasMember:    true,
		MemberID:     memberID,
		FamilyID:     familyID,
		Role:         role,
		Status:       status,
		TokenVersion: deviceTV,
	}, nil
}

// SetPushToken stores the device's FCM registration token (PRODUCT §9.2).
// A token identifies one app install, so any stale binding on another device
// row is cleared in the same transaction.
func (s *Service) SetPushToken(ctx context.Context, deviceID uuid.UUID, token string) error {
	tx, err := s.Pool.Begin(ctx)
	if err != nil {
		return err
	}
	defer tx.Rollback(ctx) //nolint:errcheck
	if _, err := tx.Exec(ctx, `UPDATE devices SET push_token = NULL WHERE push_token = $1 AND id <> $2`, token, deviceID); err != nil {
		return err
	}
	tag, err := tx.Exec(ctx, `UPDATE devices SET push_token = $1 WHERE id = $2`, token, deviceID)
	if err != nil {
		return err
	}
	if tag.RowsAffected() == 0 {
		return apperr.Unauthorized("UNAUTHENTICATED", "Device not found")
	}
	return tx.Commit(ctx)
}
