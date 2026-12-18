package httpapi

import (
	"bytes"
	"context"
	"encoding/json"
	"fmt"
	"net/http"
	"strings"
	"sync"
	"testing"
	"time"

	"github.com/coder/websocket"

	"parivaarpay/internal/family"
	"parivaarpay/internal/request"
	"parivaarpay/internal/risk"
	"parivaarpay/internal/safety"
)

type famTeam struct {
	admin     *simDevice
	approver  *simDevice
	approver2 *simDevice
	protected *simDevice
	familyID  string
}

func setupTeam(t *testing.T, e *testEnv) *famTeam {
	t.Helper()
	admin := e.newDevice()
	e.login(admin)
	createTestFamily(t, e, admin, "Test Family")
	invA := createInvite(t, e, admin, "APPROVER", "team-app1-"+fmt.Sprint(e.reqSeq))
	a1 := joinAndConfirm(t, e, admin, invA.Token, "Approver One", "team-redeem-app1-"+fmt.Sprint(e.reqSeq))
	invB := createInvite(t, e, admin, "APPROVER", "team-app2-"+fmt.Sprint(e.reqSeq))
	a2 := joinAndConfirm(t, e, admin, invB.Token, "Approver Two", "team-redeem-app2-"+fmt.Sprint(e.reqSeq))
	invP := createInvite(t, e, admin, "PROTECTED", "team-prot-"+fmt.Sprint(e.reqSeq))
	p := joinAndConfirm(t, e, admin, invP.Token, "Maa", "team-redeem-prot-"+fmt.Sprint(e.reqSeq))
	return &famTeam{admin: admin, approver: a1, approver2: a2, protected: p, familyID: familyIDOf(t, e, admin)}
}

func validSnapshot(now time.Time) risk.Snapshot {
	return risk.Snapshot{
		SnapshotVersion: 1,
		CapturedAt:      now,
		Call: risk.CallInfo{
			Active: false, Channel: "NONE", CallerKnown: false, CallerCountry: "",
		},
		QRSource:        "CAMERA",
		DeviceLocalHour: 12,
		Permissions:     risk.Permissions{CallScreening: true, UsageAccess: true, NotificationAccess: true},
	}
}

func requestBody(now time.Time, amount int64, vpa string) map[string]any {
	return map[string]any{
		"payeeVpa":    vpa,
		"payeeName":   "Ramesh",
		"isMerchant":  true,
		"amountPaise": amount,
		"qrSource":    "CAMERA",
		"snapshot":    validSnapshot(now),
	}
}

func createRequestOK(t *testing.T, e *testEnv, d *simDevice, key string, body map[string]any) request.View {
	t.Helper()
	r := e.do("POST", "/v1/requests", body, d.access, headers{"Idempotency-Key": key})
	expect(t, r, http.StatusCreated, "create request "+key)
	return decode[request.View](t, r, "create request")
}

func getRequest(t *testing.T, e *testEnv, d *simDevice, id string) request.View {
	t.Helper()
	r := e.do("GET", "/v1/requests/"+id, nil, d.access, nil)
	expect(t, r, http.StatusOK, "get request")
	return decode[request.View](t, r, "get request")
}

func act(e *testEnv, d *simDevice, id, action string, body any) apiResp {
	if body == nil {
		return e.do("POST", "/v1/requests/"+id+"/"+action, nil, d.access, nil)
	}
	return e.do("POST", "/v1/requests/"+id+"/"+action, body, d.access, nil)
}

func actOK(t *testing.T, e *testEnv, d *simDevice, id, action string, body any) request.View {
	t.Helper()
	r := act(e, d, id, action, body)
	expect(t, r, http.StatusOK, "action "+action)
	return decode[request.View](t, r, "action "+action)
}

// TestRequestCreateValidationRiskAndIdempotency covers D-5, D-8, D-9 and the
// create edge of the state machine (BACKEND §4).
func TestRequestCreateValidationRiskAndIdempotency(t *testing.T) {
	e := newTestEnv(t, true)
	team := setupTeam(t, e)
	now := e.clk.Now()

	// Only PROTECTED ACTIVE members can create requests.
	badRole := e.do("POST", "/v1/requests", requestBody(now, 50000, "ramesh@okaxis"), team.approver.access,
		headers{"Idempotency-Key": "create-approver"})
	expectCode(t, badRole, http.StatusForbidden, "FORBIDDEN", "approver create")

	// Missing Idempotency-Key.
	noKey := e.do("POST", "/v1/requests", requestBody(now, 50000, "ramesh@okaxis"), team.protected.access, nil)
	expectCode(t, noKey, http.StatusBadRequest, "IDEMPOTENCY_KEY_REQUIRED", "create without idem key")

	// Validation errors report field details.
	low := requestBody(now, 50, "ramesh@okaxis")
	r := e.do("POST", "/v1/requests", low, team.protected.access, headers{"Idempotency-Key": "create-low"})
	expectCode(t, r, http.StatusBadRequest, "VALIDATION_FAILED", "amount below minimum")
	high := requestBody(now, family.DefaultMaxAmount+1, "ramesh@okaxis")
	r = e.do("POST", "/v1/requests", high, team.protected.access, headers{"Idempotency-Key": "create-high"})
	expectCode(t, r, http.StatusBadRequest, "VALIDATION_FAILED", "amount above max")
	badVPA := requestBody(now, 50000, "not-a-vpa")
	r = e.do("POST", "/v1/requests", badVPA, team.protected.access, headers{"Idempotency-Key": "create-vpa"})
	expectCode(t, r, http.StatusBadRequest, "VALIDATION_FAILED", "bad vpa")

	// Invalid snapshot version -> 400 VALIDATION_FAILED (not silently scored).
	snapBad := validSnapshot(now)
	snapBad.SnapshotVersion = 2
	bodyBadSnap := requestBody(now, 50000, "ramesh@okaxis")
	bodyBadSnap["snapshot"] = snapBad
	r = e.do("POST", "/v1/requests", bodyBadSnap, team.protected.access, headers{"Idempotency-Key": "create-badsnap"})
	expectCode(t, r, http.StatusBadRequest, "VALIDATION_FAILED", "bad snapshot version")
	if fs := r.fields(); len(fs) == 0 || fs[0].Field != "snapshot" {
		t.Fatalf("expected snapshot field error, got %s", r)
	}

	// Stale snapshot (> ±2 min) -> 422 SNAPSHOT_STALE (D-9).
	staleBody := requestBody(now.Add(-3*time.Minute), 50000, "ramesh@okaxis")
	r = e.do("POST", "/v1/requests", staleBody, team.protected.access, headers{"Idempotency-Key": "create-stale"})
	expectCode(t, r, http.StatusUnprocessableEntity, "SNAPSHOT_STALE", "stale snapshot")

	// Valid request.
	body := requestBody(now, 50000, "ramesh@okaxis")
	created := createRequestOK(t, e, team.protected, "create-ok-1", body)
	if created.Status != request.StatusPending || created.Version != 1 {
		t.Fatalf("unexpected initial state: %+v", created)
	}
	if len(created.ShortID) != 8 {
		t.Fatalf("shortId = %q, want 8 Crockford chars", created.ShortID)
	}
	for _, c := range created.ShortID {
		if !strings.ContainsRune("0123456789ABCDEFGHJKMNPQRSTVWXYZ", c) {
			t.Fatalf("shortId %q has non-Crockford char %q", created.ShortID, c)
		}
	}
	if !created.ExpiresAt.Equal(now.Add(10 * time.Minute)) {
		t.Fatalf("expiresAt = %v, want %v", created.ExpiresAt, now.Add(10*time.Minute))
	}
	if created.RiskEngineVersion != risk.EngineVersion || created.RiskLevel == "" {
		t.Fatalf("risk metadata missing: %+v", created)
	}
	if !created.ContextCapturedAt.Equal(now) {
		t.Fatalf("contextCapturedAt = %v, want %v", created.ContextCapturedAt, now)
	}
	if created.CosignRequired {
		t.Fatal("cosign should not be required without a threshold")
	}
	if created.Context.Permissions != (risk.Permissions{CallScreening: true, UsageAccess: true, NotificationAccess: true}) {
		t.Fatalf("snapshot context not persisted: %+v", created.Context)
	}
	if created.LockHolderID != nil || created.CosignedBy != nil || created.DecidedBy != nil {
		t.Fatalf("unexpected fields on create: %+v", created)
	}

	// Replay same key + same body -> stored response + header.
	replay := e.do("POST", "/v1/requests", body, team.protected.access, headers{"Idempotency-Key": "create-ok-1"})
	expect(t, replay, http.StatusCreated, "create replay")
	if replay.Header.Get("Idempotent-Replay") != "true" {
		t.Fatal("missing Idempotent-Replay header")
	}
	replayed := decode[request.View](t, replay, "create replay")
	if replayed.ID != created.ID || replayed.ShortID != created.ShortID {
		t.Fatalf("replay returned different request: %+v vs %+v", replayed, created)
	}
	// Same key + different body -> 409.
	diff := requestBody(now, 60000, "ramesh@okaxis")
	r = e.do("POST", "/v1/requests", diff, team.protected.access, headers{"Idempotency-Key": "create-ok-1"})
	expectCode(t, r, http.StatusConflict, "IDEMPOTENCY_KEY_REUSED", "idem reuse")
	// Missing Idempotency-Key response header name check done above.

	// Audit + outbox written in tx.
	var actions []string
	rows, err := e.pool.Query(t.Context(), `SELECT action FROM audit_log WHERE family_id = $1 ORDER BY id`, team.familyID)
	if err != nil {
		t.Fatal(err)
	}
	for rows.Next() {
		var a string
		if err := rows.Scan(&a); err != nil {
			t.Fatal(err)
		}
		actions = append(actions, a)
	}
	rows.Close()
	foundAudit := false
	for _, a := range actions {
		if a == "REQUEST_CREATED" {
			foundAudit = true
		}
	}
	if !foundAudit {
		t.Fatalf("audit actions = %v, missing REQUEST_CREATED", actions)
	}
	var outboxCount int
	if err := e.pool.QueryRow(t.Context(),
		`SELECT count(*) FROM events_outbox WHERE family_id = $1 AND event_type = 'request.created' AND entity_id = $2`,
		team.familyID, created.ID).Scan(&outboxCount); err != nil || outboxCount != 1 {
		t.Fatalf("outbox request.created count=%d err=%v", outboxCount, err)
	}

	// Saved shop: savedShop flag comes from a shop owned by the requester with
	// matching VPA; risk gets SAVED_SHOP -20 and is not gated.
	shopRes := e.do("POST", "/v1/shops", map[string]any{
		"forMemberId": team.protected.memberID,
		"vpa":         "sharma.shop@okaxis",
		"payeeName":   "Sharma Store",
		"localLabel":  "Sharma Kirana",
		"isMerchant":  true,
	}, team.admin.access, nil)
	expect(t, shopRes, http.StatusCreated, "create shop")
	shop := decode[family.Shop](t, shopRes, "shop")
	shopSnap := validSnapshot(now)
	shopSnap.QRSource = "SAVED_SHOP"
	shopBody := map[string]any{
		"payeeVpa":    "sharma.shop@okaxis",
		"payeeName":   "Sharma Store",
		"isMerchant":  true,
		"shopId":      shop.ID.String(),
		"amountPaise": 50000,
		"qrSource":    "SAVED_SHOP",
		"snapshot":    shopSnap,
	}
	shopReq := createRequestOK(t, e, team.protected, "create-shop", shopBody)
	if shopReq.RiskLevel != risk.LevelGreen || shopReq.Gated {
		t.Fatalf("saved shop request should be GREEN ungated: %+v", shopReq)
	}
	foundSaved := false
	for _, rs := range shopReq.RiskReasons {
		if rs.Code == risk.CodeSavedShop && rs.Points < 0 {
			foundSaved = true
		}
	}
	if !foundSaved {
		t.Fatalf("expected SAVED_SHOP reason, got %+v", shopReq.RiskReasons)
	}

	// Saved shop does not bypass the D-8 hard gate: screen share forces RED.
	gatedSnap := validSnapshot(now)
	gatedSnap.QRSource = "SAVED_SHOP"
	gatedSnap.RecentApps.ScreenShareAppInLast10Min = true
	gatedBody := map[string]any{
		"payeeVpa":    "sharma.shop@okaxis",
		"payeeName":   "Sharma Store",
		"isMerchant":  true,
		"shopId":      shop.ID.String(),
		"amountPaise": 50000,
		"qrSource":    "SAVED_SHOP",
		"snapshot":    gatedSnap,
	}
	gated := createRequestOK(t, e, team.protected, "create-gated", gatedBody)
	if gated.RiskLevel != risk.LevelRed || !gated.Gated {
		t.Fatalf("screen-share + saved shop must be RED gated, got level=%s gated=%v", gated.RiskLevel, gated.Gated)
	}

	// Mismatched shop VPA is rejected.
	badShopBody := map[string]any{
		"payeeVpa":    "other@okaxis",
		"isMerchant":  true,
		"shopId":      shop.ID.String(),
		"amountPaise": 50000,
		"qrSource":    "SAVED_SHOP",
		"snapshot":    shopSnap,
	}
	r = e.do("POST", "/v1/requests", badShopBody, team.protected.access, headers{"Idempotency-Key": "create-badshop"})
	expectCode(t, r, http.StatusBadRequest, "VALIDATION_FAILED", "mismatched shop vpa")
}

