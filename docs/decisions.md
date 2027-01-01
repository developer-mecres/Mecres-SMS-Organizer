# Decisions and build-time checks

The architecture is in the handoff document (Claude Doc "Mecres SMS Organizer: architecture and handoff").
This file records choices made while building, and the results of **CHECK AT BUILD** items.

| # | Decision | Why |
|---|---|---|
| D-001 | All domain logic lives in plain Kotlin (JVM) modules: `core:common`, `core:l10n`, `core:telemetry`, `core:config`, `sms:model`, `sms:parse`, `sms:otp`, `sms:scam`, `sms:finance`, `sms:reminders`, `sms:household`, `sms:backup`. Android modules hold platform code and UI only. `./gradlew -Pmecres.jvmOnly=true jvmTests` builds and tests the JVM modules without the Android SDK. | Most of the suite runs in seconds anywhere, including machines without the Android SDK. Android pieces of `sms/otp` (overlay service), `sms/send`, `sms/mms` go into `sms:telephony` or their own Android modules when built. |
| D-002 | Library versions in `gradle/libs.versions.toml` come from a current public Android reference project (AGP 9.3.2, Compose BOM 2025.09.01, Room 2.8.3, Hilt 2.59). **CHECK AT BUILD**: bump to the latest stable. | The machine that wrote this PR could not reach Google's Maven to look them up. |
| D-003 | `applicationId = com.mecres.smsorganizer`, registered on Play 2026-12-29. | Same package root as Mecres Battery Doctor. It can never change now. |
| D-004 | Chip categories: Personal, Transactions, Promotions, OTP, Services, Government (+ Unknown internally). Bills, bookings and deliveries are Services; Starred, Groups and Scam are flags, not categories. The classifier's labels map onto these. | One category per message keeps chips and the learn-once question simple. |
| D-005 | Extraction schema adds `limit_remaining` (card texts: "Avl Limit"). | Needed for "total remaining credit" in Finance Overview. |
| D-006 | Compact density keeps 48 dp minimum touch targets (mockup `--tap` is 44 px). | Android accessibility checks fail under 48 dp (handoff S6.2). |
| D-007 | Argon2id via BouncyCastle (`bcprov-jdk18on`) instead of lazysodium-android. **CHECK AT BUILD**: parameters (default 64 MiB, 3 passes) take about 1 s on a low-end phone. | Pure Java, same code on phone and in JVM tests. |
| D-008 | Translation folders follow the supplied files: `values-iw` (Hebrew), `values-in` (Indonesian), `values-fil`, `values-pt-rBR`, `values-b+zh+Hans/Hant`. `locales_config.xml` uses modern tags (`he`, `id`). | The translator's README: Android resolves the legacy codes most reliably. Handoff S5 said BCP-47 folders; `AppLanguagesTest` was updated to the supplied names. **CHECK AT BUILD** on API 29 to 36 devices. |
| D-009 | Library modules ask for text by the supplied key names (`str("perm_finish")`); the app resolves them from its resources (`ResourceStrings`). `res/raw/keep.xml` keeps strings from shrinking. `StringFilesTest.everyKeyUsedInCodeExists` checks every key exists. | The supplied translations are one res folder per app; library modules cannot see the app's `R`. |
| D-010 | Household join: the QR's pairing secret derives a join token; the Worker stores only SHA-256 of it and lets one partner join within 10 minutes. Phone A verifies phone B's HMAC end to end. Play Integrity verification on the Worker is **deny by default** until the Google service account is set (`PLAY_INTEGRITY_MODE`). | The Worker must not hold the pairing secret; an unconfigured Worker must not accept registrations. |
| D-011 | The golden corpus in `sms/parse/src/test/resources/corpus/` is **synthetic** (written for this scaffold, no real messages). The release gate only means something once scrubbed real samples replace it (handoff 13). | No real samples were available. |
| D-012 | Tests changed after the tests-first commit, each to match supplied material: Help and support copyright is "© 2026 Mecres" (supplied wording `© %1$s Mecres`); folder qualifiers (D-008); `StringFilesTest` now checks every module, not one file. | Supplied strings arrived after the tests were written. |
| D-013 | Kotlin 2.4.21 (the reference project used 2.3.0). | Gradle 9.7.1's `kotlin-dsl` already brings Kotlin 2.4. |
| D-014 | SMS app quiet hours: left out. | Not decided by Arif. |
| D-015 | 120 languages (30 Dec 2026), Resource Monitor's list and order. New folders: `en-rGB`, `pt-rPT`, `fr-rCA` for a country; `b+es+419` and `b+sr+Latn` for a region number or script; plain `values-sr` for Serbian Cyrillic (Android's default script for sr); 3-letter codes as they are (`ckb`, `kmr`, `kok`, `mai`, `ceb`, `nso`). Every language folder mirrors the English files, for Weblate. | Arif asked for the same as Resource Monitor. **CHECK ON A PHONE**: per-app language picker (Android 13+) lists all 120; a phone set to es-MX gets Latin American Spanish. |

## Open questions for Arif

- **Package ID** (D-003).
- **Support email address** for Contact support (handoff S8).
- **Licence**: the repository was created with GPL-3.0. GPL lets anyone who gets the app ask for the source and redistribute it. If Mecres wants to keep the code private, change the licence before the first release.
- **New message button**: three mockups to approve before it is built (handoff M1). The Messages screen deliberately has no button yet.
- **Theme names** "Midnight Plum" and "Lavender Day" are translated as names in the supplied files; keep or switch to English.

## CHECK AT BUILD results

None measured yet (no Android SDK on the machine that wrote this PR). Record each result here with the date.

## Picture messages (2026-12-24)

- Our own small message codec (`:sms:mms`); tests check it against Android's built-in parser. No third-party library.
- Photos from people who are not contacts and were never written to are shown only after a tap.
- No automatic download while roaming. A send that may have reached the server is never retried by itself.

## Stage 4: Reminders and Finance (2026-12-24)

- Facts are read only from business senders; money only from the banks listed in `Institutions` (check against real headers before release).
- Database schema version 1 was changed in place: nothing had opened it before.
- Budget, categories, UPI tagging, manual accounts and joint accounts are not shown yet.
- Known limits: transfers between own accounts count as both money in and out; two equal payments within 10 minutes without a reference count once; US flight texts carry no date.

## 2026-12-24

- Version 1 has no family sharing (joint account). It is built in a later version; the Settings row stays hidden.
- A device with USB debugging on, an emulator or a debug build is internal: its Sentry events use environment `internal` and its PostHog events carry `is_internal`.

## Version numbers (2026-12-29)

- versionCode is a plain build number that started at 10 (Arif), kept in `version.properties`; `./gradlew bumpVersion` adds two before each release build (one until 30 Dec 2026; Arif chose two so the legacy build for Android 8 and 9 can take the code just below, docs/legacy-android-8-9.md). versionName stays the build date. This replaces the date-based YYYYMMDDNN codes; no date-based build was released on Play.
