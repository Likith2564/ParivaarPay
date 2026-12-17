package auth

import (
	"crypto/aes"
	"crypto/cipher"
	"crypto/ed25519"
	"crypto/rand"
	"crypto/sha256"
	"encoding/base64"
	"encoding/hex"
	"errors"
	"fmt"
	"time"

	"github.com/golang-jwt/jwt/v5"
	"github.com/google/uuid"
)

const (
	jwtIssuer   = "parivaarpay"
	accessAud   = "parivaarpay-api"
	unlockAud   = "parivaarpay-unlock"
	issuerName  = "parivaarpay"
	AccessTTL   = 15 * time.Minute
	RefreshTTL  = 30 * 24 * time.Hour
	UnlockTTL   = 5 * time.Minute
	GraceWindow = 60 * time.Second
)

// MemberClaims carries membership context embedded in an access token. It is
// a hint only: authorization always reads the current DB row (D-3).
type MemberClaims struct {
	MID  uuid.UUID
	FID  uuid.UUID
	Role string
	TV   int
}

type AccessClaims struct {
	jwt.RegisteredClaims
	MID  *uuid.UUID `json:"mid,omitempty"`
	FID  *uuid.UUID `json:"fid,omitempty"`
	Role string     `json:"role,omitempty"`
	TV   int        `json:"tv"`
}

type UnlockClaims struct {
	jwt.RegisteredClaims
	MID   uuid.UUID `json:"mid"`
	FID   uuid.UUID `json:"fid"`
	Scope string    `json:"scope"`
}

type TokenService struct {
	priv     ed25519.PrivateKey
	pub      ed25519.PublicKey
	graceKey [32]byte
}

func NewTokenService(seed []byte) (*TokenService, error) {
	if len(seed) != ed25519.SeedSize {
		return nil, fmt.Errorf("auth: seed must be %d bytes", ed25519.SeedSize)
	}
	priv := ed25519.NewKeyFromSeed(seed)
	pub := priv.Public().(ed25519.PublicKey)
	// Separate AES-256-GCM key for refresh grace-token encryption.
	h := sha256.New()
	h.Write([]byte("parivaarpay-refresh-grace-v1|"))
	h.Write(seed)
	var gk [32]byte
	copy(gk[:], h.Sum(nil))
	return &TokenService{priv: priv, pub: pub, graceKey: gk}, nil
}

// IssueAccess creates a 15-minute EdDSA access JWT. member is nil for devices
// that have not joined a family yet.
func (t *TokenService) IssueAccess(deviceID uuid.UUID, member *MemberClaims, now time.Time) (string, error) {
	claims := AccessClaims{
		RegisteredClaims: jwt.RegisteredClaims{
			Issuer:    jwtIssuer,
			Subject:   deviceID.String(),
			Audience:  jwt.ClaimStrings{accessAud},
			ExpiresAt: jwt.NewNumericDate(now.Add(AccessTTL)),
			IssuedAt:  jwt.NewNumericDate(now),
			ID:        uuid.NewString(),
		},
	}
	if member != nil {
		mid, fid := member.MID, member.FID
		claims.MID, claims.FID = &mid, &fid
		claims.Role = member.Role
		claims.TV = member.TV
	} else {
		claims.TV = 1
	}
	tok := jwt.NewWithClaims(jwt.SigningMethodEdDSA, claims)
	return tok.SignedString(t.priv)
}

// IssueAccessForDevice is like IssueAccess with an explicit token version for
// pre-membership devices.
func (t *TokenService) IssueAccessForDevice(deviceID uuid.UUID, tv int, now time.Time) (string, error) {
	claims := AccessClaims{
		RegisteredClaims: jwt.RegisteredClaims{
			Issuer:    jwtIssuer,
			Subject:   deviceID.String(),
			Audience:  jwt.ClaimStrings{accessAud},
			ExpiresAt: jwt.NewNumericDate(now.Add(AccessTTL)),
			IssuedAt:  jwt.NewNumericDate(now),
			ID:        uuid.NewString(),
		},
		TV: tv,
	}
	tok := jwt.NewWithClaims(jwt.SigningMethodEdDSA, claims)
	return tok.SignedString(t.priv)
}

