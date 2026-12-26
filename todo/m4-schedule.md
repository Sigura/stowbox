# M4 — scheduled backup

- [~] Settings: scheduled backup on/off, every 1, 7 (default) or 30 days. WorkManager `PeriodicWorkRequest(days)`, `setRequiresCharging(true)`, unique work name, `UPDATE`, so a new interval replaces the planned run.
- [~] The worker runs "changed only" for all user apps into the saved folder, as a foreground worker (`dataSync` type) with a progress notification and a summary notification at the end. On API 33+ it asks for `POST_NOTIFICATIONS` when the schedule is turned on.
- [~] If the folder permission is gone, the worker fails with a notification that opens the folder picker, so it does not fail silently.
- [~] Settings shows when the last run happened, its result, and the next run as WorkManager reports it.

Verify on a device:
- the job runs while charging (force it with `adb shell cmd jobscheduler run -f com.stowbox <id>`, I'll give the exact command);
- it doesn't run on battery;
- the notifications show up and the summary is right;
- switching Daily → Monthly moves "Next run" in Settings.
