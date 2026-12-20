# ParivaarPay — UI/UX Design System & Implementation Guide

> **Purpose:** Feed this file directly to your AI coding assistant (e.g. Claude Code) alongside `docs/PRODUCT.md`. It provides exact design tokens, typography, spacing, screen-by-screen ASCII visual references, component specs, and Compose Multiplatform implementation guidance so you can upgrade the existing UI without touching backend/domain logic.
> **Design Philosophy:** *"Warm Trust & Effortless Clarity."* Indian banking apps often feel cluttered and intimidating. ParivaarPay splits into two distinct visual worlds sharing one cohesive brand DNA:
> 1. **Maa Mode (`MaaTheme`):** Ultra-calm, high-contrast, warm paper aesthetic, giant touch targets, zero clutter, voice-first.
> 2. **Family Mode (`FamilyTheme`):** Crisp, modern fintech aesthetic (think CRED meets Stripe/Monzo—clean, trustworthy, data-forward, calm urgency).

---

## 0. How to Use This File With Your AI Coder

Use this prompt pattern when refactoring your existing `composeApp` screens:

> "Read `docs/UI_DESIGN_SPEC.md` and `docs/PRODUCT.md` (§6). Refactor the UI layer in `mobile/composeApp` to strictly follow the color tokens, typography scale, spacing, and screen layouts in `docs/UI_DESIGN_SPEC.md`. **Do not modify** `ViewModel` state contracts, navigation routes, or `shared/domain` logic unless strictly needed for visual polish. Start with the theme package (`Theme.kt`, `Color.kt`, `Type.kt`), then refactor **Maa Mode**, then **Family Mode**."

---

## 1. Visual Brand Identity & Color System

Avoid harsh pure black (`#000000`) and blinding pure white (`#FFFFFF`). Use warm stone/linen neutrals paired with a trustworthy **Deep Forest Emerald** primary brand color (symbolizing safety, money, and growth—far calmer than electric blue).

### 1.1 Shared Brand & Semantic Colors (`Color.kt`)

| Token Name | Hex Code | Usage |
| :--- | :--- | :--- |
| `BrandEmerald900` | `#064E3B` | Deep primary text accents, high-trust headers |
| `BrandEmerald700` | `#047857` | **Primary Action Color** (Buttons, active tabs, Scan CTA) |
| `BrandEmerald600` | `#059669` | Pressed/Hover states, secondary highlights |
| `BrandEmerald100` | `#D1FAE5` | Subtle success pill backgrounds, Paid badges |
| `BrandEmerald50` | `#ECFDF5` | Tinted surface for safe/verified cards |
| `SurfaceCanvas` | `#F8F7F4` | **Warm Linen** main app background (reduces eye strain) |
| `SurfaceCard` | `#FFFFFF` | Elevated card surface (creates crisp depth against Linen) |
| `SurfaceSubtle` | `#F1EFEA` | Disabled states, keypad button fills, dividers |
| `TextPrimary` | `#1C1917` | Warm Charcoal (headings, amounts, main copy) |
| `TextSecondary` | `#57534E` | Muted Stone (subtitles, timestamps, VPA IDs) |
| `TextTertiary` | `#78716C` | Placeholders, minor metadata |
| `BorderSubtle` | `#E7E5E4` | Hairline 1dp card borders, input outlines |

### 1.2 Risk & Status Colors (Strict Accessibility Pairing)
*Always pair color with an icon AND plain-language text (`PRODUCT.md §6.1`).*

| Level / Status | Background (Tint) | Border / Accent | Text / Icon Color | Meaning |
| :--- | :--- | :--- | :--- | :--- |
| **GREEN (Safe / Paid)** | `#ECFDF5` | `#6EE7B7` | `#047857` | Low risk (`0–24`), Paid |
| **YELLOW (Caution)** | `#FEFCE8` | `#FDE047` | `#A16207` | Medium risk (`25–49`), Unconfirmed |
| **RED (Danger / Fraud)** | `#FEF2F2` | `#FCA5A5` | `#B91C1C` | High risk (`≥50`), Failed, Declined |
| **INFO (Calling / Lock)** | `#EFF6FF` | `#93C5FD` | `#1D4ED8` | "Priya is paying…", Call button |

---

## 2. Dual-Theme Typography (`Type.kt`)

Use **Inter** or **Plus Jakarta Sans** for Latin script (falls back cleanly to **Noto Sans Devanagari** / system Indic fonts for Hindi/regional scripts). Always use `fontFeatureSettings = "tnum"` (tabular numerals) on all `₹` amounts so digits align cleanly.

