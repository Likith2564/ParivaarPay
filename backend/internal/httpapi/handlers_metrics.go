package httpapi

import (
	"crypto/subtle"
	"net/http"

	"parivaarpay/internal/metrics"
)

// NewMetricsHandler serves Prometheus text metrics (docs/BACKEND.md §10). When
// token is non-empty the request must carry `Authorization: Bearer <token>`;
// use it either on the main router (METRICS_TOKEN) or on a separately bound
// listener (METRICS_ADDR).
func NewMetricsHandler(reg *metrics.Registry, token string) http.Handler {
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if r.Method != http.MethodGet && r.Method != http.MethodHead {
			writeProblem(w, http.StatusMethodNotAllowed, "METHOD_NOT_ALLOWED", "Method not allowed")
			return
		}
		if token != "" {
			tok, ok := bearerToken(r)
			if !ok || subtle.ConstantTimeCompare([]byte(tok), []byte(token)) != 1 {
				writeProblem(w, http.StatusUnauthorized, "UNAUTHENTICATED", "Missing or invalid metrics token")
				return
			}
		}
		if reg == nil {
			writeProblem(w, http.StatusServiceUnavailable, "NOT_READY", "Metrics are not configured")
			return
		}
		w.Header().Set("Content-Type", "text/plain; version=0.0.4; charset=utf-8")
		w.Header().Set("Cache-Control", "no-store")
		w.WriteHeader(http.StatusOK)
		if r.Method == http.MethodHead {
			return
		}
		reg.WritePrometheus(w)
	})
}
