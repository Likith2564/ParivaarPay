# ADR-006: On-device signal derivation only

- **Date:** 2026-12-17
- **Status:** Accepted
- **Source:** PRODUCT.md §7.2 ADR-6; docs/BACKEND.md D-9

## Decision
Call state, contacts lookup, usage stats and notification data are processed on the parent's phone. Only the derived `SafetySnapshot` (booleans, durations, coarse caller country/168-verified flag, optional masked number) leaves the device and is attached to a request or safety event. Server validates snapshot schema and freshness (±120 s).

## Rationale
- Privacy: contacts, call logs and notification contents never leave the phone.
- Reduces policy and breach risk.

## Consequences
- Signal quality depends on granted permissions; missing permissions are shown to approvers as "Safety checks limited".
- Snapshot is a point-in-time capture; staleness is shown to approvers (re-evaluation is a future enhancement).
