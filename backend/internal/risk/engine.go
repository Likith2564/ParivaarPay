// Package risk implements the versioned, deterministic, explainable risk engine.
//
// Spec: docs/BACKEND.md §8 (D-8, D-9); PRODUCT.md §11.3. This package is pure:
// no DB, no HTTP, no clock access. Callers pass the snapshot and history.
package risk

import (
	"errors"
	"fmt"
	"math"
	"sort"
	"strings"
	"time"
)

const EngineVersion = "risk-v1"

const (
	LevelGreen  = "GREEN"
	LevelYellow = "YELLOW"
	LevelRed    = "RED"

	maxScore            = 100
	minValidDurationSec = 0
	maxValidDurationSec = 86400
	// SnapshotMaxSkew rejects stale or future-dated snapshots (D-9).
	SnapshotMaxSkew = 2 * time.Minute

	largeAmountPaise        = 1_000_000 // ₹10,000
	minHistoryForUnusual    = 5
	nightStartHour          = 22
	nightEndHour            = 5 // inclusive
	longCallThresholdSec    = 600
	veryLongCallThresholdSec = 1800
)

// Reason codes (stable API values; localized client-side).
const (
	CodeUnknownCall               = "UNKNOWN_CALL"
	CodeWhatsAppUnknownCall       = "WHATSAPP_UNKNOWN_CALL"
	CodeUnknownCallLong           = "UNKNOWN_CALL_LONG"
	CodeInternationalCall         = "INTERNATIONAL_CALL"
	CodeScreenShareApp            = "SCREEN_SHARE_APP"
	CodePersonNotShop             = "PERSON_NOT_SHOP"
	CodeNewPayee                  = "NEW_PAYEE"
	CodeAmountUnusual             = "AMOUNT_UNUSUAL"
	CodeLargeAmount               = "LARGE_AMOUNT"
	CodeNightTime                 = "NIGHT_TIME"
	CodeQRFromImage               = "QR_FROM_IMAGE"
	CodeVerifiedInstitutionCall   = "VERIFIED_INSTITUTION_CALL"
	CodeSavedShop                 = "SAVED_SHOP"
)

// Snapshot is the derived on-device safety context (PRODUCT.md §11.2).
// Nothing here is raw contacts, call logs or notification content.
type Snapshot struct {
	SnapshotVersion int         `json:"snapshotVersion"`
	CapturedAt      time.Time   `json:"capturedAt"`
	Call            CallInfo    `json:"call"`
	RecentApps      RecentApps  `json:"recentApps"`
	QRSource        string      `json:"qrSource"`
	DeviceLocalHour int         `json:"deviceLocalHour"`
	Permissions     Permissions `json:"permissions"`
}

type CallInfo struct {
	Active                   bool   `json:"active"`
	Channel                  string `json:"channel"` // PSTN | WHATSAPP | NONE | UNKNOWN
	CallerKnown              bool   `json:"callerKnown"`
	CallerCountry            string `json:"callerCountry"` // ISO-3166 alpha-2 from E.164 prefix only
	CallerIsVerifiedSeries   bool   `json:"callerIsVerifiedSeries"`
	DurationSec              int    `json:"durationSec"`
	MaskedNumber             string `json:"maskedNumber,omitempty"`
}

type RecentApps struct {
	ScreenShareAppInLast10Min bool `json:"screenShareAppInLast10Min"`
	PaymentAppInLast2Min      bool `json:"paymentAppInLast2Min"`
}

type Permissions struct {
	CallScreening      bool `json:"callScreening"`
	UsageAccess        bool `json:"usageAccess"`
	NotificationAccess bool `json:"notificationAccess"`
}

// History is server-side context supplied by the caller.
type History struct {
	PaidCount30d         int   `json:"paidCount30d"`
	MedianAmountPaise30d int64 `json:"medianAmountPaise30d"`
	PaidBeforeByFamily   bool  `json:"paidBeforeByFamily"`
	SavedShop            bool  `json:"savedShop"`
}

// Input is everything the engine needs for one evaluation.
type Input struct {
	Snapshot     Snapshot `json:"snapshot"`
	AmountPaise  int64    `json:"amountPaise"`
	IsMerchant   bool     `json:"isMerchant"`
	QRSource     string   `json:"qrSource"`
	History      History  `json:"history"`
}

type Reason struct {
	Code   string         `json:"code"`
	Points int            `json:"points"`
	Params map[string]any `json:"params,omitempty"`
}

type Result struct {
	EngineVersion string   `json:"engineVersion"`
	Score         int      `json:"score"`
	Level         string   `json:"level"`
	Reasons       []Reason `json:"reasons"`
	LimitedChecks []string `json:"limitedChecks"`
	Gated         bool     `json:"gated"`
}

// ValidateSnapshot checks the snapshot schema, bounds and freshness (D-9).
// Invalid or stale snapshots must be rejected by the caller (422), not scored.
func ValidateSnapshot(s Snapshot, now time.Time) error {
	if s.SnapshotVersion != 1 {
		return fmt.Errorf("snapshotVersion: unsupported version %d", s.SnapshotVersion)
	}
	if s.CapturedAt.IsZero() {
		return errors.New("capturedAt: required")
	}
	skew := now.Sub(s.CapturedAt)
	if skew > SnapshotMaxSkew || skew < -SnapshotMaxSkew {
		return errors.New("capturedAt: outside allowed ±2m freshness window")
	}
	switch s.Call.Channel {
	case "PSTN", "WHATSAPP", "NONE", "UNKNOWN":
	default:
		return fmt.Errorf("call.channel: invalid %q", s.Call.Channel)
	}
	if s.Call.DurationSec < minValidDurationSec || s.Call.DurationSec > maxValidDurationSec {
		return errors.New("call.durationSec: out of range")
	}
	if s.DeviceLocalHour < 0 || s.DeviceLocalHour > 23 {
		return errors.New("deviceLocalHour: out of range")
	}
	switch s.QRSource {
	case "CAMERA", "IMAGE", "SAVED_SHOP":
	default:
		return fmt.Errorf("qrSource: invalid %q", s.QRSource)
	}
	if c := s.Call.CallerCountry; c != "" && len(c) != 2 {
		return errors.New("call.callerCountry: must be ISO alpha-2 or empty")
	}
	return nil
}

