# UPI app compatibility matrix (M0 Spike A / F-APR-05 / §8.5)

Status: **template — real-device values pending**. ParivaarPay never moves
money, sees a UPI PIN, or calls bank APIs (ADR-001). It launches a standard
`upi://pay` intent through Android's chooser and parses the returning result
defensively. Real UPI app behaviour is marked **[VERIFY]** in PRODUCT.md and
must be filled in by hand on physical devices (a ₹1 payment to your own VPA
and to a small merchant QR you control).

## How the app currently behaves (M2, defensive defaults)

- `hasUpiApp()` queries `upi://pay` handlers; the `<queries>` manifest entry
  declares visibility on Android 11+.
- Launch uses `Intent.ACTION_VIEW` with `upi://pay?...` and
  `Intent.createChooser(...)`; no UPI app is auto-selected.
- UPI URI carries `pa`, `pn`, `am`, `cu=INR`, `tn=ParivaarPay <shortId>`,
  `tr=PP<shortId>`. If a UPI app rejects `tr`/prefilled amounts, results show
  up in the matrix below and the fallback path covers the payer.
- Result extras: `response` string extra is preferred; otherwise loose
  extras are serialized as `key=value&...`; no extras + `RESULT_CANCELED`
  maps to `UNCONFIRMED`. `UpiResultParser` accepts `Status`/`txnStatus`/
  `txnStatusDesc` values `SUCCESS` / `FAILURE` / `FAILED` case-insensitively
  and extracts `txnRef`/`txnId`/`approvalRefNo`/`rrn`/`utr`. Anything else
  becomes `UNCONFIRMED`, which asks the approver "Did the payment go
  through?" (never assumes success).
- If no UPI app is installed the approver sees a "Copy UPI ID and amount"
  fallback.
- Locking, launch marker (`launchedAt`), result submission and late
  `UNCONFIRMED` confirmation are enforced server-side; the client mirrors
  them (docs/BACKEND.md D-10..D-12).

## Test procedure

For each UPI app on a physical Android phone (min SDK 29, with app installed
and logged in), debug build installed:

1. Start local backend (`.\scripts\dev.ps1 up; .\scripts\dev.ps1 migrate;
   .\scripts\dev.ps1 run`) and point the app at it (Onboarding -> server URL
   `http://<lan-ip>:8080`; debug builds allow cleartext).
2. Join as approver/ admin, get a ₹1 payment request from the parent phone
   (or create one via the Maa flow against a real shop/own VPA QR).
3. Tap **Pay with UPI app**, pick the app under test, and observe.
4. Record one row per app and per mode (P2P personal VPA vs merchant VPA),
   and note the exact `response` payload keys/values seen in logcat.

> Only ever send ₹1 test payments to your own VPA or a merchant QR you
> control. Never use a real stranger's QR for spikes.

## Matrix

Fill each cell with `YES` / `NO` / `PARTIAL` plus notes. Keep raw result
payload examples under the table (redact real UTRs/UPI IDs before commit).

| Field | Google Pay | PhonePe | Paytm | BHIM | Bank app (name: ____) |
|---|---|---|---|---|---|
| App version tested | | | | | |
| Phone / Android version | | | | | |
| Chooser shows app / intent opens [VERIFY] | | | | | |
| P2P personal VPA: `pa` honoured | | | | | |
| P2P personal VPA: prefilled `am` accepted | | | | | |
| Merchant VPA: prefilled `am` accepted | | | | | |
| `tr` param accepted for P2P (or ignored safely) | | | | | |
| `tn` shown as note | | | | | |
| Result returned after pay (success) | | | | | |
| Result returned after cancel/back | | | | | |
| Result returned on failure (wrong PIN/insufficient) | | | | | |
| Extra key for result (e.g. `response`) | | | | | |
| Status values seen (`SUCCESS` / `FAILURE` / other) | | | | | |
| Txn ref key seen (`txnRef` / `txnId` / `rrn` / ...) | | | | | |
| Parser mapped to `PAID` correctly (after confirm if `UNCONFIRMED`) | | | | | |
| Parser mapped failure to `FAILED` | | | | | |
| Fallback copy VPA+amount usable when intent blocked | | | | | |

## Raw payload samples (redacted)

```
# App / scenario:
# Extra bundle keys:
# response string:
```

## Known risks / mitigations (PRODUCT.md R1)

- **Prefilled amount restricted for P2P or by caller verification:** the
  chooser still opens the payee; if the amount is not prefilled the approver
  types it in the UPI app. If the app blocks the intent entirely, use the
  copy-details fallback. Record under "prefilled am accepted = NO".
- **`tr` rejected:** `UpiUriBuilder.defaultTxnRef` is short (`PP<shortId>`).
  If an app rejects it, make it optional behind the matrix result; the backend
  still requires a launch marker and confirmation.
- **Result not returned / app killed:** maps to `UNCONFIRMED`; approver
  confirms manually. Parent's screen updates via polling (M2) or WebSocket
  (M3).
- **UPI PIN / screens:** ParivaarPay never reads or overlays UPI app screens,
  never uses Accessibility APIs, and sets `FLAG_SECURE` on approval details.

## Status checklist

- [ ] Google Pay row completed with a real ₹1 payment
- [ ] PhonePe row completed
- [ ] Paytm row completed
- [ ] BHIM row completed
- [ ] At least one bank UPI app row completed
- [ ] Any parser gaps turned into fixtures (`fixtures/qr/README.md`) and tests
- [ ] Findings copied to M2 exit notes / release notes
