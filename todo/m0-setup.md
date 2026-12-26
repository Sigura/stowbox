# M0 — project setup

Goal: an empty app that builds, a pure Kotlin module with a passing test, and the crash screen.

- [x] Gradle 9.9.4, AGP 9.5.3, Kotlin 2.5.0, JDK 17 (the latest stable on 2026-12-26; the cached ones were older). compileSdk 37.1 (Compose 1.13.1 requires it), targetSdk 37 (Android 17), minSdk 26.
- [x] Modules: `:app` (Android, Compose, Material 3), `:core` (plain `kotlin("jvm")`, no Android imports, JUnit 4).
- [x] `COPYING` (GPL-3.0 text) and an SPDX header `GPL-3.0-or-later` in each source file.
- [x] `build-apk.sh` from media_viewer: `APP_PKG=com.stowbox`, `APK_NAME=stowbox`, the git hash becomes optional (there is no git repo), and `:core:test` runs before assembling.
- [x] `scripts/check.sh` runs, fastest first: `:core:test`, then `:app:compileDebugKotlin`, `:app:testDebugUnitTest`, `assembleDebug`.
- [~] Crash screen, copied from media_viewer (`CrashHandler` + `CrashActivity` in the `:crash` process):
  - the uncaught exception goes to `filesDir/crash_pending.txt` with the version, Android, model, time, thread and stack trace;
  - `MainActivity` checks for a pending report before `setContent` and opens `CrashActivity`;
  - buttons: Copy details, Restart, Close, Reset settings (drops DataStore). "Clear cache" goes, because there is nothing to clear. The report replaces the Play tokens with `<hidden>`.
- [~] Rules taken from media_viewer's crash fixes, applied in m1–m4:
  - a copy goes to `.name.part` and is renamed when done; on any failure or cancel it is deleted (0054bc4, f13f7d4);
  - `ensureActive()` per app and per 1 MB chunk, and `CancellationException` is re-thrown before any `catch (e: Exception)`;
  - cleanup runs in `finally` with `withContext(NonCancellable)`;
  - a replaced job must not write "stopped" over the job that replaced it (2be1aaa);
  - lazy-list keys are unique (package name, or package + versionCode in restore lists) (a326f00);
  - the icon cache is keyed by package + `lastUpdateTime` (4622844);
  - the selection survives process death (`SavedStateHandle`) (909eb4a);
  - an app that fails, e.g. an unreadable file, is reported and the job goes on, so one app cannot stop the whole job (8af91c3).

Verify on a device: none.
