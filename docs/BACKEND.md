# Backend Implementation Spec (authoritative for `backend/`)

Companion to `docs/PRODUCT.md`. Where PRODUCT.md is ambiguous, **this document wins** until PRODUCT.md is updated. Every decision below has an ID (**D-n**) for traceability in commits and code comments.

Stack: Go 1.22+, chi, pgx v5, sqlc, golang-migrate, coder/websocket, golang-jwt v5, slog, PostgreSQL 16. No Redis (single instance, NFR-06).

---

## 1. Principles

- Postgres is the only source of truth. WS and FCM are best-effort notifications.
- All writes that change membership or request state run inside a transaction with `SELECT ... FOR UPDATE` on the aggregate root and increment the entity `version` (requests) / `family_version` (families).
- Time stored UTC, injected `Clock` interface (tests use fake clock). IST conversion is client-side only.
- Money: `int64` paise. Never floats. JSON field names `*_paise`.
- No PII in logs at info level: no VPA, payee name, amount, display name, tokens, PINs. Use IDs only. Error logs at debug may include request id + error class.
- Config via env vars, validated at startup; fail fast. Secrets never logged.

---

## 2. Auth & devices

### D-1 Device registration
- `POST /v1/devices` body: `{publicKey (base64 SPKI or raw uncompressed point), platform: "android"|"ios", model?, osVersion?, appVersion?, locale?}`.
- Store public key as canonical **raw uncompressed P-256 point (65 bytes, 0x04||X||Y)**; reject anything else (no private material, no non-P256). `UNIQUE(public_key)` → duplicate registration returns existing `deviceId` (idempotent) unless device is banned → `403 DEVICE_REVOKED`.
- Bootstrapping the very first call: `POST /v1/devices` and `POST /v1/auth/challenge` and `POST /v1/auth/token` are the only unauthenticated mutating endpoints besides health; all are rate limited (D-6).

### D-2 Challenge & signature
- `POST /v1/auth/challenge {deviceId}` → `{nonce (32 random bytes, base64url), expiresAt (now+120s)}`. Stored hashed (SHA-256) in `auth_challenges` with `device_id`, `expires_at`, `used_at`. One active challenge per device: issuing invalidates prior unused ones. One-time use enforced atomically (`UPDATE ... SET used_at=now() WHERE id=$1 AND used_at IS NULL AND expires_at > now() RETURNING ...`).
- Signature input (identical on Android/JVM and server): message = UTF-8 bytes of `base64url(nonce) + "." + deviceId`; algorithm `SHA256withECDSA`; signature encoding **ASN.1 DER**, base64 standard in JSON. Server verifies with `ecdsa.VerifyASN1`.
- `POST /v1/auth/token {deviceId, nonce, signature}` → verifies unconsumed challenge, device not banned, signature → new refresh token (opaque 32 bytes base64url, stored SHA-256 hash) + access JWT.
- Access JWT: EdDSA (Ed25519 server key, kid in header) or HS256 only if single-instance secret; **choose EdDSA**, key from env (`JWT_ED25519_SEED` base64 32 bytes, dev fallback generated and logged warning). Claims: `sub=deviceId`, `mid=memberId` (optional for pre-membership tokens), `fid`, `role`, `tv` (token_version), `jti`, `iat`, `exp=+15m`, `iss=parivaarpay`, `aud=parivaarpay-api`.
- Refresh: `POST /v1/auth/refresh {refreshToken}` → rotates: mark `rotated_at=now()`, insert replacement with `replaced_by` link on old row; return fresh access + refresh (30 d). **Reuse detection (D-4):** if presented token has `rotated_at IS NOT NULL`:
  - within 60 s grace and old token's `replaced_by` row is active → return the same replacement pair (store new refresh plaintext? cannot — store replacement token encrypted or return 409 `REFRESH_RETRY`? Simpler: **within grace, return 409 `REFRESH_IN_GRACE` with `retryAfterMs`** and do not revoke; client single-flights refresh). Outside grace → revoke all device's refresh tokens + increment `devices.token_version`, audit `DEVICE_REVOKED`, return `401 TOKEN_REUSED`.
  - Revoked/expired → 401.
- No family yet: access JWT may omit `mid/fid/role` (claims null) with restricted scope; middleware allows only family-creating/redeem endpoints.

### D-3 Authorization is DB-backed
- Every authenticated request: load device and member (if `mid` claim) by ID; reject if device `revoked_at IS NOT NULL`, member missing/`REMOVED`, or `token_version` mismatch (device `token_version` and member `token_version` must equal `tv` claim). Use a prepared statement; later add 30 s in-process cache keyed by IDs with invalidation on mutations.
- Role comes from DB row, never from JWT claim alone.

