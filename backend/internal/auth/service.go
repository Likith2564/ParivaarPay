// Package auth implements device registration, challenge/response token
// exchange, rotating refresh tokens with reuse detection, DB-backed request
// authentication and admin PIN secret hashing (docs/BACKEND.md §2).
package auth

import (
	"context"
	"crypto/ecdsa"
	"crypto/elliptic"
	"crypto/rand"
	"crypto/sha256"
	"crypto/x509"
	"encoding/base64"
	"encoding/json"
	"errors"
	"strings"
	"time"

	"github.com/google/uuid"
	"github.com/jackc/pgx/v5"
	"github.com/jackc/pgx/v5/pgconn"
	"github.com/jackc/pgx/v5/pgxpool"

	"parivaarpay/internal/apperr"
	"parivaarpay/internal/platform/clock"
	"parivaarpay/internal/platform/ids"
)

const (
	ChallengeTTL      = 120 * time.Second
	MaxFieldLen       = 100
	SignatureMinBytes = 8
)

type Service struct {
	Pool   *pgxpool.Pool
	Clock  clock.Clock
	Tokens *TokenService
}

type queryRower interface {
	QueryRow(ctx context.Context, sql string, args ...any) pgx.Row
}

type TokenPair struct {
	AccessToken  string `json:"accessToken"`
	RefreshToken string `json:"refreshToken"`
	ExpiresIn    int    `json:"expiresIn"`
	TokenType    string `json:"tokenType"`
}

// Principal is the authenticated caller derived from DB state on each request.
type Principal struct {
	DeviceID     uuid.UUID
	HasMember    bool
	MemberID     uuid.UUID
	FamilyID     uuid.UUID
	Role         string
	Status       string
	TokenVersion int
}

type ctxKey struct{}

func WithPrincipal(ctx context.Context, p Principal) context.Context {
	return context.WithValue(ctx, ctxKey{}, p)
}

func PrincipalFrom(ctx context.Context) (Principal, bool) {
	p, ok := ctx.Value(ctxKey{}).(Principal)
	return p, ok
}

// ---------------------------------------------------------------------------
// Device registration (D-1)
// ---------------------------------------------------------------------------

type RegisterDeviceInput struct {
	PublicKey  string `json:"publicKey"`
	Platform   string `json:"platform"`
	Model      string `json:"model"`
	OSVersion  string `json:"osVersion"`
	AppVersion string `json:"appVersion"`
	Locale     string `json:"locale"`
}

type DeviceRegistration struct {
	DeviceID uuid.UUID
	Created  bool
}

func (s *Service) RegisterDevice(ctx context.Context, in RegisterDeviceInput) (DeviceRegistration, error) {
	var fields []apperr.FieldError
	if _, _, err := parsePublicKey(in.PublicKey); err != nil {
		fields = append(fields, apperr.FieldError{Field: "publicKey", Message: "must be base64 of a P-256 public key (65-byte raw point or SPKI)"})
	}
	if in.Platform != "android" && in.Platform != "ios" {
		fields = append(fields, apperr.FieldError{Field: "platform", Message: "must be android or ios"})
	}
	if len(in.Model) > MaxFieldLen {
		fields = append(fields, apperr.FieldError{Field: "model", Message: "too long"})
	}
	if len(in.OSVersion) > MaxFieldLen {
		fields = append(fields, apperr.FieldError{Field: "osVersion", Message: "too long"})
	}
	if len(in.AppVersion) > MaxFieldLen {
		fields = append(fields, apperr.FieldError{Field: "appVersion", Message: "too long"})
	}
	if len(fields) > 0 {
		return DeviceRegistration{}, apperr.Validation(fields...)
	}
	raw, _, _ := parsePublicKey(in.PublicKey)

	var existingID uuid.UUID
	var revokedAt *time.Time
	err := s.Pool.QueryRow(ctx, `SELECT id, revoked_at FROM devices WHERE public_key = $1`, raw).Scan(&existingID, &revokedAt)
	if err == nil {
		if revokedAt != nil {
			return DeviceRegistration{}, apperr.Forbidden("DEVICE_REVOKED", "This device has been revoked")
		}
		return DeviceRegistration{DeviceID: existingID, Created: false}, nil
	}
	if !errors.Is(err, pgx.ErrNoRows) {
		return DeviceRegistration{}, err
	}

	id := ids.New()
	_, err = s.Pool.Exec(ctx, `
		INSERT INTO devices (id, public_key, platform, model, os_version, app_version)
		VALUES ($1, $2, $3, NULLIF($4, ''), NULLIF($5, ''), NULLIF($6, ''))`,
		id, raw, in.Platform, in.Model, in.OSVersion, in.AppVersion)
	if err != nil {
		// Concurrent registration of the same key: return the existing device.
		if isUniqueViolation(err) {
			var rid uuid.UUID
			var rrev *time.Time
			if e := s.Pool.QueryRow(ctx, `SELECT id, revoked_at FROM devices WHERE public_key = $1`, raw).Scan(&rid, &rrev); e == nil {
				if rrev != nil {
					return DeviceRegistration{}, apperr.Forbidden("DEVICE_REVOKED", "This device has been revoked")
				}
				return DeviceRegistration{DeviceID: rid, Created: false}, nil
			}
		}
		return DeviceRegistration{}, err
	}
	return DeviceRegistration{DeviceID: id, Created: true}, nil
}

