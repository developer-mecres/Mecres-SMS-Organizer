// Community voting (Arif, 29 Dec 2026): open question for the first 3 votes, confirmed when 3 agree, a dispute with
// counts when someone disagrees, settled at a lead of 10, reopened when a run of recent votes disagrees.
import test from "node:test";
import assert from "node:assert/strict";
import { createHash } from "node:crypto";
import { VoteStore } from "../src/core/store.js";
import { CONFIRM_VOTES, RECENT, REOPEN_MIN, SETTLE_LEAD, parseReports, vendorKey, voteState } from "../src/core/rules.js";
const DAY = 86_400_000;
import { sqlite } from "../src/node/db.js";

const hashOf = (s) => createHash("sha256").update(s, "utf8").digest("hex");
const TEMPLATE = "<AMT> debited from a/c <ACCT> on <DATE> to vpa <UPI>. avl bal <AMT>";
const HASH = hashOf(TEMPLATE);
const NOW = 1_800_000_000_000;
const row = (category, n, recent = 0) => ({ category, n, recent });

// ---- The pure rule ----

test("the rule's numbers are Arif's", () => {
  assert.equal(CONFIRM_VOTES, 3);
  assert.equal(SETTLE_LEAD, 10);
  assert.equal(REOPEN_MIN, 3);
  assert.equal(RECENT, 90 * DAY);
});

test("fewer than 3 votes is an open question with no answer shown, whatever they said", () => {
  for (const rows of [[row("transactions", 1)], [row("transactions", 2)], [row("transactions", 1), row("promotions", 1)]]) {
    const s = voteState(rows);
    assert.equal(s.state, "open");
    assert.equal(s.category, null, "nothing to anchor on");
    assert.equal(s.counts, null, "no counts before 3 votes");
  }
});

test("3 who all agree confirm it: no more questions, and it is everyone's starting category", () => {
  const s = voteState([row("transactions", 3)]);
  assert.equal(s.state, "confirmed");
  assert.equal(s.category, "transactions");
  assert.equal(s.counts, null);
});

test("one who disagrees turns it into a dispute that shows the counts", () => {
  const s = voteState([row("transactions", 4), row("promotions", 1)]);
  assert.equal(s.state, "disputed");
  assert.deepEqual(s.counts, [["transactions", 4], ["promotions", 1]]);
  assert.equal(s.category, "transactions", "the majority stays the starting category while it is asked");
});

test("a dispute with no majority gives nobody a starting category", () => {
  const s = voteState([row("transactions", 3), row("promotions", 3)]);
  assert.equal(s.state, "disputed");
  assert.equal(s.category, null);
  const t = voteState([row("transactions", 2), row("promotions", 1)]);
  assert.equal(t.state, "disputed");
  assert.equal(t.category, null, "2 is not enough to be anyone's starting category");
});

test("a lead of 10 settles it, even with some who disagree", () => {
  assert.equal(voteState([row("transactions", 11), row("promotions", 2)]).state, "disputed", "lead of 9");
  const s = voteState([row("transactions", 12), row("promotions", 2)]);
  assert.equal(s.state, "settled");
  assert.equal(s.category, "transactions");
  assert.equal(s.counts, null);
});

test("a settled one reopens when 3 recent votes disagree and outnumber the recent votes for it", () => {
  // The bank changed what this format means: 3 networks said promotions lately, nobody lately said transactions.
  const s = voteState([row("transactions", 20, 0), row("promotions", 3, 3)]);
  assert.equal(s.state, "disputed", "asked again, even though the recent votes all agree");
  assert.equal(s.reopened, true);
  // While reopened only recent votes count, so the new answer leads.
  assert.equal(s.category, "promotions");
  assert.deepEqual(s.counts, [["promotions", 3]]);
});

test("two recent dissenters, or dissent the recent votes outweigh, does not reopen it", () => {
  assert.equal(voteState([row("transactions", 20, 0), row("promotions", 2, 2)]).state, "settled");
  assert.equal(voteState([row("transactions", 20, 4), row("promotions", 3, 3)]).state, "settled");
  assert.equal(voteState([row("transactions", 4, 4), row("promotions", 3, 3)]).reopened, false, "an ordinary dispute is not a reopening");
});

