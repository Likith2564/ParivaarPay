# Going Live: Deployment & Release Guide

This guide takes ParivaarPay from the local emulator setup to real phones:

| Piece | What it does | Where it lives |
|---|---|---|
| **Railway** (Go API + PostgreSQL) | Serves `https://<api-host>/v1/*`, WebSocket `/v1/ws`, invite landing `/i/<token>`, App Links `/.well-known/assetlinks.json` | Railway project with Docker (root dir `backend/`) + Postgres plugin |
| **Firebase Cloud Messaging** | Real background push when the app is closed/backgrounded; foreground realtime uses WebSocket | Firebase project (Spark/free is enough) |
| **GitHub Releases** | Signed release APK built by GitHub Actions and attached to a Release for phones to download | `.github/workflows/release.yml` |
| **Vercel** (optional) | A public download/landing page linking to the latest GitHub Release | Only if you want a nicer URL than GitHub Releases |

> **Truthful FCM status:** Until the Firebase values and the backend service account are configured, push notifications are a stub. Foreground realtime (WebSocket) works, but a closed/backgrounded phone will not receive push. Do not treat push as working until a real notification is observed on a physical device.

---

## 0. Order of operations (minimum path to live)

1. Deploy backend + Postgres to Railway, run migrations, confirm `/healthz` and `/readyz` over HTTPS.
2. Create Firebase project + Android app; collect the 4 mobile values and the backend service-account JSON.
3. Create the release keystore once; add GitHub Actions secrets and variables.
4. Bump the app version, push a `v*` tag; GitHub Actions builds a signed APK and creates the Release.
5. Copy the signing certificate SHA-256 from the workflow summary into Railway `ANDROID_CERT_SHA256`; redeploy.
6. Verify `/.well-known/assetlinks.json`, install the APK from GitHub Releases on real phones, and run the end-to-end family flow.

---

## 1. Backend on Railway

The repo now contains `backend/Dockerfile` which builds two binaries: `/app/api` and `/app/migrate`.

### 1.1 Create the project and database

1. Push this repository to GitHub.
2. In Railway: **New Project → Deploy from GitHub repo** → select the repo.
3. Open the API service → **Settings**:
   - **Root Directory**: `backend`
   - **Builder**: Dockerfile (auto-detected from `backend/Dockerfile`)
4. Add a database: **New → Database → PostgreSQL** (it runs as a second service, e.g. `Postgres`).
5. On the API service → **Variables**, add:
   ```
   DATABASE_URL=${{Postgres.DATABASE_URL}}
   ```
   (Use the actual Postgres service name in place of `Postgres`.)

### 1.2 Required environment variables (API service)

| Variable | Value |
|---|---|
| `DATABASE_URL` | `${{Postgres.DATABASE_URL}}` |
| `JWT_ED25519_SEED` | Base64 of exactly 32 random bytes. Generate once, keep secret. Rotating it signs everyone out. |
| `PUBLIC_BASE_URL` | The API's public HTTPS URL, e.g. `https://parivaarpay-api-production.up.railway.app` (no trailing slash). This is baked into invite links (`/i/<token>`). |
| `HTTP_ADDR` | `:8080` |
| `LOG_LEVEL` | `info` |
| `FCM_SERVICE_ACCOUNT_JSON` | Full Firebase service-account JSON (see §2). Leave unset only for a backend-only smoke test. |
| `ANDROID_CERT_SHA256` | Release signing certificate SHA-256 (see §3/§4). Comma-separated if you want both debug and release certs. |
| `ANDROID_PACKAGE_NAME` | Optional, defaults to `com.parivaarpay.app`. |
| `TRUSTED_PROXIES` | Optional comma-separated CIDRs allowed to set `X-Forwarded-For`. See note below. |

Generate the JWT seed:

```powershell
# PowerShell
$b = New-Object byte[] 32
[Security.Cryptography.RandomNumberGenerator]::Fill($b)
[Convert]::ToBase64String($b)
```

```bash
# bash
openssl rand -base64 32
```

