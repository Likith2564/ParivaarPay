# AGENTS.md

See `CLAUDE.md` for project rules — it applies to all coding agents. Summary:

- Read `docs/PRODUCT.md` (product source of truth), `docs/BACKEND.md` (authoritative backend contract, D-1..D-18), `docs/PLAN-REVIEW.md`, and relevant `docs/adr/*`.
- Never handle money, UPI PINs or bank APIs; payments only via `upi://pay` intents.
- No Accessibility API usage; on-device signal derivation only.
- Money is integer paise everywhere.
- State transitions only via `backend/internal/request`; DB-backed authorization every request.
- No installs of toolchains/SDKs/skills/caches inside the repo (`D:\ParivaarPay`) or on `C:`; use `D:\devtools\...` (ADR-010). Ask before installing anything.
- Backend-first: M1a then M1b per `docs/BACKEND.md` §9, tests first, OpenAPI kept in sync.
