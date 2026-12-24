package httpapi

import (
	"net/http"
	"testing"

	"parivaarpay/internal/family"
)

func TestMemberPhoneCanBeSavedAndClearedWithinFamily(t *testing.T) {
	e := newTestEnv(t, true)
	admin := e.newDevice()
	e.login(admin)
	createTestFamily(t, e, admin, "Phone Test Family")

	updated := e.do("PATCH", "/v1/members/"+admin.memberID, map[string]string{
		"phone": "+91 (98765) 43210",
	}, admin.access, nil)
	expect(t, updated, http.StatusOK, "save family dialer number")
	member := decode[family.Member](t, updated, "updated member")
	if member.Phone != "+919876543210" {
		t.Fatalf("saved phone = %q, want normalized international number", member.Phone)
	}

	invalid := e.do("PATCH", "/v1/members/"+admin.memberID, map[string]string{
		"phone": "not a phone",
	}, admin.access, nil)
	expect(t, invalid, http.StatusBadRequest, "reject invalid phone")

	cleared := e.do("PATCH", "/v1/members/"+admin.memberID, map[string]string{
		"phone": "",
	}, admin.access, nil)
	expect(t, cleared, http.StatusOK, "clear family dialer number")
	member = decode[family.Member](t, cleared, "cleared member")
	if member.Phone != "" {
		t.Fatalf("cleared phone = %q, want empty", member.Phone)
	}
}
