package family

import (
	"context"
	"encoding/json"
	"errors"
	"strings"
	"time"

	"github.com/google/uuid"
	"github.com/jackc/pgx/v5"

	"parivaarpay/internal/apperr"
	"parivaarpay/internal/auth"
	"parivaarpay/internal/platform/ids"
)

const (
	TransferTTL = 24 * time.Hour
	RecoveryTTL = 24 * time.Hour
)

type AdminTransferView struct {
	ID           uuid.UUID  `json:"id"`
	FamilyID     uuid.UUID  `json:"familyId"`
	FromMemberID uuid.UUID  `json:"fromMemberId"`
	ToMemberID   uuid.UUID  `json:"toMemberId"`
	Status       string     `json:"status"`
	ApplyAt      time.Time  `json:"applyAt"`
	CreatedAt    time.Time  `json:"createdAt"`
	ResolvedAt   *time.Time `json:"resolvedAt,omitempty"`
}

type RecoveryView struct {
	ID          uuid.UUID  `json:"id"`
	FamilyID    uuid.UUID  `json:"familyId"`
	NewDeviceID uuid.UUID  `json:"newDeviceId"`
	Status      string     `json:"status"`
	ApplyAt     time.Time  `json:"applyAt"`
	CreatedAt   time.Time  `json:"createdAt"`
	ResolvedAt  *time.Time `json:"resolvedAt,omitempty"`
}

type AuditEntry struct {
	ID        int64           `json:"id"`
	ActorID   *uuid.UUID      `json:"actorId"`
	Action    string          `json:"action"`
	Details   json.RawMessage `json:"details"`
	CreatedAt time.Time       `json:"createdAt"`
}

// RequestAdminTransfer starts a 24 h cool-down transfer of ADMIN to an ACTIVE
// APPROVER (D-16). Only one pending transfer per family.
func (s *Service) RequestAdminTransfer(ctx context.Context, actor Actor, toMemberIDStr string) (AdminTransferView, error) {
	toID, err := uuid.Parse(strings.TrimSpace(toMemberIDStr))
	if err != nil {
		return AdminTransferView{}, apperr.Field("toMemberId", "must be a valid member id")
	}
	now := s.Clock.Now()
	tx, err := s.Pool.Begin(ctx)
	if err != nil {
		return AdminTransferView{}, err
	}
	defer tx.Rollback(ctx) //nolint:errcheck

	// Lock the family root to serialize transfer/cancel and member changes.
	var familyVersion int
	if err := tx.QueryRow(ctx, `SELECT family_version FROM families WHERE id = $1 FOR UPDATE`, actor.FamilyID).Scan(&familyVersion); err != nil {
		if errors.Is(err, pgx.ErrNoRows) {
			return AdminTransferView{}, apperr.NotFound("NOT_FOUND", "Family not found")
		}
		return AdminTransferView{}, err
	}
	if toID == actor.MemberID {
		return AdminTransferView{}, apperr.Field("toMemberId", "cannot transfer to yourself")
	}
	var role, status string
	err = tx.QueryRow(ctx, `SELECT role::text, status::text FROM members WHERE id = $1 AND family_id = $2`, toID, actor.FamilyID).Scan(&role, &status)
	if errors.Is(err, pgx.ErrNoRows) {
		return AdminTransferView{}, apperr.NotFound("MEMBER_NOT_FOUND", "Member not found")
	}
	if err != nil {
		return AdminTransferView{}, err
	}
	if role != RoleApprover || status != StatusActive {
		return AdminTransferView{}, apperr.Conflict("TARGET_NOT_ELIGIBLE", "Admin role can only be transferred to an active approver")
	}
	var pending int
	if err := tx.QueryRow(ctx, `SELECT count(*) FROM admin_transfers WHERE family_id = $1 AND status = 'PENDING'`, actor.FamilyID).Scan(&pending); err != nil {
		return AdminTransferView{}, err
	}
	if pending > 0 {
		return AdminTransferView{}, apperr.Conflict("TRANSFER_PENDING", "A transfer is already pending")
	}

	tr := AdminTransferView{
		ID:           ids.New(),
		FamilyID:     actor.FamilyID,
		FromMemberID: actor.MemberID,
		ToMemberID:   toID,
		Status:       "PENDING",
		ApplyAt:      now.Add(TransferTTL),
		CreatedAt:    now,
	}
	_, err = tx.Exec(ctx, `
		INSERT INTO admin_transfers (id, family_id, from_member_id, to_member_id, status, apply_at, created_at)
		VALUES ($1, $2, $3, $4, 'PENDING', $5, $6)`,
		tr.ID, tr.FamilyID, tr.FromMemberID, tr.ToMemberID, tr.ApplyAt, tr.CreatedAt)
	if isUniqueViolation(err) {
		return AdminTransferView{}, apperr.Conflict("TRANSFER_PENDING", "A transfer is already pending")
	}
	if err != nil {
		return AdminTransferView{}, err
	}
	actorID := actor.MemberID
	if err := audit(ctx, tx, actor.FamilyID, &actorID, "ADMIN_TRANSFER_REQUESTED", map[string]any{
		"transferId": tr.ID.String(), "toMemberId": toID.String(), "applyAt": tr.ApplyAt,
	}); err != nil {
		return AdminTransferView{}, err
	}
	version, err := bumpFamilyVersion(ctx, tx, actor.FamilyID)
	if err != nil {
		return AdminTransferView{}, err
	}
	if err := emitEvent(ctx, tx, actor.FamilyID, "member.changed", &tr.ID, version, map[string]any{
		"pendingTransfer": tr,
	}); err != nil {
		return AdminTransferView{}, err
	}
	if err := tx.Commit(ctx); err != nil {
		return AdminTransferView{}, err
	}
	return tr, nil
}

