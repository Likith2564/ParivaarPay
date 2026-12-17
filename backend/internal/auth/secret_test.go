package auth

import (
	"strings"
	"testing"
)

func TestArgon2idHashAndVerify(t *testing.T) {
	hash, err := HashSecret("123456")
	if err != nil {
		t.Fatalf("hash: %v", err)
	}
	if !strings.HasPrefix(hash, "argon2id$v=19$m=65536,t=2,p=1$") {
		t.Fatalf("unexpected hash encoding: %q", hash)
	}
	if ok, err := VerifySecret(hash, "123456"); err != nil || !ok {
		t.Fatalf("verify correct: ok=%v err=%v", ok, err)
	}
	if ok, err := VerifySecret(hash, "654321"); err != nil || ok {
		t.Fatalf("verify wrong: ok=%v err=%v", ok, err)
	}
	// Salt is random per hash.
	hash2, err := HashSecret("123456")
	if err != nil {
		t.Fatalf("hash2: %v", err)
	}
	if hash == hash2 {
		t.Fatal("two hashes of the same secret must differ (random salt)")
	}
	if ok, _ := VerifySecret(hash2, "123456"); !ok {
		t.Fatal("hash2 did not verify")
	}
}

func TestVerifySecretMalformed(t *testing.T) {
	for _, bad := range []string{
		"",
		"plain",
		"bcrypt$v=19$m=65536,t=2,p=1$c2FsdA$aGFzaA",
		"argon2id$v=18$m=65536,t=2,p=1$c2FsdA$aGFzaA",
		"argon2id$v=19$garbage$c2FsdA$aGFzaA",
		"argon2id$v=19$m=65536,t=2,p=1$!!!$aGFzaA",
		"argon2id$v=19$m=65536,t=2,p=1$c2FsdA$!!!",
	} {
		if _, err := VerifySecret(bad, "x"); err == nil {
			t.Errorf("expected error for malformed hash %q", bad)
		}
	}
}

func TestRecoveryCodeFormatAndNormalize(t *testing.T) {
	display, normalized, err := GenerateRecoveryCode()
	if err != nil {
		t.Fatalf("generate: %v", err)
	}
	groups := strings.Split(display, "-")
	if len(groups) != 6 {
		t.Fatalf("display %q: want 6 groups", display)
	}
	for _, g := range groups {
		if len(g) != 4 {
			t.Fatalf("display %q: group %q length %d", display, g, len(g))
		}
	}
	if len(normalized) != 24 {
		t.Fatalf("normalized length = %d, want 24", len(normalized))
	}
	if strings.ReplaceAll(display, "-", "") != normalized {
		t.Fatalf("display %q does not match normalized %q", display, normalized)
	}
	if !isCrockfordStr(normalized) {
		t.Fatalf("normalized %q has non-Crockford chars", normalized)
	}
	if got := NormalizeRecoveryCode(strings.ToLower(display)); got != normalized {
		t.Fatalf("normalize lower+display = %q, want %q", got, normalized)
	}
	// Crockford ambiguity mappings and separators.
	if got := NormalizeRecoveryCode(" abcd-efgh ijkl mnop qrst uvwx "); got != "ABCDEFGH1JK1MN0PQRSTUVWX" {
		t.Fatalf("normalize ambiguous = %q", got)
	}
	// Two codes differ with overwhelming probability.
	d2, n2, err := GenerateRecoveryCode()
	if err != nil {
		t.Fatalf("generate2: %v", err)
	}
	if d2 == display || n2 == normalized {
		t.Fatal("recovery codes should be random")
	}
}

func isCrockfordStr(s string) bool {
	for _, r := range s {
		if !strings.ContainsRune(crockford, r) {
			return false
		}
	}
	return true
}
