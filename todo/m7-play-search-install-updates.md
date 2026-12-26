# M7 — search, install, update check

- [~] Search by name (`client.search.results`), rate-limited, with results opening the details screen.
- [~] Install: a PackageInstaller session with the downloaded base + splits, a re-hash before writing, and the result with `EXTRA_STATUS_MESSAGE` (the installer code from M3).
- [~] Update check: installed user apps → bulk `apps.details` in batches of up to 50 through the limiter → list where Play's versionCode is higher.
- [~] Pass `certificateHash` of the installed app to `delivery.resolve` (API 28+, installed apps only): SHA-1 of the current signer's certificate, URL-safe Base64 without padding, as Aurora Store computes it (`PlayCertificate.hash`, tested in `:core`). Play needs it to serve an update that installs over a key-rotated app.
- [x] `:core` tests: the update comparison (higher, same, lower, missing on Play), batching.

Verify on a device / real account: search results, install of a downloaded app, an update shows after an app gets one on Play; an update of a key-rotated app (API 28+) installs.