// CancelAdminTransfer cancels the pending transfer (admin only).
func (s *Service) CancelAdminTransfer(ctx context.Context, actor Actor) error {
	now := s.Clock.Now()
	tx, err := s.Pool.Begin(ctx)
	if err != nil {
		return err
	}
	defer tx.Rollback(ctx) //nolint:errcheck
	var version int
	if err := tx.QueryRow(ctx, `SELECT family_version FROM families WHERE id = $1 FOR UPDATE`, actor.FamilyID).Scan(&version); err != nil {
		return err
	}
	var id uuid.UUID
	err = tx.QueryRow(ctx, `
		SELECT id FROM admin_transfers WHERE family_id = $1 AND status = 'PENDING' FOR UPDATE`, actor.FamilyID).Scan(&id)
	if errors.Is(err, pgx.ErrNoRows) {
		return apperr.Conflict("NO_PENDING_TRANSFER", "No admin transfer is pending")
	}
	if err != nil {
		return err
	}
	if _, err := tx.Exec(ctx, `
		UPDATE admin_transfers SET status = 'CANCELLED', resolved_at = $1 WHERE id = $2`, now, id); err != nil {
		return err
	}
	actorID := actor.MemberID
	if err := audit(ctx, tx, actor.FamilyID, &actorID, "ADMIN_TRANSFER_CANCELLED", map[string]any{"transferId": id.String()}); err != nil {
		return err
	}
	version, err = bumpFamilyVersion(ctx, tx, actor.FamilyID)
	if err != nil {
		return err
	}
	if err := emitEvent(ctx, tx, actor.FamilyID, "member.changed", &id, version, map[string]any{
		"pendingTransfer": nil,
	}); err != nil {
		return err
	}
	return tx.Commit(ctx)
}