test("a reopened one settles again on the new answer once the new lead reaches 10", () => {
  const s = voteState([row("transactions", 20, 1), row("promotions", 12, 12)]);
  assert.equal(s.state, "settled");
  assert.equal(s.category, "promotions");
});

test("no rows, zero rows and junk rows are an open question, never a crash", () => {
  assert.equal(voteState([]).state, "open");
  assert.equal(voteState([row("transactions", 0)]).state, "open");
  assert.equal(voteState([{ category: "transactions", n: Number.NaN }]).state, "open");
});

test("the counts list is ordered by votes and cut at 4 categories", () => {
  const s = voteState(["personal", "transactions", "promotions", "services", "government"].map((c, i) => row(c, i + 1)));
  assert.equal(s.counts.length, 4);
  assert.deepEqual(s.counts.map((c) => c[1]), [5, 4, 3, 2]);
});

test("a vendor is published under a hash of its name and rail, never its name", () => {
  assert.equal(vendorKey("swiggy instamart", "UPI"), hashOf("swiggy instamart\nUPI"));
  assert.match(vendorKey("x y", "CARD"), /^[0-9a-f]{64}$/);
});

test("a yes to the community's category is a vote: from may equal to", () => {
  const parsed = parseReports({ reports: [{ sender: "HDFCBK", template: TEMPLATE, from: "transactions", to: "transactions" }], consent: "2026-12-29" });
  assert.equal(parsed.reports.length, 1);
});

// ---- The store ----

function store(now = () => NOW) {
  const db = sqlite(":memory:");
  return { db, s: new VoteStore(db, { now }) };
}
const net = (i) => `10.0.${i}`;
const dev = (i) => hashOf(`device ${i}`);
const report = (to, from = "promotions") => ({ sender: "HDFCBK", template: TEMPLATE, hash: HASH, from, to, country: "IN", locale: "en", app: "2026.12.29" });

test("one vote per network: a second phone on the same Wi-Fi replaces, it does not add", async () => {
  const { db, s } = store();
  await s.reportFormats(net(1), dev(1), "2026-12-29", [report("transactions")]);
  await s.reportFormats(net(1), dev(2), "2026-12-29", [report("transactions")]);
  assert.equal(s.countFormats(), 1);
  db.close();
});

test("one vote per phone: the same phone on another network moves its vote, it does not add one", async () => {
  const { db, s } = store();
  await s.reportFormats(net(1), dev(1), "2026-12-29", [report("transactions")]);
  await s.reportFormats(net(2), dev(1), "2026-12-29", [report("transactions")]);
  await s.reportFormats(net(3), dev(1), "2026-12-29", [report("promotions", "transactions")]);
  assert.equal(s.countFormats(), 1);
  assert.equal(db.all("SELECT category FROM format_votes")[0].category, "promotions", "its latest answer counts");
  db.close();
});

test("the same holds for shop votes", async () => {
  const { db, s } = store();
  await s.vote(net(1), [{ name: "swiggy", rail: "UPI", category: "food_dining" }], dev(1));
  await s.vote(net(2), [{ name: "swiggy", rail: "UPI", category: "groceries" }], dev(1));
  assert.equal(db.all("SELECT COUNT(*) AS n FROM votes")[0].n, 1);
  db.close();
});

