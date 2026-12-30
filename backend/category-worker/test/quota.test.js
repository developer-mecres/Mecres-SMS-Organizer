// At most 5 contributions a day per phone (Arif, 30 Dec 2026 04:24 UTC: "Limit should not be per network but it should
// be per phone/device. Keep it Max 5 a day per device."). A contribution is one vote or one message format report as
// the app sends it; a vote that names both a shop and its UPI id is still one. The day is the UTC calendar day.
import test from "node:test";
import assert from "node:assert/strict";
import { createHash } from "node:crypto";
import { VoteStore } from "../src/core/store.js";
import { DEVICE_DAILY, NETWORK_DAILY, parseReports, parseVotes } from "../src/core/rules.js";
import { sqlite } from "../src/node/db.js";
import { createApp } from "../src/node/server.js";

const DAY = 86_400_000;
const hashOf = (s) => createHash("sha256").update(s, "utf8").digest("hex");
const TEMPLATE = "<AMT> debited from a/c <ACCT> on <DATE> to vpa <UPI>. avl bal <AMT>";
const START = Date.UTC(2027, 0, 5, 10, 0, 0);
const dev = (n) => hashOf(`phone ${n}`);
const vote = (i, extra = {}) => ({ vendor: `shop ${"abcdefghij"[i % 10]}${"klmnopqrst"[Math.floor(i / 10) % 10]}`, rail: "UPI", category: "food_dining", ...extra });
const report = (sender) => ({ sender, template: TEMPLATE, from: "promotions", to: "transactions" });
const count = (db, table) => Number(db.all(`SELECT COUNT(*) AS n FROM ${table}`)[0].n);

function store(clock) {
  const db = sqlite(":memory:");
  return { db, s: new VoteStore(db, { now: () => clock.t }) };
}

test("the limit is Arif's: 5 a day per phone", () => {
  assert.equal(DEVICE_DAILY, 5);
});

test("a phone's 6th contribution in a day is not stored, votes and format reports counted together", async () => {
  const clock = { t: START };
  const { db, s } = store(clock);
  assert.equal(await s.vote("10.0.0.1", parseVotes({ votes: [vote(0), vote(1), vote(2)] }), dev(1)), 3);
  const reports = parseReports({ reports: [report("HDFCBK"), report("ICICIB"), report("AXISBK")] }).reports;
  assert.equal(await s.reportFormats("10.0.0.1", dev(1), null, reports), 2);
  assert.equal(await s.vote("10.0.0.1", parseVotes({ votes: [vote(3)] }), dev(1)), 0);
  assert.equal(count(db, "votes"), 3);
  assert.equal(count(db, "format_votes"), 2);
});

test("a vote naming both a shop and its UPI id is one contribution", async () => {
  const clock = { t: START };
  const { db, s } = store(clock);
  const votes = parseVotes({ votes: [0, 1, 2, 3, 4, 5].map((i) => vote(i, { sellerId: `shop${i}@okaxis` })) });
  assert.equal(votes.length, 12, "two rows for each vote");
  assert.equal(await s.vote("10.0.0.1", votes, dev(1)), 5);
  assert.equal(count(db, "votes"), 10);
});

test("the limit starts again on the next UTC day", async () => {
  const clock = { t: Date.UTC(2027, 0, 5, 23, 59, 0) };
  const { s } = store(clock);
  assert.equal(await s.vote("10.0.0.1", parseVotes({ votes: [0, 1, 2, 3, 4, 5].map((i) => vote(i)) }), dev(1)), 5);
  clock.t += 2 * 60_000;
  assert.equal(await s.vote("10.0.0.1", parseVotes({ votes: [vote(6)] }), dev(1)), 1);
});

test("each phone has its own 5, also on the same network; it is not per network", async () => {
  const clock = { t: START };
  const { db, s } = store(clock);
  for (let p = 1; p <= 4; p++) assert.equal(await s.vote("10.0.0.1", parseVotes({ votes: [0, 1, 2, 3, 4, 5].map((i) => vote(i)) }), dev(p)), 5, `phone ${p}`);
  assert.equal(count(db, "votes"), 20);
});

test("old app versions without a code keep a per-network limit, as before", async () => {
  const clock = { t: START };
  const { s } = store(clock);
  assert.equal(NETWORK_DAILY, 100);
  const votes = parseVotes({ votes: Array.from({ length: 20 }, (_, i) => vote(i)) });
  assert.equal(await s.vote("10.0.0.1", votes, null), 20);
});

test("delete removes the day's counter, and the daily purge removes old days", async () => {
  const clock = { t: START };
  const { db, s } = store(clock);
  await s.vote("10.0.0.1", parseVotes({ votes: [vote(0)] }), dev(1));
  await s.vote("10.0.0.1", parseVotes({ votes: [vote(0)] }), dev(2));
  s.forget(dev(1));
  assert.deepEqual(db.all("SELECT who FROM quota").map((r) => r.who), [dev(2)]);
  clock.t += 2 * DAY;
  s.purge();
  assert.equal(count(db, "quota"), 0);
});

test("over HTTP: 202 with how many were taken, then 429 daily_limit with no row stored", async () => {
  const db = sqlite(":memory:");
  const server = createApp({ db });
  await new Promise((done) => server.listen(0, "127.0.0.1", done));
  const base = `http://127.0.0.1:${server.address().port}`;
  const post = (body) => fetch(`${base}/v1/votes`, { method: "POST", headers: { "content-type": "application/json" }, body: JSON.stringify(body) });
  try {
    let r = await post({ votes: [0, 1, 2, 3].map((i) => vote(i)), device: dev(1) });
    assert.equal(r.status, 202);
    assert.deepEqual(await r.json(), { ok: true, accepted: 4 });
    r = await post({ votes: [vote(4), vote(5)], device: dev(1) });
    assert.deepEqual(await r.json(), { ok: true, accepted: 1 });
    r = await post({ votes: [vote(6)], device: dev(1) });
    assert.equal(r.status, 429);
    assert.equal((await r.json()).error, "daily_limit");
    assert.ok(Number(r.headers.get("retry-after")) > 0);
    assert.equal(count(db, "votes"), 5);
  } finally {
    server.close();
    server.closeAllConnections();
    db.close();
  }
});

test("many requests from one phone at the same moment still store at most 5", async () => {
  const db = sqlite(":memory:");
  const server = createApp({ db });
  await new Promise((done) => server.listen(0, "127.0.0.1", done));
  const base = `http://127.0.0.1:${server.address().port}`;
  try {
    const all = await Promise.all(Array.from({ length: 12 }, (_, i) => fetch(`${base}/v1/votes`, {
      method: "POST", headers: { "content-type": "application/json" }, body: JSON.stringify({ votes: [vote(i)], device: dev(9) }),
    })));
    assert.equal(all.filter((r) => r.status === 202).length, 5);
    assert.equal(all.filter((r) => r.status === 429).length, 7);
    assert.equal(count(db, "votes"), 5);
  } finally {
    server.close();
    server.closeAllConnections();
    db.close();
  }
});