// ApplyDueAdminTransfers is the scheduled job body (D-16). It applies due
// pending transfers, swapping roles and bumping both members' token versions.
func (s *Service) ApplyDueAdminTransfers(ctx context.Context, batch int) (int, error) {
	if batch <= 0 {
		batch = 100
	}
	now := s.Clock.Now()
	rows, err := s.Pool.Query(ctx, `
		SELECT id FROM admin_transfers
		WHERE status = 'PENDING' AND apply_at <= $1
		ORDER BY apply_at ASC
		LIMIT $2`, now, batch)
	if err != nil {
		return 0, err
	}
	var due []uuid.UUID
	for rows.Next() {
		var id uuid.UUID
		if err := rows.Scan(&id); err != nil {
			rows.Close()
			return 0, err
		}
		due = append(due, id)
	}
	rows.Close()
	if err := rows.Err(); err != nil {
		return 0, err
	}

	applied := 0
	for _, id := range due {
		ok, err := s.applyTransfer(ctx, id, now)
		if err != nil {
			return applied, err
		}
		if ok {
			applied++
		}
	}
	return applied, nil
}

func (s *Service) applyTransfer(ctx context.Context, id uuid.UUID, now time.Time) (bool, error) {
	tx, err := s.Pool.Begin(ctx)
	if err != nil {
		return false, err
	}
	defer tx.Rollback(ctx) //nolint:errcheck

	var familyID, fromID, toID uuid.UUID
	var status string
	err = tx.QueryRow(ctx, `
		SELECT family_id, from_member_id, to_member_id, status
		FROM admin_transfers WHERE id = $1 FOR UPDATE`, id).
		Scan(&familyID, &fromID, &toID, &status)
	if errors.Is(err, pgx.ErrNoRows) {
		return false, nil
	}
	if err != nil {
		return false, err
	}
	if status != "PENDING" {
		return false, nil
	}
	// Lock the family root, then both member rows, in a stable order.
	var version int
	if err := tx.QueryRow(ctx, `SELECT family_version FROM families WHERE id = $1 FOR UPDATE`, familyID).Scan(&version); err != nil {
		return false, err
	}

	var fromRole, fromStatus, toRole, toStatus string
	err = tx.QueryRow(ctx, `SELECT role::text, status::text FROM members WHERE id = $1 AND family_id = $2 FOR UPDATE`, fromID, familyID).Scan(&fromRole, &fromStatus)
	if err != nil && !errors.Is(err, pgx.ErrNoRows) {
		return false, err
	}
	err2 := tx.QueryRow(ctx, `SELECT role::text, status::text FROM members WHERE id = $1 AND family_id = $2 FOR UPDATE`, toID, familyID).Scan(&toRole, &toStatus)
	if err2 != nil && !errors.Is(err2, pgx.ErrNoRows) {
		return false, err2
	}

	eligible := err == nil && err2 == nil &&
		fromRole == RoleAdmin && fromStatus == StatusActive &&
		toRole == RoleApprover && toStatus == StatusActive
	if !eligible {
		// Membership changed during cool-down: cancel instead of applying.
		if _, err := tx.Exec(ctx, `UPDATE admin_transfers SET status = 'CANCELLED', resolved_at = $1 WHERE id = $2`, now, id); err != nil {
			return false, err
		}
		if err := audit(ctx, tx, familyID, nil, "ADMIN_TRANSFER_CANCELLED", map[string]any{
			"transferId": id.String(), "reason": "MEMBERSHIP_CHANGED",
		}); err != nil {
			return false, err
		}
		version, err = bumpFamilyVersion(ctx, tx, familyID)
		if err != nil {
			return false, err
		}
		if err := emitEvent(ctx, tx, familyID, "member.changed", &id, version, map[string]any{"pendingTransfer": nil}); err != nil {
			return false, err
		}
		return false, tx.Commit(ctx)
	}

	// Demote first to satisfy the partial unique index (one_admin_per_family).
	// Member and device token_version stay equal (D-3); bumping both
	// invalidates outstanding access tokens for the role change.
	if _, err := tx.Exec(ctx, `
		UPDATE members SET role = 'APPROVER', token_version = token_version + 1 WHERE id = $1`, fromID); err != nil {
		return false, err
	}
	if _, err := tx.Exec(ctx, `
		UPDATE devices SET token_version = token_version + 1
		WHERE id = (SELECT device_id FROM members WHERE id = $1)`, fromID); err != nil {
		return false, err
	}
	if _, err := tx.Exec(ctx, `
		UPDATE members SET role = 'ADMIN', token_version = token_version + 1 WHERE id = $1`, toID); err != nil {
		return false, err
	}
	if _, err := tx.Exec(ctx, `
		UPDATE devices SET token_version = token_version + 1
		WHERE id = (SELECT device_id FROM members WHERE id = $1)`, toID); err != nil {
		return false, err
	}
	if _, err := tx.Exec(ctx, `
		UPDATE admin_transfers SET status = 'APPLIED', resolved_at = $1 WHERE id = $2`, now, id); err != nil {
		return false, err
	}
	if err := audit(ctx, tx, familyID, &toID, "ADMIN_TRANSFER_APPLIED", map[string]any{
		"transferId": id.String(), "fromMemberId": fromID.String(), "toMemberId": toID.String(),
	}); err != nil {
		return false, err
	}
	version, err = bumpFamilyVersion(ctx, tx, familyID)
	if err != nil {
		return false, err
	}
	if err := emitEvent(ctx, tx, familyID, "member.changed", &toID, version, map[string]any{
		"adminTransferApplied": true, "fromMemberId": fromID.String(), "toMemberId": toID.String(),
	}); err != nil {
		return false, err
	}
	if err := tx.Commit(ctx); err != nil {
		return false, err
	}
	return true, nil
}

