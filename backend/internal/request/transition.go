package request

import (
	"context"
	"errors"
	"strings"
	"time"

	"github.com/google/uuid"
	"github.com/jackc/pgx/v5"

	"parivaarpay/internal/apperr"
)

type reqRow struct {
	id                uuid.UUID
	familyID          uuid.UUID
	requesterID       uuid.UUID
	status            string
	version           int
	cosignRequired    bool
	cosignedBy        *uuid.UUID
	lockHolderID      *uuid.UUID
	lockedAt          *time.Time
	lockExpiresAt     *time.Time
	launchedAt        *time.Time
	expiresAt         time.Time
	updatedAt         time.Time
	declineReasonCode *string
	declineNote       *string
	upiTxnRef         *string
	upiRawResponse    *string
}

func isJobAction(a Action) bool {
	return a == ActionLockExpire || a == ActionExpire || a == ActionUnconfirmedExpire
}

func isTerminal(status string) bool {
	switch status {
	case StatusPaid, StatusFailed, StatusDeclined, StatusCancelled, StatusExpired:
		return true
	}
	return false
}

// Transition is the single function that owns every payment request state
// edge (docs/BACKEND.md §4, D-7). It must be called inside a transaction; the
// request row is locked FOR UPDATE. Callers commit/rollback.
func Transition(ctx context.Context, tx pgx.Tx, now time.Time, reqID uuid.UUID, action Action, actor Actor, p Payload) (View, error) {
	var r reqRow
	err := tx.QueryRow(ctx, `
		SELECT id, family_id, requester_id, status::text, version, cosign_required,
		       cosigned_by, lock_holder_id, locked_at, lock_expires_at, launched_at,
		       expires_at, updated_at, decline_reason_code, decline_note, upi_txn_ref, upi_raw_response
		FROM payment_requests WHERE id = $1 FOR UPDATE`, reqID).
		Scan(&r.id, &r.familyID, &r.requesterID, &r.status, &r.version, &r.cosignRequired,
			&r.cosignedBy, &r.lockHolderID, &r.lockedAt, &r.lockExpiresAt, &r.launchedAt,
			&r.expiresAt, &r.updatedAt, &r.declineReasonCode, &r.declineNote, &r.upiTxnRef, &r.upiRawResponse)
	if errors.Is(err, pgx.ErrNoRows) {
		return View{}, apperr.NotFound("NOT_FOUND", "Request not found")
	}
	if err != nil {
		return View{}, err
	}

	jobAction := isJobAction(action)
	if jobAction && !actor.System {
		return View{}, apperr.Forbidden("FORBIDDEN", "System action")
	}
	if !jobAction && actor.System {
		return View{}, apperr.Forbidden("FORBIDDEN", "Member action required")
	}

	var role string
	var actorID *uuid.UUID
	if !actor.System {
		if actor.FamilyID != r.familyID {
			return View{}, apperr.NotFound("NOT_FOUND", "Request not found")
		}
		var dbStatus string
		err := tx.QueryRow(ctx, `SELECT role::text, status::text FROM members WHERE id = $1 AND family_id = $2`,
			actor.MemberID, r.familyID).Scan(&role, &dbStatus)
		if errors.Is(err, pgx.ErrNoRows) {
			return View{}, apperr.Unauthorized("UNAUTHENTICATED", "Membership not found")
		}
		if err != nil {
			return View{}, err
		}
		if dbStatus != StatusActive {
			return View{}, apperr.Forbidden("FORBIDDEN", "Membership is not active")
		}
		mid := actor.MemberID
		actorID = &mid
	}

	if isTerminal(r.status) {
		return View{}, apperr.Conflict("INVALID_TRANSITION", "Terminal requests cannot change state")
	}

	newStatus := r.status
	status := r.status
	version := r.version
	updatedAt := r.updatedAt
	newCosignedBy := r.cosignedBy
	var newDecidedByVal *uuid.UUID
	newDeclineReason := r.declineReasonCode
	newDeclineNote := r.declineNote
	newUpiTxnRef := r.upiTxnRef
	newUpiRaw := r.upiRawResponse
	newLockHolder := r.lockHolderID
	newLockedAt := r.lockedAt
	newLockExpires := r.lockExpiresAt
	newLaunchedAt := r.launchedAt
	auditAction := ""
	auditDetails := map[string]any{"requestId": reqID.String()}
	changed := false

	invalid := func() error {
		return apperr.Conflict("INVALID_TRANSITION", "Action "+string(action)+" is not allowed from status "+status)
	}
	requireApprover := func() error {
		if role != RoleApprover && role != RoleAdmin {
			return apperr.Forbidden("FORBIDDEN", "Approver or admin role is required")
		}
		return nil
	}

	switch action {
	case ActionCancel:
		if actor.MemberID != r.requesterID {
			return View{}, apperr.Forbidden("FORBIDDEN", "Only the requester can cancel")
		}
		switch status {
		case StatusPending:
			newStatus = StatusCancelled
			changed = true
			auditAction = "REQUEST_CANCELLED"
		case StatusApproving:
			return View{}, apperr.Conflict("ALREADY_APPROVING", "An approver is already paying this request")
		default:
			return View{}, invalid()
		}

	case ActionDecline:
		if err := requireApprover(); err != nil {
			return View{}, err
		}
		code := strings.ToUpper(strings.TrimSpace(p.DeclineReasonCode))
		switch code {
		case DeclineSuspicious, DeclineWrongAmount, DeclineNotRecognised, DeclineDuplicate, DeclineOther:
		default:
			return View{}, apperr.Field("reasonCode", "must be one of "+DeclineReasonCodeList)
		}
		note := strings.TrimSpace(p.DeclineNote)
		if len([]rune(note)) > maxDeclineNote {
			return View{}, apperr.Field("note", "must be at most 200 characters")
		}
		switch status {
		case StatusPending:
		case StatusApproving:
			if r.launchedAt != nil {
				return View{}, invalid()
			}
		default:
			return View{}, invalid()
		}
		newStatus = StatusDeclined
		newDecidedByVal = actorID
		newDeclineReason = &code
		if note != "" {
			newDeclineNote = &note
		} else {
			newDeclineNote = nil
		}
		changed = true
		auditAction = "REQUEST_DECLINED"
		auditDetails["reasonCode"] = code

	case ActionClaim:
		if err := requireApprover(); err != nil {
			return View{}, err
		}
		switch status {
		case StatusPending:
		case StatusApproving:
			expired := r.lockExpiresAt != nil && !r.lockExpiresAt.After(now)
			if !expired {
				if r.lockHolderID != nil && *r.lockHolderID != actor.MemberID {
					holderName := ""
					if err := tx.QueryRow(ctx, `SELECT display_name FROM members WHERE id = $1`, *r.lockHolderID).Scan(&holderName); err == nil {
						e := apperr.Conflict("LOCK_HELD", "Another approver is paying this request")
						e.Details = map[string]any{"lockHolderDisplayName": holderName}
						return View{}, e
					}
					return View{}, apperr.Conflict("LOCK_HELD", "Another approver is paying this request")
				}
				return View{}, invalid()
			}
		default:
			return View{}, invalid()
		}
		if r.cosignRequired && r.cosignedBy == nil {
			return View{}, apperr.Conflict("COSIGN_REQUIRED", "This request needs a co-sign before payment")
		}
		holder := actor.MemberID
		newLockHolder = &holder
		newLockedAt = &now
		le := now.Add(LockTTL)
		newLockExpires = &le
		newLaunchedAt = nil
		newStatus = StatusApproving
		changed = true
		auditAction = "REQUEST_CLAIMED"

	case ActionCosign:
		if err := requireApprover(); err != nil {
			return View{}, err
		}
		if status != StatusPending {
			return View{}, invalid()
		}
		if !r.cosignRequired {
			return View{}, apperr.Conflict("COSIGN_NOT_REQUIRED", "This request does not need a co-sign")
		}
		if r.cosignedBy != nil {
			return View{}, apperr.Conflict("ALREADY_COSIGNED", "This request has already been co-signed")
		}
		if actor.MemberID == r.requesterID {
			return View{}, apperr.Forbidden("FORBIDDEN", "The requester cannot co-sign their own request")
		}
		mid := actor.MemberID
		newCosignedBy = &mid
		changed = true
		auditAction = "REQUEST_COSIGNED"

	case ActionLaunch:
		if r.lockHolderID == nil || *r.lockHolderID != actor.MemberID {
			return View{}, apperr.Forbidden("FORBIDDEN", "Only the lock holder can launch the UPI intent")
		}
		if status != StatusApproving {
			return View{}, invalid()
		}
		if r.lockExpiresAt == nil || !r.lockExpiresAt.After(now) {
			return View{}, apperr.Conflict("LOCK_EXPIRED", "The payment lock has expired")
		}
		if r.launchedAt != nil {
			// Idempotent within lock.
			return getViewTx(ctx, tx, reqID, r.familyID)
		}
		newLaunchedAt = &now
		changed = true
		auditAction = "REQUEST_LAUNCHED"

	case ActionResult:
		if status != StatusApproving && status != StatusUnconfirmed {
			return View{}, invalid()
		}
		if r.lockHolderID == nil || *r.lockHolderID != actor.MemberID {
			return View{}, apperr.Forbidden("FORBIDDEN", "Only the lock holder can submit a result")
		}
		if status == StatusApproving && r.launchedAt == nil {
			return View{}, apperr.Conflict("INVALID_TRANSITION", "Launch the UPI intent before submitting a result")
		}
		rawStatus := strings.ToUpper(strings.TrimSpace(p.Status))
		if rawStatus == "" {
			return View{}, apperr.Field("status", "status is required")
		}
		if status == StatusUnconfirmed && rawStatus != "SUCCESS" && rawStatus != "FAILURE" && rawStatus != "FAILED" {
			return View{}, apperr.Conflict("INVALID_TRANSITION", "A late result on an unconfirmed request must be SUCCESS or FAILURE")
		}
		txnRef := strings.TrimSpace(p.TxnRef)
		if len(txnRef) > maxTxnRefLen {
			txnRef = txnRef[:maxTxnRefLen]
		}
		raw := sanitizeRawResponse(p.RawResponse)
		if raw != "" {
			newUpiRaw = &raw
		}
		switch rawStatus {
		case "SUCCESS":
			newStatus = StatusPaid
			if txnRef != "" {
				newUpiTxnRef = &txnRef
			}
			newDecidedByVal = actorID
			newLockHolder = nil
			newLockedAt = nil
			newLockExpires = nil
			auditAction = "REQUEST_PAID"
		case "FAILURE", "FAILED":
			newStatus = StatusFailed
			if txnRef != "" {
				newUpiTxnRef = &txnRef
			}
			newDecidedByVal = actorID
			newLockHolder = nil
			newLockedAt = nil
			newLockExpires = nil
			auditAction = "REQUEST_FAILED"
		default:
			newStatus = StatusUnconfirmed
			newDecidedByVal = nil
			// Keep lock holder so a late result is accepted (D-7).
			newLockedAt = nil
			newLockExpires = nil
			auditAction = "REQUEST_UNCONFIRMED"
		}
		changed = true
		auditDetails["outcome"] = newStatus

	case ActionConfirm:
		if err := requireApprover(); err != nil {
			return View{}, err
		}
		if actor.MemberID == r.requesterID {
			return View{}, apperr.Forbidden("FORBIDDEN", "The requester cannot confirm payment")
		}
		if status != StatusUnconfirmed {
			return View{}, invalid()
		}
		if p.WentThrough == nil {
			return View{}, apperr.Field("wentThrough", "wentThrough is required")
		}
		if *p.WentThrough {
			newStatus = StatusPaid
			if ref := strings.TrimSpace(p.TxnRef); ref != "" {
				if len(ref) > maxTxnRefLen {
					ref = ref[:maxTxnRefLen]
				}
				newUpiTxnRef = &ref
			}
			auditAction = "REQUEST_CONFIRMED_PAID"
		} else {
			newStatus = StatusFailed
			auditAction = "REQUEST_CONFIRMED_FAILED"
		}
		newDecidedByVal = actorID
		newLockHolder = nil
		newLockedAt = nil
		newLockExpires = nil
		changed = true
		auditDetails["wentThrough"] = *p.WentThrough

	case ActionRelease:
		allowed := false
		if role == RoleAdmin {
			allowed = true
		} else if role == RoleApprover && r.lockHolderID != nil && *r.lockHolderID == actor.MemberID {
			allowed = true
		}
		if !allowed {
			return View{}, apperr.Forbidden("FORBIDDEN", "Only the lock holder or an admin can release the lock")
		}
		if status != StatusApproving {
			return View{}, invalid()
		}
		if r.launchedAt != nil {
			return View{}, invalid()
		}
		newStatus = StatusPending
		newLockHolder = nil
		newLockedAt = nil
		newLockExpires = nil
		newLaunchedAt = nil
		changed = true
		auditAction = "REQUEST_RELEASED"

	case ActionLockExpire:
		if status != StatusApproving || r.lockExpiresAt == nil || r.lockExpiresAt.After(now) {
			return View{}, invalid()
		}
		if r.launchedAt != nil {
			newStatus = StatusUnconfirmed
			// Keep lock_holder_id and launched_at for late result handling.
			newLockedAt = nil
			newLockExpires = nil
			auditAction = "REQUEST_UNCONFIRMED"
		} else {
			newStatus = StatusPending
			newLockHolder = nil
			newLockedAt = nil
			newLockExpires = nil
			newLaunchedAt = nil
			auditAction = "REQUEST_LOCK_EXPIRED"
		}
		changed = true
		auditDetails["to"] = newStatus

	case ActionExpire:
		if status != StatusPending || r.expiresAt.After(now) {
			return View{}, invalid()
		}
		newStatus = StatusExpired
		changed = true
		auditAction = "REQUEST_EXPIRED"

	case ActionUnconfirmedExpire:
		if status != StatusUnconfirmed || r.updatedAt.After(now.Add(-UnconfirmedTTL)) {
			return View{}, invalid()
		}
		newStatus = StatusFailed
		newDecidedByVal = nil
		changed = true
		auditAction = "REQUEST_AUTO_FAILED"

	default:
		return View{}, apperr.BadRequest("VALIDATION_FAILED", "Unknown action")
	}

	if !changed {
		return getViewTx(ctx, tx, reqID, r.familyID)
	}
	version++
	updatedAt = now

	if _, err := tx.Exec(ctx, `
		UPDATE payment_requests SET
			status = $2, version = $3, updated_at = $4,
			cosigned_by = $5, decided_by = $6,
			decline_reason_code = $7, decline_note = $8,
			upi_txn_ref = $9, upi_raw_response = $10,
			lock_holder_id = $11, locked_at = $12, lock_expires_at = $13, launched_at = $14
		WHERE id = $1`,
		reqID, newStatus, version, updatedAt,
		newCosignedBy, newDecidedByVal,
		newDeclineReason, newDeclineNote,
		newUpiTxnRef, newUpiRaw,
		newLockHolder, newLockedAt, newLockExpires, newLaunchedAt); err != nil {
		return View{}, err
	}
	auditDetails["from"] = status
	auditDetails["to"] = newStatus
	if err := audit(ctx, tx, r.familyID, actorID, auditAction, auditDetails); err != nil {
		return View{}, err
	}
	eventData := map[string]any{
		"requestId": reqID.String(), "status": newStatus, "version": version,
	}
	if newLockHolder != nil {
		eventData["lockHolderId"] = newLockHolder.String()
	}
	if err := emitEvent(ctx, tx, r.familyID, "request.updated", &reqID, version, eventData); err != nil {
		return View{}, err
	}
	return getViewTx(ctx, tx, reqID, r.familyID)
}

