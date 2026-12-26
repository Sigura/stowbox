# Status

One app, **Stowbox** (`com.stowbox`). Its main job is downloading APKs from Google Play with your own account (M5–M7). It also backs up and restores installed APKs (M1–M4).

Legend: `[ ]` open · `[w]` code written, not compiled yet · `[x]` done and checked · `[~]` done, **verify on a device** · `⚠` skipped or partial, with the reason.

**Build (2026-12-26):** `scripts/check.sh` passes (`:core` tests, `:app` compile, `:app` unit tests). Not run on a device yet.

| # | Milestone | File | State |
|---|---|---|---|
| 0 | Project setup: Gradle, `:core` module, build script, crash screen, check script | [m0-setup.md](m0-setup.md) | checked; verify on a device |
| 1 | App list and backup of one app | [m1-list-and-backup-one.md](m1-list-and-backup-one.md) | checked; verify on a device |
| 2 | Back up all, changed only, manifest and hashes | [m2-backup-all.md](m2-backup-all.md) | checked; verify on a device |
| 3 | Restore with split installs and compatibility marks | [m3-restore.md](m3-restore.md) | checked; verify on a device |
| 4 | Scheduled backup | [m4-schedule.md](m4-schedule.md) | checked; verify on a device |
| 5 | Play: sign in and app details | [m5-play-signin-details.md](m5-play-signin-details.md) | checked; verify on a device |
| 6 | Play: download with splits, hashes and resume | [m6-play-download.md](m6-play-download.md) | checked; verify on a device |
| 7 | Play: search, install, update check | [m7-play-search-install-updates.md](m7-play-search-install-updates.md) | checked; verify on a device |

## Quick wins (branch `claude/quick-wins`, 2026-12-26)

- [~] Restore: "Choose all missing or older" skips apps whose same or a newer version is installed (`Check.worthInstalling`, tested in `:core`).
- [~] Restore: "Clean up…" keeps the newest 1, 2 or 3 versions of each app and deletes the rest, manifest first (`Prune`, tested in `:core`).
- [~] Backup: "Not backed up" filter chip, the count on "Back up changed only", the size of the selection.
- [~] Play: one field for app name or package name (`PlayQuery.isPackageName`, tested in `:core`); Back closes the details card; the keyboard key opens or searches; Paste button for the token.
- [~] Schedule: daily, weekly or monthly (see M4).
- [~] Play: update downloads send the installed app's certificate hash, so a key-rotated app's update installs (see M7).
- [~] Restore: a search box by name or package, and the size of the selection on the Install button.
- [~] Restore: "Choose all missing or older" picks only from the apps the search shows.
- [~] Play: "Sign in with Google" opens Google's login page in the app and swaps its `oauth_token` cookie for an AAS token (`GoogleLogin`, tested in `:core`); pasting a token stays below it.
- [~] Backup: "Largest first" sort chip; "App info" in the row menu opens Android's page for the app.
- [~] Play: "Open in Play Store" on the details card.
- [~] The app opens on the Play tab, and Play is the first tab.
- [~] Play details: download another version by its version code. Check asks Play first and shows its files and size, or Play's refusal; Download is enabled after a positive answer. ⚠ partial: its manifest takes `minSdk` and `targetSdk` from the current version, because Play's details describe only that one.
- [~] Play details: a ⚠ note when downloads send the installed app's certificate hash (API 28+, app installed). A wrong hash is accepted as the user's risk.
- [~] Play details: Share sends the downloaded APKs through the share sheet; each file is listed with its size and SHA-256 (selectable).
- [~] Install from the Play tab: Android's confirmation opens from any tab, the Play tab shows the install queue, and Install asks for "Install unknown apps" first.
- [~] Play: Retry for unfinished downloads; the result title and notification count outcomes ("2 downloaded, 1 failed", "Cancelled").
- [~] Play: Download on free search results, "No apps found", Clear for results and updates, Download all with its size, the details card scrolls into view.
- [~] Play: a folder row when no folder is picked; Sign out asks first; the sign-in form scrolls; the first download asks for notification permission.
- [~] Play fixes: a replaced request no longer clears the new one's busy line; a profile switch drops the old profile's results; sign out cancels the running request.
- [~] Tabs keep their state when switching; screen-reader labels for ✕, ⋮ and the tab icons; "Download and backup folder"; every running job stops with "Stop".
- [~] Backup and download services watch the job state once, so a second start doesn't post the summary twice.

Verify on a device: Clean up on a folder with 3+ versions of one app, then Restore lists only the kept ones; Back on the Play tab with details open; Paste fills the token field; Restore search filters the list and Install shows the selection size; Choose all with a search picks only the shown apps; Largest first sorts by size; App info opens the app's settings page; Open in Play Store opens the app's page; the app opens on Play; Check on an older version code shows Play's answer, and Download works after a positive one; the ⚠ certificate note shows for an installed app; Share hands all APKs to another app (e.g. a file manager or messenger); the hashes match `sha256sum`; Install from Play opens the confirmation without switching tabs; Retry resumes a stopped download; the details card scrolls into view; fields keep their text after switching tabs; TalkBack reads ✕ and ⋮; an update of a key-rotated app installs; Sign in with Google logs in and lists the account, a help link on the page opens in the browser, Back steps back through the page, and after sign-in the login isn't remembered (Sign out, then Sign in with Google asks for the password again).

Device testing waits until the end, as you asked. What only a phone can show is listed under **Verify on a device** in each file.

- Manifest format: [../docs/MANIFEST.md](../docs/MANIFEST.md)
- gplayapi notes: [play-notes.md](play-notes.md)

## Decisions (2026-12-26)

- Dependencies approved:
  - kotlinx-coroutines, kotlinx-serialization-json, JUnit 4;
  - gplayapi 4.0.1, OkHttp 5.5.1 (updated from 5.3.2 on 2026-12-26, with WorkManager 2.12.0 and kotlinx-serialization 1.13.0);
  - AndroidX: WorkManager, DataStore, activity-compose, lifecycle, core-ktx.
- App id `com.stowbox`, name "Stowbox".
- Play sign-in: Google's login page in a WebView, as Aurora Store does it; pasting email + AAS token stays as a backup.
- One app, not two.