// RequestRecovery starts a 24 h admin recovery from a new device using the
// one-time recovery code (D-11). familyID may be empty to look it up by code.
func (s *Service) RequestRecovery(ctx context.Context, deviceID uuid.UUID, familyIDStr, code string) (RecoveryView, error) {
	normalized := auth.NormalizeRecoveryCode(code)
	if len(normalized) != 24 || !isCrockford(normalized) {
		auth.BurnPINTime(code)
		return RecoveryView{}, apperr.Unauthorized("INVALID_RECOVERY_CODE", "Recovery code is not valid")
	}

	now := s.Clock.Now()
	tx, err := s.Pool.Begin(ctx)
	if err != nil {
		return RecoveryView{}, err
	}
	defer tx.Rollback(ctx) //nolint:errcheck

	// The requesting device must be active and not already in a family.
	var devRevoked *time.Time
	err = tx.QueryRow(ctx, `SELECT revoked_at FROM devices WHERE id = $1`, deviceID).Scan(&devRevoked)
	if errors.Is(err, pgx.ErrNoRows) {
		return RecoveryView{}, apperr.Unauthorized("UNAUTHENTICATED", "Device not found")
	}
	if err != nil {
		return RecoveryView{}, err
	}
	if devRevoked != nil {
		return RecoveryView{}, apperr.Forbidden("DEVICE_REVOKED", "This device has been revoked")
	}
	var memberships int
	if err := tx.QueryRow(ctx, `SELECT count(*) FROM members WHERE device_id = $1 AND status <> 'REMOVED'`, deviceID).Scan(&memberships); err != nil {
		return RecoveryView{}, err
	}
	if memberships > 0 {
		return RecoveryView{}, apperr.Conflict("ALREADY_IN_FAMILY", "This device already belongs to a family")
	}

	// Locate the family by id or by verifying the code against families.
	var familyID uuid.UUID
	var codeHash string
	found := false
	var explicitID uuid.UUID
	if strings.TrimSpace(familyIDStr) != "" {
		parsed, perr := uuid.Parse(strings.TrimSpace(familyIDStr))
		if perr != nil {
			auth.BurnPINTime(code)
			return RecoveryView{}, apperr.NotFound("RECOVERY_INVALID", "Recovery code or family is invalid")
		}
		explicitID = parsed
		err = tx.QueryRow(ctx, `SELECT id, recovery_code_hash FROM families WHERE id = $1 FOR UPDATE`, explicitID).Scan(&familyID, &codeHash)
		if errors.Is(err, pgx.ErrNoRows) {
			auth.BurnPINTime(code)
			return RecoveryView{}, apperr.NotFound("RECOVERY_INVALID", "Recovery code or family is invalid")
		}
		if err != nil {
			return RecoveryView{}, err
		}
		ok, verr := auth.VerifySecret(codeHash, normalized)
		if verr != nil {
			return RecoveryView{}, verr
		}
		found = ok
	} else {
		rows, qerr := tx.Query(ctx, `SELECT id, recovery_code_hash FROM families ORDER BY created_at ASC`)
		if qerr != nil {
			return RecoveryView{}, qerr
		}
		type fam struct {
			id, hash string
		}
		var fams []fam
		for rows.Next() {
			var f fam
			if err := rows.Scan(&f.id, &f.hash); err != nil {
				rows.Close()
				return RecoveryView{}, err
			}
			fams = append(fams, f)
		}
		rows.Close()
		if err := rows.Err(); err != nil {
			return RecoveryView{}, err
		}
		for _, f := range fams {
			ok, verr := auth.VerifySecret(f.hash, normalized)
			if verr != nil {
				return RecoveryView{}, verr
			}
			if ok {
				familyID, _ = uuid.Parse(f.id)
				codeHash = f.hash
				found = true
				// Lock the matched family root.
				var dummy int
				if err := tx.QueryRow(ctx, `SELECT family_version FROM families WHERE id = $1 FOR UPDATE`, familyID).Scan(&dummy); err != nil {
					return RecoveryView{}, err
				}
				break
			}
		}
	}
	if !found {
		auth.BurnPINTime(code)
		return RecoveryView{}, apperr.Unauthorized("INVALID_RECOVERY_CODE", "Recovery code is not valid")
	}
	_ = codeHash

	var adminID uuid.UUID
	var adminStatus string
	err = tx.QueryRow(ctx, `
		SELECT id, status::text FROM members WHERE family_id = $1 AND role = 'ADMIN'`, familyID).Scan(&adminID, &adminStatus)
	if errors.Is(err, pgx.ErrNoRows) || adminStatus == StatusRemoved {
		return RecoveryView{}, apperr.Conflict("RECOVERY_UNAVAILABLE", "Family has no active admin to recover")
	}
	if err != nil {
		return RecoveryView{}, err
	}
	var pending int
	if err := tx.QueryRow(ctx, `SELECT count(*) FROM recovery_requests WHERE family_id = $1 AND status = 'PENDING'`, familyID).Scan(&pending); err != nil {
		return RecoveryView{}, err
	}
	if pending > 0 {
		return RecoveryView{}, apperr.Conflict("RECOVERY_PENDING", "A recovery is already pending for this family")
	}

	rec := RecoveryView{
		ID:          ids.New(),
		FamilyID:    familyID,
		NewDeviceID: deviceID,
		Status:      "PENDING",
		ApplyAt:     now.Add(RecoveryTTL),
		CreatedAt:   now,
	}
	_, err = tx.Exec(ctx, `
		INSERT INTO recovery_requests (id, family_id, new_device_id, status, apply_at, created_at)
		VALUES ($1, $2, $3, 'PENDING', $4, $5)`,
		rec.ID, rec.FamilyID, rec.NewDeviceID, rec.ApplyAt, rec.CreatedAt)
	if isUniqueViolation(err) {
		return RecoveryView{}, apperr.Conflict("RECOVERY_PENDING", "A recovery is already pending for this family")
	}
	if err != nil {
		return RecoveryView{}, err
	}
	if err := audit(ctx, tx, familyID, nil, "RECOVERY_USED", map[string]any{
		"recoveryId": rec.ID.String(), "newDeviceId": deviceID.String(), "applyAt": rec.ApplyAt,
	}); err != nil {
		return RecoveryView{}, err
	}
	version, err := bumpFamilyVersion(ctx, tx, familyID)
	if err != nil {
		return RecoveryView{}, err
	}
	if err := emitEvent(ctx, tx, familyID, "member.changed", &rec.ID, version, map[string]any{
		"pendingRecovery": rec,
	}); err != nil {
		return RecoveryView{}, err
	}
	if err := tx.Commit(ctx); err != nil {
		return RecoveryView{}, err
	}
	return rec, nil
}