// Transition runs Transition in the service clock context.
func (s *Service) Transition(ctx context.Context, tx pgx.Tx, reqID uuid.UUID, action Action, actor Actor, p Payload) (View, error) {
	return Transition(ctx, tx, s.Clock.Now(), reqID, action, actor, p)
}

// Apply transitions a member action in its own transaction.
func (s *Service) Apply(ctx context.Context, reqID uuid.UUID, action Action, actor Actor, p Payload) (View, error) {
	tx, err := s.Pool.Begin(ctx)
	if err != nil {
		return View{}, err
	}
	defer tx.Rollback(ctx) //nolint:errcheck
	v, err := s.Transition(ctx, tx, reqID, action, actor, p)
	if err != nil {
		return View{}, err
	}
	if err := tx.Commit(ctx); err != nil {
		return View{}, err
	}
	return v, nil
}

// runJob applies a system transition to each selected id, skipping rows that
// no longer match the job guard.
func (s *Service) runJob(ctx context.Context, ids []uuid.UUID, action Action) (int, error) {
	applied := 0
	for _, id := range ids {
		tx, err := s.Pool.Begin(ctx)
		if err != nil {
			return applied, err
		}
		_, err = s.Transition(ctx, tx, id, action, Actor{System: true}, Payload{})
		if err != nil {
			_ = tx.Rollback(ctx)
			if ae, ok := apperr.As(err); ok && ae.Code == "INVALID_TRANSITION" {
				continue
			}
			return applied, err
		}
		if err := tx.Commit(ctx); err != nil {
			return applied, err
		}
		applied++
	}
	return applied, nil
}

