package family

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
	"parivaarpay/internal/auth"
	"parivaarpay/internal/platform/clock"
	"parivaarpay/internal/platform/ids"
)

type Service struct {
	Pool    *pgxpool.Pool
	Clock   clock.Clock
	Tokens  *auth.TokenService
	BaseURL string
}

const memberCols = `id, family_id, device_id, role::text, status::text, display_name, phone, locale, created_at`

func scanMember(row pgx.Row) (Member, error) {
	var m Member
	err := row.Scan(&m.ID, &m.FamilyID, &m.DeviceID, &m.Role, &m.Status, &m.DisplayName, &m.Phone, &m.Locale, &m.CreatedAt)
	return m, err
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

func bumpFamilyVersion(ctx context.Context, tx pgx.Tx, familyID uuid.UUID) (int, error) {
	var v int
	err := tx.QueryRow(ctx, `UPDATE families SET family_version = family_version + 1 WHERE id = $1 RETURNING family_version`, familyID).Scan(&v)
	return v, err
}

// lockFamily serializes family-level writes (counts/limits/member changes)
// on the aggregate root (docs/BACKEND.md §1).
func lockFamily(ctx context.Context, tx pgx.Tx, familyID uuid.UUID) error {
	var id uuid.UUID
	err := tx.QueryRow(ctx, `SELECT id FROM families WHERE id = $1 FOR UPDATE`, familyID).Scan(&id)
	if errors.Is(err, pgx.ErrNoRows) {
		return apperr.NotFound("NOT_FOUND", "Family not found")
	}
	return err
}

// CreateFamily creates a family with the calling device as ADMIN and returns
// the recovery code exactly once (D-14).
func (s *Service) CreateFamily(ctx context.Context, deviceID uuid.UUID, in CreateFamilyInput) (CreateFamilyResult, error) {
	var fields []apperr.FieldError
	displayName, e := validName("displayName", in.DisplayName)
	if e != nil {
		fields = append(fields, e.Fields...)
	}
	adminName, e := validName("adminName", in.AdminName)
	if e != nil {
		fields = append(fields, e.Fields...)
	}
	locale := "en"
	if in.Locale != "" {
		var le *apperr.Error
		locale, le = validLocale(in.Locale)
		if le != nil {
			fields = append(fields, le.Fields...)
		}
	}
	if pe := ValidatePIN(in.AdminPin); pe != nil {
		fields = append(fields, pe.Fields...)
	}
	if len(fields) > 0 {
		return CreateFamilyResult{}, apperr.Validation(fields...)
	}

	pinHash, err := auth.HashSecret(in.AdminPin)
	if err != nil {
		return CreateFamilyResult{}, err
	}
	recoveryDisplay, recoveryNormalized, err := auth.GenerateRecoveryCode()
	if err != nil {
		return CreateFamilyResult{}, err
	}
	recoveryHash, err := auth.HashSecret(recoveryNormalized)
	if err != nil {
		return CreateFamilyResult{}, err
	}

	now := s.Clock.Now()
	tx, err := s.Pool.Begin(ctx)
	if err != nil {
		return CreateFamilyResult{}, err
	}
	defer tx.Rollback(ctx) //nolint:errcheck

	// Serialize per device so concurrent family creations cannot both succeed.
	var lockedID uuid.UUID
	var deviceTV int
	err = tx.QueryRow(ctx, `SELECT id, token_version FROM devices WHERE id = $1 FOR UPDATE`, deviceID).Scan(&lockedID, &deviceTV)
	if errors.Is(err, pgx.ErrNoRows) {
		return CreateFamilyResult{}, apperr.Unauthorized("UNAUTHENTICATED", "Device not found")
	}
	if err != nil {
		return CreateFamilyResult{}, err
	}
	var existing int
	if err := tx.QueryRow(ctx, `SELECT count(*) FROM members WHERE device_id = $1 AND status <> 'REMOVED'`, deviceID).Scan(&existing); err != nil {
		return CreateFamilyResult{}, err
	}
	if existing > 0 {
		return CreateFamilyResult{}, apperr.Conflict("ALREADY_IN_FAMILY", "This device already belongs to a family")
	}

	familyID := ids.New()
	memberID := ids.New()
	if _, err := tx.Exec(ctx, `
		INSERT INTO families (id, display_name, recovery_code_hash)
		VALUES ($1, $2, $3)`, familyID, displayName, recoveryHash); err != nil {
		return CreateFamilyResult{}, err
	}
	if _, err := tx.Exec(ctx, `
		INSERT INTO family_rules (family_id, admin_pin_hash, max_amount_paise)
		VALUES ($1, $2, $3)`, familyID, pinHash, DefaultMaxAmount); err != nil {
		return CreateFamilyResult{}, err
	}
	if _, err := tx.Exec(ctx, `
		INSERT INTO members (id, family_id, device_id, role, status, display_name, phone, locale, token_version)
		VALUES ($1, $2, $3, 'ADMIN', 'ACTIVE', $4, '', $5, $6)`,
		memberID, familyID, deviceID, adminName, locale, deviceTV); err != nil {
		return CreateFamilyResult{}, err
	}
	if err := audit(ctx, tx, familyID, &memberID, "FAMILY_CREATED", map[string]any{"role": RoleAdmin}); err != nil {
		return CreateFamilyResult{}, err
	}
	access, err := s.Tokens.IssueAccess(deviceID, &auth.MemberClaims{
		MID: memberID, FID: familyID, Role: RoleAdmin, TV: deviceTV,
	}, now)
	if err != nil {
		return CreateFamilyResult{}, err
	}
	if err := tx.Commit(ctx); err != nil {
		return CreateFamilyResult{}, err
	}
	return CreateFamilyResult{
		Family:       Family{ID: familyID, DisplayName: displayName, FamilyVersion: 1, CreatedAt: now},
		Member:       Member{ID: memberID, FamilyID: familyID, DeviceID: deviceID, Role: RoleAdmin, Status: StatusActive, DisplayName: adminName, Locale: locale, CreatedAt: now},
		RecoveryCode: recoveryDisplay,
		AccessToken:  access,
		ExpiresIn:    int(auth.AccessTTL.Seconds()),
	}, nil
}

// GetFamily returns the family view for an active member.
func (s *Service) GetFamily(ctx context.Context, familyID uuid.UUID, isAdmin bool) (FamilyView, error) {
	var view FamilyView
	err := s.Pool.QueryRow(ctx, `
		SELECT id, display_name, family_version, created_at FROM families WHERE id = $1`, familyID).
		Scan(&view.Family.ID, &view.Family.DisplayName, &view.Family.FamilyVersion, &view.Family.CreatedAt)
	if errors.Is(err, pgx.ErrNoRows) {
		return FamilyView{}, apperr.NotFound("NOT_FOUND", "Family not found")
	}
	if err != nil {
		return FamilyView{}, err
	}
	err = s.Pool.QueryRow(ctx, `
		SELECT max_amount_paise, cosign_threshold_paise, code_word_hint, updated_at
		FROM family_rules WHERE family_id = $1`, familyID).
		Scan(&view.Rules.MaxAmountPaise, &view.Rules.CosignThresholdPaise, &view.Rules.CodeWordHint, &view.Rules.UpdatedAt)
	if err != nil {
		return FamilyView{}, err
	}
	rows, err := s.Pool.Query(ctx, `
		SELECT `+memberCols+` FROM members
		WHERE family_id = $1 AND status <> 'REMOVED'
		ORDER BY created_at ASC`, familyID)
	if err != nil {
		return FamilyView{}, err
	}
	defer rows.Close()
	view.Members = []Member{}
	for rows.Next() {
		m, err := scanMember(rows)
		if err != nil {
			return FamilyView{}, err
		}
		view.Members = append(view.Members, m)
	}
	if err := rows.Err(); err != nil {
		return FamilyView{}, err
	}
	if isAdmin {
		var trID, fromID, toID uuid.UUID
		var applyAt, createdAt time.Time
		err := s.Pool.QueryRow(ctx, `
			SELECT id, from_member_id, to_member_id, apply_at, created_at
			FROM admin_transfers WHERE family_id = $1 AND status = 'PENDING'`, familyID).
			Scan(&trID, &fromID, &toID, &applyAt, &createdAt)
		if err == nil {
			view.PendingTransfer = map[string]any{
				"id": trID.String(), "fromMemberId": fromID.String(), "toMemberId": toID.String(),
				"applyAt": applyAt, "createdAt": createdAt,
			}
		} else if !errors.Is(err, pgx.ErrNoRows) {
			return FamilyView{}, err
		}
		var recID uuid.UUID
		var newDevice uuid.UUID
		var recApply time.Time
		err = s.Pool.QueryRow(ctx, `
			SELECT id, new_device_id, apply_at FROM recovery_requests
			WHERE family_id = $1 AND status = 'PENDING'`, familyID).Scan(&recID, &newDevice, &recApply)
		if err == nil {
			view.PendingRecovery = map[string]any{
				"id": recID.String(), "newDeviceId": newDevice.String(), "applyAt": recApply,
			}
		} else if !errors.Is(err, pgx.ErrNoRows) {
			return FamilyView{}, err
		}
	}
	return view, nil
}

// UpdateRules updates family rules (admin only, enforced by handler).
func (s *Service) UpdateRules(ctx context.Context, actor Actor, in UpdateRulesInput) (Rules, error) {
	var fields []apperr.FieldError
	if in.MaxAmountPaise != nil && *in.MaxAmountPaise <= 0 {
		fields = append(fields, apperr.FieldError{Field: "maxAmountPaise", Message: "must be > 0"})
	}
	var newCosign *int64
	cosignSet := false
	if len(in.CosignThresholdPaise) > 0 {
		cosignSet = true
		raw := strings.TrimSpace(string(in.CosignThresholdPaise))
		if raw != "null" {
			var v int64
			if err := json.Unmarshal(in.CosignThresholdPaise, &v); err != nil || v <= 0 {
				fields = append(fields, apperr.FieldError{Field: "cosignThresholdPaise", Message: "must be a positive integer or null"})
			} else {
				newCosign = &v
			}
		}
	}
	var newHint *string
	hintSet := false
	if in.CodeWordHint != nil {
		hintSet = true
		h := strings.TrimSpace(*in.CodeWordHint)
		if len([]rune(h)) > 100 {
			fields = append(fields, apperr.FieldError{Field: "codeWordHint", Message: "must be at most 100 characters"})
		} else if h == "" {
			newHint = nil
		} else {
			newHint = &h
		}
	}
	if len(fields) > 0 {
		return Rules{}, apperr.Validation(fields...)
	}

	now := s.Clock.Now()
	tx, err := s.Pool.Begin(ctx)
	if err != nil {
		return Rules{}, err
	}
	defer tx.Rollback(ctx) //nolint:errcheck

	var r Rules
	err = tx.QueryRow(ctx, `
		SELECT max_amount_paise, cosign_threshold_paise, code_word_hint, updated_at
		FROM family_rules WHERE family_id = $1 FOR UPDATE`, actor.FamilyID).
		Scan(&r.MaxAmountPaise, &r.CosignThresholdPaise, &r.CodeWordHint, &r.UpdatedAt)
	if errors.Is(err, pgx.ErrNoRows) {
		return Rules{}, apperr.NotFound("NOT_FOUND", "Family rules not found")
	}
	if err != nil {
		return Rules{}, err
	}
	changed := []string{}
	if in.MaxAmountPaise != nil {
		r.MaxAmountPaise = *in.MaxAmountPaise
		changed = append(changed, "maxAmountPaise")
	}
	if cosignSet {
		r.CosignThresholdPaise = newCosign
		changed = append(changed, "cosignThresholdPaise")
	}
	if hintSet {
		r.CodeWordHint = newHint
		changed = append(changed, "codeWordHint")
	}
	r.UpdatedAt = now
	if _, err := tx.Exec(ctx, `
		UPDATE family_rules
		SET max_amount_paise = $1, cosign_threshold_paise = $2, code_word_hint = $3, updated_at = $4
		WHERE family_id = $5`,
		r.MaxAmountPaise, r.CosignThresholdPaise, r.CodeWordHint, now, actor.FamilyID); err != nil {
		return Rules{}, err
	}
	version, err := bumpFamilyVersion(ctx, tx, actor.FamilyID)
	if err != nil {
		return Rules{}, err
	}
	actorID := actor.MemberID
	if err := audit(ctx, tx, actor.FamilyID, &actorID, "RULES_UPDATED", map[string]any{"changed": changed}); err != nil {
		return Rules{}, err
	}
	if err := emitEvent(ctx, tx, actor.FamilyID, "rules.changed", nil, version, r); err != nil {
		return Rules{}, err
	}
	if err := tx.Commit(ctx); err != nil {
		return Rules{}, err
	}
	return r, nil
}

// UnlockResult is returned by VerifyAdminPIN.
type UnlockResult struct {
	UnlockToken string `json:"unlockToken"`
	ExpiresIn   int    `json:"expiresIn"`
}

// VerifyAdminPIN checks the family admin PIN on the parent's device and issues
// a single-use unlock token valid for 5 minutes (D-11). Persistent 5-failure
// lockout lives in family_rules.
func (s *Service) VerifyAdminPIN(ctx context.Context, actor Actor, deviceID uuid.UUID, pin string) (UnlockResult, error) {
	if pin == "" || len(pin) > 16 {
		return UnlockResult{}, apperr.Field("pin", "PIN is required")
	}
	now := s.Clock.Now()
	tx, err := s.Pool.Begin(ctx)
	if err != nil {
		return UnlockResult{}, err
	}
	defer tx.Rollback(ctx) //nolint:errcheck

	var hash string
	var failed int
	var lockedUntil *time.Time
	err = tx.QueryRow(ctx, `
		SELECT admin_pin_hash, pin_failed_attempts, pin_locked_until
		FROM family_rules WHERE family_id = $1 FOR UPDATE`, actor.FamilyID).Scan(&hash, &failed, &lockedUntil)
	if errors.Is(err, pgx.ErrNoRows) {
		auth.BurnPINTime(pin)
		return UnlockResult{}, apperr.Unauthorized("INVALID_PIN", "Incorrect admin PIN")
	}
	if err != nil {
		return UnlockResult{}, err
	}
	if lockedUntil != nil && lockedUntil.After(now) {
		retry := int(lockedUntil.Sub(now).Seconds())
		if lockedUntil.Sub(now) > time.Duration(retry)*time.Second {
			retry++
		}
		return UnlockResult{}, apperr.Locked("ADMIN_PIN_LOCKED", "Too many wrong PIN attempts; try again later", retry)
	}
	ok, verr := auth.VerifySecret(hash, pin)
	if verr != nil {
		return UnlockResult{}, verr
	}
	actorID := actor.MemberID
	if !ok {
		failed++
		if failed >= PINLockThreshold {
			until := now.Add(PINLockDuration)
			if _, err := tx.Exec(ctx, `
				UPDATE family_rules SET pin_failed_attempts = 0, pin_locked_until = $1 WHERE family_id = $2`,
				until, actor.FamilyID); err != nil {
				return UnlockResult{}, err
			}
		} else {
			if _, err := tx.Exec(ctx, `
				UPDATE family_rules SET pin_failed_attempts = $1 WHERE family_id = $2`,
				failed, actor.FamilyID); err != nil {
				return UnlockResult{}, err
			}
		}
		if err := audit(ctx, tx, actor.FamilyID, &actorID, "ADMIN_PIN_FAILED", map[string]any{}); err != nil {
			return UnlockResult{}, err
		}
		if err := tx.Commit(ctx); err != nil {
			return UnlockResult{}, err
		}
		return UnlockResult{}, apperr.Unauthorized("INVALID_PIN", "Incorrect admin PIN")
	}

	if _, err := tx.Exec(ctx, `
		UPDATE family_rules SET pin_failed_attempts = 0, pin_locked_until = NULL WHERE family_id = $1`,
		actor.FamilyID); err != nil {
		return UnlockResult{}, err
	}
	jti, token, err := s.Tokens.IssueUnlock(deviceID, actor.MemberID, actor.FamilyID, now)
	if err != nil {
		return UnlockResult{}, err
	}
	if _, err := tx.Exec(ctx, `
		INSERT INTO unlock_tokens (jti, device_id, member_id, expires_at)
		VALUES ($1, $2, $3, $4)`, jti, deviceID, actor.MemberID, now.Add(auth.UnlockTTL)); err != nil {
		return UnlockResult{}, err
	}
	if err := audit(ctx, tx, actor.FamilyID, &actorID, "MAA_UNLOCKED", map[string]any{}); err != nil {
		return UnlockResult{}, err
	}
	if err := tx.Commit(ctx); err != nil {
		return UnlockResult{}, err
	}
	return UnlockResult{UnlockToken: token, ExpiresIn: int(auth.UnlockTTL.Seconds())}, nil
}

// UpdateMember updates displayName, phone and/or locale. Admins may update any
// member in their family; members may update themselves (checked by the handler).
// An empty phone string clears the saved number.
func (s *Service) UpdateMember(ctx context.Context, actor Actor, targetID uuid.UUID, displayName, locale, phone *string) (Member, error) {
	var fields []apperr.FieldError
	var newName, newLocale, newPhone string
	if displayName != nil {
		v := *displayName
		n, e := validName("displayName", v)
		if e != nil {
			fields = append(fields, e.Fields...)
		}
		newName = n
	}
	if locale != nil {
		l, e := validLocale(*locale)
		if e != nil {
			fields = append(fields, e.Fields...)
		}
		newLocale = l
	}
	if phone != nil {
		p, e := validPhone("phone", *phone)
		if e != nil {
			fields = append(fields, e.Fields...)
		}
		newPhone = p
	}
	if len(fields) > 0 {
		return Member{}, apperr.Validation(fields...)
	}

	tx, err := s.Pool.Begin(ctx)
	if err != nil {
		return Member{}, err
	}
	defer tx.Rollback(ctx) //nolint:errcheck

	m, err := scanMember(tx.QueryRow(ctx, `SELECT `+memberCols+` FROM members WHERE id = $1 AND family_id = $2 FOR UPDATE`, targetID, actor.FamilyID))
	if errors.Is(err, pgx.ErrNoRows) {
		return Member{}, apperr.NotFound("MEMBER_NOT_FOUND", "Member not found")
	}
	if err != nil {
		return Member{}, err
	}
	if m.Status == StatusRemoved {
		return Member{}, apperr.NotFound("MEMBER_NOT_FOUND", "Member not found")
	}
	changed := []string{}
	if displayName != nil {
		m.DisplayName = newName
		changed = append(changed, "displayName")
	}
	if locale != nil {
		m.Locale = newLocale
		changed = append(changed, "locale")
	}
	if phone != nil {
		m.Phone = newPhone
		changed = append(changed, "phone")
	}
	if len(changed) == 0 {
		return m, nil
	}
	if _, err := tx.Exec(ctx, `UPDATE members SET display_name = $1, locale = $2, phone = $3 WHERE id = $4`, m.DisplayName, m.Locale, m.Phone, m.ID); err != nil {
		return Member{}, err
	}
	version, err := bumpFamilyVersion(ctx, tx, actor.FamilyID)
	if err != nil {
		return Member{}, err
	}
	actorID := actor.MemberID
	if err := audit(ctx, tx, actor.FamilyID, &actorID, "MEMBER_UPDATED", map[string]any{"memberId": targetID.String(), "changed": changed}); err != nil {
		return Member{}, err
	}
	if err := emitEvent(ctx, tx, actor.FamilyID, "member.changed", &targetID, version, map[string]any{"memberId": targetID.String(), "changed": changed, "member": m}); err != nil {
		return Member{}, err
	}
	if err := tx.Commit(ctx); err != nil {
		return Member{}, err
	}
	return m, nil
}

// RemoveMember implements admin removal and non-protected self-leave (D-4).
// The device's tokens are revoked but the device key remains registrable so a
// removed protected member can be re-invited into another family.
func (s *Service) RemoveMember(ctx context.Context, actor Actor, targetID uuid.UUID) error {
	now := s.Clock.Now()
	tx, err := s.Pool.Begin(ctx)
	if err != nil {
		return err
	}
	defer tx.Rollback(ctx) //nolint:errcheck

	m, err := scanMember(tx.QueryRow(ctx, `SELECT `+memberCols+` FROM members WHERE id = $1 AND family_id = $2 FOR UPDATE`, targetID, actor.FamilyID))
	if errors.Is(err, pgx.ErrNoRows) {
		return apperr.NotFound("MEMBER_NOT_FOUND", "Member not found")
	}
	if err != nil {
		return err
	}
	if m.Status == StatusRemoved {
		return apperr.NotFound("MEMBER_NOT_FOUND", "Member not found")
	}
	isSelf := actor.MemberID == targetID
	if isSelf {
		if m.Role == RoleProtected {
			return apperr.Forbidden("FORBIDDEN", "Protected members cannot leave by themselves")
		}
		if m.Role == RoleAdmin {
			var otherAdmins int
			if err := tx.QueryRow(ctx, `
				SELECT count(*) FROM members
				WHERE family_id = $1 AND role = 'ADMIN' AND status = 'ACTIVE' AND id <> $2`,
				actor.FamilyID, targetID).Scan(&otherAdmins); err != nil {
				return err
			}
			if otherAdmins == 0 {
				return apperr.Conflict("LAST_ADMIN", "Transfer admin role before leaving")
			}
		}
	} else if actor.Role != RoleAdmin {
		return apperr.Forbidden("FORBIDDEN", "Only the family admin can remove other members")
	}

	if _, err := tx.Exec(ctx, `
		UPDATE members SET status = 'REMOVED', token_version = token_version + 1 WHERE id = $1`, targetID); err != nil {
		return err
	}
	// Keep the device and its (former) member token_version in lock-step so
	// outstanding access tokens fail the D-3 check immediately.
	if _, err := tx.Exec(ctx, `
		UPDATE devices SET token_version = token_version + 1 WHERE id = $1`, m.DeviceID); err != nil {
		return err
	}
	if _, err := tx.Exec(ctx, `
		UPDATE refresh_tokens SET revoked_at = $1 WHERE device_id = $2 AND revoked_at IS NULL`, now, m.DeviceID); err != nil {
		return err
	}
	if _, err := tx.Exec(ctx, `DELETE FROM auth_challenges WHERE device_id = $1`, m.DeviceID); err != nil {
		return err
	}
	version, err := bumpFamilyVersion(ctx, tx, actor.FamilyID)
	if err != nil {
		return err
	}
	actorID := actor.MemberID
	if err := audit(ctx, tx, actor.FamilyID, &actorID, "MEMBER_REMOVED", map[string]any{"memberId": targetID.String(), "role": m.Role, "self": isSelf}); err != nil {
		return err
	}
	if err := emitEvent(ctx, tx, actor.FamilyID, "member.changed", &targetID, version, map[string]any{"memberId": targetID.String(), "removed": true}); err != nil {
		return err
	}
	return tx.Commit(ctx)
}
