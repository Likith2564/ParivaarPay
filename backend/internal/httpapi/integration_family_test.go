package httpapi

import (
	"bytes"
	"crypto/ecdsa"
	"crypto/elliptic"
	"crypto/rand"
	"crypto/x509"
	"encoding/base64"
	"encoding/json"
	"fmt"
	"net/http"
	"strings"
	"sync"
	"testing"
	"time"

	"parivaarpay/internal/family"
)

func createTestFamily(t *testing.T, e *testEnv, admin *simDevice, name string) family.CreateFamilyResult {
	t.Helper()
	r := e.do("POST", "/v1/families", map[string]any{
		"displayName": name, "adminName": "Admin", "adminPin": "123456",
	}, admin.access, nil)
	expect(t, r, http.StatusCreated, "create family "+name)
	res := decode[family.CreateFamilyResult](t, r, "create family")
	admin.memberID = res.Member.ID.String()
	admin.access = res.AccessToken
	return res
}

func createInvite(t *testing.T, e *testEnv, admin *simDevice, role, key string) family.InviteResult {
	t.Helper()
	r := e.do("POST", "/v1/invites", map[string]string{"role": role}, admin.access, headers{"Idempotency-Key": key})
	expect(t, r, http.StatusCreated, "create invite "+role)
	return decode[family.InviteResult](t, r, "invite")
}

func joinAndConfirm(t *testing.T, e *testEnv, admin *simDevice, inviteToken, name, key string) *simDevice {
	t.Helper()
	d := e.newDevice()
	e.login(d)
	r := e.do("POST", "/v1/invites/"+inviteToken+"/redeem", map[string]string{
		"displayName": name, "locale": "en",
	}, d.access, headers{"Idempotency-Key": key})
	expect(t, r, http.StatusCreated, "redeem invite")
	red := decode[family.RedeemResult](t, r, "redeem")
	d.memberID = red.Member.ID.String()
	d.access = red.AccessToken
	c := e.do("POST", "/v1/members/"+d.memberID+"/confirm", nil, admin.access, nil)
	expect(t, c, http.StatusOK, "confirm member")
	return d
}

// TestConcurrentInviteRedeemAtomicity covers D-15: two devices racing for the
// same invite produce exactly one member and one 409 INVITE_ALREADY_REDEEMED.
func TestConcurrentInviteRedeemAtomicity(t *testing.T) {
	e := newTestEnv(t, true)
	admin := e.newDevice()
	e.login(admin)
	createTestFamily(t, e, admin, "Race Family")
	inv := createInvite(t, e, admin, "APPROVER", "race-inv")

	devices := []*simDevice{e.newDevice(), e.newDevice()}
	for _, d := range devices {
		e.login(d)
	}
	// Give each simulated client a different source IP.
	ips := []string{"198.51.100.10", "198.51.100.11"}
	path := e.srv.URL + "/v1/invites/" + inv.Token + "/redeem"
	body, _ := json.Marshal(map[string]string{"displayName": "Racer", "locale": "en"})

	type result struct {
		status int
		body   []byte
		err    error
	}
	results := make([]result, 2)
	var wg sync.WaitGroup
	for i, d := range devices {
		wg.Add(1)
		go func(i int, d *simDevice) {
			defer wg.Done()
			req, err := http.NewRequest("POST", path, bytes.NewReader(body))
			if err != nil {
				results[i].err = err
				return
			}
			req.Header.Set("Content-Type", "application/json")
			req.Header.Set("Authorization", "Bearer "+d.access)
			req.Header.Set("Idempotency-Key", fmt.Sprintf("race-redeem-%d", i))
			req.Header.Set("X-Forwarded-For", ips[i])
			resp, err := http.DefaultClient.Do(req)
			if err != nil {
				results[i].err = err
				return
			}
			defer resp.Body.Close()
			var buf bytes.Buffer
			_, err = buf.ReadFrom(resp.Body)
			results[i] = result{status: resp.StatusCode, body: buf.Bytes(), err: err}
		}(i, d)
	}
	wg.Wait()

	created, conflicts := 0, 0
	for i, res := range results {
		if res.err != nil {
			t.Fatalf("racer %d error: %v", i, res.err)
		}
		switch res.status {
		case http.StatusCreated:
			created++
		case http.StatusConflict:
			var p struct {
				Code string `json:"code"`
			}
			_ = json.Unmarshal(res.body, &p)
			if p.Code != "INVITE_ALREADY_REDEEMED" {
				t.Fatalf("racer %d conflict code = %q body=%s", i, p.Code, res.body)
			}
			conflicts++
		default:
			t.Fatalf("racer %d unexpected status %d body=%s", i, res.status, res.body)
		}
	}
	if created != 1 || conflicts != 1 {
		t.Fatalf("race result created=%d conflicts=%d, want 1/1", created, conflicts)
	}
	var memberCount int
	if err := e.pool.QueryRow(t.Context(),
		`SELECT count(*) FROM members WHERE family_id = $1 AND status <> 'REMOVED'`,
		familyIDOf(t, e, admin)).Scan(&memberCount); err != nil || memberCount != 2 {
		t.Fatalf("members after race = %d err=%v, want 2", memberCount, err)
	}
	v := decode[family.FamilyView](t, e.do("GET", "/v1/families/me", nil, admin.access, nil), "family")
	if len(v.Members) != 2 {
		t.Fatalf("members after race = %d, want 2: %+v", len(v.Members), v.Members)
	}
}

