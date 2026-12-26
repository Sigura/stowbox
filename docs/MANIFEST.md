# Backup manifest format (version 1)

All files lie flat in the chosen backup folder. Each file name ends in `_<package>_<versionCode>`:

```
<backup folder>/
  base_org.example.notes_4021.apk
  split_config.arm64_v8a_org.example.notes_4021.apk   # the device's split file name + the suffix
  split_config.xxhdpi_org.example.notes_4021.apk
  manifest_org.example.notes_4021.json                # written last
  base_org.example.notes_4007.apk                     # an older version stays next to it
  manifest_org.example.notes_4007.json
```

Name rule: `<stem>_<package>_<versionCode>.<ext>`. `<stem>` is `base` for `sourceDir`, the split's file name without `.apk` for a split, and `manifest` for the manifest. To read the package and versionCode back from a manifest name, drop the `manifest_` prefix and `.json`, then split at the **last** `_`. The versionCode is digits only, and package names may contain `_` (`org.my_app`), so only the last `_` separates them. APK names are never parsed. Their names come from `files[].name`.

The manifest is written only after every APK has been copied and hashed. **A version counts as backed up only if its manifest exists and parses**, so files left behind by a crash or a cancel are written again on the next run (see "Changed only" below).

## Fields

```json
{
  "format": 1,
  "createdAt": "2026-12-26T11:17:10Z",
  "createdBy": { "app": "stowbox", "versionName": "0.1.0", "source": "device" },
  "package": "org.example.notes",
  "label": "Notes",
  "versionName": "4.2.1",
  "versionCode": 4021,
  "installer": "com.android.vending",
  "minSdk": 26,
  "targetSdk": 35,
  "signers": ["9b3c…64 hex chars"],
  "nativeAbis": ["arm64-v8a"],
  "files": [
    { "name": "base_org.example.notes_4021.apk", "split": null, "size": 18234567, "sha256": "e3b0…" },
    { "name": "split_config.arm64_v8a_org.example.notes_4021.apk", "split": "config.arm64_v8a", "size": 5234123, "sha256": "…" },
    { "name": "split_config.xxhdpi_org.example.notes_4021.apk", "split": "config.xxhdpi", "size": 301234, "sha256": "…" }
  ],
  "device": {
    "abis": ["arm64-v8a", "armeabi-v7a", "armeabi"],
    "densityDpi": 420,
    "sdk": 36,
    "model": "Pixel 8"
  }
}
```

| Field | Source on the phone | Notes |
|---|---|---|
| `format` | constant `1` | A reader refuses a manifest with a higher format and names the version it found. |
| `createdAt` | clock, UTC, ISO-8601 | |
| `createdBy` | this app's BuildConfig | `source` is `device` for a backup of an installed app and `play` for a Play download (M6). For `play`, `device` is the profile the files were fetched for, and `installer`, `signers` and `nativeAbis` may be empty. |
| `package` | `PackageInfo.packageName` | |
| `label` | `ApplicationInfo.loadLabel` | |
| `versionName` | `PackageInfo.versionName` | may be `null` |
| `versionCode` | `PackageInfo.longVersionCode` | a 64-bit number, also in every file name |
| `installer` | `getInstallSourceInfo().installingPackageName` (API 30+), `getInstallerPackageName` below | `null` if unknown. Stored for information: a restore cannot set the original installer. |
| `minSdk`, `targetSdk` | `ApplicationInfo.minSdkVersion` / `targetSdkVersion` | used by the compatibility check |
| `signers` | SHA-256 of each signing certificate (`SigningInfo`, API 28+; `signatures` below) | lowercase hex. A restore over an installed app signed by a different key fails, and the check warns about it up front. *Added to your field list.* |
| `nativeAbis` | the `lib/<abi>/` folders found in **base.apk** | empty for apps with no native code or with code only in ABI splits. *Added to your field list.* |
| `files[].name` | the name in the backup folder, by the name rule above | |
| `files[].split` | `ApplicationInfo.splitNames[i]`, `null` for the base | the real split name, which may not be readable from the file name |
| `files[].size`, `sha256` | counted and hashed while the file is copied, in one pass | lowercase hex |
| `device.abis` | `Build.SUPPORTED_ABIS` | the phone the backup was made on |
| `device.densityDpi` | `DisplayMetrics.densityDpi` | |
| `device.sdk`, `device.model` | `Build.VERSION.SDK_INT`, `Build.MODEL` | |

Readers ignore unknown fields, so later versions can add fields without raising `format`.

## Changed only

A package is **skipped** when `manifest_<package>_<versionCode>.json` exists for its installed `versionCode`, parses, and every file it lists exists with the listed size. Files are not re-hashed for this check, because hashing would cost as much as copying again. Otherwise that version's files are written again from scratch. Files of older versions are kept.

## Compatibility marks on restore

The restore screen gives each app one mark. The first rule that matches wins:

| Mark | Rule |
|---|---|
| **Incompatible** | the ABI splits of the backup (`config.<abi>` with `<abi>` one of `armeabi_v7a`, `arm64_v8a`, `x86`, `x86_64`) include none of this phone's `SUPPORTED_ABIS`; or `nativeAbis` is non-empty and shares none of them; or `minSdk` is above this phone's SDK. The reason is shown, e.g. "ABI splits: x86_64; this phone: arm64-v8a, armeabi-v7a". |
| **Signed differently** | the app is installed and its signers differ from `signers`. Install would fail with `INSTALL_FAILED_UPDATE_INCOMPATIBLE`. *Added.* |
| **Newer version installed** | installed `versionCode` > backup's. Android refuses a downgrade without root. *Added.* |
| **Same version installed** | equal `versionCode` |
| **Older version installed** | installed `versionCode` < backup's |
| **Not installed** | — |

A missing density or language split is not a mark. Android falls back to the base resources, so the restore screen only notes it as "made for 420 dpi, this phone 560 dpi". Before installing, every file is hashed again and checked against `sha256`. If a file does not match, that app is not installed, and the report names the file.
