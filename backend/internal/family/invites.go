package family

import (
	"context"
	"crypto/rand"
	"encoding/base64"
	"errors"
	"time"

	"github.com/google/uuid"
	"github.com/jackc/pgx/v5"
	"github.com/jackc/pgx/v5/pgconn"

	"parivaarpay/internal/apperr"
	"parivaarpay/internal/auth"
	"parivaarpay/internal/platform/ids"
)

func limitForRole(role string) int {
	if role == RoleProtected {
		return MaxProtectedMembers
	}
	return MaxApproverMembers
}

func countMembersForRole(ctx context.Context, tx pgx.Tx, familyID uuid.UUID, role string) (int, error) {
	var n int
	err := tx.QueryRow(ctx, `
		SELECT count(*) FROM members
		WHERE family_id = $1 AND role::text = $2 AND status IN ('ACTIVE', 'PENDING_CONFIRMATION')`,
		familyID, role).Scan(&n)
	return n, err
}

// CreateInviteTx creates a single-use 24 h invite (D-15). Caller must run it
// inside idem.Do so the Idempotency-Key and invite creation share a tx.
func (s *Service) CreateInviteTx(ctx context.Context, tx pgx.Tx, actor Actor, role string) (InviteResult, error) {
	if role != RoleApprover && role != RoleProtected {
		return InviteResult{}, apperr.Field("role", "must be APPROVER or PROTECTED")
	}
	if err := lockFamily(ctx, tx, actor.FamilyID); err != nil {
		return InviteResult{}, err
	}
	n, err := countMembersForRole(ctx, tx, actor.FamilyID, role)
	if err != nil {
		return InviteResult{}, err
	}
	if n >= limitForRole(role) {
		return InviteResult{}, apperr.Conflict("MEMBER_LIMIT_REACHED", "Family already has the maximum number of members with this role")
	}
	var open int
	err = tx.QueryRow(ctx, `
		SELECT count(*) FROM invites
		WHERE family_id = $1 AND role::text = $2 AND redeemed_at IS NULL AND expires_at > $3`,
		actor.FamilyID, role, s.Clock.Now()).Scan(&open)
	if err != nil {
		return InviteResult{}, err
	}
	if open >= MaxOpenInvites {
		return InviteResult{}, apperr.Conflict("INVITE_LIMIT_REACHED", "Too many open invites for this role")
	}

	raw := make([]byte, 16)
	if _, err := rand.Read(raw); err != nil {
		return InviteResult{}, err
	}
	token := base64.RawURLEncoding.EncodeToString(raw)
	now := s.Clock.Now()
	inviteID := ids.New()
	expires := now.Add(InviteTTL)
	if _, err := tx.Exec(ctx, `
		INSERT INTO invites (id, family_id, role, token_hash, created_by, expires_at)
		VALUES ($1, $2, $3::member_role, $4, $5, $6)`,
		inviteID, actor.FamilyID, role, auth.HashToken(token), actor.MemberID, expires); err != nil {
		return InviteResult{}, err
	}
	actorID := actor.MemberID
	if err := audit(ctx, tx, actor.FamilyID, &actorID, "MEMBER_INVITED", map[string]any{"role": role, "inviteId": inviteID.String()}); err != nil {
		return InviteResult{}, err
	}
	return InviteResult{
		InviteID:  inviteID,
		Role:      role,
		Token:     token,
		URL:       s.BaseURL + "/i/" + token,
		ExpiresAt: expires,
	}, nil
}

