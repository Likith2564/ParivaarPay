package httpapi

import (
	"net/http"

	"github.com/go-chi/chi/v5"
	"github.com/google/uuid"
	"github.com/jackc/pgx/v5"

	"parivaarpay/internal/apperr"
	"parivaarpay/internal/auth"
	"parivaarpay/internal/idem"
)

func parseUUIDField(field, raw string) (uuid.UUID, error) {
	id, err := uuid.Parse(raw)
	if err != nil {
		return uuid.Nil, apperr.Field(field, "must be a valid UUID")
	}
	return id, nil
}

func parsePathUUID(r *http.Request, field string) (uuid.UUID, error) {
	id, err := uuid.Parse(chi.URLParam(r, field))
	if err != nil {
		return uuid.Nil, apperr.Field(field, "must be a valid UUID")
	}
	return id, nil
}

// handleRegisterDevice implements POST /v1/devices (D-1).
func (s *Server) handleRegisterDevice(w http.ResponseWriter, r *http.Request) {
	if !s.allow(w, r, rlRegisterIP, s.clientIP(r)) {
		return
	}
	var in auth.RegisterDeviceInput
	if _, err := decodeBody(r, &in); err != nil {
		writeError(w, r, err)
		return
	}
	res, err := s.auth.RegisterDevice(r.Context(), in)
	if err != nil {
		writeError(w, r, err)
		return
	}
	status := http.StatusOK
	if res.Created {
		status = http.StatusCreated
	}
	writeJSON(w, status, map[string]any{"deviceId": res.DeviceID})
}

// handleChallenge implements POST /v1/auth/challenge (D-2).
func (s *Server) handleChallenge(w http.ResponseWriter, r *http.Request) {
	if !s.allow(w, r, rlChallengeIP, s.clientIP(r)) {
		return
	}
	var req struct {
		DeviceID string `json:"deviceId"`
	}
	if _, err := decodeBody(r, &req); err != nil {
		writeError(w, r, err)
		return
	}
	deviceID, err := parseUUIDField("deviceId", req.DeviceID)
	if err != nil {
		writeError(w, r, err)
		return
	}
	if !s.allow(w, r, rlChallengeDev, deviceID.String()) {
		return
	}
	nonce, expiresAt, err := s.auth.CreateChallenge(r.Context(), deviceID)
	if err != nil {
		writeError(w, r, err)
		return
	}
	writeJSON(w, http.StatusOK, map[string]any{"nonce": nonce, "expiresAt": expiresAt})
}

// handleExchangeToken implements POST /v1/auth/token (D-2).
func (s *Server) handleExchangeToken(w http.ResponseWriter, r *http.Request) {
	if !s.allow(w, r, rlTokenIP, s.clientIP(r)) {
		return
	}
	var req struct {
		DeviceID  string `json:"deviceId"`
		Nonce     string `json:"nonce"`
		Signature string `json:"signature"`
	}
	if _, err := decodeBody(r, &req); err != nil {
		writeError(w, r, err)
		return
	}
	deviceID, err := parseUUIDField("deviceId", req.DeviceID)
	if err != nil {
		writeError(w, r, err)
		return
	}
	if !s.allow(w, r, rlTokenDev, deviceID.String()) {
		return
	}
	pair, err := s.auth.ExchangeToken(r.Context(), deviceID, req.Nonce, req.Signature)
	if err != nil {
		writeError(w, r, err)
		return
	}
	writeJSON(w, http.StatusOK, pair)
}

// handleRefresh implements POST /v1/auth/refresh (D-2, D-4).
func (s *Server) handleRefresh(w http.ResponseWriter, r *http.Request) {
	var req struct {
		RefreshToken string `json:"refreshToken"`
	}
	if _, err := decodeBody(r, &req); err != nil {
		writeError(w, r, err)
		return
	}
	if req.RefreshToken == "" {
		writeError(w, r, apperr.Field("refreshToken", "refreshToken is required"))
		return
	}
	if !s.allow(w, r, rlRefresh, auth.HashToken(req.RefreshToken)) {
		return
	}
	pair, err := s.auth.Refresh(r.Context(), req.RefreshToken)
	if err != nil {
		writeError(w, r, err)
		return
	}
	writeJSON(w, http.StatusOK, pair)
}

// handleRequestRecovery implements POST /v1/auth/recovery (D-11).
func (s *Server) handleRequestRecovery(w http.ResponseWriter, r *http.Request) {
	p := principal(r)
	if !s.allow(w, r, rlRecoveryIP, s.clientIP(r)) {
		return
	}
	if !s.allow(w, r, rlRecoveryDevice, p.DeviceID.String()) {
		return
	}
	var req struct {
		FamilyID     string `json:"familyId"`
		RecoveryCode string `json:"recoveryCode"`
	}
	if _, err := decodeBody(r, &req); err != nil {
		writeError(w, r, err)
		return
	}
	rec, err := s.fam.RequestRecovery(r.Context(), p.DeviceID, req.FamilyID, req.RecoveryCode)
	if err != nil {
		writeError(w, r, err)
		return
	}
	writeJSON(w, http.StatusCreated, rec)
}

// doIdempotent wraps a transactional handler body with the D-5 idempotency
// store. On replay the stored status/body are returned with Idempotent-Replay.
func (s *Server) doIdempotent(
	w http.ResponseWriter, r *http.Request,
	actorKey, endpoint string, requestHash []byte,
	fn func(tx pgx.Tx) (status int, body any, err error),
) {
	key := r.Header.Get("Idempotency-Key")
	res, err := idem.Do(r.Context(), s.pool, s.clk, actorKey, endpoint, key, requestHash, fn)
	if err != nil {
		writeError(w, r, err)
		return
	}
	writeRawJSON(w, res.Status, res.Body, res.Replay)
}
