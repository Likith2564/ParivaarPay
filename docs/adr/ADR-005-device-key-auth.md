# ADR-005: Device-bound keypair auth, no phone/OTP

- **Date:** 2026-12-17
- **Status:** Accepted
- **Source:** PRODUCT.md §7.2 ADR-5; refined in docs/BACKEND.md D-1..D-4, D-11

## Decision
Each device generates an EC P-256 keypair in Android Keystore at first launch. Registration stores the raw public key. Tokens are issued after a single-use challenge signed by the device (SHA256withECDSA, DER). Access JWT (EdDSA, 15 min) + rotating opaque refresh token (30 d, hashed, reuse detection). Authorization is DB-backed on every request (current member role/status/token_version) so removal and role changes take effect immediately.

## Rationale
- No SMS cost, no OTP-sharing habit to unlearn (a common scam vector).
- Strong security with no passwords for elders.

## Consequences
- Admin recovery code flow required (Argon2id-hashed, 24 h cool-down, all-member notifications).
- Removing a member revokes tokens but does not brick the device key (allows re-invite into another family).
