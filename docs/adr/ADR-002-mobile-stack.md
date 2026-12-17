# ADR-002: Kotlin + Compose Multiplatform for mobile

- **Date:** 2026-12-17
- **Status:** Accepted
- **Source:** PRODUCT.md §7.2 ADR-2

## Decision
Single Kotlin codebase using Compose Multiplatform, Android-first with iOS Family mode as a stretch goal. Modules per PRODUCT.md §8.2: `shared/domain` (pure Kotlin), `shared/data`, `composeApp`, `androidSafety`, `androidApp`, `iosApp` (stretch).

## Rationale
- Maa mode depends on deep Android APIs (call screening, usage stats, notification listener) — no cross-platform bridge needed.
- CMP iOS is stable; Family mode can be added later without a rewrite.

## Rejected
- Flutter (still needs Kotlin bridges for Android-only APIs).
- Rust/Dioxus (immature mobile ecosystem, webview UI).
