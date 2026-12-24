// Package family implements families, membership, invites, admin PIN unlock,
// member profile updates and saved shops (docs/BACKEND.md §3, D-14..D-17).
package family

import (
	"encoding/json"
	"regexp"
	"strings"
	"time"

	"github.com/google/uuid"

	"parivaarpay/internal/apperr"
)

const (
	RoleAdmin     = "ADMIN"
	RoleApprover  = "APPROVER"
	RoleProtected = "PROTECTED"

	StatusPending = "PENDING_CONFIRMATION"
	StatusActive  = "ACTIVE"
	StatusRemoved = "REMOVED"

	MaxProtectedMembers = 2
	MaxApproverMembers  = 5
	MaxOpenInvites      = 10
	InviteTTL           = 24 * time.Hour

	PINLockThreshold = 5
	PINLockDuration  = 15 * time.Minute
	DefaultMaxAmount = 1_000_000 // ₹10,000 in paise
)

var (
	pinRE    = regexp.MustCompile(`^\d{4,6}$`)
	localeRE = regexp.MustCompile(`^[a-z]{2,3}(-[A-Za-z0-9]{2,8})*$`)
	vpaRE    = regexp.MustCompile(`^[a-zA-Z0-9.\-_]{2,256}@[a-zA-Z]{2,64}$`)
	phoneRE  = regexp.MustCompile(`^\+?[0-9]{7,15}$`)
)

// Actor is the authenticated caller, resolved from DB on every request.
type Actor struct {
	MemberID uuid.UUID
	FamilyID uuid.UUID
	Role     string
}

type Family struct {
	ID            uuid.UUID `json:"id"`
	DisplayName   string    `json:"displayName"`
	FamilyVersion int       `json:"familyVersion"`
	CreatedAt     time.Time `json:"createdAt"`
}

type Member struct {
	ID          uuid.UUID `json:"id"`
	FamilyID    uuid.UUID `json:"familyId"`
	DeviceID    uuid.UUID `json:"deviceId"`
	Role        string    `json:"role"`
	Status      string    `json:"status"`
	DisplayName string    `json:"displayName"`
	Phone       string    `json:"phone"`
	Locale      string    `json:"locale"`
	CreatedAt   time.Time `json:"createdAt"`
}

type Rules struct {
	MaxAmountPaise       int64     `json:"maxAmountPaise"`
	CosignThresholdPaise *int64    `json:"cosignThresholdPaise"`
	CodeWordHint         *string   `json:"codeWordHint"`
	UpdatedAt            time.Time `json:"updatedAt"`
}

type FamilyView struct {
	Family          Family   `json:"family"`
	Rules           Rules    `json:"rules"`
	Members         []Member `json:"members"`
	PendingTransfer any      `json:"pendingTransfer"`
	PendingRecovery any      `json:"pendingRecovery"`
}

type CreateFamilyInput struct {
	DisplayName string `json:"displayName"`
	AdminName   string `json:"adminName"`
	AdminPin    string `json:"adminPin"`
	Locale      string `json:"locale"`
}

type CreateFamilyResult struct {
	Family       Family `json:"family"`
	Member       Member `json:"member"`
	RecoveryCode string `json:"recoveryCode"`
	AccessToken  string `json:"accessToken"`
	ExpiresIn    int    `json:"expiresIn"`
}

type InviteResult struct {
	InviteID  uuid.UUID `json:"inviteId"`
	Role      string    `json:"role"`
	Token     string    `json:"token"`
	URL       string    `json:"url"`
	ExpiresAt time.Time `json:"expiresAt"`
}

type RedeemResult struct {
	Member      Member `json:"member"`
	AccessToken string `json:"accessToken"`
	ExpiresIn   int    `json:"expiresIn"`
}

type Shop struct {
	ID          uuid.UUID `json:"id"`
	FamilyID    uuid.UUID `json:"familyId"`
	ForMemberID uuid.UUID `json:"forMemberId"`
	VPA         string    `json:"vpa"`
	PayeeName   *string   `json:"payeeName"`
	LocalLabel  *string   `json:"localLabel"`
	IsMerchant  *bool     `json:"isMerchant"`
	CreatedAt   time.Time `json:"createdAt"`
}

type CreateShopInput struct {
	ForMemberID string  `json:"forMemberId"`
	VPA         string  `json:"vpa"`
	PayeeName   *string `json:"payeeName"`
	LocalLabel  *string `json:"localLabel"`
	IsMerchant  *bool   `json:"isMerchant"`
}

type UpdateShopInput struct {
	VPA        *string `json:"vpa"`
	PayeeName  *string `json:"payeeName"`
	LocalLabel *string `json:"localLabel"`
	IsMerchant *bool   `json:"isMerchant"`
}

type UpdateRulesInput struct {
	MaxAmountPaise       *int64          `json:"maxAmountPaise"`
	CosignThresholdPaise json.RawMessage `json:"cosignThresholdPaise"`
	CodeWordHint         *string         `json:"codeWordHint"`
}

func validName(field, name string) (string, *apperr.Error) {
	name = strings.TrimSpace(name)
	if n := len([]rune(name)); n < 1 || n > 60 {
		return "", apperr.Field(field, "must be 1-60 characters")
	}
	return name, nil
}

func validLocale(loc string) (string, *apperr.Error) {
	loc = strings.TrimSpace(loc)
	if loc == "" {
		return "en", nil
	}
	if len(loc) > 15 || !localeRE.MatchString(loc) {
		return "", apperr.Field("locale", "must be a language tag like en, hi, ta-IN")
	}
	return loc, nil
}

func validPhone(field, raw string) (string, *apperr.Error) {
	repl := strings.NewReplacer(" ", "", "-", "", "(", "", ")", "", ".", "")
	s := repl.Replace(strings.TrimSpace(raw))
	if s == "" {
		return "", nil
	}
	if !phoneRE.MatchString(s) {
		return "", apperr.Field(field, "must be 7-15 digits, optionally starting with +")
	}
	return s, nil
}

func ValidVPA(vpa string) bool { return vpaRE.MatchString(vpa) }

func ValidatePIN(pin string) *apperr.Error {
	if !pinRE.MatchString(pin) {
		return apperr.Field("adminPin", "must be 4-6 digits")
	}
	return nil
}
