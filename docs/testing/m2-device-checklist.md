# M2 device checklist — core flow (two physical Android devices)

M2 exit criterion (PRODUCT.md §18): **end-to-end real ₹1 payment from the
parent's phone request to the Paid screen on two real devices.**

Automated checks already cover pure logic and view-model flows on JVM:
`./gradlew :shared:allTests :composeApp:testDebugUnitTest`. Everything below
is the manual pass that cannot be proven in CI, including the pending M0
spikes handled defensively.

## Build & install

Local toolchain (ADR-010; nothing under `C:` or inside the repo):

```powershell
$env:JAVA_HOME='D:\devtools\jdk-21.0.13.1+2'
$env:ANDROID_HOME='D:\devtools\android-sdk'
$env:ANDROID_SDK_ROOT='D:\devtools\android-sdk'
$env:ANDROID_USER_HOME='D:\devcaches\android'
$env:GRADLE_USER_HOME='D:\devcaches\gradle'
$env:Path="$env:JAVA_HOME\bin;$env:ANDROID_HOME\platform-tools;$env:Path"
cd D:\ParivaarPay\mobile
.\gradlew.bat :shared:allTests :composeApp:testDebugUnitTest :androidApp:assembleDebug --console=plain
.\gradlew.bat :androidApp:installDebug --console=plain
```

Or `.\scripts\dev.ps1 mobile-test` / `mobile-apk` / `mobile-install`.
Debug builds allow cleartext HTTP to a LAN/emulator dev backend
(`http://10.0.2.2:8080` emulator default; use `http://<PC-LAN-IP>:8080` for
physical phones on the same Wi-Fi). Release builds require HTTPS.

Devices: parent phone (Maa) and approver/admin phone (Family), both Android
9+ (min SDK 29). Start backend: `.\scripts\dev.ps1 up`, `migrate`, `run`.

## A. Onboarding & family setup (F-ONB-01..05, F-FAM-01..07)

| # | Step | Expected | Pass |
|---|---|---|---|
| A1 | Fresh install on approver phone: choose "I'm setting up my family for..." | Admin setup screen | [ ] |
| A2 | Create family: your name, family name, 6-digit PIN + confirm; mismatch/format errors | Inline validation; success shows one-time recovery code | [ ] |
| A3 | Copy recovery code, tap "I've saved this code" | Family requests screen; recovery code shown once only | [ ] |
| A4 | Family tab -> Invite Maa: QR + link + expiry shown | QR renders; Copy link and Share link work | [ ] |
| A5 | Parent phone: fresh install -> "Someone is setting up for me" -> Scan invite QR (or paste link), enter name, join | Camera scanner reads the invite QR; pending screen appears | [ ] |
| A6 | Approver: Family tab -> pending member -> Confirm | Within ~1.5 s parent phone moves to Maa home showing "Namaste, <name>" | [ ] |
| A7 | Parent taps Call <admin> | Dialer opens (number prefilled if contact name matches & permission granted, else manual) | [ ] |
| A8 | Invite approver as well; confirm on second phone | Second phone lands in Family mode | [ ] |

## B. Maa request flow (F-PAY-01..10)

| # | Step | Expected | Pass |
|---|---|---|---|
| B1 | Maa home: 3 large buttons + Settings; TTS reads key prompts (if voice installed) | Home legible at large font; buttons >= 80dp | [ ] |
| B2 | Tap Scan and pay; deny camera once then allow | Permission handled defensively; live camera preview; no gallery option | [ ] |
| B3 | Scan a non-payment QR / plain text QR | "This is not a payment QR" (or invalid QR), spoken; Scan again + Back | [ ] |
| B4 | Scan a shop UPI QR (static) | Payee name large, merchant/person badge, UPI ID, family limit shown | [ ] |
| B5 | Enter amount with big keypad: 0, above family limit, valid ₹ amount | Inline validation keys rendered in chosen language; valid opens Waiting | [ ] |
| B6 | Scan dynamic QR with `am` (fixed amount) | Amount shown fixed; keypad hidden | [ ] |
| B7 | Waiting screen | Shows amount/payee, "Waiting for family", spoken; Call <admin> works | [ ] |
| B8 | Tap Cancel request before approval | Status becomes Cancelled -> red "Payment not done" screen with reason; Retry/Home works | [ ] |
| B9 | Scan My shops (after admin seeds a shop via API) | List shows label/VPA; tapping asks amount and submits with `SAVED_SHOP` | [ ] |
| B10 | Open Settings -> wrong PIN, then correct admin PIN | Wrong PIN shows localized error; correct unlocks settings | [ ] |
| B11 | Change language to Hindi and back | All strings switch; chosen language persists after app restart | [ ] |

## C. Family approval, UPI & result (F-APR-01..07, F-CONF-01..05)