func parsePublicKey(b64 string) ([]byte, *ecdsa.PublicKey, error) {
	if len(b64) > 1024 {
		return nil, nil, errors.New("public key too long")
	}
	s := strings.TrimSpace(b64)
	raw, err := base64.StdEncoding.DecodeString(s)
	if err != nil {
		raw, err = base64.RawStdEncoding.DecodeString(s)
		if err != nil {
			return nil, nil, err
		}
	}
	// Canonical form: 65-byte uncompressed P-256 point (0x04 || X || Y).
	if len(raw) == 65 && raw[0] == 0x04 {
		x, y := elliptic.Unmarshal(elliptic.P256(), raw)
		if x == nil || y == nil {
			return nil, nil, errors.New("point is not on P-256")
		}
		return raw, &ecdsa.PublicKey{Curve: elliptic.P256(), X: x, Y: y}, nil
	}
	// Also accept base64 DER SubjectPublicKeyInfo (SPKI) carrying a P-256 key,
	// and canonicalize it to the raw uncompressed point. Private key material
	// is rejected.
	parsed, perr := x509.ParsePKIXPublicKey(raw)
	if perr != nil {
		return nil, nil, errors.New("must be a P-256 public key (65-byte raw point or SPKI)")
	}
	ecPub, ok := parsed.(*ecdsa.PublicKey)
	if !ok || ecPub.Curve != elliptic.P256() || ecPub.X == nil || ecPub.Y == nil {
		return nil, nil, errors.New("must be a P-256 public key")
	}
	canonical := elliptic.Marshal(elliptic.P256(), ecPub.X, ecPub.Y)
	if len(canonical) != 65 || canonical[0] != 0x04 {
		return nil, nil, errors.New("invalid P-256 public key")
	}
	return canonical, ecPub, nil
}

// ---------------------------------------------------------------------------
// Challenge / token exchange
// ---------------------------------------------------------------------------

func (s *Service) CreateChallenge(ctx context.Context, deviceID uuid.UUID) (nonce string, expiresAt time.Time, err error) {
	var revokedAt *time.Time
	err = s.Pool.QueryRow(ctx, `SELECT revoked_at FROM devices WHERE id = $1`, deviceID).Scan(&revokedAt)
	if errors.Is(err, pgx.ErrNoRows) {
		return "", time.Time{}, apperr.NotFound("DEVICE_NOT_FOUND", "Device not found")
	}
	if err != nil {
		return "", time.Time{}, err
	}
	if revokedAt != nil {
		return "", time.Time{}, apperr.Forbidden("DEVICE_REVOKED", "This device has been revoked")
	}

	nonceBytes := make([]byte, 32)
	if _, err := rand.Read(nonceBytes); err != nil {
		return "", time.Time{}, err
	}
	nonce = base64.RawURLEncoding.EncodeToString(nonceBytes)
	expiresAt = s.Clock.Now().Add(ChallengeTTL).UTC()

	tx, err := s.Pool.Begin(ctx)
	if err != nil {
		return "", time.Time{}, err
	}
	defer tx.Rollback(ctx) //nolint:errcheck
	if _, err := tx.Exec(ctx, `DELETE FROM auth_challenges WHERE device_id = $1`, deviceID); err != nil {
		return "", time.Time{}, err
	}
	if _, err := tx.Exec(ctx, `
		INSERT INTO auth_challenges (id, device_id, nonce_hash, expires_at)
		VALUES ($1, $2, $3, $4)`,
		ids.New(), deviceID, HashNonce([]byte(nonce)), expiresAt); err != nil {
		return "", time.Time{}, err
	}
	if err := tx.Commit(ctx); err != nil {
		return "", time.Time{}, err
	}
	return nonce, expiresAt, nil
}

