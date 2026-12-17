package auth

import (
	"testing"
	"time"

	"github.com/google/uuid"
)

func testSeed() []byte {
	seed := make([]byte, 32)
	for i := range seed {
		seed[i] = byte(i + 1)
	}
	return seed
}

func TestAccessTokenRoundTrip(t *testing.T) {
	ts, err := NewTokenService(testSeed())
	if err != nil {
		t.Fatalf("new: %v", err)
	}
	now := time.Date(2026, 12, 8, 10, 0, 0, 0, time.UTC)
	device := uuid.New()
	mid, fid := uuid.New(), uuid.New()

	raw, err := ts.IssueAccess(device, &MemberClaims{MID: mid, FID: fid, Role: "ADMIN", TV: 3}, now)
	if err != nil {
		t.Fatalf("issue: %v", err)
	}
	claims, err := ts.ParseAccess(raw, now)
	if err != nil {
		t.Fatalf("parse: %v", err)
	}
	if claims.Subject != device.String() || claims.MID == nil || *claims.MID != mid || claims.FID == nil || *claims.FID != fid {
		t.Fatalf("unexpected claims: %+v", claims)
	}
	if claims.Role != "ADMIN" || claims.TV != 3 || claims.ID == "" {
		t.Fatalf("unexpected claims: %+v", claims)
	}
	if got := claims.ExpiresAt.Sub(now); got != AccessTTL {
		t.Fatalf("expires in %v, want %v", got, AccessTTL)
	}

	// Pre-membership token has no mid/fid.
	rawPre, err := ts.IssueAccessForDevice(device, 1, now)
	if err != nil {
		t.Fatalf("issue pre: %v", err)
	}
	pre, err := ts.ParseAccess(rawPre, now)
	if err != nil {
		t.Fatalf("parse pre: %v", err)
	}
	if pre.MID != nil || pre.FID != nil || pre.TV != 1 {
		t.Fatalf("unexpected pre-membership claims: %+v", pre)
	}

	// Expired token rejected.
	old, err := ts.IssueAccess(device, &MemberClaims{MID: mid, FID: fid, Role: "ADMIN", TV: 1}, now.Add(-16*time.Minute))
	if err != nil {
		t.Fatalf("issue old: %v", err)
	}
	if _, err := ts.ParseAccess(old, now); err == nil {
		t.Fatal("expired access token should be rejected")
	}

	// Token signed by another key is rejected.
	otherSeed := testSeed()
	otherSeed[0] ^= 0xff
	other, _ := NewTokenService(otherSeed)
	if _, err := other.ParseAccess(raw, now); err == nil {
		t.Fatal("token from another key should be rejected")
	}

	// Tampering rejected.
	if _, err := ts.ParseAccess(raw[:len(raw)-2]+"xx", now); err == nil {
		t.Fatal("tampered token should be rejected")
	}
}

func TestUnlockTokenRoundTrip(t *testing.T) {
	ts, err := NewTokenService(testSeed())
	if err != nil {
		t.Fatalf("new: %v", err)
	}
	now := time.Date(2026, 12, 8, 10, 0, 0, 0, time.UTC)
	device, member, family := uuid.New(), uuid.New(), uuid.New()
	jti, raw, err := ts.IssueUnlock(device, member, family, now)
	if err != nil {
		t.Fatalf("issue unlock: %v", err)
	}
	claims, err := ts.ParseUnlock(raw, now)
	if err != nil {
		t.Fatalf("parse unlock: %v", err)
	}
	if claims.Subject != device.String() || claims.MID != member || claims.FID != family || claims.Scope != "maa_unlock" || claims.ID != jti.String() {
		t.Fatalf("unexpected unlock claims: %+v", claims)
	}
	if got := claims.ExpiresAt.Sub(now); got != UnlockTTL {
		t.Fatalf("unlock ttl = %v, want %v", got, UnlockTTL)
	}
	// An access token is not an unlock token (different audience).
	access, _ := ts.IssueAccess(device, nil, now)
	if _, err := ts.ParseUnlock(access, now); err == nil {
		t.Fatal("access token accepted as unlock token")
	}
	// Unlock token is not an access token.
	if _, err := ts.ParseAccess(raw, now); err == nil {
		t.Fatal("unlock token accepted as access token")
	}
	// Expired unlock token.
	_, expired, _ := ts.IssueUnlock(device, member, family, now.Add(-6*time.Minute))
	if _, err := ts.ParseUnlock(expired, now); err == nil {
		t.Fatal("expired unlock token should be rejected")
	}
}

func TestGraceEncryption(t *testing.T) {
	ts, err := NewTokenService(testSeed())
	if err != nil {
		t.Fatalf("new: %v", err)
	}
	enc, err := ts.EncryptGrace("refresh-secret")
	if err != nil {
		t.Fatalf("encrypt: %v", err)
	}
	plain, err := ts.DecryptGrace(enc)
	if err != nil || plain != "refresh-secret" {
		t.Fatalf("decrypt = %q, %v", plain, err)
	}
	// Nonce is random: same plaintext gives different ciphertext.
	enc2, _ := ts.EncryptGrace("refresh-secret")
	if string(enc) == string(enc2) {
		t.Fatal("grace ciphertext should use random nonces")
	}
	if _, err := ts.DecryptGrace(enc[:len(enc)-1]); err == nil {
		t.Fatal("truncated ciphertext should fail authentication")
	}
	otherSeed := testSeed()
	otherSeed[0] ^= 0xff
	other, _ := NewTokenService(otherSeed)
	if _, err := other.DecryptGrace(enc); err == nil {
		t.Fatal("another service should not decrypt grace token")
	}
}

func TestRefreshTokenEntropyAndHash(t *testing.T) {
	a, ha, err := NewRefreshToken()
	if err != nil {
		t.Fatalf("new: %v", err)
	}
	b, hb, err := NewRefreshToken()
	if err != nil {
		t.Fatalf("new: %v", err)
	}
	if a == b || ha == hb {
		t.Fatal("refresh tokens must be unique")
	}
	if HashToken(a) != ha {
		t.Fatal("hash mismatch")
	}
	if len(ha) != 64 {
		t.Fatalf("hash hex length = %d, want 64", len(ha))
	}
}