// CancelRecovery cancels a pending recovery during the cool-down (admin only).
func (s *Service) CancelRecovery(ctx context.Context, actor Actor, recoveryID uuid.UUID) error {
	now := s.Clock.Now()
	tx, err := s.Pool.Begin(ctx)
	if err != nil {
		return err
	}
	defer tx.Rollback(ctx) //nolint:errcheck
	var version int
	if err := tx.QueryRow(ctx, `SELECT family_version FROM families WHERE id = $1 FOR UPDATE`, actor.FamilyID).Scan(&version); err != nil {
		return err
	}
	var status string
	err = tx.QueryRow(ctx, `
		SELECT status FROM recovery_requests WHERE id = $1 AND family_id = $2 FOR UPDATE`, recoveryID, actor.FamilyID).Scan(&status)
	if errors.Is(err, pgx.ErrNoRows) {
		return apperr.NotFound("RECOVERY_NOT_FOUND", "Recovery request not found")
	}
	if err != nil {
		return err
	}
	if status != "PENDING" {
		return apperr.Conflict("INVALID_TRANSITION", "Recovery request is no longer pending")
	}
	if _, err := tx.Exec(ctx, `
		UPDATE recovery_requests SET status = 'CANCELLED', resolved_at = $1 WHERE id = $2`, now, recoveryID); err != nil {
		return err
	}
	actorID := actor.MemberID
	if err := audit(ctx, tx, actor.FamilyID, &actorID, "RECOVERY_CANCELLED", map[string]any{"recoveryId": recoveryID.String()}); err != nil {
		return err
	}
	version, err = bumpFamilyVersion(ctx, tx, actor.FamilyID)
	if err != nil {
		return err
	}
	if err := emitEvent(ctx, tx, actor.FamilyID, "member.changed", &recoveryID, version, map[string]any{"pendingRecovery": nil}); err != nil {
		return err
	}
	return tx.Commit(ctx)
}

