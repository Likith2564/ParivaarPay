-- One-time WebSocket tickets (BACKEND.md §7, D-13). Opaque 32-byte ticket,
-- stored SHA-256 hex, 30 s TTL, single-use, member-bound.
CREATE TABLE ws_tickets (
  id          UUID PRIMARY KEY,
  ticket_hash TEXT NOT NULL UNIQUE,
  device_id   UUID NOT NULL REFERENCES devices(id) ON DELETE CASCADE,
  member_id   UUID NOT NULL REFERENCES members(id) ON DELETE CASCADE,
  family_id   UUID NOT NULL REFERENCES families(id) ON DELETE CASCADE,
  expires_at  TIMESTAMPTZ NOT NULL,
  used_at     TIMESTAMPTZ,
  created_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);
CREATE INDEX ws_tickets_expires_idx ON ws_tickets(expires_at);
