# Stowbox

Stowbox is an Android app that backs up installed apps as APK files and installs them again later. It can also download APKs from Google Play with your own account.

It copies only APK files (base and splits), never app data such as settings, logins or files. It needs no root.

- Backup: one app, a selection, all apps, or only those that changed since the last backup. Files go flat into a folder you pick, with a SHA-256 for each file.
- Restore: lists the backups in a folder and marks each one: not installed, older or newer installed, signed differently, or incompatible with this phone. Installs base and splits in one session.
- Schedule: a daily, weekly or monthly backup of changed apps while the phone charges.
- Play: sign in with an email and an AAS token, search, see details, download free or bought apps (with splits, hash checks and resume), and check installed apps for updates.

Android 8.0 (API 26) or newer. Sideloaded, not on Google Play.

## Docs

- [Using Stowbox](docs/USAGE.md)
- [Building and developing](docs/DEVELOPMENT.md)
- [Backup folder and manifest format](docs/MANIFEST.md)
- [Status and open items](todo/README.md)

## License

GPL-3.0-or-later, see [COPYING](COPYING). The Play part uses [gplayapi](https://gitlab.com/AuroraOSS/gplayapi).
