# Requests checklist

Every change Arif asked for, one line each, so nothing is missed. Status words:
**Done** (complete and tested), **Partial** (says exactly what is and is not done), **Not done**,
**Needs a phone** (cannot be proved off a real device). An item is never marked Done on a partial version.

## Change a message's category, community sharing and privacy compliance (asked 29 Dec 2026, on a call)

Branch `feat/message-category-community`. Not merged, Worker not deployed: both wait for Arif.

| # | Item | Status | What is done / what is left |
|---|---|---|---|
| C-01 | Change a message's category X to Y | Done in code + Needs a phone | Picker with all six categories, current one ticked, "All messages from this sender" option. The message moves at once; same format from the same sender follows (learned on the phone). Undo on a snackbar takes back the change and the queued report. App UI not compiled here (no Android SDK in the cloud). |
| C-02 | Entry points: three-dot menu, long press, visible label | Done in code + Needs a phone | Long press on a list row (replaces the old sender-only dialog, whose choice is now the "All messages from this sender" tick), long press on a received bubble, "Change category" in the conversation's three-dot menu, tappable category label under the conversation title. |
| C-03 | Send the correction to the Cloudflare Worker and store it | Done (Worker tests pass) | `POST /v1/message-categories`: masked template + sender id + old/new category + country/language/app version. Strict validation, size and rate limits, stored by template hash with a salted network hash. Never raw text. Not deployed. |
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
| C-13 | Signing key for community lists | Not done (Arif's step) | `node backend/category-worker/scripts/make-signing-key.js`, then `wrangler secret put SIGNING_KEY` and `mecresSmsCommunityPublicKey` in Gradle properties. Without it the app ignores community updates and the Worker refuses to serve formats. |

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

## Earlier requests

The 19 December review and its open items are in [docs/review-2026-12-19.md](docs/review-2026-12-19.md).
Still open with Arif from before: package name, licence, New message button design, support email.
