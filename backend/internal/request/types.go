// Package request implements the payment request aggregate and its single
// state-machine transition function (docs/BACKEND.md §4, D-7; PRODUCT §11.1).
//
// All status changes MUST go through Transition (or CreateTx for the initial
// PENDING insert). No other package updates payment_requests.status.
package request

import (
	"time"

	"github.com/google/uuid"

	"parivaarpay/internal/risk"
)

const (
	StatusPending     = "PENDING"
	StatusApproving   = "APPROVING"
	StatusPaid        = "PAID"
	StatusFailed      = "FAILED"
	StatusUnconfirmed = "UNCONFIRMED"
	StatusDeclined    = "DECLINED"
	StatusExpired     = "EXPIRED"
	StatusCancelled   = "CANCELLED"

	RoleAdmin     = "ADMIN"
	RoleApprover  = "APPROVER"
	RoleProtected = "PROTECTED"

	StatusActive = "ACTIVE"

	QRCamera    = "CAMERA"
	QRImage     = "IMAGE"
	QRSavedShop = "SAVED_SHOP"

	RequestTTL      = 10 * time.Minute
	LockTTL         = 5 * time.Minute
	UnconfirmedTTL  = 24 * time.Hour
	MinAmountPaise  = 100
	maxDeclineNote  = 200
	maxTxnRefLen    = 200
	maxRawResponse  = 8 * 1024
	maxPayeeNameLen = 100
	maxPayeeMCCLen  = 16
)

// Decline reason codes (required enum on decline).
const (
	DeclineSuspicious     = "SUSPICIOUS"
	DeclineWrongAmount    = "WRONG_AMOUNT"
	DeclineNotRecognised  = "NOT_RECOGNISED"
	DeclineDuplicate      = "DUPLICATE"
	DeclineOther          = "OTHER"
	DeclineReasonCodeList = "SUSPICIOUS|WRONG_AMOUNT|NOT_RECOGNISED|DUPLICATE|OTHER"
)

type Action string

const (
	ActionCancel            Action = "cancel"
	ActionDecline           Action = "decline"
	ActionClaim             Action = "claim"
	ActionCosign            Action = "cosign"
	ActionLaunch            Action = "launch"
	ActionResult            Action = "result"
	ActionConfirm           Action = "confirm"
	ActionRelease           Action = "release"
	ActionLockExpire        Action = "lock_expire"
	ActionExpire            Action = "expire"
	ActionUnconfirmedExpire Action = "unconfirmed_expire"
)

// Actor is the authenticated caller. System actors are only valid for the
// scheduled job actions. Role/status are re-checked from the members row inside
// the transition transaction (D-3).
type Actor struct {
	MemberID uuid.UUID
	FamilyID uuid.UUID
	Role     string
	System   bool
}

// Payload carries action-specific input.
type Payload struct {
	DeclineReasonCode string
	DeclineNote       string
	Status            string
	TxnRef            string
	RawResponse       string
	WentThrough       *bool
}

// CreateInput is the POST /v1/requests body.
type CreateInput struct {
	PayeeVPA    string        `json:"payeeVpa"`
	PayeeName   *string       `json:"payeeName"`
	PayeeMCC    *string       `json:"payeeMcc"`
	IsMerchant  bool          `json:"isMerchant"`
	ShopID      *string       `json:"shopId"`
	AmountPaise int64         `json:"amountPaise"`
	QRSource    string        `json:"qrSource"`
	Snapshot    risk.Snapshot `json:"snapshot"`
}

// View is the API representation of a payment request.
type View struct {
	ID                uuid.UUID     `json:"id"`
	ShortID           string        `json:"shortId"`
	FamilyID          uuid.UUID     `json:"familyId"`
	RequesterID       uuid.UUID     `json:"requesterId"`
	PayeeVPA          string        `json:"payeeVpa"`
	PayeeName         *string       `json:"payeeName"`
	PayeeMCC          *string       `json:"payeeMcc"`
	IsMerchant        bool          `json:"isMerchant"`
	ShopID            *uuid.UUID    `json:"shopId"`
	AmountPaise       int64         `json:"amountPaise"`
	QRSource          string        `json:"qrSource"`
	Context           risk.Snapshot `json:"context"`
	ContextCapturedAt time.Time     `json:"contextCapturedAt"`
	Status            string        `json:"status"`
	Version           int           `json:"version"`
	RiskScore         int           `json:"riskScore"`
	RiskLevel         string        `json:"riskLevel"`
	RiskReasons       []risk.Reason `json:"riskReasons"`
	RiskEngineVersion string        `json:"riskEngineVersion"`
	Gated             bool          `json:"gated"`
	LimitedChecks     []string      `json:"limitedChecks"`
	CosignRequired    bool          `json:"cosignRequired"`
	CosignedBy        *uuid.UUID    `json:"cosignedBy"`
	LockHolderID      *uuid.UUID    `json:"lockHolderId"`
	LockHolderName    *string       `json:"lockHolderDisplayName"`
	LockedAt          *time.Time    `json:"lockedAt"`
	LockExpiresAt     *time.Time    `json:"lockExpiresAt"`
	LaunchedAt        *time.Time    `json:"launchedAt"`
	DecidedBy         *uuid.UUID    `json:"decidedBy"`
	DeclineReasonCode *string       `json:"declineReasonCode"`
	DeclineNote       *string       `json:"declineNote"`
	UpiTxnRef         *string       `json:"upiTxnRef"`
	UpiRawResponse    *string       `json:"upiRawResponse,omitempty"`
	CreatedAt         time.Time     `json:"createdAt"`
	ExpiresAt         time.Time     `json:"expiresAt"`
	UpdatedAt         time.Time     `json:"updatedAt"`
}

// ListFilter are the supported GET /v1/requests query parameters.
type ListFilter struct {
	Status      string
	RequesterID *uuid.UUID
	Cursor      string
	Limit       int
}

// ListResult is a page of requests.
type ListResult struct {
	Requests   []View  `json:"requests"`
	NextCursor *string `json:"nextCursor"`
}
