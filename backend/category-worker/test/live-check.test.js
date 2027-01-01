// The post-deploy check itself, run against a local Node host, so the script is known to work before it is used on
// the live service. Nothing here leaves this machine.
import test from "node:test";
import assert from "node:assert/strict";
import { mkdtempSync, mkdirSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { createApp } from "../src/node/server.js";
import { sqlite } from "../src/node/db.js";
import { liveCheck, publicKeyFromGradle } from "../scripts/live-check.js";

async function keys() {
  const pair = await crypto.subtle.generateKey({ name: "ECDSA", namedCurve: "P-256" }, true, ["sign", "verify"]);
  return {
    jwk: JSON.stringify(await crypto.subtle.exportKey("jwk", pair.privateKey)),
    spki: Buffer.from(await crypto.subtle.exportKey("spki", pair.publicKey)).toString("base64"),
  };
}

async function serve(signingKey) {
  const db = sqlite(":memory:");
  const server = createApp({ db, signingKey, adminToken: "a".repeat(40) });
  await new Promise((r) => server.listen(0, "127.0.0.1", r));
  return { base: `http://127.0.0.1:${server.address().port}`, close: () => { server.close(); db.close(); }, db };
}

test("every check passes against a healthy service and leaves no test data behind", async () => {
  const k = await keys();
  const s = await serve(k.jwk);
  try {
    const results = await liveCheck(s.base, { publicKey: k.spki });
    assert.deepEqual(results.filter((r) => !r.ok), []);
    assert.equal(results.length, 9);
    assert.equal(Number(s.db.all("SELECT COUNT(*) AS n FROM votes")[0].n), 0);
    assert.equal(Number(s.db.all("SELECT COUNT(*) AS n FROM format_votes")[0].n), 0);
  } finally {
    s.close();
  }
});

test("a list signed with another key fails the signature check", async () => {
  const k = await keys();
  const other = await keys();
  const s = await serve(k.jwk);
  try {
    const results = await liveCheck(s.base, { publicKey: other.spki });
    assert.deepEqual(results.filter((r) => !r.ok).map((r) => r.name), ["formats list is signed by the app's key and sets the sync interval"]);
  } finally {
    s.close();
  }
});

test("the public key is read from gradle.properties when not given", () => {
  const home = mkdtempSync(join(tmpdir(), "home-"));
  mkdirSync(join(home, ".gradle"));
  writeFileSync(join(home, ".gradle", "gradle.properties"), "org.gradle.jvmargs=-Xmx2g\nmecresSmsCommunityPublicKey=MFkwEwYH\n");
  assert.equal(publicKeyFromGradle(home), "MFkwEwYH");
  assert.equal(publicKeyFromGradle(join(home, "missing")), null);
});