### D-4 Revocation semantics
- **Remove member:** member `status=REMOVED`, `token_version++`, revoke all device refresh tokens, bump `family_version`; device key remains usable to register/redeem a new invite (fixes C2). Audit `MEMBER_REMOVED`.
- **Ban/compromised device (admin action):** `devices.revoked_at=now()`, `token_version++`, revoke refresh tokens; registration/refresh/auth rejected `403 DEVICE_REVOKED`. Separate from removal.
- Refresh tokens table gains `replaced_by UUID REFERENCES refresh_tokens(id)`; cleanup job deletes expired > 30 days after expiry.

### D-5 Idempotency
- Table `idempotency_keys(id uuid pk, actor_key text not null, endpoint text not null, key text not null, request_hash bytea not null, status_code int, response_body jsonb, created_at timestamptz default now(), expires_at timestamptz not null, UNIQUE(actor_key, endpoint, key))`.
- `actor_key` = member id (or `device:<id>` pre-membership). On request: hash canonical JSON body (SHA-256). If row exists: same hash + completed → return stored response with `Idempotent-Replay: true`; different hash → `409 IDEMPOTENCY_KEY_REUSED`; in-flight (status null) → `409 IDEMPOTENCY_IN_PROGRESS` (client retries after 1 s).
- Mandatory (`400 IDEMPOTENCY_KEY_REQUIRED` if missing): `POST /v1/requests`, `POST /v1/invites`, `POST /v1/invites/{token}/redeem`, `POST /v1/fraud-reports`, `POST /v1/safety-events`. Optional on state-machine endpoints (they are guarded by locks/version). TTL 24 h; cleanup job.

### D-6 Rate limits (in-memory token bucket, per process; trust `X-Forwarded-For` only from configured proxy CIDRs)
| Scope | Limit |
|---|---|
| `POST /v1/devices` per IP | 10/hour, burst 5 |
| `POST /v1/auth/challenge` per device | 10/5 min; per IP 60/5 min |
| `POST /v1/auth/token` per device | 10/5 min; failed attempts per IP 30/5 min |
| `POST /v1/auth/refresh` per device | 30/5 min |
| `POST /v1/members/{id}/verify-admin-pin` per member | 5 failures / 15 min → lockout (persisted), per IP 30/5 min |
| `POST /v1/invites/{token}/redeem` per IP | 20/hour |
| Other authenticated endpoints per member | 120/min burst 60 |
| `POST /v1/safety-events` per member | 6/min |
- Return `429 RATE_LIMITED` + `Retry-After`. Login/PIN failures return uniform timing and generic error (no user enumeration). Persistent PIN lockout fields in `family_rules`: `pin_failed_attempts int`, `pin_locked_until timestamptz`.

### D-11 Admin PIN & unlock token & recovery code
- Argon2id (`golang.org/x/crypto/argon2`): time=2, memory=64 MiB, threads=1, keyLen=32, random 16-byte salt per hash; encoded as `argon2id$v=19$m=65536,t=2,p=1$<salt>$<hash>` in `TEXT`. Applies to `family_rules.admin_pin_hash` and `families.recovery_code_hash`.
- PIN 4–6 digits validated at family creation; setup requires it. Wrong PIN: increment attempts; at 5 set `pin_locked_until=now()+15m`, reset attempts, audit `ADMIN_PIN_FAILED`, notify admin via push/WS. Locked → `423 ADMIN_PIN_LOCKED` with `retryAfterSeconds`.
- Success → short-lived unlock JWT (EdDSA, separate `aud=parivaarpay-unlock`, claims `sub=deviceId, mid, fid, scope:"maa_unlock", jti, exp=+5m`); stored `jti` in `unlock_tokens` (used_at) so sensitive actions consume it once; audit `MAA_UNLOCKED`.
- Recovery code: 16 random bytes → base32 Crockford (e.g. 6 groups of 4), shown once at family creation; stored Argon2id-hashed. Recovery flow: new device registers → `POST /v1/auth/recovery {familyId?, recoveryCode}` → creates `recovery_requests` row (`PENDING`, 24 h cool-down, notifies all members via WS/push and audit `RECOVERY_USED`), cancellable by current admin during cool-down. After 24 h job applies: old admin membership token_version++, old admin device tokens revoked + device banned? (ban old device, audit), new device gets ADMIN membership ACTIVE, family_version++, audit. A pending recovery blocks new recovery requests.

---

## 3. Families, members, invites, transfers