| # | Step | Expected | Pass |
|---|---|---|---|
| C1 | Family home -> Requests tab after B5 | Request card shows payee, amount, requester, time, risk badge | [ ] |
| C2 | Open request detail | Screen is FLAG_SECURE (no recents screenshot / screen recording); payee VPA, amount, requester, time, risk reasons, merchant badge; Back returns | [ ] |
| C3 | Tap Pay with UPI app | Android chooser appears with installed UPI apps; ParivaarPay never auto-opens one | [ ] |
| C4 | Complete a **₹1 real payment** to own VPA / controlled merchant QR in UPI app | UPI app pays; on return request becomes Paid (or "Did it go through?" prompt if app returned no/unclear result) | [ ] |
| C5 | Parent phone within ~1.5–2 s polling | Paid screen: green tick, amount, payee, approver/requester, time, UTR (if returned), spoken "Money sent" | [ ] |
| C6 | Simulate failure (cancel in UPI app or wrong PIN) | `UNCONFIRMED` -> approver prompt "Did the payment go through?" -> Yes = Paid, No = Failed; or explicit failure -> Failed | [ ] |
| C7 | Parent phone after Failed/Declined/Expired | Red "Payment not done" with matching reason + Call admin + Try again | [ ] |
| C8 | Decline flow: open Decline dialog, pick reason + note, submit | Request becomes Declined; parent sees "Your family declined" | [ ] |
| C9 | Claim/lock: two approver phones open same request, both tap Pay | First gets UPI chooser (lock); second sees `LOCK_HELD` with holder display name ("Priya is paying...") and no chooser | [ ] |
| C10 | Back out before launch / release lock | Lock releases; other approver can pay; request returns to Pending | [ ] |
| C11 | Optional cosign: admin enables threshold via API (rules update), parent requests above threshold | Approver sees "Needs a second approver's OK"; cannot pay until another approver cosigns; requester/self cannot cosign | [ ] |
| C12 | Red gate: trigger RED risk (if M4 collectors not present, craft via backend test route or seeded fixture) | Detail explains reasons; "Call <requester> first" opens dialer; Pay enabled only after call or 60 s countdown | [ ] |
| C13 | UPI app missing / no handler scenario | "No UPI app found" dialog with Copy UPI ID and amount fallback | [ ] |

**M2 exit gate:** C4 + C5 pass with a real ₹1 payment across the two devices,
and A1–A8, B1–B11, C1–C13 are checked or explicitly deferred with a note.

## D. Pending [VERIFY] / M0 spike items (handled defensively)

These are assumptions from PRODUCT.md that must be confirmed on hardware.
Until then the app uses the stated defensive behaviour.

| # | Item | Defensive M2 behaviour | Manual verification | Pass |
|---|---|---|---|---|
| D1 | UPI result extra shape / keys per app | Parse `response` or loose extras defensively; unknown -> UNCONFIRMED -> manual confirm prompt | Fill docs/testing/upi-compat-matrix.md with a ₹1 payment per app (GPay, PhonePe, Paytm, BHIM, bank app) | [ ] |
| D2 | Prefilled amount / `tr` acceptance for P2P vs merchant | Always include `pa,pn,am,cu,tn,tr`; if app blocks, use Copy UPI ID & amount fallback | Record in compat matrix; adjust UPI builder if a tested app rejects `tr`/`am` | [ ] |
| D3 | Camera chooser result forwarding through `Intent.createChooser` | Activity Result API + chooser; if no result forwarded, maps to UNCONFIRMED | Check C4/C6 across OEMs; use direct chooser start if needed | [ ] |
| D4 | Real BharatQR/EMVCo TLV layouts | Tolerant parser + synthetic fixtures; malformed -> "invalid QR" | Scan 10 real shop QRs; add payloads to fixtures/qr/README.md | [ ] |
| D5 | CallScreeningService role (M4 collectors not built in M2) | Snapshot reports neutral call/app context + real permission booleans; no raw calls/contacts/notifications uploaded | Re-check in M4 device pass | n/a (M4) |
| D6 | Camera & contacts permissions on OEM ROMs | Camera requested at scan; contacts read only by name when already granted; otherwise dialer opens empty | Test on at least one non-Pixel OEM | [ ] |

## E. Regression / hygiene

| # | Check | Pass |
|---|---|---|
| E1 | App relaunch returns to correct mode (Maa vs Family) without re-invite | [ ] |
| E2 | Airplane mode during request submit / polling shows localized network error; retry succeeds with same idempotency key (no double request) | [ ] |
| E3 | Rotate/background on approval detail: no crash, screen protection stays on while detail open | [ ] |
| E4 | Logcat contains no UPI PINs, phone numbers from contacts, raw call logs or notification text | [ ] |
| E5 | `python scripts/check_mobile_i18n.py` passes; en/hi strings reviewed by a Hindi reader | [ ] |
