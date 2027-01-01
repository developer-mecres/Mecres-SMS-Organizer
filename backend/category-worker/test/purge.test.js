// Deletion and portability (Arif, 29 Dec 2026): old contributions are purged on a schedule, not only when someone
// writes; "Delete my shared data" is immediate; the core runs on any host.
import test from "node:test";
import assert from "node:assert/strict";
import { createHash } from "node:crypto";
import { readFileSync, readdirSync } from "node:fs";
import { VoteStore, RETENTION } from "../src/core/store.js";
import { sqlite } from "../src/node/db.js";
import { createApp } from "../src/node/server.js";

const hashOf = (s) => createHash("sha256").update(s, "utf8").digest("hex");
const TEMPLATE = "<AMT> debited from a/c <ACCT> on <DATE> to vpa <UPI>. avl bal <AMT>";
const DAY = 86_400_000;
const report = (to) => ({ sender: "HDFCBK", template: TEMPLATE, hash: hashOf(TEMPLATE), from: "promotions", to, country: "IN", locale: "en", app: "2026.12.29" });

test("old contributions are purged on the schedule even when nobody writes", async () => {
  let now = 1_800_000_000_000;
  const db = sqlite(":memory:");
  const s = new VoteStore(db, { now: () => now });
  for (let i = 1; i <= 3; i++) await s.reportFormats(`10.0.${i}`, hashOf(`d${i}`), null, [report("transactions")]);
  await s.vote("10.0.1", [{ name: "swiggy", rail: "UPI", category: "food_dining" }], hashOf("d1"));
  assert.equal(s.formats().items.length, 1);
  now += RETENTION + DAY; // a year and a day with no writes at all
  const gone = s.purge();
  assert.deepEqual(gone, { formatVotes: 3, votes: 1 });
  assert.equal(s.countFormats(), 0);
  assert.equal(db.all("SELECT COUNT(*) AS n FROM templates")[0].n, 0, "a template nobody holds goes too");
  assert.equal(s.formats().items.length, 0, "the published list is worked out again at once");
  db.close();
});

test("the purge keeps what is younger than a year", async () => {
  let now = 1_800_000_000_000;
  const db = sqlite(":memory:");
  const s = new VoteStore(db, { now: () => now });
  await s.reportFormats("10.0.1", null, null, [report("transactions")]);
  now += RETENTION - DAY;
  assert.deepEqual(s.purge(), { formatVotes: 0, votes: 0 });
  assert.equal(s.countFormats(), 1);
  db.close();
});

test("delete is immediate and leaves nothing marked as deleted to purge later", async () => {
  const db = sqlite(":memory:");
  const s = new VoteStore(db);
  const device = hashOf("me");
  await s.reportFormats("10.0.1", device, "2026-12-29", [report("transactions")]);
  await s.vote("10.0.1", [{ name: "swiggy", rail: "UPI", category: "food_dining" }], device);
  s.forget(device);
  assert.deepEqual(s.mine(device), { reports: [], votes: [] });
  assert.equal(db.all("SELECT COUNT(*) AS n FROM format_votes")[0].n, 0);
  assert.equal(db.all("SELECT COUNT(*) AS n FROM votes")[0].n, 0);
  assert.equal(db.all("SELECT COUNT(*) AS n FROM templates")[0].n, 0);
  for (const table of ["format_votes", "votes", "templates"]) {
    const columns = db.all(`PRAGMA table_info(${table})`).map((c) => c.name);
    assert.ok(!columns.some((c) => /deleted|tombstone/.test(c)), `${table} has no soft delete`);
  }
  db.close();
});

test("the Node host purges when it starts and then every day, and stops when closed", async () => {
  let now = 1_800_000_000_000;
  const db = sqlite(":memory:");
  const seed = new VoteStore(db, { now: () => now });
  await seed.reportFormats("10.0.1", null, null, [report("transactions")]);
  now += RETENTION + DAY;
  const server = createApp({ db, now: () => now, purgeEveryMillis: 50 });
  assert.equal(db.all("SELECT COUNT(*) AS n FROM format_votes")[0].n, 0, "purged on start");
  now += 10;
  db.run("INSERT INTO format_votes (sender, hash, voter, device, category, from_category, at) VALUES ('HDFCBK', ?, 'v', NULL, 'otp', 'otp', ?)", hashOf("x"), now - RETENTION - DAY);
  await new Promise((r) => setTimeout(r, 150));
  assert.equal(db.all("SELECT COUNT(*) AS n FROM format_votes")[0].n, 0, "purged by the timer");
  server.close();
  db.close();
});

test("no web address can start a purge", async () => {
  const db = sqlite(":memory:");
  const server = createApp({ db, adminToken: "t".repeat(40) });
  await new Promise((done) => server.listen(0, "127.0.0.1", done));
  const base = `http://127.0.0.1:${server.address().port}`;
  for (const path of ["/v1/purge", "/purge", "/internal/purge", "/v1/admin/purge"]) {
    for (const method of ["GET", "POST"]) assert.equal((await fetch(base + path, { method })).status, 404, `${method} ${path}`);
  }
  server.close();
  server.closeAllConnections();
  db.close();
});

test("Cloudflare runs the purge on a daily cron", () => {
  const toml = readFileSync(new URL("../wrangler.toml", import.meta.url), "utf8");
  assert.match(toml, /\[triggers\][\s\S]*crons\s*=\s*\[\s*"[^"]+"\s*\]/);
  const index = readFileSync(new URL("../src/cloudflare/index.js", import.meta.url), "utf8");
  assert.match(index, /scheduled\s*\(/);
  assert.match(index, /purge\(\)/);
});

test("the core uses no Cloudflare or Node specific APIs, so it can move to another cloud", () => {
  const dir = new URL("../src/core/", import.meta.url);
  for (const file of readdirSync(dir)) {
    const text = readFileSync(new URL(file, dir), "utf8");
    assert.ok(!/from\s+["'](cloudflare:|node:)/.test(text), `${file} imports a host module`);
    assert.ok(!/\bcaches\.default\b|\benv\.[A-Z_]+|\bprocess\.env\b|\bctx\.storage\b|DurableObject/.test(text), `${file} touches a host API`);
  }
});
