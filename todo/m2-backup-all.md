# M2 — back up all, changed only, manifest and hashes

- [w] Multi-select in the list, plus "Back up all" and "Back up changed only" in the top bar.
- [w] `:core` `ChangedOnly.decide(installed, folderListing)` returns back up or skip, with the reason: no manifest, a file missing, a size that differs, or the same version already backed up. Rule in docs/MANIFEST.md.
- [w] The job runs in a foreground service started by the screen, so the backup goes on when the screen is closed. It shows the overall count (apps n/m, bytes n/m) and the current app's bytes, and it can be cancelled from the screen and from the notification.
- [w] Result list: backed up / skipped (reason) / failed (error text). One failed app does not stop the rest.
- [w] Reading the backup folder is fast: one `DocumentsContract` children query for the whole flat folder (name + size), not `DocumentFile.findFile` in a loop (slow on big folders).
- [w] `:core` tests: every branch of the changed-only decision, total progress over several apps, the order of results.

Verify on a device:
- "Back up all" on the real app set, time taken, notification progress;
- after it, "Changed only" skips everything; after an app updates, it backs up only that one;
- killing the app mid-run leaves no half-written version that counts as a backup.
