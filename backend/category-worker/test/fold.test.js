// "Delete my shared data" keeps the community's knowledge without anything that points to the phone (Arif, 29 Dec
// 2026): the phone's votes become plain counts with no device, network, time, country or language, and its rows go.
import test from "node:test";
import assert from "node:assert/strict";
import { createHash } from "node:crypto";
import { VoteStore, RETENTION } from "../src/core/store.js";
import { FOLD_MIN_NETWORKS } from "../src/core/rules.js";
import { sqlite } from "../src/node/db.js";

const hashOf = (s) => createHash("sha256").update(s, "utf8").digest("hex");
const T1 = "<AMT> debited from a/c <ACCT> on <DATE> to vpa <UPI>. avl bal <AMT>";
const T2 = "<AMT> credited to a/c <ACCT> on <DATE> by <W>. avl bal <AMT>";
const me = hashOf("my phone");
const report = (template, to) => ({ sender: "HDFCBK", template, hash: hashOf(template), from: "promotions", to, country: "IN", locale: "en", app: "2026.12.29" });

function setup() {
  let now = 1_800_000_000_000;
  const db = sqlite(":memory:");
  const s = new VoteStore(db, { now: () => now });
  return { db, s, tick: (ms) => { now += ms; } };
}

test("the threshold for keeping a count is 3 networks", () => assert.equal(FOLD_MIN_NETWORKS, 3));

test("a format 3 or more networks reported keeps my vote as a plain count; my row goes", async () => {
  const { db, s } = setup();
  await s.reportFormats("10.0.1", me, "2026-12-29", [report(T1, "transactions")]);
  for (let i = 2; i <= 3; i++) await s.reportFormats(`10.0.${i}`, hashOf(`o${i}`), null, [report(T1, "transactions")]);
  s.forget(me);
  assert.deepEqual(s.mine(me), { reports: [], votes: [] });
  assert.equal(s.countFormats(), 2, "only the others' rows are left");
  const folded = db.all("SELECT * FROM folded").map((r) => ({ ...r }));
  assert.deepEqual(folded, [{ kind: "format", k1: "HDFCBK", k2: hashOf(T1), category: "transactions", n: 1 }]);
  assert.deepEqual(Object.keys(folded[0]).sort(), ["category", "k1", "k2", "kind", "n"], "no device, network, time, country or language");
  assert.equal(db.all("SELECT COUNT(*) AS n FROM templates WHERE hash = ?", hashOf(T1))[0].n, 1, "the masked template stays with its count");
  db.close();
});

test("a format fewer than 3 networks ever reported is deleted outright, template too", async () => {
  const { db, s } = setup();
  await s.reportFormats("10.0.1", me, null, [report(T2, "transactions")]);
  await s.reportFormats("10.0.2", hashOf("o2"), null, [report(T2, "transactions")]);
  s.forget(me);
  assert.equal(db.all("SELECT COUNT(*) AS n FROM folded")[0].n, 0);
  assert.equal(s.countFormats(), 1);
  db.close();
});

test("shop votes fold the same way, and a shop only I paid is deleted", async () => {
  const { db, s } = setup();
  await s.vote("10.0.1", [{ name: "swiggy", rail: "UPI", category: "food_dining" }, { name: "corner cafe", rail: "UPI", category: "food_dining" }], me);
  for (let i = 2; i <= 3; i++) await s.vote(`10.0.${i}`, [{ name: "swiggy", rail: "UPI", category: "food_dining" }], hashOf(`o${i}`));
  s.forget(me);
  assert.deepEqual(db.all("SELECT kind, k1, k2, category, n FROM folded").map((r) => ({ ...r })), [{ kind: "vendor", k1: "swiggy", k2: "UPI", category: "food_dining", n: 1 }]);
  assert.equal(db.all("SELECT COUNT(*) AS n FROM votes WHERE name = 'corner cafe'")[0].n, 0);
  db.close();
});

test("plain counts never change a format people are still voting on, so share, delete, share cannot stack votes", async () => {
  const { s } = setup();
  for (let i = 1; i <= 3; i++) await s.reportFormats(`10.0.${i}`, hashOf(`o${i}`), null, [report(T1, "transactions")]);
  // One network tries to tip it: vote, delete, vote again with a new code, over and over.
  for (let round = 0; round < 20; round++) {
    const code = hashOf(`cycle ${round}`);
    await s.reportFormats("10.9.9", code, null, [report(T1, "promotions")]);
    s.forget(code);
  }
  await s.reportFormats("10.9.9", hashOf("final"), null, [report(T1, "promotions")]);
  s.cachedFormats = null;
  const list = s.formats();
  const q = list.questions.find((r) => r[1] === hashOf(T1));
  assert.deepEqual(q[3], [["transactions", 3], ["promotions", 1]], "the 20 folded votes count for nothing while real votes exist");
  assert.equal(list.items.find((r) => r[1] === hashOf(T1))[2], "transactions");
});

test("when every live vote has gone, the plain counts keep the agreed category as everyone's starting one", async () => {
  const { s, tick } = setup();
  const phones = [1, 2, 3, 4].map((i) => hashOf(`p${i}`));
  for (const [i, d] of phones.entries()) await s.reportFormats(`10.0.${i + 1}`, d, null, [report(T1, "transactions")]);
  for (const d of phones) s.forget(d);
  s.cachedFormats = null;
  const list = s.formats();
  assert.equal(list.items.find((r) => r[1] === hashOf(T1))?.[2], "transactions");
  assert.equal(list.questions.some((r) => r[1] === hashOf(T1)), false, "nobody is asked about it");
  tick(RETENTION + 86_400_000);
  s.purge();
  assert.equal(s.formats().items.length, 1, "plain counts hold nothing personal, so the yearly purge leaves them");
});

test("plain counts with no majority, or fewer than 3, give no starting category", async () => {
  const { db, s } = setup();
  db.run("INSERT INTO folded (kind, k1, k2, category, n) VALUES ('format', 'HDFCBK', ?, 'transactions', 2)", hashOf(T1));
  db.run("INSERT INTO folded (kind, k1, k2, category, n) VALUES ('format', 'HDFCBK', ?, 'transactions', 3), ('format', 'HDFCBK', ?, 'promotions', 3)", hashOf(T2), hashOf(T2));
  assert.equal(s.formats().items.length, 0);
  db.close();
});

test("a phone sees nothing of its folded votes, and deleting twice is harmless", async () => {
  const { db, s } = setup();
  await s.reportFormats("10.0.1", me, null, [report(T1, "transactions")]);
  for (let i = 2; i <= 3; i++) await s.reportFormats(`10.0.${i}`, hashOf(`o${i}`), null, [report(T1, "transactions")]);
  s.forget(me);
  s.forget(me);
  assert.equal(db.all("SELECT n FROM folded")[0].n, 1, "counted once");
  assert.deepEqual(s.mine(me), { reports: [], votes: [] });
  db.close();
});

test("moving hosts carries the plain counts", async () => {
  const { db, s } = setup();
  await s.reportFormats("10.0.1", me, null, [report(T1, "transactions")]);
  for (let i = 2; i <= 3; i++) await s.reportFormats(`10.0.${i}`, hashOf(`o${i}`), null, [report(T1, "transactions")]);
  s.forget(me);
  const b = sqlite(":memory:");
  const to = new VoteStore(b);
  to.importPage(s.exportPage(0));
  to.importPage(s.exportPage(0));
  assert.deepEqual(b.all("SELECT kind, k1, k2, category, n FROM folded"), db.all("SELECT kind, k1, k2, category, n FROM folded"));
  db.close();
  b.close();
});