// TestRequestListAccessAndPagination covers GET /v1/requests and
// /v1/requests/{id} authorization and keyset pagination.
func TestRequestListAccessAndPagination(t *testing.T) {
	e := newTestEnv(t, true)
	team := setupTeam(t, e)
	now := e.clk.Now()

	// Second protected member.
	invP2 := createInvite(t, e, team.admin, "PROTECTED", "list-prot2")
	p2 := joinAndConfirm(t, e, team.admin, invP2.Token, "Papa", "list-prot2-redeem")

	r1 := createRequestOK(t, e, team.protected, "list-r1", requestBody(now, 50000, "ramesh@okaxis"))
	e.clk.Advance(time.Second)
	r2 := createRequestOK(t, e, team.protected, "list-r2", requestBody(e.clk.Now(), 60000, "suresh@okhdfcbank"))
	e.clk.Advance(time.Second)
	r3 := createRequestOK(t, e, p2, "list-r3", requestBody(e.clk.Now(), 70000, "dinesh@okicici"))

	// Cancel r1 so status filter can be exercised.
	cancelled := actOK(t, e, team.protected, r1.ID.String(), "cancel", nil)
	if cancelled.Status != request.StatusCancelled {
		t.Fatalf("cancel status = %s", cancelled.Status)
	}

	// Protected member sees only their own requests.
	res := e.do("GET", "/v1/requests", nil, team.protected.access, nil)
	expect(t, res, http.StatusOK, "protected list")
	list := decode[request.ListResult](t, res, "protected list")
	if len(list.Requests) != 2 {
		t.Fatalf("protected list len=%d, want 2", len(list.Requests))
	}
	for _, rv := range list.Requests {
		if rv.RequesterID.String() != team.protected.memberID {
			t.Fatalf("protected saw other member's request: %+v", rv)
		}
	}
	// Protected cannot fetch another member's request.
	other := e.do("GET", "/v1/requests/"+r3.ID.String(), nil, team.protected.access, nil)
	expectCode(t, other, http.StatusNotFound, "NOT_FOUND", "protected cross-member get")

	// Approver sees all family requests.
	allRes := e.do("GET", "/v1/requests", nil, team.approver.access, nil)
	expect(t, allRes, http.StatusOK, "approver list")
	all := decode[request.ListResult](t, allRes, "approver list")
	if len(all.Requests) != 3 {
		t.Fatalf("approver list len=%d, want 3", len(all.Requests))
	}
	// Newest first.
	if all.Requests[0].ID != r3.ID || all.Requests[1].ID != r2.ID || all.Requests[2].ID != r1.ID {
		t.Fatalf("list not newest-first: %v %v %v", all.Requests[0].ID, all.Requests[1].ID, all.Requests[2].ID)
	}
	// Approver gets request detail with context capturedAt.
	detail := getRequest(t, e, team.approver, r2.ID.String())
	if !detail.ContextCapturedAt.Equal(detail.Context.CapturedAt) || detail.AmountPaise != 60000 {
		t.Fatalf("unexpected detail: %+v", detail)
	}

	// Status filter + requester filter.
	statusRes := e.do("GET", "/v1/requests?status=CANCELLED", nil, team.approver.access, nil)
	expect(t, statusRes, http.StatusOK, "status filter")
	st := decode[request.ListResult](t, statusRes, "status filter")
	if len(st.Requests) != 1 || st.Requests[0].ID != r1.ID {
		t.Fatalf("status filter unexpected: %+v", st)
	}
	p2Res := e.do("GET", "/v1/requests?requesterId="+p2.memberID, nil, team.approver.access, nil)
	expect(t, p2Res, http.StatusOK, "requester filter")
	pf := decode[request.ListResult](t, p2Res, "requester filter")
	if len(pf.Requests) != 1 || pf.Requests[0].ID != r3.ID {
		t.Fatalf("requester filter unexpected: %+v", pf)
	}

	// Keyset pagination with limit=1.
	page1Res := e.do("GET", "/v1/requests?limit=1", nil, team.approver.access, nil)
	expect(t, page1Res, http.StatusOK, "page1")
	page1 := decode[request.ListResult](t, page1Res, "page1")
	if len(page1.Requests) != 1 || page1.Requests[0].ID != r3.ID || page1.NextCursor == nil {
		t.Fatalf("unexpected page1: %+v", page1)
	}
	seen := map[string]bool{page1.Requests[0].ID.String(): true}
	cursor := *page1.NextCursor
	for i := 0; i < 2; i++ {
		pr := e.do("GET", "/v1/requests?limit=1&cursor="+cursor, nil, team.approver.access, nil)
		expect(t, pr, http.StatusOK, "next page")
		pg := decode[request.ListResult](t, pr, "next page")
		if len(pg.Requests) != 1 {
			t.Fatalf("page %d len=%d", i+2, len(pg.Requests))
		}
		if seen[pg.Requests[0].ID.String()] {
			t.Fatalf("duplicate request across pages: %s", pg.Requests[0].ID)
		}
		seen[pg.Requests[0].ID.String()] = true
		if i == 0 {
			if pg.NextCursor == nil {
				t.Fatal("missing nextCursor on second page")
			}
			cursor = *pg.NextCursor
		} else if pg.NextCursor != nil {
			t.Fatalf("unexpected nextCursor on last page: %v", *pg.NextCursor)
		}
	}
	if len(seen) != 3 {
		t.Fatalf("paginated %d distinct requests, want 3", len(seen))
	}

	// Query validation.
	badStatus := e.do("GET", "/v1/requests?status=NOPE", nil, team.approver.access, nil)
	expectCode(t, badStatus, http.StatusBadRequest, "VALIDATION_FAILED", "bad status")
	badCursor := e.do("GET", "/v1/requests?cursor=not-base64!!", nil, team.approver.access, nil)
	expectCode(t, badCursor, http.StatusBadRequest, "VALIDATION_FAILED", "bad cursor")
	badLimit := e.do("GET", "/v1/requests?limit=101", nil, team.approver.access, nil)
	expectCode(t, badLimit, http.StatusBadRequest, "VALIDATION_FAILED", "bad limit")
	badRequester := e.do("GET", "/v1/requests?requesterId=nope", nil, team.approver.access, nil)
	expectCode(t, badRequester, http.StatusBadRequest, "VALIDATION_FAILED", "bad requesterId")

	// Cross-family isolation: an admin in another family gets 404.
	otherAdmin := e.newDevice()
	e.login(otherAdmin)
	createTestFamily(t, e, otherAdmin, "Other Family")
	cross := e.do("GET", "/v1/requests/"+r2.ID.String(), nil, otherAdmin.access, nil)
	expectCode(t, cross, http.StatusNotFound, "NOT_FOUND", "cross-family get")
	crossList := e.do("GET", "/v1/requests", nil, otherAdmin.access, nil)
	expect(t, crossList, http.StatusOK, "other family list")
	crossOut := decode[request.ListResult](t, crossList, "other list")
	if len(crossOut.Requests) != 0 {
		t.Fatalf("other family saw requests: %+v", crossOut.Requests)
	}
}