// Evaluate computes score, level and reasons deterministically.
// Additive score is clamped to [0,100]. A hard gate (D-8) forces RED when
// screen-sharing, a long unknown call, or an international call is active,
// regardless of negative rules such as SAVED_SHOP.
func Evaluate(in Input) Result {
	var reasons []Reason
	score := 0
	add := func(code string, points int, params map[string]any) {
		reasons = append(reasons, Reason{Code: code, Points: points, Params: params})
		score += points
	}

	call := in.Snapshot.Call
	country := strings.ToUpper(strings.TrimSpace(call.CallerCountry))

	unknownCall := call.Active && !call.CallerKnown
	channel := strings.ToUpper(call.Channel)
	switch {
	case unknownCall && channel == "WHATSAPP":
		add(CodeWhatsAppUnknownCall, 30, nil)
		if call.DurationSec > longCallThresholdSec {
			pts := 10
			if call.DurationSec > veryLongCallThresholdSec {
				pts = 20
			}
			add(CodeUnknownCallLong, pts, map[string]any{"minutes": call.DurationSec / 60})
		}
	case unknownCall && channel == "PSTN":
		add(CodeUnknownCall, 30, nil)
		if call.DurationSec > longCallThresholdSec {
			pts := 10
			if call.DurationSec > veryLongCallThresholdSec {
				pts = 20
			}
			add(CodeUnknownCallLong, pts, map[string]any{"minutes": call.DurationSec / 60})
		}
	}

	international := call.Active && channel == "PSTN" && country != "" && country != "IN"
	if international {
		add(CodeInternationalCall, 25, map[string]any{"country": country})
	}

	if call.Active && channel == "PSTN" && unknownCall && call.CallerIsVerifiedSeries {
		add(CodeVerifiedInstitutionCall, -20, nil)
	}

	if in.Snapshot.RecentApps.ScreenShareAppInLast10Min {
		add(CodeScreenShareApp, 40, nil)
	}
	if !in.IsMerchant {
		add(CodePersonNotShop, 15, nil)
	}
	if !in.History.PaidBeforeByFamily {
		add(CodeNewPayee, 10, nil)
	}
	if in.History.PaidCount30d >= minHistoryForUnusual && in.History.MedianAmountPaise30d > 0 {
		median := in.History.MedianAmountPaise30d
		switch {
		case in.AmountPaise > 10*median:
			add(CodeAmountUnusual, 30, map[string]any{"multiple": round1(float64(in.AmountPaise) / float64(median))})
		case in.AmountPaise > 3*median:
			add(CodeAmountUnusual, 15, map[string]any{"multiple": round1(float64(in.AmountPaise) / float64(median))})
		}
	}
	if in.AmountPaise >= largeAmountPaise {
		add(CodeLargeAmount, 10, nil)
	}
	if in.Snapshot.DeviceLocalHour >= nightStartHour || in.Snapshot.DeviceLocalHour <= nightEndHour {
		add(CodeNightTime, 10, map[string]any{"hour": in.Snapshot.DeviceLocalHour})
	}
	if in.QRSource == "IMAGE" {
		add(CodeQRFromImage, 25, nil)
	}
	if in.History.SavedShop {
		add(CodeSavedShop, -20, nil)
	}

	score = clamp(score, 0, maxScore)

	sort.SliceStable(reasons, func(i, j int) bool {
		if reasons[i].Points != reasons[j].Points {
			return reasons[i].Points > reasons[j].Points
		}
		return reasons[i].Code < reasons[j].Code
	})
	if reasons == nil {
		reasons = []Reason{}
	}

	gated := in.Snapshot.RecentApps.ScreenShareAppInLast10Min ||
		(international) ||
		(unknownCall && (channel == "PSTN" || channel == "WHATSAPP") && call.DurationSec > longCallThresholdSec)

	level := LevelGreen
	switch {
	case gated:
		level = LevelRed
	case score >= 50:
		level = LevelRed
	case score >= 25:
		level = LevelYellow
	}

	limited := make([]string, 0, 3)
	if !in.Snapshot.Permissions.CallScreening {
		limited = append(limited, "callScreening")
	}
	if !in.Snapshot.Permissions.UsageAccess {
		limited = append(limited, "usageAccess")
	}
	if !in.Snapshot.Permissions.NotificationAccess {
		limited = append(limited, "notificationAccess")
	}

	return Result{
		EngineVersion: EngineVersion,
		Score:         score,
		Level:         level,
		Reasons:       reasons,
		LimitedChecks: limited,
		Gated:         gated,
	}
}

func clamp(v, lo, hi int) int {
	if v < lo {
		return lo
	}
	if v > hi {
		return hi
	}
	return v
}

func round1(f float64) float64 {
	return math.Round(f*10) / 10
}
