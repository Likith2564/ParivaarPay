# ParivaarPay

Family-approved UPI payments for elderly parents — with scam-risk signals.

> "Your parents scan, you pay — and no scammer can get in between."

Parents scan a shop QR and say the amount; the parent's phone cannot move money. A family approver sees the request with plain-language risk context, pays from their own UPI app, and the parent's phone confirms in their language.

**Status:** Backend M1 (M1a + M1b) and M3 realtime/push backend done; mobile M2 core flow and M3 realtime/push (foreground WebSocket, FCM data messages, durable outbox/idempotency, lock UI) implemented (Kotlin/Compose Multiplatform, Android). Device-gated exit criteria (real ₹1 payment across two phones, paid screen <3 s, app-killed push) and M0 spikes A/B/C remain manual — see `docs/testing/m2-device-checklist.md` and `docs/testing/upi-compat-matrix.md`. See `docs/PRODUCT.md` and `docs/BACKEND.md`.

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
.\scripts\dev.ps1 mobile-test # i18n guard + :shared:allTests + :composeApp:testDebugUnitTest
.\scripts\dev.ps1 mobile-apk  # :androidApp:assembleDebug
.\scripts\dev.ps1 mobile-install # install debug build on a connected phone
```
`make` targets exist for CI/Linux (`make up migrate run test mobile-test mobile-apk`).
CI (`.github/workflows/ci.yml`) runs `go test -race ./...` against Postgres 16 plus `golangci-lint`; the `mobile` job runs the i18n guard, shared/composeApp tests and the debug APK build. `-race` needs cgo/gcc so it runs in CI, not on this Windows machine.
`golangci-lint` lives outside the repo at `D:\devtools\golangci-lint` (ADR-010).

Mobile toolchain (installed outside the repo, ADR-010): JDK 21 at
`D:\devtools\jdk-21.0.13.1+2`, Android SDK at `D:\devtools\android-sdk`,
Gradle/Android caches at `D:\devcaches\{gradle,android}`. `mobile-env` prints
the variables; `mobile-test` sets them for you. Debug builds default to
`http://10.0.2.2:8080` (emulator loopback) and allow cleartext; use
`http://<PC-LAN-IP>:8080` for physical phones. Release builds require HTTPS.
Metrics: set `METRICS_TOKEN` for protected `GET /metrics` on the main listener, or `METRICS_ADDR` for a separate metrics bind (both empty disables it).
Push: set `FCM_SERVICE_ACCOUNT_JSON` (inline service-account JSON) or `FCM_SERVICE_ACCOUNT_FILE` (path) to send real FCM HTTP v1 data messages; leave both empty to use the in-process stub. On Android, provide Firebase options to the mobile build via Gradle properties/env (`parivaarpay.firebase.*` -> BuildConfig) - no `google-services.json` is committed.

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
fixtures/qr/          golden QR parser vectors + real-sample instructions
mobile/
  shared/             KMP core: money, QR/UPI parsing, API client, repositories, guards
  composeApp/         Compose Multiplatform UI, theme, i18n, ViewModels (UDF)
  androidSafety/      neutral on-device safety snapshot + permission flags
  androidApp/         Android host: MainActivity, scanner, UPI chooser, keystore auth, encrypted session
infra/docker-compose.yml
docs/                 spec, review, backend contract, ADRs, api/, testing/
.github/workflows/    CI (race tests + Postgres 16, golangci-lint, mobile tests + APK)
```

## What works today
- M1a: device key auth (challenge/token/refresh with reuse grace), families, invites, members/roles, admin PIN + unlock, admin transfer/recovery, shops, audit, rate limits.
- M1b: payment requests state machine (claim lock, co-sign, launch, result/confirm/release, expiry jobs), `risk-v1` scoring + hard gate + snapshot validation, idempotency, safety events, fraud reports, outbox → WebSocket hub + push, one-time WS tickets, push-token registration, retention cleanup.
- M3 backend: real FCM HTTP v1 sender (service-account OAuth, retries, invalid-token cleanup) with routing matrix/priorities per PRODUCT §13, push metrics, `requesterId`/`lockHolderId` in `request.updated`.
- M2/M3 mobile: mode selection, admin setup, invite + confirm, Maa home/scan/amount/waiting, Family requests/approval, UPI launch + result, Paid/Not-paid screens; foreground WebSocket with reconnect + REST refetch, FCM data-message handling and push-token upload, durable outbox with stable idempotency keys, and lock holder UI ("<name> is paying"). Push notifications are data-only and localized on-device.
- `GET /healthz`, `GET /readyz`, optional protected `GET /metrics` (PII-free counters incl. push sent/failures and outbox delivered), graceful WebSocket drain.
- OpenAPI 3.0.3 contract (`docs/api/openapi.yaml`) validated by `internal/httpapi/openapi_test.go`.

## Development order
Docs → backend M1a → M1b → mobile M2+ (Kotlin/Compose Multiplatform; M0 device spikes for UPI intents/QR/call screening still pending).
Toolchains and caches must live outside the repo and off `C:` (ADR-010).