func (s *Service) selectIDs(ctx context.Context, query string, args ...any) ([]uuid.UUID, error) {
	rows, err := s.Pool.Query(ctx, query, args...)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	var ids []uuid.UUID
	for rows.Next() {
		var id uuid.UUID
		if err := rows.Scan(&id); err != nil {
			return nil, err
		}
		ids = append(ids, id)
	}
	return ids, rows.Err()
}

// ExpirePending job: PENDING -> EXPIRED after expires_at (D-7).
func (s *Service) ExpirePending(ctx context.Context, batch int) (int, error) {
	if batch <= 0 {
		batch = 200
	}
	now := s.Clock.Now()
	ids, err := s.selectIDs(ctx, `
		SELECT id FROM payment_requests
		WHERE status = 'PENDING' AND expires_at <= $1
		ORDER BY expires_at ASC LIMIT $2`, now, batch)
	if err != nil {
		return 0, err
	}
	return s.runJob(ctx, ids, ActionExpire)
}

// ExpireLocks job: APPROVING with expired lock -> UNCONFIRMED if launched,
// else PENDING (D-7).
func (s *Service) ExpireLocks(ctx context.Context, batch int) (int, error) {
	if batch <= 0 {
		batch = 200
	}
	now := s.Clock.Now()
	ids, err := s.selectIDs(ctx, `
		SELECT id FROM payment_requests
		WHERE status = 'APPROVING' AND lock_expires_at <= $1
		ORDER BY lock_expires_at ASC LIMIT $2`, now, batch)
	if err != nil {
		return 0, err
	}
	return s.runJob(ctx, ids, ActionLockExpire)
}

// ExpireUnconfirmed job: UNCONFIRMED -> FAILED 24 h after entering state.
func (s *Service) ExpireUnconfirmed(ctx context.Context, batch int) (int, error) {
	if batch <= 0 {
		batch = 200
	}
	now := s.Clock.Now()
	ids, err := s.selectIDs(ctx, `
		SELECT id FROM payment_requests
		WHERE status = 'UNCONFIRMED' AND updated_at <= $1
		ORDER BY updated_at ASC LIMIT $2`, now.Add(-UnconfirmedTTL), batch)
	if err != nil {
		return 0, err
	}
	return s.runJob(ctx, ids, ActionUnconfirmedExpire)
}