// TestRequestStateMachineValidAndInvalidEdges exercises every state-machine
// edge valid+invalid (BACKEND §4, D-7), including terminal rejection.
func TestRequestStateMachineValidAndInvalidEdges(t *testing.T) {
	e := newTestEnv(t, true)
	team := setupTeam(t, e)
	now := e.clk.Now()

	// --- claim/launch/result(PAID) + terminal guards -------------------------
	req1 := createRequestOK(t, e, team.protected, "sm-r1", requestBody(now, 50000, "ramesh@okaxis"))
	r := act(e, team.protected, req1.ID.String(), "claim", nil)
	expectCode(t, r, http.StatusForbidden, "FORBIDDEN", "protected claim")
	r = act(e, team.protected, req1.ID.String(), "cancel", nil) // still allowed before claim
	expect(t, r, http.StatusOK, "cancel before claim")

	// (recreate, since req1 was cancelled)
	req1 = createRequestOK(t, e, team.protected, "sm-r1b", requestBody(now, 50000, "ramesh@okaxis"))
	claimed := actOK(t, e, team.approver, req1.ID.String(), "claim", nil)
	if claimed.Status != request.StatusApproving || claimed.LockHolderID == nil ||
		claimed.LockHolderID.String() != team.approver.memberID || claimed.LockedAt == nil ||
		claimed.LockExpiresAt == nil || !claimed.LockExpiresAt.Equal(now.Add(5*time.Minute)) {
		t.Fatalf("unexpected claim result: %+v", claimed)
	}
	if claimed.Version != 2 {
		t.Fatalf("claim version = %d, want 2", claimed.Version)
	}

	// Second approver sees LOCK_HELD with lock holder display name.
	held := act(e, team.approver2, req1.ID.String(), "claim", nil)
	expectCode(t, held, http.StatusConflict, "LOCK_HELD", "second claim")
	if !strings.Contains(string(held.Body), `"lockHolderDisplayName":"Approver One"`) {
		t.Fatalf("LOCK_HELD missing lockHolderDisplayName: %s", held)
	}
	// Holding an unexpired lock cannot claim again.
	sameClaim := act(e, team.approver, req1.ID.String(), "claim", nil)
	expectCode(t, sameClaim, http.StatusConflict, "INVALID_TRANSITION", "same-actor claim while locked")

	// Launch restricted to lock holder.
	r = act(e, team.approver2, req1.ID.String(), "launch", nil)
	expectCode(t, r, http.StatusForbidden, "FORBIDDEN", "non-holder launch")
	// Result before launch is invalid.
	r = act(e, team.approver, req1.ID.String(), "result", map[string]any{"status": "SUCCESS"})
	expectCode(t, r, http.StatusConflict, "INVALID_TRANSITION", "result before launch")
	// Cancel while APPROVING -> ALREADY_APPROVING.
	r = act(e, team.protected, req1.ID.String(), "cancel", nil)
	expectCode(t, r, http.StatusConflict, "ALREADY_APPROVING", "cancel while approving")
	// Release before launch is allowed only holder/admin (tested in release test).
	launched := actOK(t, e, team.approver, req1.ID.String(), "launch", nil)
	if launched.LaunchedAt == nil || !launched.LaunchedAt.Equal(now) || launched.Version != 3 {
		t.Fatalf("unexpected launch result: %+v", launched)
	}
	// Launch is idempotent within lock.
	launched2 := actOK(t, e, team.approver, req1.ID.String(), "launch", nil)
	if launched2.Version != launched.Version || !launched2.LaunchedAt.Equal(*launched.LaunchedAt) {
		t.Fatalf("repeat launch changed state: %+v", launched2)
	}
	// Decline and release are invalid once launched.
	r = act(e, team.approver2, req1.ID.String(), "decline", map[string]any{"reasonCode": "SUSPICIOUS"})
	expectCode(t, r, http.StatusConflict, "INVALID_TRANSITION", "decline after launch")
	r = act(e, team.approver, req1.ID.String(), "release", nil)
	expectCode(t, r, http.StatusConflict, "INVALID_TRANSITION", "release after launch")
	// Non-holder cannot submit result.
	r = act(e, team.approver2, req1.ID.String(), "result", map[string]any{"status": "SUCCESS"})
	expectCode(t, r, http.StatusForbidden, "FORBIDDEN", "non-holder result")
	// Missing status field.
	r = act(e, team.approver, req1.ID.String(), "result", map[string]any{})
	expectCode(t, r, http.StatusBadRequest, "VALIDATION_FAILED", "result missing status")

	raw := "ok\x01\n" + strings.Repeat("x", 9000)
	paid := actOK(t, e, team.approver, req1.ID.String(), "result", map[string]any{
		"status": "SUCCESS", "txnRef": "TXN-123", "rawResponse": raw,
	})
	if paid.Status != request.StatusPaid || paid.UpiTxnRef == nil || *paid.UpiTxnRef != "TXN-123" ||
		paid.DecidedBy == nil || paid.DecidedBy.String() != team.approver.memberID ||
		paid.LockHolderID != nil || paid.LockedAt != nil || paid.LockExpiresAt != nil {
		t.Fatalf("unexpected PAID view: %+v", paid)
	}
	if paid.UpiRawResponse == nil || len(*paid.UpiRawResponse) > 8*1024 ||
		strings.ContainsAny(*paid.UpiRawResponse, "\x01\n\r\t") {
		t.Fatalf("raw response not sanitized/truncated: len=%d", len(*paid.UpiRawResponse))
	}
	if paid.Version != 4 {
		t.Fatalf("paid version = %d, want 4", paid.Version)
	}

	// Terminal state rejects every transition with 409 INVALID_TRANSITION.
	for _, action := range []string{"cancel", "decline", "claim", "cosign", "launch", "result", "confirm", "release"} {
		var body any
		switch action {
		case "decline":
			body = map[string]any{"reasonCode": "OTHER"}
		case "result":
			body = map[string]any{"status": "SUCCESS"}
		case "confirm":
			body = map[string]any{"wentThrough": true}
		}
		actor := team.approver
		if action == "cancel" || action == "cosign" || action == "confirm" {
			actor = team.protected
		}
		tr := act(e, actor, req1.ID.String(), action, body)
		expectCode(t, tr, http.StatusConflict, "INVALID_TRANSITION", "terminal "+action)
	}

	// --- decline path (PENDING -> DECLINED) ---------------------------------
	req2 := createRequestOK(t, e, team.protected, "sm-r2", requestBody(now, 50000, "ramesh@okaxis"))
	r = act(e, team.protected, req2.ID.String(), "cancel", nil)
	expect(t, r, http.StatusOK, "cancel own pending") // separate request, then recreate for decline
	req2 = createRequestOK(t, e, team.protected, "sm-r2b", requestBody(now, 50000, "ramesh@okaxis"))
	r = act(e, team.approver, req2.ID.String(), "decline", map[string]any{"reasonCode": "BOGUS"})
	expectCode(t, r, http.StatusBadRequest, "VALIDATION_FAILED", "bad decline reason")
	r = act(e, team.approver, req2.ID.String(), "decline", map[string]any{
		"reasonCode": "SUSPICIOUS", "note": strings.Repeat("a", 201),
	})
	expectCode(t, r, http.StatusBadRequest, "VALIDATION_FAILED", "decline note too long")
	r = act(e, team.protected, req2.ID.String(), "decline", map[string]any{"reasonCode": "SUSPICIOUS"})
	expectCode(t, r, http.StatusForbidden, "FORBIDDEN", "protected decline")
	declined := actOK(t, e, team.approver, req2.ID.String(), "decline", map[string]any{
		"reasonCode": "SUSPICIOUS", "note": "Looks like a scam call",
	})
	if declined.Status != request.StatusDeclined || declined.DecidedBy == nil ||
		declined.DecidedBy.String() != team.approver.memberID ||
		declined.DeclineReasonCode == nil || *declined.DeclineReasonCode != "SUSPICIOUS" ||
		declined.DeclineNote == nil || *declined.DeclineNote != "Looks like a scam call" {
		t.Fatalf("unexpected declined view: %+v", declined)
	}
	r = act(e, team.approver2, req2.ID.String(), "claim", nil)
	expectCode(t, r, http.StatusConflict, "INVALID_TRANSITION", "terminal claim")

	// --- FAILURE result path ------------------------------------------------
	req3 := createRequestOK(t, e, team.protected, "sm-r3", requestBody(now, 50000, "ramesh@okaxis"))
	actOK(t, e, team.approver, req3.ID.String(), "claim", nil)
	actOK(t, e, team.approver, req3.ID.String(), "launch", nil)
	failed := actOK(t, e, team.approver, req3.ID.String(), "result", map[string]any{
		"status": "FAILURE", "txnRef": "TXN-FAIL",
	})
	if failed.Status != request.StatusFailed || failed.DecidedBy == nil || failed.LockHolderID != nil {
		t.Fatalf("unexpected FAILED view: %+v", failed)
	}

	// Late result after status FAILED (late in delivery) is a terminal transition.
	late := act(e, team.approver, req3.ID.String(), "result", map[string]any{"status": "SUCCESS"})
	expectCode(t, late, http.StatusConflict, "INVALID_TRANSITION", "result on terminal FAILED")
}

