# Plan Review — PRODUCT.md v1.0 (December 2026)

**Verdict:** The core product thesis and architecture are sound and worth building. **Do not start M1 code until the gaps below are closed** — most are backend correctness/security issues that become expensive to retrofit. Recommended fixes are written into `docs/BACKEND.md` (marked **D-n**) so M1 can be implemented against one unambiguous contract.

Legend: **C** = critical for backend correctness/security, **H** = should fix before M1, **M** = clarify during M1.

---

## 1. Backend flaws found in the spec

### C1. Lock timeout "after launch" is not observable by the server
- §9.6 / §11.1 say a stale `APPROVING` lock becomes `UNCONFIRMED` *if launched*, else back to `PENDING`. The API has no event telling the server the approver actually handed off to a UPI app.
- **Fix (D-7):** add `POST /v1/requests/{id}/launch` (lock holder only) recording `launched_at`; lock-timeout job uses it to choose `UNCONFIRMED` vs `PENDING`. Approver app calls it immediately before starting the UPI intent.

### C2. Removal "revokes the device" bricks family switching
- `F-FAM-06` + §12.4 #2 say removing a `PROTECTED` member revokes that device's tokens immediately, and to move families the admin removes them first. If `devices.revoked_at` is set, the device can never re-authenticate and join the new family.
- **Fix (D-4):** distinguish *token revocation* (bump member/device `token_version` + revoke refresh tokens; reversible by re-auth/re-invite) from *device ban* (`revoked_at`, only for compromise/lost device; admin action). Removed members have tokens invalidated; the device key stays registrable.

### C3. Stateless 15-min JWT contradicts "immediate" revocation / role changes
- `F-FAM-06`, role changes and admin transfer must take effect immediately, but claims (`role`, `fid`, `mid`) live in the access token for 15 min.
- **Fix (D-3):** auth middleware loads membership + device status from DB (or a short-TTL cache with explicit invalidation on mutations) on every request and checks `token_version`; JWT is identity proof, authorization comes from current DB state.