**Proxy note (`TRUSTED_PROXIES`):** Railway places the API behind its proxy. With `TRUSTED_PROXIES` empty, per-IP limits see the proxy address, so limits like device registration (`10/hour/IP`) are shared by all clients. For a small family pilot that is acceptable; for larger use, set `TRUSTED_PROXIES` to Railway's proxy CIDR so real client IPs (from `X-Forwarded-For`) are used.

### 1.3 Networking and health checks

1. API service → **Settings → Networking → Generate Domain** (or attach a custom domain). Ensure the target port is `8080`.
2. Set **Healthcheck Path** to `/readyz`.
3. Set the **Custom Start Command** to run migrations before starting the API:
   ```
   sh -c "/app/migrate up && exec /app/api"
   ```
   (If your Railway plan supports a Pre-Deploy Command, `/app/migrate up` there also works. The API itself does not auto-migrate.)
4. Copy the public URL into `PUBLIC_BASE_URL` and redeploy.

### 1.4 Verify the backend

```powershell
curl.exe https://<api-host>/healthz
# {"status":"ok"}

curl.exe https://<api-host>/readyz
# {"status":"ready"}   (also proves the DB is reachable)

curl.exe https://<api-host>/.well-known/assetlinks.json
# 404 until ANDROID_CERT_SHA256 is set; then returns the App Links JSON
```

Also check deploy logs: if FCM credentials were accepted, you should no longer see the `push_sender_stub` log line. (If you still see it, `FCM_SERVICE_ACCOUNT_JSON` is empty or invalid.)

---

## 2. Firebase (FCM push notifications)

The app does not use `google-services.json`; FCM config is injected at build time via Gradle env vars, and the backend sends via FCM HTTP v1 with a service account.

### 2.1 Firebase project

1. Go to <https://console.firebase.google.com> → **Add project** (e.g. `parivaarpay-prod`). Google Analytics is not required.
2. In the project → **Add app → Android**:
   - Android package name: `com.parivaarpay.app`
   - App nickname: `ParivaarPay`
   - SHA-1/SHA-256 not required for FCM (App Links verification is served by the backend, not Firebase).
3. Open **Project settings → General → Your apps → Android app** and note:
   - **Project ID** → `PARIVAARPAY_FIREBASE_PROJECT_ID`
   - **Application ID** (`1:1234567890:android:abc...`) → `PARIVAARPAY_FIREBASE_APPLICATION_ID`
   - **API key** (`AIza...`) → `PARIVAARPAY_FIREBASE_API_KEY`
   - **GCM sender ID** (project number) → `PARIVAARPAY_FIREBASE_GCM_SENDER_ID`
4. Ensure **Cloud Messaging API (V1)** is enabled: Project settings → Cloud Messaging, or Google Cloud Console → APIs & Services → *Firebase Cloud Messaging API* enabled. FCM HTTP v1 requires it.

### 2.2 Backend service account

1. Firebase **Project settings → Service accounts → Generate new private key** → download the JSON. Keep it out of the repo.
2. Minify it to one line for the Railway variable:
   ```powershell
   (Get-Content .\service-account.json -Raw | ConvertFrom-Json | ConvertTo-Json -Compress)
   ```
   Paste that single-line JSON as `FCM_SERVICE_ACCOUNT_JSON` on the Railway API service (or upload the file and use `FCM_SERVICE_ACCOUNT_FILE`). Redeploy.
3. Never commit the JSON, `.env`, or any credential. `FCM_SERVICE_ACCOUNT_JSON` must be a Railway secret variable.

### 2.3 What works with and without Firebase

| Situation | Without Firebase | With Firebase configured |
|---|---|---|
| App open (foreground) approval updates | WebSocket `/v1/ws` (works today) | WebSocket `/v1/ws` |
| App backgrounded / screen off / killed | No push; polling resumes on open | FCM push notification |
| Device push token stored in DB | No (`devices.push_token` null) | Yes, once app registers with FCM |

After installing a build with Firebase values, allow the notification permission on Android 13+. If the background notification does not arrive on a real phone, treat push as not working and check: Firebase vars were non-empty at build time, backend logs do not say `push_sender_stub`, battery optimization allows ParivaarPay, and the phone has network access.

