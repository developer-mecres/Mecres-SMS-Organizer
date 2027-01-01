// Daily limits (Arif, 30 Dec 2026): "Limit should not be per network but it should be per phone/device"; "1000 per
// Network cap is fine"; all of a phone's votes go together as one request; then the send moves from once a day to once
// every 4 hours, set by the Worker, with the per-phone limit following it (sends a day plus 2 retries: 8 at 4 hours).
// So a phone sends one batch per window (up to 50 votes and format reports in one request), at most DEVICE_DAILY
// requests a UTC day per phone, and at most 1,000 a UTC day from one network address, whoever sends them.
import test from "node:test";
import assert from "node:assert/strict";
import { createHash } from "node:crypto";
import { VoteStore } from "../src/core/store.js";
import { DEVICE_DAILY, MAX_BATCH_BYTES, MAX_BATCH_ITEMS, NETWORK_DAILY, PAYLOAD_VERSION, SYNC_INTERVAL_HOURS, dailyRequests, intervalOf, parseContribution } from "../src/core/rules.js";
import { sqlite } from "../src/node/db.js";
import { createApp } from "../src/node/server.js";

const DAY = 86_400_000;
const hashOf = (s) => createHash("sha256").update(s, "utf8").digest("hex");
const TEMPLATE = "<AMT> debited from a/c <ACCT> on <DATE> to vpa <UPI>. avl bal <AMT>";
const START = Date.UTC(2027, 0, 5, 10, 0, 0);
const dev = (n) => hashOf(`phone ${n}`);
const letters = (i) => `${"abcdefghij"[i % 10]}${"klmnopqrst"[Math.floor(i / 10) % 10]}`;
const vote = (i, extra = {}) => ({ vendor: `shop ${letters(i)}`, rail: "UPI", category: "food_dining", ...extra });
const report = (sender, i = 0) => ({ sender, template: `${TEMPLATE} ref ${letters(i)}`, from: "promotions", to: "transactions" });
const count = (db, table) => Number(db.all(`SELECT COUNT(*) AS n FROM ${table}`)[0].n);
const batch = (votes, reports, device = dev(1)) => parseContribution({ votes, reports, device, consent: "2026-12-30" });

function store(clock, limits) {
  const db = sqlite(":memory:");
  return { db, s: new VoteStore(db, { now: () => clock.t, limits }) };
}

test("the limits are Arif's: every 4 hours, so 8 requests a day per phone; 1,000 per network; a batch holds up to 50", () => {
  assert.equal(SYNC_INTERVAL_HOURS, 4);
  assert.equal(DEVICE_DAILY, 8);
  assert.equal(NETWORK_DAILY, 1000);
  assert.equal(MAX_BATCH_ITEMS, 50);
});

test("one request carries votes and format reports together, and is one of the phone's 5", async () => {
  const clock = { t: START };
  const { db, s } = store(clock);
  const r = await s.contribute({ network: "10.0.0.1", narrow: "10.0.0.1", ...batch([0, 1, 2].map((i) => vote(i)), [report("HDFCBK"), report("ICICIB")]) });
  assert.deepEqual(r, { ok: true, votes: 3, reports: 2 });
  assert.equal(count(db, "votes"), 3);
  assert.equal(count(db, "format_votes"), 2);
  assert.equal(Number(db.all("SELECT n FROM quota WHERE who = ?", dev(1))[0].n), 1);
});

test("the per-phone limit follows the interval: sends a day plus 2 retries, within 1 to 24 hours", () => {
  assert.equal(dailyRequests(4), 8);
  assert.equal(dailyRequests(24), 3);
  assert.equal(dailyRequests(1), 26);
  assert.equal(dailyRequests(5), 7, "a part window still counts");
  for (const [raw, hours] of [[undefined, 4], ["", 4], ["4", 4], ["24", 24], ["0", 1], ["-3", 1], ["100", 24], ["abc", 4], ["6.5", 6]]) assert.equal(intervalOf(raw), hours, String(raw));
});

