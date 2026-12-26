# Stowbox

Android app (`com.stowbox`): backs up and restores installed APKs (base + splits) into a flat SAF folder, plus a Google Play part built on gplayapi 4.0.1. Kotlin + Compose, minSdk 26, target/compile 37, GPL-3.0-or-later, sideloaded.

- Check command: `scripts/check.sh` (`:core` tests, `:app` compile, `:app` unit tests; `--apk` also builds). Debug APK for a device: `./build-apk.sh` → `release/stowbox-debug.apk`.
- Modules: `:core` is pure JVM (JUnit 4) and holds the logic that can be tested without a phone; `:app` holds Android code. Put new testable logic in `:core`.
- Status and decisions: `todo/README.md`; backup format and rules: `docs/MANIFEST.md`; gplayapi API facts: `todo/play-notes.md`.
- App data is never backed up, only APK files. No root.
- Ask before adding any dependency. No lint-suppression additions.
- Device-only behaviour goes in the milestone file's "Verify on a device" list, marked `[~]` once written and compiled.
