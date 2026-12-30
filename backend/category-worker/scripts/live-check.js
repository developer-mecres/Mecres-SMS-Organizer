// End-to-end check of a deployed service: every route the app uses, the signature on the formats list, the refusal
// of categories that are never shared, and the delete. It sends one batch (one vote and one format report) under a
// fresh random code, with a made-up sender and shop that no real phone sends, then deletes them through /v1/forget and
// checks they are gone, so nothing of it stays. Run after every deploy:
//   node scripts/live-check.js https://sms-categories.mecres.com
// The public key is read from MECRES_PUBLIC_KEY, else from mecresSmsCommunityPublicKey in ~/.gradle/gradle.properties.
import { createHash, randomBytes } from "node:crypto";
import { readFileSync } from "node:fs";
import { homedir } from "node:os";
import { join } from "node:path";

const SENDER = "ZZCHEK";
const TEMPLATE = "<AMT> debited from a/c <ACCT> on <DATE> to vpa <UPI>. avl bal <AMT>";
const SAFE_HEADERS = ["x-content-type-options", "strict-transport-security", "referrer-policy", "content-security-policy"];

export function publicKeyFromGradle(home = homedir()) {
  try {
    const text = readFileSync(join(home, ".gradle", "gradle.properties"), "utf8");
    return /^\s*mecresSmsCommunityPublicKey\s*=\s*(\S+)/m.exec(text)?.[1] ?? null;
  } catch {
    return null;
  }
}

async function verify(publicKeyBase64, body, signatureBase64) {
  const key = await crypto.subtle.importKey("spki", Buffer.from(publicKeyBase64, "base64"), { name: "ECDSA", namedCurve: "P-256" }, false, ["verify"]);
  return crypto.subtle.verify({ name: "ECDSA", hash: "SHA-256" }, key, Buffer.from(signatureBase64, "base64"), new TextEncoder().encode(body));
}

/** Runs every check against [base]; returns [{ name, ok, detail }]. Never throws. */
export async function liveCheck(base, { publicKey = process.env.MECRES_PUBLIC_KEY || publicKeyFromGradle(), fetch: f = globalThis.fetch } = {}) {
  const results = [];
  const check = async (name, fn) => {
    try {
      const detail = await fn();
      results.push({ name, ok: true, detail: detail ?? "" });
    } catch (e) {
      results.push({ name, ok: false, detail: e?.message ?? String(e) });
    }
  };
  const must = (cond, why) => { if (!cond) throw new Error(why); };
  const post = (path, body) => f(`${base}${path}`, { method: "POST", headers: { "content-type": "application/json" }, body: JSON.stringify(body) });
  const secret = randomBytes(32).toString("base64url");
  const device = createHash("sha256").update(secret).digest("hex");
  // Letters only: a name with five or more digits is refused, as it could be a phone or account number.
  const shop = `zz mecres live check ${randomBytes(4).toString("hex").replace(/[0-9]/g, (d) => "ghijklmnop"[d])}`;

  await check("privacy page", async () => {
    const r = await f(`${base}/privacy`);
    must(r.status === 200 && (r.headers.get("content-type") || "").startsWith("text/html"), `status ${r.status}`);
    for (const h of SAFE_HEADERS) must(r.headers.get(h), `missing ${h}`);
  });
  await check("shop categories list", async () => {
    const r = await f(`${base}/v1/categories`);
    must(r.status === 200, `status ${r.status}`);
    const items = (await r.json()).items;
    must(Array.isArray(items), "no items");
    return `${items.length} items, cache-control ${r.headers.get("cache-control")}`;
  });
  await check("formats list is signed by the app's key and sets the sync interval", async () => {
    const r = await f(`${base}/v1/formats`);
    must(r.status === 200, `status ${r.status}`);
    const body = await r.text();
    const sig = r.headers.get("x-mecres-signature");
    must(sig, "no signature");
    must(publicKey, "no public key (MECRES_PUBLIC_KEY or ~/.gradle/gradle.properties)");
    must(await verify(publicKey, body, sig), "signature does not match the app's public key");
    const list = JSON.parse(body);
    must(Number.isInteger(list.syncIntervalHours) && list.syncIntervalHours >= 1 && list.syncIntervalHours <= 24, `sync interval ${list.syncIntervalHours}`);
    return `version ${list.version}, ${list.items?.length ?? 0} formats, ${list.questions?.length ?? 0} questions, sync every ${list.syncIntervalHours} h`;
  });
  // One batch, as the app sends it (Arif, 30 Dec 2026): uses 1 of this test code's 5 requests for today.
  let answer = null;
  await check("one batch is accepted (payload version 1)", async () => {
    const r = await post("/v1/contributions", {
      v: 1, device, consent: "2026-12-30",
      votes: ["housing", "income", "transfer", "ignore"].map((category) => ({ vendor: shop, rail: "UPI", category })),
      reports: [{ sender: SENDER, template: TEMPLATE, from: "promotions", to: "transactions", country: "IN", locale: "en", app: "2026.12.30" }],
    });
    must(r.status === 202, `status ${r.status}`);
    answer = await r.json();
    must(answer.v === 1, "answer has no payload version");
  });
  await check("new spending categories and the format report are stored", async () => {
    must(answer?.accepted?.votes === 1 && answer?.accepted?.reports === 1, `accepted ${JSON.stringify(answer?.accepted)}`);
  });
  await check("income, transfer and ignore are refused", async () => {
    must(JSON.stringify(answer?.rejected?.votes) === "[1,2,3]", `rejected ${JSON.stringify(answer?.rejected)}`);
  });
  await check("What I've shared shows both test items", async () => {
    const mine = await (await post("/v1/mine", { secret })).json();
    must(mine.votes?.some((v) => v.name === shop && v.category === "housing"), "test vote missing");
    must(mine.reports?.some((x) => x.sender === SENDER), "test report missing");
  });
  await check("delete removes everything of the test code", async () => {
    const r = await post("/v1/forget", { secret });
    must(r.status === 200, `status ${r.status}`);
    const mine = await (await post("/v1/mine", { secret })).json();
    must(mine.votes?.length === 0 && mine.reports?.length === 0, "still there after delete");
  });
  await check("unknown pages and wrong methods are refused", async () => {
    must((await f(`${base}/v1/nothing`)).status === 404, "unknown page not 404");
    must((await f(`${base}/v1/contributions`)).status === 405, "GET /v1/contributions not 405");
    must((await post("/v1/votes", { votes: [] })).status === 404, "the old /v1/votes still answers");
    must((await f(`${base}/v1/admin/export`)).status === 404, "export open without a token");
  });
  return results;
}

if (process.argv[1]?.replaceAll("\\", "/").endsWith("scripts/live-check.js")) {
  const base = (process.argv[2] || "https://sms-categories.mecres.com").replace(/\/+$/, "");
  const results = await liveCheck(base);
  for (const r of results) console.log(`${r.ok ? "PASS" : "FAIL"}  ${r.name}${r.detail ? `: ${r.detail}` : ""}`);
  const failed = results.filter((r) => !r.ok).length;
  console.log(failed ? `\n${failed} of ${results.length} checks failed` : `\nAll ${results.length} checks passed`);
  process.exitCode = failed ? 1 : 0;
}
