package httpapi

import (
	"net/http"

	"github.com/go-chi/chi/v5"
	"github.com/google/uuid"
	"github.com/jackc/pgx/v5"

	"parivaarpay/internal/apperr"
	"parivaarpay/internal/family"
	"parivaarpay/internal/idem"
)

// handleCreateFamily implements POST /v1/families (D-14). Requires an
// authenticated device without an active/pending membership.
func (s *Server) handleCreateFamily(w http.ResponseWriter, r *http.Request) {
	p := principal(r)
	var in family.CreateFamilyInput
	if _, err := decodeBody(r, &in); err != nil {
		writeError(w, r, err)
		return
	}
	res, err := s.fam.CreateFamily(r.Context(), p.DeviceID, in)
	if err != nil {
		writeError(w, r, err)
		return
	}
	writeJSON(w, http.StatusCreated, res)
}

// handleGetFamily implements GET /v1/families/me.
func (s *Server) handleGetFamily(w http.ResponseWriter, r *http.Request) {
	p := principal(r)
	isAdmin := p.Role == family.RoleAdmin && p.Status == family.StatusActive
	view, err := s.fam.GetFamily(r.Context(), p.FamilyID, isAdmin)
	if err != nil {
		writeError(w, r, err)
		return
	}
	writeJSON(w, http.StatusOK, view)
}

// handleUpdateRules implements PATCH /v1/families/me/rules (admin).
func (s *Server) handleUpdateRules(w http.ResponseWriter, r *http.Request) {
	p := principal(r)
	var in family.UpdateRulesInput
	if _, err := decodeBody(r, &in); err != nil {
		writeError(w, r, err)
		return
	}
	rules, err := s.fam.UpdateRules(r.Context(), actorOf(p), in)
	if err != nil {
		writeError(w, r, err)
		return
	}
	writeJSON(w, http.StatusOK, rules)
}

// handleCreateInvite implements POST /v1/invites (admin, D-15, D-5 idempotent).
func (s *Server) handleCreateInvite(w http.ResponseWriter, r *http.Request) {
	p := principal(r)
	var in struct {
		Role string `json:"role"`
	}
	raw, err := decodeBody(r, &in)
	if err != nil {
		writeError(w, r, err)
		return
	}
	actor := actorOf(p)
	s.doIdempotent(w, r, "member:"+p.MemberID.String(), "POST /v1/invites", idem.HashBody(raw),
		func(tx pgx.Tx) (int, any, error) {
			res, err := s.fam.CreateInviteTx(r.Context(), tx, actor, in.Role)
			if err != nil {
				return 0, nil, err
			}
			return http.StatusCreated, res, nil
		})
}

// handleRedeemInvite implements POST /v1/invites/{token}/redeem (D-15, D-5).
func (s *Server) handleRedeemInvite(w http.ResponseWriter, r *http.Request) {
	p := principal(r)
	token := chi.URLParam(r, "token")
	var in struct {
		DisplayName string `json:"displayName"`
		Locale      string `json:"locale"`
	}
	raw, err := decodeBody(r, &in)
	if err != nil {
		writeError(w, r, err)
		return
	}
	if !s.allow(w, r, rlRedeemIP, s.clientIP(r)) {
		return
	}
	hashInput := make([]byte, 0, len(token)+1+len(raw))
	hashInput = append(hashInput, token...)
	hashInput = append(hashInput, '\n')
	hashInput = append(hashInput, raw...)

	s.doIdempotent(w, r, "device:"+p.DeviceID.String(), "POST /v1/invites/{token}/redeem", idem.HashBody(hashInput),
		func(tx pgx.Tx) (int, any, error) {
			res, err := s.fam.RedeemInviteTx(r.Context(), tx, p.DeviceID, token, in.DisplayName, in.Locale)
			if err != nil {
				return 0, nil, err
			}
			return http.StatusCreated, res, nil
		})
}

// handleConfirmMember implements POST /v1/members/{id}/confirm (admin).
func (s *Server) handleConfirmMember(w http.ResponseWriter, r *http.Request) {
	id, err := parsePathUUID(r, "id")
	if err != nil {
		writeError(w, r, err)
		return
	}
	m, err := s.fam.ConfirmMember(r.Context(), actorOf(principal(r)), id)
	if err != nil {
		writeError(w, r, err)
		return
	}
	writeJSON(w, http.StatusOK, m)
}