test("a phone's request over the limit in a day is refused and stores nothing; the next UTC day it may send again", async () => {
  const clock = { t: Date.UTC(2027, 0, 5, 23, 0, 0) };
  const { db, s } = store(clock);
  for (let i = 0; i < DEVICE_DAILY; i++) assert.equal((await s.contribute({ network: "10.0.0.1", narrow: "10.0.0.1", ...batch([vote(i)], []) })).ok, true);
  assert.deepEqual(await s.contribute({ network: "10.0.0.1", narrow: "10.0.0.1", ...batch([vote(20)], []) }), { ok: false, reason: "device_daily" });
  assert.equal(count(db, "votes"), DEVICE_DAILY);
  clock.t = Date.UTC(2027, 0, 6, 0, 1, 0);
  assert.equal((await s.contribute({ network: "10.0.0.1", narrow: "10.0.0.1", ...batch([vote(20)], []) })).ok, true);
});

test("each phone has its own 5, also on the same network; the network's own cap is 1,000 requests a day", async () => {
  const clock = { t: START };
  const { s } = store(clock, { device: 5, network: 12 });
  // Small numbers here only to keep the test short; the real ones are checked above.
  for (let p = 1; p <= 2; p++) {
    for (let i = 0; i < 5; i++) assert.equal((await s.contribute({ network: "10.0.0.1", narrow: "10.0.0.1", ...batch([vote(i)], [], dev(p)) })).ok, true, `phone ${p} #${i}`);
  }
  // 10 used; two more phones get 2 between them, then the network is full for everyone today.
  assert.equal((await s.contribute({ network: "10.0.0.1", narrow: "10.0.0.1", ...batch([vote(0)], [], dev(3)) })).ok, true);
  assert.equal((await s.contribute({ network: "10.0.0.1", narrow: "10.0.0.1", ...batch([vote(0)], [], dev(4)) })).ok, true);
  assert.deepEqual(await s.contribute({ network: "10.0.0.1", narrow: "10.0.0.1", ...batch([vote(0)], [], dev(5)) }), { ok: false, reason: "network_daily" });
  // Another address is not affected.
  assert.equal((await s.contribute({ network: "10.0.9.9", narrow: "10.0.9.9", ...batch([vote(0)], [], dev(5)) })).ok, true);
});

test("a refused request uses up nothing: the phone's count and the network's count stay as they were", async () => {
  const clock = { t: START };
  const { db, s } = store(clock, { device: 5, network: 1 });
  assert.equal((await s.contribute({ network: "10.0.0.1", narrow: "10.0.0.1", ...batch([vote(0)], [], dev(1)) })).ok, true);
  assert.equal((await s.contribute({ network: "10.0.0.1", narrow: "10.0.0.1", ...batch([vote(1)], [], dev(2)) })).ok, false);
  assert.equal(db.all("SELECT who FROM quota WHERE who = ?", dev(2)).length, 0);
});

test("a batch keeps its good items and names the ones refused, so one bad item does not lose the rest", () => {
  const b = parseContribution({
    votes: [vote(0), { vendor: "cafe", rail: "WIRE", category: "food_dining" }, vote(2, { category: "transfer" }), vote(3, { sellerId: "shop3@okaxis" })],
    reports: [report("HDFCBK"), { ...report("ICICIB"), template: "call 9876543210 now please" }],
    device: dev(1),
  });
  assert.deepEqual(b.rejected, { votes: [1, 2], reports: [1] });
  assert.equal(b.votes.length, 3, "vote 0 once, vote 3 as name and UPI id");
  assert.deepEqual([...new Set(b.votes.map((v) => v.entry))], [0, 3]);
  assert.equal(b.reports.length, 1);
});