func familyIDOf(t *testing.T, e *testEnv, admin *simDevice) string {
	t.Helper()
	v := decode[family.FamilyView](t, e.do("GET", "/v1/families/me", nil, admin.access, nil), "family")
	return v.Family.ID.String()
}

func TestInviteExpiry(t *testing.T) {
	e := newTestEnv(t, true)
	admin := e.newDevice()
	e.login(admin)
	createTestFamily(t, e, admin, "Expiry Family")
	inv := createInvite(t, e, admin, "APPROVER", "exp-inv")
	e.clk.Advance(family.InviteTTL + time.Second)

	d := e.newDevice()
	e.login(d)
	r := e.do("POST", "/v1/invites/"+inv.Token+"/redeem", map[string]string{
		"displayName": "Late", "locale": "en",
	}, d.access, headers{"Idempotency-Key": "exp-redeem"})
	expectCode(t, r, http.StatusGone, "INVITE_EXPIRED", "expired invite")
}

func TestMemberAndInviteLimits(t *testing.T) {
	e := newTestEnv(t, true)
	admin := e.newDevice()
	e.login(admin)
	createTestFamily(t, e, admin, "Limit Family")

	// Up to 10 open APPROVER invites.
	for i := 0; i < family.MaxOpenInvites; i++ {
		createInvite(t, e, admin, "APPROVER", fmt.Sprintf("open-inv-%d", i))
	}
	over := e.do("POST", "/v1/invites", map[string]string{"role": "APPROVER"}, admin.access, headers{"Idempotency-Key": "open-inv-over"})
	expectCode(t, over, http.StatusConflict, "INVITE_LIMIT_REACHED", "11th open invite")

	// Max 2 PROTECTED members (ACTIVE + PENDING_CONFIRMATION count).
	for i := 0; i < family.MaxProtectedMembers; i++ {
		inv := createInvite(t, e, admin, "PROTECTED", fmt.Sprintf("protected-inv-%d", i))
		d := e.newDevice()
		e.login(d)
		r := e.do("POST", "/v1/invites/"+inv.Token+"/redeem", map[string]string{
			"displayName": fmt.Sprintf("Parent %d", i+1), "locale": "hi",
		}, d.access, headers{"Idempotency-Key": fmt.Sprintf("protected-redeem-%d", i)})
		expect(t, r, http.StatusCreated, "redeem protected")
	}
	third := e.do("POST", "/v1/invites", map[string]string{"role": "PROTECTED"}, admin.access, headers{"Idempotency-Key": "protected-over"})
	expectCode(t, third, http.StatusConflict, "MEMBER_LIMIT_REACHED", "third protected invite")
}

