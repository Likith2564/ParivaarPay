# ADR-001: Payments via `upi://pay` intents — never touch money

- **Date:** 2026-12-17
- **Status:** Accepted
- **Source:** PRODUCT.md §7.2 ADR-1

## Decision
The app never holds funds, never sees a UPI PIN, and never integrates with banks or NPCI. The approver launches a prefilled `upi://pay?...` intent in their own licensed UPI app and reports the result back to the backend.

## Rationale
- No TPAP/PSP licence or bank partnership needed.
- PIN remains in licensed apps; legally simple.
- Parent's device cannot move money by design, which is the core scam defense.

## Consequences
- Result depends on UPI apps returning data; fallback is `UNCONFIRMED` + manual confirm, and a copy-UPI-ID flow.
- No auto-pay possible in this architecture (see PRODUCT.md §2.2 NG3).
- P2P collect requests (discontinued by NPCI 1 Oct 2025) are not used.