---

## 3. Release signing keystore (do this once)

The release APK must be signed with a keystore you keep forever. Losing it means future APKs cannot update the installed app.

```powershell
keytool -genkeypair -v -keystore parivaarpay-release.jks -alias parivaarpay `
  -keyalg RSA -keysize 2048 -validity 10000
```

- Store `parivaarpay-release.jks` and both passwords in a password manager and an offline backup.
- Do **not** commit it; keep it outside the repo (`D:\ParivaarPay` is a git working tree).

Encode it for the GitHub secret:

```powershell
[Convert]::ToBase64String([IO.File]::ReadAllBytes("parivaarpay-release.jks"))
```

```bash
base64 -w0 parivaarpay-release.jks
```

Get the signing certificate SHA-256 (also printed by the release workflow):

```powershell
keytool -list -v -keystore parivaarpay-release.jks -alias parivaarpay | Select-String "SHA256:"
```

---

## 4. GitHub Actions → GitHub Release APK

`.github/workflows/release.yml` builds a signed release APK on every `v*` tag (or manual run) and attaches it to a GitHub Release.

### 4.1 Repository secrets (Settings → Secrets and variables → Actions → Secrets)

| Secret | Value |
|---|---|
| `ANDROID_KEYSTORE_BASE64` | Base64 of `parivaarpay-release.jks` |
| `ANDROID_KEYSTORE_PASSWORD` | Keystore password |
| `ANDROID_KEY_ALIAS` | `parivaarpay` (your alias) |
| `ANDROID_KEY_PASSWORD` | Key password (often same as keystore password) |

### 4.2 Repository variables (same page → Variables tab)

| Variable | Value |
|---|---|
| `PARIVAARPAY_API_BASE_URL` | **Required**, must start with `https://`, e.g. `https://parivaarpay-api-production.up.railway.app`. Release builds block cleartext HTTP. |
| `PARIVAARPAY_FIREBASE_PROJECT_ID` | From Firebase |
| `PARIVAARPAY_FIREBASE_APPLICATION_ID` | From Firebase |
| `PARIVAARPAY_FIREBASE_API_KEY` | From Firebase |
| `PARIVAARPAY_FIREBASE_GCM_SENDER_ID` | From Firebase |

If the Firebase variables are missing the workflow still builds the APK but prints a warning in the job summary and the app will run without push.

### 4.3 Cut a release

1. Bump `versionCode` and `versionName` in `mobile/androidApp/build.gradle.kts`.
2. Commit, then tag and push:
   ```bash
   git tag v0.3.0
   git push origin v0.3.0
   ```
   Or run **Actions → Release APK → Run workflow** and enter a tag like `v0.3.0`.
3. The workflow:
   - builds `:androidApp:assembleRelease` with the API URL, FCM values and release keystore;
   - verifies the APK signature with `apksigner`;
   - publishes a GitHub Release with `ParivaarPay-<tag>.apk`, `SHA256SUMS.txt`, and release notes containing the APK SHA-256 and signing certificate SHA-256.

### 4.4 Finish App Links wiring

Copy the signing certificate SHA-256 from the workflow job summary (or from `keytool`) into Railway's `ANDROID_CERT_SHA256` variable, then redeploy the API. Verify:

```powershell
curl.exe https://<api-host>/.well-known/assetlinks.json
```

It must return one entry with `"package_name":"com.parivaarpay.app"` and your release certificate fingerprint. With this in place, `https://<api-host>/i/<token>` links open the ParivaarPay app directly on phones (Android App Links) and fall back to the small invite landing page in browsers.

> Testing App Links with a debug build? Add the debug signing certificate SHA-256 as a second comma-separated value in `ANDROID_CERT_SHA256`.

### 4.5 Install on phones

1. Open the Release page on the phone (or send its link) and download `ParivaarPay-<tag>.apk`.
2. Android asks to allow installing from that browser/file app — allow it for this install.
3. Play Protect may show "unrecognized developer" for sideloaded builds: use **Install anyway** (or during a pilot, temporarily turn off Play Protect scanning for this install and turn it back on).
4. Updates: install the newer APK over the old one. It must be signed with the same keystore.
5. Minimum Android version is 10 (API 29).

