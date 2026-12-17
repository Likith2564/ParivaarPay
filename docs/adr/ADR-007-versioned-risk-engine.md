# ADR-007: Versioned rule-based risk engine with shared fixtures

- **Date:** 2026-12-17
- **Status:** Accepted
- **Source:** PRODUCT.md §7.2 ADR-7; docs/BACKEND.md §8 (D-8)

## Decision
Rule-based deterministic engine (`risk-v1`) computed server-side with history supplied by DB. Score additive points clamped [0,100], with hard gate: screen-share app, unknown/WhatsApp long call (>10 min) or international call forces level RED regardless of negative rules (e.g. saved shop). Reasons travel as codes + params and are rendered client-side in the viewer's language. Shared JSON fixtures in `fixtures/risk/` must pass in Go (and future Rust core).

## Rationale
- Explainable to approvers; testable; portable.
- Avoids ML in absence of training data.

## Consequences
- Tuning points/thresholds in config, engine version stored on each request.
- Rejected: ML model (no data, unexplainable).
