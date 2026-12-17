# ADR-004: FCM for push notifications

- **Date:** 2026-12-17
- **Status:** Accepted
- **Source:** PRODUCT.md §7.2 ADR-4

## Decision
Firebase Cloud Messaging HTTP v1 via Firebase Admin Go SDK. Data-only messages so the app controls display and localization. High priority only for new request (approvers), request result (parent), safety alerts (approvers).

## Rationale
- Only reliable way to wake Android devices; iOS via APNs through FCM later.

## Consequences
- FCM token lifecycle (register/refresh/drop invalid tokens) handled server-side (see docs/BACKEND.md).
- Push is notification-only; Postgres/WS remain source of truth.
- Rejected: polling only (battery, latency).
