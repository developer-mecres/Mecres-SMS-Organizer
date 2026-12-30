# Deploy runbook: community Worker (laptop, morning of 30 Dec 2026)

For the laptop session. Arif taps the card that starts it. Nothing here merges into `main`.

**Already done on 29 Dec (21:57 UTC):** signing key made (private key only as the Worker secret `SIGNING_KEY` plus
one backup file in `~/.mecres`; public key in `~/.gradle/gradle.properties` as `mecresSmsCommunityPublicKey`), and
PR 12 commit `d595251` deployed to `sms-categories.mecres.com` (version `138222e1-afab-4b0e-9a63-85010cc37012`).
**Do not make a new signing key:** phones built with the current public key would reject every list.

## Why one more deploy is needed

The Worker changed after `d595251`:
- It accepts the 14 new spending categories from PR 10 (Housing, Loans and EMI, Insurance, Education, Children,
  Gifts and donations, Taxes and bank fees, Cash and ATM, Personal care, Fitness, Pets, Business, Investment; plus
  the renamed Holiday/Vacation, same key). Income, Transfer and Ignore are still refused.
- It reports caught errors to Sentry (off until `SENTRY_DSN` is set).
- The Windows-only test failure (71/72 on the laptop) is fixed.

No schema change since `d595251`, so a rollback to `138222e1` stays safe.

**Done on 30 Dec:** steps 1-3, 5 and 6. Sentry project `sms-categories-worker` in org `mecres-sms-organizer`,
`SENTRY_DSN` set, all 9 live checks passed.

## Steps

1. Get the code: `git fetch origin && git checkout feat/message-category-community && git pull`.
2. `cd backend/category-worker`, then `npm test`. Expect every test to pass on Windows too (84 at the time of writing).
3. Optional, Arif's choice: Sentry for the Worker. Use the DSN of an existing Mecres Sentry project, or create a
   project (for example `sms-categories-worker`) only if Arif says so. Then `npx wrangler secret put SENTRY_DSN`.
   Without it the Worker works the same and only writes to the Cloudflare log.
4. Optional: check the carrier network numbers in `src/core/rules.js` (`MOBILE_ASNS`: 55836 Jio, 45609 Airtel
   mobile, 38266 Vodafone India, 45271 Idea) against a current ASN lookup. To change them without code:
   `npx wrangler secret put MOBILE_ASNS` with a comma-separated list.
5. `npx wrangler deploy`. Note the new version id.
6. Post-deploy check (writes one test vote and one test format report under a random code, then deletes them):
   `node scripts/live-check.js https://sms-categories.mecres.com`. All 9 checks must pass: privacy page and security
   headers, shop list, formats list signed with the app's key, new categories accepted, Income/Transfer/Ignore
   refused, format report accepted, What I've shared shows both, delete removes both, unknown pages refused.
7. If anything fails: `npx wrangler rollback 138222e1-afab-4b0e-9a63-85010cc37012`, run step 6 again, and report.

## End-to-end on the emulator (after step 6 passes)

1. Build the app from the same branch: `./gradlew :app:sms:assembleDebug` (picks up `mecresSmsCommunityPublicKey`).
2. Unit and screen tests: `./gradlew test` (the same suite CI runs).
3. On the emulator, with the debug build (it is marked internal for Sentry and PostHog, see `TelemetryInit`):
   - Settings > Contribute to community: on. Finance: change a payment to Housing, then Undo; the Undo snackbar
     shows and "What I've shared" shows nothing waiting.
   - Change it again to Housing without Undo; "What I've shared" lists it as waiting (it goes in the daily run).
   - Mark one payment Transfer and one Ignore: neither appears in "What I've shared".
   - Settings > Contribute to community > "Refresh now": the shop list and formats download with no error.
   - "Delete my shared data": it reports success.
4. Report each step as passed or failed.

## Not changed on purpose

- Cloudflare zone setting "Browser Cache TTL" serves the lists with `max-age=14400` instead of the Worker's 300.
  The app fetches once a day with no HTTP cache, so nothing changes for it. Changing the zone setting is Arif's call.