func TestRemoveRulesSelfLeaveAndProtected(t *testing.T) {
	e := newTestEnv(t, true)
	admin := e.newDevice()
	e.login(admin)
	createTestFamily(t, e, admin, "Leave Family")

	// Last active admin cannot leave.
	last := e.do("DELETE", "/v1/members/"+admin.memberID, nil, admin.access, nil)
	expectCode(t, last, http.StatusConflict, "LAST_ADMIN", "last admin leave")

	// APPROVER may self-leave.
	invA := createInvite(t, e, admin, "APPROVER", "leave-approver-inv")
	approver := joinAndConfirm(t, e, admin, invA.Token, "Approver", "leave-approver")
	selfLeave := e.do("DELETE", "/v1/members/"+approver.memberID, nil, approver.access, nil)
	expect(t, selfLeave, http.StatusNoContent, "approver self leave")
	after := e.do("GET", "/v1/families/me", nil, approver.access, nil)
	expectCode(t, after, http.StatusUnauthorized, "UNAUTHENTICATED", "approver token after leave")

	// PROTECTED cannot self-leave; admin can remove them.
	invP := createInvite(t, e, admin, "PROTECTED", "leave-protected-inv")
	protected := joinAndConfirm(t, e, admin, invP.Token, "Parent", "leave-protected")
	pSelf := e.do("DELETE", "/v1/members/"+protected.memberID, nil, protected.access, nil)
	expectCode(t, pSelf, http.StatusForbidden, "FORBIDDEN", "protected self leave")
	pRemove := e.do("DELETE", "/v1/members/"+protected.memberID, nil, admin.access, nil)
	expect(t, pRemove, http.StatusNoContent, "admin removes protected")
	pAfter := e.do("GET", "/v1/families/me", nil, protected.access, nil)
	expectCode(t, pAfter, http.StatusUnauthorized, "UNAUTHENTICATED", "protected token after removal")
}

func TestRegisterAcceptsSPKIAndRejectsPrivateKey(t *testing.T) {
	e := newTestEnv(t, true)
	key, err := ecdsa.GenerateKey(elliptic.P256(), rand.Reader)
	if err != nil {
		t.Fatal(err)
	}
	spki, err := x509.MarshalPKIXPublicKey(&key.PublicKey)
	if err != nil {
		t.Fatal(err)
	}
	r := e.do("POST", "/v1/devices", map[string]any{
		"publicKey": base64.StdEncoding.EncodeToString(spki), "platform": "android",
	}, "", nil)
	expect(t, r, http.StatusCreated, "SPKI register")
	spkiDev := decode[struct {
		DeviceID string `json:"deviceId"`
	}](t, r, "spki")
	if spkiDev.DeviceID == "" {
		t.Fatal("empty deviceId")
	}

	// Registering the same key as raw point returns the same device.
	raw := elliptic.Marshal(elliptic.P256(), key.PublicKey.X, key.PublicKey.Y)
	same := e.do("POST", "/v1/devices", map[string]any{
		"publicKey": base64.StdEncoding.EncodeToString(raw), "platform": "ios",
	}, "", nil)
	expect(t, same, http.StatusOK, "raw duplicate register")
	sameID := decode[struct {
		DeviceID string `json:"deviceId"`
	}](t, same, "raw dup")
	if sameID.DeviceID != spkiDev.DeviceID {
		t.Fatalf("SPKI and raw canonicalized differently: %s vs %s", spkiDev.DeviceID, sameID.DeviceID)
	}

	// The SPKI-registered device can authenticate.
	d := &simDevice{key: key, deviceID: spkiDev.DeviceID}
	e.login(d)
	if d.access == "" {
		t.Fatal("SPKI device login produced no access token")
	}

	// Private key material (PKCS#8) is rejected with a field error.
	der, err := x509.MarshalPKCS8PrivateKey(key)
	if err != nil {
		t.Fatal(err)
	}
	privB64 := base64.StdEncoding.EncodeToString(der)
	bad := e.do("POST", "/v1/devices", map[string]any{
		"publicKey": privB64, "platform": "android",
	}, "", nil)
	expectCode(t, bad, http.StatusBadRequest, "VALIDATION_FAILED", "private key register")
	if fs := bad.fields(); len(fs) == 0 || fs[0].Field != "publicKey" || !strings.Contains(strings.ToLower(fs[0].Message), "public") {
		t.Fatalf("unexpected private key field error: %s", bad)
	}
}

func TestChallengePerDeviceRateLimit(t *testing.T) {
	e := newTestEnv(t, true)
	d := e.newDevice()
	// 10 challenges / 5 min per device; the 11th is rate limited.
	for i := 0; i < 10; i++ {
		e.challenge(d.deviceID)
	}
	r := e.do("POST", "/v1/auth/challenge", map[string]string{"deviceId": d.deviceID}, "", nil)
	expectCode(t, r, http.StatusTooManyRequests, "RATE_LIMITED", "11th challenge")
	if r.Header.Get("Retry-After") == "" {
		t.Fatal("missing Retry-After on challenge 429")
	}
	// Simulated clock refill: 10/5min -> after 5 min bucket is full again.
	e.clk.Advance(5 * time.Minute)
	e.challenge(d.deviceID)
}