// TestRequestReleaseCosignDeclineApproving covers release, co-sign gating and
// decline/cancel rules around APPROVING.
func TestRequestReleaseCosignDeclineApproving(t *testing.T) {
	e := newTestEnv(t, true)
	team := setupTeam(t, e)
	now := e.clk.Now()

	// Set cosign threshold = 40000 paise.
	rr := e.do("PATCH", "/v1/families/me/rules", map[string]any{"cosignThresholdPaise": 40000}, team.admin.access, nil)
	expect(t, rr, http.StatusOK, "set cosign threshold")

	// High amount request requires cosign (snapshotted from rules).
	hi := createRequestOK(t, e, team.protected, "cos-hi", requestBody(now, 50000, "ramesh@okaxis"))
	if !hi.CosignRequired {
		t.Fatal("request at/above threshold must require cosign")
	}
	// Claim before cosign -> COSIGN_REQUIRED.
	cr := act(e, team.approver, hi.ID.String(), "claim", nil)
	expectCode(t, cr, http.StatusConflict, "COSIGN_REQUIRED", "claim without cosign")
	// Protected cannot cosign.
	cr = act(e, team.protected, hi.ID.String(), "cosign", nil)
	expectCode(t, cr, http.StatusForbidden, "FORBIDDEN", "protected cosign")
	cosigned := actOK(t, e, team.approver, hi.ID.String(), "cosign", nil)
	if cosigned.Status != request.StatusPending || cosigned.CosignedBy == nil ||
		cosigned.CosignedBy.String() != team.approver.memberID || cosigned.Version != hi.Version+1 {
		t.Fatalf("unexpected cosign result: %+v", cosigned)
	}
	// Second cosign -> ALREADY_COSIGNED.
	cr = act(e, team.approver2, hi.ID.String(), "cosign", nil)
	expectCode(t, cr, http.StatusConflict, "ALREADY_COSIGNED", "second cosign")
	// Now claim succeeds.
	claimed := actOK(t, e, team.approver2, hi.ID.String(), "claim", nil)
	if claimed.Status != request.StatusApproving || claimed.LockHolderID.String() != team.approver2.memberID {
		t.Fatalf("claim after cosign failed: %+v", claimed)
	}
	// Cosign no longer allowed while APPROVING.
	cr = act(e, team.approver, hi.ID.String(), "cosign", nil)
	expectCode(t, cr, http.StatusConflict, "INVALID_TRANSITION", "cosign while approving")
	// Decline while APPROVING and unlaunched is allowed.
	decl := actOK(t, e, team.approver, hi.ID.String(), "decline", map[string]any{"reasonCode": "WRONG_AMOUNT"})
	if decl.Status != request.StatusDeclined {
		t.Fatalf("decline APPROVING unlaunched status = %s", decl.Status)
	}

	// Low amount does not need cosign.
	lo := createRequestOK(t, e, team.protected, "cos-lo", requestBody(now, 39999, "ramesh@okaxis"))
	if lo.CosignRequired {
		t.Fatal("request below threshold must not require cosign")
	}
	cr = act(e, team.approver, lo.ID.String(), "cosign", nil)
	expectCode(t, cr, http.StatusConflict, "COSIGN_NOT_REQUIRED", "cosign not required")

	// Rules change after creation does not alter snapshotted cosign_required.
	rr = e.do("PATCH", "/v1/families/me/rules", map[string]any{"cosignThresholdPaise": nil}, team.admin.access, nil)
	expect(t, rr, http.StatusOK, "clear cosign threshold")
	lo2 := createRequestOK(t, e, team.protected, "cos-lo2", requestBody(now, 50000, "ramesh@okaxis"))
	if lo2.CosignRequired {
		t.Fatal("new request after clearing threshold must not require cosign")
	}
	// hi is still PENDING/declined; test snapshot on a new high req before
	// clearing: skip, threshold snapshot already checked on hi.

	// Release: only lock holder or admin, only unlaunched.
	lr := createRequestOK(t, e, team.protected, "rel-r", requestBody(now, 50000, "ramesh@okaxis"))
	actOK(t, e, team.approver, lr.ID.String(), "claim", nil)
	rr = act(e, team.approver2, lr.ID.String(), "release", nil)
	expectCode(t, rr, http.StatusForbidden, "FORBIDDEN", "non-holder release")
	released := actOK(t, e, team.approver, lr.ID.String(), "release", nil)
	if released.Status != request.StatusPending || released.LockHolderID != nil || released.LockedAt != nil ||
		released.LockExpiresAt != nil || released.LaunchedAt != nil {
		t.Fatalf("unexpected release view: %+v", released)
	}
	rr = act(e, team.approver, lr.ID.String(), "release", nil)
	expectCode(t, rr, http.StatusForbidden, "FORBIDDEN", "non-admin release on PENDING")
	rr = act(e, team.admin, lr.ID.String(), "release", nil)
	expectCode(t, rr, http.StatusConflict, "INVALID_TRANSITION", "admin release on PENDING")

	// Admin may also release someone else's lock.
	actOK(t, e, team.approver2, lr.ID.String(), "claim", nil)
	adminReleased := actOK(t, e, team.admin, lr.ID.String(), "release", nil)
	if adminReleased.Status != request.StatusPending || adminReleased.LockHolderID != nil {
		t.Fatalf("admin release failed: %+v", adminReleased)
	}

	// Approver cannot cancel someone else's request.
	cr = act(e, team.approver, lr.ID.String(), "cancel", nil)
	expectCode(t, cr, http.StatusForbidden, "FORBIDDEN", "approver cancel")
}