func (t *TokenService) ParseAccess(raw string, now time.Time) (*AccessClaims, error) {
	claims := &AccessClaims{}
	_, err := jwt.ParseWithClaims(raw, claims, func(tok *jwt.Token) (any, error) {
		if tok.Method.Alg() != jwt.SigningMethodEdDSA.Alg() {
			return nil, errors.New("unexpected signing method")
		}
		return t.pub, nil
	}, jwt.WithValidMethods([]string{"EdDSA"}), jwt.WithIssuer(jwtIssuer), jwt.WithAudience(accessAud),
		jwt.WithTimeFunc(func() time.Time { return now }))
	if err != nil {
		return nil, err
	}
	if _, err := uuid.Parse(claims.Subject); err != nil {
		return nil, errors.New("invalid subject")
	}
	if claims.ID == "" || claims.TV <= 0 || claims.ExpiresAt == nil {
		return nil, errors.New("missing required claims")
	}
	return claims, nil
}

// IssueUnlock creates a short-lived, single-use admin-unlock token for Maa mode.
func (t *TokenService) IssueUnlock(deviceID, memberID, familyID uuid.UUID, now time.Time) (jti uuid.UUID, token string, err error) {
	jti = uuid.New()
	claims := UnlockClaims{
		RegisteredClaims: jwt.RegisteredClaims{
			Issuer:    jwtIssuer,
			Subject:   deviceID.String(),
			Audience:  jwt.ClaimStrings{unlockAud},
			ExpiresAt: jwt.NewNumericDate(now.Add(UnlockTTL)),
			IssuedAt:  jwt.NewNumericDate(now),
			ID:        jti.String(),
		},
		MID:   memberID,
		FID:   familyID,
		Scope: "maa_unlock",
	}
	tok := jwt.NewWithClaims(jwt.SigningMethodEdDSA, claims)
	signed, err := tok.SignedString(t.priv)
	if err != nil {
		return uuid.Nil, "", err
	}
	return jti, signed, nil
}

func (t *TokenService) ParseUnlock(raw string, now time.Time) (*UnlockClaims, error) {
	claims := &UnlockClaims{}
	_, err := jwt.ParseWithClaims(raw, claims, func(tok *jwt.Token) (any, error) {
		if tok.Method.Alg() != jwt.SigningMethodEdDSA.Alg() {
			return nil, errors.New("unexpected signing method")
		}
		return t.pub, nil
	}, jwt.WithValidMethods([]string{"EdDSA"}), jwt.WithIssuer(jwtIssuer), jwt.WithAudience(unlockAud),
		jwt.WithTimeFunc(func() time.Time { return now }))
	if err != nil {
		return nil, err
	}
	if claims.Scope != "maa_unlock" || claims.ID == "" || claims.ExpiresAt == nil {
		return nil, errors.New("invalid unlock token")
	}
	return claims, nil
}

// NewRefreshToken returns a high-entropy opaque refresh token and its SHA-256 hex hash.
func NewRefreshToken() (plain, hash string, err error) {
	b := make([]byte, 32)
	if _, err := rand.Read(b); err != nil {
		return "", "", err
	}
	plain = base64.RawURLEncoding.EncodeToString(b)
	return plain, HashToken(plain), nil
}

func HashToken(plain string) string {
	h := sha256.Sum256([]byte(plain))
	return hex.EncodeToString(h[:])
}

func HashNonce(nonce []byte) []byte {
	h := sha256.Sum256(nonce)
	return h[:]
}

// EncryptGrace encrypts the replacement refresh token for the 60 s grace window.
func (t *TokenService) EncryptGrace(plain string) ([]byte, error) {
	block, err := aes.NewCipher(t.graceKey[:])
	if err != nil {
		return nil, err
	}
	gcm, err := cipher.NewGCM(block)
	if err != nil {
		return nil, err
	}
	nonce := make([]byte, gcm.NonceSize())
	if _, err := rand.Read(nonce); err != nil {
		return nil, err
	}
	return gcm.Seal(nonce, nonce, []byte(plain), nil), nil
}

func (t *TokenService) DecryptGrace(enc []byte) (string, error) {
	block, err := aes.NewCipher(t.graceKey[:])
	if err != nil {
		return "", err
	}
	gcm, err := cipher.NewGCM(block)
	if err != nil {
		return "", err
	}
	if len(enc) < gcm.NonceSize() {
		return "", errors.New("invalid ciphertext")
	}
	nonce, ct := enc[:gcm.NonceSize()], enc[gcm.NonceSize():]
	pt, err := gcm.Open(nil, nonce, ct, nil)
	if err != nil {
		return "", err
	}
	return string(pt), nil
}
