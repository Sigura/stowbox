# M7 — search, install, update check

- [w] Search by name (`client.search.results`), rate-limited, with results opening the details screen.
- [w] Install: a PackageInstaller session with the downloaded base + splits, a re-hash before writing, and the result with `EXTRA_STATUS_MESSAGE` (the installer code from M3).
- [w] Update check: installed user apps → bulk `apps.details` in batches of up to 50 through the limiter → list where Play's versionCode is higher.
- [ ] Pass `certificateHash` of the installed app to `delivery.resolve`. gplayapi only needs it after a signing-key rotation.
  - ⚠ skipped: gplayapi's docs don't say which encoding `ch` expects, and a guess could break every update download. Without it, an app whose key was rotated fails with `INSTALL_FAILED_UPDATE_INCOMPATIBLE`, and the install reports that.
- [w] `:core` tests: the update comparison (higher, same, lower, missing on Play), batching.

Verify on a device / real account: search results, install of a downloaded app, an update shows after an app gets one on Play.
