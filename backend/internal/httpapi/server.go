// Package httpapi owns HTTP handlers, middleware and problem+json error mapping.
// Domain errors never know about HTTP (docs/BACKEND.md §1, §6).
package httpapi

import (
	"log/slog"
	"net"
	"net/http"
	"time"

	"github.com/go-chi/chi/v5"
	"github.com/go-chi/chi/v5/middleware"
	"github.com/jackc/pgx/v5/pgxpool"

	"parivaarpay/internal/auth"
	"parivaarpay/internal/family"
	"parivaarpay/internal/metrics"
	"parivaarpay/internal/outbox"
	"parivaarpay/internal/platform/clock"
	"parivaarpay/internal/platform/ratelimit"
	"parivaarpay/internal/push"
	"parivaarpay/internal/realtime"
	"parivaarpay/internal/request"
	"parivaarpay/internal/safety"
)

type Deps struct {
	Pool           *pgxpool.Pool
	Logger         *slog.Logger
	Clock          clock.Clock
	Tokens         *auth.TokenService
	BaseURL        string
	TrustedProxies []string // CIDRs; X-Forwarded-For honored only from these (D-6)
	Hub            *realtime.Hub
	Push           push.Sender
	Outbox         *outbox.Dispatcher
	Metrics        *metrics.Registry // optional; a fresh registry is created when nil
	MetricsToken   string            // when non-empty, GET /metrics is registered on the main router

	// Android App Links verification + invite landing page.
	AndroidPackageName string
	AndroidCertSHA256  []string
}

type Server struct {
	pool    *pgxpool.Pool
	log     *slog.Logger
	clk     clock.Clock
	tokens  *auth.TokenService
	auth    *auth.Service
	fam     *family.Service
	req     *request.Service
	safety  *safety.Service
	hub     *realtime.Hub
	push    push.Sender
	outbox  *outbox.Dispatcher
	lim     *ratelimit.Limiter
	metrics *metrics.Registry
	trusted []*net.IPNet
	baseURL string

	androidPackage string
	androidCerts   []string
}

const (
	rlRegisterIP     = "register_ip"
	rlChallengeDev   = "challenge_device"
	rlChallengeIP    = "challenge_ip"
	rlTokenDev       = "token_device"
	rlTokenIP        = "token_ip"
	rlRefresh        = "refresh_token"
	rlRedeemIP       = "redeem_ip"
	rlMemberDefault  = "member_default"
	rlVerifyPinIP    = "verify_pin_ip"
	rlRecoveryIP     = "recovery_ip"
	rlRecoveryDevice = "recovery_device"
	rlSafetyEvents   = "safety_events"
)

func configureLimits(l *ratelimit.Limiter) {
	// D-6 table. Configure(name, burst capacity, refill tokens, window).
	l.Configure(rlRegisterIP, 5, 10, time.Hour)        // POST /v1/devices per IP: 10/h burst 5
	l.Configure(rlChallengeDev, 10, 10, 5*time.Minute) // POST /v1/auth/challenge per device
	l.Configure(rlChallengeIP, 60, 60, 5*time.Minute)  // per IP
	l.Configure(rlTokenDev, 10, 10, 5*time.Minute)     // POST /v1/auth/token per device
	l.Configure(rlTokenIP, 30, 30, 5*time.Minute)      // failed attempts per IP (consumed per attempt)
	l.Configure(rlRefresh, 30, 30, 5*time.Minute)      // POST /v1/auth/refresh per token/device
	l.Configure(rlRedeemIP, 20, 20, time.Hour)         // invite redeem per IP: 20/h burst 20
	l.Configure(rlMemberDefault, 60, 120, time.Minute) // other authenticated endpoints per member
	l.Configure(rlVerifyPinIP, 30, 30, 5*time.Minute)  // verify-admin-pin per IP (persistent lockout in DB)
	l.Configure(rlRecoveryIP, 10, 10, time.Hour)       // auth/recovery per IP (additive protection)
	l.Configure(rlRecoveryDevice, 5, 5, 5*time.Minute) // auth/recovery per device
	l.Configure(rlSafetyEvents, 6, 6, time.Minute)     // POST /v1/safety-events per member: 6/min
}

// timeoutExceptWS applies the API handler timeout while leaving long-lived
// WebSocket upgrades untouched.
func timeoutExceptWS(d time.Duration) func(http.Handler) http.Handler {
	return func(next http.Handler) http.Handler {
		timed := middleware.Timeout(d)(next)
		return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
			if r.URL.Path == "/v1/ws" {
				next.ServeHTTP(w, r)
				return
			}
			timed.ServeHTTP(w, r)
		})
	}
}

