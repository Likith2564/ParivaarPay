-- Optional phone number per family member (digits, optional leading +).
-- Empty string means "not set"; used only to pre-fill the system dialer for
-- the existing Call buttons. Never required during onboarding.
ALTER TABLE members ADD COLUMN phone TEXT NOT NULL DEFAULT '';
