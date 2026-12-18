package httpapi

import (
	"bytes"
	"context"
	"crypto/ecdsa"
	"crypto/elliptic"
	"crypto/rand"
	"crypto/sha256"
	"encoding/base64"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"log/slog"
	"net/http"
	"net/http/httptest"
	"os"
	"strings"
	"sync"
	"testing"
	"time"

	"github.com/golang-migrate/migrate/v4"
	_ "github.com/golang-migrate/migrate/v4/database/postgres"
	"github.com/golang-migrate/migrate/v4/source/iofs"
	"github.com/google/uuid"
	"github.com/jackc/pgx/v5/pgxpool"

	"parivaarpay/db"
	"parivaarpay/internal/apperr"
	"parivaarpay/internal/auth"
	"parivaarpay/internal/family"
	"parivaarpay/internal/outbox"
	"parivaarpay/internal/platform/clock"
	"parivaarpay/internal/push"
	"parivaarpay/internal/realtime"
	"parivaarpay/internal/request"
)

var (
	migrateOnce sync.Once
	migrateErr  error
)

func testPool(t *testing.T) *pgxpool.Pool {
	t.Helper()
	dsn := os.Getenv("TEST_DATABASE_URL")
	if dsn == "" {
		t.Skip("TEST_DATABASE_URL not set; skipping Postgres integration test")
	}
	migrateOnce.Do(func() {
		src, err := iofs.New(db.Migrations, "migrations")
		if err != nil {
			migrateErr = err
			return
		}
		m, err := migrate.NewWithSourceInstance("iofs", src, dsn)
		if err != nil {
			migrateErr = err
			return
		}
		defer m.Close()
		if err := m.Up(); err != nil && !errors.Is(err, migrate.ErrNoChange) {
			migrateErr = err
		}
	})
	if migrateErr != nil {
		t.Fatalf("migrate test database: %v", migrateErr)
	}
	pool, err := pgxpool.New(context.Background(), dsn)
	if err != nil {
		t.Fatalf("connect test database: %v", err)
	}
	t.Cleanup(pool.Close)
	// Tests truncate all family/device data. families/devices cascade to all
	// family-owned tables.
	if _, err := pool.Exec(context.Background(),
		`TRUNCATE TABLE families, devices, idempotency_keys RESTART IDENTITY CASCADE`); err != nil {
		t.Fatalf("truncate: %v", err)
	}
	return pool
}

type testEnv struct {
	t          *testing.T
	srv        *httptest.Server
	clk        *clock.Fake
	pool       *pgxpool.Pool
	tokens     *auth.TokenService
	authSvc    *auth.Service
	famSvc     *family.Service
	reqSvc     *request.Service
	hub        *realtime.Hub
	push       *push.Stub
	dispatcher *outbox.Dispatcher
	trusted    bool
	reqSeq     int
}

func newTestEnv(t *testing.T, trusted bool) *testEnv {
	t.Helper()
	pool := testPool(t)
	clk := &clock.Fake{T: time.Date(2026, 12, 8, 10, 0, 0, 0, time.UTC)}
	seed := make([]byte, 32)
	for i := range seed {
		seed[i] = byte(i + 7)
	}
	tokens, err := auth.NewTokenService(seed)
	if err != nil {
		t.Fatalf("tokens: %v", err)
	}
	log := slog.New(slog.NewTextHandler(io.Discard, nil))
	var trustedProxies []string
	if trusted {
		trustedProxies = []string{"127.0.0.1/32", "::1/128"}
	}
	hub := realtime.NewHub()
	pusher := push.NewStub()
	dispatcher := &outbox.Dispatcher{Pool: pool, Clock: clk, Hub: hub, Push: pusher, Logger: log}
	router := NewRouter(Deps{
		Pool:           pool,
		Logger:         log,
		Clock:          clk,
		Tokens:         tokens,
		BaseURL:        "https://parivaarpay.test",
		TrustedProxies: trustedProxies,
		Hub:            hub,
		Push:           pusher,
		Outbox:         dispatcher,
	})
	srv := httptest.NewServer(router)
	t.Cleanup(srv.Close)
	return &testEnv{
		t:          t,
		srv:        srv,
		clk:        clk,
		pool:       pool,
		tokens:     tokens,
		authSvc:    &auth.Service{Pool: pool, Clock: clk, Tokens: tokens},
		famSvc:     &family.Service{Pool: pool, Clock: clk, Tokens: tokens, BaseURL: "https://parivaarpay.test"},
		reqSvc:     &request.Service{Pool: pool, Clock: clk},
		hub:        hub,
		push:       pusher,
		dispatcher: dispatcher,
		trusted:    trusted,
	}
}

type apiResp struct {
	Status int
	Header http.Header
	Body   []byte
}

func (r apiResp) code() string {
	var p struct {
		Code string `json:"code"`
	}
	_ = json.Unmarshal(r.Body, &p)
	return p.Code
}

func (r apiResp) fields() []apperr.FieldError {
	var p struct {
		Errors []apperr.FieldError `json:"errors"`
	}
	_ = json.Unmarshal(r.Body, &p)
	return p.Errors
}

func (r apiResp) String() string {
	return fmt.Sprintf("status=%d body=%s", r.Status, strings.TrimSpace(string(r.Body)))
}

type headers map[string]string

func (e *testEnv) do(method, path string, body any, token string, h headers) apiResp {
	e.t.Helper()
	var rdr io.Reader
	switch v := body.(type) {
	case nil:
	case string:
		rdr = strings.NewReader(v)
	case []byte:
		rdr = bytes.NewReader(v)
	default:
		raw, err := json.Marshal(v)
		if err != nil {
			e.t.Fatalf("marshal body: %v", err)
		}
		rdr = bytes.NewReader(raw)
	}
	req, err := http.NewRequest(method, e.srv.URL+path, rdr)
	if err != nil {
		e.t.Fatalf("new request: %v", err)
	}
	if body != nil {
		req.Header.Set("Content-Type", "application/json")
	}
	if token != "" {
		req.Header.Set("Authorization", "Bearer "+token)
	}
	if _, ok := h["X-Forwarded-For"]; !ok && e.trusted {
		// Distinct simulated client IP per call so unrelated calls never share
		// a rate-limit bucket. Tests that exercise IP limits set the header.
		e.reqSeq++
		req.Header.Set("X-Forwarded-For", fmt.Sprintf("10.%d.%d.%d", (e.reqSeq/60000)%250, (e.reqSeq/250)%250, e.reqSeq%250+1))
	}
	for k, v := range h {
		req.Header.Set(k, v)
	}
	resp, err := http.DefaultClient.Do(req)
	if err != nil {
		e.t.Fatalf("%s %s: %v", method, path, err)
	}
	defer resp.Body.Close()
	raw, err := io.ReadAll(resp.Body)
	if err != nil {
		e.t.Fatalf("read response: %v", err)
	}
	return apiResp{Status: resp.StatusCode, Header: resp.Header, Body: raw}
}

func expect(t *testing.T, r apiResp, want int, label string) {
	t.Helper()
	if r.Status != want {
		t.Fatalf("%s: want status %d, got %s", label, want, r)
	}
}

func expectCode(t *testing.T, r apiResp, wantStatus int, wantCode string, label string) {
	t.Helper()
	if r.Status != wantStatus || r.code() != wantCode {
		t.Fatalf("%s: want %d %s, got %s", label, wantStatus, wantCode, r)
	}
}

