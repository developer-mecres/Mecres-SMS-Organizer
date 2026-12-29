# Requests checklist

Every change Arif asked for, one line each, so nothing is missed. Status words:
**Done** (complete and tested), **Partial** (says exactly what is and is not done), **Not done**,
**Needs a phone** (cannot be proved off a real device). An item is never marked Done on a partial version.

## Categories, Ignore, and suggesting a category (asked 29 Dec 2026)

Arif: add the categories missing compared with Monarch (not the India-specific extras yet); Bills and utilities;
"Housing (Rent/maintenance)"; Investment; Transport and fuel as one; Holiday/Vacation replacing Travel; Ignore on every
transaction so it never counts in debit, credit or spent; in feedback, an option to suggest more categories.

| # | Item | Status | What is done / what is left |
|---|---|---|---|
| C2-01 | New: Income, Housing (Rent/maintenance), Loans and EMI, Insurance, Education, Children, Gifts and donations, Taxes and bank fees, Cash and ATM, Personal care, Fitness, Pets, Business, Investment | Done | New ids 11 to 24; old ids unchanged, so saved choices, budgets and votes keep working. |
| C2-02 | Bills and utilities; Transport and fuel as one | Done | Both already existed with these names. |
| C2-03 | Holiday/Vacation replaces Travel | Done | Same id and key, new name in all 35 languages, beach icon. |
| C2-04 | No India-specific extras yet | Done | |
| C2-05 | Ignore on every transaction | Done | For that one transaction (not the whole sender); never counted in money in, money out, spending, budgets or totals; grey with a labelled icon; undo by choosing another category; in the Google backup; never shared. |
| C2-06 | Income only for money in | Done | Money in offers Income, Transfer, Ignore or Money in; money out offers the spending categories, Transfer and Ignore. |
| C2-07 | Names translated into all 35 languages | Done | Every category name, old and new (the old ones were English-only until now), natural wording. |
| C2-08 | Community server accepts the new spending categories | Done (code) | `backend/category-worker` CATEGORIES list and test; Income, Transfer and Ignore are never sent. **Arif:** redeploy the Worker; until then votes for new categories are refused by the server and nothing else changes. |
| C2-09 | Spend prompt after a payment text | Done | Its tiles now show every money-out choice; only the tiles scroll, so Not now stays on screen. |
| F-01 | Feedback: suggest a new category | Done | New topic "Suggest a new category" in Send feedback. |
| F-02 | "Suggest one" link in the category picker | Done | "Don't see your category? Suggest one" under the last category opens Send feedback with "Suggest a new category" chosen; Back returns to Finance. Fixed on the way: the new topic was sent to PostHog as "Other" and "Other" as no topic; each topic is now sent by its own English name (core feedback form, core/VERSION 2026-12-29). |

## Green credit, red debit, and a note on amounts (asked 29 Dec 2026)

Arif: green for credit and red for debit, and a tiny subtle grey note that actual amounts may vary; only these two ideas
from his screenshot.