// ApplyDueRecoveries is the scheduled job body (D-11). After the 24 h
// cool-down it replaces the old admin: old membership and device are revoked,
// and the new device becomes the ACTIVE ADMIN.
func (s *Service) ApplyDueRecoveries(ctx context.Context, batch int) (int, error) {
	if batch <= 0 {
		batch = 100
	}
	now := s.Clock.Now()
	rows, err := s.Pool.Query(ctx, `
		SELECT id FROM recovery_requests
		WHERE status = 'PENDING' AND apply_at <= $1
		ORDER BY apply_at ASC
		LIMIT $2`, now, batch)
	if err != nil {
		return 0, err
	}
	var due []uuid.UUID
	for rows.Next() {
		var id uuid.UUID
		if err := rows.Scan(&id); err != nil {
			rows.Close()
			return 0, err
		}
		due = append(due, id)
	}
	rows.Close()
	if err := rows.Err(); err != nil {
		return 0, err
	}
	applied := 0
	for _, id := range due {
		ok, err := s.applyRecovery(ctx, id, now)
		if err != nil {
			return applied, err
		}
		if ok {
			applied++
		}
	}
	return applied, nil
}

func (s *Service) applyRecovery(ctx context.Context, id uuid.UUID, now time.Time) (bool, error) {
	tx, err := s.Pool.Begin(ctx)
	if err != nil {
		return false, err
	}
	defer tx.Rollback(ctx) //nolint:errcheck

	var familyID, newDeviceID uuid.UUID
	var status string
	err = tx.QueryRow(ctx, `
		SELECT family_id, new_device_id, status FROM recovery_requests WHERE id = $1 FOR UPDATE`, id).
		Scan(&familyID, &newDeviceID, &status)
	if errors.Is(err, pgx.ErrNoRows) {
		return false, nil
	}
	if err != nil {
		return false, err
	}
	if status != "PENDING" {
		return false, nil
	}
	var version int
	if err := tx.QueryRow(ctx, `SELECT family_version FROM families WHERE id = $1 FOR UPDATE`, familyID).Scan(&version); err != nil {
		return false, err
	}

	cancel := func(reason string) (bool, error) {
		if _, err := tx.Exec(ctx, `UPDATE recovery_requests SET status = 'CANCELLED', resolved_at = $1 WHERE id = $2`, now, id); err != nil {
			return false, err
		}
		if err := audit(ctx, tx, familyID, nil, "RECOVERY_CANCELLED", map[string]any{
			"recoveryId": id.String(), "reason": reason,
		}); err != nil {
			return false, err
		}
		v, err := bumpFamilyVersion(ctx, tx, familyID)
		if err != nil {
			return false, err
		}
		if err := emitEvent(ctx, tx, familyID, "member.changed", &id, v, map[string]any{"pendingRecovery": nil}); err != nil {
			return false, err
		}
		return false, tx.Commit(ctx)
	}

	var oldAdminID, oldAdminDevice uuid.UUID
	var oldName, oldLocale string
	var oldStatus string
	err = tx.QueryRow(ctx, `
		SELECT id, device_id, display_name, locale, status::text
		FROM members WHERE family_id = $1 AND role = 'ADMIN' FOR UPDATE`, familyID).
		Scan(&oldAdminID, &oldAdminDevice, &oldName, &oldLocale, &oldStatus)
	if errors.Is(err, pgx.ErrNoRows) || oldStatus == StatusRemoved {
		return cancel("NO_ACTIVE_ADMIN")
	}
	if err != nil {
		return false, err
	}

	var newRevoked *time.Time
	var newDeviceTV int
	err = tx.QueryRow(ctx, `SELECT revoked_at, token_version FROM devices WHERE id = $1 FOR UPDATE`, newDeviceID).Scan(&newRevoked, &newDeviceTV)
	if errors.Is(err, pgx.ErrNoRows) || (err == nil && newRevoked != nil) {
		return cancel("NEW_DEVICE_UNAVAILABLE")
	}
	if err != nil {
		return false, err
	}
	if newDeviceID == oldAdminDevice {
		return cancel("SAME_DEVICE")
	}
	var newMemberships int
	if err := tx.QueryRow(ctx, `SELECT count(*) FROM members WHERE device_id = $1 AND status <> 'REMOVED'`, newDeviceID).Scan(&newMemberships); err != nil {
		return false, err
	}
	if newMemberships > 0 {
		return cancel("NEW_DEVICE_IN_FAMILY")
	}

	// Demote/remove the old admin first (one_admin_per_family), then revoke
	// the old device and its sessions.
	if _, err := tx.Exec(ctx, `
		UPDATE members SET status = 'REMOVED', token_version = token_version + 1 WHERE id = $1`, oldAdminID); err != nil {
		return false, err
	}
	if _, err := tx.Exec(ctx, `
		UPDATE devices SET revoked_at = $1, token_version = token_version + 1 WHERE id = $2 AND revoked_at IS NULL`,
		now, oldAdminDevice); err != nil {
		return false, err
	}
	if _, err := tx.Exec(ctx, `
		UPDATE refresh_tokens SET revoked_at = $1 WHERE device_id = $2 AND revoked_at IS NULL`, now, oldAdminDevice); err != nil {
		return false, err
	}
	if _, err := tx.Exec(ctx, `DELETE FROM auth_challenges WHERE device_id = $1`, oldAdminDevice); err != nil {
		return false, err
	}

	newMemberID := ids.New()
	if _, err := tx.Exec(ctx, `
		INSERT INTO members (id, family_id, device_id, role, status, display_name, phone, locale, token_version)
		VALUES ($1, $2, $3, 'ADMIN', 'ACTIVE', $4, '', $5, $6)`,
		newMemberID, familyID, newDeviceID, oldName, oldLocale, newDeviceTV); err != nil {
		return false, err
	}
	if _, err := tx.Exec(ctx, `
		UPDATE recovery_requests SET status = 'APPLIED', resolved_at = $1 WHERE id = $2`, now, id); err != nil {
		return false, err
	}
	if err := audit(ctx, tx, familyID, &newMemberID, "RECOVERY_APPLIED", map[string]any{
		"recoveryId": id.String(), "oldAdminMemberId": oldAdminID.String(), "newMemberId": newMemberID.String(),
	}); err != nil {
		return false, err
	}
	version, err = bumpFamilyVersion(ctx, tx, familyID)
	if err != nil {
		return false, err
	}
	if err := emitEvent(ctx, tx, familyID, "member.changed", &newMemberID, version, map[string]any{
		"recoveryApplied": true, "newMemberId": newMemberID.String(),
	}); err != nil {
		return false, err
	}
	if err := tx.Commit(ctx); err != nil {
		return false, err
	}
	return true, nil
}