// ChallengeMessage is the exact string hashed and signed by the device
// (SHA256withECDSA, ASN.1 DER signature, base64 in JSON) — see D-2.
func ChallengeMessage(nonce string, deviceID uuid.UUID) string {
	return nonce + "." + deviceID.String()
}

func (s *Service) ExchangeToken(ctx context.Context, deviceID uuid.UUID, nonce, signatureB64 string) (TokenPair, error) {
	if nonce == "" || len(nonce) > 256 || signatureB64 == "" {
		return TokenPair{}, apperr.Field("nonce", "nonce and signature are required")
	}
	now := s.Clock.Now()

	tx, err := s.Pool.Begin(ctx)
	if err != nil {
		return TokenPair{}, err
	}
	defer tx.Rollback(ctx) //nolint:errcheck

	var rawPub []byte
	var revokedAt *time.Time
	err = tx.QueryRow(ctx, `SELECT public_key, revoked_at FROM devices WHERE id = $1`, deviceID).Scan(&rawPub, &revokedAt)
	if errors.Is(err, pgx.ErrNoRows) {
		return TokenPair{}, apperr.Unauthorized("UNAUTHENTICATED", "Invalid authentication response")
	}
	if err != nil {
		return TokenPair{}, err
	}
	if revokedAt != nil {
		return TokenPair{}, apperr.Forbidden("DEVICE_REVOKED", "This device has been revoked")
	}
	x, y := elliptic.Unmarshal(elliptic.P256(), rawPub)
	if x == nil || y == nil {
		return TokenPair{}, apperr.Unauthorized("UNAUTHENTICATED", "Invalid authentication response")
	}
	pub := &ecdsa.PublicKey{Curve: elliptic.P256(), X: x, Y: y}
	sig, err := decodeSignature(signatureB64)
	if err != nil || len(sig) < SignatureMinBytes {
		return TokenPair{}, apperr.Unauthorized("INVALID_SIGNATURE", "Signature verification failed")
	}
	digest := sha256.Sum256([]byte(ChallengeMessage(nonce, deviceID)))
	if !ecdsa.VerifyASN1(pub, digest[:], sig) {
		return TokenPair{}, apperr.Unauthorized("INVALID_SIGNATURE", "Signature verification failed")
	}

	// Consume the challenge atomically; only one exchange can win.
	tag, err := tx.Exec(ctx, `
		UPDATE auth_challenges SET used_at = $1
		WHERE device_id = $2 AND nonce_hash = $3 AND used_at IS NULL AND expires_at > $1`,
		now, deviceID, HashNonce([]byte(nonce)))
	if err != nil {
		return TokenPair{}, err
	}
	if tag.RowsAffected() != 1 {
		return TokenPair{}, apperr.Unauthorized("CHALLENGE_INVALID", "Challenge is invalid, used or expired")
	}

	pair, err := s.issuePair(ctx, tx, deviceID, now)
	if err != nil {
		return TokenPair{}, err
	}
	if err := tx.Commit(ctx); err != nil {
		return TokenPair{}, err
	}
	return pair, nil
}

func decodeSignature(b64 string) ([]byte, error) {
	sig, err := base64.StdEncoding.DecodeString(b64)
	if err != nil {
		sig, err = base64.RawStdEncoding.DecodeString(b64)
	}
	return sig, err
}

