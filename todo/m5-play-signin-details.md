# M5 — sign in and app details

- [w] Sign-in screen: email + AAS token, then `SessionFactory.authenticate` with the chosen device profile. The session is stored encrypted with a Keystore key. The token never goes to logs, crash reports or `toString` (the crash report drops any line with it).
- [w] On start, `SessionFactory.validate(session)`. On `Unauthorized`, go back to sign-in and show Play's reason.
- [w] Sign out deletes the stored session and the key.
- [w] Open by package name: label, versionName/versionCode, size, free / price / owned (field names checked in the 4.0.1 source first).
- [w] Rate limiter in `:core`: a token bucket (default: 1 request per 2 s, bursts of 3). Every Play call goes through it. `RateLimited` (HTTP 429) is shown, not retried in the background.
- [w] `:core` tests: limiter timing with a fake clock.

Verify on a device / real account: sign-in, session reuse after a restart, details of a free app and of a bought app.
