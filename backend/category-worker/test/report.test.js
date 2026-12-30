// Error reports to Sentry (repo rule: a caught error must still reach Sentry). Every test uses a fake fetch, so no
// test ever sends anything to a real Sentry project.
import test from "node:test";
import assert from "node:assert/strict";
import { parseDsn, reporter, scrub } from "../src/core/report.js";
import { handle } from "../src/core/http.js";
import { lazySigner, signerFromJwk } from "../src/core/signing.js";
import { createApp } from "../src/node/server.js";
import { sqlite } from "../src/node/db.js";

const DSN = "https://abc123@o1.ingest.sentry.io/4507";

function fakeFetch() {
  const calls = [];
  const f = async (url, init) => { calls.push({ url, init }); return new Response("{}"); };
  f.calls = calls;
  return f;
}

const parse = (body) => body.split("\n").map((l) => JSON.parse(l));

test("a DSN is read strictly; anything else turns reports off", () => {
  assert.equal(parseDsn(DSN).url, "https://o1.ingest.sentry.io/api/4507/envelope/?sentry_version=7&sentry_key=abc123");
  for (const bad of [undefined, "", "not a url", "http://abc@o1.ingest.sentry.io/4507", "https://o1.ingest.sentry.io/4507", "https://abc@o1.ingest.sentry.io/x"]) {
    assert.equal(parseDsn(bad), null, String(bad));
    assert.equal(reporter({ dsn: bad, fetch: fakeFetch() }).enabled, false);
  }
});

test("an error is sent as a Sentry envelope with its type, scrubbed message, stack, route and environment", async () => {
  const f = fakeFetch();
  const r = reporter({ dsn: DSN, fetch: f, environment: "test", runtime: "node" });
  const e = new TypeError("bad row for 919876543210 at 1735480000");
  await r.capture(e, { route: "/v1/contributions" });
  assert.equal(f.calls.length, 1);
  const [head, item, event] = parse(f.calls[0].init.body);
  assert.equal(head.dsn, "https://abc123@o1.ingest.sentry.io/4507");
  assert.equal(item.type, "event");
  assert.equal(event.environment, "test");
  assert.equal(event.tags.route, "/v1/contributions");
  assert.equal(event.tags.runtime, "node");
  assert.equal(event.exception.values[0].type, "TypeError");
  assert.equal(event.exception.values[0].value, "bad row for # at #");
  assert.ok(event.exception.values[0].stacktrace.frames.length > 0);
  assert.match(event.event_id, /^[0-9a-f]{32}$/);
});

test("long numbers are masked and messages are cut short", () => {
  assert.equal(scrub("card 4111111111111111 otp 123456 code 12"), "card # otp # code 12");
  assert.equal(scrub("x".repeat(1000)).length, 300);
  assert.equal(scrub(undefined), "");
});

test("no address, header or body of the caller is ever in a report", async () => {
  const f = fakeFetch();
  const r = reporter({ dsn: DSN, fetch: f });
  const failing = {
    clientIp: () => "203.0.113.77",
    limit: async () => true,
    store: { contribute: () => { throw new Error("db down"); }, list: () => [] },
    cache: { match: async () => undefined, put: () => {} },
    report: (e, c) => r.capture(e, c),
  };
  const res = await handle(new Request("https://x/v1/contributions", { method: "POST", headers: { "content-type": "application/json", cookie: "secret=1" }, body: JSON.stringify({ v: 1, votes: [{ vendor: "Cafe Noir", rail: "UPI", category: "food_dining" }], device: "a".repeat(64) }) }), failing);
  assert.equal(res.status, 500);
  assert.equal(f.calls.length, 1);
  const body = f.calls[0].init.body;
  for (const leak of ["203.0.113", "Cafe Noir", "secret=1", "cafe noir"]) assert.ok(!body.includes(leak), leak);
  assert.equal(parse(body)[2].tags.route, "/v1/contributions");
});

test("a made-up path is reported as other, never as sent", async () => {
  const f = fakeFetch();
  const r = reporter({ dsn: DSN, fetch: f });
  const host = { clientIp: () => { throw new Error("boom"); }, report: (e, c) => r.capture(e, c) };
  await handle(new Request("https://x/v1/categories?u=me@example.com"), host);
  assert.equal(parse(f.calls[0].init.body)[2].tags.route, "/v1/categories");
});

test("reports never throw, even when Sentry is down, and at most 30 go a minute", async () => {
  let t = 0;
  let n = 0;
  const r = reporter({ dsn: DSN, fetch: async () => { n++; throw new Error("offline"); }, now: () => t });
  for (let i = 0; i < 50; i++) await r.capture(new Error("x"));
  assert.equal(n, 30);
  t += 60_000;
  await r.capture(new Error("x"));
  assert.equal(n, 31);
});

test("a broken signing key is reported once and the service keeps running unsigned", async () => {
  const seen = [];
  const signer = await signerFromJwk("{not json", async (e, c) => seen.push(c.where));
  assert.equal(signer, null);
  assert.deepEqual(seen, ["signing_key"]);
});

test("the Node host reports a failed purge to Sentry and keeps serving", async () => {
  const seen = [];
  const report = { capture: async (e, c) => { seen.push(c.where); } };
  const real = sqlite(":memory:");
  // The schema is made as usual; only the purge's deletes fail, as on a full disk.
  const db = { ...real, run: (q, ...p) => { if (/^\s*DELETE/i.test(q)) throw new Error("disk full"); return real.run(q, ...p); } };
  const server = createApp({ db, report, purgeEveryMillis: 1e9 });
  assert.deepEqual(seen, ["purge"]);
  server.close();
  real.close();
});

test("the signing key is read only when a list is signed, and a broken one is reported each time", async () => {
  const seen = [];
  const sign = lazySigner("not json", (e, c) => seen.push(c.where));
  assert.equal(seen.length, 0, "nothing is started before a request needs it");
  assert.equal(await sign("a"), null);
  assert.equal(await sign("b"), null);
  assert.deepEqual(seen, ["signing_key", "signing_key"]);
});

test("a good key signs, also for many requests at once", async () => {
  const pair = await crypto.subtle.generateKey({ name: "ECDSA", namedCurve: "P-256" }, true, ["sign", "verify"]);
  const sign = lazySigner(JSON.stringify(await crypto.subtle.exportKey("jwk", pair.privateKey)));
  for (const signature of await Promise.all(["a", "a", "a"].map(sign))) {
    assert.ok(await crypto.subtle.verify({ name: "ECDSA", hash: "SHA-256" }, pair.publicKey, Buffer.from(signature, "base64"), new TextEncoder().encode("a")));
  }
});
