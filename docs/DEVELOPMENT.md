# Building and developing

## Requirements

- JDK 17 or newer
- Android SDK with platform 37 (`ANDROID_HOME` set, or `sdk.dir` in `local.properties`)

## Build and install

```sh
./build-apk.sh                    # debug APK → release/stowbox-debug.apk
./build-apk.sh --install          # build and install with adb
adb install -r release/stowbox-debug.apk
```

`./build-apk.sh --help` lists the other options (release variant, clean, lint).

## Checks

```sh
scripts/check.sh          # :core tests, :app compile, :app unit tests
scripts/check.sh --apk    # the same, then a debug APK
```

## Modules

| Module | Holds |
|---|---|
| `:core` | Pure Kotlin/JVM logic with JUnit 4 tests: manifest, file names, changed-only rule, compatibility marks, clean-up, download queue, hashing, rate limiter. |
| `:app` | Android code: Compose screens, SAF folder access, PackageInstaller, foreground services, WorkManager, the Play client. |

Logic that can be tested without a phone goes into `:core`.

## Rules

- Only APK files are backed up, never app data. No root.
- The backup folder format is fixed in [MANIFEST.md](MANIFEST.md). Change its `format` number if the layout changes.
- Ask before adding a dependency. The approved ones are listed in [todo/play-notes.md](../todo/play-notes.md).
- The AAS token and session never go to logs or crash reports.

## Status

Milestones, open items and the checks that need a real phone are in [todo/README.md](../todo/README.md). Facts about the gplayapi 4.0.1 API are in [todo/play-notes.md](../todo/play-notes.md).