func (s *Service) buildAccess(ctx context.Context, q queryRower, deviceID uuid.UUID, now time.Time) (string, *MemberClaims, error) {
	var m MemberClaims
	err := q.QueryRow(ctx, `
		SELECT id, family_id, role::text, token_version
		FROM members
		WHERE device_id = $1 AND status <> 'REMOVED'
		ORDER BY created_at DESC
		LIMIT 1`, deviceID).Scan(&m.MID, &m.FID, &m.Role, &m.TV)
	if err == nil {
		tok, err := s.Tokens.IssueAccess(deviceID, &m, now)
		return tok, &m, err
	}
	if !errors.Is(err, pgx.ErrNoRows) {
		return "", nil, err
	}
	var deviceTV int
	if err := q.QueryRow(ctx, `SELECT token_version FROM devices WHERE id = $1`, deviceID).Scan(&deviceTV); err != nil {
		return "", nil, err
	}
	tok, err := s.Tokens.IssueAccessForDevice(deviceID, deviceTV, now)
	return tok, nil, err
}

// issuePair creates a new access token + refresh token inside tx.
func (s *Service) issuePair(ctx context.Context, tx pgx.Tx, deviceID uuid.UUID, now time.Time) (TokenPair, error) {
	access, _, err := s.buildAccess(ctx, tx, deviceID, now)
	if err != nil {
		return TokenPair{}, err
	}
	plain, hash, err := NewRefreshToken()
	if err != nil {
		return TokenPair{}, err
	}
	_, err = tx.Exec(ctx, `
		INSERT INTO refresh_tokens (id, device_id, token_hash, expires_at)
		VALUES ($1, $2, $3, $4)`,
		ids.New(), deviceID, hash, now.Add(RefreshTTL))
	if err != nil {
		return TokenPair{}, err
	}
	return TokenPair{
		AccessToken:  access,
		RefreshToken: plain,
		ExpiresIn:    int(AccessTTL.Seconds()),
		TokenType:    "Bearer",
	}, nil
}

