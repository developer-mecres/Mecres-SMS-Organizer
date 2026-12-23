# Offline resilience review, 21 December 2026

Asked by Arif: no network, flaky network, airplane mode, captive portals, timeouts and retries with backoff,
queued work surviving app kill and reboot (including the joint-account polling), Drive backup and Gemma download
interrupted and resumed, Sentry and PostHog buffering offline, on-device models with no network, no hangs or
crashes offline, data integrity on resume. Order of work: functionality and edge cases, rendering, thread safety,
security, efficiency. Item-by-item status is in [REQUESTS.md](../REQUESTS.md).

## What was there

The app had no network code at all: no HTTP client, no WorkManager worker, no Drive upload, no model download,
and PostHog was a TODO. Only Sentry was initialised. So most of this review is new code, written test-first, in
plain Kotlin modules that run on any machine (`./gradlew -Pmecres.jvmOnly=true jvmTests`).

## What was added

| Where | What | Tests |
|---|---|---|
| `core/net` (new) | One HTTP client setup (timeouts, no redirects), failure kinds, backoff with jitter, Retry-After, in-run retry policy, clock offset | `NetTest` (17), against a real HTTP server: closed port, failing DNS, no answer, slow trickle, mid-body drop, portal redirect and HTML |
| `sms/household` | `HouseholdSyncEngine` (push outbox, paged pull, store, cursor, acknowledgement), `FileSyncStateStore` (atomic), `HttpHouseholdApi` (signed, server time correction), `HouseholdWorkSpec` | `SyncEngineTest` (15) with a fake Worker and a kill at every step; `HttpHouseholdApiTest` (11) over HTTP |
| `server/worker` | Item ids for idempotent uploads; `x-server-time` on a stale timestamp | `offline.test.ts` (7) |
| `sms/backup` | `DriveResumableUploader`, `FileUploadSessionStore`, `BackupStaging` (export to `.part`, rename when complete), `BackupRotation` | `DriveUploadTest` (19) with a fake Drive that keeps partial chunks, forgets sessions, expires tokens |
| `sms/parse` | Model calls bounded by time and failure; `ModelPackPolicy` and `ModelVerifier` for the Gemma pack; `ExtractorChoice` | `OfflineModelsTest` (14) |
| `core/telemetry`, `app/sms` | `TelemetryStorage`: Sentry offline cache folder and size fixed; deleted when sharing is off | `TelemetryStorageTest` (4), `TelemetryOfflineTest` (4, Robolectric, runs on GitHub) |

## Findings

| # | Finding | Status |
|---|---|---|
| F1 | Worker: a phone that resent items after a lost answer (normal on a flaky network) would have stored them twice: each resend is signed again, so replay protection did not catch it, and nothing else told them apart. | Fixed: each item carries an id chosen by the phone; the server ignores an id it already has from that phone. Bare items from older builds still accepted. |
| F2 | Worker: a phone whose clock drifted while offline (airplane mode, no network time) more than 5 minutes was refused on every request, with no way to recover. | Fixed: a "stale" answer now carries the server's time; the phone learns the difference and signs again. The 5-minute window itself is unchanged. |
| F3 | Parsing: a classifier or extractor that threw (model not ready, AICore busy, out of memory) made the whole parse fail; one that hung would hold the SMS receiver past its 10 s. | Fixed: each model call is bounded (1.5 s classify, 4 s extract, CHECK AT BUILD on a low-end phone) and runs detached, so even a blocking native call is abandoned; the message falls back to rules or regex. |
| F4 | Sentry: offline events went to the default cache folder (cleared by Android when storage is low, so crash reports could be lost) with the default limit, and stayed on disk after sharing was switched off, to be sent if it was switched on again. | Fixed: fixed folder under `noBackupFilesDir`, at most 30 events, deleted on opt-out and on every start while sharing is off. |
| F5 | Sync design: the server deletes partner items after 30 days even if never acknowledged, so a phone offline for more than 30 days silently misses joint transactions. | Open, needs Arif: suggest a "partner's transactions may be missing" notice when the last successful pull is older than 30 days. |
| F6 | `network_security_config.xml` says certificate pinning is in OkHttp's CertificatePinner, but there was no pinner anywhere. | Partly fixed (ported from Security Advisor): `HttpClients.worker(host, pins)` pins the intermediate CA plus a backup and refuses other hosts. Open: the real domain and keys (CHECK AT BUILD). |
| F7 | SMS receiver (not offline, found on the way): if its 9 s timeout runs out before the row is written (busy phone just after boot), the message is not stored, and the default SMS app is the only one that stores it. | Open: needs a decision on writing the row before the blocked-number and role checks; check on a phone. |
| F8 | PostHog was not initialised at all (TODO), so its offline queue could not be tested. Main wired it on 22 Dec with the queue in PostHog's default folder and only `optOut()` on opt-out, which left events captured earlier on disk. | Fixed when merging main (PR #7): queue in `noBackupFilesDir/posthog`, at most 1000 events; on opt-out PostHog is stopped, closed and the queue deleted (`TelemetryOfflineTest`). |

## Ported from Mecres Security Advisor (its offline review, PR #4 there)

| From Security | Here |
|---|---|
| `AppScope`: background launches that fail cannot crash the app | `core/common/AppScope.kt` + test, used by the SMS receiver's scope |
| Worker client: 10/15/15/20 s timeouts, no redirects, allowlist as application and network interceptor, pinning with a backup pin | `HttpClients.worker` / `HttpClients.google` in `core/net` (`ClientsTest`, 6 tests). Drive keeps a longer upload profile. |
| TelemetryGate runs SDK calls on one background thread (closing Sentry offline froze the Settings switch) | `TelemetryInit.setChoice` saves the choice at once and does the SDK work on one background thread (`TelemetryOfflineTest`, 2 more tests) |
| Offline queue purge never throws | `TelemetryStorage.purge` |
| Strings `toast_check_failed`, `toast_no_browser` | Not added: only Security's app code uses them |

One difference kept on purpose: Security stores the SDKs' offline queue in the app's cache folder; here it is under
`noBackupFilesDir`, because Android may empty the cache folder when storage is low and a crash report would be lost.
Worth copying back to Security.

## Design points (for whoever builds the workers)

- Pull order per page: fetch, decrypt, store in the local database (ignore a dedupe key already there), save the
  cursor, acknowledge. Any kill in between is safe. An item that cannot be opened is counted and skipped, so it
  never blocks the queue.
- A worker maps `SyncOutcome.decision` to `Result.success()`, `retry()` or `failure()`. Offline and portal
  failures return at once (no in-process spinning); WorkManager's backoff (30 s, exponential) does the waiting.
- The backup archive is written completely to a local file before upload and the same file is resumed. Drive's
  answer is checked against our MD5. Old backups are deleted only after `UploadOutcome.Done`.
- The Gemma pack is downloaded by Google Play, which resumes by itself; the app only reacts to the pack state,
  and uses the model only after `ModelVerifier` accepts the file.

## What could not be verified here

- Real airplane mode, a real captive portal, Doze stretching the 15-minute poll, WorkManager after a phone
  restart, Play Asset Delivery behaviour, Sentry sending after reconnect: listed in `manual-device-checklist.md`.
- Android code (`TelemetryInit` and its Robolectric test) is compiled and run only on GitHub; this machine cannot
  reach Google's Maven.
- Not claimed: that there are no races left in code that does not exist yet (workers, screens).
