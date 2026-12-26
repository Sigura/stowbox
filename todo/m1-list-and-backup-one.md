# M1 — app list and backup of one app

- [w] First screen: a banner saying **"Only APK files are backed up, never app data (settings, logins, files). No root needed."**
- [w] `QUERY_ALL_PACKAGES` in the manifest. The list shows user apps only (no `FLAG_SYSTEM`; updated system apps are left out too).
- [w] Row: icon, label, package, versionName (versionCode), total size of base + splits. Sort by name, search box.
- [w] Icons load off the main thread, only for visible rows, from a small LRU cache keyed by package + `lastUpdateTime`.
- [w] Pick the backup folder with `ACTION_OPEN_DOCUMENT_TREE`, keep it with `takePersistableUriPermission`, store the URI in DataStore, and show the folder name with a Change button.
- [w] Back up one app (row menu → Back up):
  - copy `sourceDir` as `base_<package>_<versionCode>.apk` and each `splitSourceDirs` file as `<its name>_<package>_<versionCode>.apk`, all flat in the backup folder, through `.part` + rename (`DocumentsContract`);
  - SHA-256 and size counted in the same pass;
  - `manifest_<package>_<versionCode>.json` written last (format in docs/MANIFEST.md, code in `:core`).
- [w] Progress (bytes for this app, file n of m) with a Cancel button. Cancel deletes that version's files written so far.
- [w] `:core` tests: manifest write → read round trip, unknown fields ignored, a higher `format` refused, splits listed in order, hex hashing of known vectors.

Verify on a device:
- the list matches the launcher's user apps and its size column looks right;
- the backup of a split app (e.g. a Play Store app with `split_config.*`) has every split, and `sha256sum` on a PC matches the manifest;
- Cancel in the middle leaves none of that version's files;
- the folder permission survives a phone restart.