// Refresh rotates a refresh token with 60 s idempotent-retry grace and reuse
// detection (D-4).
func (s *Service) Refresh(ctx context.Context, plain string) (TokenPair, error) {
	if plain == "" || len(plain) > 256 {
		return TokenPair{}, apperr.Unauthorized("UNAUTHENTICATED", "Invalid refresh token")
	}
	now := s.Clock.Now()
	tx, err := s.Pool.Begin(ctx)
	if err != nil {
		return TokenPair{}, err
	}
	defer tx.Rollback(ctx) //nolint:errcheck

	var id, deviceID uuid.UUID
	var expiresAt time.Time
	var rotatedAt, revokedAt *time.Time
	var graceEnc []byte
	var replacedBy *uuid.UUID
	err = tx.QueryRow(ctx, `
		SELECT id, device_id, expires_at, rotated_at, revoked_at, grace_token_enc, replaced_by
		FROM refresh_tokens WHERE token_hash = $1 FOR UPDATE`, HashToken(plain)).
		Scan(&id, &deviceID, &expiresAt, &rotatedAt, &revokedAt, &graceEnc, &replacedBy)
	if errors.Is(err, pgx.ErrNoRows) {
		return TokenPair{}, apperr.Unauthorized("UNAUTHENTICATED", "Invalid refresh token")
	}
	if err != nil {
		return TokenPair{}, err
	}
	// D-4: a banned/revoked device gets 403 DEVICE_REVOKED on refresh even if
	// the presented token was also revoked.
	var deviceRevoked *time.Time
	err = tx.QueryRow(ctx, `SELECT revoked_at FROM devices WHERE id = $1`, deviceID).Scan(&deviceRevoked)
	if errors.Is(err, pgx.ErrNoRows) || (err == nil && deviceRevoked != nil) {
		return TokenPair{}, apperr.Forbidden("DEVICE_REVOKED", "This device has been revoked")
	}
	if err != nil {
		return TokenPair{}, err
	}
	if revokedAt != nil {
		return TokenPair{}, apperr.Unauthorized("UNAUTHENTICATED", "Invalid refresh token")
	}

	if rotatedAt != nil {
		// Retry within grace: return the same replacement pair.
		if now.Sub(*rotatedAt) <= GraceWindow && len(graceEnc) > 0 && replacedBy != nil {
			if gracePlain, derr := s.Tokens.DecryptGrace(graceEnc); derr == nil {
				var replRevoked, replRotated *time.Time
				var replExpires time.Time
				rerr := tx.QueryRow(ctx, `
					SELECT revoked_at, rotated_at, expires_at FROM refresh_tokens WHERE id = $1`, *replacedBy).
					Scan(&replRevoked, &replRotated, &replExpires)
				if rerr == nil && replRevoked == nil && replRotated == nil && replExpires.After(now) {
					access, _, aerr := s.buildAccess(ctx, tx, deviceID, now)
					if aerr != nil {
						return TokenPair{}, aerr
					}
					if cerr := tx.Commit(ctx); cerr != nil {
						return TokenPair{}, cerr
					}
					return TokenPair{
						AccessToken:  access,
						RefreshToken: gracePlain,
						ExpiresIn:    int(AccessTTL.Seconds()),
						TokenType:    "Bearer",
					}, nil
				}
			}
		}
		// Reuse outside grace (or unusable replacement): revoke device entirely.
		if _, err := tx.Exec(ctx, `UPDATE refresh_tokens SET revoked_at = $1 WHERE device_id = $2 AND revoked_at IS NULL`, now, deviceID); err != nil {
			return TokenPair{}, err
		}
		if _, err := tx.Exec(ctx, `UPDATE devices SET revoked_at = $1, token_version = token_version + 1 WHERE id = $2 AND revoked_at IS NULL`, now, deviceID); err != nil {
			return TokenPair{}, err
		}
		if _, err := tx.Exec(ctx, `UPDATE members SET token_version = token_version + 1 WHERE device_id = $1 AND status <> 'REMOVED'`, deviceID); err != nil {
			return TokenPair{}, err
		}
		_ = s.auditDeviceRevoked(ctx, tx, deviceID, now)
		if cerr := tx.Commit(ctx); cerr != nil {
			return TokenPair{}, cerr
		}
		return TokenPair{}, apperr.Unauthorized("TOKEN_REUSED", "Refresh token reuse detected; device revoked")
	}

	if !expiresAt.After(now) {
		return TokenPair{}, apperr.Unauthorized("TOKEN_EXPIRED", "Refresh token expired")
	}

	newPlain, newHash, err := NewRefreshToken()
	if err != nil {
		return TokenPair{}, err
	}
	newID := ids.New()
	if _, err := tx.Exec(ctx, `
		INSERT INTO refresh_tokens (id, device_id, token_hash, expires_at)
		VALUES ($1, $2, $3, $4)`,
		newID, deviceID, newHash, now.Add(RefreshTTL)); err != nil {
		return TokenPair{}, err
	}
	graceEnc, err = s.Tokens.EncryptGrace(newPlain)
	if err != nil {
		return TokenPair{}, err
	}
	if _, err := tx.Exec(ctx, `
		UPDATE refresh_tokens SET rotated_at = $1, replaced_by = $2, grace_token_enc = $3 WHERE id = $4`,
		now, newID, graceEnc, id); err != nil {
		return TokenPair{}, err
	}
	access, _, err := s.buildAccess(ctx, tx, deviceID, now)
	if err != nil {
		return TokenPair{}, err
	}
	if err := tx.Commit(ctx); err != nil {
		return TokenPair{}, err
	}
	return TokenPair{
		AccessToken:  access,
		RefreshToken: newPlain,
		ExpiresIn:    int(AccessTTL.Seconds()),
		TokenType:    "Bearer",
	}, nil
}

func (s *Service) auditDeviceRevoked(ctx context.Context, tx pgx.Tx, deviceID uuid.UUID, now time.Time) error {
	var familyID, memberID uuid.UUID
	err := tx.QueryRow(ctx, `
		SELECT family_id, id FROM members
		WHERE device_id = $1 AND status <> 'REMOVED'
		ORDER BY created_at DESC LIMIT 1`, deviceID).Scan(&familyID, &memberID)
	if errors.Is(err, pgx.ErrNoRows) {
		return nil
	}
	if err != nil {
		return err
	}
	details, _ := json.Marshal(map[string]any{"reason": "REFRESH_TOKEN_REUSED"})
	_, err = tx.Exec(ctx, `
		INSERT INTO audit_log (family_id, actor_id, action, details)
		VALUES ($1, NULL, 'DEVICE_REVOKED', $2)`, familyID, details)
	_ = now
	return err
}

// ---------------------------------------------------------------------------
// Authentication middleware support (D-3)
// ---------------------------------------------------------------------------