test("the signed list carries questions: open without answers, disputed with counts, nothing for confirmed", async () => {
  const { db, s } = store();
  const other = "<AMT> credited to a/c <ACCT> on <DATE> by <W>. avl bal <AMT>";
  await s.reportFormats(net(1), dev(1), null, [report("transactions")]);
  for (let i = 2; i <= 4; i++) await s.reportFormats(net(i), dev(i), null, [{ ...report("transactions"), template: other, hash: hashOf(other) }]);
  await s.reportFormats(net(5), dev(5), null, [{ ...report("promotions", "transactions"), template: other, hash: hashOf(other) }]);
  for (let i = 6; i <= 8; i++) await s.reportFormats(net(i), dev(i), null, [{ ...report("services"), sender: "AIRTEL", template: other, hash: hashOf(other) }]);
  const list = s.formats();
  const q = new Map(list.questions.map((r) => [`${r[0]}|${r[1]}`, r]));
  assert.deepEqual(q.get(`HDFCBK|${HASH}`), ["HDFCBK", HASH, "open"], "one vote: asked, no answer shown");
  assert.deepEqual(q.get(`HDFCBK|${hashOf(other)}`), ["HDFCBK", hashOf(other), "disputed", [["transactions", 3], ["promotions", 1]]]);
  assert.equal(q.has(`AIRTEL|${hashOf(other)}`), false, "confirmed: nobody is asked");
  const items = new Map(list.items.map((r) => [`${r[0]}|${r[1]}`, r[2]]));
  assert.equal(items.get(`AIRTEL|${hashOf(other)}`), "services", "confirmed at 3");
  assert.equal(items.get(`HDFCBK|${hashOf(other)}`), "transactions", "a 3 to 1 majority is the starting category");
  assert.equal(items.has(`HDFCBK|${HASH}`), false, "one vote is nobody's starting category");
  db.close();
});

test("shop questions go out under the hash, and a confirmed shop is in the shop list", async () => {
  const { db, s } = store();
  await s.vote(net(1), [{ name: "corner cafe", rail: "UPI", category: "food_dining" }], dev(1));
  for (let i = 2; i <= 4; i++) await s.vote(net(i), [{ name: "swiggy", rail: "UPI", category: "food_dining" }], dev(i));
  const list = s.formats();
  const text = JSON.stringify(list);
  assert.equal(text.includes("corner cafe"), false, "a shop one person paid is never named");
  assert.deepEqual(list.vendorQuestions, [[vendorKey("corner cafe", "UPI"), "open"]]);
  assert.deepEqual(s.list(), [["swiggy", "UPI", "food_dining"]]);
  db.close();
});

test("a settled format reopens after a run of recent disagreement, and settles on the new answer", async () => {
  let now = NOW;
  const { db, s } = store(() => now);
  for (let i = 1; i <= 12; i++) await s.reportFormats(net(i), dev(i), null, [report("transactions")]);
  assert.equal(s.formats().questions.length, 0, "settled at a lead of 12");
  now += 200 * DAY;
  s.cachedFormats = null;
  for (let i = 20; i <= 22; i++) await s.reportFormats(net(i), dev(i), null, [report("promotions", "transactions")]);
  let list = s.formats();
  assert.equal(list.questions[0][2], "disputed", "reopened");
  for (let i = 23; i <= 31; i++) await s.reportFormats(net(i), dev(i), null, [report("promotions", "transactions")]);
  s.cachedFormats = null;
  list = s.formats();
  assert.equal(list.questions.length, 0);
  assert.equal(list.items.find((r) => r[1] === HASH)[2], "promotions");
  db.close();
});

test("votes arriving together from the same phone never leave two rows", async () => {
  const { db, s } = store();
  await Promise.all([1, 2, 3, 4, 5, 6].map((i) => s.reportFormats(net(i), dev(1), null, [report(i % 2 ? "transactions" : "services")])));
  assert.equal(s.countFormats(), 1);
  db.close();
});

test("the list stays quick with many formats", async () => {
  const { db, s } = store();
  db.run("BEGIN");
  for (let i = 0; i < 20_000; i++) {
    db.run("INSERT INTO format_votes (sender, hash, voter, device, category, from_category, at) VALUES (?, ?, ?, ?, ?, ?, ?)", "HDFCBK", hashOf(`t${i % 5000}`), `v${i}`, null, "transactions", "promotions", NOW);
  }
  db.run("COMMIT");
  const started = Date.now();
  const list = s.formats();
  assert.ok(Date.now() - started < 3000, `took ${Date.now() - started} ms`);
  assert.equal(list.items.length, 5000);
  db.close();
});
