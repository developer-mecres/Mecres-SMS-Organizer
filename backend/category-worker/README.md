# Shared spending categories service

| Folder | What it is |
|---|---|
| `src/core` | All behaviour: rules, SQL, schema migrations, HTTP handling, privacy page. No host code. |
| `src/cloudflare` | Cloudflare Workers adapter (rate limits, edge cache, Durable Object SQLite). |
| `src/node` | Plain Node adapter (SQLite) for Azure, Oracle Cloud or any container host. |
| `scripts` | Export from a running service, import into the Node host. |

`npm test` runs the tests. `npm run deploy` publishes to Cloudflare.

## API
- `GET /v1/categories` returns `{"items": [[name, rail, category]]}`; only entries three networks agree on.
- `POST /v1/votes` takes `{"votes": [{"vendor", "sellerId", "rail", "category"}]}`.
- `GET /privacy` the privacy policy.

## Database migrations
`src/core/migrations.js` holds the schema. Every host applies missing steps on start. Add new steps at the end.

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