// RedeemInviteTx redeems an invite on the authenticated device and creates a
// PENDING_CONFIRMATION member. The admin must confirm before the member is
// ACTIVE (F-FAM-03, §12.4 #1). Runs inside idem.Do.
func (s *Service) RedeemInviteTx(ctx context.Context, tx pgx.Tx, deviceID uuid.UUID, token, displayName, localeIn string) (RedeemResult, error) {
	var fields []apperr.FieldError
	name, e := validName("displayName", displayName)
	if e != nil {
		fields = append(fields, e.Fields...)
	}
	loc := "en"
	if localeIn != "" {
		var le *apperr.Error
		loc, le = validLocale(localeIn)
		if le != nil {
			fields = append(fields, le.Fields...)
		}
	}
	if len(fields) > 0 {
		return RedeemResult{}, apperr.Validation(fields...)
	}
	if token == "" || len(token) > 128 {
		return RedeemResult{}, apperr.NotFound("INVITE_INVALID", "Invite is invalid")
	}
	now := s.Clock.Now()

	// Serialize per device so two concurrent redeems cannot both win.
	var devID uuid.UUID
	var deviceTV int
	err := tx.QueryRow(ctx, `SELECT id, token_version FROM devices WHERE id = $1 AND revoked_at IS NULL FOR UPDATE`, deviceID).Scan(&devID, &deviceTV)
	if errors.Is(err, pgx.ErrNoRows) {
		return RedeemResult{}, apperr.Forbidden("DEVICE_REVOKED", "This device has been revoked")
	}
	if err != nil {
		return RedeemResult{}, err
	}
	var existing int
	if err := tx.QueryRow(ctx, `SELECT count(*) FROM members WHERE device_id = $1 AND status <> 'REMOVED'`, deviceID).Scan(&existing); err != nil {
		return RedeemResult{}, err
	}
	if existing > 0 {
		return RedeemResult{}, apperr.Conflict("ALREADY_IN_FAMILY", "This device already belongs to a family")
	}

	var inviteID, familyID uuid.UUID
	var role string
	var expiresAt time.Time
	var redeemedAt *time.Time
	err = tx.QueryRow(ctx, `
		SELECT id, family_id, role::text, expires_at, redeemed_at
		FROM invites WHERE token_hash = $1 FOR UPDATE`, auth.HashToken(token)).
		Scan(&inviteID, &familyID, &role, &expiresAt, &redeemedAt)
	if errors.Is(err, pgx.ErrNoRows) {
		return RedeemResult{}, apperr.NotFound("INVITE_INVALID", "Invite is invalid")
	}
	if err != nil {
		return RedeemResult{}, err
	}
	if redeemedAt != nil {
		return RedeemResult{}, apperr.Conflict("INVITE_ALREADY_REDEEMED", "Invite has already been used")
	}
	if !expiresAt.After(now) {
		return RedeemResult{}, apperr.New(410, "INVITE_EXPIRED", "Invite has expired")
	}
	if err := lockFamily(ctx, tx, familyID); err != nil {
		return RedeemResult{}, err
	}

	n, err := countMembersForRole(ctx, tx, familyID, role)
	if err != nil {
		return RedeemResult{}, err
	}
	if n >= limitForRole(role) {
		return RedeemResult{}, apperr.Conflict("MEMBER_LIMIT_REACHED", "Family already has the maximum number of members with this role")
	}

	memberID := ids.New()
	m := Member{}
	err = tx.QueryRow(ctx, `
		INSERT INTO members (id, family_id, device_id, role, status, display_name, phone, locale, token_version)
		VALUES ($1, $2, $3, $4::member_role, 'PENDING_CONFIRMATION', $5, '', $6, $7)
		RETURNING `+memberCols, memberID, familyID, deviceID, role, name, loc, deviceTV).Scan(
		&m.ID, &m.FamilyID, &m.DeviceID, &m.Role, &m.Status, &m.DisplayName, &m.Phone, &m.Locale, &m.CreatedAt)
	if err != nil {
		return RedeemResult{}, err
	}
	if _, err := tx.Exec(ctx, `UPDATE invites SET redeemed_by = $1, redeemed_at = $2 WHERE id = $3`, memberID, now, inviteID); err != nil {
		return RedeemResult{}, err
	}
	actorID := memberID
	if err := audit(ctx, tx, familyID, &actorID, "MEMBER_JOINED_PENDING", map[string]any{"role": role, "inviteId": inviteID.String()}); err != nil {
		return RedeemResult{}, err
	}
	version, err := bumpFamilyVersion(ctx, tx, familyID)
	if err != nil {
		return RedeemResult{}, err
	}
	if err := emitEvent(ctx, tx, familyID, "member.changed", &memberID, version, map[string]any{"memberId": memberID.String(), "pending": true, "member": m}); err != nil {
		return RedeemResult{}, err
	}
	access, err := s.Tokens.IssueAccess(deviceID, &auth.MemberClaims{
		MID: memberID, FID: familyID, Role: role, TV: deviceTV,
	}, now)
	if err != nil {
		return RedeemResult{}, err
	}
	return RedeemResult{Member: m, AccessToken: access, ExpiresIn: int(auth.AccessTTL.Seconds())}, nil
}

// ConfirmMember activates a pending member (admin only, enforced by handler).
func (s *Service) ConfirmMember(ctx context.Context, actor Actor, targetID uuid.UUID) (Member, error) {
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
	if m.Status != StatusPending {
		return Member{}, apperr.Conflict("INVALID_TRANSITION", "Member is not pending confirmation")
	}
	if _, err := tx.Exec(ctx, `UPDATE members SET status = 'ACTIVE' WHERE id = $1`, targetID); err != nil {
		return Member{}, err
	}
	m.Status = StatusActive
	actorID := actor.MemberID
	if err := audit(ctx, tx, actor.FamilyID, &actorID, "MEMBER_CONFIRMED", map[string]any{"memberId": targetID.String(), "role": m.Role}); err != nil {
		return Member{}, err
	}
	version, err := bumpFamilyVersion(ctx, tx, actor.FamilyID)
	if err != nil {
		return Member{}, err
	}
	if err := emitEvent(ctx, tx, actor.FamilyID, "member.changed", &targetID, version, map[string]any{"memberId": targetID.String(), "confirmed": true, "member": m}); err != nil {
		return Member{}, err
	}
	if err := tx.Commit(ctx); err != nil {
		return Member{}, err
	}
	return m, nil
}

func isUniqueViolation(err error) bool {
	var pgErr *pgconn.PgError
	return errors.As(err, &pgErr) && pgErr.Code == "23505"
}
