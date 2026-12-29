import test from "node:test";
import assert from "node:assert/strict";
import { createHash, webcrypto } from "node:crypto";
import { VoteStore } from "../src/core/store.js";
import { MIN_FORMAT_VOTERS, parseReports, validTemplate } from "../src/core/rules.js";
import { signerFromJwk } from "../src/core/signing.js";
import { sqlite } from "../src/node/db.js";
import { createApp } from "../src/node/server.js";

const TOKEN = "t".repeat(40);
const TEMPLATE = "<AMT> debited from a/c <ACCT> on <DATE> to vpa <UPI>. avl bal <AMT>";
const hashOf = (s) => createHash("sha256").update(s, "utf8").digest("hex");
const SECRET = "A".repeat(43);
const DEVICE = hashOf(SECRET);
const report = (over = {}) => ({ sender: "HDFCBK", template: TEMPLATE, from: "promotions", to: "transactions", country: "IN", locale: "en", app: "2026.12.29", ...over });
const batch = (over = {}, extra = {}) => ({ reports: [report(over)], consent: "2026-12-29", device: DEVICE, ...extra });

async function keys() {
  const pair = await webcrypto.subtle.generateKey({ name: "ECDSA", namedCurve: "P-256" }, true, ["sign", "verify"]);
  return { jwk: JSON.stringify(await webcrypto.subtle.exportKey("jwk", pair.privateKey)), publicKey: pair.publicKey };
}

async function service(options, run) {
  const db = sqlite(":memory:");
  const server = createApp({ db, adminToken: TOKEN, trustProxy: true, ...options });
  await new Promise((done) => server.listen(0, "127.0.0.1", done));
  const base = `http://127.0.0.1:${server.address().port}`;
  const post = (path, ip, body) =>
    fetch(`${base}${path}`, { method: "POST", headers: { "content-type": "application/json", "x-forwarded-for": ip }, body: typeof body === "string" ? body : JSON.stringify(body) });
  try {
    await run({ base, post, db });
  } finally {
    server.close();
    server.closeAllConnections();
    db.close();
  }
}

test("a template is accepted only when it can hold nothing personal", () => {
  assert.equal(validTemplate(TEMPLATE), true);
  for (const bad of [
    "<AMT> debited from a/c 1234", // a digit
    "sent to rahul@okaxis", // an id
    "Sent To Rahul", // upper case outside placeholders
    "<NAME> debited from a/c", // a placeholder the app never writes
    "visit http now", // a link word
    "a b", // too short to be a format
    "debited ".repeat(100), // too long
    "debited from <W> \u0915\u0916 account", // another script
  ]) assert.equal(validTemplate(bad), false, bad);
});

test("reports are parsed strictly and unknown fields are dropped", () => {
  const parsed = parseReports(batch({ extra: "dropped", phone: "+919999999999" }));
  assert.equal(parsed.device, DEVICE);
  assert.deepEqual(Object.keys(parsed.reports[0]).sort(), ["app", "country", "from", "hash", "locale", "sender", "template", "to"]);
  assert.equal(parsed.reports[0].hash, hashOf(TEMPLATE));
  assert.equal(parseReports(batch({ from: "transactions" })).reports.length, 1, "a yes to the same category is a vote");
  assert.equal(parseReports(batch({ to: "secret" })), null, "unknown category");
  assert.equal(parseReports(batch({ sender: "+919876543210" })), null, "a phone number");
  assert.equal(parseReports(batch({ sender: "AB12345CD" })), null, "a number inside a name");
  assert.equal(parseReports(batch({ template: "<AMT> to 98765" })), null);
  assert.equal(parseReports({ reports: Array(21).fill(report()) }), null, "too many");
  assert.equal(parseReports({ ...batch(), device: "not-a-hash" }), null);
  assert.equal(parseReports({ reports: [] }), null);
});

test("a format is published only once enough different networks agree, and one network counts once", async () => {
  const { jwk, publicKey } = await keys();
  await service({ signingKey: jwk }, async ({ base, post }) => {
    // One network sending many times, from many devices, still counts once.
    for (let i = 0; i < 8; i++) assert.equal((await post("/v1/message-categories", "10.0.1.1", batch({}, { device: hashOf(`d${i}`) }))).status, 202);
    for (let n = 2; n < MIN_FORMAT_VOTERS; n++) await post("/v1/message-categories", `10.0.${n}.1`, batch());
    let list = await (await fetch(`${base}/v1/formats`)).json();
    assert.deepEqual(list.items, []);
    await post("/v1/message-categories", `10.0.${MIN_FORMAT_VOTERS}.1`, batch());

    const res = await fetch(`${base}/v1/formats?bust=${Date.now()}`);
    const text = await res.text();
    list = JSON.parse(text);
    // Answered from the cache made before the fifth vote, or the fresh list; both are signed.
    const signature = Buffer.from(res.headers.get("x-mecres-signature"), "base64");
    assert.equal(await webcrypto.subtle.verify({ name: "ECDSA", hash: "SHA-256" }, publicKey, signature, new TextEncoder().encode(text)), true);
    assert.ok(typeof list.version === "number");
  });
});

