package risk

import (
	"encoding/json"
	"fmt"
	"os"
	"path/filepath"
	"reflect"
	"testing"
	"time"
)

// TestFixtures enforces the shared fixture contract: every JSON file in
// fixtures/risk/ must produce the expected score, level, ordered reasons,
// gating and limited-check list. A future Rust core must pass the same files.
func TestFixtures(t *testing.T) {
	dir := filepath.Join("..", "..", "..", "fixtures", "risk")
	entries, err := os.ReadDir(dir)
	if err != nil {
		t.Fatalf("read fixtures dir: %v", err)
	}
	if len(entries) == 0 {
		t.Fatal("no risk fixtures found")
	}
	for _, e := range entries {
		if e.IsDir() || filepath.Ext(e.Name()) != ".json" {
			continue
		}
		t.Run(e.Name(), func(t *testing.T) {
			raw, err := os.ReadFile(filepath.Join(dir, e.Name()))
			if err != nil {
				t.Fatal(err)
			}
			var f fixture
			if err := json.Unmarshal(raw, &f); err != nil {
				t.Fatalf("parse fixture: %v", err)
			}
			if f.EngineVersion != EngineVersion {
				t.Fatalf("fixture engineVersion %q != %q", f.EngineVersion, EngineVersion)
			}
			got := Evaluate(f.Input)
			if got.Score != f.Expected.Score {
				t.Errorf("score = %d, want %d (reasons: %+v)", got.Score, f.Expected.Score, got.Reasons)
			}
			if got.Level != f.Expected.Level {
				t.Errorf("level = %s, want %s", got.Level, f.Expected.Level)
			}
			if got.Gated != f.Expected.Gated {
				t.Errorf("gated = %v, want %v", got.Gated, f.Expected.Gated)
			}
			gotReasons := make([]string, len(got.Reasons))
			for i, r := range got.Reasons {
				gotReasons[i] = fmt.Sprintf("%s:%d", r.Code, r.Points)
			}
			wantReasons := make([]string, len(f.Expected.Reasons))
			for i, r := range f.Expected.Reasons {
				wantReasons[i] = fmt.Sprintf("%s:%d", r.Code, r.Points)
			}
			if !reflect.DeepEqual(gotReasons, wantReasons) {
				t.Errorf("reasons = %v, want %v", gotReasons, wantReasons)
			}
			wantLimited := f.Expected.LimitedChecks
			if wantLimited == nil {
				wantLimited = []string{}
			}
			if !reflect.DeepEqual(got.LimitedChecks, wantLimited) {
				t.Errorf("limitedChecks = %v, want %v", got.LimitedChecks, wantLimited)
			}
		})
	}
}

type fixture struct {
	Name          string `json:"name"`
	EngineVersion string `json:"engineVersion"`
	Input         Input  `json:"input"`
	Expected      struct {
		Score         int               `json:"score"`
		Level         string            `json:"level"`
		Reasons       []expectedReason  `json:"reasons"`
		LimitedChecks []string          `json:"limitedChecks"`
		Gated         bool              `json:"gated"`
	} `json:"expected"`
}

type expectedReason struct {
	Code   string `json:"code"`
	Points int    `json:"points"`
}

func validSnapshot() Snapshot {
	return Snapshot{
		SnapshotVersion: 1,
		CapturedAt:      time.Date(2026, 12, 8, 10, 0, 0, 0, time.UTC),
		Call: CallInfo{
			Active:  false,
			Channel: "NONE",
		},
		RecentApps:      RecentApps{},
		QRSource:        "CAMERA",
		DeviceLocalHour: 12,
		Permissions:     Permissions{CallScreening: true, UsageAccess: true, NotificationAccess: true},
	}
}

func TestValidateSnapshot(t *testing.T) {
	now := time.Date(2026, 12, 8, 10, 2, 0, 0, time.UTC)
	s := validSnapshot()
	if err := ValidateSnapshot(s, now); err != nil {
		t.Fatalf("valid snapshot rejected: %v", err)
	}

	cases := []struct {
		name   string
		mutate func(*Snapshot)
	}{
		{"bad version", func(s *Snapshot) { s.SnapshotVersion = 2 }},
		{"zero capturedAt", func(s *Snapshot) { s.CapturedAt = time.Time{} }},
		{"stale", func(s *Snapshot) { s.CapturedAt = now.Add(-3 * time.Minute) }},
		{"future", func(s *Snapshot) { s.CapturedAt = now.Add(3 * time.Minute) }},
		{"bad channel", func(s *Snapshot) { s.Call.Channel = "TELEGRAM" }},
		{"negative duration", func(s *Snapshot) { s.Call.DurationSec = -1 }},
		{"duration too long", func(s *Snapshot) { s.Call.DurationSec = 90000 }},
		{"bad hour", func(s *Snapshot) { s.DeviceLocalHour = 24 }},
		{"bad qr source", func(s *Snapshot) { s.QRSource = "GALLERY" }},
		{"bad country", func(s *Snapshot) { s.Call.CallerCountry = "IND" }},
	}
	for _, tc := range cases {
		t.Run(tc.name, func(t *testing.T) {
			s := validSnapshot()
			tc.mutate(&s)
			if err := ValidateSnapshot(s, now); err == nil {
				t.Fatalf("expected error for %s", tc.name)
			}
		})
	}
}

// Saved shop discount must never downgrade a gated scam situation (D-8).
func TestSavedShopCannotDowngradeGatedScam(t *testing.T) {
	s := validSnapshot()
	s.Call = CallInfo{Active: true, Channel: "PSTN", CallerKnown: false, CallerCountry: "IN", DurationSec: 38 * 60}
	s.DeviceLocalHour = 23
	res := Evaluate(Input{
		Snapshot:    s,
		AmountPaise: 500_000,
		IsMerchant:  true,
		QRSource:    "CAMERA",
		History:     History{PaidCount30d: 20, MedianAmountPaise30d: 200_000, PaidBeforeByFamily: true, SavedShop: true},
	})
	if res.Level != LevelRed {
		t.Fatalf("level = %s, want RED", res.Level)
	}
	if !res.Gated {
		t.Fatal("expected gated=true")
	}
}
