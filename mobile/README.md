# ParivaarPay mobile (M2 core flow)

Kotlin/Compose Multiplatform client for PRODUCT.md §8 and §18 (M2). Android is
the only shipping target for M2; shared code is KMP so iOS can be added later
(PRODUCT.md §7.3).

## Modules

| Module | Type | Contents |
|---|---|---|
| `shared` | KMP (`androidTarget` + `jvm`) | Money (`Long` paise), QR parser (`upi://pay` + EMVCo/BharatQR TLV), UPI URI builder/result parser, request guards, invite tokens, validation, models, Ktor API client, repositories, `AppContainer` |
| `androidSafety` | Android library | `SafetySnapshotCollector` (neutral on-device snapshot + real permission flags; no Accessibility API, no raw contacts/call logs/notifications) |
| `composeApp` | KMP Android library | Compose UI + theme, `composeResources` (`values` + `values-hi`), UDF ViewModels (`AppViewModel`, `MaaViewModel`, `FamilyViewModel`) |
| `androidApp` | Android application | `MainActivity` (scanner + UPI chooser Activity Result launchers), `ParivaarPayApp`, `AndroidPlatformServices`, `AndroidSessionStore` (EncryptedSharedPreferences), `KeystoreDeviceSigner` (AndroidKeyStore EC P-256), `ScanActivity` (CameraX + ML Kit barcode, live camera only) |

Payments never move money or touch a UPI PIN: approvers launch the installed
UPI app through an Android chooser (`upi://pay?...` intent, ADR-001) and the
returned result is parsed defensively; anything unclear maps to `UNCONFIRMED`
and asks the approver to confirm.

## Toolchain (ADR-010)

Everything lives outside the repo and off `C:`:

- JDK 21: `D:\devtools\jdk-21.0.13.1+2`
- Android SDK (platform 35 / build-tools 35.0.0): `D:\devtools\android-sdk`
- Caches: `D:\devcaches\gradle`, `D:\devcaches\android`

From the repo root:

```powershell
.\scripts\dev.ps1 mobile-test     # i18n guard + :shared:allTests + :composeApp:testDebugUnitTest
.\scripts\dev.ps1 mobile-apk      # :androidApp:assembleDebug
.\scripts\dev.ps1 mobile-install  # :androidApp:installDebug on a connected device
```

Or set the env manually (`mobile-env` prints it) and run from `mobile/`:

```powershell
.\gradlew.bat :shared:allTests :composeApp:testDebugUnitTest :androidApp:assembleDebug --console=plain
```

Debug builds use `http://10.0.2.2:8080` (emulator loopback, cleartext allowed
in `src/debug/AndroidManifest.xml`); physical phones need
`http://<PC-LAN-IP>:8080`. Release builds require HTTPS.

## Tests & fixtures

- `mobile/shared/src/commonTest`: money, QR parser (golden vectors),
  UPI URI parser builder, request guards, API client (Ktor `MockEngine`).
- `mobile/composeApp/src/commonTest`: `ViewModelTest` covers onboarding,
  Maa scan/amount/submit/poll/cancel, PIN gate + language, family
  claim/launch/result/confirm/decline/release, red gate, cosign and UPI
  fallback against a mocked API.
- `fixtures/qr/`: 15 golden `.txt`/`.json` vectors loaded by `QrFixturesTest`
  via the `parivaarpay.fixturesDir` system property.
- `scripts/check_mobile_i18n.py`: en/hi key + placeholder parity for both
  `composeResources` and `androidApp` strings, and no hard-coded user-facing
  strings in `composeApp` commonMain.

## Manual device work (M2 exit gate pending)

Real two-device ₹1 payment and the `[VERIFY]` spikes still require phones:
see `docs/testing/m2-device-checklist.md` and
`docs/testing/upi-compat-matrix.md`. M0 Spike C (CallScreeningService) and
real collector work are M4.
