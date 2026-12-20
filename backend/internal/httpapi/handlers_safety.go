package httpapi

import (
	"encoding/json"
	"net/http"
	"strconv"
	"strings"

	"github.com/jackc/pgx/v5"

	"parivaarpay/internal/apperr"
	"parivaarpay/internal/auth"
	"parivaarpay/internal/family"
	"parivaarpay/internal/idem"
	"parivaarpay/internal/safety"
)

func safetyActor(p auth.Principal) safety.Actor {
	return safety.Actor{MemberID: p.MemberID, FamilyID: p.FamilyID, Role: p.Role}
}

func parseCursorLimit(r *http.Request) (string, int, error) {
	q := r.URL.Query()
	limit := 50
	if raw := q.Get("limit"); raw != "" {
		v, err := strconv.Atoi(raw)
		if err != nil || v < 1 || v > 100 {
			return "", 0, apperr.Field("limit", "must be between 1 and 100")
		}
		limit = v
	}
	return q.Get("cursor"), limit, nil
}

// handleCreateSafetyEvent implements POST /v1/safety-events (D-5, D-6).
func (s *Server) handleCreateSafetyEvent(w http.ResponseWriter, r *http.Request) {
	p := principal(r)
	if p.Role != family.RoleProtected {
		writeError(w, r, apperr.Forbidden("FORBIDDEN", "Only protected members send safety events"))
		return
	}
	if !s.allow(w, r, rlSafetyEvents, "member:"+p.MemberID.String()) {
		return
	}
	var in struct {
		Kind    string          `json:"kind"`
		Context json.RawMessage `json:"context"`
	}
	raw, err := decodeBody(r, &in)
	if err != nil {
		writeError(w, r, err)
		return
	}
	actor := safetyActor(p)
	s.doIdempotent(w, r, "member:"+p.MemberID.String(), "POST /v1/safety-events", idem.HashBody(raw),
		func(tx pgx.Tx) (int, any, error) {
			ev, err := s.safety.CreateEventTx(r.Context(), tx, actor, in.Kind, in.Context)
			if err != nil {
				return 0, nil, err
			}
			return http.StatusCreated, ev, nil
		})
}

// handleListSafetyEvents implements GET /v1/safety-events (ADMIN/APPROVER).
func (s *Server) handleListSafetyEvents(w http.ResponseWriter, r *http.Request) {
	cursor, limit, err := parseCursorLimit(r)
	if err != nil {
		writeError(w, r, err)
		return
	}
	events, next, err := s.safety.ListEvents(r.Context(), principal(r).FamilyID, cursor, limit)
	if err != nil {
		writeError(w, r, err)
		return
	}
	writeJSON(w, http.StatusOK, map[string]any{"events": events, "nextCursor": next})
}

// handleAckSafetyEvent implements PATCH /v1/safety-events/{id}/ack.
func (s *Server) handleAckSafetyEvent(w http.ResponseWriter, r *http.Request) {
	id, err := parsePathUUID(r, "id")
	if err != nil {
		writeError(w, r, err)
		return
	}
	ev, err := s.safety.AckEvent(r.Context(), safetyActor(principal(r)), id)
	if err != nil {
		writeError(w, r, err)
		return
	}
	writeJSON(w, http.StatusOK, ev)
}

// handleCreateFraudReport implements POST /v1/fraud-reports (D-5).
func (s *Server) handleCreateFraudReport(w http.ResponseWriter, r *http.Request) {
	p := principal(r)
	var in struct {
		RequestID string          `json:"requestId"`
		Details   json.RawMessage `json:"details"`
	}
	raw, err := decodeBody(r, &in)
	if err != nil {
		writeError(w, r, err)
		return
	}
	actor := safetyActor(p)
	s.doIdempotent(w, r, "member:"+p.MemberID.String(), "POST /v1/fraud-reports", idem.HashBody(raw),
		func(tx pgx.Tx) (int, any, error) {
			fr, err := s.safety.CreateFraudReportTx(r.Context(), tx, actor, in.RequestID, in.Details)
			if err != nil {
				return 0, nil, err
			}
			return http.StatusCreated, fr, nil
		})
}

// handleListFraudReports implements GET /v1/fraud-reports.
func (s *Server) handleListFraudReports(w http.ResponseWriter, r *http.Request) {
	cursor, limit, err := parseCursorLimit(r)
	if err != nil {
		writeError(w, r, err)
		return
	}
	reports, next, err := s.safety.ListFraudReports(r.Context(), principal(r).FamilyID, cursor, limit)
	if err != nil {
		writeError(w, r, err)
		return
	}
	writeJSON(w, http.StatusOK, map[string]any{"reports": reports, "nextCursor": next})
}

// handleSetPushToken implements PUT /v1/devices/me/push-token.
func (s *Server) handleSetPushToken(w http.ResponseWriter, r *http.Request) {
	p := principal(r)
	var in struct {
		PushToken string `json:"pushToken"`
	}
	if _, err := decodeBody(r, &in); err != nil {
		writeError(w, r, err)
		return
	}
	tok := strings.TrimSpace(in.PushToken)
	if tok == "" || len(tok) > 4096 || strings.ContainsAny(tok, " \t\r\n") {
		writeError(w, r, apperr.Field("pushToken", "must be a non-empty token up to 4096 characters"))
		return
	}
	if err := s.auth.SetPushToken(r.Context(), p.DeviceID, tok); err != nil {
		writeError(w, r, err)
		return
	}
	writeNoContent(w)
}

func requireApproverOrAdmin(next http.HandlerFunc) http.HandlerFunc {
	return func(w http.ResponseWriter, r *http.Request) {
		p := principal(r)
		if p.Status != family.StatusActive || (p.Role != family.RoleAdmin && p.Role != family.RoleApprover) {
			writeError(w, r, apperr.Forbidden("FORBIDDEN", "Approver or admin role is required"))
			return
		}
		next(w, r)
	}
}
