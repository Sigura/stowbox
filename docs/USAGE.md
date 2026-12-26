# Using Stowbox

Stowbox has four tabs: Play, Backup, Restore and Settings. It opens on Play.

Pick the download and backup folder first. The Play tab asks for it when none is set, and Settings and Backup can change it. Downloads and backups both go there.

## Downloading from Google Play

Tap Sign in with Google and log in on Google's page, which opens inside Stowbox. Stowbox swaps the login for a long-lived AAS token, keeps only that token and clears the page's cookies. Nothing on the phone changes: no microG or root needed. If the page doesn't work, paste your email and an AAS token from a token tool instead. The session is stored encrypted on the phone, and Sign out deletes it.

- Type an app name to search, or a package name such as `org.example.notes` to open it directly. Free apps in the results have a Download button.
- Download is possible only for free apps and apps this account bought. Files land in the folder with a manifest, so Restore can install them. Install works from the Play tab too.
- Device profile picks which phone Play serves the files for: this phone (default) or a bundled profile. Install is off for files of another profile.
- A stopped download resumes where it stopped: Retry downloads the apps that failed, were stopped or weren't reached. Every file is checked against Play's hash, and a mismatch deletes the file.
- Other version code: Check asks Play whether it still serves that version, then Download fetches it.
- After a download the card lists each file with its SHA-256, and Share hands the APKs to another app.
- ⚠ For an installed app (Android 9+), downloads send its signing certificate hash, so an update of an app whose key was rotated installs.
- Check installed apps for updates lists apps that have a newer version on Play, and Download all fetches them.

Play requests are rate-limited to about one every 2 seconds. If Play answers "rate limited", wait before trying again.

Google can flag an account that uses an unofficial Play client. The rate limit lowers that risk but doesn't remove it. Consider a secondary account.

## Backup

1. Pick the folder if you haven't. Stowbox keeps access to it, so you pick it once.
2. Use the row menu to back up one app, or select apps and tap Back up. Back up all and Back up changed only are in the top bar.

Back up changed only skips an app if the same version is already in the folder with all its files at the right sizes. Its count shows how many apps it would back up. The Not backed up filter shows only those apps.

A backup runs in the background with a notification and can be stopped there. If one app fails, the rest still run, and the result list says which apps were backed up, skipped (with the reason) or failed (with the error).

A version counts as backed up only once its `manifest_<package>_<versionCode>.json` is written, which happens after every APK is copied and hashed. Files left behind by a cancel or a crash don't count. The folder layout is in [MANIFEST.md](MANIFEST.md).

## Restore

1. Pick the folder that holds the backups. It can be the download and backup folder.
2. Each app shows its newest backup. Tap it to pick an older version.
3. Select apps and tap Install. Choose all missing or older selects the apps that aren't installed or are older on the phone.

The first install asks you to allow Stowbox to install apps. Android then asks you to confirm each app, one after another.

Marks next to each backup:

| Mark | Meaning |
|---|---|
| Not installed | Installs as a new app. |
| Older installed | Installs as an update. |
| Same version | Reinstalls the same version. |
| Newer installed | Android refuses a downgrade. |
| Signed differently | Android refuses it until you uninstall the installed app, which deletes its data. |
| Incompatible | The phone's Android version or CPU (ABI) doesn't match; the reason is shown. |

If Android refuses an install, Stowbox shows Android's own status and message, for example `INSTALL_FAILED_UPDATE_INCOMPATIBLE`.

Clean up… deletes old versions and keeps the newest 1, 2 or 3 of each app. It deletes the manifest first, so an interrupted clean-up never leaves a half version that looks complete.

## Scheduled backup

In Settings, turn on Scheduled backup and choose Daily, Weekly or Monthly. It runs Back up changed only for all apps into the folder, only while the phone charges. Settings shows the last run, its result and the next run.

If Stowbox loses access to the folder, the scheduled run fails with a notification that opens the folder picker.
