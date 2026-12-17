-- ParivaarPay initial schema (PRODUCT.md §10 + docs/BACKEND.md §5 fixes D-1..D-18).
-- Authoritative explanation: docs/BACKEND.md. Money is BIGINT paise. Times are UTC.

CREATE TYPE member_role   AS ENUM ('ADMIN', 'APPROVER', 'PROTECTED');
CREATE TYPE member_status AS ENUM ('PENDING_CONFIRMATION', 'ACTIVE', 'REMOVED');
CREATE TYPE request_status AS ENUM
  ('PENDING', 'APPROVING', 'PAID', 'FAILED', 'UNCONFIRMED', 'DECLINED', 'EXPIRED', 'CANCELLED');
CREATE TYPE risk_level AS ENUM ('GREEN', 'YELLOW', 'RED');

-- ---------------------------------------------------------------------------
-- Families, devices, members
-- ---------------------------------------------------------------------------
CREATE TABLE families (
  id                  UUID PRIMARY KEY,
  display_name        TEXT NOT NULL,
  recovery_code_hash  TEXT NOT NULL,
  family_version      INT NOT NULL DEFAULT 1,
  created_at          TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE devices (
  id             UUID PRIMARY KEY,
  public_key     BYTEA NOT NULL UNIQUE,           -- 65-byte uncompressed P-256 point
  platform       TEXT NOT NULL CHECK (platform IN ('android', 'ios')),
  model          TEXT,
  os_version     TEXT,
  app_version    TEXT,
  push_token     TEXT,
  token_version  INT NOT NULL DEFAULT 1,
  revoked_at     TIMESTAMPTZ,
  created_at     TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE members (
  id             UUID PRIMARY KEY,
  family_id      UUID NOT NULL REFERENCES families(id) ON DELETE CASCADE,
  device_id      UUID NOT NULL REFERENCES devices(id),
  role           member_role NOT NULL,
  status         member_status NOT NULL,
  display_name   TEXT NOT NULL,
  locale         TEXT NOT NULL DEFAULT 'en',
  token_version  INT NOT NULL DEFAULT 1,
  created_at     TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- F-ROLE-01: one family per device (active or pending); removed rows do not block re-joining.
CREATE UNIQUE INDEX one_family_per_device ON members(device_id) WHERE status <> 'REMOVED';
CREATE UNIQUE INDEX one_admin_per_family  ON members(family_id) WHERE role = 'ADMIN' AND status = 'ACTIVE';
CREATE INDEX members_family_idx ON members(family_id);
CREATE INDEX members_device_idx ON members(device_id);

CREATE TABLE family_rules (
  family_id              UUID PRIMARY KEY REFERENCES families(id) ON DELETE CASCADE,
  admin_pin_hash         TEXT NOT NULL,            -- Argon2id encoded hash (BACKEND D-11)
  max_amount_paise       BIGINT NOT NULL DEFAULT 1000000 CHECK (max_amount_paise > 0),
  cosign_threshold_paise BIGINT CHECK (cosign_threshold_paise > 0),
  code_word_hint         TEXT,
  pin_failed_attempts    INT NOT NULL DEFAULT 0,
  pin_locked_until       TIMESTAMPTZ,
  updated_at             TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- ---------------------------------------------------------------------------
-- Auth
-- ---------------------------------------------------------------------------
CREATE TABLE auth_challenges (
  id          UUID PRIMARY KEY,
  device_id   UUID NOT NULL REFERENCES devices(id) ON DELETE CASCADE,
  nonce_hash  BYTEA NOT NULL UNIQUE,
  expires_at  TIMESTAMPTZ NOT NULL,
  used_at     TIMESTAMPTZ,
  created_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX one_active_challenge_per_device
  ON auth_challenges(device_id) WHERE used_at IS NULL;

CREATE TABLE refresh_tokens (
  id           UUID PRIMARY KEY,
  device_id    UUID NOT NULL REFERENCES devices(id) ON DELETE CASCADE,
  token_hash   TEXT NOT NULL UNIQUE,
  expires_at   TIMESTAMPTZ NOT NULL,
  created_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
  rotated_at   TIMESTAMPTZ,
  replaced_by  UUID REFERENCES refresh_tokens(id) ON DELETE SET NULL,
  revoked_at   TIMESTAMPTZ
);
CREATE INDEX refresh_tokens_device_idx ON refresh_tokens(device_id);

CREATE TABLE unlock_tokens (
  jti         UUID PRIMARY KEY,
  device_id   UUID NOT NULL REFERENCES devices(id) ON DELETE CASCADE,
  member_id   UUID NOT NULL REFERENCES members(id) ON DELETE CASCADE,
  expires_at  TIMESTAMPTZ NOT NULL,
  used_at     TIMESTAMPTZ,
  created_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- ---------------------------------------------------------------------------
-- Idempotency
-- ---------------------------------------------------------------------------
CREATE TABLE idempotency_keys (
  id             UUID PRIMARY KEY,
  actor_key      TEXT NOT NULL,
  endpoint       TEXT NOT NULL,
  key            TEXT NOT NULL,
  request_hash   BYTEA NOT NULL,
  status_code    INT,
  response_body  JSONB,
  created_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
  expires_at     TIMESTAMPTZ NOT NULL,
  UNIQUE (actor_key, endpoint, key)
);
CREATE INDEX idempotency_keys_expires_idx ON idempotency_keys(expires_at);

-- ---------------------------------------------------------------------------
-- Invites & admin lifecycle
-- ---------------------------------------------------------------------------
CREATE TABLE invites (
  id           UUID PRIMARY KEY,
  family_id    UUID NOT NULL REFERENCES families(id) ON DELETE CASCADE,
  role         member_role NOT NULL CHECK (role <> 'ADMIN'),
  token_hash   TEXT NOT NULL UNIQUE,
  created_by   UUID NOT NULL REFERENCES members(id),
  expires_at   TIMESTAMPTZ NOT NULL,
  redeemed_by  UUID REFERENCES members(id),
  redeemed_at  TIMESTAMPTZ,
  created_at   TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX invites_family_idx ON invites(family_id);

CREATE TABLE admin_transfers (
  id              UUID PRIMARY KEY,
  family_id       UUID NOT NULL REFERENCES families(id) ON DELETE CASCADE,
  from_member_id  UUID NOT NULL REFERENCES members(id),
  to_member_id    UUID NOT NULL REFERENCES members(id),
  status          TEXT NOT NULL CHECK (status IN ('PENDING', 'APPLIED', 'CANCELLED')),
  apply_at        TIMESTAMPTZ NOT NULL,
  created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
  resolved_at     TIMESTAMPTZ
);
CREATE UNIQUE INDEX one_pending_transfer ON admin_transfers(family_id) WHERE status = 'PENDING';

CREATE TABLE recovery_requests (
  id              UUID PRIMARY KEY,
  family_id       UUID NOT NULL REFERENCES families(id) ON DELETE CASCADE,
  new_device_id   UUID NOT NULL REFERENCES devices(id),
  status          TEXT NOT NULL CHECK (status IN ('PENDING', 'APPLIED', 'CANCELLED')),
  apply_at        TIMESTAMPTZ NOT NULL,
  created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
  resolved_at     TIMESTAMPTZ
);
CREATE UNIQUE INDEX one_pending_recovery ON recovery_requests(family_id) WHERE status = 'PENDING';

-- ---------------------------------------------------------------------------
-- Saved shops (photos stay local on device in v1, D-18)
-- ---------------------------------------------------------------------------
CREATE TABLE shops (
  id             UUID PRIMARY KEY,
  family_id      UUID NOT NULL REFERENCES families(id) ON DELETE CASCADE,
  for_member_id  UUID NOT NULL REFERENCES members(id) ON DELETE CASCADE,
  vpa            TEXT NOT NULL,
  payee_name     TEXT,
  local_label    TEXT,
  is_merchant    BOOLEAN,
  created_at     TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (for_member_id, vpa)
);
CREATE INDEX shops_family_idx ON shops(family_id);

-- ---------------------------------------------------------------------------
-- Payment requests
-- ---------------------------------------------------------------------------
CREATE TABLE payment_requests (
  id                   UUID PRIMARY KEY,
  short_id             TEXT NOT NULL UNIQUE,
  family_id            UUID NOT NULL REFERENCES families(id) ON DELETE CASCADE,
  requester_id         UUID NOT NULL REFERENCES members(id),
  idempotency_key      TEXT NOT NULL,
  payee_vpa            TEXT NOT NULL,
  payee_name           TEXT,
  payee_mcc            TEXT,
  is_merchant          BOOLEAN NOT NULL,
  shop_id              UUID REFERENCES shops(id) ON DELETE SET NULL,
  amount_paise         BIGINT NOT NULL CHECK (amount_paise > 0),
  qr_source            TEXT NOT NULL CHECK (qr_source IN ('CAMERA', 'IMAGE', 'SAVED_SHOP')),
  context              JSONB NOT NULL,
  risk_score           INT NOT NULL CHECK (risk_score BETWEEN 0 AND 100),
  risk_level           risk_level NOT NULL,
  risk_reasons         JSONB NOT NULL DEFAULT '[]',
  risk_engine_ver      TEXT NOT NULL,
  cosign_required      BOOLEAN NOT NULL DEFAULT false,
  status               request_status NOT NULL DEFAULT 'PENDING',
  version              INT NOT NULL DEFAULT 1,
  lock_holder_id       UUID REFERENCES members(id),
  locked_at            TIMESTAMPTZ,
  lock_expires_at      TIMESTAMPTZ,
  launched_at          TIMESTAMPTZ,
  cosigned_by          UUID REFERENCES members(id),
  decided_by           UUID REFERENCES members(id),
  decline_reason_code  TEXT,
  decline_note         TEXT,
  upi_txn_ref          TEXT,
  upi_raw_response     TEXT,
  created_at           TIMESTAMPTZ NOT NULL DEFAULT now(),
  expires_at           TIMESTAMPTZ NOT NULL,
  updated_at           TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (requester_id, idempotency_key)
);
CREATE INDEX payment_requests_family_created_idx ON payment_requests(family_id, created_at DESC);
CREATE INDEX payment_requests_status_expires_idx  ON payment_requests(status, expires_at);
CREATE INDEX payment_requests_lock_expires_idx    ON payment_requests(status, lock_expires_at) WHERE status = 'APPROVING';
CREATE INDEX payment_requests_payee_lookup_idx    ON payment_requests(family_id, payee_vpa, status);
CREATE INDEX payment_requests_requester_created_idx ON payment_requests(requester_id, created_at DESC);

-- ---------------------------------------------------------------------------
-- Safety, fraud, audit, realtime outbox
-- ---------------------------------------------------------------------------
CREATE TABLE safety_events (
  id               UUID PRIMARY KEY,
  family_id        UUID NOT NULL REFERENCES families(id) ON DELETE CASCADE,
  member_id        UUID NOT NULL REFERENCES members(id),
  kind             TEXT NOT NULL,
  context          JSONB NOT NULL,
  acknowledged_at  TIMESTAMPTZ,
  acknowledged_by  UUID REFERENCES members(id),
  created_at       TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX safety_events_family_created_idx ON safety_events(family_id, created_at DESC);
CREATE INDEX safety_events_member_created_idx ON safety_events(member_id, created_at DESC);

CREATE TABLE fraud_reports (
  id           UUID PRIMARY KEY,
  family_id    UUID NOT NULL REFERENCES families(id) ON DELETE CASCADE,
  request_id   UUID REFERENCES payment_requests(id) ON DELETE SET NULL,
  reported_by  UUID NOT NULL REFERENCES members(id),
  details      JSONB NOT NULL DEFAULT '{}',
  created_at   TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX fraud_reports_family_idx ON fraud_reports(family_id, created_at DESC);

CREATE TABLE audit_log (
  id          BIGSERIAL PRIMARY KEY,
  family_id   UUID NOT NULL REFERENCES families(id) ON DELETE CASCADE,
  actor_id    UUID REFERENCES members(id) ON DELETE SET NULL,
  action      TEXT NOT NULL,
  details     JSONB NOT NULL DEFAULT '{}',
  created_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX audit_log_family_created_idx ON audit_log(family_id, created_at DESC);

CREATE TABLE events_outbox (
  id            BIGSERIAL PRIMARY KEY,
  family_id     UUID NOT NULL REFERENCES families(id) ON DELETE CASCADE,
  event_type    TEXT NOT NULL,
  entity_id     UUID,
  version       INT NOT NULL,
  payload       JSONB NOT NULL,
  created_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
  delivered_at  TIMESTAMPTZ
);
CREATE INDEX events_outbox_undelivered_idx ON events_outbox(id) WHERE delivered_at IS NULL;