func decode[T any](t *testing.T, r apiResp, label string) T {
	t.Helper()
	var v T
	if err := json.Unmarshal(r.Body, &v); err != nil {
		t.Fatalf("%s: decode %s: %v", label, r, err)
	}
	return v
}

type simDevice struct {
	key      *ecdsa.PrivateKey
	deviceID string
	memberID string
	access   string
	refresh  string
}

func (e *testEnv) newDevice() *simDevice {
	e.t.Helper()
	key, err := ecdsa.GenerateKey(elliptic.P256(), rand.Reader)
	if err != nil {
		e.t.Fatalf("generate key: %v", err)
	}
	pub := elliptic.Marshal(elliptic.P256(), key.PublicKey.X, key.PublicKey.Y)
	if len(pub) != 65 || pub[0] != 0x04 {
		e.t.Fatalf("unexpected raw public key length %d", len(pub))
	}
	r := e.do("POST", "/v1/devices", map[string]any{
		"publicKey":  base64.StdEncoding.EncodeToString(pub),
		"platform":   "android",
		"model":      "Pixel Test",
		"osVersion":  "14",
		"appVersion": "0.1.0",
		"locale":     "en",
	}, "", nil)
	expect(e.t, r, http.StatusCreated, "register device")
	var out struct {
		DeviceID string `json:"deviceId"`
	}
	out = decode[struct {
		DeviceID string `json:"deviceId"`
	}](e.t, r, "register")
	return &simDevice{key: key, deviceID: out.DeviceID}
}

func signMsg(t *testing.T, key *ecdsa.PrivateKey, msg string) string {
	t.Helper()
	h := sha256.Sum256([]byte(msg))
	sig, err := ecdsa.SignASN1(rand.Reader, key, h[:])
	if err != nil {
		t.Fatalf("sign: %v", err)
	}
	return base64.StdEncoding.EncodeToString(sig)
}

func (e *testEnv) challenge(deviceID string) string {
	e.t.Helper()
	r := e.do("POST", "/v1/auth/challenge", map[string]string{"deviceId": deviceID}, "", nil)
	expect(e.t, r, http.StatusOK, "challenge")
	var ch struct {
		Nonce     string    `json:"nonce"`
		ExpiresAt time.Time `json:"expiresAt"`
	}
	ch = decode[struct {
		Nonce     string    `json:"nonce"`
		ExpiresAt time.Time `json:"expiresAt"`
	}](e.t, r, "challenge")
	if ch.Nonce == "" {
		e.t.Fatal("empty nonce")
	}
	return ch.Nonce
}

func (e *testEnv) login(d *simDevice) auth.TokenPair {
	e.t.Helper()
	nonce := e.challenge(d.deviceID)
	sig := signMsg(e.t, d.key, nonce+"."+d.deviceID)
	r := e.do("POST", "/v1/auth/token", map[string]string{
		"deviceId": d.deviceID, "nonce": nonce, "signature": sig,
	}, "", nil)
	expect(e.t, r, http.StatusOK, "auth token")
	pair := decode[auth.TokenPair](e.t, r, "auth token")
	d.access, d.refresh = pair.AccessToken, pair.RefreshToken
	return pair
}

func (e *testEnv) refresh(d *simDevice) (auth.TokenPair, apiResp) {
	e.t.Helper()
	r := e.do("POST", "/v1/auth/refresh", map[string]string{"refreshToken": d.refresh}, "", nil)
	if r.Status != http.StatusOK {
		return auth.TokenPair{}, r
	}
	pair := decode[auth.TokenPair](e.t, r, "refresh")
	d.access, d.refresh = pair.AccessToken, pair.RefreshToken
	return pair, r
}