// DeleteFamily hard-deletes the family after re-verifying the recovery code
// (PRODUCT §12.5 retention, BACKEND §6). All family-owned rows cascade.
func (s *Service) DeleteFamily(ctx context.Context, actor Actor, recoveryCode string) error {
	normalized := auth.NormalizeRecoveryCode(recoveryCode)
	var hash string
	err := s.Pool.QueryRow(ctx, `SELECT recovery_code_hash FROM families WHERE id = $1`, actor.FamilyID).Scan(&hash)
	if errors.Is(err, pgx.ErrNoRows) {
		return apperr.NotFound("NOT_FOUND", "Family not found")
	}
	if err != nil {
		return err
	}
	if len(normalized) != 24 || !isCrockford(normalized) {
		auth.BurnPINTime(recoveryCode)
		return apperr.Forbidden("INVALID_RECOVERY_CODE", "Recovery code is not valid")
	}
	ok, err := auth.VerifySecret(hash, normalized)
	if err != nil {
		return err
	}
	if !ok {
		return apperr.Forbidden("INVALID_RECOVERY_CODE", "Recovery code is not valid")
	}
	_, err = s.Pool.Exec(ctx, `DELETE FROM families WHERE id = $1`, actor.FamilyID)
	return err
}

// ListAudit returns audit entries newest-first, paginated by id cursor.
func (s *Service) ListAudit(ctx context.Context, familyID uuid.UUID, cursor int64, limit int) ([]AuditEntry, *int64, error) {
	if limit <= 0 || limit > 100 {
		limit = 50
	}
	rows, err := s.Pool.Query(ctx, `
		SELECT id, actor_id, action, details, created_at
		FROM audit_log
		WHERE family_id = $1 AND ($2::bigint = 0 OR id < $2)
		ORDER BY id DESC
		LIMIT $3`, familyID, cursor, limit+1)
	if err != nil {
		return nil, nil, err
	}
	defer rows.Close()
	out := []AuditEntry{}
	var next *int64
	for rows.Next() {
		var e AuditEntry
		var raw []byte
		if err := rows.Scan(&e.ID, &e.ActorID, &e.Action, &raw, &e.CreatedAt); err != nil {
			return nil, nil, err
		}
		if raw == nil {
			raw = []byte("{}")
		}
		e.Details = json.RawMessage(raw)
		if len(out) == limit {
			last := out[len(out)-1].ID
			next = &last
			break
		}
		out = append(out, e)
	}
	if err := rows.Err(); err != nil {
		return nil, nil, err
	}
	return out, next, nil
}

func isCrockford(s string) bool {
	for _, r := range s {
		if !strings.ContainsRune("0123456789ABCDEFGHJKMNPQRSTVWXYZ", r) {
			return false
		}
	}
	return true
}
