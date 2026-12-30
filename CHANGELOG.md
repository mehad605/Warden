# Changelog

All notable changes to Warden are documented in this file.

## [3.2.0] - 2026-12-30

### Performance
- **Dynamic accessibility event subscription (`AccessibilitySubscriptionPolicy`, mirroring LockedSecure v2.5.5):**
  - Pauses all event delivery (`eventTypes = 0`, `500 ms` timeout) while the screen is off or locked on the keyguard, eliminating background Binder IPC and CPU wakeups.
  - Switches to `TYPE_WINDOW_STATE_CHANGED` only (`250 ms` timeout) when unlocked with no active keyword or website content-scanning rules.
  - Uses `TYPE_WINDOW_STATE_CHANGED | TYPE_WINDOW_CONTENT_CHANGED` with `notificationTimeout = 250 ms` (up from `150 ms`) and a `350 ms` per-package content burst throttle (up from `200 ms`) when actively scanning.
  - Updates `serviceInfo` only when target parameters actually change (zero redundant Binder writes).
- **Zero-IPC hot path & early pre-filtering:**
  - Caches screen interactivity and keyguard lock state via broadcasts instead of calling `PowerManager.isInteractive` twice per event.
  - Drops non-scannable `TYPE_WINDOW_CONTENT_CHANGED` events before copying the event or waking the coroutine worker (`BlockerCoordinator.shouldAcceptEvent`).

### Changed
- **Dependency & toolchain upgrades:** Gradle `9.9.2`, AGP `9.5.3` (built-in Kotlin, `compileSdk = 36`), `ktlint` plugin `15.0.1`, `detekt` `1.23.8`, `core-ktx` `1.18.0`, `appcompat` `1.8.0`, `material` `1.14.0`, `activity` `1.13.1`, `fragment-ktx` `1.9.2`, `lifecycle-viewmodel-ktx` `2.11.1`, `coroutines-test` `1.11.0`, `robolectric` `4.18.1`, `androidx.test:core` `1.7.0`, `androidx.test.ext:junit` `1.3.0`, `espresso-core` `3.7.0`.
- Updated `LetterJumpBarBinder` to reference `androidx.appcompat.R.attr.colorPrimary` for Material `1.14.0` compatibility.
- Updated `app/build.gradle.kts` for Gradle 9 (`ProcessBuilder` replacing removed `Project.exec`, `base { archivesName.set("Warden") }`, `androidResources { localeFilters }`, `kotlin { jvmToolchain(17) }`).
- Compacted `BlockAlertPresenter` and `KeywordsSectionBinder` to stay within the 300-line `ArchitectureRulesTest` cap after `ktlint 15.0.1` formatting.