### C4. Missing auth tables / flows
- No table stores challenge nonces (single-use, TTL, replay). No refresh-token family/replacement tracking for reuse detection. No API endpoints exist for **admin transfer**, **admin recovery**, **leave family**, **member profile/locale update** (`F-I18N-03` says admin can change parent's language remotely), or **GET safety events** (Family "Safety alerts" screen), even though audit events and product rules reference them.
- **Fix:** see `docs/BACKEND.md` §2, §4, §6 (new tables + endpoints).

### C5. Risk scoring can downgrade a RED scam to YELLOW
- Pure additive scoring: unknown call active +30, long >30 min +20, **saved shop −20** ⇒ 30 = YELLOW. A tampered QR sticker at a known shop during a scam call would be less alarming than intended. Also score clamping at 0 is unspecified, and cold-start for `AMOUNT_UNUSUAL` (median of <5 payments) is undefined.
- **Fix (D-8):** additive score clamped `[0,100]`, plus a **hard gate**: if any of `SCREEN_SHARE_APP`, `UNKNOWN_CALL_LONG` (>10 min), `WHATSAPP_UNKNOWN_CALL` + long, or `INTERNATIONAL_CALL` is present, level is ≥ RED regardless of negative rules (negative rules still shown/score-adjusted for history but cannot drop below RED). Define `AMOUNT_UNUSUAL` needs ≥5 PAID requests in 30 days, skips otherwise; `NEW_PAYEE`/history rules count only `PAID` requests.

### C6. Risk snapshot is trusted + goes stale
- Snapshot is client-supplied (clock, duration, booleans) and evaluated only at creation; approver may see a 10-minute-old snapshot while parent is still on the call.
- **Fix (D-9):** server validates schema bounds, rejects `capturedAt` outside ±2 min skew, treats missing/garbled fields as `UNKNOWN`; approval card shows snapshot age; optional v1.1 re-evaluation on `GET /requests/{id}` is out of scope but documented as a known limitation.

### C7. No rate limiting anywhere
- Unauthenticated `/v1/devices`, `/v1/auth/challenge`, `/v1/auth/token`, invite redeem and `verify-admin-pin` (4–6 digit PIN!) are brute-forceable / DB-spammable. Admin PIN lockout (§12.4 #5) is only one control.
- **Fix (D-6):** per-IP + per-device + per-member token buckets in-memory (single instance per NFR-06) with explicit limits; PIN verification Argon2id hash + 5-attempt/15-min lockout persisted, constant-time compare, uniform error timing.

### H1. Co-sign (`F-APR-07`) is under-specified
- Schema has one `cosigned_by` column; no `cosign_required` snapshot on the request; unclear whether cosign happens before or after claim, who may cosign (not requester, not lock holder), or what happens when the threshold changes after creation.
- **Fix (D-10):** rules threshold evaluated at creation and stored as `cosign_required`; any ACTIVE APPROVER other than requester/lock holder may cosign a `PENDING` request once; claim requires `cosign_required = false OR cosigned_by IS NOT NULL`; cosign itself is only possible while `PENDING`.

### H2. Timeouts have holes
- `expires_at` (10 min) vs claim lock (5 min) can collide; expiry job must never expire non-`PENDING` rows; `UNCONFIRMED` never expires; decline after claim undefined; `APPROVING → DECLINED` missing.
- **Fix (D-7):** `expires_at` only applies to `PENDING`; `APPROVING` lock TTL 5 min measured from `locked_at`; `UNCONFIRMED` auto-`FAILED` after 24 h (no money moved if unconfirmed or reconcilable); lock holder may release lock (`APPROVING → PENDING`) or decline while not launched (`APPROVING → DECLINED`), once launched only result/confirm paths apply.

### H3. Idempotency scope is inconsistent
- §9.1 says every mutating endpoint accepts `Idempotency-Key`, but only `payment_requests` has storage. Same key + different body behaviour unspecified.
- **Fix (D-5):** generic `idempotency_keys` table `(family_id/member_id, endpoint, key)` storing request hash + response status/body for 24 h; replay with same hash returns stored response; different hash → `409 IDEMPOTENCY_KEY_REUSED`. Mandatory on `POST /v1/requests`, `POST /v1/invites`, `POST /v1/fraud-reports`; optional elsewhere (state machine endpoints are naturally guarded by version/locks).

### H4. Refresh token reuse detection vs. network retries
- Concurrent refresh (e.g., retry after timeout) signs a valid rotated token reused → device revoked. Also schema lacks chain link.
- **Fix (D-4):** add `replaced_by UUID`; on reuse of a rotated token within a 60 s grace window return/store the same new pair (single-flight) without revoking; outside grace revoke device's token family and notify admin. Reuse of a revoked/old token always revokes.

### H5. Admin PIN / recovery code hashing and token design missing
- `verify-admin-pin` returns "short-lived unlock token" but claim format/scope/TTL unspecified. Hash algorithm unspecified for PIN (weak 4–6 digits!) and recovery code.
- **Fix (D-11):** Argon2id for PIN (memory 64 MB, t=2, p=1) and recovery code; unlock token = JWT `aud=admin-unlock`, `mid`, `fid`, 5 min TTL, `jti` single-use for sensitive actions; PIN lockout stored in `family_rules`/`admin_pin_attempts`.

### H6. Decline reason is code vs text contradiction
- API says `{reasonCode}`, schema has `decline_reason TEXT`, `F-APR-03` says optional reason spoken to parent.
- **Fix (D-12):** `decline_reason_code` (enum, localized client-side) + optional `decline_note` visible only to approvers/admin, never spoken to parent.

### H7. WebSocket auth & event versioning
- Token in query string leaks into logs/proxies. `version` per event only meaningful per entity.
- **Fix (D-13):** authenticate WS via `Authorization: Bearer` header (OkHttp/Ktor clients can set headers) or one-time ticket `POST /v1/ws/ticket`; if header unsupported fall back to first-message auth, never URL. `version` is per entity (`request.version`, or family-level `family_version` incremented for membership/rules).

### H8. Data model omissions
- Missing: `auth_challenges`, `idempotency_keys`, `admin_transfers`, `recovery_requests`, `cosign_required`, `launched_at`, `locked_at`, `decline_reason_code`, `denied` refresh chain, `devices.token_version`, `members.token_version`, `shops` photo storage story (local vs server), cascade rules for hard-delete, `safety_events` list pagination, `fraud_reports` details, DB constraints (`risk_score BETWEEN 0 AND 100`), `audit_log.actor_id` on delete (use `ON DELETE SET NULL` or no FK).
- **Fix:** SQL addendum in `docs/BACKEND.md` §5.

### H9. Signature and crypto encoding unspecified
- `nonce|deviceId` signing needs exact encoding: ECDSA P-256 + SHA-256, signature format DER (Android JCA default) or raw r||s (CryptoKit). Specify DER for register/challenge verification both platforms.
- **Fix (D-2):** defined in `docs/BACKEND.md` §2.

### H10. Push / offline / ops
- No FCM topic/device-token invalidation handling detail, no `/metrics` protection, health endpoints unauthenticated (good, NFR-07). Single-instance assumption for in-memory rate limit and job locks should be explicit with `pg_advisory_lock`. Add runbook.

### H11. Saved-shop photo storage not specified
- `shops.photo_url` needs a storage decision (server object storage adds ops/privacy burden). **Recommendation:** store photos on-device only; server stores no photo, `photo_url` removed from v1 API. Admin/parent device shares room via family? DECISION NEEDED — recommended: local-only v1.

### H12. Android API 29 compatibility details
- `TelephonyCallback` is API 31+; API 29–30 needs `PhoneStateListener`. `ROLE_CALL_SCREENING` is API 29+ (ok). Note in mobile docs; not a backend blocker.

### M-series / plan-level
- **M0 spikes need real devices & UPI apps**; backend M1 does not depend on them except QR/risk fixtures — safe to do backend docs+M1 first, but do not ship mobile UI before Spike A result (R1). Keep fallback copy-VPA design.
- **OpenAPI-first:** define `docs/api/openapi.yaml` before handlers; add `oapi-codegen` (types + strict server optional) or hand-written chi handlers + contract test. Pick one and stick to it.
- **CI disk note:** toolchains (Go, JDK, Android SDK, Gradle caches, Go module cache) should NOT live inside `D:\ParivaarPay`; install under e.g. `D:\devtools\...` and point `GOPATH/GOMODCACHE/GOCACHE`, `GRADLE_USER_HOME`, Android SDK root there. Nothing installed in this pass.
- **Milestone estimate:** M1 is heavy (auth crypto + membership state + transfer/recovery + request machine + risk + OpenAPI + jobs). Split M1 into M1a (foundations/auth/family/invites) and M1b (requests/risk/jobs/ws) as in `docs/BACKEND.md` §9.
- **Spec self-consistency:** §12.4 #4 recovery and #3 transfer need endpoints & tables (C4); §13 notifications matrix consistent with events; `shops` write rule says admin write/member read but `F-SHOP-01` says photo taken by parent/admin — clarify who may create (admin only v1, or admin + protected via Maa flow). Recommend admin-only writes in v1.

---

## 2. What is already good
- Non-custodial design (ADR-1) — no licence, PIN never seen, legally simple.
- Threat model correctly identifies invite hijack and closes it with admin confirmation + protected lock-in.
- On-device signal derivation + explainable versioned risk engine with fixtures is the right call.
- State machine with DB row locks + versions + idempotency is the right backend concurrency model.
- Privacy retention rules and audit event list are concrete.
- Feature flags + ADB distribution for restricted permissions is realistic for pilot.

## 3. Go / no-go
**Go** for backend-first execution, after adopting fixes C1–C7, H1–H10 (documented in `docs/BACKEND.md`). Docs are now in place; next step is `docs/api/openapi.yaml` + M1 implementation with tests first.