// TestRequestJobsLockExpiryUnconfirmedAndTakeover covers D-7 scheduled jobs
// and late results/confirmation on UNCONFIRMED requests.
func TestRequestJobsLockExpiryUnconfirmedAndTakeover(t *testing.T) {
	e := newTestEnv(t, true)
	team := setupTeam(t, e)
	now := e.clk.Now()

	// 1. PENDING expires after 10m.
	exp := createRequestOK(t, e, team.protected, "job-exp", requestBody(now, 50000, "ramesh@okaxis"))
	// 2. Lock expires unlaunched -> PENDING.
	unlaunched := createRequestOK(t, e, team.protected, "job-unlaunched", requestBody(now, 50000, "ramesh@okaxis"))
	actOK(t, e, team.approver, unlaunched.ID.String(), "claim", nil)
	// 3. Lock expires launched -> UNCONFIRMED; late SUCCESS by holder.
	launched := createRequestOK(t, e, team.protected, "job-launched", requestBody(now, 50000, "ramesh@okaxis"))
	actOK(t, e, team.approver, launched.ID.String(), "claim", nil)
	actOK(t, e, team.approver, launched.ID.String(), "launch", nil)
	// 4. Expired lock takeover before job runs.
	takeover := createRequestOK(t, e, team.protected, "job-takeover", requestBody(now, 50000, "ramesh@okaxis"))
	actOK(t, e, team.approver, takeover.ID.String(), "claim", nil)

	e.clk.Advance(5*time.Minute + time.Second)
	// Takeover by second approver while first lock is expired.
	newClaim := actOK(t, e, team.approver2, takeover.ID.String(), "claim", nil)
	if newClaim.LockHolderID == nil || newClaim.LockHolderID.String() != team.approver2.memberID || newClaim.LaunchedAt != nil {
		t.Fatalf("takeover claim failed: %+v", newClaim)
	}
	// Launch after the lock expired (job not yet run) -> 409 LOCK_EXPIRED.
	// This must hold even if the request was already launched.
	expLaunch1 := act(e, team.approver, unlaunched.ID.String(), "launch", nil)
	expectCode(t, expLaunch1, http.StatusConflict, "LOCK_EXPIRED", "launch after lock expiry")
	expLaunch2 := act(e, team.approver, launched.ID.String(), "launch", nil)
	expectCode(t, expLaunch2, http.StatusConflict, "LOCK_EXPIRED", "repeat launch after lock expiry")
	// New lock not yet expired, so lock-expiry job must not touch it.
	n, err := e.reqSvc.ExpireLocks(t.Context(), 100)
	if err != nil {
		t.Fatalf("ExpireLocks: %v", err)
	}
	if n != 2 { // unlaunched + launched, not takeover
		t.Fatalf("ExpireLocks applied=%d, want 2", n)
	}
	// Release r1 (takeover) to keep it out of later expectations.
	actOK(t, e, team.approver2, takeover.ID.String(), "release", nil)

	// Tokens issued 5m ago are still valid (<15m).
	un := getRequest(t, e, team.approver, unlaunched.ID.String())
	if un.Status != request.StatusPending || un.LockHolderID != nil || un.LockExpiresAt != nil {
		t.Fatalf("unlaunched lock expiry = %+v, want PENDING cleared", un)
	}
	// Re-claim works after lock expiration.
	actOK(t, e, team.approver2, unlaunched.ID.String(), "claim", nil)

	unconf := getRequest(t, e, team.approver, launched.ID.String())
	if unconf.Status != request.StatusUnconfirmed || unconf.LockHolderID == nil ||
		unconf.LockHolderID.String() != team.approver.memberID || unconf.LaunchedAt == nil ||
		unconf.LockedAt != nil || unconf.LockExpiresAt != nil || unconf.DecidedBy != nil {
		t.Fatalf("launched lock expiry = %+v, want UNCONFIRMED keeping holder/launchedAt", unconf)
	}
	// Late result by lock holder transitions UNCONFIRMED -> PAID.
	latePaid := actOK(t, e, team.approver, launched.ID.String(), "result", map[string]any{
		"status": "SUCCESS", "txnRef": "LATE-TXN",
	})
	if latePaid.Status != request.StatusPaid || latePaid.UpiTxnRef == nil || *latePaid.UpiTxnRef != "LATE-TXN" ||
		latePaid.DecidedBy == nil || latePaid.DecidedBy.String() != team.approver.memberID {
		t.Fatalf("late result failed: %+v", latePaid)
	}

	// Expire pending job after 10m: exp -> EXPIRED; APPROVING remains untouched.
	e.clk.Advance(5 * time.Minute)
	n, err = e.reqSvc.ExpirePending(t.Context(), 100)
	if err != nil {
		t.Fatalf("ExpirePending: %v", err)
	}
	if n != 2 { // exp + takeover (released back to PENDING)
		t.Fatalf("ExpirePending applied=%d, want 2", n)
	}
	expired := getRequest(t, e, team.protected, exp.ID.String())
	if expired.Status != request.StatusExpired {
		t.Fatalf("expired status = %s", expired.Status)
	}
	takeoverExpired := getRequest(t, e, team.approver, takeover.ID.String())
	if takeoverExpired.Status != request.StatusExpired {
		t.Fatalf("takeover status = %s, want EXPIRED", takeoverExpired.Status)
	}
	stillApproving := getRequest(t, e, team.approver, unlaunched.ID.String())
	if stillApproving.Status != request.StatusApproving {
		t.Fatalf("APPROVING request was expired by pending job: %+v", stillApproving)
	}

	// UNCONFIRMED via non-terminal result status, confirm true and false paths.
	now = e.clk.Now()
	c1 := createRequestOK(t, e, team.protected, "job-c1", requestBody(now, 50000, "ramesh@okaxis"))
	actOK(t, e, team.approver, c1.ID.String(), "claim", nil)
	actOK(t, e, team.approver, c1.ID.String(), "launch", nil)
	unc1 := actOK(t, e, team.approver, c1.ID.String(), "result", map[string]any{"status": "PENDING"})
	if unc1.Status != request.StatusUnconfirmed || unc1.DecidedBy != nil {
		t.Fatalf("unexpected unconfirmed view: %+v", unc1)
	}
	// Protected cannot confirm.
	cf := act(e, team.protected, c1.ID.String(), "confirm", map[string]any{"wentThrough": true})
	expectCode(t, cf, http.StatusForbidden, "FORBIDDEN", "protected confirm")
	// Confirm requires wentThrough.
	cf = act(e, team.approver2, c1.ID.String(), "confirm", map[string]any{})
	expectCode(t, cf, http.StatusBadRequest, "VALIDATION_FAILED", "confirm missing wentThrough")
	// Unknown late result status on UNCONFIRMED rejected.
	cf = act(e, team.approver, c1.ID.String(), "result", map[string]any{"status": "PENDING"})
	expectCode(t, cf, http.StatusConflict, "INVALID_TRANSITION", "unknown late result status")
	confirmedPaid := actOK(t, e, team.approver2, c1.ID.String(), "confirm", map[string]any{
		"wentThrough": true, "txnRef": "MANUAL-REF",
	})
	if confirmedPaid.Status != request.StatusPaid || confirmedPaid.UpiTxnRef == nil ||
		*confirmedPaid.UpiTxnRef != "MANUAL-REF" || confirmedPaid.DecidedBy == nil ||
		confirmedPaid.DecidedBy.String() != team.approver2.memberID || confirmedPaid.LockHolderID != nil {
		t.Fatalf("confirm true failed: %+v", confirmedPaid)
	}
	// Confirm is invalid once PAID.
	cf = act(e, team.approver2, c1.ID.String(), "confirm", map[string]any{"wentThrough": true})
	expectCode(t, cf, http.StatusConflict, "INVALID_TRANSITION", "confirm on PAID")

	c2 := createRequestOK(t, e, team.protected, "job-c2", requestBody(now, 50000, "ramesh@okaxis"))
	actOK(t, e, team.approver, c2.ID.String(), "claim", nil)
	actOK(t, e, team.approver, c2.ID.String(), "launch", nil)
	actOK(t, e, team.approver, c2.ID.String(), "result", map[string]any{"status": "UNKNOWN"})
	confirmedFailed := actOK(t, e, team.approver2, c2.ID.String(), "confirm", map[string]any{"wentThrough": false})
	if confirmedFailed.Status != request.StatusFailed || confirmedFailed.DecidedBy == nil {
		t.Fatalf("confirm false failed: %+v", confirmedFailed)
	}

	// Unconfirmed expiry after 24h -> FAILED with decided_by NULL.
	now = e.clk.Now()
	c3 := createRequestOK(t, e, team.protected, "job-c3", requestBody(now, 50000, "ramesh@okaxis"))
	actOK(t, e, team.approver, c3.ID.String(), "claim", nil)
	actOK(t, e, team.approver, c3.ID.String(), "launch", nil)
	actOK(t, e, team.approver, c3.ID.String(), "result", map[string]any{"status": "PROCESSING"})
	e.clk.Advance(24*time.Hour + time.Second)
	n, err = e.reqSvc.ExpireUnconfirmed(t.Context(), 100)
	if err != nil {
		t.Fatalf("ExpireUnconfirmed: %v", err)
	}
	if n != 1 {
		t.Fatalf("ExpireUnconfirmed applied=%d, want 1", n)
	}
	// Advance expiry clock also expires the active locks; refresh tokens.
	_, rr := e.refresh(team.protected)
	expect(t, rr, http.StatusOK, "refresh protected")
	_, rr = e.refresh(team.approver)
	expect(t, rr, http.StatusOK, "refresh approver")
	autoFailed := getRequest(t, e, team.approver, c3.ID.String())
	if autoFailed.Status != request.StatusFailed || autoFailed.DecidedBy != nil {
		t.Fatalf("unconfirmed expiry = %+v, want FAILED decidedBy nil", autoFailed)
	}
	var autoAudit int
	if err := e.pool.QueryRow(t.Context(),
		`SELECT count(*) FROM audit_log WHERE action = 'REQUEST_AUTO_FAILED' AND details->>'requestId' = $1`,
		c3.ID.String()).Scan(&autoAudit); err != nil || autoAudit != 1 {
		t.Fatalf("REQUEST_AUTO_FAILED audit count=%d err=%v", autoAudit, err)
	}

	// Late FAILURE result on UNCONFIRMED -> FAILED.
	now = e.clk.Now()
	c4 := createRequestOK(t, e, team.protected, "job-c4", requestBody(now, 50000, "ramesh@okaxis"))
	actOK(t, e, team.approver, c4.ID.String(), "claim", nil)
	actOK(t, e, team.approver, c4.ID.String(), "launch", nil)
	actOK(t, e, team.approver, c4.ID.String(), "result", map[string]any{"status": "PROCESSING"})
	lateFail := actOK(t, e, team.approver, c4.ID.String(), "result", map[string]any{"status": "FAILURE"})
	if lateFail.Status != request.StatusFailed {
		t.Fatalf("late failure status = %s", lateFail.Status)
	}
}

