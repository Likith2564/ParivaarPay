// Package httpapi owns HTTP handlers, middleware and problem+json error mapping.
// Domain errors never know about HTTP (docs/BACKEND.md §1, §6).
package httpapi

import (
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"log/slog"
	"net/http"
	"strconv"
	"strings"

	"github.com/go-chi/chi/v5/middleware"

	"parivaarpay/internal/apperr"
)

const maxRequestBody = 1 << 20 // 1 MiB

// problem is RFC 7807 problem+json. code is a stable machine-readable value.
type problem struct {
	Type                  string              `json:"type"`
	Title                 string              `json:"title"`
	Status                int                 `json:"status"`
	Code                  string              `json:"code"`
	Detail                string              `json:"detail,omitempty"`
	Errors                []apperr.FieldError `json:"errors,omitempty"`
	RetryAfterSeconds     int                 `json:"retryAfterSeconds,omitempty"`
	LockHolderDisplayName string              `json:"lockHolderDisplayName,omitempty"`
}

func writeJSON(w http.ResponseWriter, status int, v any) {
	w.Header().Set("Content-Type", "application/json; charset=utf-8")
	w.WriteHeader(status)
	_ = json.NewEncoder(w).Encode(v)
}

func writeRawJSON(w http.ResponseWriter, status int, raw []byte, replay bool) {
	w.Header().Set("Content-Type", "application/json; charset=utf-8")
	if replay {
		w.Header().Set("Idempotent-Replay", "true")
	}
	w.WriteHeader(status)
	_, _ = w.Write(raw)
}

func writeNoContent(w http.ResponseWriter) {
	w.WriteHeader(http.StatusNoContent)
}

func writeProblem(w http.ResponseWriter, status int, code, detail string) {
	w.Header().Set("Content-Type", "application/problem+json; charset=utf-8")
	w.WriteHeader(status)
	_ = json.NewEncoder(w).Encode(problem{
		Type:   "about:blank",
		Title:  http.StatusText(status),
		Status: status,
		Code:   code,
		Detail: detail,
	})
}

// writeError maps domain errors (internal/apperr) to problem+json. Unknown
// errors become 500 INTERNAL and are logged by type only: driver errors can
// carry row values (PII) and must never be logged.
func writeError(w http.ResponseWriter, r *http.Request, err error) {
	var ae *apperr.Error
	if errors.As(err, &ae) {
		p := problem{
			Type:   "about:blank",
			Title:  http.StatusText(ae.Status),
			Status: ae.Status,
			Code:   ae.Code,
			Detail: ae.Detail,
			Errors: ae.Fields,
		}
		if ae.Details != nil {
			if name, ok := ae.Details["lockHolderDisplayName"].(string); ok {
				p.LockHolderDisplayName = name
			}
		}
		switch ae.Status {
		case http.StatusTooManyRequests:
			if ae.RetryAfterSec > 0 {
				w.Header().Set("Retry-After", strconv.Itoa(ae.RetryAfterSec))
				p.RetryAfterSeconds = ae.RetryAfterSec
			}
		case http.StatusLocked:
			if ae.RetryAfterSec > 0 {
				w.Header().Set("Retry-After", strconv.Itoa(ae.RetryAfterSec))
				p.RetryAfterSeconds = ae.RetryAfterSec
			}
		}
		w.Header().Set("Content-Type", "application/problem+json; charset=utf-8")
		w.WriteHeader(ae.Status)
		_ = json.NewEncoder(w).Encode(p)
		return
	}
	slog.Error("unhandled_error",
		"request_id", middleware.GetReqID(r.Context()),
		"error_type", fmt.Sprintf("%T", err),
	)
	writeProblem(w, http.StatusInternalServerError, "INTERNAL", "Something went wrong")
}

// readBody reads the request body up to maxRequestBody.
func readBody(r *http.Request) ([]byte, error) {
	defer r.Body.Close()
	raw, err := io.ReadAll(io.LimitReader(r.Body, maxRequestBody+1))
	if err != nil {
		return nil, apperr.Invalid("Could not read request body")
	}
	if len(raw) > maxRequestBody {
		return nil, apperr.Invalid("Request body is too large")
	}
	return raw, nil
}

// decodeBody reads and decodes a JSON body into dst.
func decodeBody(r *http.Request, dst any) ([]byte, error) {
	raw, err := readBody(r)
	if err != nil {
		return nil, err
	}
	if len(strings.TrimSpace(string(raw))) == 0 {
		return nil, apperr.Invalid("Request body must be valid JSON")
	}
	if err := json.Unmarshal(raw, dst); err != nil {
		return raw, apperr.Invalid("Request body must be valid JSON")
	}
	return raw, nil
}

func bearerToken(r *http.Request) (string, bool) {
	h := r.Header.Get("Authorization")
	if len(h) < 8 || !strings.EqualFold(h[:7], "Bearer ") {
		return "", false
	}
	tok := strings.TrimSpace(h[7:])
	if tok == "" {
		return "", false
	}
	return tok, true
}

func (s *Server) ctx(r *http.Request) context.Context { return r.Context() }
