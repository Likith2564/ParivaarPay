package request

import (
	"context"
	"crypto/rand"
	"encoding/json"
	"errors"
	"regexp"
	"sort"
	"strings"
	"time"
	"unicode/utf8"

	"github.com/google/uuid"
	"github.com/jackc/pgx/v5"
	"github.com/jackc/pgx/v5/pgxpool"

	"parivaarpay/internal/apperr"
	"parivaarpay/internal/platform/clock"
	"parivaarpay/internal/platform/ids"
	"parivaarpay/internal/platform/pagination"
	"parivaarpay/internal/risk"
)

var (
	vpaRE    = regexp.MustCompile(`^[a-zA-Z0-9.\-_]{2,256}@[a-zA-Z]{2,64}$`)
	crock32  = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"
	statuses = map[string]bool{
		StatusPending: true, StatusApproving: true, StatusPaid: true, StatusFailed: true,
		StatusUnconfirmed: true, StatusDeclined: true, StatusExpired: true, StatusCancelled: true,
	}
)

type Service struct {
	Pool  *pgxpool.Pool
	Clock clock.Clock
}

const baseSelect = `
SELECT r.id, r.short_id, r.family_id, r.requester_id, r.payee_vpa, r.payee_name, r.payee_mcc,
       r.is_merchant, r.shop_id, r.amount_paise, r.qr_source, r.context,
       r.risk_score, r.risk_level::text, r.risk_reasons, r.risk_engine_ver,
       r.cosign_required, r.status::text, r.version,
       r.lock_holder_id, mh.display_name, r.locked_at, r.lock_expires_at, r.launched_at,
       r.cosigned_by, r.decided_by, r.decline_reason_code, r.decline_note,
       r.upi_txn_ref, r.upi_raw_response, r.created_at, r.expires_at, r.updated_at
FROM payment_requests r
LEFT JOIN members mh ON mh.id = r.lock_holder_id`

func scanView(row pgx.Row) (View, error) {
	var v View
	var ctxRaw, reasonsRaw []byte
	err := row.Scan(
		&v.ID, &v.ShortID, &v.FamilyID, &v.RequesterID, &v.PayeeVPA, &v.PayeeName, &v.PayeeMCC,
		&v.IsMerchant, &v.ShopID, &v.AmountPaise, &v.QRSource, &ctxRaw,
		&v.RiskScore, &v.RiskLevel, &reasonsRaw, &v.RiskEngineVersion,
		&v.CosignRequired, &v.Status, &v.Version,
		&v.LockHolderID, &v.LockHolderName, &v.LockedAt, &v.LockExpiresAt, &v.LaunchedAt,
		&v.CosignedBy, &v.DecidedBy, &v.DeclineReasonCode, &v.DeclineNote,
		&v.UpiTxnRef, &v.UpiRawResponse, &v.CreatedAt, &v.ExpiresAt, &v.UpdatedAt,
	)
	if err != nil {
		return View{}, err
	}
	if len(ctxRaw) > 0 {
		_ = json.Unmarshal(ctxRaw, &v.Context)
	}
	v.ContextCapturedAt = v.Context.CapturedAt
	if len(reasonsRaw) > 0 {
		_ = json.Unmarshal(reasonsRaw, &v.RiskReasons)
	}
	if v.RiskReasons == nil {
		v.RiskReasons = []risk.Reason{}
	}
	// Derive the D-8 hard gate and limitedChecks from stored factual data.
	for _, r := range v.RiskReasons {
		switch r.Code {
		case risk.CodeScreenShareApp, risk.CodeInternationalCall, risk.CodeUnknownCallLong:
			v.Gated = true
		}
	}
	v.LimitedChecks = limitedFromPermissions(v.Context.Permissions)
	return v, nil
}

func limitedFromPermissions(p risk.Permissions) []string {
	out := make([]string, 0, 3)
	if !p.CallScreening {
		out = append(out, "callScreening")
	}
	if !p.UsageAccess {
		out = append(out, "usageAccess")
	}
	if !p.NotificationAccess {
		out = append(out, "notificationAccess")
	}
	return out
}

func getViewTx(ctx context.Context, tx pgx.Tx, reqID, familyID uuid.UUID) (View, error) {
	v, err := scanView(tx.QueryRow(ctx, baseSelect+` WHERE r.id = $1 AND r.family_id = $2`, reqID, familyID))
	if errors.Is(err, pgx.ErrNoRows) {
		return View{}, apperr.NotFound("NOT_FOUND", "Request not found")
	}
	return v, err
}

