package ratelimit

import (
	"testing"
	"time"
)

func TestBurstAndRefill(t *testing.T) {
	now := time.Date(2026, 12, 8, 10, 0, 0, 0, time.UTC)
	l := New(func() time.Time { return now })
	l.Configure("devices", 5, 10, time.Hour)

	for i := 0; i < 5; i++ {
		if ok, _ := l.Allow("devices", "1.2.3.4"); !ok {
			t.Fatalf("burst request %d denied", i+1)
		}
	}
	ok, retry := l.Allow("devices", "1.2.3.4")
	if ok {
		t.Fatal("6th request in burst allowed")
	}
	if retry < 1 || retry > 360 {
		t.Fatalf("retryAfter = %d, want between 1 and 360", retry)
	}
	// Another IP is independent.
	if ok, _ := l.Allow("devices", "5.6.7.8"); !ok {
		t.Fatal("other key denied")
	}
	// One token refills every 6 minutes (10/hour).
	now = now.Add(6*time.Minute + time.Second)
	if ok, _ := l.Allow("devices", "1.2.3.4"); !ok {
		t.Fatal("refilled token denied")
	}
	if ok, _ := l.Allow("devices", "1.2.3.4"); ok {
		t.Fatal("second refilled token allowed too early")
	}
}

func TestUnconfiguredAllows(t *testing.T) {
	l := New(nil)
	if ok, _ := l.Allow("unknown", "k"); !ok {
		t.Fatal("unconfigured limiter should allow")
	}
}
