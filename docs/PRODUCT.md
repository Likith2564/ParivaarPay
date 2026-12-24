# ParivaarPay — Product & Architecture Specification

> **Working name:** ParivaarPay (placeholder; rename freely, then do a find-and-replace across the repo).
> **Document owner:** You (solo builder). **Status:** v1.0 spec for private build. **Date:** December 2026.
> **Distribution scope:** Private GitHub repo + private test builds installed on family devices. No Play Store / App Store in this phase.

---

## 0. How to use this document with Claude Code

1. Create a private GitHub repo and put this file at `docs/PRODUCT.md`.
2. Create a `CLAUDE.md` at the repo root using the template in **§19**.
3. Work milestone by milestone (**§18**). A good prompt pattern:
   > "Read docs/PRODUCT.md. Implement milestone M1 (§18) following §9 (backend), §10 (data model) and §11 (state machines). Write tests first for the state machine. Stop and summarize when M1's exit criteria are met."
4. Every requirement has an ID (e.g. `F-PAY-03`). Reference IDs in commits, issues and prompts so work stays traceable.
5. Items marked **[VERIFY]** are assumptions that must be checked on a real device or against current docs before relying on them. Do the M0 spikes first — they de-risk the whole project.

---

## 1. Problem and vision

### 1.1 The problem
Many Indian parents and grandparents are uncomfortable doing UPI payments themselves. Their children often live in other cities. Today families cope by:
- the parent carrying cash, or
- the parent photographing a shop QR and sending it on WhatsApp, and the child paying it, or
- the parent using UPI alone, which exposes them to scams (digital arrest, fake KYC, "scan this QR to receive money", screen-sharing frauds).

Elderly users are disproportionately targeted by scams where a caller isolates and frightens them until they send money.

### 1.2 The vision
**A family-run UPI for parents.** The parent scans a shop's QR code in a very simple app and says the amount. The child gets the request, sees whether anything looks risky, and pays from their own UPI app. The parent's phone confirms the payment in their language.

Because the parent's phone **cannot move money on its own**, a scammer cannot make the parent pay through this app. Every rupee passes through a trusted family member who sees the context (unknown caller, screen-sharing app open, unusual amount).

### 1.3 One-line pitch
"Your parents scan, you pay — and no scammer can get between you."

---

## 2. Goals, non-goals, and scope for this phase

### 2.1 Goals (this phase)
- G1. A parent with no UPI knowledge can complete a shop payment (with family approval) without help.
- G2. A family approver can approve and pay a request in under 60 seconds.
- G3. Risky situations (unknown long call, screen-share app, odd payee/amount) are surfaced on the approval screen with plain-language reasons.
- G4. Multilingual from day one (architecture supports all 22 scheduled languages; ship at least 3).
- G5. Privacy-first: the parent's contacts, call logs and notifications never leave the parent's phone; only derived signals do.
- G6. A codebase and documentation good enough to open-source later.

### 2.2 Non-goals (this phase)
- NG1. **No money handling.** The app never holds funds, never sees a UPI PIN, never talks to banks or NPCI. Payments always happen inside licensed UPI apps.
- NG2. No Play Store / App Store release.
- NG3. **No auto-pay.** Because the approver pays with their own PIN in their own UPI app, "auto-approved" payments are not technically possible in this architecture. (Families who need the parent to pay alone should use NPCI's **UPI Circle** full delegation inside a UPI app — documented as user guidance, not built.)
- NG4. No crowdsourced spam-number database (Indian caller-ID regulations apply to such apps — out of scope).
- NG5. No Accessibility-API features (screen reading/automation). Google restricts these and they resemble malware behavior.
- NG6. No medicine reminders, location tracking, or health features.
- NG7. iOS builds are a stretch goal (see §8.9).

### 2.3 Success criteria for the private pilot
| Metric | Target |
|---|---|
| Parent completes scan → request without help (after setup) | ≥ 80% of attempts |
| Median time scan → "paid" shown on parent's phone | < 90 s |
| Requests approved within 2 min (when approver available) | ≥ 70% |
| Red-risk alerts that were genuinely suspicious (pilot judgement) | tracked, no target yet |
| Crash-free sessions | ≥ 99% |
| Families still using it after 2 weeks | ≥ 3 of 5 |

---

## 3. Users and roles

### 3.1 Personas
- **Kamla (68), protected member.** Uses WhatsApp calls and YouTube. Never set up UPI. Speaks Hindi (or Bengali/Tamil/etc.). Reads large text slowly. Trusts authority figures on the phone.
- **Rahul (27), admin.** Works in another city. Uses Google Pay/PhonePe daily. Set up the family. Wants to help without getting a call for every ₹50.
- **Priya (31), approver.** Rahul's sister. Lives closer to parents. Can approve when Rahul is busy.

### 3.2 Roles (RBAC)
| Role | Who | Can |
|---|---|---|
| `ADMIN` | Exactly one per family (transferable) | Everything: invite/remove members, change rules, approve/pay, view audit log |
| `APPROVER` | 0..n | Approve/decline/pay requests, view activity. Cannot change rules or members |
| `PROTECTED` | 1..n | Create payment requests, see own history, trigger "call family". Cannot change anything |

Rules:
- `F-ROLE-01` A device belongs to at most one family.
- `F-ROLE-02` A `PROTECTED` member can never join/switch families by themselves (see §12.4).
- `F-ROLE-03` Admin transfer requires current admin approval + 24 h cool-down + notification to all members.

---

## 4. Glossary (UPI basics for the builder)

| Term | Meaning | Relevance |
|---|---|---|
| UPI | India's real-time payment system, run by NPCI | The rails we hand off to |
| NPCI | National Payments Corporation of India | Sets rules; we don't integrate directly |
| VPA / UPI ID | Address like `shop@okaxis` | Encoded in every QR |
| TPAP / PSP app | Licensed UPI apps (Google Pay, PhonePe, Paytm, BHIM) | Only they move money |
| UPI PIN | Secret that authorizes a debit | Only ever typed into a UPI app, never ours |
| UPI deep link | `upi://pay?pa=...&pn=...&am=...` | How we open the approver's UPI app pre-filled |
| Static vs dynamic QR | Static: no amount. Dynamic: amount included (POS terminals) | Parser must handle both |
| `mc` (MCC) | Merchant category code in the link; `0000` or absent ≈ person-to-person | Free "is this a shop?" signal |
| UTR / txn ref | Bank reference number of a completed payment | Shown on confirmation screen |
| Collect request | "Pull" payment request between people | **Discontinued for P2P by NPCI from 1 Oct 2025** — do not design around it |
| UPI Circle | NPCI feature: primary user delegates payments to secondary users (full or partial delegation) | Out of scope; mentioned in user guidance |
| 1930 | National cyber-fraud helpline | Golden-hour reporting |
| 1600 series | Number series TRAI mandated for banks/financial institutions' service and transaction calls | A "bank" calling from an ordinary mobile is suspicious |
| CNAP | Network-level caller name display being rolled out by telcos | Parent's phone may show verified names; app access unknown **[VERIFY]** |

---

## 5. Functional requirements

### 5.1 Onboarding and family setup (`F-ONB`)
- `F-ONB-01` First launch asks: **"I'm setting this up for my family"** (→ admin flow) or **"Someone is setting this up for me"** (→ join flow) or **"I'm joining as a helper"** (→ approver join flow).
- `F-ONB-02` Admin flow: enter display name → create family → choose app language for self → land on Family home.
- `F-ONB-03` No phone number or OTP is required in this phase. Identity is device-bound (§9.4). **Never** build a flow where the parent reads an OTP aloud to anyone.
- `F-ONB-04` Admin is shown a **recovery code** once (to re-link a new phone). Stored hashed server-side.
- `F-ONB-05` Protected-member setup is a guided checklist the admin completes **on the parent's phone**: language → name/photo → permissions (each with a one-line why, in the parent's language) → "My shops" (optional) → payment mode question (§5.8) → lock Maa mode.
- `F-ONB-06` Exiting Maa mode or opening settings on the parent's phone requires the admin's PIN (4–6 digits, set during setup, verified server-side).