// TestConcurrentClaimOnlyOneWins covers the D-7 concurrency requirement:
// exactly one of two simultaneous claims succeeds, the other gets LOCK_HELD.
func TestConcurrentClaimOnlyOneWins(t *testing.T) {
	e := newTestEnv(t, true)
	team := setupTeam(t, e)
	req := createRequestOK(t, e, team.protected, "race-req", requestBody(e.clk.Now(), 50000, "ramesh@okaxis"))
	path := e.srv.URL + "/v1/requests/" + req.ID.String() + "/claim"
	tokens := []string{team.approver.access, team.approver2.access}
	members := []string{team.approver.memberID, team.approver2.memberID}

	type result struct {
		status int
		body   []byte
		err    error
	}
	results := make([]result, 2)
	var wg sync.WaitGroup
	for i := range tokens {
		wg.Add(1)
		go func(i int) {
			defer wg.Done()
			hreq, err := http.NewRequest("POST", path, nil)
			if err != nil {
				results[i].err = err
				return
			}
			hreq.Header.Set("Authorization", "Bearer "+tokens[i])
			resp, err := http.DefaultClient.Do(hreq)
			if err != nil {
				results[i].err = err
				return
			}
			defer func() { _ = resp.Body.Close() }()
			var buf bytes.Buffer
			_, err = buf.ReadFrom(resp.Body)
			results[i] = result{status: resp.StatusCode, body: buf.Bytes(), err: err}
		}(i)
	}
	wg.Wait()

	wins, holds := 0, 0
	winner := -1
	for i, res := range results {
		if res.err != nil {
			t.Fatalf("racer %d error: %v", i, res.err)
		}
		switch res.status {
		case http.StatusOK:
			wins++
			winner = i
		case http.StatusConflict:
			var p struct {
				Code string `json:"code"`
			}
			_ = json.Unmarshal(res.body, &p)
			if p.Code != "LOCK_HELD" {
				t.Fatalf("racer %d conflict code=%q body=%s", i, p.Code, res.body)
			}
			holds++
		default:
			t.Fatalf("racer %d unexpected status=%d body=%s", i, res.status, res.body)
		}
	}
	if wins != 1 || holds != 1 {
		t.Fatalf("race wins=%d holds=%d, want 1/1", wins, holds)
	}
	var holderID string
	if err := e.pool.QueryRow(t.Context(),
		`SELECT lock_holder_id::text FROM payment_requests WHERE id = $1`, req.ID).Scan(&holderID); err != nil {
		t.Fatal(err)
	}
	if holderID != members[winner] {
		t.Fatalf("lock holder=%s, want winner %s", holderID, members[winner])
	}
}

