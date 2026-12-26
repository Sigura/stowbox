# M6 — download with splits, hashes and resume

- [w] Profile picker: this phone (default) or one of `DeviceRegistry.available()`.
- [w] Download only if the app is free or owned. Otherwise the button is disabled, with "not bought by this account". There is no way around this.
- [w] `delivery.resolve` → base + splits → flat in the backup folder with the same names (`base_<package>_<versionCode>.apk`, …), through `.part` files. A `manifest_<package>_<versionCode>.json` (docs/MANIFEST.md, `createdBy.source = "play"`, `device` = the chosen profile) is written last, so Restore lists and installs Play downloads too.
- [w] Resume: a `.part` file keeps its bytes, and the next try sends `Range: bytes=<n>-`. A `200` instead of `206` starts the file over. URLs expire, so a resume calls `resolve` again first.
- [w] Hash: SHA-256 where the API gives it, else SHA-1, computed while downloading (on resume, the existing bytes are read again first). On a mismatch the file is deleted and the error names the file and both hashes.
- [w] Queue in `:core`: files of one app in order, one app at a time, per-file and total progress, cancel. A foreground service with a notification.
- [w] `:core` tests: queue order, cancel, resume offsets, hash check (match, mismatch, SHA-1 fallback), file layout names. A fake transport is used, nothing calls Google.

Verify on a device / real account: resume writes with the SAF mode `"wa"` (append). Android's own storage provider supports it, but other providers may not; a split app downloads fully, resume after airplane mode, a file for another profile.
