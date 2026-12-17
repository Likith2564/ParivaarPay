# ADR-009: Backend contract hardening before M1

- **Date:** 2026-12-17
- **Status:** Accepted
- **Source:** docs/PLAN-REVIEW.md; docs/BACKEND.md D-1..D-18

## Context
Review of PRODUCT.md v1.0 found gaps that would cause security/correctness bugs if implemented literally: unobservable UPI launch for lock timeout, device removal vs re-join conflict, stateless JWT vs immediate revocation, missing auth/admin-transfer/recovery tables and endpoints, missing rate limiting/idempotency tables, risk scoring able to downgrade a scam call on a saved shop, and ambiguous co-sign/timeout/decline semantics.

## Decision
Adopt `docs/BACKEND.md` as the authoritative backend contract, including:
- `POST /v1/requests/{id}/launch` and lock's `launched_at`.
- DB-backed authorization with token_version, separate device ban vs member removal.
- EdDSA access JWT, single-use hashed challenge nonces, refresh rotation with reuse detection.
- Argon2id for admin PIN and recovery code; persistent PIN lockout.
- Generic idempotency table (mandatory on create request/invite/redeem/fraud/safety events).
- Per-IP/device/member rate limits; 429 with Retry-After.
- risk-v1 hard gate to RED; cold-start rules for AMOUNT_UNUSUAL; clamped scores.
- Migration `0002_backend_spec_fixes.sql` for new tables/columns.
- WebSocket auth via header or one-time ticket, never JWT in URL; transactional outbox events.
- Shops photos local-only in v1.

## Consequences
- PRODUCT.md remains the product source of truth; BACKEND.md wins on ambiguity until PRODUCT.md is updated.
- M1 split into M1a (foundations/auth/family/invites) and M1b (requests/risk/jobs/ws).