// TestSafetyEventsFraudReportsAndPush covers safety endpoints, fraud reports,
// push token registration, outbox dispatch and push targeting.
func TestSafetyEventsFraudReportsAndPush(t *testing.T) {
	e := newTestEnv(t, true)
	team := setupTeam(t, e)

	// Register push tokens for all three roles.
	for _, tc := range []struct {
		d   *simDevice
		tok string
	}{
		{team.admin, "tok-admin"},
		{team.approver, "tok-approver"},
		{team.protected, "tok-protected"},
	} {
		r := e.do("PUT", "/v1/devices/me/push-token", map[string]any{"pushToken": tc.tok}, tc.d.access, nil)
		expect(t, r, http.StatusNoContent, "set push token")
	}
	emptyTok := e.do("PUT", "/v1/devices/me/push-token", map[string]any{"pushToken": ""}, team.admin.access, nil)
	expectCode(t, emptyTok, http.StatusBadRequest, "VALIDATION_FAILED", "empty push token")

	// Safety event validation.
	badKind := e.do("POST", "/v1/safety-events", map[string]any{"kind": "NOPE"}, team.protected.access,
		headers{"Idempotency-Key": "se-bad"})
	expectCode(t, badKind, http.StatusBadRequest, "VALIDATION_FAILED", "bad safety kind")
	badCtx := e.do("POST", "/v1/safety-events", map[string]any{
		"kind": "SCREEN_SHARE_DETECTED", "context": []int{1, 2},
	}, team.protected.access, headers{"Idempotency-Key": "se-badctx"})
	expectCode(t, badCtx, http.StatusBadRequest, "VALIDATION_FAILED", "non-object context")
	noKey := e.do("POST", "/v1/safety-events", map[string]any{"kind": "PAYMENT_APP_DURING_RISKY_CALL"}, team.protected.access, nil)
	expectCode(t, noKey, http.StatusBadRequest, "IDEMPOTENCY_KEY_REQUIRED", "safety no idem key")
	// Approver cannot send safety events (protected device only).
	roleBad := e.do("POST", "/v1/safety-events", map[string]any{"kind": "OTHER"}, team.approver.access,
		headers{"Idempotency-Key": "se-role"})
	expectCode(t, roleBad, http.StatusForbidden, "FORBIDDEN", "approver safety event")
	// The validation calls above consumed part of the 6/min bucket; refill it.
	e.clk.Advance(time.Minute)

	// First event + replay.
	evBody := map[string]any{
		"kind":    safety.KindPaymentAppDuringRiskyCall,
		"context": map[string]any{"callMinutes": 25},
	}
	evRes := e.do("POST", "/v1/safety-events", evBody, team.protected.access, headers{"Idempotency-Key": "se-1"})
	expect(t, evRes, http.StatusCreated, "create safety event")
	ev := decode[safety.Event](t, evRes, "safety event")
	if ev.Kind != safety.KindPaymentAppDuringRiskyCall || ev.MemberID.String() != team.protected.memberID ||
		ev.AcknowledgedAt != nil || !strings.Contains(string(ev.Context), "25") {
		t.Fatalf("unexpected safety event: %+v", ev)
	}
	evReplay := e.do("POST", "/v1/safety-events", evBody, team.protected.access, headers{"Idempotency-Key": "se-1"})
	expect(t, evReplay, http.StatusCreated, "replay safety event")
	if evReplay.Header.Get("Idempotent-Replay") != "true" {
		t.Fatal("missing replay header on safety event")
	}
	evReplayed := decode[safety.Event](t, evReplay, "safety replay")
	if evReplayed.ID != ev.ID {
		t.Fatalf("replay id mismatch: %s vs %s", evReplayed.ID, ev.ID)
	}
	// Same key, different body -> 409.
	r := e.do("POST", "/v1/safety-events", map[string]any{"kind": "OTHER"}, team.protected.access,
		headers{"Idempotency-Key": "se-1"})
	expectCode(t, r, http.StatusConflict, "IDEMPOTENCY_KEY_REUSED", "safety idem reuse")

	// 6/min per member: first + replay + key-reuse conflict consumed 3; 3 more
	// are allowed; the 7th request in the window is 429.
	for i := 2; i < 5; i++ {
		r = e.do("POST", "/v1/safety-events", map[string]any{
			"kind": safety.KindScreenShareDetected, "context": map[string]any{"n": i},
		}, team.protected.access, headers{"Idempotency-Key": fmt.Sprintf("se-%d", i)})
		expect(t, r, http.StatusCreated, fmt.Sprintf("safety event %d", i))
	}
	limited := e.do("POST", "/v1/safety-events", map[string]any{"kind": "OTHER"}, team.protected.access,
		headers{"Idempotency-Key": "se-7"})
	expectCode(t, limited, http.StatusTooManyRequests, "RATE_LIMITED", "7th safety event")
	if limited.Header.Get("Retry-After") == "" {
		t.Fatal("missing Retry-After on safety rate limit")
	}
	// Refill after 1 minute.
	e.clk.Advance(time.Minute)

	// Listing is APPROVER/ADMIN only, newest-first paginated.
	r = e.do("GET", "/v1/safety-events", nil, team.protected.access, nil)
	expectCode(t, r, http.StatusForbidden, "FORBIDDEN", "protected list safety")
	listRes := e.do("GET", "/v1/safety-events?limit=2", nil, team.approver.access, nil)
	expect(t, listRes, http.StatusOK, "list safety")
	page := decode[struct {
		Events     []safety.Event `json:"events"`
		NextCursor *string        `json:"nextCursor"`
	}](t, listRes, "list safety")
	if len(page.Events) != 2 || page.NextCursor == nil {
		t.Fatalf("unexpected safety page: %+v", page)
	}
	// Ack: protected forbidden, approver ok, idempotent.
	r = e.do("PATCH", "/v1/safety-events/"+ev.ID.String()+"/ack", nil, team.protected.access, nil)
	expectCode(t, r, http.StatusForbidden, "FORBIDDEN", "protected ack")
	ackRes := e.do("PATCH", "/v1/safety-events/"+ev.ID.String()+"/ack", nil, team.approver.access, nil)
	expect(t, ackRes, http.StatusOK, "ack safety event")
	acked := decode[safety.Event](t, ackRes, "ack")
	if acked.AcknowledgedAt == nil || acked.AcknowledgedBy == nil ||
		acked.AcknowledgedBy.String() != team.approver.memberID {
		t.Fatalf("unexpected ack event: %+v", acked)
	}
	ackRes2 := e.do("PATCH", "/v1/safety-events/"+ev.ID.String()+"/ack", nil, team.admin.access, nil)
	expect(t, ackRes2, http.StatusOK, "ack idempotent")
	acked2 := decode[safety.Event](t, ackRes2, "ack2")
	if !acked2.AcknowledgedAt.Equal(*acked.AcknowledgedAt) || acked2.AcknowledgedBy.String() != team.approver.memberID {
		t.Fatalf("second ack changed acknowledger/time: %+v", acked2)
	}
	missingAck := e.do("PATCH", "/v1/safety-events/00000000-0000-0000-0000-000000000000/ack", nil, team.approver.access, nil)
	expectCode(t, missingAck, http.StatusNotFound, "NOT_FOUND", "ack missing event")

	// Fraud reports: attach to a request, idempotent, list, validation.
	fr := createRequestOK(t, e, team.protected, "fr-req", requestBody(e.clk.Now(), 50000, "ramesh@okaxis"))
	frBody := map[string]any{
		"requestId": fr.ID.String(),
		"details":   map[string]any{"note": "caller claimed bank", "channel": "phone"},
	}
	frRes := e.do("POST", "/v1/fraud-reports", frBody, team.protected.access, headers{"Idempotency-Key": "fr-1"})
	expect(t, frRes, http.StatusCreated, "create fraud report")
	report := decode[safety.FraudReport](t, frRes, "fraud report")
	if report.RequestID == nil || *report.RequestID != fr.ID || report.ReportedBy.String() != team.protected.memberID {
		t.Fatalf("unexpected fraud report: %+v", report)
	}
	frReplay := e.do("POST", "/v1/fraud-reports", frBody, team.protected.access, headers{"Idempotency-Key": "fr-1"})
	expect(t, frReplay, http.StatusCreated, "replay fraud report")
	if frReplay.Header.Get("Idempotent-Replay") != "true" {
		t.Fatal("missing replay header on fraud report")
	}
	r = e.do("POST", "/v1/fraud-reports", map[string]any{"details": map[string]any{"x": 1}}, team.protected.access,
		headers{"Idempotency-Key": "fr-1"})
	expectCode(t, r, http.StatusConflict, "IDEMPOTENCY_KEY_REUSED", "fraud idem reuse")
	// Fraud report allowed on terminal (cancelled) request.
	actOK(t, e, team.protected, fr.ID.String(), "cancel", nil)
	fr2Res := e.do("POST", "/v1/fraud-reports", map[string]any{
		"requestId": fr.ID.String(), "details": map[string]any{"after": "cancel"},
	}, team.protected.access, headers{"Idempotency-Key": "fr-2"})
	expect(t, fr2Res, http.StatusCreated, "fraud on cancelled request")
	// Validation errors.
	badFR := e.do("POST", "/v1/fraud-reports", map[string]any{"requestId": "nope"}, team.protected.access,
		headers{"Idempotency-Key": "fr-bad1"})
	expectCode(t, badFR, http.StatusBadRequest, "VALIDATION_FAILED", "bad fraud requestId")
	notFoundFR := e.do("POST", "/v1/fraud-reports", map[string]any{
		"requestId": "00000000-0000-0000-0000-000000000000",
	}, team.protected.access, headers{"Idempotency-Key": "fr-bad2"})
	expectCode(t, notFoundFR, http.StatusNotFound, "NOT_FOUND", "missing fraud request")
	badDetails := e.do("POST", "/v1/fraud-reports", map[string]any{"details": []int{1}}, team.protected.access,
		headers{"Idempotency-Key": "fr-bad3"})
	expectCode(t, badDetails, http.StatusBadRequest, "VALIDATION_FAILED", "non-object fraud details")

	// List fraud reports (APPROVER/ADMIN), protected forbidden.
	r = e.do("GET", "/v1/fraud-reports", nil, team.protected.access, nil)
	expectCode(t, r, http.StatusForbidden, "FORBIDDEN", "protected list fraud")
	frList := e.do("GET", "/v1/fraud-reports", nil, team.admin.access, nil)
	expect(t, frList, http.StatusOK, "list fraud")
	reports := decode[struct {
		Reports    []safety.FraudReport `json:"reports"`
		NextCursor *string              `json:"nextCursor"`
	}](t, frList, "fraud list")
	if len(reports.Reports) != 2 {
		t.Fatalf("fraud reports len=%d, want 2", len(reports.Reports))
	}

	// Outbox dispatch pushes safety.alert to approvers/admin with high priority,
	// not to the protected member.
	e.push.Reset()
	delivered, err := e.dispatcher.DispatchOnce(t.Context())
	if err != nil {
		t.Fatalf("DispatchOnce: %v", err)
	}
	if delivered == 0 {
		t.Fatal("dispatcher delivered 0 outbox rows")
	}
	foundSafetyPush := false
	for _, m := range e.push.Sent() {
		if m.Data["type"] != "safety.alert" {
			continue
		}
		foundSafetyPush = true
		if !m.HighPriority {
			t.Fatalf("safety.alert push not high priority: %+v", m)
		}
		hasAdmin, hasApprover, hasProtected := false, false, false
		for _, tok := range m.Tokens {
			switch tok {
			case "tok-admin":
				hasAdmin = true
			case "tok-approver":
				hasApprover = true
			case "tok-protected":
				hasProtected = true
			}
		}
		if !hasAdmin || !hasApprover || hasProtected {
			t.Fatalf("safety.alert push tokens wrong: %v", m.Tokens)
		}
	}
	if !foundSafetyPush {
		t.Fatalf("no safety.alert push found in %+v", e.push.Sent())
	}
	// Second dispatch is a no-op.
	delivered2, err := e.dispatcher.DispatchOnce(t.Context())
	if err != nil {
		t.Fatalf("DispatchOnce 2: %v", err)
	}
	if delivered2 != 0 {
		t.Fatalf("second dispatch delivered %d, want 0", delivered2)
	}

	// Audit log contains safety and fraud actions.
	auditRes := e.do("GET", "/v1/audit?limit=100", nil, team.admin.access, nil)
	expect(t, auditRes, http.StatusOK, "list audit")
	auditRaw := string(auditRes.Body)
	for _, action := range []string{"SAFETY_ALERT", "SAFETY_EVENT_ACKNOWLEDGED", "FRAUD_REPORTED"} {
		if !strings.Contains(auditRaw, action) {
			t.Fatalf("audit log missing %s", action)
		}
	}
}

func wsURL(e *testEnv, query string) string {
	base := strings.Replace(e.srv.URL, "http://", "ws://", 1)
	return base + "/v1/ws" + query
}