func TestM1aEndToEnd(t *testing.T) {
	e := newTestEnv(t, true)

	// --- D-1/D-2: registration, challenge, signature, token -----------------
	admin := e.newDevice()

	// Duplicate registration returns the same device id (idempotent).
	pub := elliptic.Marshal(elliptic.P256(), admin.key.PublicKey.X, admin.key.PublicKey.Y)
	dup := e.do("POST", "/v1/devices", map[string]any{
		"publicKey": base64.StdEncoding.EncodeToString(pub), "platform": "android",
	}, "", nil)
	expect(t, dup, http.StatusOK, "duplicate device registration")
	var dupOut struct {
		DeviceID string `json:"deviceId"`
	}
	dupOut = decode[struct {
		DeviceID string `json:"deviceId"`
	}](t, dup, "dup")
	if dupOut.DeviceID != admin.deviceID {
		t.Fatalf("duplicate registration deviceId=%s, want %s", dupOut.DeviceID, admin.deviceID)
	}

	// Invalid public key is rejected with a field error.
	badReg := e.do("POST", "/v1/devices", map[string]any{
		"publicKey": base64.StdEncoding.EncodeToString([]byte("not-a-key")), "platform": "android",
	}, "", nil)
	expectCode(t, badReg, http.StatusBadRequest, "VALIDATION_FAILED", "bad public key")
	if fs := badReg.fields(); len(fs) == 0 || fs[0].Field != "publicKey" {
		t.Fatalf("expected publicKey field error, got %s", badReg)
	}
	badPlatform := e.do("POST", "/v1/devices", map[string]any{
		"publicKey": base64.StdEncoding.EncodeToString(pub), "platform": "windows",
	}, "", nil)
	expectCode(t, badPlatform, http.StatusBadRequest, "VALIDATION_FAILED", "bad platform")

	// Challenge single-active: issuing a second invalidates the first.
	firstNonce := e.challenge(admin.deviceID)
	nonce := e.challenge(admin.deviceID)
	oldAttempt := e.do("POST", "/v1/auth/token", map[string]string{
		"deviceId": admin.deviceID, "nonce": firstNonce, "signature": signMsg(t, admin.key, firstNonce+"."+admin.deviceID),
	}, "", nil)
	expectCode(t, oldAttempt, http.StatusUnauthorized, "CHALLENGE_INVALID", "old nonce")

	// Wrong key signature fails and does not consume the challenge.
	wrongKey, _ := ecdsa.GenerateKey(elliptic.P256(), rand.Reader)
	badSig := e.do("POST", "/v1/auth/token", map[string]string{
		"deviceId": admin.deviceID, "nonce": nonce, "signature": signMsg(t, wrongKey, nonce+"."+admin.deviceID),
	}, "", nil)
	expectCode(t, badSig, http.StatusUnauthorized, "INVALID_SIGNATURE", "wrong signature")

	// Correct signature succeeds; replaying the nonce fails.
	goodSig := signMsg(t, admin.key, nonce+"."+admin.deviceID)
	okTok := e.do("POST", "/v1/auth/token", map[string]string{
		"deviceId": admin.deviceID, "nonce": nonce, "signature": goodSig,
	}, "", nil)
	expect(t, okTok, http.StatusOK, "token exchange")
	pair := decode[auth.TokenPair](t, okTok, "token")
	if pair.AccessToken == "" || pair.RefreshToken == "" || pair.ExpiresIn != 900 || pair.TokenType != "Bearer" {
		t.Fatalf("unexpected token pair: %+v", pair)
	}
	admin.access, admin.refresh = pair.AccessToken, pair.RefreshToken
	replayNonce := e.do("POST", "/v1/auth/token", map[string]string{
		"deviceId": admin.deviceID, "nonce": nonce, "signature": goodSig,
	}, "", nil)
	expectCode(t, replayNonce, http.StatusUnauthorized, "CHALLENGE_INVALID", "nonce replay")

	// Expired challenge cannot be used.
	expNonce := e.challenge(admin.deviceID)
	e.clk.Advance(121 * time.Second)
	expCh := e.do("POST", "/v1/auth/token", map[string]string{
		"deviceId": admin.deviceID, "nonce": expNonce, "signature": signMsg(t, admin.key, expNonce+"."+admin.deviceID),
	}, "", nil)
	expectCode(t, expCh, http.StatusUnauthorized, "CHALLENGE_INVALID", "expired challenge")

	// No auth header on protected route.
	noAuth := e.do("GET", "/v1/families/me", nil, "", nil)
	expectCode(t, noAuth, http.StatusUnauthorized, "UNAUTHENTICATED", "no auth")
	// Pre-membership token cannot read a family.
	preFamily := e.do("GET", "/v1/families/me", nil, admin.access, nil)
	// access token was issued before the 121 s advance; it is still valid.
	expectCode(t, preFamily, http.StatusForbidden, "FORBIDDEN", "pre-membership get family")

	// --- D-14: family creation ----------------------------------------------
	// Stale (expired) token must be refreshed first: the 15-min access token is fine
	// after 121 s, so keep using it.
	createFam := e.do("POST", "/v1/families", map[string]any{
		"displayName": "Sharma Family", "adminName": "Rahul", "adminPin": "123456", "locale": "hi",
	}, admin.access, nil)
	expect(t, createFam, http.StatusCreated, "create family")
	famRes := decode[family.CreateFamilyResult](t, createFam, "create family")
	if famRes.Family.ID == uuid.Nil || famRes.Member.Role != "ADMIN" || famRes.Member.Status != "ACTIVE" {
		t.Fatalf("unexpected family result: %+v", famRes)
	}
	if got := len(strings.Split(famRes.RecoveryCode, "-")); got != 6 {
		t.Fatalf("recovery code format: %q", famRes.RecoveryCode)
	}
	admin.memberID = famRes.Member.ID.String()
	admin.access = famRes.AccessToken // fresh token with membership claims
	familyID := famRes.Family.ID.String()

	// Creating a second family with the same device conflicts.
	secondFam := e.do("POST", "/v1/families", map[string]any{
		"displayName": "Other", "adminName": "Rahul", "adminPin": "654321",
	}, admin.access, nil)
	expectCode(t, secondFam, http.StatusConflict, "ALREADY_IN_FAMILY", "second family")

	// Validation errors carry field errors.
	badFam := e.do("POST", "/v1/families", map[string]any{
		"displayName": "", "adminName": "X", "adminPin": "12ab",
	}, admin.access, nil)
	expectCode(t, badFam, http.StatusBadRequest, "VALIDATION_FAILED", "bad family fields")
	if len(badFam.fields()) < 2 {
		t.Fatalf("expected multiple field errors, got %s", badFam)
	}

	// Family view as admin.
	getFam := e.do("GET", "/v1/families/me", nil, admin.access, nil)
	expect(t, getFam, http.StatusOK, "get family")
	view := decode[family.FamilyView](t, getFam, "get family")
	if view.Family.ID.String() != familyID || len(view.Members) != 1 || view.Rules.MaxAmountPaise != family.DefaultMaxAmount {
		t.Fatalf("unexpected family view: %+v", view)
	}

	// --- D-15/D-5: invites, idempotency, redeem, confirm --------------------
	// Idempotency-Key is mandatory.
	noKey := e.do("POST", "/v1/invites", map[string]string{"role": "APPROVER"}, admin.access, nil)
	expectCode(t, noKey, http.StatusBadRequest, "IDEMPOTENCY_KEY_REQUIRED", "invite without idem key")

	inv1 := e.do("POST", "/v1/invites", map[string]string{"role": "APPROVER"}, admin.access, headers{"Idempotency-Key": "inv-1"})
	expect(t, inv1, http.StatusCreated, "create invite")
	invite1 := decode[family.InviteResult](t, inv1, "invite")
	if invite1.Token == "" || invite1.Role != "APPROVER" || !strings.HasSuffix(invite1.URL, "/i/"+invite1.Token) {
		t.Fatalf("unexpected invite: %+v", invite1)
	}
	if invite1.ExpiresAt.Sub(e.clk.Now()) != family.InviteTTL {
		t.Fatalf("invite ttl = %v", invite1.ExpiresAt.Sub(e.clk.Now()))
	}

	// Replay SAME key + SAME body returns stored response with header.
	inv1Replay := e.do("POST", "/v1/invites", map[string]string{"role": "APPROVER"}, admin.access, headers{"Idempotency-Key": "inv-1"})
	expect(t, inv1Replay, http.StatusCreated, "replay invite")
	if inv1Replay.Header.Get("Idempotent-Replay") != "true" {
		t.Fatal("missing Idempotent-Replay header")
	}
	invite1Replay := decode[family.InviteResult](t, inv1Replay, "invite replay")
	if invite1Replay.InviteID != invite1.InviteID || invite1Replay.Token != invite1.Token {
		t.Fatalf("replay returned different invite: %+v vs %+v", invite1Replay, invite1)
	}

	// Same key + DIFFERENT body is a conflict.
	inv1Mismatch := e.do("POST", "/v1/invites", map[string]string{"role": "PROTECTED"}, admin.access, headers{"Idempotency-Key": "inv-1"})
	expectCode(t, inv1Mismatch, http.StatusConflict, "IDEMPOTENCY_KEY_REUSED", "idem key reuse")

	// Invalid invite role rejected.
	badRole := e.do("POST", "/v1/invites", map[string]string{"role": "ADMIN"}, admin.access, headers{"Idempotency-Key": "inv-bad"})
	expectCode(t, badRole, http.StatusBadRequest, "VALIDATION_FAILED", "invite admin role")

	// Second member (B = Kiran), redeemed -> PENDING_CONFIRMATION.
	approver := e.newDevice()
	e.login(approver)
	redeem := e.do("POST", "/v1/invites/"+invite1.Token+"/redeem", map[string]string{
		"displayName": "Kiran", "locale": "hi",
	}, approver.access, headers{"Idempotency-Key": "rd-1"})
	expect(t, redeem, http.StatusCreated, "redeem invite")
	red := decode[family.RedeemResult](t, redeem, "redeem")
	if red.Member.Role != "APPROVER" || red.Member.Status != "PENDING_CONFIRMATION" {
		t.Fatalf("unexpected redeem result: %+v", red)
	}
	approver.memberID = red.Member.ID.String()
	approver.access = red.AccessToken

	// Replay of redeem returns same member; different body with same key conflicts.
	redeemReplay := e.do("POST", "/v1/invites/"+invite1.Token+"/redeem", map[string]string{
		"displayName": "Kiran", "locale": "hi",
	}, approver.access, headers{"Idempotency-Key": "rd-1"})
	expect(t, redeemReplay, http.StatusCreated, "redeem replay")
	if redeemReplay.Header.Get("Idempotent-Replay") != "true" {
		t.Fatal("redeem replay missing header")
	}
	redReplay := decode[family.RedeemResult](t, redeemReplay, "redeem replay")
	if redReplay.Member.ID != red.Member.ID {
		t.Fatalf("redeem replay member mismatch: %+v vs %+v", redReplay.Member, red.Member)
	}
	redeemMismatch := e.do("POST", "/v1/invites/"+invite1.Token+"/redeem", map[string]string{
		"displayName": "Someone Else", "locale": "hi",
	}, approver.access, headers{"Idempotency-Key": "rd-1"})
	expectCode(t, redeemMismatch, http.StatusConflict, "IDEMPOTENCY_KEY_REUSED", "redeem idem reuse")

	// Pending member can read family status but not act.
	pendRead := e.do("GET", "/v1/families/me", nil, approver.access, nil)
	expect(t, pendRead, http.StatusOK, "pending get family")
	pendAction := e.do("POST", "/v1/invites", map[string]string{"role": "PROTECTED"}, approver.access, headers{"Idempotency-Key": "inv-pend"})
	expectCode(t, pendAction, http.StatusForbidden, "FORBIDDEN", "pending member action")

	// A third device cannot reuse the consumed invite.
	other := e.newDevice()
	e.login(other)
	usedInvite := e.do("POST", "/v1/invites/"+invite1.Token+"/redeem", map[string]string{
		"displayName": "Late", "locale": "en",
	}, other.access, headers{"Idempotency-Key": "rd-late"})
	expectCode(t, usedInvite, http.StatusConflict, "INVITE_ALREADY_REDEEMED", "invite already redeemed")

	// Unknown invite -> 404 INVITE_INVALID.
	unknownInvite := e.do("POST", "/v1/invites/nope-nope/redeem", map[string]string{
		"displayName": "X", "locale": "en",
	}, other.access, headers{"Idempotency-Key": "rd-unknown"})
	expectCode(t, unknownInvite, http.StatusNotFound, "INVITE_INVALID", "unknown invite")

	// Only admin can confirm.
	approverConfirm := e.do("POST", "/v1/members/"+approver.memberID+"/confirm", nil, approver.access, nil)
	expectCode(t, approverConfirm, http.StatusForbidden, "FORBIDDEN", "approver confirm")

	confirm := e.do("POST", "/v1/members/"+approver.memberID+"/confirm", nil, admin.access, nil)
	expect(t, confirm, http.StatusOK, "confirm member")
	confirmed := decode[family.Member](t, confirm, "confirm")
	if confirmed.Status != "ACTIVE" {
		t.Fatalf("confirmed status = %s", confirmed.Status)
	}
	// Double confirm conflicts.
	confirmAgain := e.do("POST", "/v1/members/"+approver.memberID+"/confirm", nil, admin.access, nil)
	expectCode(t, confirmAgain, http.StatusConflict, "INVALID_TRANSITION", "double confirm")

	// Pending token now works as ACTIVE (tv unchanged by confirm).
	approverAfter := e.do("GET", "/v1/families/me", nil, approver.access, nil)
	expect(t, approverAfter, http.StatusOK, "approver get family")

	// D-17 member profile: admin edits anyone, member edits self only.
	updMember := e.do("PATCH", "/v1/members/"+approver.memberID, map[string]any{"displayName": "Kiran Devi"}, admin.access, nil)
	expect(t, updMember, http.StatusOK, "admin update member")
	updMemberOut := decode[family.Member](t, updMember, "update member")
	if updMemberOut.DisplayName != "Kiran Devi" {
		t.Fatalf("displayName not updated: %+v", updMemberOut)
	}
	selfLocale := e.do("PATCH", "/v1/members/"+approver.memberID, map[string]any{"locale": "mr"}, approver.access, nil)
	expect(t, selfLocale, http.StatusOK, "self update locale")
	selfOut := decode[family.Member](t, selfLocale, "self update")
	if selfOut.Locale != "mr" {
		t.Fatalf("locale not updated: %+v", selfOut)
	}
	editOther := e.do("PATCH", "/v1/members/"+admin.memberID, map[string]any{"displayName": "Hacked"}, approver.access, nil)
	expectCode(t, editOther, http.StatusForbidden, "FORBIDDEN", "approver edits admin")

	// --- D-11: admin PIN lockout and unlock token ---------------------------
	pinPath := "/v1/members/" + approver.memberID + "/verify-admin-pin"
	for i := 1; i <= 4; i++ {
		r := e.do("POST", pinPath, map[string]string{"pin": "000000"}, approver.access, nil)
		expectCode(t, r, http.StatusUnauthorized, "INVALID_PIN", fmt.Sprintf("wrong pin %d", i))
	}
	fifth := e.do("POST", pinPath, map[string]string{"pin": "000000"}, approver.access, nil)
	expectCode(t, fifth, http.StatusUnauthorized, "INVALID_PIN", "5th wrong pin sets lock")

	locked := e.do("POST", pinPath, map[string]string{"pin": "123456"}, approver.access, nil)
	expectCode(t, locked, http.StatusLocked, "ADMIN_PIN_LOCKED", "locked even with correct pin")
	if locked.Header.Get("Retry-After") == "" {
		t.Fatal("423 should include Retry-After")
	}
	var lockBody struct {
		RetryAfterSeconds int `json:"retryAfterSeconds"`
	}
	lockBody = decode[struct {
		RetryAfterSeconds int `json:"retryAfterSeconds"`
	}](t, locked, "locked")
	if lockBody.RetryAfterSeconds <= 0 {
		t.Fatalf("retryAfterSeconds = %d", lockBody.RetryAfterSeconds)
	}

	// Lock expires after 15 minutes; correct PIN yields a single-use unlock token.
	e.clk.Advance(15*time.Minute + time.Second)
	// Access tokens issued before the advance have expired; refresh both devices.
	if _, r := e.refresh(admin); r.Status != http.StatusOK {
		t.Fatalf("refresh admin after clock advance: %s", r)
	}
	if _, r := e.refresh(approver); r.Status != http.StatusOK {
		t.Fatalf("refresh approver after clock advance: %s", r)
	}
	okUnlock := e.do("POST", pinPath, map[string]string{"pin": "123456"}, approver.access, nil)
	expect(t, okUnlock, http.StatusOK, "correct pin after lock expiry")
	unlock := decode[family.UnlockResult](t, okUnlock, "unlock")
	if unlock.UnlockToken == "" || unlock.ExpiresIn != 300 {
		t.Fatalf("unexpected unlock: %+v", unlock)
	}
	claims, err := e.tokens.ParseUnlock(unlock.UnlockToken, e.clk.Now())
	if err != nil {
		t.Fatalf("parse unlock token: %v", err)
	}
	if claims.MID.String() != approver.memberID || claims.Subject != approver.deviceID || claims.Scope != "maa_unlock" {
		t.Fatalf("unexpected unlock claims: %+v", claims)
	}
	// Unlock token is single-use when consumed transactionally (D-11).
	ctx := context.Background()
	tx, err := e.pool.Begin(ctx)
	if err != nil {
		t.Fatal(err)
	}
	if err := e.authSvc.ConsumeUnlock(ctx, tx, uuid.MustParse(approver.deviceID), uuid.MustParse(approver.memberID), unlock.UnlockToken); err != nil {
		t.Fatalf("consume unlock: %v", err)
	}
	if err := tx.Commit(ctx); err != nil {
		t.Fatal(err)
	}
	tx2, _ := e.pool.Begin(ctx)
	defer tx2.Rollback(ctx)
	if err := e.authSvc.ConsumeUnlock(ctx, tx2, uuid.MustParse(approver.deviceID), uuid.MustParse(approver.memberID), unlock.UnlockToken); err == nil {
		t.Fatal("unlock token accepted twice")
	}
	// Another member cannot use someone else's unlock token.
	tx3, _ := e.pool.Begin(ctx)
	defer tx3.Rollback(ctx)
	if err := e.authSvc.ConsumeUnlock(ctx, tx3, uuid.MustParse(admin.deviceID), uuid.MustParse(admin.memberID), unlock.UnlockToken); err == nil {
		t.Fatal("unlock token accepted for a different device")
	}

	// --- D-4: member removal revokes tokens; device key can re-join --------
	rm := e.do("DELETE", "/v1/members/"+approver.memberID, nil, admin.access, nil)
	expect(t, rm, http.StatusNoContent, "remove approver")

	removedAccess := e.do("GET", "/v1/families/me", nil, approver.access, nil)
	expectCode(t, removedAccess, http.StatusUnauthorized, "UNAUTHENTICATED", "removed member access token")
	removedRefresh := e.do("POST", "/v1/auth/refresh", map[string]string{"refreshToken": approver.refresh}, "", nil)
	expectCode(t, removedRefresh, http.StatusUnauthorized, "UNAUTHENTICATED", "removed member refresh token")

	// Device re-authenticates (device is not banned), gets pre-membership token,
	// redeems a fresh invite and is confirmed again (fixes C2).
	prePair := e.login(approver)
	if prePair.AccessToken == "" {
		t.Fatal("device could not re-authenticate after removal")
	}
	// Self-leave is allowed for APPROVER (approver re-joined, then left by self).
	inv2 := e.do("POST", "/v1/invites", map[string]string{"role": "APPROVER"}, admin.access, headers{"Idempotency-Key": "inv-2"})
	expect(t, inv2, http.StatusCreated, "second invite")
	invite2 := decode[family.InviteResult](t, inv2, "invite2")
	redeem2 := e.do("POST", "/v1/invites/"+invite2.Token+"/redeem", map[string]string{
		"displayName": "Kiran", "locale": "hi",
	}, approver.access, headers{"Idempotency-Key": "rd-2"})
	expect(t, redeem2, http.StatusCreated, "redeem second invite")
	red2 := decode[family.RedeemResult](t, redeem2, "redeem2")
	approver.memberID = red2.Member.ID.String()
	approver.access = red2.AccessToken
	confirm2 := e.do("POST", "/v1/members/"+approver.memberID+"/confirm", nil, admin.access, nil)
	expect(t, confirm2, http.StatusOK, "confirm second membership")

	// Approver cannot create invites or confirm.
	approverInvite := e.do("POST", "/v1/invites", map[string]string{"role": "PROTECTED"}, approver.access, headers{"Idempotency-Key": "inv-approver"})
	expectCode(t, approverInvite, http.StatusForbidden, "FORBIDDEN", "approver invite")

	// --- D-17: rules & shops ------------------------------------------------
	rulesRes := e.do("PATCH", "/v1/families/me/rules", map[string]any{
		"maxAmountPaise": 2000000, "cosignThresholdPaise": 500000, "codeWordHint": "Ladoo",
	}, admin.access, nil)
	expect(t, rulesRes, http.StatusOK, "update rules")
	rules := decode[family.Rules](t, rulesRes, "rules")
	if rules.MaxAmountPaise != 2000000 || rules.CosignThresholdPaise == nil || *rules.CosignThresholdPaise != 500000 || rules.CodeWordHint == nil || *rules.CodeWordHint != "Ladoo" {
		t.Fatalf("unexpected rules: %+v", rules)
	}
	badRules := e.do("PATCH", "/v1/families/me/rules", map[string]any{"maxAmountPaise": -1}, admin.access, nil)
	expectCode(t, badRules, http.StatusBadRequest, "VALIDATION_FAILED", "bad rules")
	approverRules := e.do("PATCH", "/v1/families/me/rules", map[string]any{"maxAmountPaise": 100}, approver.access, nil)
	expectCode(t, approverRules, http.StatusForbidden, "FORBIDDEN", "approver rules")

	shopRes := e.do("POST", "/v1/shops", map[string]any{
		"forMemberId": approver.memberID, "vpa": "sharma.kirana@okaxis", "payeeName": "Sharma Kirana",
		"localLabel": "Sharma Kirana", "isMerchant": true,
	}, admin.access, nil)
	expect(t, shopRes, http.StatusCreated, "create shop")
	shop := decode[family.Shop](t, shopRes, "shop")
	if shop.VPA != "sharma.kirana@okaxis" || shop.ForMemberID.String() != approver.memberID {
		t.Fatalf("unexpected shop: %+v", shop)
	}
	shopDup := e.do("POST", "/v1/shops", map[string]any{
		"forMemberId": approver.memberID, "vpa": "sharma.kirana@okaxis",
	}, admin.access, nil)
	expectCode(t, shopDup, http.StatusConflict, "SHOP_EXISTS", "duplicate shop")
	badVPA := e.do("POST", "/v1/shops", map[string]any{
		"forMemberId": approver.memberID, "vpa": "not a vpa",
	}, admin.access, nil)
	expectCode(t, badVPA, http.StatusBadRequest, "VALIDATION_FAILED", "invalid vpa")
	approverShop := e.do("POST", "/v1/shops", map[string]any{
		"forMemberId": approver.memberID, "vpa": "x@y",
	}, approver.access, nil)
	expectCode(t, approverShop, http.StatusForbidden, "FORBIDDEN", "approver create shop")

	listShops := e.do("GET", "/v1/shops?forMemberId="+approver.memberID, nil, approver.access, nil)
	expect(t, listShops, http.StatusOK, "list shops")
	shopList := decode[struct {
		Shops []family.Shop `json:"shops"`
	}](t, listShops, "list shops")
	if len(shopList.Shops) != 1 || shopList.Shops[0].ID != shop.ID {
		t.Fatalf("unexpected shops: %+v", shopList)
	}
	updShop := e.do("PATCH", "/v1/shops/"+shop.ID.String(), map[string]any{"localLabel": "Sharma Store"}, admin.access, nil)
	expect(t, updShop, http.StatusOK, "update shop")
	updOut := decode[family.Shop](t, updShop, "update shop")
	if updOut.LocalLabel == nil || *updOut.LocalLabel != "Sharma Store" {
		t.Fatalf("shop not updated: %+v", updOut)
	}
	delShop := e.do("DELETE", "/v1/shops/"+shop.ID.String(), nil, admin.access, nil)
	expect(t, delShop, http.StatusNoContent, "delete shop")
	delAgain := e.do("DELETE", "/v1/shops/"+shop.ID.String(), nil, admin.access, nil)
	expectCode(t, delAgain, http.StatusNotFound, "SHOP_NOT_FOUND", "delete shop again")

	// --- D-16: admin transfer (request, cancel, request, apply) -------------
	// Admin cannot transfer to self.
	toSelf := e.do("POST", "/v1/families/me/admin-transfer", map[string]string{"toMemberId": admin.memberID}, admin.access, nil)
	expectCode(t, toSelf, http.StatusBadRequest, "VALIDATION_FAILED", "transfer to self")
	// Target must be ACTIVE APPROVER.
	toNonMember := e.do("POST", "/v1/families/me/admin-transfer", map[string]string{"toMemberId": uuid.NewString()}, admin.access, nil)
	expectCode(t, toNonMember, http.StatusNotFound, "MEMBER_NOT_FOUND", "transfer to unknown")

	transfer := e.do("POST", "/v1/families/me/admin-transfer", map[string]string{"toMemberId": approver.memberID}, admin.access, nil)
	expect(t, transfer, http.StatusCreated, "request transfer")
	tr := decode[family.AdminTransferView](t, transfer, "transfer")
	if tr.Status != "PENDING" || tr.ApplyAt.Sub(e.clk.Now()) != family.TransferTTL {
		t.Fatalf("unexpected transfer: %+v", tr)
	}
	transferPending := e.do("POST", "/v1/families/me/admin-transfer", map[string]string{"toMemberId": approver.memberID}, admin.access, nil)
	expectCode(t, transferPending, http.StatusConflict, "TRANSFER_PENDING", "second transfer")

	// Family view exposes pendingTransfer to admin only.
	viewWithPending := e.do("GET", "/v1/families/me", nil, admin.access, nil)
	expect(t, viewWithPending, http.StatusOK, "family view pending transfer")
	vp := decode[family.FamilyView](t, viewWithPending, "family view pending transfer")
	if vp.PendingTransfer == nil {
		t.Fatal("admin should see pendingTransfer")
	}
	approverView := e.do("GET", "/v1/families/me", nil, approver.access, nil)
	expect(t, approverView, http.StatusOK, "approver family view")
	apv := decode[family.FamilyView](t, approverView, "approver family view")
	if apv.PendingTransfer != nil || apv.PendingRecovery != nil {
		t.Fatalf("non-admin should not see pending admin lifecycle: %+v", apv)
	}

	cancelTr := e.do("POST", "/v1/families/me/admin-transfer/cancel", nil, admin.access, nil)
	expect(t, cancelTr, http.StatusNoContent, "cancel transfer")
	noPending := e.do("POST", "/v1/families/me/admin-transfer/cancel", nil, admin.access, nil)
	expectCode(t, noPending, http.StatusConflict, "NO_PENDING_TRANSFER", "cancel when none")

	// Re-request, then let the cool-down elapse.
	transfer2 := e.do("POST", "/v1/families/me/admin-transfer", map[string]string{"toMemberId": approver.memberID}, admin.access, nil)
	expect(t, transfer2, http.StatusCreated, "request transfer again")

	// Nothing applies before apply_at.
	n, err := e.famSvc.ApplyDueAdminTransfers(context.Background(), 100)
	if err != nil || n != 0 {
		t.Fatalf("apply before due: n=%d err=%v", n, err)
	}
	e.clk.Advance(family.TransferTTL + time.Second)
	n, err = e.famSvc.ApplyDueAdminTransfers(context.Background(), 100)
	if err != nil || n != 1 {
		t.Fatalf("apply due transfers: n=%d err=%v", n, err)
	}
	// Running again is a no-op.
	if n, err = e.famSvc.ApplyDueAdminTransfers(context.Background(), 100); err != nil || n != 0 {
		t.Fatalf("second apply: n=%d err=%v", n, err)
	}

	// Access tokens issued before the 24 h advance are expired.
	staleOldAdmin := e.do("GET", "/v1/families/me", nil, admin.access, nil)
	expectCode(t, staleOldAdmin, http.StatusUnauthorized, "UNAUTHENTICATED", "expired old admin token")

	// Refresh both devices; refresh tokens remain valid for 30 days.
	oldRefreshA := admin.refresh
	if _, r := e.refresh(admin); r.Status != http.StatusOK {
		t.Fatalf("refresh old admin: %s", r)
	}
	if _, r := e.refresh(approver); r.Status != http.StatusOK {
		t.Fatalf("refresh new admin: %s", r)
	}

	oldAdminViewR := e.do("GET", "/v1/families/me", nil, admin.access, nil)
	expect(t, oldAdminViewR, http.StatusOK, "old admin view after transfer")
	oldAdminView := decode[family.FamilyView](t, oldAdminViewR, "old admin view after transfer")
	findMemberRole(t, oldAdminView.Members, admin.memberID, "APPROVER")
	findMemberRole(t, oldAdminView.Members, approver.memberID, "ADMIN")
	if oldAdminView.PendingTransfer != nil {
		t.Fatalf("applied transfer still shown as pending: %+v", oldAdminView.PendingTransfer)
	}

	// Former admin is now a plain approver: admin-only routes are 403.
	formerInvite := e.do("POST", "/v1/invites", map[string]string{"role": "PROTECTED"}, admin.access, headers{"Idempotency-Key": "inv-former"})
	expectCode(t, formerInvite, http.StatusForbidden, "FORBIDDEN", "former admin invite")
	formerAudit := e.do("GET", "/v1/audit", nil, admin.access, nil)
	expectCode(t, formerAudit, http.StatusForbidden, "FORBIDDEN", "former admin audit")
	formerShop := e.do("POST", "/v1/shops", map[string]any{"forMemberId": approver.memberID, "vpa": "a@b"}, admin.access, nil)
	expectCode(t, formerShop, http.StatusForbidden, "FORBIDDEN", "former admin shop")
	formerDelete := e.do("POST", "/v1/families/me/delete", map[string]string{"recoveryCode": famRes.RecoveryCode}, admin.access, nil)
	expectCode(t, formerDelete, http.StatusForbidden, "FORBIDDEN", "former admin delete family")
	approverShops := e.do("GET", "/v1/shops", nil, admin.access, nil)
	expect(t, approverShops, http.StatusOK, "approver list shops")

	// --- D-2/D-4: refresh grace retry and reuse detection -------------------
	// Reusing A's rotated refresh token within 60 s returns the SAME replacement.
	graceResp := e.do("POST", "/v1/auth/refresh", map[string]string{"refreshToken": oldRefreshA}, "", nil)
	expect(t, graceResp, http.StatusOK, "refresh within grace")
	gracePair := decode[auth.TokenPair](t, graceResp, "grace refresh")
	if gracePair.RefreshToken != admin.refresh {
		t.Fatal("grace retry did not return the same replacement refresh token")
	}
	if gracePair.AccessToken == "" || gracePair.ExpiresIn != 900 {
		t.Fatalf("unexpected grace access token: expiresIn=%d", gracePair.ExpiresIn)
	}
	graceAccess := gracePair.AccessToken
	graceOK := e.do("GET", "/v1/families/me", nil, graceAccess, nil)
	expect(t, graceOK, http.StatusOK, "grace access token works")

	// Outside the 60 s grace window reuse revokes the device entirely.
	e.clk.Advance(61 * time.Second)
	reuseResp := e.do("POST", "/v1/auth/refresh", map[string]string{"refreshToken": oldRefreshA}, "", nil)
	expectCode(t, reuseResp, http.StatusUnauthorized, "TOKEN_REUSED", "refresh reuse")
	// All refresh tokens of the device are revoked; the device is banned so
	// refresh now reports DEVICE_REVOKED (D-4).
	latestRefresh := e.do("POST", "/v1/auth/refresh", map[string]string{"refreshToken": admin.refresh}, "", nil)
	expectCode(t, latestRefresh, http.StatusForbidden, "DEVICE_REVOKED", "refresh after reuse revocation")
	// The access token issued during grace is invalidated by device revocation.
	revokedAccess := e.do("GET", "/v1/families/me", nil, graceAccess, nil)
	expectCode(t, revokedAccess, http.StatusForbidden, "DEVICE_REVOKED", "access after device revocation")

	// --- D-11: recovery flow ------------------------------------------------
	newDev := e.newDevice()
	e.login(newDev)

	badCode := e.do("POST", "/v1/auth/recovery", map[string]string{
		"recoveryCode": strings.Repeat("AAAA", 6),
	}, newDev.access, nil)
	expectCode(t, badCode, http.StatusUnauthorized, "INVALID_RECOVERY_CODE", "bad recovery code")

	recR := e.do("POST", "/v1/auth/recovery", map[string]string{"recoveryCode": famRes.RecoveryCode}, newDev.access, nil)
	expect(t, recR, http.StatusCreated, "request recovery")
	rec := decode[family.RecoveryView](t, recR, "recovery")
	if rec.Status != "PENDING" || rec.FamilyID.String() != familyID || rec.ApplyAt.Sub(e.clk.Now()) != family.RecoveryTTL {
		t.Fatalf("unexpected recovery: %+v", rec)
	}
	recDup := e.do("POST", "/v1/auth/recovery", map[string]string{"familyId": familyID, "recoveryCode": famRes.RecoveryCode}, newDev.access, nil)
	expectCode(t, recDup, http.StatusConflict, "RECOVERY_PENDING", "duplicate recovery")

	adminFam2 := e.do("GET", "/v1/families/me", nil, approver.access, nil)
	expect(t, adminFam2, http.StatusOK, "admin family view with recovery")
	af2 := decode[family.FamilyView](t, adminFam2, "admin family view with recovery")
	if af2.PendingRecovery == nil {
		t.Fatal("admin should see pendingRecovery")
	}

	cancelRec := e.do("POST", "/v1/auth/recovery/"+rec.ID.String()+"/cancel", nil, approver.access, nil)
	expect(t, cancelRec, http.StatusNoContent, "cancel recovery")
	cancelAgain := e.do("POST", "/v1/auth/recovery/"+rec.ID.String()+"/cancel", nil, approver.access, nil)
	expectCode(t, cancelAgain, http.StatusConflict, "INVALID_TRANSITION", "cancel recovery twice")

	// A fresh new device requests recovery bound to the family and waits the cool-down.
	newAdmin := e.newDevice()
	e.login(newAdmin)
	rec2R := e.do("POST", "/v1/auth/recovery", map[string]string{"familyId": familyID, "recoveryCode": famRes.RecoveryCode}, newAdmin.access, nil)
	expect(t, rec2R, http.StatusCreated, "second recovery request")
	rec2 := decode[family.RecoveryView](t, rec2R, "recovery2")
	if rec2.NewDeviceID.String() != newAdmin.deviceID {
		t.Fatalf("recovery newDeviceId = %s, want %s", rec2.NewDeviceID, newAdmin.deviceID)
	}

	// Not due yet.
	if n, err := e.famSvc.ApplyDueRecoveries(context.Background(), 100); err != nil || n != 0 {
		t.Fatalf("recovery before due: n=%d err=%v", n, err)
	}
	e.clk.Advance(family.RecoveryTTL + time.Second)
	if n, err := e.famSvc.ApplyDueRecoveries(context.Background(), 100); err != nil || n != 1 {
		t.Fatalf("apply recovery: n=%d err=%v", n, err)
	}
	if n, err := e.famSvc.ApplyDueRecoveries(context.Background(), 100); err != nil || n != 0 {
		t.Fatalf("apply recovery again: n=%d err=%v", n, err)
	}

	// Old admin device is revoked (banned) and all its sessions fail.
	oldAdminRefresh := e.do("POST", "/v1/auth/refresh", map[string]string{"refreshToken": approver.refresh}, "", nil)
	expectCode(t, oldAdminRefresh, http.StatusForbidden, "DEVICE_REVOKED", "old admin refresh after recovery")

	// New admin refreshes (its pre-membership access token expired after 24 h)
	// and now carries the ADMIN membership claims.
	if _, r := e.refresh(newAdmin); r.Status != http.StatusOK {
		t.Fatalf("refresh recovered admin: %s", r)
	}
	recViewR := e.do("GET", "/v1/families/me", nil, newAdmin.access, nil)
	expect(t, recViewR, http.StatusOK, "recovered admin family view")
	recView := decode[family.FamilyView](t, recViewR, "recovered admin view")
	recovered := findMemberByDevice(t, recView.Members, newAdmin.deviceID)
	if recovered.Role != "ADMIN" || recovered.Status != "ACTIVE" {
		t.Fatalf("recovered member = %+v", recovered)
	}
	newAdmin.memberID = recovered.ID.String()
	for _, m := range recView.Members {
		if m.ID.String() == approver.memberID {
			t.Fatalf("old admin still listed as member: %+v", m)
		}
	}

	// --- audit log ----------------------------------------------------------
	auditR := e.do("GET", "/v1/audit?limit=100", nil, newAdmin.access, nil)
	expect(t, auditR, http.StatusOK, "audit")
	auditOut := decode[struct {
		Entries    []family.AuditEntry `json:"entries"`
		NextCursor *int64              `json:"nextCursor"`
	}](t, auditR, "audit")
	actions := map[string]int{}
	for _, en := range auditOut.Entries {
		actions[en.Action]++
		if len(en.Details) == 0 {
			t.Fatalf("audit entry without details: %+v", en)
		}
	}
	for _, want := range []string{
		"FAMILY_CREATED", "RULES_UPDATED", "MEMBER_INVITED", "MEMBER_JOINED_PENDING",
		"MEMBER_CONFIRMED", "MEMBER_UPDATED", "ADMIN_PIN_FAILED", "MAA_UNLOCKED",
		"MEMBER_REMOVED", "ADMIN_TRANSFER_REQUESTED", "ADMIN_TRANSFER_CANCELLED",
		"ADMIN_TRANSFER_APPLIED", "RECOVERY_USED", "RECOVERY_CANCELLED", "RECOVERY_APPLIED",
	} {
		if actions[want] == 0 {
			t.Errorf("audit log missing action %s (have %v)", want, actions)
		}
	}
	if len(auditOut.Entries) < 15 || auditOut.NextCursor != nil {
		t.Fatalf("unexpected audit page: len=%d next=%v", len(auditOut.Entries), auditOut.NextCursor)
	}

	// Pagination by id cursor.
	page1R := e.do("GET", "/v1/audit?limit=2", nil, newAdmin.access, nil)
	expect(t, page1R, http.StatusOK, "audit page 1")
	page1 := decode[struct {
		Entries    []family.AuditEntry `json:"entries"`
		NextCursor *int64              `json:"nextCursor"`
	}](t, page1R, "audit page 1")
	if len(page1.Entries) != 2 || page1.NextCursor == nil {
		t.Fatalf("audit page 1 = len %d next %v", len(page1.Entries), page1.NextCursor)
	}
	page2R := e.do("GET", fmt.Sprintf("/v1/audit?limit=2&cursor=%d", *page1.NextCursor), nil, newAdmin.access, nil)
	expect(t, page2R, http.StatusOK, "audit page 2")
	page2 := decode[struct {
		Entries    []family.AuditEntry `json:"entries"`
		NextCursor *int64              `json:"nextCursor"`
	}](t, page2R, "audit page 2")
	if len(page2.Entries) == 0 || page2.Entries[0].ID >= page1.Entries[0].ID {
		t.Fatalf("audit page 2 did not advance cursor: p1=%+v p2=%+v", page1.Entries, page2.Entries)
	}
	badCursor := e.do("GET", "/v1/audit?cursor=abc", nil, newAdmin.access, nil)
	expectCode(t, badCursor, http.StatusBadRequest, "VALIDATION_FAILED", "bad audit cursor")

	// --- hard delete family (admin + recovery code) -------------------------
	badDelete := e.do("POST", "/v1/families/me/delete", map[string]string{"recoveryCode": strings.Repeat("A", 24)}, newAdmin.access, nil)
	expectCode(t, badDelete, http.StatusForbidden, "INVALID_RECOVERY_CODE", "delete wrong recovery code")
	delFam := e.do("POST", "/v1/families/me/delete", map[string]string{"recoveryCode": famRes.RecoveryCode}, newAdmin.access, nil)
	expect(t, delFam, http.StatusNoContent, "delete family")

	afterDelete := e.do("GET", "/v1/families/me", nil, newAdmin.access, nil)
	expectCode(t, afterDelete, http.StatusUnauthorized, "UNAUTHENTICATED", "deleted family access")
	// Refresh now yields a pre-membership token; no membership remains.
	if _, r := e.refresh(newAdmin); r.Status != http.StatusOK {
		t.Fatalf("refresh after delete: %s", r)
	}
	afterDeletePre := e.do("GET", "/v1/families/me", nil, newAdmin.access, nil)
	expectCode(t, afterDeletePre, http.StatusForbidden, "FORBIDDEN", "pre-membership after delete")

	famUUID := famRes.Family.ID
	var famCount, memberCount int
	if err := e.pool.QueryRow(context.Background(), `SELECT count(*) FROM families WHERE id = $1`, famUUID).Scan(&famCount); err != nil || famCount != 0 {
		t.Fatalf("family not deleted: count=%d err=%v", famCount, err)
	}
	if err := e.pool.QueryRow(context.Background(), `SELECT count(*) FROM members WHERE family_id = $1`, famUUID).Scan(&memberCount); err != nil || memberCount != 0 {
		t.Fatalf("members not cascaded: count=%d err=%v", memberCount, err)
	}
}

