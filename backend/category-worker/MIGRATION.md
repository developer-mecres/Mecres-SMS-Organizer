# Moving the community service to another cloud

The service is built to move (Arif, 29 Dec 2026). Business rules and storage logic live in `src/core/` and use no
Cloudflare or Node API (a test, `test/purge.test.js`, fails if one creeps in). A host only supplies five things:

| What the core needs | Cloudflare today | Node host (Azure, Oracle, any VM or container) |
|---|---|---|
| A database: `run(sql, ...params)`, `all(sql, ...params)`, `transaction(fn)` | Durable Object SQLite (`src/cloudflare/index.js`) | `node:sqlite` file (`src/node/db.js`) |
| The caller's address | `cf-connecting-ip` | the load balancer's `X-Forwarded-For` (`TRUST_PROXY=1`) |
| Rate limits | Workers rate-limit bindings (`wrangler.toml`) | in-process windows (`src/node/limits.js`) |
| A cache for the public lists | `caches.default` | in-process (`src/node/limits.js`) |
| The daily purge | cron `17 3 * * *` calling `scheduled()` | a daily timer in `createApp` (also runs at start) |

Secrets are plain environment variables on both: `ADMIN_TOKEN`, `SIGNING_KEY`. HTTP is the web-standard
`Request`/`Response` (`src/core/http.js`), which Node 22+, Azure Functions (Node) and most hosts provide.

## Move the data

1. On the old host: `ADMIN_TOKEN=... node scripts/export.js https://sms-categories.mecres.com dump.ndjson`
   (all tables page by page, including the network salt, so vote counting carries on unchanged).
2. Start the new host empty, then `ADMIN_TOKEN=... node scripts/import.js https://<new host> dump.ndjson`. Importing
   twice is safe (rows already there are skipped).
3. Point `sms-categories.mecres.com` at the new host. Phones need no update: the lists stay signed with the same
   `SIGNING_KEY`, so move that secret too.
4. Delete the export file when done: it holds every contribution, including the device hashes used for deletion.

## Azure

- **Simplest:** Azure Container Apps (or App Service for containers) from the `Dockerfile`, one replica, with an Azure
  Files share mounted at `/data` for `categories.db`. Set `TRUST_PROXY=1`, `ADMIN_TOKEN`, `SIGNING_KEY`. HTTPS and the
  custom domain come from the platform.
- One replica on purpose: SQLite allows one writer. For more replicas, use Azure Database for PostgreSQL with a
  Postgres adapter (below).

## Oracle Cloud

- OCI Container Instances or a small Compute VM running the same container, with a block volume at `/data`, behind an
  OCI load balancer with the TLS certificate. Same environment variables.
- For more than one instance, Oracle's managed PostgreSQL (OCI Database with PostgreSQL) with the adapter below.

## A Postgres adapter (not built yet)

The SQL is plain and mostly carries over (`CREATE TABLE IF NOT EXISTS`, `INSERT ... ON CONFLICT ... DO UPDATE`, row
values in `IN`, `SUM(CASE ...)`). The adapter has to:

- turn `?` placeholders into `$1, $2, ...`;
- store time columns (`at`) as `BIGINT`: they are milliseconds and do not fit Postgres `INTEGER`;
- in `transaction(fn)`, run `BEGIN` ... `COMMIT` on one connection, and make the core's migration step treat
  Postgres's "column ... already exists" like SQLite's "duplicate column" (`runStep` in `src/core/store.js`);
- note the core calls the database synchronously; a Postgres client is asynchronous, so the store's methods would
  await it. This is the one real change, and it touches `store.js` only.

Run the whole test suite (`npm test`) against the new adapter before switching.

## The joint-account sync service (`server/worker`) is separate

It uses Cloudflare D1 (`env.DB.prepare(...).bind(...).first/all/run`, `env.DB.batch`), one rate-limit binding and a
daily cron. Its tests already run its real SQL on `node:sqlite` through a D1 stand-in (`test/d1-shim.ts`), so moving
it means: a small Node host like `src/node/server.js` here, that stand-in promoted to a real adapter, a daily timer for
`purgeOld`, and `wrangler d1 export` for the data. Its SQL uses SQLite's `INSERT OR IGNORE`, which Postgres spells
`ON CONFLICT DO NOTHING`.