func readWSEvent(t *testing.T, conn *websocket.Conn, ctx context.Context) map[string]any {
	t.Helper()
	typ, raw, err := conn.Read(ctx)
	if err != nil {
		t.Fatalf("ws read: %v", err)
	}
	if typ != websocket.MessageText {
		t.Fatalf("ws message type = %v, want text", typ)
	}
	var out map[string]any
	if err := json.Unmarshal(raw, &out); err != nil {
		t.Fatalf("ws json: %v body=%s", err, raw)
	}
	return out
}

// TestRealtimeWSTicketOutboxAndCleanup covers D-13 WebSocket hello/events,
// one-time 30 s member-bound tickets, header auth, and cleanup.
func TestRealtimeWSTicketOutboxAndCleanup(t *testing.T) {
	e := newTestEnv(t, true)
	team := setupTeam(t, e)
	ctx, cancel := context.WithTimeout(context.Background(), 10*time.Second)
	defer cancel()

	// Ticket endpoint: member only, 30 s TTL.
	noMember := e.newDevice()
	e.login(noMember)
	r := e.do("POST", "/v1/ws/ticket", nil, noMember.access, nil)
	expectCode(t, r, http.StatusForbidden, "FORBIDDEN", "pre-membership ws ticket")

	tRes := e.do("POST", "/v1/ws/ticket", nil, team.protected.access, nil)
	expect(t, tRes, http.StatusCreated, "ws ticket")
	tk := decode[struct {
		Ticket    string    `json:"ticket"`
		ExpiresAt time.Time `json:"expiresAt"`
	}](t, tRes, "ws ticket")
	if tk.Ticket == "" || !tk.ExpiresAt.Equal(e.clk.Now().Add(30*time.Second)) {
		t.Fatalf("unexpected ticket response: %+v", tk)
	}

	// Connect with ticket; hello includes current familyVersion.
	famBefore := decode[family.FamilyView](t, e.do("GET", "/v1/families/me", nil, team.admin.access, nil), "family")
	conn, _, err := websocket.Dial(ctx, wsURL(e, "?ticket="+tk.Ticket), nil) //nolint:bodyclose // coder/websocket owns resp.Body
	if err != nil {
		t.Fatalf("ws dial ticket: %v", err)
	}
	hello := readWSEvent(t, conn, ctx)
	if hello["type"] != "hello" || hello["familyId"] != team.familyID {
		t.Fatalf("unexpected hello: %+v", hello)
	}
	if int(hello["version"].(float64)) != famBefore.Family.FamilyVersion {
		t.Fatalf("hello familyVersion=%v want %d", hello["version"], famBefore.Family.FamilyVersion)
	}

	// Same ticket cannot be reused.
	_, resp2, err2 := websocket.Dial(ctx, wsURL(e, "?ticket="+tk.Ticket), nil) //nolint:bodyclose // coder/websocket owns resp.Body
	if err2 == nil {
		t.Fatal("reused ws ticket unexpectedly succeeded")
	}
	if resp2 == nil || resp2.StatusCode != http.StatusUnauthorized {
		t.Fatalf("reused ticket status=%v err=%v", resp2, err2)
	}

	// Create a request and dispatch outbox; protected socket receives event.
	req := createRequestOK(t, e, team.protected, "ws-req", requestBody(e.clk.Now(), 50000, "ramesh@okaxis"))
	if _, err := e.dispatcher.DispatchOnce(ctx); err != nil {
		t.Fatalf("dispatch: %v", err)
	}
	var got map[string]any
	for i := 0; i < 20; i++ {
		ev := readWSEvent(t, conn, ctx)
		if ev["type"] == "request.created" && ev["entityId"] == req.ID.String() {
			got = ev
			break
		}
	}
	if got == nil {
		t.Fatal("did not receive request.created event on websocket")
	}
	if got["familyId"] != team.familyID || int(got["version"].(float64)) != req.Version {
		t.Fatalf("unexpected event envelope: %+v", got)
	}
	data, _ := got["data"].(map[string]any)
	if data["requestId"] != req.ID.String() || data["status"] != "PENDING" {
		t.Fatalf("unexpected event data: %+v", data)
	}
	_ = conn.Close(websocket.StatusNormalClosure, "done")

	// Authorization header auth works too (no ticket).
	hdrConn, _, err := websocket.Dial(ctx, wsURL(e, ""), &websocket.DialOptions{ //nolint:bodyclose // coder/websocket owns resp.Body
		HTTPHeader: http.Header{"Authorization": []string{"Bearer " + team.admin.access}},
	})
	if err != nil {
		t.Fatalf("ws dial header: %v", err)
	}
	hello2 := readWSEvent(t, hdrConn, ctx)
	if hello2["type"] != "hello" {
		t.Fatalf("header ws hello: %+v", hello2)
	}
	_ = hdrConn.Close(websocket.StatusNormalClosure, "done")

	// JWT in URL is never accepted.
	plain := e.do("GET", "/v1/ws?access_token="+team.admin.access, nil, "", nil)
	expectCode(t, plain, http.StatusUnauthorized, "UNAUTHENTICATED", "JWT in WS URL")

	// Expired ticket rejected (30 s TTL).
	expRes := e.do("POST", "/v1/ws/ticket", nil, team.admin.access, nil)
	expect(t, expRes, http.StatusCreated, "expiring ticket")
	expTk := decode[struct {
		Ticket string `json:"ticket"`
	}](t, expRes, "ticket")
	e.clk.Advance(31 * time.Second)
	_, respExp, errExp := websocket.Dial(ctx, wsURL(e, "?ticket="+expTk.Ticket), nil) //nolint:bodyclose // coder/websocket owns resp.Body
	if errExp == nil {
		t.Fatal("expired ticket unexpectedly succeeded")
	}
	if respExp == nil || respExp.StatusCode != http.StatusUnauthorized {
		t.Fatalf("expired ticket status=%v err=%v", respExp, errExp)
	}
	// Refresh tokens after advancing time.
	for _, d := range []*simDevice{team.admin, team.approver, team.protected} {
		_, rr := e.refresh(d)
		expect(t, rr, http.StatusOK, "refresh after clock advance")
	}

	// Ticket issued before member removal cannot connect afterwards.
	remRes := e.do("POST", "/v1/ws/ticket", nil, team.approver2.access, nil)
	expect(t, remRes, http.StatusCreated, "ticket before removal")
	remTk := decode[struct {
		Ticket string `json:"ticket"`
	}](t, remRes, "ticket")
	del := e.do("DELETE", "/v1/members/"+team.approver2.memberID, nil, team.admin.access, nil)
	expect(t, del, http.StatusNoContent, "remove approver2")
	_, respRem, errRem := websocket.Dial(ctx, wsURL(e, "?ticket="+remTk.Ticket), nil) //nolint:bodyclose // coder/websocket owns resp.Body
	if errRem == nil {
		t.Fatal("ticket for removed member unexpectedly succeeded")
	}
	if respRem == nil || respRem.StatusCode != http.StatusUnauthorized {
		t.Fatalf("removed member ticket status=%v err=%v", respRem, errRem)
	}

	// Cleanup removes expired WS tickets and expired idempotency keys.
	if err := e.dispatcher.Cleanup(ctx); err != nil {
		t.Fatalf("Cleanup: %v", err)
	}
	var remainingTickets int
	if err := e.pool.QueryRow(t.Context(), `SELECT count(*) FROM ws_tickets WHERE expires_at < $1`, e.clk.Now()).Scan(&remainingTickets); err != nil || remainingTickets != 0 {
		t.Fatalf("expired ws tickets remaining=%d err=%v", remainingTickets, err)
	}

	// CloseAll closes active sockets and Serve handlers drain (ActiveCount -> 0)
	// within the graceful-shutdown window.
	drainConn, _, err := websocket.Dial(ctx, wsURL(e, ""), &websocket.DialOptions{ //nolint:bodyclose // coder/websocket owns resp.Body
		HTTPHeader: http.Header{"Authorization": []string{"Bearer " + team.admin.access}},
	})
	if err != nil {
		t.Fatalf("ws dial drain: %v", err)
	}
	_ = readWSEvent(t, drainConn, ctx)
	if e.hub.Count() != 1 || e.hub.ActiveCount() < 1 {
		t.Fatalf("expected active ws: count=%d active=%d", e.hub.Count(), e.hub.ActiveCount())
	}
	e.hub.CloseAll()
	deadline := time.Now().Add(3 * time.Second)
	for e.hub.ActiveCount() != 0 && time.Now().Before(deadline) {
		time.Sleep(10 * time.Millisecond)
	}
	if e.hub.ActiveCount() != 0 {
		t.Fatalf("ws handlers did not drain: active=%d", e.hub.ActiveCount())
	}
	if e.hub.Count() != 0 {
		t.Fatalf("ws count after CloseAll=%d", e.hub.Count())
	}
}