### 5.2 Invites and membership (`F-FAM`)
- `F-FAM-01` Admin can create an invite for role `APPROVER` or `PROTECTED`.
- `F-FAM-02` Invite = random 128-bit token, single-use, expires in 24 h, stored hashed. Shareable as link (`https://<host>/i/<token>`, opens app via App Links) or QR.
- `F-FAM-03` Redeeming an invite puts the member in `PENDING_CONFIRMATION`. Admin sees device model, OS version, join time, chosen name and must tap **Confirm**. Only then is the member `ACTIVE`.
- `F-FAM-04` In-person parent setup shortcut: parent's phone scans a QR shown on the admin's phone; admin confirmation still required (one tap, since both phones are together).
- `F-FAM-05` Every membership change (join, leave, remove, role change, admin transfer) notifies **all** family members.
- `F-FAM-06` Admin can remove any member; removal revokes that device's tokens immediately.
- `F-FAM-07` A family can have up to 2 protected members and up to 5 approvers in this phase.

### 5.3 Creating a payment request — protected member (`F-PAY`)
- `F-PAY-01` Maa home shows at most three primary actions: **Scan and pay**, **My shops**, **Call <admin name>**.
- `F-PAY-02` Scan uses the live camera only; there is no gallery import in Maa mode. `qr_source = IMAGE` is reserved for a future admin-only "import QR image" feature and for Family-mode imports, and is a risk signal (§11.3). Note: a QR shown on another phone's screen and scanned by camera cannot be told apart from a printed one — the teaching prompt (`F-SAFE-05`) covers that case.
- `F-PAY-03` QR parser supports: (a) `upi://pay?...` URI QRs; (b) EMVCo/BharatQR TLV QRs carrying UPI merchant info **[VERIFY tag layout against real QRs]**. Non-UPI QRs show "This is not a payment QR" (spoken).
- `F-PAY-04` After scan, show payee name large, then ask amount: big numeric keypad + optional voice entry ("Say the amount"). Amount is shown back in large digits with Indian grouping (₹1,00,000) and read aloud for confirmation.
- `F-PAY-05` If the QR is dynamic and contains `am`, use it and do not allow editing (respect `mam` if present).
- `F-PAY-06` On confirm, the app captures a **context snapshot** (§11.2) and sends the request. Screen changes to "Waiting for Rahul/Priya." with a spoken message and a **Call** button. Calls open the system dialer pre-filled with an optional family member phone number; the user places the call. If no number is saved, the existing on-device contact-name lookup/fallback remains.
- `F-PAY-07` Requests expire after 10 minutes if not acted on; parent hears "No one approved. Please try again or pay cash."
- `F-PAY-08` Parent can cancel a pending request.
- `F-PAY-09` Amount limits: min ₹1, max configurable by admin (default ₹10,000 per request).
- `F-PAY-10` Money is always stored as integer **paise**.

### 5.4 Approving and paying — approver (`F-APR`)
- `F-APR-01` Approvers get a push notification within seconds: "Maa wants to pay ₹200 to Sharma General Store".
- `F-APR-02` Approval card shows: payee name + VPA, merchant/person badge, amount, time, risk badge (green/yellow/red), and **plain-language reasons** (localized).
- `F-APR-03` Actions: **Pay with UPI app**, **Decline** (optional reason, spoken to parent), **Call Maa**.
- `F-APR-04` **Red risk gating:** for red requests the primary button is **Call Maa first**. "Pay anyway" becomes available only after the call button was tapped, or after a 60-second wait.
- `F-APR-05` "Pay with UPI app" launches a `upi://pay` intent with payee, amount, note (`tn = "ParivaarPay <shortId>"`) and a transaction reference (`tr`) **[VERIFY which apps accept `tr` for P2P]**. Android shows the app chooser; remember the approver's last choice as a hint.
- `F-APR-06` First approver to tap Pay takes a **lock** on the request (status `APPROVING`); other approvers see "Priya is paying…". Lock expires after 5 minutes if no result.
- `F-APR-07` Optional co-sign: admin can require a second approver's "OK" before Pay is enabled for amounts above a threshold (default off).

### 5.5 Payment confirmation (`F-CONF`)
- `F-CONF-01` When the UPI app returns, parse its response (§8.5). On `SUCCESS`, mark `PAID` with UTR/txn ref.
- `F-CONF-02` If the response is missing/ambiguous, mark `UNCONFIRMED` and ask the approver "Did the payment go through?" (Yes / No / Not sure). Optional auto-confirm via the approver's bank notification (§5.9).
- `F-CONF-03` Parent's phone auto-switches to the **Paid screen** with no action required: large green tick, "₹200 paid to Sharma General Store", time, UTR, and "Paid by Rahul for Kamla". Spoken: "Paisa chala gaya" (localized).
- `F-CONF-04` Paid screen stays until dismissed and is reachable from history, so it can be shown to the shopkeeper.
- `F-CONF-05` On `FAILED` / `DECLINED` / `EXPIRED`, parent gets a clear red screen + spoken explanation + "Call" button.

### 5.6 Safety signals and risk (`F-SAFE`) — details in §11
- `F-SAFE-01` Detect whether the parent is on a call, whether the caller is in contacts, call duration, international numbers.
- `F-SAFE-02` Detect WhatsApp voice/video calls via WhatsApp's ongoing-call notification (requires notification access; optional).
- `F-SAFE-03` Detect recently used screen-sharing/remote-control apps (usage access).
- `F-SAFE-04` Detect payment apps opened during a risky call (if the parent has her own UPI app; §5.8) and alert the family immediately — this alert works even without a ParivaarPay request.
- `F-SAFE-05` Teaching prompts on the parent's phone: "Scanning a QR never gives you money", "Police never ask for money on calls", "Real bank calls come from 1600 numbers".
- `F-SAFE-06` **Family code word:** admin sets a word; app reminds the parent "If someone says they're Rahul and needs money, ask for the family word."
- `F-SAFE-07` All signal collection happens on-device; only the derived snapshot (§11.2) leaves the phone.

### 5.7 Fraud response — golden hour (`F-FRAUD`)
- `F-FRAUD-01` "Report fraud" button on every paid request and on safety alerts.
- `F-FRAUD-02` Report screen: one-tap dial **1930** (opens dialer; user presses call), pre-filled summary (amount, time, UTR, payee VPA, payer bank app) with **Copy**, link to the national cybercrime portal, and a visible "time since payment" counter.
- `F-FRAUD-03` Logged in the audit log; all approvers notified.

### 5.8 Parent's own UPI (payment-mode question at setup) (`F-MODE`)
- `F-MODE-01` Setup asks: "Does Maa use her own UPI app?"
  - **No (recommended):** guidance to not keep a bank-linked UPI app on her phone. Maximum protection.
  - **Yes:** guidance to lower her bank's daily UPI limit; enable `F-SAFE-04` and `F-MODE-02`.
- `F-MODE-02` (Optional, needs notification access) Read bank/UPI debit notifications on the parent's phone and alert the family on unusual debits (new payee, large amount, night).

### 5.9 Approver bank-notification confirmation (optional) (`F-NOTIF`)
- `F-NOTIF-01` With notification access on the approver's phone, match a debit notification (amount ± 0, within 3 min of launching the UPI app) to auto-confirm `UNCONFIRMED` requests. Feature-flagged; off by default.

### 5.10 Language and voice (`F-I18N`)
- `F-I18N-01` Every user-facing string is a resource key. No hard-coded text.
- `F-I18N-02` Ship v0.x with **English, Hindi, + 1 pilot language** (choose from the pilot families). Architecture supports all 22 scheduled languages.
- `F-I18N-03` Parent's language set at setup; changeable by admin remotely. Approver's UI follows their own choice; reasons shown to approvers in the approver's language.
- `F-I18N-04` Fixed voice prompts are **pre-recorded clips** per language (`assets/audio/<lang>/<key>.mp3`). Fallback: Android `TextToSpeech` if a clip is missing.
- `F-I18N-05` Dynamic speech (payee names, amounts) uses Android TTS where the language is supported; Bhashini TTS as an optional fallback **[VERIFY API terms and latency]**.
- `F-I18N-06` Voice amount entry: Android on-device `SpeechRecognizer` first; Bhashini ASR fallback (optional). Always confirm the recognized amount visually and by voice.
- `F-I18N-07` Indian number formatting (lakh/crore grouping) everywhere.