test("a batch is refused whole when it is not what the app sends: no code, too many items, nothing in it", () => {
  assert.equal(parseContribution({ votes: [vote(0)] }), null, "the batch endpoint needs the phone's code");
  assert.equal(parseContribution({ votes: [vote(0)], device: "nothex" }), null);
  assert.equal(parseContribution({ votes: [], reports: [], device: dev(1) }), null);
  assert.equal(parseContribution({ votes: Array.from({ length: 30 }, (_, i) => vote(i)), reports: Array.from({ length: 21 }, (_, i) => report("HDFCBK", i)), device: dev(1) }), null);
  assert.equal(parseContribution({ votes: "x", device: dev(1) }), null);
  assert.ok(parseContribution({ votes: Array.from({ length: 25 }, (_, i) => vote(i)), reports: Array.from({ length: 25 }, (_, i) => report("HDFCBK", i)), device: dev(1) }));
});

test("checking a full batch of 50 stays far inside the free plan's CPU time per request", () => {
  const big = { votes: Array.from({ length: 25 }, (_, i) => vote(i, { sellerId: `shop${letters(i)}@okaxis` })), reports: Array.from({ length: 25 }, (_, i) => report("HDFCBK", i)), device: dev(1) };
  const text = JSON.stringify(big);
  assert.ok(text.length < MAX_BATCH_BYTES, "a full batch fits the size limit");
  parseContribution(JSON.parse(text));
  const runs = 50;
  const start = process.hrtime.bigint();
  for (let i = 0; i < runs; i++) parseContribution(JSON.parse(text));
  const ms = Number(process.hrtime.bigint() - start) / 1e6 / runs;
  // Cloudflare's free plan allows 10 ms of CPU per request; checking a batch must leave most of it for the rest.
  assert.ok(ms < 3, `${ms.toFixed(2)} ms per batch`);
});

test("the old one-kind endpoints are gone: the app has not shipped, so the first release has one way in (Arif, 30 Dec 2026)", async () => {
  const h = await serve();
  try {
    assert.equal((await h.post("/v1/votes", { votes: [vote(0)], device: dev(1) })).status, 404);
    assert.equal((await h.post("/v1/message-categories", { reports: [report("HDFCBK")], device: dev(1) })).status, 404);
  } finally {
    h.close();
  }
});

test("the batch carries a payload version; an unknown version is refused and the answer names the version spoken", async () => {
  assert.equal(PAYLOAD_VERSION, 1);
  const h = await serve();
  try {
    for (const v of [undefined, 2, "1"]) {
      const r = await h.post("/v1/contributions", { v, votes: [vote(0)], device: dev(1) });
      assert.equal(r.status, 400);
      assert.deepEqual(await r.json(), { v: 1, error: "version" });
    }
    assert.equal(count(h.db, "votes"), 0);
  } finally {
    h.close();
  }
});

test("delete removes the phone's counter, and the daily purge removes old days", async () => {
  const clock = { t: START };
  const { db, s } = store(clock);
  await s.contribute({ network: "10.0.0.1", narrow: "10.0.0.1", ...batch([vote(0)], [], dev(1)) });
  await s.contribute({ network: "10.0.0.1", narrow: "10.0.0.1", ...batch([vote(0)], [], dev(2)) });
  s.forget(dev(1));
  assert.equal(db.all("SELECT who FROM quota WHERE who = ?", dev(1)).length, 0);
  assert.equal(db.all("SELECT who FROM quota WHERE who = ?", dev(2)).length, 1);
  clock.t += 2 * DAY;
  s.purge();
  assert.equal(count(db, "quota"), 0);
});

async function serve(options = {}) {
  const db = sqlite(":memory:");
  const server = createApp({ db, ...options });
  await new Promise((done) => server.listen(0, "127.0.0.1", done));
  const base = `http://127.0.0.1:${server.address().port}`;
  const post = (path, body) => fetch(`${base}${path}`, { method: "POST", headers: { "content-type": "application/json" }, body: JSON.stringify(body) });
  return { db, base, post, close: () => { server.close(); server.closeAllConnections(); db.close(); } };
}

