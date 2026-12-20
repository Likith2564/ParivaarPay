package httpapi

import (
	"context"
	"errors"
	"net/http"
	"testing"
	"time"

	"github.com/coder/websocket"

	"parivaarpay/internal/family"
	"parivaarpay/internal/push"
)

type recordingPushSender struct {
	messages []push.Message
	result   push.Result
	err      error
}

func (s *recordingPushSender) Send(_ context.Context, msg push.Message) (push.Result, error) {
	s.messages = append(s.messages, msg)
	return s.result, s.err
}

func registerPush(t *testing.T, e *testEnv, d *simDevice, token string) {
	t.Helper()
	r := e.do("PUT", "/v1/devices/me/push-token", map[string]any{"pushToken": token}, d.access, nil)
	expect(t, r, http.StatusNoContent, "set push token")
}

func tokensSet(tokens []string) map[string]bool {
	out := make(map[string]bool, len(tokens))
	for _, t := range tokens {
		out[t] = true
	}
	return out
}

// TestM3PushMatrixAndWSLockEvent covers PRODUCT §13 routing/priorities and
// the lock event payload used by "Priya is paying" UI (M3).
func TestM3PushMatrixAndWSLockEvent(t *testing.T) {
	e := newTestEnv(t, true)
	team := setupTeam(t, e)
	// Drain setup events before tokens exist so only M3 mutations create pushes.
	if _, err := e.dispatcher.DispatchOnce(context.Background()); err != nil {
		t.Fatalf("drain setup outbox: %v", err)
	}
	registerPush(t, e, team.admin, "tok-admin")
	registerPush(t, e, team.approver, "tok-a1")
	registerPush(t, e, team.approver2, "tok-a2")
	registerPush(t, e, team.protected, "tok-protected")

	ctx, cancel := context.WithTimeout(context.Background(), 10*time.Second)
	defer cancel()
	conn, _, err := websocket.Dial(ctx, wsURL(e, ""), &websocket.DialOptions{ //nolint:bodyclose // coder/websocket owns resp.Body
		HTTPHeader: http.Header{"Authorization": []string{"Bearer " + team.protected.access}},
	})
	if err != nil {
		t.Fatalf("ws dial: %v", err)
	}
	defer func() { _ = conn.Close(websocket.StatusNormalClosure, "done") }()
	if hello := readWSEvent(t, conn, ctx); hello["type"] != "hello" {
		t.Fatalf("hello=%+v", hello)
	}

	// New request: approvers + admin high priority; protected (requester) not pushed.
	e.push.Reset()
	req := createRequestOK(t, e, team.protected, "m3-push-req", requestBody(e.clk.Now(), 50000, "ramesh@okaxis"))
	if _, err := e.dispatcher.DispatchOnce(ctx); err != nil {
		t.Fatalf("dispatch created: %v", err)
	}
	sent := e.push.Sent()
	if len(sent) != 1 {
		t.Fatalf("request.created pushes=%d, want 1: %+v", len(sent), sent)
	}
	created := sent[0]
	if created.Data["type"] != "request.created" || !created.HighPriority || created.Data["priority"] != "high" {
		t.Fatalf("request.created push=%+v", created)
	}
	have := tokensSet(created.Tokens)
	if !have["tok-a1"] || !have["tok-a2"] || !have["tok-admin"] || have["tok-protected"] {
		t.Fatalf("request.created tokens=%v", created.Tokens)
	}
	// Drain the request.created WS event.
	ev := readWSEvent(t, conn, ctx)
	for i := 0; i < 5 && ev["type"] != "request.created"; i++ {
		ev = readWSEvent(t, conn, ctx)
	}
	if ev["type"] != "request.created" {
		t.Fatalf("ws missing request.created: %+v", ev)
	}

	// Claim emits request.updated APPROVING with lockHolderId (WS only, no push).
	e.push.Reset()
	claimed := actOK(t, e, team.approver, req.ID.String(), "claim", nil)
	if claimed.Status != "APPROVING" {
		t.Fatalf("claimed status=%s", claimed.Status)
	}
	if _, err := e.dispatcher.DispatchOnce(ctx); err != nil {
		t.Fatalf("dispatch claim: %v", err)
	}
	if got := len(e.push.Sent()); got != 0 {
		t.Fatalf("claim should be ws-only, got %d pushes: %+v", got, e.push.Sent())
	}
	var lockEv map[string]any
	for i := 0; i < 5; i++ {
		candidate := readWSEvent(t, conn, ctx)
		if candidate["type"] == "request.updated" {
			lockEv = candidate
			break
		}
	}
	if lockEv == nil {
		t.Fatal("missing request.updated ws event on claim")
	}
	data, _ := lockEv["data"].(map[string]any)
	if data["status"] != "APPROVING" || data["lockHolderId"] != team.approver.memberID ||
		int(lockEv["version"].(float64)) != claimed.Version {
		t.Fatalf("lock event=%+v", lockEv)
	}

	// Launch stays APPROVING and ws-only.
	e.push.Reset()
	actOK(t, e, team.approver, req.ID.String(), "launch", nil)
	if _, err := e.dispatcher.DispatchOnce(ctx); err != nil {
		t.Fatalf("dispatch launch: %v", err)
	}
	if got := len(e.push.Sent()); got != 0 {
		t.Fatalf("launch pushes=%d, want 0", got)
	}

	// Paid result: parent high, approvers/admin low.
	e.push.Reset()
	paid := actOK(t, e, team.approver, req.ID.String(), "result", map[string]any{
		"status": "SUCCESS", "txnRef": "UTR-M3", "rawResponse": "Status=SUCCESS&txnRef=UTR-M3",
	})
	if paid.Status != "PAID" {
		t.Fatalf("paid status=%s", paid.Status)
	}
	if _, err := e.dispatcher.DispatchOnce(ctx); err != nil {
		t.Fatalf("dispatch result: %v", err)
	}
	sent = e.push.Sent()
	if len(sent) != 2 {
		t.Fatalf("paid pushes=%d, want 2 (parent high + approvers low): %+v", len(sent), sent)
	}
	var parentPush, approverPush *push.Message
	for i := range sent {
		m := sent[i]
		if m.Data["type"] != "request.updated" || m.Data["status"] != "PAID" {
			t.Fatalf("paid push data=%+v", m.Data)
		}
		if m.HighPriority {
			parentPush = &sent[i]
		} else {
			approverPush = &sent[i]
		}
	}
	if parentPush == nil || approverPush == nil {
		t.Fatalf("paid priorities wrong: %+v", sent)
	}
	if hp := tokensSet(parentPush.Tokens); !hp["tok-protected"] || len(hp) != 1 || parentPush.Data["priority"] != "high" {
		t.Fatalf("parent push=%+v", parentPush)
	}
	if ap := tokensSet(approverPush.Tokens); !ap["tok-a1"] || !ap["tok-a2"] || !ap["tok-admin"] || ap["tok-protected"] {
		t.Fatalf("approver push=%+v", approverPush)
	}
	if approverPush.Data["priority"] != "normal" {
		t.Fatalf("approver priority=%+v", approverPush.Data)
	}

	// Ambiguous result -> UNCONFIRMED: approvers/admin high push asking
	// "Did the payment go through?"; parent is not pushed.
	req2 := createRequestOK(t, e, team.protected, "m3-push-req2", requestBody(e.clk.Now(), 60000, "ramesh@okaxis"))
	if _, err := e.dispatcher.DispatchOnce(ctx); err != nil {
		t.Fatalf("dispatch req2 created: %v", err)
	}
	e.push.Reset()
	actOK(t, e, team.approver, req2.ID.String(), "claim", nil)
	if _, err := e.dispatcher.DispatchOnce(ctx); err != nil {
		t.Fatalf("dispatch req2 claim: %v", err)
	}
	actOK(t, e, team.approver, req2.ID.String(), "launch", nil)
	if _, err := e.dispatcher.DispatchOnce(ctx); err != nil {
		t.Fatalf("dispatch req2 launch: %v", err)
	}
	unconf := actOK(t, e, team.approver, req2.ID.String(), "result", map[string]any{"status": "SUBMITTED"})
	if unconf.Status != "UNCONFIRMED" {
		t.Fatalf("ambiguous result status=%s", unconf.Status)
	}
	if _, err := e.dispatcher.DispatchOnce(ctx); err != nil {
		t.Fatalf("dispatch req2 result: %v", err)
	}
	sent = e.push.Sent()
	if len(sent) != 1 || sent[0].Data["type"] != "request.updated" || sent[0].Data["status"] != "UNCONFIRMED" {
		t.Fatalf("unconfirmed pushes=%+v", sent)
	}
	if !sent[0].HighPriority || sent[0].Data["priority"] != "high" {
		t.Fatalf("unconfirmed push must be high priority: %+v", sent[0])
	}
	if tp := tokensSet(sent[0].Tokens); !tp["tok-a1"] || !tp["tok-a2"] || !tp["tok-admin"] || tp["tok-protected"] {
		t.Fatalf("unconfirmed tokens=%v", sent[0].Tokens)
	}

	// Pending member: admin-only push.
	pending := e.newDevice()
	e.login(pending)
	inv := createInvite(t, e, team.admin, "APPROVER", "m3-inv-pending")
	redeem := e.do("POST", "/v1/invites/"+inv.Token+"/redeem", map[string]string{"displayName": "New Approver", "locale": "en"},
		pending.access, headers{"Idempotency-Key": "m3-redeem-pending"})
	expect(t, redeem, http.StatusCreated, "redeem pending")
	red := decode[family.RedeemResult](t, redeem, "redeem pending")
	pending.memberID = red.Member.ID.String()
	pending.access = red.AccessToken
	e.push.Reset()
	if _, err := e.dispatcher.DispatchOnce(ctx); err != nil {
		t.Fatalf("dispatch pending: %v", err)
	}
	sent = e.push.Sent()
	if len(sent) != 1 || sent[0].Data["type"] != "member.changed" {
		t.Fatalf("pending member pushes=%+v", sent)
	}
	if tp := tokensSet(sent[0].Tokens); len(tp) != 1 || !tp["tok-admin"] {
		t.Fatalf("pending member tokens=%v, want admin only", sent[0].Tokens)
	}
}

