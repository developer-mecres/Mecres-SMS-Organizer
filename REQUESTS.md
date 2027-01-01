# Requests checklist

Every change Arif asked for, one line each, so nothing is missed. Status words:
**Done** (complete and tested), **Partial** (says exactly what is and is not done), **Not done**,
**Needs a phone** (cannot be proved off a real device). An item is never marked Done on a partial version.

## 120 languages and Weblate (asked 30 Dec 2026 10:51 UTC; merge into PR 12 asked 10:52 UTC)

Same as Mecres Resource Monitor. Branch feat/translations-120-weblate off PR 12's branch. How it works: `WEBLATE.md`,
`docs/TRANSLATING.md`, `docs/translations-todo.md`.

| # | Item | Status | What is done / what is left |
|---|---|---|---|
| T-01 | 120 languages, same list as Resource Monitor (Arif) | Done | Its 120, same order: the 35 kept, 85 added. `AppLanguages`, `locales_config.xml`, `localeFilters` and `scripts/i18n/languages.json` agree (tested). RTL: Arabic, Hebrew, Persian, Urdu, Pashto, Sindhi, Central Kurdish, Uyghur. |
| T-02 | Every string translated, natural everyday wording, not literal (Arif) | Done + needs native review | 752 strings in all 119 languages, plus the 96 that were still English in the 34 older languages. Placeholders, line breaks and plural forms checked for each. Legal tab stays English (lawyer first). Older translations unchanged. Machine-made: native review list in `docs/translations-todo.md`. |
| T-03 | Ready for Weblate community contributions with review (Arif) | Done in repo; Weblate steps are Arif's | Each language mirrors the English files; `WEBLATE.md` gives the component, discovery add-on, review mode and bulk "Needs editing" step. No Weblate account was made. |
| T-04 | Layouts stay right in the new languages, RTL included | Done (CI) + Needs a phone | `RenderingMatrixTest` renders the 6 main screens in all 120 languages on a small phone (360x640): 152 of 152 configurations pass on every screen (buttons on screen, no text cut). `AllLanguagesResolveTest`: each language loads its own folder, and the 8 RTL languages lay out right to left. Only these 6 screens are checked this way; the rest of the app has not been looked at in every language. |
| T-05 | All tests | Done (CI) | PR 14 at 1cc2d6d: JVM tests, Android tests, build, lint (0 errors) and 4 emulators green. New `TranslationFilesTest` and `AllLanguagesResolveTest`; `PlaceholderConsistencyTest` checks every file; counts updated. New lint warnings are all harmless: `many`/`two` plural forms that lint's older table doesn't know (kept, CLDR has them), and two false "typos" (Turkish "rakam rakam", Norwegian "internett"). |
| T-06 | Merge into PR 12 once done (Arif) | Done | PR 14 merged into feat/message-category-community. Not on main. |
| T-07 | Real-phone checks | Needs a phone | Android 13+ language picker shows 120; es-MX phone gets Latin American Spanish; Serbian Cyrillic/Latin; fonts for Ethiopic, Myanmar, Khmer, Lao, Sinhala, Odia on Android 8 and 9. |

## Legacy build for Android 8 and 9 (asked 30 Dec 2026 05:41 and 05:47 UTC)

Plan and every difference: `docs/legacy-android-8-9.md`. Branch feat/legacy-android-8-9, draft PR 13. Not merged.

| # | Item | Status | What is done / what is left |
|---|---|---|---|
| LG-01 | Separate legacy version, modern code least impacted (Arif) | Done | `legacy` flavor (minSdk 26) beside `modern` (unchanged, default). Three shared files get an Android-version check whose Android 10+ branch is the old code. Every existing test runs unchanged in the modern test task. |
| LG-02 | Android 8 and 9 both (Arif) | Done in code + Needs a phone | Robolectric at SDK 26, 27 and 28; emulator smoke tests on Android 8.0, 8.1 and 9 (and 10 for the modern build). |
| LG-03 | Do it carefully: plan first (Arif) | Done | Plan with 21 items in the doc and in the PR description, before the code. |
| LG-04 | Default SMS app without RoleManager | Done in code + Needs a phone | Telephony default-SMS package check and the system's "Change SMS app?" dialog below Android 10. |
| LG-05 | Picture messages on Android 8.0 and 8.1 (no ImageDecoder) | Done in code + Needs a phone | BitmapFactory with the same limits; found by the API scan. |
| LG-06 | Guards that keep it working | Done | Legacy lint across all modules, a scan for API 27+ classes, emulator job in CI. |
| LG-07 | Play release of both builds: build numbers step by 2 (Arif, 30 Dec) | Done | bumpVersion adds 2; legacy takes modern minus 1, so no code is ever shared or reused (tested over 1,000 releases). Play's handling of two bundles in one release not verified. |
| LG-09 | "Follow phone" stays light on Android 8 and 9 (Arif, 30 Dec) | Done | No change; documented (L-14). |
| LG-08 | Opus plans, Sonnet codes, Haiku runs tests (Arif) | Not possible here | Model choice per step can't be set from this chat; all of it ran on Opus. |