### D-14 Family creation
- `POST /v1/families {displayName, adminName, adminPin, locale?}` requires authenticated device with no active/pending membership in any family (`409 ALREADY_IN_FAMILY` otherwise). Transaction: insert family (with recovery code hash & return plaintext once), insert admin member ACTIVE, insert family_rules, audit `FAMILY_CREATED`, issue new access token (or client refreshes on next call; response includes fresh accessToken to avoid stale claims).
- Limits: max 2 `PROTECTED` + 5 `APPROVER` counting `ACTIVE` and `PENDING_CONFIRMATION`, and max 10 unredeemed non-expired invites per family/role; exceeding → `409 MEMBER_LIMIT_REACHED` / `409 INVITE_LIMIT_REACHED`.

### D-15 Invites
- Token: 16 random bytes base64url (128-bit); store SHA-256 hex; return `{inviteId, token, url, expiresAt}`; url = `<PUBLIC_BASE_URL>/i/<token>`. Expiry 24 h. `POST /v1/invites {role, idempotencyKey}` admin only; role must be `APPROVER` or `PROTECTED`.
- Redeem `POST /v1/invites/{token}/redeem {displayName, locale, idempotencyKey}`: device must have no non-removed membership. Atomic: `UPDATE invites SET redeemed_by=$m, redeemed_at=now() WHERE token_hash=$h AND redeemed_at IS NULL AND expires_at > now()`. Create member `PENDING_CONFIRMATION`; audit `MEMBER_JOINED_PENDING`; notify admin (push+ws); bump `family_version`. Errors: `404 INVITE_INVALID`, `410 INVITE_EXPIRED`, `409 ALREADY_IN_FAMILY`, `409 INVITE_ALREADY_REDEEMED`.
- In-person shortcut (F-FAM-04) uses same invite + redeem; admin confirm one tap.
- Confirm `POST /v1/members/{id}/confirm` admin only; member must be PENDING in admin's family; set ACTIVE; enforce limits; `token_version` not changed (device already has token with mid? redeem returns fresh accessToken! Include fresh accessToken in redeem response with mid/fid/role pending); audit `MEMBER_CONFIRMED`; ws `member.changed`; push.
- Remove `DELETE /v1/members/{id}`: admin can remove anyone except self? Admin removing self must use transfer/leave rule; self-leave allowed for ADMIN/APPROVER (not PROTECTED — F-ROLE-02); admin cannot leave if last admin (must transfer). PROTECTED can never be removed by self. Implement D-4 revocation. `409 LAST_ADMIN` when applicable.

### D-16 Admin transfer
- `POST /v1/families/me/admin-transfer {toMemberId}` admin → target must be ACTIVE APPROVER. Create `admin_transfers(id, family_id, from_member_id, to_member_id, status PENDING|APPLIED|CANCELLED, apply_at now()+24h, ...)`; one pending at a time (`409 TRANSFER_PENDING`); cancel `POST /v1/families/me/admin-transfer/cancel` admin; audit requested/cancelled; notify all via push/ws. At `apply_at` job (or lazily on read + job): swap roles transactionally (old → APPROVER, target → ADMIN, `token_version++` both, `family_version++`), partial unique admin index requires order: demote old first then promote target in same tx, audit `ADMIN_TRANSFER_APPLIED`, notify.

### D-17 Member profile/language & shops
- `PATCH /v1/members/{id}` admin may change `displayName`, `locale`, and optional `phone` for any member in family; member may change own displayName/locale/phone; bump `family_version`, audit `MEMBER_UPDATED`, notify push.
- `phone` is optional, validated as 7-15 digits (optional leading `+`), returned only within that authenticated family, and used only to prefill the platform system dialer; empty string clears it. No call is placed automatically and the app does not request `CALL_PHONE` or upload contacts/call logs.
- Shops v1: admin-only writes (`POST/PATCH/DELETE /v1/shops`), members read. `photo_url` removed for v1 — photos are local-only on device. `POST /v1/shops {forMemberId, vpa, payeeName?, localLabel?, isMerchant?}` validate VPA regex same as QR; unique `(for_member_id, vpa)` → `409 SHOP_EXISTS`.

---

## 4. Payment request state machine (D-7)

States as in PRODUCT §11.1. **Single function** `request.Transition(ctx, tx, reqID, action, actor, payload)` in `backend/internal/request` owns all edges; no direct UPDATE of `status` elsewhere. Every transition: lock row `FOR UPDATE`, validate actor role & current status & guards, update fields, `version=version+1`, `updated_at=now()`, insert audit where applicable, enqueue ws + push after commit (outbox table `events_outbox` or post-commit hook list; keep in-tx outbox for reliability).