func NewRouter(d Deps) http.Handler {
	clk := d.Clock
	if clk == nil {
		clk = clock.System{}
	}
	log := d.Logger
	if log == nil {
		log = slog.Default()
	}
	lim := ratelimit.New(clk.Now)
	configureLimits(lim)
	hub := d.Hub
	if hub == nil {
		hub = realtime.NewHub()
	}
	pusher := d.Push
	if pusher == nil {
		pusher = push.NewStub()
	}
	disp := d.Outbox
	if disp == nil {
		disp = &outbox.Dispatcher{Pool: d.Pool, Clock: clk, Hub: hub, Push: pusher, Logger: log}
	}
	reg := d.Metrics
	if reg == nil {
		reg = metrics.New()
	}
	s := &Server{
		pool:    d.Pool,
		log:     log,
		clk:     clk,
		tokens:  d.Tokens,
		auth:    &auth.Service{Pool: d.Pool, Clock: clk, Tokens: d.Tokens},
		fam:     &family.Service{Pool: d.Pool, Clock: clk, Tokens: d.Tokens, BaseURL: d.BaseURL},
		req:     &request.Service{Pool: d.Pool, Clock: clk},
		safety:  &safety.Service{Pool: d.Pool, Clock: clk},
		hub:     hub,
		push:    pusher,
		outbox:  disp,
		lim:     lim,
		metrics: reg,
		baseURL: d.BaseURL,

		androidPackage: d.AndroidPackageName,
		androidCerts:   d.AndroidCertSHA256,
	}
	if s.androidPackage == "" {
		s.androidPackage = "com.parivaarpay.app"
	}
	for _, c := range d.TrustedProxies {
		if _, n, err := net.ParseCIDR(c); err == nil {
			s.trusted = append(s.trusted, n)
		}
	}

	r := chi.NewRouter()
	r.Use(middleware.RequestID)
	r.Use(s.observeMetrics)
	r.Use(middleware.Recoverer)
	r.Use(timeoutExceptWS(15 * time.Second))
	r.Use(accessLog(log))

	if d.MetricsToken != "" {
		mh := NewMetricsHandler(reg, d.MetricsToken)
		r.Method(http.MethodGet, "/metrics", mh)
		r.Method(http.MethodHead, "/metrics", mh)
	}

	r.Get("/healthz", func(w http.ResponseWriter, _ *http.Request) {
		writeJSON(w, http.StatusOK, map[string]string{"status": "ok"})
	})
	r.Get("/readyz", func(w http.ResponseWriter, req *http.Request) {
		ctx := req.Context()
		if err := s.pool.Ping(ctx); err != nil {
			writeProblem(w, http.StatusServiceUnavailable, "NOT_READY", "Database is not reachable")
			return
		}
		writeJSON(w, http.StatusOK, map[string]string{"status": "ready"})
	})

	// Public invite links: Android App Links verification + a tiny landing page
	// so `PUBLIC_BASE_URL/i/<token>` opens the app on phones.
	r.Get("/.well-known/assetlinks.json", s.handleAssetLinks)
	r.Get("/i/{token}", s.handleInviteLanding)

	r.Route("/v1", func(r chi.Router) {
		// Bootstrap endpoints: unauthenticated but strictly rate limited (D-1, D-6).
		r.Post("/devices", s.handleRegisterDevice)
		r.Post("/auth/challenge", s.handleChallenge)
		r.Post("/auth/token", s.handleExchangeToken)
		r.Post("/auth/refresh", s.handleRefresh)

		// WebSocket upgrade: auth via Authorization header or one-time ?ticket=.
		r.Get("/ws", s.handleWS)

		// Authenticated device (member or pre-membership).
		r.Group(func(r chi.Router) {
			r.Use(s.authenticate, s.memberRateLimit)
			r.Post("/families", s.handleCreateFamily)
			r.Post("/invites/{token}/redeem", s.handleRedeemInvite)
			r.Post("/auth/recovery", s.handleRequestRecovery)
			r.Put("/devices/me/push-token", s.handleSetPushToken)

			// Any family member (pending members may read the family status).
			r.Group(func(r chi.Router) {
				r.Use(s.requireMember)
				r.Get("/families/me", s.handleGetFamily)

				r.Group(func(r chi.Router) {
					r.Use(s.requireActive)
					r.Patch("/families/me/rules", s.requireAdmin(s.handleUpdateRules))
					r.Post("/families/me/admin-transfer", s.requireAdmin(s.handleRequestTransfer))
					r.Post("/families/me/admin-transfer/cancel", s.requireAdmin(s.handleCancelTransfer))
					r.Post("/families/me/delete", s.requireAdmin(s.handleDeleteFamily))
					r.Post("/invites", s.requireAdmin(s.handleCreateInvite))
					r.Post("/auth/recovery/{id}/cancel", s.requireAdmin(s.handleCancelRecovery))
					r.Post("/members/{id}/confirm", s.requireAdmin(s.handleConfirmMember))
					r.Patch("/members/{id}", s.handleUpdateMember)
					r.Delete("/members/{id}", s.handleRemoveMember)
					r.Post("/members/{id}/verify-admin-pin", s.handleVerifyAdminPIN)
					r.Get("/shops", s.handleListShops)
					r.Post("/shops", s.requireAdmin(s.handleCreateShop))
					r.Patch("/shops/{id}", s.requireAdmin(s.handleUpdateShop))
					r.Delete("/shops/{id}", s.requireAdmin(s.handleDeleteShop))
					r.Get("/audit", s.requireAdmin(s.handleListAudit))

					// Payment requests state machine (D-5, D-7, D-8, D-9).
					r.Post("/requests", s.handleCreateRequest)
					r.Get("/requests", s.handleListRequests)
					r.Get("/requests/{id}", s.handleGetRequest)
					r.Post("/requests/{id}/cancel", s.handleCancelRequest)
					r.Post("/requests/{id}/decline", s.handleDeclineRequest)
					r.Post("/requests/{id}/claim", s.handleClaimRequest)
					r.Post("/requests/{id}/cosign", s.handleCosignRequest)
					r.Post("/requests/{id}/launch", s.handleLaunchRequest)
					r.Post("/requests/{id}/result", s.handleResultRequest)
					r.Post("/requests/{id}/confirm", s.handleConfirmRequest)
					r.Post("/requests/{id}/release", s.handleReleaseRequest)

					// Safety alerts and fraud reports (PRODUCT §11.4, §5.7).
					r.Post("/safety-events", s.handleCreateSafetyEvent)
					r.Get("/safety-events", requireApproverOrAdmin(s.handleListSafetyEvents))
					r.Patch("/safety-events/{id}/ack", requireApproverOrAdmin(s.handleAckSafetyEvent))
					r.Post("/fraud-reports", s.handleCreateFraudReport)
					r.Get("/fraud-reports", requireApproverOrAdmin(s.handleListFraudReports))

					// Realtime ticket (D-13).
					r.Post("/ws/ticket", s.handleWSTicket)
				})
			})
		})
	})

	r.NotFound(func(w http.ResponseWriter, _ *http.Request) {
		writeProblem(w, http.StatusNotFound, "NOT_FOUND", "Route not found")
	})
	r.MethodNotAllowed(func(w http.ResponseWriter, _ *http.Request) {
		writeProblem(w, http.StatusMethodNotAllowed, "METHOD_NOT_ALLOWED", "Method not allowed")
	})
	return r
}

