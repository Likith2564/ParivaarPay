package httpapi

import (
	"encoding/json"
	"net/http"
	"strconv"
	"strings"

	"github.com/jackc/pgx/v5"

	"parivaarpay/internal/apperr"
	"parivaarpay/internal/auth"
	"parivaarpay/internal/idem"
	"parivaarpay/internal/request"
)

func decodeOptionalBody(r *http.Request, dst any) error {
	raw, err := readBody(r)
	if err != nil {
		return err
	}
	if len(strings.TrimSpace(string(raw))) == 0 {
		return nil
	}
	if err := json.Unmarshal(raw, dst); err != nil {
		return apperr.Invalid("Request body must be valid JSON")
	}
	return nil
}

func reqActor(p auth.Principal) request.Actor {
	return request.Actor{MemberID: p.MemberID, FamilyID: p.FamilyID, Role: p.Role}
}

// handleCreateRequest implements POST /v1/requests (D-5, D-7, D-9).
func (s *Server) handleCreateRequest(w http.ResponseWriter, r *http.Request) {
	p := principal(r)
	var in request.CreateInput
	raw, err := decodeBody(r, &in)
	if err != nil {
		writeError(w, r, err)
		return
	}
	key := r.Header.Get("Idempotency-Key")
	s.doIdempotent(w, r, "member:"+p.MemberID.String(), "POST /v1/requests", idem.HashBody(raw),
		func(tx pgx.Tx) (int, any, error) {
			v, err := s.req.CreateTx(r.Context(), tx, reqActor(p), in, key)
			if err != nil {
				return 0, nil, err
			}
			return http.StatusCreated, v, nil
		})
}

// handleListRequests implements GET /v1/requests.
func (s *Server) handleListRequests(w http.ResponseWriter, r *http.Request) {
	p := principal(r)
	q := r.URL.Query()
	f := request.ListFilter{
		Status: strings.ToUpper(strings.TrimSpace(q.Get("status"))),
		Cursor: q.Get("cursor"),
		Limit:  50,
	}
	if raw := q.Get("requesterId"); raw != "" {
		id, err := parseUUIDField("requesterId", raw)
		if err != nil {
			writeError(w, r, err)
			return
		}
		f.RequesterID = &id
	}
	if raw := q.Get("limit"); raw != "" {
		v, err := strconv.Atoi(raw)
		if err != nil || v < 1 || v > 100 {
			writeError(w, r, apperr.Field("limit", "must be between 1 and 100"))
			return
		}
		f.Limit = v
	}
	res, err := s.req.List(r.Context(), reqActor(p), f)
	if err != nil {
		writeError(w, r, err)
		return
	}
	writeJSON(w, http.StatusOK, res)
}

// handleGetRequest implements GET /v1/requests/{id}.
func (s *Server) handleGetRequest(w http.ResponseWriter, r *http.Request) {
	p := principal(r)
	id, err := parsePathUUID(r, "id")
	if err != nil {
		writeError(w, r, err)
		return
	}
	v, err := s.req.Get(r.Context(), reqActor(p), id)
	if err != nil {
		writeError(w, r, err)
		return
	}
	writeJSON(w, http.StatusOK, v)
}

func (s *Server) applyTransition(w http.ResponseWriter, r *http.Request, action request.Action, payload request.Payload) {
	id, err := parsePathUUID(r, "id")
	if err != nil {
		writeError(w, r, err)
		return
	}
	v, err := s.req.Apply(r.Context(), id, action, reqActor(principal(r)), payload)
	if err != nil {
		writeError(w, r, err)
		return
	}
	writeJSON(w, http.StatusOK, v)
}

func (s *Server) handleCancelRequest(w http.ResponseWriter, r *http.Request) {
	s.applyTransition(w, r, request.ActionCancel, request.Payload{})
}

func (s *Server) handleDeclineRequest(w http.ResponseWriter, r *http.Request) {
	var in struct {
		ReasonCode string `json:"reasonCode"`
		Note       string `json:"note"`
	}
	if err := decodeOptionalBody(r, &in); err != nil {
		writeError(w, r, err)
		return
	}
	s.applyTransition(w, r, request.ActionDecline, request.Payload{DeclineReasonCode: in.ReasonCode, DeclineNote: in.Note})
}

func (s *Server) handleClaimRequest(w http.ResponseWriter, r *http.Request) {
	s.applyTransition(w, r, request.ActionClaim, request.Payload{})
}

func (s *Server) handleCosignRequest(w http.ResponseWriter, r *http.Request) {
	s.applyTransition(w, r, request.ActionCosign, request.Payload{})
}

func (s *Server) handleLaunchRequest(w http.ResponseWriter, r *http.Request) {
	s.applyTransition(w, r, request.ActionLaunch, request.Payload{})
}

func (s *Server) handleResultRequest(w http.ResponseWriter, r *http.Request) {
	var in struct {
		Status      string `json:"status"`
		TxnRef      string `json:"txnRef"`
		RawResponse string `json:"rawResponse"`
	}
	if err := decodeOptionalBody(r, &in); err != nil {
		writeError(w, r, err)
		return
	}
	s.applyTransition(w, r, request.ActionResult, request.Payload{
		Status: in.Status, TxnRef: in.TxnRef, RawResponse: in.RawResponse,
	})
}

func (s *Server) handleConfirmRequest(w http.ResponseWriter, r *http.Request) {
	var in struct {
		WentThrough *bool  `json:"wentThrough"`
		TxnRef      string `json:"txnRef"`
	}
	if err := decodeOptionalBody(r, &in); err != nil {
		writeError(w, r, err)
		return
	}
	s.applyTransition(w, r, request.ActionConfirm, request.Payload{WentThrough: in.WentThrough, TxnRef: in.TxnRef})
}

func (s *Server) handleReleaseRequest(w http.ResponseWriter, r *http.Request) {
	s.applyTransition(w, r, request.ActionRelease, request.Payload{})
}