### 2.1 `MaaTheme` Scale (Non-Negotiable Accessibility)
| Role | Size | Weight | Line Height | Usage |
| :--- | :--- | :--- | :--- | :--- |
| `AmountHero` | `52.sp` | ExtraBold (800) | `60.sp` | `₹200` on Amount & Paid screens |
| `DisplayTitle` | `28.sp` | Bold (700) | `36.sp` | Greeting, "Pay Sharma Store?" |
| `ButtonLarge` | `22.sp` | Bold (700) | `28.sp` | Primary CTA buttons |
| `BodyLarge` | `20.sp` | Medium (500) | `28.sp` | Explanations, safety warnings |
| `LabelMedium` | `16.sp` | SemiBold (600) | `22.sp` | Status chips, timestamps |

### 2.2 `FamilyTheme` Scale (Crisp Fintech)
| Role | Size | Weight | Line Height | Usage |
| :--- | :--- | :--- | :--- | :--- |
| `AmountLarge` | `36.sp` | Bold (700) | `44.sp` | Request detail amount |
| `Headline` | `22.sp` | Bold (700) | `28.sp` | Screen titles |
| `TitleMedium` | `16.sp` | SemiBold (600) | `22.sp` | Card titles, Payee names |
| `BodyMedium` | `14.sp` | Normal (400) | `20.sp` | Risk reasons, descriptions |
| `Caption` | `12.sp` | Medium (500) | `16.sp` | VPA IDs, metadata badges |

---

## 3. Layout, Spacing & Elevation Rules

- **Base Grid:** `4.dp` / `8.dp` spacing system.
- **Screen Horizontal Padding:** `20.dp` (Maa Mode), `16.dp` (Family Mode).
- **Corner Radii:**
  - Large Cards: `24.dp` (Maa Mode), `20.dp` (Family Mode).
  - Primary Buttons: `16.dp` (Family Mode), `20.dp` (Maa Mode).
  - Status Pills / Badges: `999.dp` (Full Pill).
- **Elevation:** Keep it flat & modern! Use `0.dp`–`1.dp` shadow combined with a subtle `1.dp` border (`BorderSubtle`). Reserve soft drop shadows (`4.dp`–`8.dp`) only for the primary **Pending Approval Card** or floating **Speaker Button**.
- **Touch Targets:** Minimum **`64.dp` height** for all clickable elements in Maa Mode (`52.dp` in Family Mode).

---

## 4. Screen-by-Screen Reference (Maa Mode)

### 4.1 Maa Home Screen
*Max 3 primary actions. Warm, uncluttered, zero technical jargon. Persistent Speaker button in top-right corner.*

```text
┌─────────────────────────────────────┐
│  Namaste, Maa                  [🔊] │  ← Greeting (28sp) + Audio button
│  Wednesday, 20 Dec                  │
├─────────────────────────────────────┤
│  ┌───────────────────────────────┐  │
│  │ ✓  Last payment: ₹200         │  │  ← Soft green card (tappable for
│  │    Sharma General Store • 2pm │  │     showing proof to shopkeeper)
│  └───────────────────────────────┘  │
│                                     │
│  ┌───────────────────────────────┐  │
│  │                               │  │
│  │         [ QR ICON ]           │  │  ← HERO CTA: BrandEmerald700
│  │                               │  │     Height: ~180dp, Radius: 24dp
│  │        Scan and Pay           │  │     Subtle haptic on press
│  │                               │  │
│  └───────────────────────────────┘  │
│                                     │
│  ┌──────────────┐ ┌──────────────┐  │
│  │   [SHOP]     │ │   [PHONE]    │  │  ← Secondary Row: SurfaceCard
│  │              │ │              │  │     Border: 1.5dp BorderSubtle
│  │   My Shops   │ │  Call Rahul  │  │     Height: ~120dp
│  └──────────────┘ └──────────────┘  │
│                                     │
│  🛡 Tip: Scanning a QR never sends  │  ← Calm rotating teaching prompt
│     money into your account.        │     (F-SAFE-05)
└─────────────────────────────────────┘
```

### 4.2 Maa Amount Entry Screen
*Huge tabular numbers, clear voice mic trigger, tactile circular/rounded keypad.*