// observeMetrics records HTTP request counts using chi's route pattern (never
// the raw path or query), so labels cannot contain tokens, VPAs or ids.
func (s *Server) observeMetrics(next http.Handler) http.Handler {
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		ww := middleware.NewWrapResponseWriter(w, r.ProtoMajor)
		next.ServeHTTP(ww, r)
		route := chi.RouteContext(r.Context()).RoutePattern()
		if route == "" {
			route = "unmatched"
		}
		status := ww.Status()
		if status == 0 {
			status = http.StatusOK
		}
		s.metrics.ObserveHTTP(r.Method, route, status)
	})
}

// accessLog logs method, route pattern, status, duration and request id. It
// never logs raw paths (which may contain invite tokens), query strings,
// headers or bodies (which may contain VPAs, PINs or other secrets).
func accessLog(log *slog.Logger) func(http.Handler) http.Handler {
	return func(next http.Handler) http.Handler {
		return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
			start := time.Now()
			ww := middleware.NewWrapResponseWriter(w, r.ProtoMajor)
			next.ServeHTTP(ww, r)
			route := chi.RouteContext(r.Context()).RoutePattern()
			if route == "" {
				route = "unmatched"
			}
			status := ww.Status()
			if status == 0 {
				status = http.StatusOK
			}
			log.Info("http_request",
				"method", r.Method,
				"route", route,
				"status", status,
				"duration_ms", time.Since(start).Milliseconds(),
				"request_id", middleware.GetReqID(r.Context()),
			)
		})
	}
}
