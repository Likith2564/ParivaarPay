package request

import (
	"strings"
	"testing"
	"unicode/utf8"

	"parivaarpay/internal/risk"
)

func TestShortIDLengthAndAlphabet(t *testing.T) {
	seen := map[string]bool{}
	for i := 0; i < 50; i++ {
		id, err := shortID()
		if err != nil {
			t.Fatalf("shortID: %v", err)
		}
		if len(id) != 8 {
			t.Fatalf("shortID len=%d, want 8: %q", len(id), id)
		}
		for _, c := range id {
			if !strings.ContainsRune(crock32, c) {
				t.Fatalf("shortID %q contains non-Crockford char %q", id, c)
			}
		}
		seen[id] = true
	}
	if len(seen) < 45 {
		t.Fatalf("shortID entropy suspiciously low: %d unique of 50", len(seen))
	}
}

func TestMedianPaise(t *testing.T) {
	if got := medianPaise(nil); got != 0 {
		t.Fatalf("empty median=%d, want 0", got)
	}
	if got := medianPaise([]int64{500}); got != 500 {
		t.Fatalf("single median=%d", got)
	}
	if got := medianPaise([]int64{300, 100, 200}); got != 200 {
		t.Fatalf("odd median=%d, want 200", got)
	}
	if got := medianPaise([]int64{400, 100, 300, 200}); got != 250 {
		t.Fatalf("even median=%d, want 250", got)
	}
	// Input must not be mutated.
	in := []int64{3, 1, 2}
	_ = medianPaise(in)
	if in[0] != 3 || in[1] != 1 || in[2] != 2 {
		t.Fatalf("medianPaise mutated input: %v", in)
	}
}

func TestSanitizeRawResponse(t *testing.T) {
	out := sanitizeRawResponse("ok\x01\x02\nline\ttab\x7f")
	if strings.ContainsAny(out, "\x01\x02\x07\x7f") {
		t.Fatalf("control chars remain: %q", out)
	}
	if !strings.Contains(out, "ok") || !strings.Contains(out, "line") {
		t.Fatalf("content lost: %q", out)
	}
	long := sanitizeRawResponse(strings.Repeat("a", maxRawResponse+500))
	if len(long) != maxRawResponse {
		t.Fatalf("truncated len=%d, want %d", len(long), maxRawResponse)
	}
	// Multi-byte rune at the truncation boundary must not leave invalid UTF-8.
	multi := sanitizeRawResponse(strings.Repeat("é", maxRawResponse))
	if !utf8.ValidString(multi) || len(multi) > maxRawResponse {
		t.Fatalf("multi-byte truncation invalid: valid=%v len=%d", utf8.ValidString(multi), len(multi))
	}
}

func TestLimitedChecksFromPermissions(t *testing.T) {
	all := risk.Permissions{CallScreening: true, UsageAccess: true, NotificationAccess: true}
	if got := limitedFromPermissions(all); len(got) != 0 {
		t.Fatalf("all permissions limitedChecks=%v, want empty", got)
	}
	got := limitedFromPermissions(risk.Permissions{CallScreening: true})
	if strings.Join(got, ",") != "usageAccess,notificationAccess" {
		t.Fatalf("limitedChecks=%v", got)
	}
}