```text
┌─────────────────────────────────────┐
│  [← Back]                      [🔊] │
│                                     │
│   Pay Sharma General Store          │  ← 20sp Medium, centered
│                                     │
│              ₹ 200                  │  ← 52sp ExtraBold, BrandEmerald900
│        Two hundred rupees           │  ← Helper text (optional)
│                                     │
│     [ 🎤 Say the amount ]           │  ← Soft outlined pill button
│                                     │
│   ┌─────────┬─────────┬─────────┐   │
│   │    1    │    2    │    3    │   │  ← Large 64dp+ keypad keys
│   ├─────────┼─────────┼─────────┤   │     SurfaceCard with 1dp border
│   │    4    │    5    │    6    │   │     Ripple + Haptic tick
│   ├─────────┼─────────┼─────────┤   │
│   │    7    │    8    │    9    │   │
│   ├─────────┼─────────┼─────────┤   │
│   │    C    │    0    │    ⌫    │   │
│   └─────────┴─────────┴─────────┘   │
│                                     │
│  ┌───────────────────────────────┐  │
│  │      Send to Rahul  →         │  │  ← 68dp tall Primary Emerald Button
│  └───────────────────────────────┘  │
└─────────────────────────────────────┘
```

### 4.3 Maa Waiting Screen
*Calm breathing pulse animation around a shield/phone icon. No spinning anxiety wheels.*

```text
┌─────────────────────────────────────┐
│                                [🔊] │
│                                     │
│             ( ( 🛡 ) )              │  ← Gentle concentric pulse ring
│                                     │
│        Asking Rahul to pay...       │  ← 28sp Bold, centered
│                                     │
│  ┌───────────────────────────────┐  │
│  │      ₹200                     │  │  ← Summary card
│  │      Sharma General Store     │  │
│  └───────────────────────────────┘  │
│                                     │
│      Please wait a moment.          │
│                                     │
│  ┌───────────────────────────────┐  │
│  │      📞  Call Rahul           │  │  ← Soft Blue tint button
│  └───────────────────────────────┘  │
│                                     │
│           [  Cancel  ]              │  ← Text-only / Subtle bordered btn
└─────────────────────────────────────┘
```

### 4.4 Maa Paid Screen (Proof for Shopkeeper)
*Full-height clean green header, unmistakable checkmark, readable from arm's length.*

```text
┌─────────────────────────────────────┐
│  [Green tint background: #ECFDF5]   │
│                                [🔊] │
│             ┌───────┐               │
│             │   ✓   │               │  ← 88dp Solid Emerald Circle
│             └───────┘               │
│          Payment Successful         │  ← 28sp Bold, #064E3B
│                                     │
│              ₹ 200                  │  ← 52sp ExtraBold
│       Sharma General Store          │  ← 22sp SemiBold
│                                     │
│  ┌───────────────────────────────┐  │
│  │ Paid by     Rahul for Kamla   │  │  ← Clean white receipt card
│  │ Time        20 Dec, 2:14 PM   │  │     No raw technical errors
│  │ Ref (UTR)   435512987654      │  │
│  └───────────────────────────────┘  │
│                                     │
│  ┌───────────────────────────────┐  │
│  │            Done               │  │  ← 68dp tall Emerald button
│  └───────────────────────────────┘  │
└─────────────────────────────────────┘
```

### 4.5 Maa Full-Screen Safety Warning (`F-SAFE-05` / §6.2 #8)
*Used when an unknown long call or screen-share app is active during payment.*

```text
┌─────────────────────────────────────┐
│  [Soft Red tint: #FEF2F2]      [🔊] │
│                                     │
│                ⚠️                   │  ← Large Amber/Red Shield Icon
│                                     │
│      Stop! Be Careful, Maa.         │  ← 28sp Bold, #991B1B
│                                     │
│   You are on a call with someone    │  ← 20sp Medium, high contrast
│   not in your phonebook.            │
│                                     │
│   Police and banks NEVER ask        │
│   for money on a phone call.        │
│                                     │
│  ┌───────────────────────────────┐  │
│  │  Hang Up & Call Rahul         │  │  ← 68dp Solid Red/Dark button
│  └───────────────────────────────┘  │
│                                     │
│           [ I am safe ]             │  ← Subtle outlined button below
└─────────────────────────────────────┘
```

---

## 5. Screen-by-Screen Reference (Family Mode)

### 5.1 Family Home (Requests Feed)
*Pending requests pinned at the top with bold left accent bars matching their Risk Level.*

