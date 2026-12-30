# Legacy build for Android 8 and 9 (asked 30 Dec 2026)

Arif (30 Dec 2026, 05:41 and 05:47 UTC): build a separate legacy version for Android 8 and 9, as for Battery Doctor,
so the working, well-tested code for modern Android is impacted as little as possible. "Do it carefully."

## Structure: one codebase, two builds

| | Modern (unchanged) | Legacy (new) |
|---|---|---|
| Gradle flavor (dimension `os`) | `modern` (the default in Android Studio) | `legacy` |
| Android versions | 10 and later (minSdk 29) | 8.0, 8.1 and 9 (minSdk 26); also installs on 10+, where it takes the modern code paths |
| Package | `com.mecres.smsorganizer` | the same (one Play listing) |
| versionCode | `code` from version.properties | `code - 1` (Play: the build for the higher API level must have the higher code) |
| versionName | YYYY.MM.DD | the same |
| Tests | every existing test, unchanged, runs as `testModernDebugUnitTest` | `src/testLegacy` (package `com.mecres.smsorganizer.legacy`), run at SDK 26, 27 and 28 |

Why a flavor and not a long-lived branch: a branch would need every modern fix merged into it by hand and would drift.
With a flavor, both builds come from the same code on every commit, and the modern APK is built exactly as before.

Why the library modules keep minSdk 29: lowering them would change the SDK their existing Robolectric tests run at and
what lint checks there, which touches the modern build. Instead the legacy flavor's manifest declares
`tools:overrideLibrary` for our own modules only (third-party libraries with a higher minSdk still fail the build).
The price is that the compiler no longer stops an API 29+ call in a library module, so three other guards replace it:

1. **Legacy lint across the Android modules:** CI runs `:app:sms:lintLegacyDebug -Pmecres.lintDependencies=true`,
   which checks the app and our Android library modules against Android 8.0 (for that run only, the libraries are
   given minSdk 26, because lint checks each module against its own minSdk; NewApi is an error) and prints
   the API findings in the log. The modern lint runs as before, without it. Lint does not analyze the pure Kotlin
   modules (core:common, sms:parse and the like); they use no Android APIs, and the emulator run covers their Java
   library calls on the paths it reaches.
2. **Source scan:** `LegacyApiScanTest` fails when a source file outside the allowed, version-checked files uses a
   framework class that does not exist on Android 8 or 9 (for example RoleManager).
3. **Real emulators:** a CI job installs the legacy APK on Android 8.0, 8.1 and 9 emulators (and the modern APK on
   Android 10 as a control), makes it the default SMS app, starts it, delivers a text, opens New message, runs 300
   random taps (monkey, fixed seed) and fails on any crash. Screenshots and logs are kept.

The only shared code that changes is where Android 8 and 9 have no equivalent at all. Each change is a version check
whose Android 10+ branch is the previous code, word for word.

## What differs on Android 8 and 9, item by item