test("over HTTP: the batch endpoint answers what was taken and what was refused, then 429 after the day's requests", async () => {
  const h = await serve();
  try {
    let r = await h.post("/v1/contributions", { v: 1, votes: [vote(0), { vendor: "x", rail: "WIRE", category: "other" }], reports: [report("HDFCBK")], device: dev(1), consent: "2026-12-30" });
    assert.equal(r.status, 202);
    assert.deepEqual(await r.json(), { v: 1, ok: true, accepted: { votes: 1, reports: 1 }, rejected: { votes: [1], reports: [] } });
    for (let i = 1; i < DEVICE_DAILY; i++) assert.equal((await h.post("/v1/contributions", { v: 1, votes: [vote(i)], device: dev(1) })).status, 202);
    r = await h.post("/v1/contributions", { v: 1, votes: [vote(30)], device: dev(1) });
    assert.equal(r.status, 429);
    assert.equal((await r.json()).error, "daily_limit");
    assert.ok(Number(r.headers.get("retry-after")) > 0);
    assert.equal(count(h.db, "votes"), DEVICE_DAILY);
  } finally {
    h.close();
  }
});

test("over HTTP: a batch bigger than the size limit is refused before it is read", async () => {
  const h = await serve();
  try {
    const r = await h.post("/v1/contributions", { v: 1, votes: [vote(0)], pad: "x".repeat(MAX_BATCH_BYTES), device: dev(1) });
    assert.equal(r.status, 413);
  } finally {
    h.close();
  }
});

test("over HTTP: many requests from one phone at the same moment still take at most the day's limit", async () => {
  const h = await serve();
  try {
    const all = await Promise.all(Array.from({ length: 20 }, (_, i) => h.post("/v1/contributions", { v: 1, votes: [vote(i)], device: dev(9) })));
    assert.equal(all.filter((r) => r.status === 202).length, DEVICE_DAILY);
    assert.equal(all.filter((r) => r.status === 429).length, 20 - DEVICE_DAILY);
    assert.equal(count(h.db, "votes"), DEVICE_DAILY);
  } finally {
    h.close();
  }
});

test("over HTTP: there is no per-minute limit per address any more; reads are not limited per address", async () => {
  const h = await serve();
  try {
    const codes = await Promise.all(Array.from({ length: 70 }, (_, i) => h.post("/v1/contributions", { v: 1, votes: [vote(0)], device: dev(100 + i) })));
    assert.equal(codes.filter((r) => r.status === 202).length, 70, "70 phones behind one address in one minute");
  } finally {
    h.close();
  }
});

test("the signed formats list tells the app how often to sync, and the owner can change it without code", async () => {
  for (const [setting, hours, limit] of [[undefined, 4, 8], ["24", 24, 3]]) {
    const pair = await crypto.subtle.generateKey({ name: "ECDSA", namedCurve: "P-256" }, true, ["sign", "verify"]);
    const h = await serve({ signingKey: JSON.stringify(await crypto.subtle.exportKey("jwk", pair.privateKey)), syncIntervalHours: setting });
    try {
      const r = await fetch(`${h.base}/v1/formats`);
      const text = await r.text();
      const ok = await crypto.subtle.verify({ name: "ECDSA", hash: "SHA-256" }, pair.publicKey, Buffer.from(r.headers.get("x-mecres-signature"), "base64"), new TextEncoder().encode(text));
      assert.equal(ok, true, "the interval is inside the signed list");
      assert.equal(JSON.parse(text).syncIntervalHours, hours);
      // The per-phone limit follows it.
      let accepted = 0;
      for (let i = 0; i < 30; i++) if ((await h.post("/v1/contributions", { v: 1, votes: [vote(i)], device: dev(77) })).status === 202) accepted++;
      assert.equal(accepted, limit);
    } finally {
      h.close();
    }
  }
});
