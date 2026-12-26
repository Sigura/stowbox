# Play part (M5–M7): library notes

## What I checked in gplayapi (README and source at gitlab.com/AuroraOSS/gplayapi, master, 2026-12-26)

- Artifact `com.auroraoss:gplayapi:4.0.1` on Maven Central. It is an AAR, minSdk 23, GPL-3.0-or-later. It is built with Kotlin 2.3.21, AGP 9.3.1, OkHttp 5.3.2 and protobuf-javalite 4.34.1.
- Sign-in: `SessionFactory(engine).authenticate(email, token, TokenType.AAS | TokenType.AUTH, device, locale)`, then `PlayClient(engine, PlaySessions { session })`. The `AuthenticatedSession` is `@Serializable`, and `SessionFactory.validate(session)` checks it on the next launch.
- **The library has no sign-in screen and no public way to turn a web login into a token.** The OAuth → AAS exchange exists only as `internal AuthService.aasToken`. Its README says to get the AAS token with whyorean's Authenticator or AASTokenGrabber. Doing that exchange ourselves would mean reimplementing protocol, which you ruled out. So the only flow the library supports is: **you paste your email and an AAS token** that you got with one of those tools.
- Details: `client.apps.details(pkg)`; bulk `client.apps.details(listOf(...))` for the update check; `client.search.results(q)`.
- Files: `client.delivery.resolve(pkg, versionCode, offerType[, certificateHash])` returns `AppFile`s with `url`, `size`, `sha1`, and `sha256` for the base and splits. The download itself is ours, done with OkHttp.
- Profiles: `DeviceRegistry.available()` (23 bundled), `DeviceRegistry.byId`, and this phone via `DeviceRegistry.parse("native", NativeDeviceProperties.read(context))`. `read` is slow and is read once per process. It needs `<queries>` for `com.google.android.gms` and `com.android.vending`.
- Errors: a sealed `PlayException` (`Unauthorized`, `AppNotPurchased`, `AppNotSupported`, `NotFound`, `RateLimited`, …) with the wire's `code` and `reason`, which are shown as they are. `IOException` means offline. `CancellationException` passes through, and cancelling cancels the OkHttp call.
- Still to check in M5 against the 4.0.1 source: the exact `App` model fields for price, free and "owned by this account". The README doesn't name them.

## Dependencies (approved 2026-12-26)

| Dependency | Why |
|---|---|
| `com.auroraoss:gplayapi:4.0.1` | the Play protocol (you named it) |
| `com.squareup.okhttp3:okhttp:5.5.1` | gplayapi pulls in 5.3.2; the direct declaration takes it to 5.5.1. Declared directly because downloads with `Range` use it |
| `org.jetbrains.kotlinx:kotlinx-coroutines-android` / `-core` | suspend API, cancellation |
| `org.jetbrains.kotlinx:kotlinx-serialization-json` + plugin | to store the `@Serializable` session (encrypted) |
| `junit:junit:4.13.2` | tests |

Token storage: an AES-GCM key in the **Android Keystore** encrypts the serialised session into an app-private file. I'm not using `androidx.security:security-crypto` (EncryptedSharedPreferences), because Google deprecated it in 2025. That saves one dependency.

## Decisions

- Sign-in by pasting email + AAS token: approved 2026-12-26.
- Google web login as Aurora Store does it (WebView on `EmbeddedSetup`, the `oauth_token` cookie exchanged for an AAS token at `android.clients.google.com/auth`, code adapted from Aurora's GoogleLoginScreen.kt and AC2DMTask.kt): approved 2026-12-26, with pasting kept as a backup. This reverses the earlier "no protocol of our own" choice for this one request. Logging in through the phone's own account (AccountManager) needs microG, so it is left out.
- One app together with the backup part: decided 2026-12-26.

Google can flag an account that uses an unofficial client. The rate limit lowers that risk but doesn't remove it.