---

## 5. Vercel (optional public landing page)

Vercel is **not required** for the app to work: Railway already serves the API, the `/i/<token>` invite landing page, and `assetlinks.json`. Use Vercel only if you want a friendly download page such as `https://parivaarpay.vercel.app`.

1. Create a `web/` folder in the repo with an `index.html` that links to:
   `https://github.com/<owner>/<repo>/releases/latest`
   (or a specific `ParivaarPay-<tag>.apk` asset).
2. In Vercel: **Add New → Project → Import** the GitHub repo.
   - Root Directory: `web`
   - Framework Preset: Other
   - Build Command / Output: leave defaults (static HTML)
3. Deploy. No environment variables or server functions are needed.

Important: do **not** put `assetlinks.json` on Vercel unless your invite host (`PUBLIC_BASE_URL`) is that Vercel domain. Android verifies `https://<host>/.well-known/assetlinks.json` on the **same host** as the invite links. Keeping invites on the Railway host (or a custom domain attached to Railway) avoids split hosting.

---

## 6. Custom domain (optional)

If you attach e.g. `api.parivaarpay.in` to the Railway API service:

1. Set Railway `PUBLIC_BASE_URL=https://api.parivaarpay.in` and redeploy.
2. Update GitHub variable `PARIVAARPAY_API_BASE_URL=https://api.parivaarpay.in`, bump the version, and release a new APK. The host is baked into the app at build time (invite link filter + API URL).
3. `assetlinks.json` is automatically served on the new host by the backend.
4. Firebase settings do not change.

---

## 7. Live verification checklist

- [ ] `GET https://<api-host>/healthz` → 200 `{"status":"ok"}`
- [ ] `GET https://<api-host>/readyz` → 200 `{"status":"ready"}`
- [ ] `GET https://<api-host>/.well-known/assetlinks.json` → package `com.parivaarpay.app` + release cert fingerprint
- [ ] Railway logs do not contain `push_sender_stub`
- [ ] Release workflow succeeded; APK is signed and attached to GitHub Release
- [ ] Install APK on admin phone and Maa's phone (both Android 10+)
- [ ] Admin creates family, invites Maa; invite link opens app or shows landing page; after install the link opens the join screen
- [ ] Maa joins → admin sees pending member live → admin confirms → Maa becomes active
- [ ] Grant notification permission on both phones
- [ ] Maa scans a shop QR → admin receives the request (foreground via WebSocket; background via FCM push)
- [ ] Admin approval screen shows payee name, UPI ID, amount and risk — no screenshot is sent
- [ ] Admin taps **Pay with UPI app** → Android shows installed UPI apps via `upi://pay` → payment happens in the UPI app (ParivaarPay never asks for UPI PIN)
- [ ] If the UPI app returns no clear result, admin answers "Did the payment go through?" (optionally enters UTR) → Maa's app updates live to Paid (with UTR/time/who paid) or stays waiting for confirmation
- [ ] Force-stop Maa's app, trigger a request, confirm the background push arrives before declaring FCM live

---

## 8. Notes and caveats

- **Secrets:** never commit `.env`, `google-services.json`, service-account JSON, or keystores. Railway variables and GitHub secrets are the right places.
- **Release build HTTPS:** debug builds allow cleartext HTTP for `10.0.2.2`; release builds do not. `PARIVAARPAY_API_BASE_URL` must be HTTPS.
- **JWT seed:** rotating `JWT_ED25519_SEED` invalidates existing sessions/tokens; users sign in again.
- **Migrations:** the API container does not auto-migrate. Always run `/app/migrate up` (see §1.3) before starting the new API version. Back up Postgres before schema-changing deploys.
- **Rate limits behind Railway proxy:** see `TRUSTED_PROXIES` in §1.2.
- **Push not verified yet:** as of this guide's writing, no Firebase project/credentials exist in this repo, so real FCM delivery is still unverified. Follow §7's force-stop test before calling push production-ready.