| # | Area | Android 10+ (modern) | Android 8 and 9 (legacy) | What the legacy build does |
|---|---|---|---|---|
| L-01 | Default SMS app check | RoleManager.isRoleHeld(ROLE_SMS) (API 29) | No RoleManager; calling it crashes | `Telephony.Sms.getDefaultSmsPackage()` equals our package. In `DefaultSmsRole` and the onboarding checker. |
| L-02 | Asking to become the default SMS app | RoleManager request (list of SMS apps) | System dialog "Change SMS app?" (Yes / No) | `Telephony.Sms.Intents.ACTION_CHANGE_DEFAULT` with our package. Same result handling: the app re-checks on return. Onboarding text does not name the dialog, so no new strings. |
| L-03 | SMS permissions after becoming default | Granted with the role | Android 8 and 9 grant them to the new default SMS app too; the app still asks for READ/RECEIVE_SMS as today | No change. |
| L-04 | Notification channels | API 26+ | API 26+: present | No change. |
| L-05 | Notification permission | Asked on 13+ | Not a runtime permission | Already handled (SDK < 33 counts as granted). |
| L-06 | Exact alarms (scheduled send) | Asked on 12+ ("Alarms and reminders") | Always allowed | Already handled (SDK < 31: exact, no permission screen). Tested at SDK 26 to 28. |
| L-07 | Background limits, WorkManager | JobScheduler + Doze, App Standby buckets on 9 | Same model (Oreo background limits; Pie adds standby buckets) | No change. SMS_DELIVER, BOOT_COMPLETED, TIME_SET and TIMEZONE_CHANGED are exempt from Oreo's broadcast limits. |
| L-08 | App lock: fingerprint or phone PIN | BiometricPrompt, BIOMETRIC_WEAK or DEVICE_CREDENTIAL | androidx.biometric uses FingerprintManager on 8 and the system prompt on 9; the PIN path goes through the lock screen's confirm screen | No change: AndroidX supports this combination on every API level. Needs a real phone to see. |
| L-09 | SQLCipher, Keystore | AES-256-GCM key in AndroidKeyStore | Supported since Android 6 | No change. No StrongBox or API 28+/30+ key options are used. |
| L-10 | Backup files, export | Storage Access Framework (create/open document) | Same API (Android 4.4+) | No change. No direct storage paths are used. |
| L-11 | Gemini Nano | Only through AICore on some Android 14+ phones | Never available | Already handled: the extractor choice falls back to Gemma 3 270M (where RAM allows) or the rules. |
| L-12 | Per-app language | System setting on 13+, the app's own picker everywhere | The app's own picker; AppCompat stores the choice (`autoStoreLocales`) | Already handled (manifest service is declared). |
| L-13 | Keep app data on uninstall | `hasFragileUserData` (Android 10+) | Android ignores it; no "Keep app data" choice | The existing text already says "If Android asks ... Not every phone shows this choice, so keep a backup file too." No change. |
| L-14 | Follow phone's dark theme | System dark theme on 10+ | No system-wide dark setting (Android 9 has none for apps) | "Follow phone" shows the light theme unless the phone reports night mode. Dark and Light can still be picked. Open for Arif: default to Dark on legacy? |
| L-15 | Clipboard: hide copied codes | `EXTRA_IS_SENSITIVE` (13+) | Ignored; a toast confirms the copy | Already handled. |
| L-16 | PendingIntent mutability, MediaRecorder(context), battery page | Version-checked | Older paths | Already handled. |
| L-17 | Library minimum versions | Compose, Room, WorkManager, SQLCipher, Sentry, PostHog, Biometric | All support API 26 or lower | The build fails if any third-party library needs more (overrideLibrary lists only our modules). |
| L-18 | TLS to the Worker, Sentry, PostHog | TLS 1.3 | TLS 1.2 (all three accept it); Let's Encrypt root trusted since Android 7.1.1 | No change. Needs a real phone to see. |
| L-19 | Play distribution | | | Same package, legacy versionCode one lower. Open: Play rejects two artifacts with the same code, so from the first joint release `bumpVersion` has to leave a gap (step by 2). Not changed here, because it changes the modern release numbers; decision for Arif. Also unverified: Play Console's handling of two app bundles for different API levels in one release. |
| L-20 | Telemetry | Sentry and PostHog | Same; both report the Android version, and the legacy versionCode differs, so legacy crashes can be told apart | No change. Test builds stay marked internal as today. |
| L-21 | Picture messages (attach, receive, preview) | ImageDecoder (Android 9+) | Android 8.0 and 8.1 have no ImageDecoder: attaching or opening a picture would crash | `LegacyBitmaps` decodes with BitmapFactory below Android 9 with the same limits: size read first, at most 50 million pixels, scaled to the longest side, software bitmap, EXIF rotation applied. Found by the source scan. |

## Not verified (needs real Android 8 and 9 phones)

Fingerprint and PIN prompts, OEM skins (MIUI 10/11, One UI 1), dual SIM on Android 8/9, MMS on carrier networks,
Doze timing of scheduled texts, the "Change SMS app?" dialog on each OEM, TLS on old phones' system certificates.
Emulators cover start-up, default-SMS switching, an incoming text, New message and random taps only.