test("the published list follows the majority and never contains templates or devices", () => {
  const db = sqlite(":memory:");
  let now = 1_000_000;
  const store = new VoteStore(db, { now: () => now });
  return (async () => {
    const r = parseReports(batch()).reports;
    for (let n = 1; n <= MIN_FORMAT_VOTERS; n++) await store.reportFormats(`10.0.${n}`, n === 1 ? DEVICE : hashOf(`d${n}`), "2026-12-29", r);
    const poison = parseReports(batch({ to: "promotions", from: "transactions" })).reports;
    for (let n = 1; n <= MIN_FORMAT_VOTERS - 1; n++) await store.reportFormats(`10.9.${n}`, hashOf(`p${n}`), "2026-12-29", poison);
    now += 400_000; // past the cache
    const list = store.formats();
    assert.deepEqual(list.items, [["HDFCBK", hashOf(TEMPLATE), "transactions"]]);
    assert.ok(!JSON.stringify(list).includes(DEVICE));
    assert.ok(!JSON.stringify(list).includes("debited"));
    db.close();
  })();
});

test("a phone can see and delete everything it shared, and only that", async () => {
  await service({}, async ({ post }) => {
    await post("/v1/message-categories", "10.0.1.1", batch());
    await post("/v1/votes", "10.0.1.1", { votes: [{ vendor: "Cafe Noir", rail: "CARD", category: "food_dining" }], device: DEVICE, consent: "2026-12-29" });
    await post("/v1/message-categories", "10.0.2.1", batch({}, { device: hashOf("someone else") }));

    const mine = await (await post("/v1/mine", "10.0.1.1", { secret: SECRET })).json();
    assert.equal(mine.reports.length, 1);
    assert.equal(mine.votes.length, 1);
    assert.equal(mine.reports[0].template, TEMPLATE);

    assert.equal((await post("/v1/forget", "10.0.1.1", { secret: SECRET })).status, 200);
    const after = await (await post("/v1/mine", "10.0.1.1", { secret: SECRET })).json();
    assert.deepEqual(after, { reports: [], votes: [] });
    const other = await (await post("/v1/mine", "10.0.2.1", { secret: "B".repeat(43) })).json();
    assert.equal(other.reports.length, 0, "a wrong secret sees nothing");
    assert.equal((await post("/v1/forget", "10.0.1.1", { secret: "short" })).status, 400);
    // Sending the hash instead of the secret is refused: only the phone holds the secret.
    assert.equal((await post("/v1/forget", "10.0.1.1", { secret: DEVICE })).status, 400);
  });
});

test("the formats list is refused rather than served unsigned", async () => {
  await service({}, async ({ base }) => {
    assert.equal((await fetch(`${base}/v1/formats`)).status, 503);
  });
});

test("old contributions are deleted after the retention period", () => {
  const db = sqlite(":memory:");
  let now = 1_000_000_000_000;
  const store = new VoteStore(db, { now: () => now });
  return (async () => {
    await store.reportFormats("10.0.1", DEVICE, "2026-12-29", parseReports(batch()).reports);
    await store.vote("10.0.1", [{ name: "cafe noir", rail: "CARD", category: "food_dining" }], DEVICE, "2026-12-29");
    now += 366 * 86_400_000;
    store.expire();
    assert.equal(store.countFormats(), 0);
    assert.equal(store.count(), 0);
    assert.equal(db.all("SELECT COUNT(*) AS n FROM templates")[0].n, 0);
    db.close();
  })();
});

test("signing works with the key the setup script makes", async () => {
  const { jwk, publicKey } = await keys();
  const sign = await signerFromJwk(jwk);
  const sig = Buffer.from(await sign("hello"), "base64");
  assert.equal(sig.length, 64);
  assert.equal(await webcrypto.subtle.verify({ name: "ECDSA", hash: "SHA-256" }, publicKey, sig, new TextEncoder().encode("hello")), true);
  assert.equal(await signerFromJwk(""), null);
  assert.equal(await signerFromJwk("{not json"), null);
});

test("moving to another host carries the formats and the deletion link", () => {
  const a = sqlite(":memory:");
  const b = sqlite(":memory:");
  return (async () => {
    const from = new VoteStore(a);
    for (let n = 1; n <= MIN_FORMAT_VOTERS; n++) await from.reportFormats(`10.0.${n}`, n === 1 ? DEVICE : hashOf(`d${n}`), "2026-12-29", parseReports(batch()).reports);
    const to = new VoteStore(b);
    const page = from.exportPage(0);
    to.importPage(page);
    to.importPage(page);
    assert.equal(to.countFormats(), MIN_FORMAT_VOTERS);
    assert.equal(to.mine(DEVICE).reports.length, 1);
    a.close();
    b.close();
  })();
});