// TestM3InvalidPushTokenDroppedAndMetrics verifies FCM invalid-token cleanup,
// push metrics callbacks, and best-effort delivery after failures.
func TestM3InvalidPushTokenDroppedAndMetrics(t *testing.T) {
	e := newTestEnv(t, true)
	team := setupTeam(t, e)
	if _, err := e.dispatcher.DispatchOnce(context.Background()); err != nil {
		t.Fatalf("drain setup outbox: %v", err)
	}
	registerPush(t, e, team.approver, "tok-stale")
	registerPush(t, e, team.protected, "tok-good")

	sender := &recordingPushSender{
		result: push.Result{Failed: 1, InvalidTokens: []string{"tok-stale"}},
		err:    errors.New("push: one failed"),
	}
	e.dispatcher.Push = sender
	sentN, failedN := 0, 0
	e.dispatcher.OnPushSent = func(n int) { sentN += n }
	e.dispatcher.OnPushFailed = func(n int) { failedN += n }

	createRequestOK(t, e, team.protected, "m3-invalid-token", requestBody(e.clk.Now(), 50000, "ramesh@okaxis"))
	delivered, err := e.dispatcher.DispatchOnce(context.Background())
	if err != nil {
		t.Fatalf("dispatch: %v", err)
	}
	if delivered == 0 {
		t.Fatal("dispatcher delivered 0 rows")
	}
	if len(sender.messages) == 0 {
		t.Fatal("push sender not called")
	}
	var stale *string
	if err := e.pool.QueryRow(context.Background(), `SELECT push_token FROM devices WHERE id = $1`, team.approver.deviceID).Scan(&stale); err != nil {
		t.Fatalf("query stale token: %v", err)
	}
	if stale != nil {
		t.Fatalf("invalid token not cleared: %q", *stale)
	}
	if failedN != 1 {
		t.Fatalf("OnPushFailed=%d, want 1", failedN)
	}
	if sentN != 0 {
		t.Fatalf("OnPushSent=%d, want 0", sentN)
	}

	// Subsequent dispatch does not retry the delivered row.
	again, err := e.dispatcher.DispatchOnce(context.Background())
	if err != nil || again != 0 {
		t.Fatalf("second dispatch=%d err=%v", again, err)
	}

	// Push token uniqueness: registering same token on another device clears first.
	e.dispatcher.Push = e.push
	registerPush(t, e, team.approver2, "tok-shared")
	registerPush(t, e, team.approver, "tok-shared")
	var a1Tok, a2Tok *string
	_ = e.pool.QueryRow(context.Background(), `SELECT push_token FROM devices WHERE id = $1`, team.approver.deviceID).Scan(&a1Tok)
	_ = e.pool.QueryRow(context.Background(), `SELECT push_token FROM devices WHERE id = $1`, team.approver2.deviceID).Scan(&a2Tok)
	if a1Tok == nil || *a1Tok != "tok-shared" || a2Tok != nil {
		t.Fatalf("token uniqueness wrong: a1=%v a2=%v", a1Tok, a2Tok)
	}
}