| Action | Actor | From → To | Guards / notes |
|---|---|---|---|
| create | PROTECTED ACTIVE | ∅ → PENDING | amount within [100, rules.max_amount_paise]; VPA valid; snapshot valid (D-9); risk computed (D-8); `expires_at=now()+10m`; `cosign_required` snapshotted from rules; `short_id` 8-char Crockford base32 unique retry; `version=1` |
| cancel | requester | PENDING → CANCELLED | `INVALID_TRANSITION` if APPROVING ("Rahul is paying now" handled client-side via API error `ALREADY_APPROVING` 409) |
| decline | APPROVER/ADMIN ACTIVE | PENDING → DECLINED; APPROVING → DECLINED only if `launched_at IS NULL` | `decline_reason_code` required from enum; optional `decline_note` (≤200 chars, approver-only) stored; `decided_by` |
| claim | APPROVER/ADMIN ACTIVE | PENDING → APPROVING | if `cosign_required AND cosigned_by IS NULL` → `409 COSIGN_REQUIRED`; set `lock_holder_id`, `locked_at=now()`, `lock_expires_at=now()+5m`, `launched_at=NULL`; cannot claim own request (none, approvers can't request); notify requester ws |
| cosign | APPROVER/ADMIN ACTIVE | PENDING → PENDING (no status change, version++) | different member from `created_by` and (if lock holder different, disallow? cosign only while PENDING so no lock) any approver; if already cosigned → `409 ALREADY_COSIGNED`; if not required → `409 COSIGN_NOT_REQUIRED` |
| launch | lock holder | APPROVING (unchanged, version++) | sets `launched_at=now()` (idempotent within lock); required before result; if lock expired → `409 LOCK_EXPIRED` |
| result | lock holder | APPROVING → PAID \| FAILED \| UNCONFIRMED | body `{status, txnRef?, rawResponse?}`; sanitize rawResponse (truncate 8 KB, strip control chars); SUCCESS→PAID with `upi_txn_ref`, `decided_by`; FAILURE/FAILED→FAILED; anything else→UNCONFIRMED. Result allowed even after lock_expires_at if `launched_at IS NOT NULL` (approver may return late) — the job only moves to UNCONFIRMED when lock expires; late result from lock holder on UNCONFIRMED transitions UNCONFIRMED→PAID/FAILED via same actor check. |
| confirm | APPROVER/ADMIN ACTIVE (not requester; any approver) | UNCONFIRMED → PAID \| FAILED | body `{wentThrough: true|false}`; `decided_by`; PAID requires `upi_txn_ref?` optional manual ref; audit |
| release | lock holder or admin | APPROVING → PENDING | only if `launched_at IS NULL`; clears lock; version++; notify |
| (job) lock expiry | system | APPROVING → UNCONFIRMED if `launched_at IS NOT NULL` else PENDING | clears lock if released; if UNCONFIRMED notify approvers high push "Did the payment go through?" |
| (job) expiry | system | PENDING → EXPIRED | only if `expires_at <= now()`; never touches APPROVING/UNCONFIRMED |
| (job) unconfirmed expiry | system | UNCONFIRMED → FAILED | after 24 h with `decided_by=system?` use NULL + audit `REQUEST_AUTO_FAILED` |

Terminal states (`PAID, FAILED, DECLINED, CANCELLED, EXPIRED`) reject all transitions with `409 INVALID_TRANSITION` (except attaching fraud report). `claim` when another holds unexpired lock → `409 LOCK_HELD` with lockHolderName in problem details (localized client-side? include `lockHolderDisplayName`). Expired lock may be taken over in same tx.

Events after commit (WS + FCM data):
- `request.created` → approvers (WS + high push)
- `request.updated` → family members (WS; push rules per PRODUCT §13)
Payload `{type, familyId, entityId, version, data:{...}}`; `entityId=request id`; `version` = request version (WS) and clients ignore stale. `request.updated.data` carries `{requestId, status, version, requesterId, lockHolderId?}` so clients can show the lock holder ("Rahul is paying") and render the Paid screen without waiting for a poll; `lockHolderId` is present only while a lock is held. Family events `member.changed`, `rules.changed`, `safety.alert` carry `family_version`.

Push routing (FCM data-only; PRODUCT §13, §9.5). Data payload always includes `{type, familyId, version, priority}` plus `entityId` when present and `status`/`riskLevel` copied from the event payload when present. No VPAs, payee names or amounts. Targets are ACTIVE members with non-revoked devices that registered a push token:
| Event | Target | Priority |
|---|---|---|
| `request.created` | ADMIN + APPROVER | high |
| `request.updated` with status `PAID`/`FAILED`/`DECLINED`/`EXPIRED` | requester (parent) high; ADMIN + APPROVER low | mixed |
| `request.updated` with status `UNCONFIRMED` | ADMIN + APPROVER (parent gets WS only) | high |
| `request.updated` other transitions (claim/lock/release/launch/cancel/cosign) | WS only, no push | — |
| `safety.alert` | ADMIN + APPROVER | high |
| `member.changed` pending confirmation | ADMIN only | normal |
| `member.changed` other | all active members | normal |
| `rules.changed` | all active members | normal |
| `fraud.reported` | ADMIN + APPROVER | normal |
Invalid registration tokens returned permanently by FCM are cleared from `devices.push_token`; push failures are best-effort and never block WS delivery or mark requests failed.

---

## 5. Data model addendum (SQL)

Apply as migration `0002_backend_spec_fixes.sql` on top of PRODUCT §10 schema (PRODUCT schema remains baseline):

```sql
CREATE TABLE auth_challenges (
  id UUID PRIMARY KEY,
  device_id UUID NOT NULL REFERENCES devices(id) ON DELETE CASCADE,
  nonce_hash BYTEA NOT NULL UNIQUE,
  expires_at TIMESTAMPTZ NOT NULL,
  used_at TIMESTAMPTZ,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX one_active_challenge_per_device ON auth_challenges(device_id) WHERE used_at IS NULL;

CREATE TABLE idempotency_keys (
  id UUID PRIMARY KEY,
  actor_key TEXT NOT NULL,
  endpoint TEXT NOT NULL,
  key TEXT NOT NULL,
  request_hash BYTEA NOT NULL,
  status_code INT,
  response_body JSONB,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  expires_at TIMESTAMPTZ NOT NULL,
  UNIQUE (actor_key, endpoint, key)
);

CREATE TABLE admin_transfers (
  id UUID PRIMARY KEY,
  family_id UUID NOT NULL REFERENCES families(id) ON DELETE CASCADE,
  from_member_id UUID NOT NULL REFERENCES members(id),
  to_member_id UUID NOT NULL REFERENCES members(id),
  status TEXT NOT NULL CHECK (status IN ('PENDING','APPLIED','CANCELLED')),
  apply_at TIMESTAMPTZ NOT NULL,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  resolved_at TIMESTAMPTZ
);
CREATE UNIQUE INDEX one_pending_transfer ON admin_transfers(family_id) WHERE status='PENDING';

CREATE TABLE recovery_requests (
  id UUID PRIMARY KEY,
  family_id UUID NOT NULL REFERENCES families(id) ON DELETE CASCADE,
  new_device_id UUID NOT NULL REFERENCES devices(id),
  status TEXT NOT NULL CHECK (status IN ('PENDING','APPLIED','CANCELLED')),
  apply_at TIMESTAMPTZ NOT NULL,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
  resolved_at TIMESTAMPTZ
);
CREATE UNIQUE INDEX one_pending_recovery ON recovery_requests(family_id) WHERE status='PENDING';

CREATE TABLE unlock_tokens (
  jti UUID PRIMARY KEY,
  device_id UUID NOT NULL REFERENCES devices(id) ON DELETE CASCADE,
  member_id UUID NOT NULL REFERENCES members(id) ON DELETE CASCADE,
  expires_at TIMESTAMPTZ NOT NULL,
  used_at TIMESTAMPTZ,
  created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

ALTER TABLE devices    ADD COLUMN token_version INT NOT NULL DEFAULT 1;
ALTER TABLE members    ADD COLUMN token_version INT NOT NULL DEFAULT 1;
ALTER TABLE families   ADD COLUMN family_version INT NOT NULL DEFAULT 1;
ALTER TABLE refresh_tokens ADD COLUMN replaced_by UUID REFERENCES refresh_tokens(id);
ALTER TABLE family_rules ADD COLUMN pin_failed_attempts INT NOT NULL DEFAULT 0,
                         ADD COLUMN pin_locked_until TIMESTAMPTZ;
ALTER TABLE payment_requests
  ADD COLUMN cosign_required BOOLEAN NOT NULL DEFAULT false,
  ADD COLUMN locked_at TIMESTAMPTZ,
  ADD COLUMN launched_at TIMESTAMPTZ,
  ADD COLUMN decline_reason_code TEXT,
  ADD COLUMN decline_note TEXT,
  ADD CONSTRAINT risk_score_range CHECK (risk_score BETWEEN 0 AND 100);
ALTER TABLE fraud_reports ADD COLUMN details JSONB NOT NULL DEFAULT '{}';
ALTER TABLE shops DROP COLUMN photo_url; -- D-18 local-only photos in v1
ALTER TABLE audit_log ALTER COLUMN actor_id DROP NOT NULL; -- keep id but no FK block on delete? add FK ON DELETE SET NULL below
ALTER TABLE audit_log ADD CONSTRAINT audit_actor_fk FOREIGN KEY (actor_id) REFERENCES members(id) ON DELETE SET NULL;
-- Add ON DELETE CASCADE to all family-owned child FKs (members, rules, invites, shops, requests, safety_events, fraud_reports, audit_log, payment_requests child FKs) directly in migration.
CREATE INDEX payment_requests_payee_lookup ON payment_requests(family_id, payee_vpa, status);
CREATE INDEX payment_requests_requester_created ON payment_requests(requester_id, created_at DESC);
```

`safety_events` add `acknowledged_at TIMESTAMPTZ, acknowledged_by UUID REFERENCES members(id)` optional v1 (not required).

### D-18 Shops photo
`shops.photo_url` removed in v1; photo stays on device locally keyed by shop id; API never receives images. Revisit if multi-device admin needs shared photo.

---

## 6. API surface (v1) — additions to PRODUCT §9.2

All errors `application/problem+json` with `{type, title, status, code, detail, errors?}`. `Idempotency-Key` header where D-5 says mandatory. Existing table remains; **add**:

| Method | Path | Who | Purpose |
|---|---|---|---|
| POST | `/v1/auth/recovery` | new device | `{familyId, recoveryCode}` → pending recovery (24 h) |
| POST | `/v1/auth/recovery/{id}/cancel` | current admin | cancel pending recovery |
| POST | `/v1/families/me/admin-transfer` | admin | `{toMemberId}` |
| POST | `/v1/families/me/admin-transfer/cancel` | admin | cancel pending |
| GET | `/v1/families/me` | member | include `pendingTransfer`, `pendingRecovery` (admin only) |
| DELETE | `/v1/families/me` | admin (with admin unlock token? use recovery code confirm re-entry) | hard delete family (retention §12.5) — require `POST /v1/families/me/delete {recoveryCode}` (confirm) |
| PATCH | `/v1/members/{id}` | admin / self | displayName, locale |
| POST | `/v1/requests/{id}/launch` | lock holder | mark UPI intent launched |
| POST | `/v1/requests/{id}/release` | lock holder/admin | release unlaunched lock |
| GET | `/v1/safety-events?cursor=` | ADMIN/APPROVER | list safety timeline |
| PATCH | `/v1/safety-events/{id}/ack` | APPROVER/ADMIN | optional acknowledge |
| GET | `/v1/fraud-reports` | ADMIN/APPROVER | list |
| GET | `/v1/members/{id}/requests` or filter on `/v1/requests?requesterId=` | member | history |
| POST | `/v1/ws/ticket` | member | one-time 30 s WS ticket if header auth unavailable |
| GET | `/v1/families/me/summary?month=YYYY-MM` | ADMIN/APPROVER | F-HIST-04 monthly summary (stretch M1 if time) |

Verification on every request: admin-only endpoints check DB role; `verify-admin-pin` body `{pin}`; rate-limited D-6.

**Error codes catalog (minimum):** `VALIDATION_FAILED` (400 with `errors[]`), `UNAUTHENTICATED` 401, `TOKEN_EXPIRED` 401, `TOKEN_STALE` 401 (D-3 `tv` mismatch; refresh and retry), `TOKEN_REUSED` 401, `CHALLENGE_INVALID` 401, `INVALID_SIGNATURE` 401, `INVALID_PIN` 401, `INVALID_UNLOCK_TOKEN` 401, `INVALID_RECOVERY_CODE` 401 (auth recovery) / 403 (family delete confirm), `RECOVERY_INVALID` 404, `RECOVERY_NOT_FOUND` 404, `FORBIDDEN` 403, `DEVICE_REVOKED` 403, `DEVICE_NOT_FOUND` 404, `NOT_FOUND` 404, `MEMBER_NOT_FOUND` 404, `SHOP_NOT_FOUND` 404, `INVITE_INVALID` 404, `INVITE_EXPIRED` 410, `INVITE_ALREADY_REDEEMED` 409, `ALREADY_IN_FAMILY` 409, `MEMBER_LIMIT_REACHED` 409, `INVITE_LIMIT_REACHED` 409, `LAST_ADMIN` 409, `TRANSFER_PENDING` 409, `TARGET_NOT_ELIGIBLE` 409, `NO_PENDING_TRANSFER` 409, `RECOVERY_PENDING` 409, `RECOVERY_UNAVAILABLE` 409, `ALREADY_COSIGNED` 409, `COSIGN_REQUIRED` 409, `COSIGN_NOT_REQUIRED` 409, `LOCK_HELD` 409, `LOCK_EXPIRED` 409, `ALREADY_APPROVING` 409, `INVALID_TRANSITION` 409, `SNAPSHOT_STALE` 422, `IDEMPOTENCY_KEY_REQUIRED` 400, `IDEMPOTENCY_KEY_REUSED` 409, `IDEMPOTENCY_IN_PROGRESS` 409, `SHOP_EXISTS` 409, `ADMIN_PIN_LOCKED` 423, `RATE_LIMITED` 429, `METHOD_NOT_ALLOWED` 405, `NOT_READY` 503, `INTERNAL` 500. 429/423 responses include `Retry-After` header and `retryAfterSeconds` in the problem body. Exact mapping lives in `backend/internal/httpapi` only; `docs/api/openapi.yaml` is the client contract and is checked by `internal/httpapi/openapi_test.go`.

---

## 7. WebSocket (D-13)

- `GET /v1/ws` upgrade; auth via `Authorization: Bearer <access>` header; if unavailable client requests `POST /v1/ws/ticket` → `{ticket}` (opaque 32-byte, 30 s TTL, single-use, member-bound) and connects `/v1/ws?ticket=...`. Never accept JWT in URL.
- On connect: verify current membership active; subscribe to family channel; send `hello` frame `{type:"hello", familyId, version:<family_version>, data:{}}`. Hub keeps per-member connections; slow consumers dropped (buffer 64).
- Events JSON: `{type, familyId, entityId, version, data}`; types: `request.created`, `request.updated`, `member.changed`, `rules.changed`, `safety.alert`, `fraud.reported`. `request.*` version = `payment_requests.version`; family-level version = `families.family_version`. Clients ignore events whose `version` is not newer than the last version seen for that entity, and on reconnect/`hello` refetch from REST because Postgres is authoritative.
- Events emitted from `events_outbox` written in same tx as mutation and delivered by a dispatcher worker (retry at-least-once; clients idempotent via version). Batch rows are locked `FOR UPDATE SKIP LOCKED` under `pg_try_advisory_xact_lock(hashtext('job:outbox-dispatch'))`, published to WS and then pushed, and marked delivered only after both attempts.
- Push sender: FCM HTTP v1 (`push.FCMSender`) using a service-account RS256 OAuth JWT exchanged for a cached access token. Configure credentials via `FCM_SERVICE_ACCOUNT_JSON` (inline JSON) or `FCM_SERVICE_ACCOUNT_FILE` (path); with neither set the server uses the in-process recording stub (local dev/tests). Retries transient/5xx/429 failures with exponential backoff; permanent `UNREGISTERED` or invalid-token-format `INVALID_ARGUMENT` errors are returned as invalid tokens for clearing. Secrets/tokens are never logged or echoed in errors. Simplest v1: dispatcher goroutine polling outbox every 250 ms + LISTEN/NOTIFY trigger; acceptable ≤3 s NFR-01.

---

## 8. Risk engine v1 (D-8, D-9) — exact semantics

Pure package `backend/internal/risk` with `Engine.Evaluate(input) Result`; no DB/network inside; `history` supplied by caller.

Input: `snapshot` (validated SafetySnapshot v1) + `history {paidCount30d, medianAmountPaise30d, paidBeforeByFamily bool, savedShop bool}` + `isMerchant`, `amountPaise`, `qrSource`.

Rules: same codes/points as PRODUCT §11.3, with:
- Sum starts 0; apply all matching rules; **clamp to [0,100]**; `reasons` sorted by points magnitude desc then code asc; each reason `{code, points, params}` (params only for rules needing them: `UNKNOWN_CALL_LONG {minutes}`, `NIGHT_TIME {hour}`, `AMOUNT_UNUSUAL {multiple}`, etc.).
- `UNKNOWN_CALL` and `WHATSAPP_UNKNOWN_CALL` mutually exclusive: if channel WHATSAPP use WhatsApp rule; if PSTN and `callerKnown=false` use UNKNOWN_CALL; other/UNKNOWN → none.
- `VERIFIED_INSTITUTION_CALL`: PSTN + unknown + `callerIsVerifiedSeries=true` → −20.
- `AMOUNT_UNUSUAL`: only if `paidCount30d >= 5` and `medianAmountPaise30d > 0`; ratio = amount/median; >10× → +30, else >3× → +15 (not both). Param `{multiple: round1}`.
- `NEW_PAYEE`: `paidBeforeByFamily == false` (any PAID request ever in family to that VPA).
- `LARGE_AMOUNT`: amount ≥ 1_000_000 paise.
- `NIGHT_TIME`: `deviceLocalHour` in {22,23,0..5}.
- `SAVED_SHOP`: request `shop_id` points to a shop for this member whose VPA equals request VPA → −20.
- `QR_FROM_IMAGE`: `qr_source == IMAGE`.
- `SCREEN_SHARE_APP` from `recentApps.screenShareAppInLast10Min == true`.
- Missing permissions / `UNKNOWN` fields: rule doesn't fire; engine adds no score for unknown; response includes `limitedChecks: [..]` derived from `permissions` flags false so UI can show "Safety checks limited".
- **Hard gate (D-8):** if any trigger present → `level = RED` even if score would be <50: triggers = `SCREEN_SHARE_APP` OR (`UNKNOWN_CALL` or `WHATSAPP_UNKNOWN_CALL`) with duration > 10 min (`UNKNOWN_CALL_LONG`) OR `INTERNATIONAL_CALL`. Score still reported clamped additive value; `level` and `reasons` reflect gate (add reason `RISK_GATED`? No — keep reasons list factual; document gate in response field `gated: true`). Tests must cover saved-shop-during-scam-call → RED.
- Level thresholds on final score: 0–24 GREEN, 25–49 YELLOW, ≥50 RED (unless gate).
- Engine version constant `risk-v1`; points/thresholds in `internal/risk/config.go` exported for tests; fixtures `fixtures/risk/*.json` format `{name, engineVersion, input, expected:{score, level, reasons, limitedChecks, gated}}`; Go test iterates all files.
- **Snapshot validation (D-9):** reject `snapshotVersion != 1`; `capturedAt` within ±120 s of server now else 422 `SNAPSHOT_STALE`; clamp duration 0..86400; enum checks; unknown keys ignored; on validation failure reject request with `VALIDATION_FAILED` (do not silently score). Approvers see snapshot age via `contextCapturedAt` on request detail.

---

## 9. Milestones — backend-first split

- **M0-docs (done in this pass):** PRODUCT, review, backend spec, ADRs, CLAUDE.md/AGENTS.md.
- **M1a (done) – Backend foundations:** repo skeleton, docker-compose Postgres, Makefile, config, migrations (PRODUCT + §5 addendum), `platform` (clock, ids, db), OpenAPI v1 draft, device auth (challenge/token/refresh/reuse/rate-limit), families, invites, members, confirm/remove, admin PIN/unlock, shops, audit log writes. Tests: unit (signature, argon2, invite atomicity), integration (testcontainers: concurrent redeem, removal revocation, token rotation reuse, rate limits).
- **M1b (done) – Requests & risk:** risk engine + fixtures, request create/list/get/cancel/claim/cosign/launch/result/confirm/release, expiry & lock jobs, idempotency, outbox/WS hub, FCM sender stub interface, push token endpoint, safety-events, fraud-reports, admin transfer/recovery jobs, audit list, OpenAPI finalized + contract tests, concurrency tests (only one claim wins, lock expiry paths).
- **M3 (backend done) – Realtime & push:** real FCM HTTP v1 sender (service-account RS256 OAuth token cache, exponential-backoff retries, permanent invalid-token detection), push routing/priority matrix in the outbox dispatcher (PRODUCT §13), invalid-token cleanup, `request.updated` payload `requesterId`/`lockHolderId`, push-token uniqueness across devices, push metrics, OpenAPI realtime/push docs. Integration tests: `internal/httpapi/integration_m3_test.go`. Mobile M3 (foreground WS + FCM data messages, durable outbox/idempotency, lock UI) lives under `mobile/`.
- Exit gate (done): `go test ./...` green with `-race` in CI (`.github/workflows/ci.yml`, Postgres 16 service); OpenAPI validates (contract test + local validator); every state machine edge tested valid+invalid; risk fixtures pass; `golangci-lint` v2 clean (`.golangci.yml`); `/metrics` and graceful WS drain implemented and tested.

---

## 10. Scheduled jobs & ops
- Single goroutine scheduler in API process; each job guarded by `pg_advisory_lock(hashtext('job:<name>'))` so a second instance never double-runs. Tick every 15 s (expiry, lock expiry, transfers, recovery, outbox, idempotency cleanup), retention job hourly.
- Retention (PRODUCT §12.5): requests+safety_events >180 d delete (children cascade); audit >365 d; raw UPI responses nulled after 30 d (`upi_raw_response=NULL`); fraud_reports kept with requests; expired idempotency >24 h; expired ws_tickets/auth_challenges; delivered `events_outbox` rows >30 d; expired auth_challenges/refresh_tokens cleanup.
- `/healthz` liveness (no DB), `/readyz` DB ping; `/metrics` basic counters (no PII labels: HTTP method/route/status, `parivaarpay_outbox_delivered_total`, `parivaarpay_push_sent_total`, `parivaarpay_push_failures_total`, `parivaarpay_ws_connections` gauge), protected with bearer token env `METRICS_TOKEN` on the main listener or bound separately with `METRICS_ADDR`; both empty disables `/metrics`.
- Graceful shutdown: stop accepting, close WebSockets and wait for handlers to drain, finish in-flight tx (10 s).
