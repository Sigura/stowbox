# M3 — restore with split installs and compatibility marks

- [~] Restore tab: pick a backup folder (it may be the same as the backup folder) and list the `manifest_<package>_<versionCode>.json` files in it. For each package, show the newest version and let me pick an older one.
- [~] Marks from `:core` `Compatibility.check(manifest, device, installed?)`: Incompatible (with reason), Signed differently, Newer installed, Same version, Older installed, Not installed. Rules in docs/MANIFEST.md.
- [~] `REQUEST_INSTALL_PACKAGES`. If "Install unknown apps" is off for this app, a button opens `ACTION_MANAGE_UNKNOWN_APP_SOURCES`.
- [~] Install one app:
  - re-hash each file against the manifest;
  - `PackageInstaller.createSession(MODE_FULL_INSTALL)` with `setAppPackageName` and the total size;
  - write base and all splits into the one session;
  - `commit` with a `PendingIntent` to a receiver.
- [~] Queue: selected apps install one after another. On `STATUS_PENDING_USER_ACTION` the system confirmation opens. The next app starts after the result comes back, success or failure.
- [~] The result shows the status name and `EXTRA_STATUS_MESSAGE` as Android gave them, e.g. `INSTALL_FAILED_UPDATE_INCOMPATIBLE: Existing package … signatures do not match`.
- [~] The queue survives the confirmation screen and a rotation (state in a service / `SavedStateHandle`).
- [x] `:core` tests: each mark and its reason, ABI split name parsing, missing density splits are not a mark, and `minSdk`.

Verify on a device:
- restore a split app on a phone without it; restore over an older version;
- the "Signed differently" and "Newer installed" cases show Android's own message;
- a queue of 3+ apps shows a confirmation for each in turn;
- Android 14+ behaviour when the app is in the background during the queue.
