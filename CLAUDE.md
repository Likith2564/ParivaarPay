# CLAUDE.md

## Project
ParivaarPay: family-approved UPI payments for elderly parents with scam-risk signals.
- Product/architecture spec: `docs/PRODUCT.md` (product source of truth).
- Backend contract: `docs/BACKEND.md` (wins on any ambiguity; decisions D-1..D-18).
- Plan review / open issues: `docs/PLAN-REVIEW.md`.
- ADRs: `docs/adr/`.

Read the relevant sections before coding.

## Hard rules
- The app never handles money, UPI PINs, or bank APIs. Payments only via `upi://pay` intents (ADR-001).
- No Accessibility API usage. No uploading contacts, call logs, or notification contents.
- Money is integer paise everywhere (`int64` Go / `Long` Kotlin / `BIGINT` SQL). Never floats.
- All user-facing strings via resources; risk reasons and decline reasons are codes + params, rendered client-side.
- Request status changes only through the state machine in `backend/internal/request` (see `docs/BACKEND.md` §4). No direct UPDATEs of `payment_requests.status` elsewhere.
- Do not weaken membership rules in PRODUCT.md §12.4 or the auth/revocation rules in `docs/BACKEND.md` §2.
- Authorization is DB-backed every request (role/status/token_version); never trust JWT claims alone.
- Never log VPAs, payee names, amounts, display names, tokens or PINs at info level.
- Do not install toolchains, SDKs, skills or dependency caches into the repo directory (`D:\ParivaarPay`) or `C:`. Use `D:\devtools\...` for tools and caches (ADR-010). Never commit `google-services.json`, `.env`, or secrets.
- Every mutating endpoint: `Idempotency-Key` where `docs/BACKEND.md` D-5 requires it; errors are RFC 7807 problem+json with stable `code`.

## Layout
`backend/` (Go, chi, pgx, sqlc, golang-migrate) · `mobile/` (Kotlin, Compose Multiplatform) · `fixtures/` (shared test vectors) · `docs/` · `infra/`

## Commands (to be created in M0/M1a)
`make up | make migrate | make sqlc | make test | make run`
`./gradlew :androidApp:installDebug | ./gradlew :shared:allTests`

## Workflow
- Backend-first: complete M1a then M1b (docs/BACKEND.md §9) before mobile core flow.
- Write/extend tests first for domain logic (state machine table tests, risk fixtures, auth signature verification).
- Reference requirement IDs and decision IDs (e.g. `feat(request): claim lock (F-APR-06, D-7)`) in commits.
- When unsure about an Android/UPI behaviour marked `[VERIFY]`, stop and ask rather than guessing.
- Update `docs/api/openapi.yaml` with any API change; keep ADRs current.
- Do not run package/toolchain installs without asking.
