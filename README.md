# ParivaarPay

Family-approved UPI payments for elderly parents — with scam-risk signals.

> "Your parents scan, you pay — and no scammer can get in between."

Parents scan a shop QR and say the amount; the parent's phone cannot move money. A family approver sees the request with plain-language risk context, pays from their own UPI app, and the parent's phone confirms in their language.

**Status:** Backend M1a in progress — foundations, schema and risk engine v1 are in place and tested. See `docs/PRODUCT.md`.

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

Troubleshooting Docker CLI on PATH: add
`C:\Users\<you>\AppData\Local\Programs\DockerDesktop\resources\bin` to PATH (the dev script already does).

## Planned layout
```
backend/
  cmd/api/            HTTP server
  cmd/migrate/        embedded migration runner (golang-migrate + iofs)
  db/migrations/      0001_init (PRODUCT §10 + BACKEND §5 fixes)
  internal/
    platform/         config, db, clock, ids
    httpapi/          chi router, problem+json
    risk/             risk-v1 engine + fixture tests
    auth/ family/ invite/ request/ realtime/ push/ audit/  (next)
fixtures/risk/        shared risk-engine test vectors (12 cases)
infra/docker-compose.yml
docs/                 spec, review, backend contract, ADRs, api/, testing/
```

## What works today
- `GET /healthz` (liveness) and `GET /readyz` (DB ping)
- Postgres schema applied via `0001_init` (all tables, constraints, partial indexes, cascades)
- `risk-v1` engine: additive scoring clamped [0,100], hard RED gate for screen-share / long unknown call / international call, `SAVED_SHOP` cannot downgrade gated scam calls, snapshot validation (±2 min freshness), localized reason codes + params; 12 fixtures green.

## Development order
Docs → backend M1a (auth, families, invites, members, admin PIN, shops, audit) → M1b (requests state machine, jobs, WebSocket, push, OpenAPI contract tests) → mobile M2+.
Toolchains and caches must live outside the repo and off `C:` (ADR-010).
