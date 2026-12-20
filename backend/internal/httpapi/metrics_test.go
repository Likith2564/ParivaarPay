package httpapi

import (
	"bytes"
	"io"
	"log/slog"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"

	"github.com/go-chi/chi/v5"

	"parivaarpay/internal/metrics"
)

func TestMetricsEndpointAuthAndLabels(t *testing.T) {
	reg := metrics.New()
	reg.SetGauge("parivaarpay_ws_connections", func() int { return 2 })
	reg.AddOutboxDelivered(3)
	reg.AddPushSent(4)
	reg.AddPushFailed(1)
	srv := httptest.NewServer(NewRouter(Deps{Metrics: reg, MetricsToken: "metrics-secret"}))
	defer srv.Close()

	get := func(path, token string) (int, string, http.Header) {
		t.Helper()
		req, err := http.NewRequest(http.MethodGet, srv.URL+path, nil)
		if err != nil {
			t.Fatal(err)
		}
		if token != "" {
			req.Header.Set("Authorization", "Bearer "+token)
		}
		resp, err := http.DefaultClient.Do(req)
		if err != nil {
			t.Fatal(err)
		}
		defer resp.Body.Close()
		raw, err := io.ReadAll(resp.Body)
		if err != nil {
			t.Fatal(err)
		}
		return resp.StatusCode, string(raw), resp.Header
	}

	if status, _, _ := get("/healthz", ""); status != http.StatusOK {
		t.Fatalf("healthz status=%d", status)
	}
	// Missing and wrong tokens are rejected with problem+json.
	if status, body, _ := get("/metrics", ""); status != http.StatusUnauthorized ||
		!strings.Contains(body, `"code":"UNAUTHENTICATED"`) {
		t.Fatalf("metrics without token: status=%d body=%s", status, body)
	}
	if status, _, _ := get("/metrics", "wrong"); status != http.StatusUnauthorized {
		t.Fatalf("metrics wrong token status=%d", status)
	}
	// Concrete paths must never appear in labels.
	if status, _, _ := get("/nope/secret-path-value", ""); status != http.StatusNotFound {
		t.Fatalf("unmatched status=%d", status)
	}
	if status, _, _ := get("/v1/requests/secret-request-id-123", ""); status != http.StatusUnauthorized {
		t.Fatalf("unauth request status=%d", status)
	}

	status, body, hdr := get("/metrics", "metrics-secret")
	if status != http.StatusOK {
		t.Fatalf("metrics status=%d body=%s", status, body)
	}
	if ct := hdr.Get("Content-Type"); !strings.HasPrefix(ct, "text/plain; version=0.0.4") {
		t.Fatalf("content-type=%q", ct)
	}
	for _, want := range []string{
		`parivaarpay_http_requests_total{method="GET",route="/healthz",status="200"} 1`,
		`parivaarpay_http_requests_total{method="GET",route="/metrics",status="401"} 2`,
		`parivaarpay_http_requests_total{method="GET",route="unmatched",status="404"} 1`,
		`parivaarpay_http_requests_total{method="GET",route="/v1/requests/{id}",status="401"} 1`,
		"parivaarpay_outbox_delivered_total 3",
		"parivaarpay_push_sent_total 4",
		"parivaarpay_push_failures_total 1",
		"parivaarpay_ws_connections 2",
		"parivaarpay_start_time_seconds ",
	} {
		if !strings.Contains(body, want) {
			t.Errorf("metrics missing %q\n%s", want, body)
		}
	}
	if strings.Contains(body, "secret-path-value") || strings.Contains(body, "secret-request-id-123") {
		t.Fatalf("metrics leaked raw path: %s", body)
	}
	// Each scrape includes prior successful scrapes (not the in-flight one).
	_, _, _ = get("/metrics", "metrics-secret")
	_, body2, _ := get("/metrics", "metrics-secret")
	if !strings.Contains(body2, `parivaarpay_http_requests_total{method="GET",route="/metrics",status="200"} 2`) {
		t.Fatalf("scrape counter missing:\n%s", body2)
	}
}

func TestMetricsDisabledWithoutToken(t *testing.T) {
	srv := httptest.NewServer(NewRouter(Deps{}))
	defer srv.Close()
	resp, err := http.Get(srv.URL + "/metrics")
	if err != nil {
		t.Fatal(err)
	}
	defer resp.Body.Close()
	if resp.StatusCode != http.StatusNotFound {
		t.Fatalf("metrics without token configured: status=%d", resp.StatusCode)
	}
}

func TestMetricsHeadAndMethodNotAllowed(t *testing.T) {
	srv := httptest.NewServer(NewRouter(Deps{Metrics: metrics.New(), MetricsToken: "t"}))
	defer srv.Close()
	req, _ := http.NewRequest(http.MethodHead, srv.URL+"/metrics", nil)
	req.Header.Set("Authorization", "Bearer t")
	resp, err := http.DefaultClient.Do(req)
	if err != nil {
		t.Fatal(err)
	}
	_ = resp.Body.Close()
	if resp.StatusCode != http.StatusOK {
		t.Fatalf("HEAD /metrics status=%d", resp.StatusCode)
	}
	req2, _ := http.NewRequest(http.MethodPost, srv.URL+"/metrics", nil)
	req2.Header.Set("Authorization", "Bearer t")
	resp2, err := http.DefaultClient.Do(req2)
	if err != nil {
		t.Fatal(err)
	}
	_ = resp2.Body.Close()
	if resp2.StatusCode != http.StatusMethodNotAllowed {
		t.Fatalf("POST /metrics status=%d", resp2.StatusCode)
	}
}

func TestAccessLogUsesRoutePattern(t *testing.T) {
	var buf bytes.Buffer
	logger := slog.New(slog.NewJSONHandler(&buf, nil))
	r := chi.NewRouter()
	r.Use(accessLog(logger))
	r.Post("/v1/invites/{token}/redeem", func(w http.ResponseWriter, _ *http.Request) {
		w.WriteHeader(http.StatusNoContent)
	})
	rec := httptest.NewRecorder()
	r.ServeHTTP(rec, httptest.NewRequest(http.MethodPost, "/v1/invites/super-secret-token/redeem", nil))
	out := buf.String()
	if !strings.Contains(out, `"route":"/v1/invites/{token}/redeem"`) {
		t.Fatalf("access log missing route pattern: %s", out)
	}
	if !strings.Contains(out, `"status":204`) {
		t.Fatalf("access log missing status: %s", out)
	}
	if strings.Contains(out, "super-secret-token") {
		t.Fatalf("access log leaked raw path/token: %s", out)
	}
}
