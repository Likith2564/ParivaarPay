-- D-4: store the replacement refresh token encrypted for the 60 s grace window
-- so a retried refresh after a lost response returns the same replacement.
ALTER TABLE refresh_tokens ADD COLUMN grace_token_enc BYTEA;
