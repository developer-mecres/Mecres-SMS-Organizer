# Requests checklist

Every change Arif asked for, one line each, so nothing is missed. Status words:
**Done** (complete and tested), **Partial** (says exactly what is and is not done), **Not done**,
**Needs a phone** (cannot be proved off a real device). An item is never marked Done on a partial version.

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