func (s *Service) Authenticate(ctx context.Context, rawToken string) (Principal, error) {
	claims, err := s.Tokens.ParseAccess(rawToken, s.Clock.Now())
	if err != nil {
		return Principal{}, apperr.Unauthorized("UNAUTHENTICATED", "Invalid or expired access token")
	}
	deviceID, err := uuid.Parse(claims.Subject)
	if err != nil {
		return Principal{}, apperr.Unauthorized("UNAUTHENTICATED", "Invalid or expired access token")
	}
	var revokedAt *time.Time
	var deviceTV int
	err = s.Pool.QueryRow(ctx, `SELECT revoked_at, token_version FROM devices WHERE id = $1`, deviceID).Scan(&revokedAt, &deviceTV)
	if errors.Is(err, pgx.ErrNoRows) {
		return Principal{}, apperr.Unauthorized("UNAUTHENTICATED", "Invalid or expired access token")
	}
	if err != nil {
		return Principal{}, err
	}
	if revokedAt != nil {
		return Principal{}, apperr.Forbidden("DEVICE_REVOKED", "This device has been revoked")
	}
	p := Principal{DeviceID: deviceID}
	if claims.MID == nil && claims.FID == nil {
		// Pre-membership token: D-3 checks the device row.
		if claims.TV != deviceTV {
			return Principal{}, apperr.Unauthorized("TOKEN_STALE", "Access token is stale; refresh and retry")
		}
		return p, nil
	}
	if claims.MID == nil || claims.FID == nil {
		return Principal{}, apperr.Unauthorized("UNAUTHENTICATED", "Invalid access token claims")
	}
	// Resolve the membership before the version check so a removed member (or
	// a family hard-delete) reports UNAUTHENTICATED rather than TOKEN_STALE.
	var role, status string
	var familyID uuid.UUID
	var memberTV int
	err = s.Pool.QueryRow(ctx, `
		SELECT family_id, role::text, status::text, token_version
		FROM members WHERE id = $1 AND device_id = $2`, *claims.MID, deviceID).
		Scan(&familyID, &role, &status, &memberTV)
	if errors.Is(err, pgx.ErrNoRows) || status == "REMOVED" {
		return Principal{}, apperr.Unauthorized("UNAUTHENTICATED", "Membership is no longer valid")
	}
	if err != nil {
		return Principal{}, err
	}
	// D-3: token_version is shared by the device row and its active member row
	// (both are bumped together on role/status change and on device revocation),
	// so the tv claim must match both.
	if claims.TV != deviceTV || familyID != *claims.FID || claims.TV != memberTV {
		return Principal{}, apperr.Unauthorized("TOKEN_STALE", "Access token is stale; refresh and retry")
	}
	p.HasMember = true
	p.MemberID = *claims.MID
	p.FamilyID = familyID
	p.Role = role
	p.Status = status
	p.TokenVersion = memberTV
	return p, nil
}

// ConsumeUnlock validates a Maa-mode unlock token and marks its jti used. It
// must be called inside the transaction of the sensitive action it authorizes
// (D-11). A token is single-use and bound to the device and member.
func (s *Service) ConsumeUnlock(ctx context.Context, tx pgx.Tx, deviceID, memberID uuid.UUID, raw string) error {
	now := s.Clock.Now()
	claims, err := s.Tokens.ParseUnlock(raw, now)
	if err != nil {
		return apperr.Unauthorized("INVALID_UNLOCK_TOKEN", "Unlock token is invalid or expired")
	}
	if claims.Subject != deviceID.String() || claims.MID != memberID {
		return apperr.Unauthorized("INVALID_UNLOCK_TOKEN", "Unlock token is invalid or expired")
	}
	jti, err := uuid.Parse(claims.ID)
	if err != nil {
		return apperr.Unauthorized("INVALID_UNLOCK_TOKEN", "Unlock token is invalid or expired")
	}
	tag, err := tx.Exec(ctx, `
		UPDATE unlock_tokens SET used_at = $1
		WHERE jti = $2 AND device_id = $3 AND member_id = $4
		  AND used_at IS NULL AND expires_at > $1`,
		now, jti, deviceID, memberID)
	if err != nil {
		return err
	}
	if tag.RowsAffected() != 1 {
		return apperr.Unauthorized("INVALID_UNLOCK_TOKEN", "Unlock token is invalid or expired")
	}
	return nil
}

func isUniqueViolation(err error) bool {
	var pgErr *pgconn.PgError
	return errors.As(err, &pgErr) && pgErr.Code == "23505"
}
