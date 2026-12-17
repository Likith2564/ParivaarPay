# ADR-008: Monorepo

- **Date:** 2026-12-17
- **Status:** Accepted
- **Source:** PRODUCT.md §7.2 ADR-8

## Decision
One repo containing docs, backend, mobile, fixtures, infra and CI per PRODUCT.md §7.4.

## Rationale
- Solo builder; single place for spec, code, tests and fixtures.
- Shared fixtures between Kotlin and Go are trivial.

## Consequences
- Docs are the source of truth; requirement IDs referenced in commits.
- Do not put toolchains or build caches inside the repo (see ADR-010).