| # | Item | Status | What is done / what is left |
|---|---|---|---|
| A-01 | Money in green, money out red | Done | Every transaction list (Recent Transactions, an account's screen, payments under a spending bar) and the period totals. Theme colours `ok` and `danger`, 4.5:1 or better on every row background, light and dark (tested). |
| A-02 | A cue besides colour | Done | The + and − signs stay; screen readers read them. |
| A-03 | Small grey note | Done | "Based on your SMS. Actual amounts may vary." on Recent Transactions, an account's screen and the overview. Not on Budget. English only. |
| A-04 | Fits popular sizes, largest font, RTL, light and dark | Done | `AmountToneRenderingTest` (4 sizes x 2 fonts x English/Arabic x light/dark). |
| A-05 | Nothing else from the screenshot | Done | |
| A-06 | Seen on a real phone | Needs a phone | |

## Tag a transaction as a Transfer (asked 29 Dec 2026)

Arif: let money in be tagged as a transfer too (moving money between own accounts, paying the credit card bill), so it
is not counted as credit or debit.

| # | Item | Status | What is done / what is left |
|---|---|---|---|
| T-01 | Money in can be tagged Transfer | Done | Tap or long-press it: "Transfer between my accounts" or "Money in". Money out already had Transfer among its categories. |
| T-02 | Transfers are not counted as credit or debit | Done | Left out of money in, money out and the period totals; never spending or budgets (card purchases still are). |
| T-03 | Undo | Done | "Money in" (for credits) or any other category (for debits). |
| T-04 | Looks different | Done | Grey amount with a ⇄ icon labelled "Transfer" for screen readers, no green, red or sign. |
| T-05 | Remembered like other category choices | Changed (29 Dec, see T-08) | Was: by sender. Now Transfer (and Income, Ignore) is for that one payment; in the Google backup. |
| T-06 | Not shared with the community | Done | Only money out with a spending category is ever shared. |
| T-07 | Suggest pairs (same amount out of one account and into another within 3 days; card bill paid) | Done | Recent Transactions shows a question card with "Mark as Transfer" and "No"; never applied by itself. Pairs: same amount and currency, two different accounts of the user's, up to 3 days apart either way, nearest first, each payment in one pair at most. Card bill: the money goes into a card account, or the bank payment names a card bill (credit card, CC bill, card payment, CRED), or money comes into a card with no shop named. Card "payment received" texts (HDFC, ICICI, SBI wording) are now read as money into the card. "No" is remembered and never asked again. |
| T-08 | A sender's earlier Transfer only suggests it next time | Done | One person can send both transfers and real income. The sender's later payments get one question card ("Transfers from this sender?" or "Income from this sender?"); old sender-wide Transfer choices now only suggest too. Choosing another category for that sender ends the suggestion. |
| T-09 | Transfer on money-out rows | Done | Was already in the money-out picker (paying a card bill, moving money to another account); now tested on screen. |

## Google backup of the user's own choices (asked 29 Dec 2026)

Arif: "Add it, with code": Android's own (Google) backup on by default for what the user typed or chose, in PR 10,
including the community contributor code. Details: [docs/auto-backup.md](docs/auto-backup.md).

| # | Item | Status | What is done / what is left |
|---|---|---|---|
| G-01 | A separate record outside the encrypted database | Done | `UserData` / `UserDataCodec` (JSON, versioned). Written only while Android backs up, then deleted; after a restore it is read back and deleted. Never held as a lasting plain copy. |
| G-02 | What is in it | Done | Settings (theme, density, default filter, voice speed, OTP auto-delete, lock screen, app and Finance lock, ask-for-category, show balance), sort orders, sender categories, shop category choices, budgets, reminders (with Paid/Done), stars and reactions (as one-way message keys). |
| G-03 | What is left out | Done | Database, its key, messages, transactions, balances read from texts, joint-account pairing (pair again), Drive backup state, telemetry consent, onboarding, SIM choice (ids differ per phone), the sharing switch (a consent, asked again). |
| G-04 | Manual balances, retirement entries, UPI tags | Not done | The app has no screen to enter them yet, so there is nothing to back up. Add to `UserData` when those screens are built. |
| G-05 | Community contributor code | Done (rule only) | PR 12 keeps it in `community_id.xml`; the backup rules include that file. Nothing else of PR 12 changes. Two phones with one code count as one contributor. |
| G-06 | Backup rules | Done | Android 12+: `data_extraction_rules.xml` (cloud only with screen-lock encryption; device transfer). Android 10 and 11: `backup_rules.xml` with `requireFlags="clientSideEncryption"`. |
| G-07 | On by default, with a switch | Done | Settings > Backup, "Back up my choices with Google". Off: the next backup holds nothing. |
| G-08 | Restore: read the record back, then re-read the texts | Done | Settings before the app starts its screens; data and marks next, then a full re-scan. Marks for texts not back yet wait up to 30 days. Local choices win; importing twice adds nothing. |
| G-09 | Size well under 25 MB | Done | Measured in tests: typical user a few KiB, heavy user (2,000 senders, 5,000 shops, 10,000 reminders, 20,000 stars) under 5 MB; the app refuses records over 8 MB. |
| G-10 | Privacy text and COMPLIANCE.md | Partial | Welcome card reworded in all 35 languages (Arif: "Reword the card"). docs/auto-backup.md written. **Not done:** COMPLIANCE.md row (file is in PR 12; text in docs/auto-backup.md); privacy policy section 4 (lawyer). |
| G-11 | Tests first | Done | `UserDataBackupTest.kt`, `AutoBackupTest.kt`. |
| G-12 | Real backup and restore to a new phone | Needs a phone | `adb shell bmgr` steps in docs/auto-backup.md. |

## Keep app data when uninstalling (asked 29 Dec 2026)

Arif: let users keep the app's data when they uninstall. Same PR as the sort menu (Arif: "do it in PR 10").
Background and Android source checks: [docs/keep-app-data.md](docs/keep-app-data.md).

| # | Item | Status | What is done / what is left |
|---|---|---|---|
| K-01 | Uninstall offers "Keep app data" | Done | `android:hasFragileUserData="true"` (Android 10+, our minSdk 29). Android's own cloud backup and device transfer stay off. |
| K-02 | The encrypted database opens after a kept-data reinstall | Done (checked in Android's source) + Needs a phone | With kept data Android keeps the app's user id and does not clear its Keystore, so the wrapping key, `db.key` and `sms.db` all come back. The key is never stored in plain text. Exception: Android 11 to 14 clear the Keystore if the app stays installed for another user or a work profile; then K-04 applies. |
| K-03 | Schema changes on reinstall | Done | Room migrations run as on any update (destructive migration stays forbidden). Android refuses to install an older version over kept data. A missing migration or schema mismatch no longer shows a useless Try again: it shows the recovery choices. |
| K-04 | Unreadable data: restore from backup or start fresh | Done | Recovery screen now offers "Start fresh and restore a backup" (wipes only the unreadable app database, then opens the backup screen) next to "Rebuild from messages". Text messages are never touched. |
| K-05 | Permissions after reinstall | Done | Android takes back the SMS role and permissions at uninstall; a reinstall with kept data now goes to the permissions step instead of an app that cannot read texts. |
| K-06 | Community contributor code | Not in this branch | The contributor secret is in PR 12 (SharedPreferences). Kept data keeps it, so a reinstall stays linked to the old contributions and "What I've shared" / delete still work. No code change needed; noted in docs/keep-app-data.md. |
| K-07 | A line in Settings that uninstall offers "Keep app data" | Done | Settings > Backup, English only (`values/strings_keep_data.xml`), listed in docs/translations-todo.md. |
| K-08 | Tests first | Done | `KeepDataOnUninstallTest.kt` (manifest, start step, reinstall launch, recovery screen, notice), `KeptDataTest.kt` (key plan, open failures, kept file reopens). |
| K-09 | Real uninstall with Keep app data, then reinstall | Needs a phone | Steps in docs/keep-app-data.md. CI cannot uninstall an app. |

## Sort transactions from the three-dot menu (asked 29 Dec 2026)

Arif: four sort choices in the top-right three dots of every view that lists transactions: amount low to high,
amount high to low, date newest first, date oldest first.

| # | Item | Status | What is done / what is left |
|---|---|---|---|
| S-01 | Four orders (amount low to high, high to low; date newest, oldest) | Done | `TxnSort` in `sms:finance`. Amount = size of the amount, money in and out together. Each currency is its own block (phone's or account's currency first, then by code), because amounts in different currencies cannot be compared. Ties: newest first, then the later-recorded id. |
| S-02 | In the top-right three dots of every view that lists transactions | Done | Finance > Recent Transactions, an account's own screen, and the payments under a spending bar on the overview. The budget view lists no transactions, so its menu has only Settings. There is no transaction search yet, so nothing to add there. Right to left (Arabic, Urdu, Persian, Hebrew): the dots sit top left, as Android mirrors them. |
| S-03 | Default stays date newest first; the active choice is ticked | Done | Check mark and "selected" for screen readers. |
| S-04 | The choice is remembered per view across restarts | Done | `TxnSortStore`, its own preferences file. Every account shares the account-screen choice. |
| S-05 | Settings still reachable | Done | The Finance three dots now open a menu; Settings is its last line (it used to open Settings directly). |
| S-06 | Strings through resources, English only | Done | 5 new keys in `values/strings_txn_sort.xml`, listed in docs/translations-todo.md. Not translated (translator's job). |
| S-07 | Tests first: sort edge cases, menu on every view, persistence, screen sizes, RTL | Done | `TxnSortTest` (15), `TxnSortStoreTest`, `TxnSortMenuTest`, `TxnSortRenderingTest` (5 sizes x 2 font sizes x English and Arabic). |
| S-08 | Analytics event when a sort is picked | Not done | The event list is in shared `core/telemetry` (kept in step with Security Advisor by hand); not changed without Arif's say. |
| S-09 | Seen on a real phone | Needs a phone | |

## Offline resilience review (asked 21 Dec 2026)

Findings and details: [docs/review-2026-12-21-offline.md](docs/review-2026-12-21-offline.md).
Starting point: none of the app's networked features (joint-account sync, Drive backup, Gemma download, PostHog)
had any network code yet, so there was nothing to make resilient. This review built the network clients
offline-first, test-first, as plain Kotlin modules. The Android workers that will call them are not built.

| # | Item | Status | What is done / what is left |
|---|---|---|---|
| O-01 | No network | Partial | Every network client in this PR turns "no network" into a retry later, keeps local state and never throws (`core:net`, household client, Drive uploader). Left: the WorkManager workers that run them. |
| O-02 | Flaky network | Partial | Connection lost before or after the server got the request, mid-body drops, 503s: retried with no loss and no duplicates (sync, backup). Left: workers. |
| O-03 | Airplane mode | Partial + Needs a phone | DNS failure and refused connections tested as "offline"; no in-process retry spinning. Left: workers; a real airplane-mode toggle. |
| O-04 | Captive portals | Partial + Needs a phone | Redirects never followed (signed headers never reach a portal); HTML or non-JSON 200, 511 and TLS interception are "portal, retry later", never data. Left: workers; a real hotel/airport Wi-Fi. |
| O-05 | Timeouts, retries with backoff | Partial | Connect 15 s, read/write 30 s, whole call 120 s; exponential backoff with jitter, Retry-After respected; short in-run retries, long waits left to WorkManager. Left: worker backoff settings applied in real workers. |
| O-06 | Queued work survives app kill and reboot (WorkManager), incl. joint-sync polling | Partial + Needs a phone | Sync state (cursor, outbox, acknowledgements) is on disk and atomic; a kill at every step of a pull or push loses and duplicates nothing (tested). Worker settings defined (`HouseholdWorkSpec`). **Not done:** `HouseholdPullWorker` / `HouseholdPushWorker` (need the pairing key storage, not built yet). Reboot: phone. |
| O-07 | Google Drive backup interrupted mid-way | Partial | Resumable upload resumes after kill, lost connection, expired token, expired session; result checked by MD5; old backups deleted only after the new one is confirmed; half-written archives never uploaded. **Not done:** `BackupWorker`, Google sign-in, the data export. |
| O-08 | Gemma model download interrupted and resumed | Partial | Rules for every Play Asset Delivery state (wait, retry, ask the user, give up) and a size + SHA-256 check before the model is used. **Not done:** the Play Asset Delivery adapter, `ModelDownloadWorker`; the model file itself does not exist yet. |
| O-09 | Sentry and PostHog buffering offline without losing or leaking data | Done in code + Needs a phone | Sentry: offline events scrubbed before they are stored, kept in a fixed, bounded folder outside device backup, deleted when sharing is switched off. PostHog (wired on main on 22 Dec): its offline queue moved to a fixed folder outside device backup, at most 1000 events; on opt-out it is stopped, closed and the queue deleted. Needs a phone: a crash and an event captured offline arriving after reconnect, and never after opt-out. |
| O-10 | On-device models (MiniLM, Gemini Nano, regex fallback) with no network | Partial | Whole pipeline runs with no network; a model that fails, runs out of memory or hangs falls back within a time budget instead of losing or stalling the message. **Not done:** the real MiniLM and Gemini Nano runtimes (only test fakes exist). |
| O-11 | No UI hangs, ANRs or crashes when offline | Partial + Needs a phone | No network call on the main thread anywhere (checked; clients run on the IO pool, tested). Left: offline screens are not built; ANR check on a phone. |
| O-12 | Data integrity on resume | Done (sync, backup upload) | Kill at every step, repeats, damaged state file, tampered items: tested. Applies to the parts that exist. |
| O-13 | Rendering on popular screen sizes (offline states) | Not done | No offline banner, retry or "waiting for Wi-Fi" screen exists yet to render. |
| O-14 | Thread safety, security, efficiency of the new code | Done | One sync at a time (tested with 8 parallel runs); server ignores repeated item ids; clock-skew fix does not widen the 5-minute window; network work off the main thread; resumes avoid re-sending finished chunks. |
| O-15 | Findings in the review doc, CI green, pull request | See PR | Review doc added; PR #5 opened on top of PR #4. |
| O-16 | Port Security Advisor's offline core changes (one repo per app, core kept in step) | Done | `core/VERSION` 2026-12-21. Came over: `AppScope` (core/common, with its tests); Worker timeouts 10/15/15/20 s, host allowlist on every hop, certificate pinning with a backup pin, no redirects even to the same host (core/net; SMS keeps its own module name and adds a longer upload profile for Drive); SDK start/stop on one background thread so switching sharing off cannot freeze the screen offline, purge that never throws (core/telemetry + `TelemetryInit`). Not needed here: the 2 Security strings (only Security's app code uses them). Not identical by design: SMS's core/net and core/telemetry were already different code from Security's core/network and core/telemetry; the behaviour was ported, not the files. |
| O-17 | Bring the offline work into main (PR #5 was merged into the launch-crash branch after that branch was already in main) | Done (PR #6) + PR #7 | PR #6 brought the offline work into main on 22 Dec. PR #7 now carries only what came after: PostHog's offline queue gets Sentry's rules (own folder outside device backup, at most 1000 events, deleted on opt-out). |

## Category change reaches the whole vendor (asked 29 Dec 2026)

Arif: after changing one payment's category, every other payment from the same vendor should change too, at once.
Cause: the choice was saved under the exact text the bank wrote, so "Amazon Pa", "AMAZON", "SWIGGY*ORDER 12345",
a city or legal suffix, a name cut short, or the UPI ID instead of the name each counted as a different vendor.

| # | Item | Status | What is done / what is left |
|---|---|---|---|
| V-01 | One change recategorises every past and future payment to that vendor, instantly | Done in code + Needs a phone | `VendorKey` gives one key per vendor (brands, order numbers, cities, legal suffixes, cut-off names, UPI ID beside the name). The choice is one row in the merchant table that Finance already observes, so the list, Overview bars and Budget refresh without a restart. Needs a phone: Arif's own texts. |
| V-02 | Other vendors untouched; payments naming nobody changed one at a time | Done | Short names never stretched ("Uber" is not "Uber Eats"; "John Doe" is not "John Smith"). Tested. |
| V-03 | Undo, and changing again | Done in code | Snackbar "All payments to X are now in Y" with Undo; an old Undo never wipes a newer choice. Strings are English until translated. |
| V-04 | Choices made by earlier versions keep working | Done | Old keys are read the new way; the newest choice wins. |
| V-05 | Thread safety, security, efficiency | Done in code | Change and undo each run in one database transaction; no payment rows are rewritten, so a text parsed at the same moment cannot race it; 50,000 payments sorted in under a second on a laptop, off the main thread; hostile names are cut and cleaned. |
| V-06 | "Only this payment" option | Not done | Not asked for; the code keeps a per-payment choice above the vendor's if one is ever offered. |

## Earlier requests

The 19 December review and its open items are in [docs/review-2026-12-19.md](docs/review-2026-12-19.md).
Still open with Arif from before: package name, licence, New message button design, support email.
