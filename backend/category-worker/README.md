# Shared spending categories service

| Folder | What it is |
|---|---|
| `src/core` | All behaviour: rules, SQL, schema migrations, HTTP handling, privacy page. No host code. |
| `src/cloudflare` | Cloudflare Workers adapter (rate limits, edge cache, Durable Object SQLite). |
| `src/node` | Plain Node adapter (SQLite) for Azure, Oracle Cloud or any container host. |
| `scripts` | Export from a running service, import into the Node host. |

`npm test` runs the tests. `npm run deploy` publishes to Cloudflare.

## API
- `GET /v1/categories` returns `{"items": [[name, rail, category]]}`; only entries three networks agree on. Signed when a key is set.
- `POST /v1/contributions` takes one phone's daily batch: `{"v": 1, "votes": [{"vendor", "sellerId", "rail", "category"}], "reports": [{"sender", "template", "from", "to", "country", "locale", "app"}], "consent", "device"}`, at most 50 items and 64 KiB. Each item is checked on its own; the answer is `{"v": 1, "ok": true, "accepted": {"votes", "reports"}, "rejected": {"votes": [places], "reports": [places]}}`. Per UTC day at most one request per sync window plus 2 retries per phone (8 at the default 4 hours) and 1,000 per network address; over that, 429 `daily_limit` or `network_daily_limit` with `Retry-After`. Another payload version is refused with 400 `{"v": 1, "error": "version"}`, so a later app can move to `v: 2` while older phones keep working.
- `GET /v1/formats` returns `{"version", "items": [[sender, templateHash, category]]}`, signed (`x-mecres-signature`,
  ECDSA P-256 over the body). It also carries `syncIntervalHours`, from the `SYNC_INTERVAL_HOURS` setting in wrangler.toml (default 4, kept within 1 to 24): how often phones send and download, and what the per-phone limit follows. Only formats five networks agree on, by majority. Refused (503) without a signing key.
  Templates are what the app's masker writes (no digits, no `@`, lower-case words and placeholders only).
- `POST /v1/mine` and `POST /v1/forget` take `{"secret"}` (the phone's random code; only its SHA-256 is stored as `device`).
- `GET /privacy` the privacy policy.

Contributions are deleted after one year (`RETENTION` in `src/core/store.js`).

## Signing key (before the first deploy with formats)
1. `node scripts/make-signing-key.js`
2. `npx wrangler secret put SIGNING_KEY` and paste the private key line.
3. Put the public key line in `~/.gradle/gradle.properties` as `mecresSmsCommunityPublicKey=...` for app builds.

## Error reports (Sentry)
`src/core/report.js` sends every caught internal error (a failed request, the daily purge, an unusable signing key)
to Sentry, with no library: the error's type, its message with long numbers masked, its stack and the route. Never
the caller's address, headers, body or any hash. Off until a DSN is set:
`npx wrangler secret put SENTRY_DSN` (Node: `SENTRY_DSN=...`). `SENTRY_ENVIRONMENT` defaults to `production`; set
`staging` or `test` anywhere else. Tests use a fake sender and never reach Sentry.

## Database migrations
`src/core/migrations.js` holds the schema. Every host applies missing steps on start (Cloudflare: when the Durable
Object starts, before its first request), in one transaction holding the write lock, so hosts starting together
cannot both apply them and a failure leaves the database unchanged. Every step must be safe to run twice (IF NOT
EXISTS; an existing column is skipped). Add new steps at the end, never remove or rename a column old code uses.

## Deploy order
1. Signing key (below), then `npx wrangler secret put SIGNING_KEY`.
2. `npm test`, then `npx wrangler deploy`. The schema update runs by itself.
3. Check `GET /v1/categories` returns the same items as before and `GET /v1/formats` a signed, empty list.
4. Only then release an app built with `mecresSmsCommunityPublicKey`. (An app that comes first loses nothing: its
   reports wait and are retried, but nothing is shared until the Worker is live.)

## Moving to Azure or Oracle Cloud
1. Set a secret of 32+ random characters on Cloudflare: `npx wrangler secret put ADMIN_TOKEN`.
2. Export: `ADMIN_TOKEN=... node scripts/export.js https://sms-categories.mecres.com votes.ndjson`.
3. Import: `node scripts/import.js votes.ndjson categories.db`.
4. Run the container (`docker build -t categories .`) with a persistent volume at `/data`, behind the provider's HTTPS
   load balancer, with `TRUST_PROXY=1`. Use the provider's DDoS protection and WAF; the built-in limits are per process.
5. Point `sms-categories.mecres.com` at the new host. The app does not change.
6. Delete the export file and the Cloudflare secret (`npx wrangler secret delete ADMIN_TOKEN`).

Run one instance while the database is SQLite. For several, implement `run` and `all` (see `src/node/db.js`) for a
shared database such as PostgreSQL or Oracle, and move the rate limits to the load balancer.

Votes made between the export and the DNS change are lost; export again just before switching to keep that small.