func findMemberRole(t *testing.T, members []family.Member, id, role string) {
	t.Helper()
	for _, m := range members {
		if m.ID.String() == id {
			if m.Role != role || m.Status != "ACTIVE" {
				t.Fatalf("member %s role/status = %s/%s, want %s/ACTIVE", id, m.Role, m.Status, role)
			}
			return
		}
	}
	t.Fatalf("member %s not found in %+v", id, members)
}

func findMemberByDevice(t *testing.T, members []family.Member, deviceID string) family.Member {
	t.Helper()
	for _, m := range members {
		if m.DeviceID.String() == deviceID {
			return m
		}
	}
	t.Fatalf("no member for device %s in %+v", deviceID, members)
	return family.Member{}
}

// TestTokenVersionMismatchRejected covers D-3: a tv mismatch (member or device
// row) rejects the access token with TOKEN_STALE; refresh restores access.
func TestTokenVersionMismatchRejected(t *testing.T) {
	e := newTestEnv(t, true)
	d := e.newDevice()
	e.login(d)
	createFam := e.do("POST", "/v1/families", map[string]any{
		"displayName": "Token TV Family", "adminName": "Admin", "adminPin": "123456",
	}, d.access, nil)
	expect(t, createFam, http.StatusCreated, "create family")
	famRes := decode[family.CreateFamilyResult](t, createFam, "create family")
	d.access = famRes.AccessToken

	ctx := context.Background()
	if _, err := e.pool.Exec(ctx, `UPDATE members SET token_version = token_version + 1 WHERE id = $1`, famRes.Member.ID); err != nil {
		t.Fatal(err)
	}
	if _, err := e.pool.Exec(ctx, `UPDATE devices SET token_version = token_version + 1 WHERE id = $1`, famRes.Member.DeviceID); err != nil {
		t.Fatal(err)
	}
	stale := e.do("GET", "/v1/families/me", nil, d.access, nil)
	expectCode(t, stale, http.StatusUnauthorized, "TOKEN_STALE", "member+device tv bump")

	if _, r := e.refresh(d); r.Status != http.StatusOK {
		t.Fatalf("refresh after tv bump: %s", r)
	}
	ok := e.do("GET", "/v1/families/me", nil, d.access, nil)
	expect(t, ok, http.StatusOK, "fresh access after tv bump")

	// Device-only bump also rejects (D-3 checks the device row for every token).
	if _, err := e.pool.Exec(ctx, `UPDATE devices SET token_version = token_version + 1 WHERE id = $1`, famRes.Member.DeviceID); err != nil {
		t.Fatal(err)
	}
	staleDevice := e.do("GET", "/v1/families/me", nil, d.access, nil)
	expectCode(t, staleDevice, http.StatusUnauthorized, "TOKEN_STALE", "device-only tv bump")
}

