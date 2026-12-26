# Stowbox

Stowbox is an Android app that downloads APK files of Android apps from Google Play with your own account. It also backs up the APKs of installed apps and installs them again later.

It handles only APK files (base and splits), never app data such as settings, logins or files. It needs no root.

- Download: sign in with Google's login page (or paste an AAS token), search by name or package, and download free or bought apps with all their splits. Each file is checked against Play's hash, and a stopped download resumes. Downloads can be for this phone or another device profile, and installed apps can be checked for updates.
- Backup: one app, a selection, all apps, or only those that changed since the last backup. Files go flat into a folder you pick, with a SHA-256 for each file.
- Restore: lists the downloads and backups in a folder and marks each one: not installed, older or newer installed, signed differently, or incompatible with this phone. Installs base and splits in one session.
- Schedule: a daily, weekly or monthly backup of changed apps while the phone charges.

Android 8.0 (API 26) or newer. Sideloaded, not on Google Play.

## Docs

- [Using Stowbox](docs/USAGE.md)
- [Building and developing](docs/DEVELOPMENT.md)
- [Backup folder and manifest format](docs/MANIFEST.md)
- [Status and open items](todo/README.md)

## License

GPL-3.0-or-later, see [COPYING](COPYING). The Play part uses [gplayapi](https://gitlab.com/AuroraOSS/gplayapi), and the Google sign-in is adapted from [Aurora Store](https://gitlab.com/AuroraOSS/AuroraStore) (GPL-3.0-or-later).