func emitEvent(ctx context.Context, tx pgx.Tx, familyID uuid.UUID, eventType string, entityID *uuid.UUID, version int, data any) error {
	raw, err := json.Marshal(data)
	if err != nil {
		return err
	}
	_, err = tx.Exec(ctx, `
		INSERT INTO events_outbox (family_id, event_type, entity_id, version, payload)
		VALUES ($1, $2, $3, $4, $5)`, familyID, eventType, entityID, version, raw)
	return err
}

func audit(ctx context.Context, tx pgx.Tx, familyID uuid.UUID, actorID *uuid.UUID, action string, details map[string]any) error {
	if details == nil {
		details = map[string]any{}
	}
	raw, err := json.Marshal(details)
	if err != nil {
		return err
	}
	_, err = tx.Exec(ctx, `
		INSERT INTO audit_log (family_id, actor_id, action, details)
		VALUES ($1, $2, $3, $4)`, familyID, actorID, action, raw)
	return err
}

// shortID generates 8 Crockford base32 characters from 5 random bytes.
func shortID() (string, error) {
	b := make([]byte, 5)
	if _, err := rand.Read(b); err != nil {
		return "", err
	}
	var bits uint64
	for _, x := range b {
		bits = bits<<8 | uint64(x)
	}
	out := make([]byte, 8)
	for i := 7; i >= 0; i-- {
		out[i] = crock32[bits&0x1f]
		bits >>= 5
	}
	return string(out), nil
}

func cleanOptString(p *string, max int) *string {
	if p == nil {
		return nil
	}
	v := strings.TrimSpace(*p)
	if v == "" {
		return nil
	}
	if len([]rune(v)) > max {
		v = string([]rune(v)[:max])
	}
	return &v
}