// handleUpdateMember implements PATCH /v1/members/{id} (admin or self).
func (s *Server) handleUpdateMember(w http.ResponseWriter, r *http.Request) {
	p := principal(r)
	id, err := parsePathUUID(r, "id")
	if err != nil {
		writeError(w, r, err)
		return
	}
	if id != p.MemberID && p.Role != family.RoleAdmin {
		writeError(w, r, apperr.Forbidden("FORBIDDEN", "Only the family admin can update another member"))
		return
	}
	var in struct {
		DisplayName *string `json:"displayName"`
		Locale      *string `json:"locale"`
		Phone       *string `json:"phone"`
	}
	if _, err := decodeBody(r, &in); err != nil {
		writeError(w, r, err)
		return
	}
	m, err := s.fam.UpdateMember(r.Context(), actorOf(p), id, in.DisplayName, in.Locale, in.Phone)
	if err != nil {
		writeError(w, r, err)
		return
	}
	writeJSON(w, http.StatusOK, m)
}

// handleRemoveMember implements DELETE /v1/members/{id} (D-4). The service
// enforces admin-removes-other, self-leave, PROTECTED rules and LAST_ADMIN.
func (s *Server) handleRemoveMember(w http.ResponseWriter, r *http.Request) {
	id, err := parsePathUUID(r, "id")
	if err != nil {
		writeError(w, r, err)
		return
	}
	if err := s.fam.RemoveMember(r.Context(), actorOf(principal(r)), id); err != nil {
		writeError(w, r, err)
		return
	}
	writeNoContent(w)
}

// handleVerifyAdminPIN implements POST /v1/members/{id}/verify-admin-pin (D-11).
func (s *Server) handleVerifyAdminPIN(w http.ResponseWriter, r *http.Request) {
	p := principal(r)
	id, err := parsePathUUID(r, "id")
	if err != nil {
		writeError(w, r, err)
		return
	}
	if id != p.MemberID {
		writeError(w, r, apperr.Forbidden("FORBIDDEN", "Members can only verify the PIN for themselves"))
		return
	}
	if !s.allow(w, r, rlVerifyPinIP, s.clientIP(r)) {
		return
	}
	var in struct {
		PIN string `json:"pin"`
	}
	if _, err := decodeBody(r, &in); err != nil {
		writeError(w, r, err)
		return
	}
	res, err := s.fam.VerifyAdminPIN(r.Context(), actorOf(p), p.DeviceID, in.PIN)
	if err != nil {
		writeError(w, r, err)
		return
	}
	writeJSON(w, http.StatusOK, res)
}

// ---------------------------------------------------------------------------
// Shops (D-17)
// ---------------------------------------------------------------------------

func (s *Server) handleListShops(w http.ResponseWriter, r *http.Request) {
	p := principal(r)
	var forMember *uuid.UUID
	if raw := r.URL.Query().Get("forMemberId"); raw != "" {
		id, err := parseUUIDField("forMemberId", raw)
		if err != nil {
			writeError(w, r, err)
			return
		}
		forMember = &id
	}
	shops, err := s.fam.ListShops(r.Context(), p.FamilyID, forMember)
	if err != nil {
		writeError(w, r, err)
		return
	}
	writeJSON(w, http.StatusOK, map[string]any{"shops": shops})
}

func (s *Server) handleCreateShop(w http.ResponseWriter, r *http.Request) {
	var in family.CreateShopInput
	if _, err := decodeBody(r, &in); err != nil {
		writeError(w, r, err)
		return
	}
	shop, err := s.fam.CreateShop(r.Context(), actorOf(principal(r)), in)
	if err != nil {
		writeError(w, r, err)
		return
	}
	writeJSON(w, http.StatusCreated, shop)
}

func (s *Server) handleUpdateShop(w http.ResponseWriter, r *http.Request) {
	id, err := parsePathUUID(r, "id")
	if err != nil {
		writeError(w, r, err)
		return
	}
	var in family.UpdateShopInput
	if _, err := decodeBody(r, &in); err != nil {
		writeError(w, r, err)
		return
	}
	shop, err := s.fam.UpdateShop(r.Context(), actorOf(principal(r)), id, in)
	if err != nil {
		writeError(w, r, err)
		return
	}
	writeJSON(w, http.StatusOK, shop)
}

func (s *Server) handleDeleteShop(w http.ResponseWriter, r *http.Request) {
	id, err := parsePathUUID(r, "id")
	if err != nil {
		writeError(w, r, err)
		return
	}
	if err := s.fam.DeleteShop(r.Context(), actorOf(principal(r)), id); err != nil {
		writeError(w, r, err)
		return
	}
	writeNoContent(w)
}