## Scheduled send (asked 30 Dec 2026 05:21 UTC; design picks approved 05:34 UTC)

Mockup: "Scheduled send: clickable mockup" (claude.ai). Logic in `sms/schedule` (JVM, tested); Android side in
`app/sms/.../schedule`. Not merged. CI on 30 Dec 2026 (4e78b7d): JVM tests, Android tests, build and lint pass.
Screen tests (ScheduleUiTest) cover the clock, hold Send, the chosen time, the bubble and the list. No Robolectric
tests yet for the alarm, restart, notification and sending parts; those are on the real-phone list (S-16).

| # | Item | Status | What is done / what is left |
|---|---|---|---|
| S-01 | Start from the composer: clock button, hold Send, chosen time above the box | Done in code + Needs a phone | Clock next to Send in a conversation and in New message; holding Send opens the same sheet (TalkBack: long-press action). With a time chosen, a chip shows it (tap to change, cross to cancel) and Send becomes a clock. The photo preview says when it goes. |
| S-02 | Quick picks and a custom date and time | Done | Later today 6 PM, Tonight 9 PM (each only when an hour or more away), Tomorrow 9 AM and 6 PM, Next Monday 9 AM; calendar from today to a year ahead, then the time. 2 minutes ahead at least. Daylight saving gaps move forward. Tested. |
| S-03 | SIM choice on dual-SIM phones | Done in code + Needs a phone | The composer's SIM question, as for Send; the SIM is saved with the text. If it is not in the phone at the time: notice with "Send from SIM n" (when there is exactly one other), else Change SIM in the app. |
| S-04 | Several people go one by one as individual texts (Arif) | Done in code + Needs a phone | One scheduled text per person, sent separately into the group's conversation, as Send does today; one can fail while the others go. |
| S-05 | Picture messages stay, marked Beta (Arif) | Done in code + Needs a phone | A photo can be scheduled; the bubble and list say "Picture message (Beta)". Voice and video notes cannot be scheduled (only text and photo). |
| S-06 | Scheduled text in the conversation, with Send now, Edit, Change time, Change SIM, Delete | Done in code + Needs a phone | Dashed bubble under the newest message with time, SIM and state; a text being sent cannot be changed (tested). |
| S-07 | List of all scheduled messages | Done in code + Needs a phone | Card at the top of Messages, row in Settings, and every notice opens it. Those that need the user first. |
| S-08 | Exact timing: ask for "Alarms and reminders", fall back if refused (pick 1) | Done in code + Needs a phone | Asked once, the first time someone schedules; refused means an inexact alarm, and the app says texts may go a few minutes late. Row in Settings. `docs/play-sms-declaration.md` updated. |
| S-09 | Late after the phone was off: under 1 hour sends, else asks (pick 2) | Done | Setting with three choices (default, Always send, Always ask). Notice with Send now / Don't send. Tested. |
| S-10 | No signal at the time | Done in code + Needs a phone | Waits for service, looks again every 5 minutes, for up to 2 hours; then Not sent with Retry. Service state needs the Phone permission; without it the send is tried and the phone's own retries apply. |
| S-11 | Restart, Doze, clock change | Done in code + Needs a phone | One alarm sends everything due (Doze allows about one per 9 minutes); set again after restart, clock or time-zone change, app update, permission change. A text due before the first unlock goes right after it. A send cut off by the app stopping is checked against the Sent box: never sent twice (tested). |
| S-12 | Repeating texts (pick 3) | Not in v1 | Arif's decision. |
| S-13 | Groups filter (pick 4) | Kept | No change needed. |
| S-14 | Strings in all 35 languages, natural wording | Done | 76 strings, placeholders checked against English. Native review advised. |
| S-15 | Sentry and PostHog | Done in code | Every caught failure is reported. Three events: scheduled_message_created / _sent / _not_sent, with how the time was picked, one or several people, on time or late, and the reason; never the time, text or numbers (tested). |
| S-16 | Real-phone checks | Needs a phone | Exact alarm on Android 12-16, inexact fallback, restart with a PIN, airplane mode at the time, SIM removed, Xiaomi Autostart off, 3 people with one bad number, photo on Jio/Airtel. |