### 5.11 Activity, history, audit (`F-HIST`)
- `F-HIST-01` Parent: simple list of last 20 payments with shop photo/name, amount, status icon.
- `F-HIST-02` Approvers: full request history with filters (status, member, date).
- `F-HIST-03` Admin: audit log of security events (§12.6).
- `F-HIST-04` Monthly summary for approvers: total paid per protected member, top shops.

### 5.12 My shops (`F-SHOP`)
- `F-SHOP-01` Saved payees with a photo (taken by parent/admin), local name ("Sabzi wale bhaiya"), VPA.
- `F-SHOP-02` Tapping a saved shop skips scanning. Saved shops reduce risk score (§11.3).
- `F-SHOP-03` A payee is auto-suggested for saving after 3 successful payments.

---

## 6. UX specification

### 6.1 Maa mode design rules (non-negotiable)
- Max **3 primary actions** per screen. One decision per screen.
- Body text ≥ 20 sp, headings ≥ 28 sp, numbers on amount screens ≥ 48 sp. Respect system font scale.
- Touch targets ≥ 64 dp. No swipes, long-presses, or hidden gestures. Tap only.
- Every screen has a speaker button; every state change is spoken automatically.
- High contrast; colour never the only signal (icon + text + voice).
- Never show raw errors, VPAs, or technical words to the parent.
- Haptic feedback on every tap.
- The app must be usable with zero reading for the core path (icons + voice).

