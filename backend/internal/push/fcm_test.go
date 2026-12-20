package push

import (
	"context"
	"crypto/rand"
	"crypto/rsa"
	"crypto/x509"
	"encoding/json"
	"encoding/pem"
	"fmt"
	"io"
	"net/http"
	"net/http/httptest"
	"strings"
	"sync"
	"testing"
	"time"
)

func testServiceAccount(t *testing.T, tokenURL string) []byte {
	t.Helper()
	key, err := rsa.GenerateKey(rand.Reader, 2048)
	if err != nil {
		t.Fatalf("rsa key: %v", err)
	}
	der, err := x509.MarshalPKCS8PrivateKey(key)
	if err != nil {
		t.Fatalf("marshal key: %v", err)
	}
	pemText := pem.EncodeToMemory(&pem.Block{Type: "PRIVATE KEY", Bytes: der})
	sa := map[string]string{
		"type":           "service_account",
		"project_id":     "parivaar-test",
		"private_key_id": "kid-1",
		"private_key":    string(pemText),
		"client_email":   "push@parivaar-test.iam.gserviceaccount.com",
		"token_uri":      tokenURL,
	}
	raw, _ := json.Marshal(sa)
	return raw
}

func TestFCMSenderDataOnlyPayloadAndTokenCache(t *testing.T) {
	var oauthCalls int
	var oauthMu sync.Mutex
	oauth := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		_ = r.ParseForm()
		if r.Form.Get("grant_type") != "urn:ietf:params:oauth:grant-type:jwt-bearer" {
			t.Errorf("grant_type=%q", r.Form.Get("grant_type"))
		}
		if r.Form.Get("assertion") == "" {
			t.Error("missing assertion")
		}
		oauthMu.Lock()
		oauthCalls++
		oauthMu.Unlock()
		_, _ = io.WriteString(w, `{"access_token":"access-1","expires_in":3600}`)
	}))
	defer oauth.Close()

	var mu sync.Mutex
	var received []map[string]any
	fcm := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if r.URL.Path != "/v1/projects/parivaar-test/messages:send" {
			t.Errorf("path=%s", r.URL.Path)
		}
		if got := r.Header.Get("Authorization"); got != "Bearer access-1" {
			t.Errorf("auth=%q", got)
		}
		var body map[string]any
		if err := json.NewDecoder(r.Body).Decode(&body); err != nil {
			t.Errorf("decode: %v", err)
		}
		mu.Lock()
		received = append(received, body)
		mu.Unlock()
		_, _ = io.WriteString(w, `{"name":"projects/parivaar-test/messages/1"}`)
	}))
	defer fcm.Close()

	sender, err := NewFCMSender(testServiceAccount(t, oauth.URL), FCMOptions{
		BaseURL: fcm.URL,
		Sleep:   func(context.Context, time.Duration) error { return nil },
	})
	if err != nil {
		t.Fatalf("new sender: %v", err)
	}
	now := time.Date(2026, 12, 19, 10, 0, 0, 0, time.UTC)
	sender.now = func() time.Time { return now }

	res, err := sender.Send(context.Background(), Message{
		Tokens:       []string{"tok-a", "tok-b"},
		Data:         map[string]string{"type": "request.created", "version": "1"},
		HighPriority: true,
	})
	if err != nil {
		t.Fatalf("send: %v", err)
	}
	if res.Delivered != 2 || res.Failed != 0 || len(res.InvalidTokens) != 0 {
		t.Fatalf("result=%+v", res)
	}
	if oauthCalls != 1 {
		t.Fatalf("oauth calls=%d, want 1 (cached)", oauthCalls)
	}
	if len(received) != 2 {
		t.Fatalf("fcm calls=%d, want 2", len(received))
	}
	for _, body := range received {
		msg, _ := body["message"].(map[string]any)
		if msg["notification"] != nil {
			t.Fatalf("data-only violation: notification present: %+v", body)
		}
		data, _ := msg["data"].(map[string]any)
		if data["type"] != "request.created" || data["version"] != "1" {
			t.Fatalf("data=%+v", data)
		}
		android, _ := msg["android"].(map[string]any)
		if android["priority"] != "HIGH" {
			t.Fatalf("priority=%v", android["priority"])
		}
	}

	// Low priority maps to NORMAL and reuses the cached OAuth token.
	received = nil
	res, err = sender.Send(context.Background(), Message{
		Tokens:       []string{"tok-c"},
		Data:         map[string]string{"type": "request.updated"},
		HighPriority: false,
	})
	if err != nil || res.Delivered != 1 {
		t.Fatalf("low send res=%+v err=%v", res, err)
	}
	if oauthCalls != 1 {
		t.Fatalf("oauth calls=%d, want cached", oauthCalls)
	}
	msg := received[0]["message"].(map[string]any)
	if msg["android"].(map[string]any)["priority"] != "NORMAL" {
		t.Fatalf("low priority=%+v", msg)
	}
}

