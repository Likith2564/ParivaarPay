# ADR-010: Backend-first execution; toolchains outside the repo and off C:

- **Date:** 2026-12-17
- **Status:** Accepted

## Context
Solo build with limited disk space on `C:`; repo lives at `D:\ParivaarPay` and starts empty. The backend must be reliable before mobile work depends on it. M0 device spikes (UPI intent, QR parsing, call screening) need physical phones and are independent of backend M1a/M1b.

## Decision
1. Write docs first (this pass), then implement backend M1a/M1b with tests and OpenAPI, before mobile core flow.
2. Do not install toolchains, SDKs, skills or caches into the repo or on `C:`. When installation begins, place Go, JDK, Android SDK, Go caches (`GOPATH`, `GOMODCACHE`, `GOCACHE`) and `GRADLE_USER_HOME` under `D:\devtools\...` (outside `D:\ParivaarPay`) or another drive with space; only source, docs, lockfiles and small generated files live in the repo.
3. No package installs in this documentation pass.

## Consequences
- Repo remains clean and portable; CI uses its own toolchains.
- Backend milestones can start without waiting for device spikes; mobile UI waits for Spike A result (UPI intent restrictions, R1).