## Merge PRs 10 and 11 into PR 12, review, deploy prep (asked 29 Dec 2026 21:45 UTC)

| # | Item | Status | What is done / what is left |
|---|---|---|---|
| M-01 | Merge PR 10 into PR 11, test, fix | Done | 6 conflicts. Ignore, Transfer and Income stay per payment; spending choices cover the vendor under every spelling; every write goes through one transaction with Undo. CI green on PR 11. |
| M-02 | Merge both into PR 12, test, fix | Done | 6 more conflicts. Fixed on the way: the handshake mark missed vendor-wide choices; dispute tiles could offer Income for money out. |
| M-03 | In-depth review against CLAUDE.md | Done in code + Needs a phone | Fixed: Undo of a spending choice now takes back its queued vote; rent and insurance get their own categories; five silent catches now reach Sentry; Worker errors reach Sentry. Not checked here: screens on a real phone (no Android SDK in the cloud; CI runs the screen tests). |
| M-04 | Worker findings from the first deploy | Done (code) | Windows test path fixed; Sentry added (needs `SENTRY_DSN`); 4-hour browser cache noted, not changed; hashed shop questions assessed as low risk (docs/COMPLIANCE.md). |
| M-05 | Translate the 13 transfer-suggestion strings | Done | All 34 languages, natural wording; native review advised. |
| M-06 | Deploy from the laptop, then end-to-end tests | Not done (Arif's tap) | `DEPLOY.md`: second deploy, `scripts/live-check.js` (9 live checks, cleans up), emulator steps. |
| M-07 | PR 10 leftovers | Not done | Matching a card bill against its due-date reminder; US "payment received" card texts. |

## Change a message's category, community sharing and privacy compliance (asked 29 Dec 2026, on a call)

Branch `feat/message-category-community`. Not merged, Worker not deployed: both wait for Arif.

| # | Item | Status | What is done / what is left |
|---|---|---|---|
| C-01 | Change a message's category X to Y | Done in code + Needs a phone | Picker with all six categories, current one ticked, "All messages from this sender" option. The message moves at once; same format from the same sender follows (learned on the phone). Undo on a snackbar takes back the change and the queued report. App UI not compiled here (no Android SDK in the cloud). |
| C-02 | Entry points: three-dot menu, long press, visible label | Done in code + Needs a phone | Long press on a list row (replaces the old sender-only dialog, whose choice is now the "All messages from this sender" tick), long press on a received bubble, "Change category" in the conversation's three-dot menu, tappable category label under the conversation title. |
| C-03 | Send the correction to the Cloudflare Worker and store it | Done (Worker tests pass) | `POST /v1/contributions` (was `/v1/message-categories` until 30 Dec 2026): masked template + sender id + old/new category + country/language/app version. Strict validation, size and rate limits, stored by template hash with a salted network hash. Never raw text. Not deployed. |
| C-04 | Never send the SMS, only its template | Done | Allow-list masker on the phone (`TemplateMasker`); server re-checks. 1,354 library bank texts: 0 leaks, 86% give a usable format. People, contacts and person-to-person payments are never sent. |
| C-05 | Everyone pulls community formats about once a day and applies them | Done in code + Needs a phone | Daily WorkManager job + on launch if due; whole signed list (ECDSA), size-capped, older lists ignored, works offline from the last verified list. A format is published after 5 different networks agree (3 for shop names) and only by majority. **Needs Arif:** signing key (see C-12). |
| C-06 | Only contributors get community updates | Done | One switch gates both sending and downloading; off clears the list in use. |
| C-07 | Two kinds of contribution: transaction category and message category | Done | Spending votes now go through the same record; a UPI id is sent only when it is clearly a business id; payments to people send nothing. |
| C-08 | Setting "Contribute to community" with plain wording | Done in code | Own Settings section; text says only formats or shop names go, never messages, names, numbers, amounts or account details. New English strings only. |
| C-09 | "What I've shared": exactly what left the phone | Done in code + Needs a phone | Every payload as sent or waiting, with status and time; Export to a JSON file (record, consent history, server copy). |
| C-10 | Privacy policy with worked examples | Partial | Worker `/privacy` and in-app Legal draft (section 9) updated with made-up before/after examples. **Left:** lawyer review; the website page `mecres.com/privacy-sms-organizer` is in another repo, not changed. |
| C-11 | EU/UK onboarding screens explaining community sharing | Done in code + Needs a phone | Three screens (why, example, transparency) for everyone; where a yes is needed the last screen has "Share" and "Not now" equal, nothing pre-chosen; elsewhere "Continue" and "Turn off" equal. |
| C-12 | Compliance: consent records, withdraw, delete, export, per-country rules | Partial | Built: consent log (time, policy version, region, law, where), withdraw any time, `/v1/mine` + `/v1/forget` with a device secret, 1-year retention, ask-first regions. Written: `docs/COMPLIANCE.md` (16 laws, what's open), `docs/play-sms-declaration.md`. **Left for a lawyer/Arif:** India default (DPDP), legal basis per country, representatives, registrations, DPA/transfers, final policy text. |
| C-14 | New app before new Worker must lose nothing (Arif, 29 Dec 19:54 UTC) | Done | A 404 from the server is now retried with backoff instead of marking the report refused. Tested. |
| C-15 | Worker schema update safe when requests arrive together (Arif, 29 Dec 19:54 UTC) | Done | Runs in one transaction holding the write lock; every step can run twice; a half-done update is finished; a failure changes nothing. Tested with 6 processes starting at once on one database. Deploy order in the Worker README. |
| C-16 | Handshake mark on categories (Arif, 29 Dec 19:58 + 20:01 UTC) | Done in code + Needs a phone | Grey handshake: the category came from the community. Teal handshake with an up arrow (#0F6E56 light, #5DCAA5 dark): the user chose it and shared it. No mark: the user's own choice not shared, or the app's rules. On the message category label and the spending category tag; read aloud as "From the community. Tap to change." / "You shared this with the community." Rendering test: light/dark, 4 sizes, largest font, Arabic. Confirming a community suggestion with the same category sends nothing, so it shows no mark, not teal. |
| C-17 | Same mark on What I've shared (Arif, 29 Dec 20:02 UTC) | Done in code + Needs a phone | Teal mark on every item that went or is waiting, a legend at the top, and on the Settings row. A refused item has none. In the same rendering test. |
| C-18 | Community voting, no admin approval (Arif, 29 Dec 20:22 + 20:26 UTC) | Done in code + Needs a phone | Worker: open question under 3 votes (no answer shown), confirmed at 3 who agree, dispute with counts, settled at a lead of 10, reopened when 3+ votes in 90 days disagree with the older ones; one vote per network and per phone; shops in the question list only as a hash. App: asks in a conversation when its newest message's format is open or disputed (never OTP, personal, contacts, or after your own choice), and after a payment when the shop is disputed; at most 3 a day, never the same twice. A yes to a suggested category is a vote. Your own choice always wins on your phone. A default now needs 3 networks (formats needed 5). |
| C-19 | Send and fetch once a day at a random time (Arif, 29 Dec 20:34 UTC) | Done in code + Needs a phone | One daily run per phone at a time of day it picked at random: sends the queue, then downloads updates; network and battery-not-low required; retries later the same day on failure. Nothing sent instantly; a changed choice replaces the queued one; Undo works until it goes; switching off or deleting clears the queue. Note on What I've shared and the Community row: "Contributions are sent, and community updates downloaded, once every 24 hours." The manual "Refresh now" button stays (your tap only); the app no longer fetches on open. |
| C-20 | What a GDPR delete removes; auto-delete (Arif, 29 Dec 20:58 UTC) | Done in code + Lawyer | Delete was already immediate and permanent (no soft delete). Added: a scheduled purge of anything older than a year (daily Cloudflare cron, daily timer on Node) instead of only on the first write of a day; analytics gets a new random id on delete; the delete screen says joint-account sync is separate. Written down in docs/COMPLIANCE.md (Deletion). Lawyer: keep or clear the on-phone consent history. |
| C-21 | Backend easy to move to Azure or Oracle with its data (Arif, 29 Dec 20:58 UTC) | Done for the community service | Core already had no Cloudflare code; a test now enforces it. Node host + Dockerfile, export/import with the salt, MIGRATION.md (Azure, Oracle, what a Postgres adapter needs). Not rewritten in TypeScript or Hono: it would change nothing about portability. Joint-sync service assessed, not changed. |
| C-22 | Keep anonymous counts on delete; delete a backup file (Arif, 29 Dec 21:05 UTC) | Done in code + Lawyer | On delete, a vote on a format or shop that 3+ networks reported becomes a plain count (no device, network, time, country, language); rarer ones are deleted. Counts only fill in a starting category once nobody votes on the item, so delete-and-share-again cannot stack votes. Backup screen: "Delete a backup file" picks the file (Drive or elsewhere), checks it is this app's backup, asks, deletes. Note: the app's backup today is a file you save where you choose; automatic Drive backup is not wired yet. |
| C-23 | Count phones, not networks; fair to carrier users (Arif, 29 Dec 21:12 + 21:13 UTC) | Done in code | One vote per phone; at most 2 phones per fixed network (IPv4 /24, IPv6 /64) count per item; on mobile carriers' shared addresses (Jio, Airtel, Vi by network number, list changeable) no cap, but a code counts after 7 days. Per-address limits raised to 60 writes and 120 downloads a minute; each phone has its own 100 a day. Database change keeps the old Worker working after a rollback. Carrier network numbers to check before deploy. |
| C-24 | A limit per phone, not per network (Arif, 30 Dec 04:24 UTC), then 1,000 a day per network and all of a phone's votes in one request (05:02 UTC), backward compatibility not needed yet (05:04 UTC) | Done in code + Needs deploy | One endpoint, `POST /v1/contributions` (payload `v: 1`): votes and format reports together, up to 50 items and 64 KiB, each item checked on its own and refused items named by place. Limits a UTC day: per phone one request per sync window plus 2 retries (8 at 4 hours), per network address 1,000; checked and counted in the same step as storing, so requests at the same moment cannot pass it, and a refused request stores and uses up nothing. The per-address minute limits (60 writes, 120 reads) and the 100-a-day rule for old app versions are removed with the old endpoints (`/v1/votes`, `/v1/message-categories` now 404). The ceiling for everyone together (1,000 a minute) stays. Parsing a full batch takes under 3 ms in the tests (free plan 10 ms; Cloudflare's page could not be opened to confirm). |
| C-25 | Sync every 4 hours, set by the Worker; per-phone limit 8 a day (Arif, 30 Dec 05:14 + 05:16 UTC) | Done in code + Needs deploy | `SYNC_INTERVAL_HOURS = "4"` in wrangler.toml; the signed /v1/formats list carries `syncIntervalHours`; the app follows it within 1 to 24 hours, keeps its random time within each window, and reschedules when it changes, so 24 hours later is a Worker-only change. The per-phone limit follows it on both sides (24 / hours rounded up + 2: 8 at 4 h, 3 at 24 h). Settings note in all 35 languages; privacy page and legal draft (English) updated. |
| C-13 | Signing key for community lists | Not done (Arif's step) | `node backend/category-worker/scripts/make-signing-key.js`, then `wrangler secret put SIGNING_KEY` and `mecresSmsCommunityPublicKey` in Gradle properties. Without it the app ignores community updates and the Worker refuses to serve formats. |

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

## Picture messages in beta, group messages one by one (asked 30 Dec 2026)

Arif: keep MMS sending, mark it Beta and say it may not work with some carriers; send group messages to each person one by one.
Before this change a group text went as one group MMS, and went to each person only after MMS had failed on that SIM
(or the carrier's settings switched MMS off); a photo, voice or video to a group always went as one group MMS.

| # | Item | Status | What is done / what is left |
|---|---|---|---|
| M-01 | Beta label where media is attached | Done in code + Needs a phone | The paperclip sheet shows a "Beta" badge and "Photo, voice and video messages (MMS) are in beta and may not work with some carriers." above Camera and Gallery. |
| M-02 | Beta note while a photo, voice or video is attached | Done in code | The composer note (and the photo preview) shows the beta line; if MMS has been failing on this phone the stronger "aren't working with this carrier" line shows instead. |
| M-03 | Group texts go to each person | Done in code + Needs a phone | Always, not only after MMS failed; each text is kept in the group's conversation. A group conversation shows "Group messages go to each person as a separate text." |
| M-04 | Group photo, voice or video goes to each person | Done in code + Needs a phone | One picture message per person (still beta), all in the group's conversation; nothing is sent if any address can't be messaged. |
| M-05 | Group message analytics | Done | `sms_group` was sent but not in the allowed list, so every group text logged an error instead of an event; `sms_group` and `mms_group` are now allowed (core/telemetry). |
| M-06 | 35 languages | Done | Translated naturally (not word for word); right to left for Arabic, Urdu, Persian, Hebrew comes from the layout. Old `mms_group_texts` removed. |
| M-07 | Tests | Done | SendRouteTest (4), MmsNoticeTest (6), MmsTransportTest (+3), ConversationScreenTest (+2), TelemetryEventsTest: all pass on GitHub CI (Android and JVM jobs green on d83fef9, 30 Dec). Needs a phone: real carriers. |
| M-08 | Note colour | Not done | Notes under the composer are red (warning colour); the beta and group notes may deserve a calmer colour. Not changed, to stay clear of other work on this branch. |