func TestFCMSenderRetryInvalidAndPermanentFailure(t *testing.T) {
	oauth := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, _ *http.Request) {
		_, _ = io.WriteString(w, `{"access_token":"access-1","expires_in":3600}`)
	}))
	defer oauth.Close()

	var mu sync.Mutex
	attempts := map[string]int{}
	fcm := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		var body struct {
			Message struct {
				Token string `json:"token"`
			} `json:"message"`
		}
		_ = json.NewDecoder(r.Body).Decode(&body)
		tok := body.Message.Token
		mu.Lock()
		attempts[tok]++
		n := attempts[tok]
		mu.Unlock()
		switch tok {
		case "transient":
			if n == 1 {
				w.WriteHeader(http.StatusServiceUnavailable)
				_, _ = io.WriteString(w, `{"error":{"status":"UNAVAILABLE"}}`)
				return
			}
			_, _ = io.WriteString(w, `{"name":"ok"}`)
		case "invalid":
			w.WriteHeader(http.StatusNotFound)
			_, _ = io.WriteString(w, `{"error":{"status":"NOT_FOUND","details":[{"errorCode":"UNREGISTERED"}]}}`)
		case "bad-format":
			w.WriteHeader(http.StatusBadRequest)
			_, _ = io.WriteString(w, `{"error":{"status":"INVALID_ARGUMENT","message":"The registration token is not a valid FCM registration token"}}`)
		case "bad-arg":
			w.WriteHeader(http.StatusBadRequest)
			_, _ = io.WriteString(w, `{"error":{"status":"INVALID_ARGUMENT","message":"Request contains an invalid argument"}}`)
		case "not-found":
			w.WriteHeader(http.StatusNotFound)
			_, _ = io.WriteString(w, `{"error":{"status":"NOT_FOUND","message":"Requested entity was not found."}}`)
		default:
			w.WriteHeader(http.StatusForbidden)
			_, _ = io.WriteString(w, `{"error":{"status":"PERMISSION_DENIED"}}`)
		}
	}))
	defer fcm.Close()

	var slept []time.Duration
	sender, err := NewFCMSender(testServiceAccount(t, oauth.URL), FCMOptions{
		BaseURL:     fcm.URL,
		MaxAttempts: 3,
		BackoffBase: 10 * time.Millisecond,
		Sleep: func(_ context.Context, d time.Duration) error {
			slept = append(slept, d)
			return nil
		},
	})
	if err != nil {
		t.Fatalf("new sender: %v", err)
	}
	res, err := sender.Send(context.Background(), Message{
		Tokens: []string{"transient", "invalid", "bad-format", "bad-arg", "not-found", "perm"},
		Data:   map[string]string{"type": "request.updated"},
	})
	if err == nil {
		t.Fatal("expected error for failed deliveries")
	}
	if res.Delivered != 1 || res.Failed != 5 {
		t.Fatalf("result=%+v", res)
	}
	if len(res.InvalidTokens) != 2 {
		t.Fatalf("invalid tokens=%v", res.InvalidTokens)
	}
	wantInvalid := map[string]bool{"invalid": true, "bad-format": true}
	for _, tok := range res.InvalidTokens {
		if !wantInvalid[tok] {
			t.Fatalf("unexpected invalid token %q", tok)
		}
	}
	if attempts["transient"] != 2 {
		t.Fatalf("transient attempts=%d, want 2", attempts["transient"])
	}
	if attempts["invalid"] != 1 || attempts["bad-format"] != 1 || attempts["perm"] != 1 ||
		attempts["bad-arg"] != 1 || attempts["not-found"] != 1 {
		t.Fatalf("permanent failures retried: %+v", attempts)
	}
	if len(slept) != 1 || slept[0] != 10*time.Millisecond {
		t.Fatalf("backoff sleeps=%v, want [10ms]", slept)
	}
	for _, tok := range []string{"transient", "invalid", "bad-format", "bad-arg", "not-found", "perm"} {
		if strings.Contains(err.Error(), tok) {
			t.Fatalf("error leaked token: %v", err)
		}
	}
}

func TestFCMSenderRefreshesOn401(t *testing.T) {
	var oauthCalls int
	oauth := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, _ *http.Request) {
		oauthCalls++
		_, _ = fmt.Fprintf(w, `{"access_token":"access-%d","expires_in":3600}`, oauthCalls)
	}))
	defer oauth.Close()

	var fcmCalls int
	fcm := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		fcmCalls++
		if fcmCalls == 1 {
			w.WriteHeader(http.StatusUnauthorized)
			_, _ = io.WriteString(w, `{"error":{"status":"UNAUTHENTICATED"}}`)
			return
		}
		if got := r.Header.Get("Authorization"); got != "Bearer access-2" {
			t.Errorf("retried auth=%q", got)
		}
		_, _ = io.WriteString(w, `{"name":"ok"}`)
	}))
	defer fcm.Close()

	sender, err := NewFCMSender(testServiceAccount(t, oauth.URL), FCMOptions{
		BaseURL: fcm.URL,
		Sleep:   func(context.Context, time.Duration) error { return nil },
	})
	if err != nil {
		t.Fatalf("new sender: %v", err)
	}
	res, err := sender.Send(context.Background(), Message{Tokens: []string{"tok"}, Data: map[string]string{"type": "safety.alert"}})
	if err != nil || res.Delivered != 1 {
		t.Fatalf("send res=%+v err=%v", res, err)
	}
	if oauthCalls != 2 || fcmCalls != 2 {
		t.Fatalf("oauth=%d fcm=%d, want 2/2", oauthCalls, fcmCalls)
	}
}

func TestNewFCMSenderRejectsBadCredentials(t *testing.T) {
	if _, err := NewFCMSender([]byte(`not json`), FCMOptions{}); err == nil {
		t.Fatal("expected error for invalid JSON")
	}
	if _, err := NewFCMSender([]byte(`{"project_id":"p","client_email":"a@b","private_key":"nope"}`), FCMOptions{}); err == nil {
		t.Fatal("expected error for invalid private key")
	}
	if _, err := NewFCMSender([]byte(`{"project_id":"p"}`), FCMOptions{}); err == nil {
		t.Fatal("expected error for missing fields")
	}
}