```text
┌─────────────────────────────────────┐
│  Family Pay              [🔔] [⚙️]  │
│                                     │
│  NEEDS YOUR APPROVAL (1)            │  ← 12sp Bold uppercase, tracking
│  ┌─┬─────────────────────────────┐  │
│  │R│ ● HIGH RISK          2m ago │  │  ← 4dp solid Red left accent bar
│  │E│                             │  │
│  │D│ ₹ 5,000                     │  │  ← 32sp Bold tabular
│  │ │ To: Rahul Kumar (Personal)  │  │
│  │ │                             │  │
│  │ │ ⚠ Unknown call (38 min)     │  │  ← Compact chip list of reasons
│  │ │ ⚠ New payee                 │  │
│  │ │                             │  │
│  │ │ [ Review & Pay → ]          │  │  ← Full-width Dark/Red CTA
│  └─┴─────────────────────────────┘  │
│                                     │
│  RECENT ACTIVITY                    │
│  ┌───────────────────────────────┐  │
│  │ ✓  Sharma General Store  ₹200 │  │  ← Clean list items, SurfaceCard
│  │    Maa • Today, 2:14 PM       │  │     Thin hairline dividers
│  ├───────────────────────────────┤  │
│  │ ✕  Unknown Shop        ₹1,200 │  │
│  │    Declined by Priya          │  │
│  └───────────────────────────────┘  │
│                                     │
│  [Home]  [Family]  [Shops]  [Alerts]│  ← Clean 4-item Bottom Nav Bar
└─────────────────────────────────────┘
```

### 5.2 Family Request Detail & Approval (Red Risk Gating)
*Implements `F-APR-04`: When RED, the primary CTA is **Call Maa First**. "Pay anyway" is muted/disabled until called or 60s countdown ends.*

```text
┌─────────────────────────────────────┐
│  [←]  Approval Request              │  ← FLAG_SECURE enabled here!
│                                     │
│  ┌───────────────────────────────┐  │
│  │        ₹ 5,000                │  │  ← Center Hero Amount
│  │  Rahul Kumar  •  [PERSON]     │  │  ← Merchant vs Person badge
│  │  rahul.k99@okaxis             │  │  ← Monospace VPA ID (untrusted pn)
│  └───────────────────────────────┘  │
│                                     │
│  ┌───────────────────────────────┐  │
│  │ 🔴 RED RISK • Score 65/100    │  │  ← Red tinted alert box
│  │                               │  │
│  │ • On a call with an unknown   │  │  ← Plain-language factual reasons
│  │   number for 38 minutes       │  │
│  │ • Personal account, not shop  │  │
│  │ • Never paid before           │  │
│  └───────────────────────────────┘  │
│                                     │
│  ┌───────────────────────────────┐  │
│  │  📞  Call Maa First           │  │  ← PRIMARY CTA (Solid Blue/Red)
│  └───────────────────────────────┘  │
│  ┌──────────────┐ ┌──────────────┐  │
│  │   Decline    │ │ Pay Anyway   │  │  ← Secondary Row (Pay disabled
│  └──────────────┘ │   (0:52)     │  │     with countdown timer)
│                   └──────────────┘  │
└─────────────────────────────────────┘
```

---

## 6. Component Checklist for Compose Multiplatform

Create reusable composables inside `mobile/composeApp/src/commonMain/kotlin/.../ui/components/`:

1. **`ParivaarButton.kt`**
   - `PrimaryActionButton(text, icon, onClick, isLoading, containerColor)` — `68.dp` height in Maa Mode, `54.dp` in Family Mode. Built-in `LocalHapticFeedback.current.performHapticFeedback(...)`.
2. **`RiskBadge.kt`**
   - Takes `RiskLevel` (`GREEN`, `YELLOW`, `RED`). Renders Pill shape with matching tint background, border, icon (`CheckCircle`, `Warning`, `GppBad`), and uppercase label.
3. **`MoneyText.kt`**
   - Formats `Long` paise using **Indian numbering** (`₹1,00,000` not `₹100,000`). Applies `fontFeatureSettings = "tnum"`.
4. **`SpeakerIconButton.kt`**
   - Circular `48.dp` button with soft surface background (`SurfaceSubtle`), high-contrast volume icon. Plays screen guidance audio on click.
5. **`PayeeBadge.kt`**
   - Small pill distinguishing `MERCHANT` (Emerald Storefront icon) vs `PERSON` (Amber Person icon) so approvers never get fooled by spoofed names like `pn="SBI Bank"`.

---

## 7. Quick Polish Rules (Do's and Don'ts)

- **DO** animate screen transitions gently (`fadeIn` + subtle vertical slide `150–250ms`) so Maa Mode feels calm and grounded.
- **DO** test every Maa Mode screen with Android system **Font Scale set to 200%**. Use `Modifier.heightIn(min = ...)` instead of fixed heights on text containers.
- **DON'T** use harsh pure black drop shadows. Use `1.dp` `#E7E5E4` borders on `#FFFFFF` cards sitting on `#F8F7F4` canvas.
- **DON'T** show technical strings (`UPI Intent Failed`, `NullPointer`, raw `pa` VPA) on any Maa Mode screen. Always map to warm, spoken human messages.
- **DON'T** put `FLAG_SECURE` on Maa's **Paid Screen** (she needs to show/screenshot it to the shopkeeper). Do keep `FLAG_SECURE` on the **Approval** and **Fraud Report** screens.