# ADR-003: Go backend + PostgreSQL

- **Date:** 2026-12-17
- **Status:** Accepted
- **Source:** PRODUCT.md §7.2 ADR-3

## Decision
Go 1.22+ with chi router, pgx v5, sqlc, golang-migrate, coder/websocket, golang-jwt, slog. PostgreSQL 16 as the only stateful dependency (no Redis). Single binary deploy targeting 1 vCPU / 1 GB for 100 families (NFR-06).

## Rationale
- Fast, simple, strong WebSocket support, single binary.
- Ownership and learning value over Firebase-only.
- Postgres row locks + transactions give correct state machine concurrency.

## Consequences
- Single-instance assumptions: in-memory rate limits, advisory-locked jobs; documented in docs/BACKEND.md.
- Rejected: Firebase-only (less ownership), Rust backend (slower to build).
