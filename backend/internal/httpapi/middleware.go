package httpapi

import (
	"net"
	"net/http"
	"strings"

	"parivaarpay/internal/apperr"
	"parivaarpay/internal/auth"
	"parivaarpay/internal/family"
)

func (s *Server) authenticate(next http.Handler) http.Handler {
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		tok, ok := bearerToken(r)
		if !ok {
			writeError(w, r, apperr.Unauthorized("UNAUTHENTICATED", "Missing or invalid Authorization header"))
			return
		}
		p, err := s.auth.Authenticate(r.Context(), tok)
		if err != nil {
			writeError(w, r, err)
			return
		}
		next.ServeHTTP(w, r.WithContext(auth.WithPrincipal(r.Context(), p)))
	})
}

func principal(r *http.Request) auth.Principal {
	p, _ := auth.PrincipalFrom(r.Context())
	return p
}

func actorOf(p auth.Principal) family.Actor {
	return family.Actor{MemberID: p.MemberID, FamilyID: p.FamilyID, Role: p.Role}
}

func (s *Server) requireMember(next http.Handler) http.Handler {
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if !principal(r).HasMember {
			writeError(w, r, apperr.Forbidden("FORBIDDEN", "This device has not joined a family"))
			return
		}
		next.ServeHTTP(w, r)
	})
}

func (s *Server) requireActive(next http.Handler) http.Handler {
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if principal(r).Status != family.StatusActive {
			writeError(w, r, apperr.Forbidden("FORBIDDEN", "Membership is pending admin confirmation"))
			return
		}
		next.ServeHTTP(w, r)
	})
}

// requireAdmin is an inline guard for admin-only handlers.
func (s *Server) requireAdmin(next http.HandlerFunc) http.HandlerFunc {
	return func(w http.ResponseWriter, r *http.Request) {
		p := principal(r)
		if p.Role != family.RoleAdmin || p.Status != family.StatusActive {
			writeError(w, r, apperr.Forbidden("FORBIDDEN", "Admin role is required"))
			return
		}
		next(w, r)
	}
}

// memberRateLimit applies the D-6 per-member default bucket to every
// authenticated request.
func (s *Server) memberRateLimit(next http.Handler) http.Handler {
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		p := principal(r)
		key := "device:" + p.DeviceID.String()
		if p.HasMember {
			key = "member:" + p.MemberID.String()
		}
		if ok, retry := s.lim.Allow(rlMemberDefault, key); !ok {
			writeError(w, r, apperr.TooMany(retry))
			return
		}
		next.ServeHTTP(w, r)
	})
}

// allow consumes a named rate-limit bucket and writes 429 if exhausted.
func (s *Server) allow(w http.ResponseWriter, r *http.Request, bucket, key string) bool {
	ok, retry := s.lim.Allow(bucket, key)
	if !ok {
		writeError(w, r, apperr.TooMany(retry))
		return false
	}
	return true
}

// clientIP resolves the caller address. X-Forwarded-For is honored only when
// the direct peer is in TrustedProxies (D-6); walk right-to-left skipping
// trusted hops.
func (s *Server) clientIP(r *http.Request) string {
	host, _, err := net.SplitHostPort(r.RemoteAddr)
	if err != nil {
		host = r.RemoteAddr
	}
	host = strings.TrimSpace(host)
	ip := net.ParseIP(host)
	if ip == nil {
		return host
	}
	if !s.isTrusted(ip) {
		return ip.String()
	}
	xff := r.Header.Get("X-Forwarded-For")
	if xff == "" {
		return ip.String()
	}
	parts := strings.Split(xff, ",")
	for i := len(parts) - 1; i >= 0; i-- {
		p := strings.TrimSpace(parts[i])
		pip := net.ParseIP(p)
		if pip == nil {
			return p
		}
		if !s.isTrusted(pip) {
			return pip.String()
		}
	}
	return ip.String()
}

func (s *Server) isTrusted(ip net.IP) bool {
	for _, n := range s.trusted {
		if n.Contains(ip) {
			return true
		}
	}
	return false
}
