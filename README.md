# ParivaarPay

Family-approved UPI payments for elderly parents — with scam-risk signals.

> "Your parents scan, you pay — and no scammer can get in between."

Parents scan a shop QR and say the amount; the parent's phone cannot move money. A family approver sees the request with plain-language risk context, pays from their own UPI app, and the parent's phone confirms in their language.

**Status:** Backend M1 complete (M1a + M1b) — device auth, family lifecycle, payment requests/risk state machine, safety/fraud, WebSocket/outbox/push, OpenAPI contract and CI in place. Next: M2 mobile core flow. See `docs/PRODUCT.md` and `docs/BACKEND.md`.

## Documentation
- [`docs/PRODUCT.md`](docs/PRODUCT.md) — product & architecture spec (source of truth)
- [`docs/PLAN-REVIEW.md`](docs/PLAN-REVIEW.md) — gaps found in the spec and recommended fixes
- [`docs/BACKEND.md`](docs/BACKEND.md) — authoritative backend contract (auth, state machine, risk, API, schema, jobs)
- [`docs/adr/`](docs/adr/) — architecture decision records (ADR-001 … ADR-010)
- [`CLAUDE.md`](CLAUDE.md) / [`AGENTS.md`](AGENTS.md) — rules for coding agents

## Local development (this machine)
Toolchains live outside the repo to keep `D:\ParivaarPay` clean and `C:` free:
- Go 1.27.5 → `D:\devtools\go` (caches/temp in `D:\devcaches\...`)
- Docker Desktop (installed per-user under `%LOCALAPPDATA%\Programs\DockerDesktop`) runs Postgres 16
- `.env` (gitignored) holds the local `DATABASE_URL` and `JWT_ED25519_SEED`; copy from `.env.example`

```powershell
.\scripts\dev.ps1 up          # start Postgres 16 container (infra/docker-compose.yml)
.\scripts\dev.ps1 migrate     # apply embedded SQL migrations
.\scripts\dev.ps1 run         # run API on :8080
.\scripts\dev.ps1 test        # go test ./... (backend)
```
`make` targets exist for CI/Linux (`make up migrate run test`).
CI (`.github/workflows/ci.yml`) runs `go test -race ./...` against Postgres 16 plus `golangci-lint`; `-race` needs cgo/gcc so it runs in CI, not on this Windows machine.
`golangci-lint` lives outside the repo at `D:\devtools\golangci-lint` (ADR-010).
Metrics: set `METRICS_TOKEN` for protected `GET /metrics` on the main listener, or `METRICS_ADDR` for a separate metrics bind (both empty disables it).

Troubleshooting Docker CLI on PATH: add
`C:\Users\<you>\AppData\Local\Programs\DockerDesktop\resources\bin` to PATH (the dev script already does).

## Layout
```
backend/
  cmd/api/            HTTP server (scheduler, outbox dispatcher, WS hub, graceful drain)
  cmd/migrate/        embedded migration runner (golang-migrate + iofs)
  db/migrations/      0001_init, 0002_refresh_grace, 0003_ws_tickets
  internal/
    platform/         config, db, clock, ids, pagination, ratelimit
    httpapi/          chi router, problem+json, handlers, metrics, middleware
    risk/             risk-v1 engine + fixture tests
    auth/ family/ request/ safety/ realtime/ push/ outbox/ metrics/ jobs/ idem/
fixtures/risk/        shared risk-engine test vectors (12 cases)
infra/docker-compose.yml
docs/                 spec, review, backend contract, ADRs, api/, testing/
.github/workflows/    CI (race tests + Postgres 16, golangci-lint)
```

## What works today
- M1a: device key auth (challenge/token/refresh with reuse grace), families, invites, members/roles, admin PIN + unlock, admin transfer/recovery, shops, audit, rate limits.
- M1b: payment requests state machine (claim lock, co-sign, launch, result/confirm/release, expiry jobs), `risk-v1` scoring + hard gate + snapshot validation, idempotency, safety events, fraud reports, outbox → WebSocket hub + push stub, one-time WS tickets, push-token registration, retention cleanup.
- `GET /healthz`, `GET /readyz`, optional protected `GET /metrics` (PII-free counters), graceful WebSocket drain.
- OpenAPI 3.0.3 contract (`docs/api/openapi.yaml`) validated by `internal/httpapi/openapi_test.go`.

## Development order
Docs → backend M1a → M1b → mobile M2+ (Kotlin/Compose Multiplatform; M0 device spikes for UPI intents/QR/call screening still pending).
Toolchains and caches must live outside the repo and off `C:` (ADR-010).
