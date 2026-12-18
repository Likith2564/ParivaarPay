package httpapi

import (
	"encoding/json"
	"net/http"

	"github.com/coder/websocket"

	"parivaarpay/internal/apperr"
	"parivaarpay/internal/auth"
	"parivaarpay/internal/family"
	"parivaarpay/internal/realtime"
)

// handleWSTicket implements POST /v1/ws/ticket (D-13): one-time 30 s ticket
// for clients that cannot set an Authorization header on the WebSocket dial.
func (s *Server) handleWSTicket(w http.ResponseWriter, r *http.Request) {
	p := principal(r)
	ticket, expiresAt, err := s.auth.IssueWSTicket(r.Context(), p)
	if err != nil {
		writeError(w, r, err)
		return
	}
	writeJSON(w, http.StatusCreated, map[string]any{"ticket": ticket, "expiresAt": expiresAt})
}

func (s *Server) wsPrincipal(r *http.Request) (auth.Principal, error) {
	if tok, ok := bearerToken(r); ok {
		return s.auth.Authenticate(r.Context(), tok)
	}
	if ticket := r.URL.Query().Get("ticket"); ticket != "" {
		return s.auth.ConsumeWSTicket(r.Context(), ticket)
	}
	return auth.Principal{}, apperr.Unauthorized("UNAUTHENTICATED", "Missing Authorization header or ticket")
}

// handleWS implements GET /v1/ws (D-13). Authentication is via the
// Authorization header or a one-time ?ticket=; a JWT is never accepted in the
// URL.
func (s *Server) handleWS(w http.ResponseWriter, r *http.Request) {
	p, err := s.wsPrincipal(r)
	if err != nil {
		writeError(w, r, err)
		return
	}
	if !p.HasMember {
		writeError(w, r, apperr.Forbidden("FORBIDDEN", "This device has not joined a family"))
		return
	}
	if p.Status != family.StatusActive {
		writeError(w, r, apperr.Forbidden("FORBIDDEN", "Membership is not active"))
		return
	}
	if !s.allow(w, r, rlMemberDefault, "member:"+p.MemberID.String()) {
		return
	}
	var familyVersion int
	if err := s.pool.QueryRow(r.Context(), `SELECT family_version FROM families WHERE id = $1`, p.FamilyID).Scan(&familyVersion); err != nil {
		writeError(w, r, err)
		return
	}
	conn, err := websocket.Accept(w, r, &websocket.AcceptOptions{
		// Native mobile clients do not send browser Origin headers; auth is a
		// bearer token or one-time ticket, never a cookie.
		InsecureSkipVerify: true,
	})
	if err != nil {
		return
	}
	defer func() { _ = conn.CloseNow() }()
	hello := realtime.Event{
		Type:     "hello",
		FamilyID: p.FamilyID,
		Version:  familyVersion,
		Data:     json.RawMessage(`{}`),
	}
	_ = s.hub.Serve(r.Context(), p.FamilyID, p.MemberID, conn, hello)
}
