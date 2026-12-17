package httpapi

import (
	"net/http"
	"strconv"

	"parivaarpay/internal/apperr"
)

// handleRequestTransfer implements POST /v1/families/me/admin-transfer (D-16).
func (s *Server) handleRequestTransfer(w http.ResponseWriter, r *http.Request) {
	var in struct {
		ToMemberID string `json:"toMemberId"`
	}
	if _, err := decodeBody(r, &in); err != nil {
		writeError(w, r, err)
		return
	}
	tr, err := s.fam.RequestAdminTransfer(r.Context(), actorOf(principal(r)), in.ToMemberID)
	if err != nil {
		writeError(w, r, err)
		return
	}
	writeJSON(w, http.StatusCreated, tr)
}

// handleCancelTransfer implements POST /v1/families/me/admin-transfer/cancel.
func (s *Server) handleCancelTransfer(w http.ResponseWriter, r *http.Request) {
	if err := s.fam.CancelAdminTransfer(r.Context(), actorOf(principal(r))); err != nil {
		writeError(w, r, err)
		return
	}
	writeNoContent(w)
}

// handleCancelRecovery implements POST /v1/auth/recovery/{id}/cancel (admin).
func (s *Server) handleCancelRecovery(w http.ResponseWriter, r *http.Request) {
	id, err := parsePathUUID(r, "id")
	if err != nil {
		writeError(w, r, err)
		return
	}
	if err := s.fam.CancelRecovery(r.Context(), actorOf(principal(r)), id); err != nil {
		writeError(w, r, err)
		return
	}
	writeNoContent(w)
}

// handleDeleteFamily implements POST /v1/families/me/delete (admin, recovery
// code confirm, hard delete).
func (s *Server) handleDeleteFamily(w http.ResponseWriter, r *http.Request) {
	var in struct {
		RecoveryCode string `json:"recoveryCode"`
	}
	if _, err := decodeBody(r, &in); err != nil {
		writeError(w, r, err)
		return
	}
	if err := s.fam.DeleteFamily(r.Context(), actorOf(principal(r)), in.RecoveryCode); err != nil {
		writeError(w, r, err)
		return
	}
	writeNoContent(w)
}

// handleListAudit implements GET /v1/audit?cursor=&limit= (admin).
func (s *Server) handleListAudit(w http.ResponseWriter, r *http.Request) {
	var cursor int64
	if raw := r.URL.Query().Get("cursor"); raw != "" {
		v, err := strconv.ParseInt(raw, 10, 64)
		if err != nil || v < 0 {
			writeError(w, r, apperr.Field("cursor", "must be a non-negative integer"))
			return
		}
		cursor = v
	}
	limit := 50
	if raw := r.URL.Query().Get("limit"); raw != "" {
		v, err := strconv.Atoi(raw)
		if err != nil || v < 1 || v > 100 {
			writeError(w, r, apperr.Field("limit", "must be between 1 and 100"))
			return
		}
		limit = v
	}
	entries, next, err := s.fam.ListAudit(r.Context(), principal(r).FamilyID, cursor, limit)
	if err != nil {
		writeError(w, r, err)
		return
	}
	writeJSON(w, http.StatusOK, map[string]any{"entries": entries, "nextCursor": next})
}
