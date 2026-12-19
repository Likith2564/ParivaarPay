# Docs index

| File | Purpose |
|---|---|
| `PRODUCT.md` | Product & architecture spec v1.0 (product source of truth) |
| `PLAN-REVIEW.md` | Flaws found in the spec v1.0, severity, fixes |
| `BACKEND.md` | Authoritative backend contract (D-1..D-18); wins on ambiguity |
| `adr/ADR-001..008` | Architecture decisions from PRODUCT.md §7.2 |
| `adr/ADR-009` | Backend contract hardening before M1 |
| `adr/ADR-010` | Backend-first execution; toolchains outside repo/off C: |
| `api/openapi.yaml` | REST API contract (M1a + M1b: devices, auth, families, requests/risk, safety, fraud, WS tickets) |
| `../.github/workflows/ci.yml` | CI: backend race tests + Postgres 16 + OpenAPI + lint; mobile i18n guard, tests and debug APK |
| `testing/upi-compat-matrix.md` | Per-UPI-app behaviour matrix — fill from M0 Spike A on physical devices |
| `testing/m2-device-checklist.md` | Manual M2 two-device checklist (₹1 payment exit gate, `[VERIFY]` items) |
| `../fixtures/qr/README.md` | Golden QR parser vectors and how to add real BharatQR samples |

## Reading order
1. PRODUCT.md §1–§3 (what/why)
2. PLAN-REVIEW.md (what was wrong)
3. BACKEND.md (what to build, exactly)
4. CLAUDE.md / AGENTS.md (rules)
