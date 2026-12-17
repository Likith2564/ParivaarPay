package auth

import (
	"crypto/rand"
	"crypto/subtle"
	"encoding/base64"
	"errors"
	"fmt"
	"strings"

	"golang.org/x/crypto/argon2"
)

// Argon2id parameters per docs/BACKEND.md D-11.
const (
	argonMemory  = 64 * 1024 // KiB
	argonTime    = 2
	argonThreads = 1
	argonKeyLen  = 32
	argonSaltLen = 16
)

// HashSecret hashes an admin PIN or recovery code with Argon2id.
func HashSecret(plain string) (string, error) {
	salt := make([]byte, argonSaltLen)
	if _, err := rand.Read(salt); err != nil {
		return "", err
	}
	key := argon2.IDKey([]byte(plain), salt, argonTime, argonMemory, argonThreads, argonKeyLen)
	return fmt.Sprintf("argon2id$v=%d$m=%d,t=%d,p=%d$%s$%s",
		argon2.Version, argonMemory, argonTime, argonThreads,
		base64.RawStdEncoding.EncodeToString(salt),
		base64.RawStdEncoding.EncodeToString(key),
	), nil
}

// VerifySecret checks plain against an encoded Argon2id hash in constant time.
func VerifySecret(encoded, plain string) (bool, error) {
	// argon2id$v=19$m=65536,t=2,p=1$<salt>$<hash>
	parts := strings.Split(encoded, "$")
	if len(parts) != 5 || parts[0] != "argon2id" {
		return false, errors.New("auth: invalid secret hash format")
	}
	var version int
	if _, err := fmt.Sscanf(parts[1], "v=%d", &version); err != nil || version != argon2.Version {
		return false, errors.New("auth: unsupported argon2 version")
	}
	var memory, time uint32
	var threads uint8
	if _, err := fmt.Sscanf(parts[2], "m=%d,t=%d,p=%d", &memory, &time, &threads); err != nil {
		return false, errors.New("auth: invalid argon2 params")
	}
	salt, err := base64.RawStdEncoding.DecodeString(parts[3])
	if err != nil {
		return false, errors.New("auth: invalid salt")
	}
	want, err := base64.RawStdEncoding.DecodeString(parts[4])
	if err != nil {
		return false, errors.New("auth: invalid hash")
	}
	got := argon2.IDKey([]byte(plain), salt, time, memory, threads, uint32(len(want)))
	return subtle.ConstantTimeCompare(got, want) == 1, nil
}

// dummyHash is verified when a member/family is not found so PIN verification
// takes similar time (reduces enumeration via timing).
var dummyHash = func() string {
	h, _ := HashSecret("000000")
	return h
}()

// BurnPINTime runs one Argon2id verification against a throwaway hash.
func BurnPINTime(plain string) { _, _ = VerifySecret(dummyHash, plain) }

// Crockford base32 alphabet (no I, L, O, U).
const crockford = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"

const recoveryBytes = 15 // 120 bits -> 24 chars -> 6 groups of 4

// GenerateRecoveryCode returns a human-typable recovery code and its normalized
// form. Format: XXXX-XXXX-XXXX-XXXX-XXXX-XXXX.
func GenerateRecoveryCode() (display, normalized string, err error) {
	b := make([]byte, recoveryBytes)
	if _, err := rand.Read(b); err != nil {
		return "", "", err
	}
	out := make([]byte, 0, 32)
	var buf uint32
	var bits uint
	for _, v := range b {
		buf = (buf << 8) | uint32(v)
		bits += 8
		for bits >= 5 {
			bits -= 5
			out = append(out, crockford[(buf>>bits)&31])
		}
	}
	if bits > 0 {
		out = append(out, crockford[(buf<<(5-bits))&31])
	}
	raw := string(out[:24])
	var groups []string
	for i := 0; i < len(raw); i += 4 {
		groups = append(groups, raw[i:i+4])
	}
	display = strings.Join(groups, "-")
	return display, raw, nil
}

// NormalizeRecoveryCode accepts user typing variations of a recovery code.
func NormalizeRecoveryCode(s string) string {
	s = strings.ToUpper(strings.TrimSpace(s))
	s = strings.NewReplacer("-", "", " ", "").Replace(s)
	// Crockford confusion rules.
	s = strings.NewReplacer("I", "1", "L", "1", "O", "0").Replace(s)
	return s
}
