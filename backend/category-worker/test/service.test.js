import test from "node:test";
import assert from "node:assert/strict";
import { VoteStore } from "../src/core/store.js";
import { DEVICE_DAILY } from "../src/core/rules.js";
import { sqlite } from "../src/node/db.js";
import { createApp } from "../src/node/server.js";

const TOKEN = "t".repeat(40);
import { createHash } from "node:crypto";

const phone = (ip) => createHash("sha256").update(`phone ${ip}`).digest("hex");
/** One phone's batch, as the app sends it: payload version 1, the phone's code. */
const vote = (ip = "x") => ({ v: 1, votes: [{ vendor: "Cafe Noir", rail: "UPI", category: "food_dining" }], device: phone(ip) });

async function service(options, run) {
  const db = sqlite(":memory:");
  const server = createApp({ db, adminToken: TOKEN, trustProxy: true, ...options });
  await new Promise((done) => server.listen(0, "127.0.0.1", done));
  const base = `http://127.0.0.1:${server.address().port}`;
  const post = (ip, body = vote(ip), type = "application/json") =>
    fetch(`${base}/v1/contributions`, { method: "POST", headers: { "content-type": type, "x-forwarded-for": ip }, body: typeof body === "string" ? body : JSON.stringify(body) });
  try {
    await run({ base, post, db });
  } finally {
    server.close();
    server.closeAllConnections();
    db.close();
  }
}

test("published once three networks agree, and moves to a new database whole", () =>
  service({}, async ({ base, post }) => {
    for (const ip of ["10.0.1.1", "10.0.2.1", "10.0.3.1"]) assert.equal((await post(ip)).status, 202);
    const list = await (await fetch(`${base}/v1/categories`)).json();
    assert.deepEqual(list.items, [["cafe noir", "UPI", "food_dining"]]);

    const page = await (await fetch(`${base}/v1/admin/export`, { headers: { authorization: `Bearer ${TOKEN}` } })).json();
    const copy = sqlite(":memory:");
    const moved = new VoteStore(copy);
    moved.importPage(page);
    moved.importPage(page);
    assert.equal(moved.count(), 3);
    assert.deepEqual(moved.list(), list.items);
    copy.close();
  }));

test("one network cannot make an entry alone", () =>
  service({}, async ({ base, post }) => {
    for (const ip of ["10.0.1.1", "10.0.1.2", "10.0.1.3"]) await post(ip);
    assert.deepEqual((await (await fetch(`${base}/v1/categories`)).json()).items, []);
  }));

test("abuse is refused", () =>
  service({}, async ({ base, post }) => {
    assert.equal((await post("10.0.0.1", "not json")).status, 400);
    assert.equal((await post("10.0.0.1", vote(), "text/plain")).status, 415);
    assert.equal((await post("10.0.0.1", "x".repeat(70_000))).status, 413);
    assert.equal((await fetch(`${base}/v1/contributions`, { method: "DELETE" })).status, 405);
    assert.equal((await fetch(`${base}/v1/admin/export`)).status, 404);
    assert.equal((await fetch(`${base}/v1/admin/export`, { headers: { authorization: "Bearer wrong" } })).status, 404);
    assert.equal((await fetch(`${base}/__proto__`)).status, 404);
    // One phone: its batch over the day's limit is refused (Arif, 30 Dec 2026: a limit per phone, not per network).
    let last;
    for (let i = 0; i <= DEVICE_DAILY; i++) last = (await post("10.9.9.9", vote("same phone"))).status;
    assert.equal(last, 429);
  }));

test("a full database drops old unconfirmed entries", async () => {
  const db = sqlite(":memory:");
  let now = 0;
  const store = new VoteStore(db, { now: () => now, maxRows: 2 });
  await store.vote("a", [{ name: "one", rail: "UPI", category: "other" }, { name: "two", rail: "UPI", category: "other" }]);
  now = 40 * 86_400_000;
  await store.vote("b", [{ name: "three", rail: "UPI", category: "other" }]);
  assert.equal(store.count(), 1);
  db.close();
});