// CreateTx inserts a new PENDING request inside the caller's idempotency
// transaction (D-5, D-7). Only an ACTIVE PROTECTED member may create requests.
func (s *Service) CreateTx(ctx context.Context, tx pgx.Tx, actor Actor, in CreateInput, idemKey string) (View, error) {
	now := s.Clock.Now()

	var dbRole, dbStatus string
	err := tx.QueryRow(ctx, `SELECT role::text, status::text FROM members WHERE id = $1 AND family_id = $2`,
		actor.MemberID, actor.FamilyID).Scan(&dbRole, &dbStatus)
	if errors.Is(err, pgx.ErrNoRows) {
		return View{}, apperr.Unauthorized("UNAUTHENTICATED", "Membership not found")
	}
	if err != nil {
		return View{}, err
	}
	if dbStatus != StatusActive {
		return View{}, apperr.Forbidden("FORBIDDEN", "Membership is not active")
	}
	if dbRole != RoleProtected {
		return View{}, apperr.Forbidden("FORBIDDEN", "Only protected members can create payment requests")
	}

	var maxAmount int64
	var cosignThreshold *int64
	err = tx.QueryRow(ctx, `SELECT max_amount_paise, cosign_threshold_paise FROM family_rules WHERE family_id = $1`, actor.FamilyID).
		Scan(&maxAmount, &cosignThreshold)
	if errors.Is(err, pgx.ErrNoRows) {
		return View{}, apperr.NotFound("NOT_FOUND", "Family rules not found")
	}
	if err != nil {
		return View{}, err
	}

	var fields []apperr.FieldError
	vpa := strings.TrimSpace(in.PayeeVPA)
	if !vpaRE.MatchString(vpa) {
		fields = append(fields, apperr.FieldError{Field: "payeeVpa", Message: "must be a valid UPI ID like name@bank"})
	}
	if in.AmountPaise < MinAmountPaise {
		fields = append(fields, apperr.FieldError{Field: "amountPaise", Message: "must be at least 100 paise"})
	} else if in.AmountPaise > maxAmount {
		fields = append(fields, apperr.FieldError{Field: "amountPaise", Message: "exceeds the family maximum amount"})
	}
	qrSource := strings.ToUpper(strings.TrimSpace(in.QRSource))
	switch qrSource {
	case QRCamera, QRImage, QRSavedShop:
	default:
		fields = append(fields, apperr.FieldError{Field: "qrSource", Message: "must be CAMERA, IMAGE or SAVED_SHOP"})
	}
	snapshot := in.Snapshot
	if snapshot.QRSource == "" {
		snapshot.QRSource = qrSource
	}
	if verr := risk.ValidateSnapshot(snapshot, now); verr != nil {
		if strings.Contains(verr.Error(), "capturedAt: outside") {
			return View{}, apperr.Unprocessable("SNAPSHOT_STALE", "Safety snapshot is stale; recapture and retry")
		}
		fields = append(fields, apperr.FieldError{Field: "snapshot", Message: verr.Error()})
	}
	var shopID *uuid.UUID
	savedShop := false
	if in.ShopID != nil && strings.TrimSpace(*in.ShopID) != "" {
		parsed, perr := uuid.Parse(strings.TrimSpace(*in.ShopID))
		if perr != nil {
			fields = append(fields, apperr.FieldError{Field: "shopId", Message: "must be a valid shop id"})
		} else {
			var shopVPA string
			serr := tx.QueryRow(ctx, `
				SELECT vpa FROM shops WHERE id = $1 AND family_id = $2 AND for_member_id = $3`,
				parsed, actor.FamilyID, actor.MemberID).Scan(&shopVPA)
			if errors.Is(serr, pgx.ErrNoRows) || (serr == nil && !strings.EqualFold(strings.TrimSpace(shopVPA), vpa)) {
				fields = append(fields, apperr.FieldError{Field: "shopId", Message: "must reference a saved shop of the requester with the same VPA"})
			} else if serr != nil {
				return View{}, serr
			} else {
				shopID = &parsed
				savedShop = true
			}
		}
	}
	if len(fields) > 0 {
		return View{}, apperr.Validation(fields...)
	}
	if idemKey == "" {
		idemKey = ids.New().String()
	}

	// History for risk engine: 30-day paid stats for this requester and prior
	// paid requests in the family to this VPA.
	rows, qerr := tx.Query(ctx, `
		SELECT amount_paise FROM payment_requests
		WHERE requester_id = $1 AND status = 'PAID' AND created_at >= $2`,
		actor.MemberID, now.Add(-30*24*time.Hour))
	if qerr != nil {
		return View{}, qerr
	}
	var amounts []int64
	for rows.Next() {
		var a int64
		if err := rows.Scan(&a); err != nil {
			rows.Close()
			return View{}, err
		}
		amounts = append(amounts, a)
	}
	rows.Close()
	if err := rows.Err(); err != nil {
		return View{}, err
	}
	median := medianPaise(amounts)
	var paidBefore bool
	if err := tx.QueryRow(ctx, `
		SELECT EXISTS(SELECT 1 FROM payment_requests
			WHERE family_id = $1 AND lower(payee_vpa) = lower($2) AND status = 'PAID')`,
		actor.FamilyID, vpa).Scan(&paidBefore); err != nil {
		return View{}, err
	}
	res := risk.Evaluate(risk.Input{
		Snapshot:    snapshot,
		AmountPaise: in.AmountPaise,
		IsMerchant:  in.IsMerchant,
		QRSource:    qrSource,
		History: risk.History{
			PaidCount30d:         len(amounts),
			MedianAmountPaise30d: median,
			PaidBeforeByFamily:   paidBefore,
			SavedShop:            savedShop,
		},
	})

	cosignRequired := cosignThreshold != nil && in.AmountPaise >= *cosignThreshold
	expiresAt := now.Add(RequestTTL)
	ctxRaw, err := json.Marshal(snapshot)
	if err != nil {
		return View{}, err
	}
	reasonsRaw, err := json.Marshal(res.Reasons)
	if err != nil {
		return View{}, err
	}
	payeeName := cleanOptString(in.PayeeName, maxPayeeNameLen)
	payeeMCC := cleanOptString(in.PayeeMCC, maxPayeeMCCLen)

	var reqID uuid.UUID
	inserted := false
	for attempt := 0; attempt < 10; attempt++ {
		short, serr := shortID()
		if serr != nil {
			return View{}, serr
		}
		reqID = ids.New()
		tag, ierr := tx.Exec(ctx, `
			INSERT INTO payment_requests (
				id, short_id, family_id, requester_id, idempotency_key,
				payee_vpa, payee_name, payee_mcc, is_merchant, shop_id,
				amount_paise, qr_source, context,
				risk_score, risk_level, risk_reasons, risk_engine_ver,
				cosign_required, status, version, created_at, expires_at, updated_at)
			VALUES ($1, $2, $3, $4, $5, $6, $7, $8, $9, $10, $11, $12, $13,
			        $14, $15, $16, $17, $18, 'PENDING', 1, $19, $20, $19)
			ON CONFLICT (short_id) DO NOTHING`,
			reqID, short, actor.FamilyID, actor.MemberID, idemKey,
			vpa, payeeName, payeeMCC, in.IsMerchant, shopID,
			in.AmountPaise, qrSource, ctxRaw,
			res.Score, res.Level, reasonsRaw, res.EngineVersion,
			cosignRequired, now, expiresAt)
		if ierr != nil {
			return View{}, ierr
		}
		if tag.RowsAffected() == 1 {
			inserted = true
			break
		}
	}
	if !inserted {
		return View{}, errors.New("request: could not allocate unique short id")
	}

	actorID := actor.MemberID
	if err := audit(ctx, tx, actor.FamilyID, &actorID, "REQUEST_CREATED", map[string]any{
		"requestId": reqID.String(), "riskLevel": res.Level, "riskScore": res.Score,
	}); err != nil {
		return View{}, err
	}
	if err := emitEvent(ctx, tx, actor.FamilyID, "request.created", &reqID, 1, map[string]any{
		"requestId": reqID.String(), "status": StatusPending, "version": 1, "riskLevel": res.Level,
	}); err != nil {
		return View{}, err
	}
	return getViewTx(ctx, tx, reqID, actor.FamilyID)
}