func (e *testEnv) registerFrom(ip string) apiResp {
	e.t.Helper()
	key, err := ecdsa.GenerateKey(elliptic.P256(), rand.Reader)
	if err != nil {
		e.t.Fatalf("key: %v", err)
	}
	pub := elliptic.Marshal(elliptic.P256(), key.PublicKey.X, key.PublicKey.Y)
	h := headers{}
	if ip != "" {
		h["X-Forwarded-For"] = ip
	}
	return e.do("POST", "/v1/devices", map[string]any{
		"publicKey": base64.StdEncoding.EncodeToString(pub), "platform": "android",
	}, "", h)
}

func TestRateLimitRegisterPerIP(t *testing.T) {
	e := newTestEnv(t, true)
	const ip = "203.0.113.7"
	for i := 0; i < 5; i++ {
		r := e.registerFrom(ip)
		expect(t, r, http.StatusCreated, fmt.Sprintf("register burst %d", i+1))
	}
	r := e.registerFrom(ip)
	expectCode(t, r, http.StatusTooManyRequests, "RATE_LIMITED", "register over burst")
	if r.Header.Get("Retry-After") == "" {
		t.Fatal("429 should include Retry-After")
	}
	var body struct {
		RetryAfterSeconds int `json:"retryAfterSeconds"`
	}
	body = decode[struct {
		RetryAfterSeconds int `json:"retryAfterSeconds"`
	}](t, r, "rate limited")
	if body.RetryAfterSeconds < 1 {
		t.Fatalf("retryAfterSeconds = %d", body.RetryAfterSeconds)
	}
	// Another client IP has its own bucket.
	otherIP := e.registerFrom("203.0.113.8")
	expect(t, otherIP, http.StatusCreated, "other IP register")
}