### 6.2 Maa mode screens
1. **Home** — greeting, last payment status card, [Scan and pay] [My shops] [Call Rahul].
2. **Scanner** — full-screen camera, big "Point at the shop's QR" + voice.
3. **Payee confirm** — shop photo (if saved) / name large: "Pay Sharma General Store?" [Yes] [No].
4. **Amount** — keypad + mic button; "₹200" shown huge; [Send to Rahul].
5. **Waiting** — animated but calm; "Asking Rahul…"; [Call Rahul] [Cancel].
6. **Paid** — green; amount, shop, time, UTR, "Paid by Rahul for Kamla"; [Done].
7. **Not paid** — red; reason in plain words; [Call Rahul] [Done].
8. **Safety warning** (full-screen when triggered) — e.g. "Are you on a call with someone you don't know? Police and banks never ask for money on a call." [Hang up and call Rahul] [I'm safe].
9. **My shops** — grid of photo cards.

### 6.3 Family mode screens
1. **Requests** (home) — pending cards on top (risk-coloured), then recent activity.
2. **Request detail / approval** — as `F-APR-02`.
3. **Family** — members, roles, devices, invite, remove.
4. **Rules** — per-member max amount, co-sign threshold, quiet hours, language, code word.
5. **Shops** — manage saved shops per protected member.
6. **Safety alerts** — timeline of signals (e.g. "Unknown call 42 min + AnyDesk opened").
7. **Report fraud** — `F-FRAUD-02`.
8. **Settings** — own language, notifications, UPI app preference, recovery code, about.

### 6.4 Copy tone
Warm, short, respectful ("Maa", "Papa" configurable). Never blame the parent. Approver-facing reasons are factual: "On a call with an unknown number for 38 min".

---

## 7. System architecture

### 7.1 Overview

```mermaid
flowchart LR
  subgraph ParentPhone[Parent phone - Android - Maa mode]
    UI1[Compose UI]
    SIG[Safety signal collectors<br/>call screening, contacts check,<br/>usage stats, notification listener]
    QR[QR scanner + parser]
  end
  subgraph ApproverPhone[Approver phone - Android/iOS - Family mode]
    UI2[Compose UI]
    UPI[UPI intent launcher<br/>+ response parser]
  end
  subgraph Backend[Go backend]
    API[REST API]
    WS[WebSocket hub]
    RISK[Risk engine v1]
    PUSH[Push sender - FCM]
    DB[(PostgreSQL)]
  end
  UPIAPPS[[Google Pay / PhonePe / Paytm / BHIM]]

  QR --> UI1
  SIG --> UI1
  UI1 -- HTTPS --> API
  UI2 -- HTTPS --> API
  UI1 <-- WSS --> WS
  UI2 <-- WSS --> WS
  API --> RISK
  API --> DB
  API --> PUSH
  PUSH -. FCM .-> ParentPhone
  PUSH -. FCM .-> ApproverPhone
  UPI -- upi://pay intent --> UPIAPPS
  UPIAPPS -- result --> UPI
```

### 7.2 Key architectural decisions (ADR summary)
| # | Decision | Rationale | Alternatives rejected |
|---|---|---|---|
| ADR-1 | Hand off payments via `upi://pay` intents; never touch money | No licence needed; PIN stays in licensed apps; legally simple | Becoming a TPAP (needs NPCI/bank partnership); collect requests (discontinued for P2P) |
| ADR-2 | Kotlin + Compose Multiplatform for the app | Maa mode needs deep Android APIs (call screening, usage stats, notification listener) with no bridge; CMP iOS is stable, enabling iOS Family mode later | Flutter (needs Kotlin bridges anyway); Rust/Dioxus (young mobile ecosystem, webview UI) |
| ADR-3 | Go backend + PostgreSQL | Simple, fast, great for WebSockets, single binary deploy, strong resume signal | Firebase-only (less learning/ownership); Rust backend (slower to build) |
| ADR-4 | FCM for push (Android; iOS via APNs through FCM) | Only reliable way to wake devices | Polling only (battery, latency) |
| ADR-5 | Device-bound keypair auth, no phone/OTP | Free (no SMS cost), avoids teaching "share your OTP", strong security | Phone OTP (cost + scam-pattern), passwords (bad for elders) |
| ADR-6 | Signals computed on device; only derived snapshot sent | Privacy; contacts/call logs never leave the phone | Uploading call logs (privacy risk, policy risk) |
| ADR-7 | Rule-based, versioned risk engine with shared JSON test fixtures | Explainable reasons, testable, portable to Rust later | ML model (no training data, unexplainable) |
| ADR-8 | Monorepo | One place for spec, app, backend, fixtures | Multi-repo (overhead for solo dev) |

### 7.3 Tech stack
| Layer | Choice |
|---|---|
| Mobile language/UI | Kotlin 2.x, Compose Multiplatform (Android first; iOS stretch) |
| Mobile DI | Koin |
| Mobile networking | Ktor client + kotlinx.serialization; Ktor WebSockets |
| Mobile local DB | SQLDelight (request cache, shops, outbox) |
| Mobile background | WorkManager (retries/outbox), short-lived foreground service during risky calls |
| QR scanning (Android) | CameraX + ML Kit Barcode Scanning (bundled model, works offline) |
| Push | Firebase Cloud Messaging |
| Backend language | Go 1.2x |
| HTTP router | `chi` |
| DB access | `pgx` + `sqlc` (type-safe generated queries) |
| Migrations | `golang-migrate` |
| WebSockets | `github.com/coder/websocket` |
| Auth tokens | JWT (EdDSA or ES256) via `golang-jwt/jwt` |
| Push (server) | FCM HTTP v1 API (Firebase Admin Go SDK) |
| Logging | `log/slog` (JSON) |
| Config | env vars (`envconfig` or stdlib) |
| Local infra | Docker Compose (Postgres) |
| Testing | Go: `testing` + `testcontainers-go`; Kotlin: `kotlin.test`, Turbine, Compose UI tests |
| CI | GitHub Actions (lint, test, build APK artifact) |
| Hosting (pilot) | Small VPS or free tier, or laptop + secure tunnel for early tests; HTTPS required |

### 7.4 Repository layout

```
parivaarpay/
├── CLAUDE.md
├── README.md
├── docs/
│   ├── PRODUCT.md                # this file
│   ├── adr/                      # one file per ADR
│   ├── api/openapi.yaml          # source of truth for REST API
│   └── testing/upi-compat-matrix.md
├── fixtures/
│   ├── qr/                       # QR payload test vectors (.txt + expected .json)
│   └── risk/                     # risk engine cases (input.json → expected.json)
├── backend/
│   ├── cmd/api/main.go
│   ├── internal/
│   │   ├── auth/                 # device registration, challenge, JWT
│   │   ├── family/               # families, members, roles, rules
│   │   ├── invite/
│   │   ├── request/              # payment requests + state machine
│   │   ├── risk/                 # rule engine v1
│   │   ├── realtime/             # websocket hub
│   │   ├── push/                 # FCM sender
│   │   ├── audit/
│   │   ├── httpapi/              # handlers, middleware, error mapping
│   │   └── platform/             # db, config, clock, ids
│   ├── db/
│   │   ├── migrations/
│   │   └── queries/              # sqlc .sql files
│   ├── sqlc.yaml
│   ├── Makefile
│   └── go.mod
├── mobile/
│   ├── composeApp/               # shared UI (commonMain/androidMain/iosMain)
│   ├── shared/                   # domain, data, networking, i18n keys
│   ├── androidSafety/            # Android-only: call screening, usage stats, notification listener
│   ├── androidApp/               # Android entry point, manifest, permissions
│   └── iosApp/                   # stretch
├── infra/
│   └── docker-compose.yml
└── .github/workflows/
```

---

## 8. Mobile app design

### 8.1 Modes
- One app, one codebase. `AppMode = UNSET | FAMILY | MAA`, persisted locally and confirmed by server membership role (`PROTECTED` → MAA; `ADMIN`/`APPROVER` → FAMILY).
- MAA mode uses a separate navigation graph; FAMILY screens are unreachable without admin PIN.

### 8.2 Module boundaries
- `shared/domain` — pure Kotlin: entities, `RequestStatus`, `Money` (paise), QR parser, risk reason codes, validation. **No Android imports.** Unit-tested against `fixtures/`.
- `shared/data` — API client, WebSocket client, SQLDelight repositories, outbox.
- `composeApp` — screens, view models, theming (separate `MaaTheme` with large type scale).
- `androidSafety` — `CallScreeningService`, `TelephonyCallback`, `NotificationListenerService`, `UsageStatsManager` collectors → emit a `SafetySnapshot` flow.
- `androidApp` — manifest, permission flows, FCM service, UPI intent launcher.

### 8.3 Android permissions & special access
| Capability | API / permission | Used on | Required? | Notes |
|---|---|---|---|---|
| Camera | `CAMERA` | Parent | Yes | QR scanning |
| Microphone | `RECORD_AUDIO` | Parent | Optional | Voice amount |
| Notifications | `POST_NOTIFICATIONS` (API 33+) | Both | Yes | |
| Internet | `INTERNET` | Both | Yes | |
| Contacts (read) | `READ_CONTACTS` | Parent | Yes for safety | Lookup only, on-device |
| Caller number | `RoleManager.ROLE_CALL_SCREENING` → `CallScreeningService` | Parent | Strongly recommended | Only one app can hold the role (conflict with Truecaller etc.). Never block/reject calls — observe only |
| Call state/duration | `READ_PHONE_STATE` + `TelephonyCallback` | Parent | Yes for safety | Number not available from this alone on modern Android |
| App usage | `PACKAGE_USAGE_STATS` (Usage access, special) | Parent | Yes for safety | Detect screen-share/payment apps foregrounded |
| Notification access | `NotificationListenerService` | Parent (WhatsApp calls, bank debits); Approver (debit auto-confirm) | Optional | **Restricted setting** for sideloaded apps on Android 13+; see §16 |
| Draw over apps | `SYSTEM_ALERT_WINDOW` | Parent | Optional (M6+) | For warnings over other apps; may also be restricted for sideloaded apps — prefer high-priority notification + our own activity |
| Foreground service | `FOREGROUND_SERVICE` + type (`specialUse`) | Parent | During risky calls only | Short-lived polling of usage stats while an unknown call is active |
| Accessibility | — | — | **Never** | NG5 |

Each permission request in Maa setup shows a one-screen explanation in the parent's language, completed by the admin.

### 8.4 QR parsing spec (`shared/domain/qr`)
Input: raw decoded string. Output: `ParsedPayee | NotUpi | Invalid`.

1. If string starts with `upi://pay` (case-insensitive): parse query params (URL-decode, `+` as space).
   - Required: `pa` (VPA, validate `^[a-zA-Z0-9.\-_]{2,256}@[a-zA-Z]{2,64}$`), `pn` (may be missing in the wild → fallback to VPA handle).
   - Optional: `am` (decimal string → paise), `mam`, `cu` (must be INR if present), `mc`, `tr`, `tn`, `tid`, `url`, `mode`, `orgid`, `sign`.
   - `isMerchant = mc != null && mc != "0000"`.
2. Else if it looks like EMVCo TLV (starts with `000201`): parse TLV; locate UPI merchant account info (commonly tag `26`, sub-tags containing the VPA) and merchant name (tag `59`), MCC (tag `52`), amount (tag `54`) **[VERIFY with real BharatQR samples]**.
3. Else `NotUpi`.
4. Golden test vectors live in `fixtures/qr/`; both Kotlin and (later) Rust implementations must pass them.

Security: never trust `pn` blindly in risk decisions; display it but base identity on `pa`.

### 8.5 UPI intent launch and result (`androidApp/upi`)
- Build `Intent(Intent.ACTION_VIEW, Uri.parse("upi://pay?pa=..&pn=..&am=..&cu=INR&tn=..&tr=.."))`, wrap with `Intent.createChooser`. Use the Activity Result API.
- Result: most UPI apps return an extra (commonly `"response"`) containing a query-string like `txnId=..&responseCode=..&Status=SUCCESS&txnRef=..` **[VERIFY per app; keys and casing vary]**. Parse defensively, case-insensitively; store sanitized raw response.
- Map: `SUCCESS` → `PAID`; `FAILURE`/`FAILED` → `FAILED`; `SUBMITTED`/`PENDING`/empty/cancelled-without-data → `UNCONFIRMED` → ask approver.
- Known risk: some UPI apps restrict amount-prefilled intents to personal (non-merchant) VPAs or from unverified callers **[VERIFY in M0 spike]**. Mitigation: compat matrix + fallback "Copy UPI ID and amount" flow.
- Package visibility: declare a `<queries>` entry for `upi` scheme intents (Android 11+).

### 8.6 Real-time and offline behaviour
- Both modes open a WebSocket when in foreground; FCM data messages wake the app otherwise.
- Request creation uses an **outbox** (SQLDelight + WorkManager) with an idempotency key so poor connectivity never creates duplicates.
- Parent's waiting screen subscribes to request events; on reconnect it re-fetches request state (server is source of truth).

### 8.7 i18n implementation
- Compose Multiplatform resources: `composeResources/values-<lang>/strings.xml`. Keys are stable, snake_case, namespaced (`maa_home_scan`, `reason_unknown_call_long`).
- Risk reasons travel as **codes + params** (`{code: "UNKNOWN_CALL", params: {minutes: 38}}`) and are rendered in the viewer's language — never as server-built sentences.
- Audio clips: `assets/audio/<lang>/<key>.mp3`, 44.1 kHz mono, normalized loudness; a missing-clip check runs in CI.

### 8.8 Local security
- Device keypair in Android Keystore (EC P-256, non-exportable).
- Tokens in EncryptedSharedPreferences / DataStore + Keystore-wrapped key.
- `FLAG_SECURE` on approval and fraud-report screens (prevents screenshots/recording leaks); **not** on the parent's Paid screen (they may need to show/screenshot it).
- No analytics SDKs. Crash logs scrubbed of VPAs/amounts.

### 8.9 iOS (stretch)
- Only Family mode is planned for iOS (Maa-mode signals don't exist on iOS).
- Needs a Mac + Xcode. Free provisioning installs to your own device with short-lived certificates.
- iOS has no Android-style app chooser for `upi://`; UPI apps register their own URL schemes and there's no result callback **[VERIFY]**. Expect manual "Did it go through?" confirmation on iOS.

---

## 9. Backend design (Go)

### 9.1 Principles
- Postgres is the source of truth; WebSocket/FCM are notifications only.
- All state transitions go through one function per aggregate that validates the state machine (§11) inside a DB transaction with `SELECT ... FOR UPDATE`.
- Every mutating endpoint accepts `Idempotency-Key`.
- Time in UTC in storage; IST in display only.

### 9.2 REST API (v1) — summary
Full contract lives in `docs/api/openapi.yaml` (generate it in M1).

| Method | Path | Who | Purpose |
|---|---|---|---|
| POST | `/v1/devices` | anyone | Register device: `{publicKey, platform, model, osVersion, appVersion, locale}` → `{deviceId}` |
| POST | `/v1/auth/challenge` | device | `{deviceId}` → `{nonce, expiresAt}` |
| POST | `/v1/auth/token` | device | `{deviceId, nonce, signature}` → `{accessToken (15 min), refreshToken (30 d)}` |
| POST | `/v1/auth/refresh` | device | rotate refresh token |
| POST | `/v1/families` | device w/o family | `{displayName, adminName, adminPin}` → family + admin membership + `recoveryCode` (shown once) |
| GET | `/v1/families/me` | member | family, members, rules |
| PATCH | `/v1/families/me/rules` | admin | update rules |
| POST | `/v1/invites` | admin | `{role}` → `{token, url, expiresAt}` |
| POST | `/v1/invites/{token}/redeem` | device w/o family | `{displayName, locale}` → membership `PENDING_CONFIRMATION` |
| POST | `/v1/members/{id}/confirm` | admin | activate pending member |
| DELETE | `/v1/members/{id}` | admin / self-leave (non-protected) | remove member |
| POST | `/v1/members/{id}/verify-admin-pin` | device in Maa mode | `{pin}` → short-lived unlock token |
| POST | `/v1/requests` | protected | create request (payee, amount, snapshot) → request with risk |
| GET | `/v1/requests?status=&cursor=` | member | list |
| GET | `/v1/requests/{id}` | member | detail |
| POST | `/v1/requests/{id}/cancel` | requester | cancel |
| POST | `/v1/requests/{id}/claim` | approver | take payment lock → `APPROVING` |
| POST | `/v1/requests/{id}/decline` | approver | `{reasonCode}` |
| POST | `/v1/requests/{id}/result` | approver (lock holder) | `{status, txnRef, rawResponse}` |
| POST | `/v1/requests/{id}/confirm` | approver | manual confirmation for `UNCONFIRMED` |
| POST | `/v1/requests/{id}/cosign` | approver | co-sign if required |
| POST | `/v1/safety-events` | protected device | standalone alerts (e.g. payment app opened during risky call) |
| POST | `/v1/fraud-reports` | member | log fraud report |
| GET/POST/DELETE | `/v1/shops` | admin (write), member (read) | saved payees |
| PUT | `/v1/devices/me/push-token` | device | FCM token |
| GET | `/v1/audit` | admin | audit log |
| GET | `/v1/ws` | member | WebSocket upgrade (auth via token) |

Errors: RFC 7807 problem+json with stable `code` values (`REQUEST_EXPIRED`, `INVALID_TRANSITION`, `LOCK_HELD`, ...).

### 9.3 WebSocket events (server → client)
`request.created`, `request.updated` (status, lock holder, risk), `member.changed`, `rules.changed`, `safety.alert`. Payload: `{type, familyId, entityId, version, data}`. Clients ignore events with `version` ≤ known version.

### 9.4 Authentication flow
1. App generates EC P-256 keypair in Keystore at first launch.
2. `POST /v1/devices` registers the public key.
3. To get tokens: request challenge nonce → sign `nonce|deviceId` → exchange for JWT.
4. Access JWT claims: `sub=deviceId`, `mid=memberId`, `fid=familyId`, `role`, `exp`.
5. Refresh tokens are opaque, stored hashed, rotated on use; reuse detection revokes the device.
6. Admin recovery: new device + recovery code → becomes admin; old admin device revoked; all members notified; 24 h cool-down before rule changes.

### 9.5 Push
- Data messages (not notification messages) so the app controls display/localization.
- High priority only for: new request (approvers), request result (parent), safety alert (approvers).
- Retry with exponential backoff; drop invalid tokens.

### 9.6 Scheduled jobs
- Expire `PENDING` requests after 10 min; release stale `APPROVING` locks after 5 min (→ `UNCONFIRMED` if launched, else back to `PENDING`).
- Expire invites; purge per retention policy (§12.5).

### 9.7 Observability
- Structured logs with request IDs; never log VPAs or amounts at info level.
- `/healthz`, `/readyz`; basic Prometheus metrics (request counts by status, push failures, ws connections).

---

## 10. Data model (PostgreSQL)

```sql
-- Families and members
CREATE TABLE families (
  id            UUID PRIMARY KEY,
  display_name  TEXT NOT NULL,
  created_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
  recovery_code_hash TEXT NOT NULL
);

CREATE TABLE devices (
  id            UUID PRIMARY KEY,
  public_key    BYTEA NOT NULL,
  platform      TEXT NOT NULL CHECK (platform IN ('android','ios')),
  model         TEXT,
  os_version    TEXT,
  app_version   TEXT,
  push_token    TEXT,
  revoked_at    TIMESTAMPTZ,
  created_at    TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TYPE member_role   AS ENUM ('ADMIN','APPROVER','PROTECTED');
CREATE TYPE member_status AS ENUM ('PENDING_CONFIRMATION','ACTIVE','REMOVED');

CREATE TABLE members (
  id            UUID PRIMARY KEY,
  family_id     UUID NOT NULL REFERENCES families(id),
  device_id     UUID NOT NULL REFERENCES devices(id),
  role          member_role NOT NULL,
  status        member_status NOT NULL,
  display_name  TEXT NOT NULL,
  locale        TEXT NOT NULL DEFAULT 'en',
  created_at    TIMESTAMPTZ NOT NULL DEFAULT now()
);
-- F-ROLE-01: one family per device (active or pending); removed rows don't block re-joining
CREATE UNIQUE INDEX one_family_per_device ON members(device_id) WHERE status <> 'REMOVED';
CREATE UNIQUE INDEX one_admin_per_family ON members(family_id) WHERE role='ADMIN' AND status='ACTIVE';

CREATE TABLE family_rules (
  family_id                UUID PRIMARY KEY REFERENCES families(id),
  admin_pin_hash           TEXT NOT NULL,
  max_amount_paise         BIGINT NOT NULL DEFAULT 1000000,   -- ₹10,000
  cosign_threshold_paise   BIGINT,                             -- NULL = off
  code_word_hint           TEXT,                               -- never store the word itself in plain text
  updated_at               TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE invites (
  id            UUID PRIMARY KEY,
  family_id     UUID NOT NULL REFERENCES families(id),
  role          member_role NOT NULL CHECK (role <> 'ADMIN'),
  token_hash    TEXT NOT NULL UNIQUE,
  created_by    UUID NOT NULL REFERENCES members(id),
  expires_at    TIMESTAMPTZ NOT NULL,
  redeemed_by   UUID REFERENCES members(id),
  redeemed_at   TIMESTAMPTZ
);

-- Saved payees
CREATE TABLE shops (
  id            UUID PRIMARY KEY,
  family_id     UUID NOT NULL REFERENCES families(id),
  for_member_id UUID NOT NULL REFERENCES members(id),
  vpa           TEXT NOT NULL,
  payee_name    TEXT,
  local_label   TEXT,
  photo_url     TEXT,
  is_merchant   BOOLEAN,
  created_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (for_member_id, vpa)
);

-- Payment requests
CREATE TYPE request_status AS ENUM
  ('PENDING','APPROVING','PAID','FAILED','UNCONFIRMED','DECLINED','EXPIRED','CANCELLED');
CREATE TYPE risk_level AS ENUM ('GREEN','YELLOW','RED');

CREATE TABLE payment_requests (
  id              UUID PRIMARY KEY,
  short_id        TEXT NOT NULL UNIQUE,            -- human-friendly, used in UPI note
  family_id       UUID NOT NULL REFERENCES families(id),
  requester_id    UUID NOT NULL REFERENCES members(id),
  idempotency_key TEXT NOT NULL,
  payee_vpa       TEXT NOT NULL,
  payee_name      TEXT,
  payee_mcc       TEXT,
  is_merchant     BOOLEAN NOT NULL,
  shop_id         UUID REFERENCES shops(id),
  amount_paise    BIGINT NOT NULL CHECK (amount_paise > 0),
  qr_source       TEXT NOT NULL CHECK (qr_source IN ('CAMERA','IMAGE','SAVED_SHOP')),
  context         JSONB NOT NULL,                  -- SafetySnapshot (§11.2)
  risk_score      INT NOT NULL,
  risk_level      risk_level NOT NULL,
  risk_reasons    JSONB NOT NULL,                  -- [{code, params}]
  risk_engine_ver TEXT NOT NULL,
  status          request_status NOT NULL DEFAULT 'PENDING',
  version         INT NOT NULL DEFAULT 1,
  lock_holder_id  UUID REFERENCES members(id),
  lock_expires_at TIMESTAMPTZ,
  cosigned_by     UUID REFERENCES members(id),
  decided_by      UUID REFERENCES members(id),
  decline_reason  TEXT,
  upi_txn_ref     TEXT,
  upi_raw_response TEXT,                           -- sanitized
  created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
  expires_at      TIMESTAMPTZ NOT NULL,
  updated_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
  UNIQUE (requester_id, idempotency_key)
);
CREATE INDEX ON payment_requests (family_id, created_at DESC);
CREATE INDEX ON payment_requests (status, expires_at);

CREATE TABLE safety_events (
  id          UUID PRIMARY KEY,
  family_id   UUID NOT NULL REFERENCES families(id),
  member_id   UUID NOT NULL REFERENCES members(id),
  kind        TEXT NOT NULL,      -- e.g. PAYMENT_APP_DURING_RISKY_CALL, UNUSUAL_DEBIT
  context     JSONB NOT NULL,
  created_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE fraud_reports (
  id          UUID PRIMARY KEY,
  family_id   UUID NOT NULL REFERENCES families(id),
  request_id  UUID REFERENCES payment_requests(id),
  reported_by UUID NOT NULL REFERENCES members(id),
  created_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE audit_log (
  id          BIGSERIAL PRIMARY KEY,
  family_id   UUID NOT NULL REFERENCES families(id),
  actor_id    UUID REFERENCES members(id),
  action      TEXT NOT NULL,      -- MEMBER_JOINED, ROLE_CHANGED, RULES_UPDATED, ADMIN_TRANSFER_REQUESTED, ...
  details     JSONB NOT NULL DEFAULT '{}',
  created_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE refresh_tokens (
  id          UUID PRIMARY KEY,
  device_id   UUID NOT NULL REFERENCES devices(id),
  token_hash  TEXT NOT NULL UNIQUE,
  expires_at  TIMESTAMPTZ NOT NULL,
  rotated_at  TIMESTAMPTZ,
  revoked_at  TIMESTAMPTZ
);
```

---

## 11. State machines and risk engine

### 11.1 Payment request state machine

```mermaid
stateDiagram-v2
  [*] --> PENDING: create (protected)
  PENDING --> APPROVING: claim (approver) [cosign ok]
  PENDING --> DECLINED: decline (approver)
  PENDING --> CANCELLED: cancel (requester)
  PENDING --> EXPIRED: 10 min timeout
  APPROVING --> PAID: result SUCCESS
  APPROVING --> FAILED: result FAILURE
  APPROVING --> UNCONFIRMED: result ambiguous / lock timeout after launch
  APPROVING --> PENDING: lock released before UPI launch
  UNCONFIRMED --> PAID: manual confirm Yes / debit-notification match
  UNCONFIRMED --> FAILED: manual confirm No
  PAID --> [*]
  FAILED --> [*]
  DECLINED --> [*]
  CANCELLED --> [*]
  EXPIRED --> [*]
```

Rules:
- Terminal states are immutable (except attaching a fraud report).
- Every transition increments `version` and emits `request.updated`.
- `claim` fails with `LOCK_HELD` if another approver holds an unexpired lock.
- Cancelling while `APPROVING` is **not** allowed (the approver may already be in the UPI app); parent sees "Rahul is paying now".

### 11.2 SafetySnapshot (sent with each request; derived only)
```json
{
  "snapshotVersion": 1,
  "capturedAt": "2026-12-08T10:15:02Z",
  "call": {
    "active": true,
    "channel": "PSTN",                 // PSTN | WHATSAPP | NONE | UNKNOWN
    "callerKnown": false,               // in parent's contacts?
    "callerCountry": "IN",              // from E.164 prefix only
    "callerIsVerifiedSeries": false,    // 1600/1601 series prefix [VERIFY format]
    "durationSec": 2280,
    "maskedNumber": "+91 98xxx xx321"   // optional, admin-enabled; full number never sent by default
  },
  "recentApps": {
    "screenShareAppInLast10Min": true,  // from configurable package list
    "paymentAppInLast2Min": false
  },
  "qrSource": "CAMERA",
  "deviceLocalHour": 23,
  "permissions": { "callScreening": true, "usageAccess": true, "notificationAccess": false }
}
```
Missing permissions produce `UNKNOWN` values, which the engine treats neutrally but the approval card shows: "Safety checks limited (permission off)".

### 11.3 Risk engine v1 (rules, versioned `risk-v1`)
Computed **server-side** (needs payment history), deterministic, explainable. Score = sum of points, capped at 100.

| Code | Condition | Points |
|---|---|---|
| `UNKNOWN_CALL` | PSTN call active and caller not in contacts | +30 |
| `WHATSAPP_UNKNOWN_CALL` | WhatsApp call active with non-contact (instead of `UNKNOWN_CALL`, never both) | +30 |
| `UNKNOWN_CALL_LONG` | either of the above and duration > 10 min (+10) / > 30 min (+20) | +10 / +20 |
| `INTERNATIONAL_CALL` | PSTN caller country ≠ IN | +25 |
| `SCREEN_SHARE_APP` | screen-share/remote app used in last 10 min | +40 |
| `PERSON_NOT_SHOP` | `is_merchant = false` | +15 |
| `NEW_PAYEE` | VPA never paid before by this family | +10 |
| `AMOUNT_UNUSUAL` | > 3× member's 30-day median (+15) / > 10× (+30) | +15 / +30 |
| `LARGE_AMOUNT` | ≥ ₹10,000 | +10 |
| `NIGHT_TIME` | local hour 22:00–05:59 | +10 |
| `QR_FROM_IMAGE` | `qr_source = IMAGE` | +25 |
| `VERIFIED_INSTITUTION_CALL` | unknown caller from 1600/1601 series | −20 (cancels part of `UNKNOWN_CALL`) |
| `SAVED_SHOP` | payee is a saved shop | −20 |

Levels: `0–24 GREEN`, `25–49 YELLOW`, `≥ 50 RED`. Thresholds and points live in config with the engine version stored on each request.

Test fixtures: `fixtures/risk/*.json` — each file is `{input: {...snapshot, history...}, expected: {score, level, reasons}}`. Go tests must pass all fixtures; a future Rust core (stretch) must pass the same fixtures.

### 11.4 Standalone safety alerts (no request)
On the parent's phone, if `UNKNOWN_CALL_LONG` or `SCREEN_SHARE_APP` is true **and** a payment app is opened → `POST /v1/safety-events` (`PAYMENT_APP_DURING_RISKY_CALL`) → high-priority push to all approvers: "Maa opened PhonePe during a 25-min call with an unknown number. Call her now." The parent also sees the safety warning screen (§6.2 #8).

---

## 12. Security, privacy and threat model

### 12.1 Assets
Family membership/roles (who can approve), payment request integrity (payee/amount), parent's privacy (contacts, calls), approver's trust in the risk card.

### 12.2 Threats and mitigations
| Threat | Example | Mitigation |
|---|---|---|
| Scammer joins family as approver/admin | "Scan this QR for KYC" on parent's phone | `F-FAM-03` admin confirmation; protected members can't switch families (`F-ROLE-02`); all-member notifications; admin transfer cool-down |
| Scammer convinces parent to pay | Digital arrest call | Parent can't pay via app; approver sees call context; red gating; standalone alerts |
| Tampered request | MITM changes VPA/amount | TLS everywhere; payee/amount immutable after create; approver sees VPA, not just name |
| Spoofed payee name | QR with `pn=State Bank` for a personal VPA | Show VPA + merchant/person badge; `PERSON_NOT_SHOP` and `NEW_PAYEE` signals |
| Stolen approver phone | Thief approves requests | Approver still needs UPI PIN in UPI app; app lock (biometric) optional on approver devices; admin can revoke device |
| Token theft | Copied tokens | Device-bound keys, short access tokens, refresh rotation with reuse detection |
| Replay / duplicate requests | Flaky network | Idempotency keys, unique constraints |
| Privacy leak | Contacts/call logs uploaded | On-device processing; only derived booleans/durations sent; masked number opt-in |
| Malicious APK impersonation | Fake "ParivaarPay" APK sent on WhatsApp | Private distribution only via ADB/known channel; publish signing-cert SHA-256 in README; never distribute APKs via chat |
| Our app looking like malware | Sensitive permissions | Minimal permissions, no Accessibility, clear in-app disclosures, open-source later |

### 12.3 Privacy principles
- Data minimization: no contact lists, call logs, or notification contents leave the device.
- The parent's phone number is not required for setup or account identity. An optional family contact number may be saved by that member or the admin solely to pre-fill the system dialer for family calls; it is visible only to authenticated members of that same family. No automatic calling, `CALL_PHONE` permission, contact upload, or call-log upload.
- Explain every permission in plain language, in the parent's language.
- Pilot participants give written consent; they can delete their family (hard delete) anytime.

### 12.4 Membership security rules (implement exactly)
1. Redeeming any invite → `PENDING_CONFIRMATION`; only the family admin can activate.
2. A device with an `ACTIVE` `PROTECTED` membership cannot redeem invites. To move, the current admin removes them first.
3. Admin transfer: request → current admin approves → 24 h wait → applied; all members notified at request and at completion; cancellable by current admin during the wait.
4. Admin recovery (lost phone): recovery code → 24 h wait with notifications to all members → applied.
5. Admin PIN: 5 wrong attempts → 15 min lockout; notify admin.

### 12.5 Data retention (pilot)
- Requests and safety events: 180 days, then delete.
- Audit log: 1 year.
- Raw UPI responses: 30 days.
- Deleting a family hard-deletes all rows.

### 12.6 Audit events
`FAMILY_CREATED, MEMBER_INVITED, MEMBER_JOINED_PENDING, MEMBER_CONFIRMED, MEMBER_REMOVED, ROLE_CHANGED, RULES_UPDATED, ADMIN_PIN_FAILED, ADMIN_TRANSFER_REQUESTED, ADMIN_TRANSFER_APPLIED, RECOVERY_USED, DEVICE_REVOKED, FRAUD_REPORTED`.

---

## 13. Notifications matrix

| Event | Parent | Approvers | Admin only |
|---|---|---|---|
| New request | — | push (high) + ws | |
| Request claimed | ws ("Rahul is paying") | ws | |
| Paid / failed / declined / expired | push (high) + voice | ws + push (low) | |
| Safety alert (standalone) | warning screen | push (high) | |
| Member pending confirmation | | | push |
| Membership/role/admin changes | push | push | |
| Fraud report filed | | push | |

---

## 14. Non-functional requirements
- `NFR-01` Request → approver push p50 < 3 s, p95 < 10 s (on 4G).
- `NFR-02` Parent "Paid" screen within 3 s of result submission.
- `NFR-03` App works on Android 10+ (API 29+); tested on at least one low-end device (2–3 GB RAM).
- `NFR-04` APK size < 30 MB (excluding audio packs; audio packs downloadable per language).
- `NFR-05` Battery: no continuous background services except during an active unknown call.
- `NFR-06` Backend handles 100 families on a 1 vCPU / 1 GB instance.
- `NFR-07` All endpoints authenticated except device registration and health.

---

## 15. Testing strategy
1. **Unit tests**
   - Kotlin `shared/domain`: QR parser (fixtures), money formatting (Indian grouping), state machine guards.
   - Go: state machine transitions (table-driven, every valid and invalid edge), risk engine (fixtures), invite rules, auth signature verification.
2. **Integration tests (Go)** with `testcontainers-go` Postgres: full request lifecycle, concurrent claims (only one wins), expiry job, idempotency.
3. **API contract**: OpenAPI validated in CI; generated Kotlin client or hand-written client tested against a local server.
4. **UI tests**: Compose tests for Maa-mode core path; font-scale 200% snapshot.
5. **UPI compatibility matrix** (`docs/testing/upi-compat-matrix.md`): for Google Pay, PhonePe, Paytm, BHIM (+ any bank app the pilot uses): intent opens? amount prefilled? `tr` accepted? result returned? keys/values? P2P vs merchant behaviour. Use ₹1 test payments to your own personal VPA and a small merchant QR you control.
6. **Scam simulation scripts** (manual, two phones + second SIM):
   - S1: unknown number calls parent for 12 min → parent scans a personal QR → expect RED with `UNKNOWN_CALL`, `UNKNOWN_CALL_LONG`, `PERSON_NOT_SHOP`.
   - S2: AnyDesk opened, then payment app opened during unknown call → standalone alert to approvers.
   - S3: parent scans a personal (non-merchant) QR from a new payee at 11 pm with no call → expect YELLOW with `PERSON_NOT_SHOP`, `NEW_PAYEE`, `NIGHT_TIME`; repeat with a saved shop → GREEN.
   - S4: someone tries to redeem an invite on parent's phone → blocked.
   - S5: two approvers tap Pay simultaneously → one gets `LOCK_HELD`.
7. **Pilot**: 3–5 families, 2 weeks, weekly 15-min interview with each parent and approver; log task success, confusion points, false alarms.

---

## 16. Private distribution plan (no store)

Facts that shape this:
- **Restricted settings (Android 13+):** apps installed from APK files (browser/file manager/chat) cannot be granted **notification access** (and accessibility) unless the user goes to *App info → ⋮ → Allow restricted settings*. Our optional notification-listener features (WhatsApp call detection, debit alerts) are affected.
- **Google Play Protect enhanced fraud protection (piloted in India):** blocks installs from internet-sideloading sources (browsers, messaging apps, file managers) for apps requesting certain sensitive permissions, including notification-listener access. Our APK may be blocked if shared via WhatsApp/Drive.
- **Android developer verification:** Google is rolling out a requirement that apps on certified devices come from registered developers — first in Brazil, Indonesia, Singapore and Thailand (from Sept 30, 2026), expanding globally in 2027. ADB installs remain available for development. There will be a student/hobbyist account type.

Plan:
1. **Install test builds via ADB / Android Studio** (USB or wireless debugging) on each pilot phone during an in-person setup. This avoids the internet-sideloading path and is the standard development route.
2. Keep notification-listener features behind feature flags (`flags.notificationFeatures`), default **off**. Core flow (scan → request → approve → pay → confirm) and call/usage signals must work without them.
3. If enabling them on a pilot device, the admin uses "Allow restricted settings" in person, with the parent's consent.
4. Never distribute APKs over WhatsApp/Telegram/Drive (also models bad behaviour for elders).
5. Publish the signing certificate fingerprint in the private README.
6. **Later options:** Google Play **internal testing** track (one-time developer registration fee; small tester group; avoids sideload restrictions) or the Android Developer Console student/hobbyist path once available in India **[VERIFY at that time]**.

---

## 17. Dev environment and conventions

### 17.1 Prerequisites
- JDK 17+, Android Studio (latest stable), Android SDK 35+
- Go 1.22+ (or latest stable), Docker, `sqlc`, `golang-migrate`, `golangci-lint`
- A Firebase project (free tier) for FCM only
- Two Android phones (one can be an emulator for Family mode; Maa mode safety features need a real phone with SIM)

### 17.2 Commands (to be created in M0)
```
make up            # start Postgres via docker compose
make migrate       # apply migrations
make sqlc          # generate Go query code
make test          # go test ./... (+ integration with -tags=integration)
make run           # run API locally on :8080
./gradlew :androidApp:installDebug
./gradlew :shared:allTests
```

### 17.3 Conventions
- Conventional Commits (`feat(request): add claim lock (F-APR-06)`).
- Branch per milestone task; PR template references requirement IDs.
- Go: no global state; dependencies via constructors; errors wrapped with `%w`; domain errors mapped to problem+json codes in `httpapi` only.
- Kotlin: unidirectional data flow (ViewModel → immutable UiState); no business logic in composables; domain module has no platform imports.
- Money: `Long` paise in Kotlin, `int64` paise in Go, `BIGINT` in SQL. Never floats.
- All user-visible strings via resources; CI fails on hard-coded strings in `composeApp` (lint rule or grep check).
- Secrets via env/`local.properties`; never committed. `google-services.json` gitignored.

---

## 18. Milestones (private build)

Assumes ~15 hours/week and that Kotlin and Go are new or recent skills. Adjust freely.

| Milestone | Weeks | Scope | Exit criteria |
|---|---|---|---|
| **M0 — Foundations & spikes** | 1–2 | Repo skeleton, CI, docker compose, Kotlin/Go hello-worlds. **Spike A:** tiny Android app launching `upi://pay` to your own VPA in GPay/PhonePe/Paytm/BHIM; record results in compat matrix. **Spike B:** QR parser on 10 real QRs (shops near you) → fixtures. **Spike C:** CallScreeningService receives caller number on your phone. | ₹1 paid via intent in ≥ 2 UPI apps; result payload captured; 10 QR fixtures pass; caller number logged locally |
| **M1 — Backend core** | 3–4 | Migrations, device auth, families, invites (§12.4 rules), requests CRUD + state machine, risk v1 with fixtures, OpenAPI, expiry job | All Go tests green incl. concurrent-claim test; OpenAPI committed |
| **M2 — App core flow** | 5–6 | Mode selection, admin setup, invite + confirm, Maa home/scan/amount/waiting, Family requests/approval, UPI launch + result, Paid/Not-paid screens (polling allowed) | End-to-end real ₹1 payment from parent phone request to paid screen on two real devices |
| **M3 — Real-time & push** | 7 | WebSocket hub, FCM data messages, outbox + idempotency, lock UI ("Priya is paying") | Paid screen appears < 3 s after result; app killed → push still arrives |
| **M4 — Safety signals & risk UI** | 8–9 | Contacts check, call screening, call duration, usage stats (screen-share + payment apps), SafetySnapshot, risk card with reasons, red gating, standalone safety alert, teaching prompts | Scam simulations S1–S3, S5 pass |
| **M5 — Languages & voice** | 10 | i18n for en/hi/+1, recorded clips, TTS fallback, voice amount entry, Indian number formatting, Maa-mode accessibility pass | A non-English-reading tester completes core path by voice/icons |
| **M6 — Fraud response & polish** | 11 | Report fraud screen, audit log UI, membership notifications, admin PIN, recovery code, optional notification-listener features behind flags, S4 | S4 passes; audit log shows all §12.6 events |
| **M7 — Pilot & portfolio** | 12–13 | 3–5 family pilot, fix top issues, README with architecture diagram, 60-second demo video, metrics summary | §2.3 metrics recorded; demo video done |

**Stretch (after M7):** Rust risk core shared via UniFFI (must pass `fixtures/risk`), iOS Family mode, co-sign for large amounts, bills dashboard, monthly summary, more languages, Play internal testing.

---

## 19. CLAUDE.md template (put at repo root)

```markdown
# CLAUDE.md

## Project
ParivaarPay: family-approved UPI payments for elderly parents with scam-risk signals.
Product/architecture spec: docs/PRODUCT.md (source of truth). Read the relevant sections before coding.

## Hard rules
- The app never handles money, UPI PINs, or bank APIs. Payments only via upi://pay intents (ADR-1).
- No Accessibility API usage. No uploading contacts, call logs, or notification contents.
- Money is integer paise everywhere. Never floats.
- All user-facing strings via resources; risk reasons are codes + params, rendered client-side.
- Request status changes only through the state machine in backend/internal/request.
- Do not weaken membership rules in PRODUCT.md §12.4.

## Layout
backend/ (Go, chi, pgx, sqlc) · mobile/ (Kotlin, Compose Multiplatform) · fixtures/ (shared test vectors) · docs/

## Commands
make up | make migrate | make sqlc | make test | make run
./gradlew :androidApp:installDebug | ./gradlew :shared:allTests

## Workflow
- Work one milestone task at a time (PRODUCT.md §18). Write/extend tests first for domain logic.
- Reference requirement IDs (e.g. F-APR-06) in commit messages.
- When unsure about an Android/UPI behaviour marked [VERIFY], stop and ask rather than guessing.
- Keep PRs small; update docs/api/openapi.yaml with any API change.
```

Suggested first prompt for Claude Code:
> "Read docs/PRODUCT.md and CLAUDE.md. Set up milestone M0: repo skeleton per §7.4, docker-compose Postgres, Makefile targets from §17.2, GitHub Actions running Go tests and Gradle build, and empty modules for mobile per §8.2. Then scaffold Spike A (§18) as a minimal Android activity that launches a upi://pay intent and logs the result extras. Don't implement anything beyond M0."

---

## 20. Risks and open questions

| # | Risk / question | Impact | Mitigation / next step |
|---|---|---|---|
| R1 | UPI apps may restrict prefilled-amount intents (esp. P2P) or not return results | Core flow breaks | M0 Spike A first; fallback copy-VPA flow; manual confirm |
| R2 | Call-screening role conflict with Truecaller | Lose caller number | Fall back to call state + WhatsApp notification; tell admin during setup |
| R3 | Sideload restrictions block notification features | Lose WhatsApp-call and debit signals | Feature flags; ADB install; restricted-settings step; Play internal testing later |
| R4 | Approver not available → parent stuck at shop | Frustration, abandonment | Multiple approvers, expiry message, "pay cash" guidance, call button |
| R5 | False red alerts annoy approvers | Alert fatigue | Track in pilot; tune points; saved shops reduce score |
| R6 | Elder users still confused | Adoption | Voice-first, 3-button rule, in-person setup, pilot interviews |
| R7 | Regulatory changes (UPI rules, caller-ID rules) | Features may need changes | Keep payments in licensed apps; no spam DB; revisit before any public release |
| R8 | Scope creep | Never ships | Non-goals list (§2.2); stretch list only after M7 |
| Q1 | Can apps read CNAP caller names? | Better caller signal | Test on device after CNAP is live in your circle |
| Q2 | Exact 1600/1601 number format for prefix detection | `VERIFIED_INSTITUTION_CALL` accuracy | Check TRAI documentation; keep prefix list in config |
| Q3 | Screen-share app package IDs | `SCREEN_SHARE_APP` accuracy | Install apps on test phone, read package names, keep list in config |
| Q4 | Bhashini API terms, quotas, latency | Voice fallback | Register and test in M5; keep optional |

---

## 21. Portfolio framing (for later)
- **Resume line:** "Built a family-approved UPI payment app for elderly parents (Kotlin Compose Multiplatform + Go/PostgreSQL) with on-device scam-risk signals (unknown-caller, screen-share and payee analysis), real-time approvals over WebSockets/FCM, and support for N Indian languages; piloted with N families."
- **Interview story:** problem from your own home → existing solutions (Truecaller family alerts, Android in-call protection, UPI Circle) and their gaps → why behaviour signals over spam databases → why the parent's phone can't move money → the invite-hijack threat and how you closed it.
- **Artifacts:** README architecture diagram (§7.1), state machine diagram (§11.1), demo video, pilot metrics, ADRs.

---

## 22. References
- NPCI — UPI Circle FAQs: https://npci.org.in/what-we-do/upi-circle/faqs
- NPCI UPI linking spec (deep-link parameters; via mirror): https://www.labnol.org/files/linking.pdf
- P2P collect discontinuation (Oct 1, 2025) — Business Today: https://www.businesstoday.in/personal-finance/banking/story/npci-to-tighten-upi-rules-peer-to-peer-collect-feature-to-end-in-october-489244-2025-08-13
- TRAI 1600-series direction: https://www.trai.gov.in/sites/default/files/2025-11/Direction_19112025_0.pdf
- CNAP rollout (DoT directive) — Inc42: https://inc42.com/buzz/centre-directs-telcos-to-display-caller-names-from-november-1/
- Android developer verification: https://support.google.com/android-developer-console/answer/16561738
- Play Protect enhanced fraud protection (India): https://blog.google/intl/en-in/products/launching-enhanced-fraud-protection-pilot-in-india/
- Android restricted settings (sideloaded apps): https://www.androidauthority.com/android-15-restricted-settings-sideloading-3481098/
- Google Play Accessibility API policy: https://support.google.com/googleplay/android-developer/answer/10964491
- Compose Multiplatform iOS stable: https://blog.jetbrains.com/kotlin/2025/05/compose-multiplatform-1-8-0-released-compose-multiplatform-for-ios-is-stable-and-production-ready/
- Bhashini overview: https://apolitical.co/en/navigator/case-studies/india-using-ai-to-make-government-services-available-in-22-languages
- 1930 helpline & golden hour — Mumbai Police: https://mumbaipolice.gov.in/initiatives_blog?id=174
- Truecaller Family Protection (competitor): https://techcrunch.com/2026/03/12/truecallers-now-lets-you-hang-up-on-scammers-on-behalf-of-your-family/
- Android in-call scam protection (competitor/platform): https://blog.google/security/android-expands-pilot-in-call-scam-protection-financial-apps/