func medianPaise(amounts []int64) int64 {
	if len(amounts) == 0 {
		return 0
	}
	sorted := append([]int64(nil), amounts...)
	sort.Slice(sorted, func(i, j int) bool { return sorted[i] < sorted[j] })
	n := len(sorted)
	if n%2 == 1 {
		return sorted[n/2]
	}
	return (sorted[n/2-1] + sorted[n/2]) / 2
}

// Get returns a request in the actor's family. Protected members may only see
// their own requests.
func (s *Service) Get(ctx context.Context, actor Actor, id uuid.UUID) (View, error) {
	v, err := scanView(s.Pool.QueryRow(ctx, baseSelect+` WHERE r.id = $1 AND r.family_id = $2`, id, actor.FamilyID))
	if errors.Is(err, pgx.ErrNoRows) {
		return View{}, apperr.NotFound("NOT_FOUND", "Request not found")
	}
	if err != nil {
		return View{}, err
	}
	if actor.Role == RoleProtected && v.RequesterID != actor.MemberID {
		return View{}, apperr.NotFound("NOT_FOUND", "Request not found")
	}
	return v, nil
}

// List returns requests newest-first with keyset pagination.
func (s *Service) List(ctx context.Context, actor Actor, f ListFilter) (ListResult, error) {
	if f.Status != "" && !statuses[f.Status] {
		return ListResult{}, apperr.Field("status", "unknown request status")
	}
	if f.Limit <= 0 {
		f.Limit = 50
	}
	if f.Limit > 100 {
		f.Limit = 100
	}
	where := []string{"r.family_id = $1"}
	args := []any{actor.FamilyID}
	add := func(cond string, v any) {
		args = append(args, v)
		where = append(where, strings.ReplaceAll(cond, "?", "$"+itoa(len(args))))
	}
	requester := f.RequesterID
	if actor.Role == RoleProtected {
		self := actor.MemberID
		requester = &self
	}
	if requester != nil {
		add("r.requester_id = ?", *requester)
	}
	if f.Status != "" {
		add("r.status::text = ?", f.Status)
	}
	if f.Cursor != "" {
		t, id, err := pagination.Decode(f.Cursor)
		if err != nil {
			return ListResult{}, apperr.Field("cursor", "invalid cursor")
		}
		args = append(args, t, id)
		where = append(where, "(r.created_at, r.id) < ($"+itoa(len(args)-1)+", $"+itoa(len(args))+")")
	}
	args = append(args, f.Limit+1)
	query := baseSelect + ` WHERE ` + strings.Join(where, " AND ") +
		` ORDER BY r.created_at DESC, r.id DESC LIMIT $` + itoa(len(args))
	rows, err := s.Pool.Query(ctx, query, args...)
	if err != nil {
		return ListResult{}, err
	}
	defer rows.Close()
	out := ListResult{Requests: []View{}}
	for rows.Next() {
		v, err := scanView(rows)
		if err != nil {
			return ListResult{}, err
		}
		if len(out.Requests) == f.Limit {
			last := out.Requests[len(out.Requests)-1]
			next := pagination.Encode(last.CreatedAt, last.ID)
			out.NextCursor = &next
			break
		}
		out.Requests = append(out.Requests, v)
	}
	if err := rows.Err(); err != nil {
		return ListResult{}, err
	}
	return out, nil
}

func itoa(n int) string {
	if n == 0 {
		return "0"
	}
	var b [20]byte
	i := len(b)
	for n > 0 {
		i--
		b[i] = byte('0' + n%10)
		n /= 10
	}
	return string(b[i:])
}

// sanitizeRawResponse strips control characters and truncates to 8 KiB.
func sanitizeRawResponse(s string) string {
	var b strings.Builder
	for _, r := range s {
		if r < 0x20 || r == 0x7f {
			if r == '\n' || r == '\t' {
				b.WriteByte(' ')
			}
			continue
		}
		b.WriteRune(r)
	}
	out := strings.ToValidUTF8(b.String(), "")
	if len(out) > maxRawResponse {
		out = out[:maxRawResponse]
		for !utf8.ValidString(out) && len(out) > 0 {
			out = out[:len(out)-1]
		}
	}
	return out
}