func TestUntrustedXFFIgnored(t *testing.T) {
	e := newTestEnv(t, false)
	for i := 0; i < 5; i++ {
		// Changing X-Forwarded-For must not create new buckets when the peer
		// is not a trusted proxy (D-6).
		r := e.do("POST", "/v1/devices", map[string]any{
			"publicKey": base64.StdEncoding.EncodeToString(generatePubKey(t)), "platform": "android",
		}, "", headers{"X-Forwarded-For": fmt.Sprintf("203.0.113.%d", 100+i)})
		expect(t, r, http.StatusCreated, fmt.Sprintf("untrusted xff register %d", i+1))
	}
	r := e.do("POST", "/v1/devices", map[string]any{
		"publicKey": base64.StdEncoding.EncodeToString(generatePubKey(t)), "platform": "android",
	}, "", headers{"X-Forwarded-For": "203.0.113.200"})
	expectCode(t, r, http.StatusTooManyRequests, "RATE_LIMITED", "untrusted xff ignored")
}

func generatePubKey(t *testing.T) []byte {
	t.Helper()
	key, err := ecdsa.GenerateKey(elliptic.P256(), rand.Reader)
	if err != nil {
		t.Fatalf("key: %v", err)
	}
	return elliptic.Marshal(elliptic.P256(), key.PublicKey.X, key.PublicKey.Y)
}