test("the privacy page explains message formats, deletion and the agreement threshold", async () => {
  await service({}, async ({ base }) => {
    const html = await (await fetch(`${base}/privacy`)).text();
    assert.match(html, /message format/i);
    assert.match(html, /Delete my shared data/);
    assert.match(html, new RegExp(`${MIN_FORMAT_VOTERS} different networks`));
  });
});

// ---- Schema updates must be safe when they run on the first request(s) after a deploy. ----

import { spawn } from "node:child_process";
import { mkdtempSync, rmSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { fileURLToPath } from "node:url";
import { MIGRATIONS } from "../src/core/migrations.js";

const columns = (db, table) => db.all(`PRAGMA table_info(${table})`).map((c) => c.name);

test("a schema update cut off half way is finished on the next start, not stuck", () => {
  const db = sqlite(":memory:");
  // An old database (step 1 only), then the first statement of step 2 as if the host died right after it.
  db.run("CREATE TABLE IF NOT EXISTS meta (key TEXT PRIMARY KEY, value TEXT NOT NULL)");
  for (const sql of MIGRATIONS[0]) db.run(sql);
  db.run("INSERT INTO meta (key, value) VALUES ('schema', '1')");
  db.run("INSERT INTO votes (name, rail, voter, category, at) VALUES ('cafe noir', 'CARD', 'v1', 'food_dining', 1)");
  db.run(MIGRATIONS[1][0]);
  const store = new VoteStore(db);
  assert.equal(store.meta("schema"), String(MIGRATIONS.length));
  assert.ok(columns(db, "votes").includes("device") && columns(db, "votes").includes("consent"));
  assert.equal(store.count(), 1, "old votes are kept");
  db.close();
});

test("a failing schema update changes nothing and can run again", () => {
  const real = sqlite(":memory:");
  let fail = true;
  const flaky = {
    ...real,
    run: (q, ...p) => {
      if (fail && q.startsWith("CREATE TABLE IF NOT EXISTS format_votes")) throw new Error("disk full");
      return real.run(q, ...p);
    },
  };
  assert.throws(() => new VoteStore(flaky));
  assert.equal(real.all("SELECT name FROM sqlite_master WHERE name = 'votes'").length, 0, "nothing of the failed update is kept");
  fail = false;
  const store = new VoteStore(flaky);
  assert.equal(store.meta("schema"), String(MIGRATIONS.length));
  real.close();
});

test("old code still works on a database the new code updated (safe rollback)", () => {
  const db = sqlite(":memory:");
  new VoteStore(db);
  // The old code's insert, as it shipped.
  db.run("INSERT INTO votes (name, rail, voter, category, at) VALUES (?, ?, ?, ?, ?)", "cafe noir", "CARD", "v1", "food_dining", 1);
  assert.equal(db.all("SELECT COUNT(*) AS n FROM votes")[0].n, 1);
  db.close();
});

test("several hosts starting at once on one database update it exactly once", async () => {
  const dir = mkdtempSync(join(tmpdir(), "migrate-"));
  const file = join(dir, "categories.db");
  // An old database with data, as it is live today.
  const old = sqlite(file);
  old.run("CREATE TABLE IF NOT EXISTS meta (key TEXT PRIMARY KEY, value TEXT NOT NULL)");
  for (const sql of MIGRATIONS[0]) old.run(sql);
  old.run("INSERT INTO meta (key, value) VALUES ('schema', '1')");
  old.run("INSERT INTO votes (name, rail, voter, category, at) VALUES ('cafe noir', 'CARD', 'v1', 'food_dining', 1)");
  old.close();
  const store = fileURLToPath(new URL("../src/core/store.js", import.meta.url));
  const dbjs = fileURLToPath(new URL("../src/node/db.js", import.meta.url));
  const script = `const { VoteStore } = await import(${JSON.stringify(store)}); const { sqlite } = await import(${JSON.stringify(dbjs)});
    const db = sqlite(${JSON.stringify(file)}); new VoteStore(db); db.close();`;
  const runs = Array.from({ length: 6 }, () => new Promise((done) => {
    const p = spawn(process.execPath, ["--input-type=module", "-e", script], { stdio: ["ignore", "ignore", "pipe"] });
    let err = "";
    p.stderr.on("data", (d) => (err += d));
    p.on("exit", (code) => done({ code, err }));
  }));
  const results = await Promise.all(runs);
  for (const r of results) assert.equal(r.code, 0, r.err);
  const db = sqlite(file);
  const store2 = new VoteStore(db);
  assert.equal(store2.meta("schema"), String(MIGRATIONS.length));
  assert.equal(store2.count(), 1);
  assert.ok(columns(db, "votes").includes("device"));
  db.close();
  rmSync(dir, { recursive: true, force: true });
});
