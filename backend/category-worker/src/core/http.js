// The whole HTTP behaviour, on web-standard Request and Response. A host supplies:
//   clientIp(request), limit("global", key) -> Promise<boolean>, store { list(), contribute(batch), exportPage(offset) },
//   cache { match(url) -> Response | undefined, put(url, response) }, adminToken (optional),
//   sign(text) -> Promise<base64> (optional; without it /v1/formats is not served).
//   store also: formats(), mine(device), forget(device).
//   syncIntervalHours (optional): the owner's SYNC_INTERVAL_HOURS setting; how often phones sync, sent in the signed
//   /v1/formats list, and what the per-phone daily limit follows (rules.intervalOf, rules.dailyRequests).
// Contributions arrive only as one phone's batch at POST /v1/contributions (Arif, 30 Dec 2026), payload version
// [PAYLOAD_VERSION] in its "v" field; the answer carries the same "v". A later app can send v: 2 and this service can
// answer both while phones update.
//   report(error, { route, where }) (optional): sends an internal error to Sentry, see report.js.
import { PRIVACY_HTML } from "./privacy.js";
import { MAX_BATCH_BYTES, MAX_BYTES, PAYLOAD_VERSION, dailyRequests, deviceOfSecret, intervalOf, networksOf, parseContribution } from "./rules.js";

const SAFE = {
  "x-content-type-options": "nosniff",
  "strict-transport-security": "max-age=31536000",
  "referrer-policy": "no-referrer",
  "x-frame-options": "DENY",
  "content-security-policy": "default-src 'none'; style-src 'unsafe-inline'; frame-ancestors 'none'",
};

const json = (status, body, extra = {}) =>
  new Response(JSON.stringify(body), { status, headers: { "content-type": "application/json", "cache-control": "no-store", ...SAFE, ...extra } });
const slowDown = () => json(429, { error: "slow_down" }, { "retry-after": "60" });

const ROUTES = {
  "/privacy": "GET", "/v1/categories": "GET", "/v1/admin/export": "GET",
  "/v1/formats": "GET", "/v1/contributions": "POST", "/v1/mine": "POST", "/v1/forget": "POST",
};
const SIGNATURE = "x-mecres-signature";

export async function handle(request, host) {
  try {
    return await route(request, host);
  } catch (e) {
    // The message of an internal error never reaches the caller, and nothing about the caller is logged or reported.
    console.error("request failed", e?.name);
    await host.report?.(e, { route: routeOf(request), where: "request" });
    return json(500, { error: "failed" });
  }
}

/** The path when it is one of ours, so a report never carries a made-up address. */
function routeOf(request) {
  try {
    const path = new URL(request.url).pathname;
    return Object.hasOwn(ROUTES, path) ? path : "other";
  } catch {
    return "other";
  }
}

async function route(request, host) {
  const url = new URL(request.url);
  const method = Object.hasOwn(ROUTES, url.pathname) ? ROUTES[url.pathname] : null;
  if (!method) return json(404, { error: "not_found" });
  if (request.method !== method) return json(405, { error: "method" }, { allow: method });
  const ip = host.clientIp(request);
  const network = networksOf(ip);
  // A mobile carrier's shared IPv4 address (CGNAT): its phones are counted one by one, not capped per network.
  const mobile = typeof ip === "string" && !ip.includes(":") && (await host.isMobile?.(request, ip)) === true;
  // No per-address limit per minute (Arif, 30 Dec 2026): contributions are limited per phone and per network a day
  // (store.contribute); reads are served from the cache; and there is still a ceiling for everyone together below.

  if (url.pathname === "/privacy") {
    return new Response(PRIVACY_HTML, { headers: { "content-type": "text/html; charset=utf-8", "cache-control": "public, max-age=3600", ...SAFE } });
  }
  if (url.pathname === "/v1/categories" || url.pathname === "/v1/formats") {
    // The whole list goes to everyone, so the service never learns which shop or sender a phone asks about. One cache
    // key per list, whatever the query string, so a flood cannot go around the cache to the database.
    const formats = url.pathname === "/v1/formats";
    // Formats re-file people's messages, so an unsigned list is never served; the app would ignore it anyway.
    if (formats && !host.sign) return json(503, { error: "unsigned" });
    const key = `${url.origin}${url.pathname}`;
    const hit = await host.cache.match(key);
    if (hit) return hit;
    // The sync interval goes inside the signed list, so nobody between the service and the phone can change it.
    const body = JSON.stringify(formats ? { ...(await host.store.formats()), syncIntervalHours: intervalOf(host.syncIntervalHours) } : { items: await host.store.list() });
    const signature = host.sign ? await host.sign(body) : null;
    if (formats && !signature) return json(503, { error: "unsigned" });
    const fresh = new Response(body, {
      status: 200,
      headers: { "content-type": "application/json", "cache-control": "public, max-age=300", ...SAFE, ...(signature ? { [SIGNATURE]: signature } : {}) },
    });
    await host.cache.put(key, fresh.clone());
    return fresh;
  }
  if (url.pathname === "/v1/admin/export") {
    // Off unless the owner sets a long secret. A wrong or missing one looks like any unknown page.
    if (!(await sameSecret(request.headers.get("authorization"), host.adminToken))) return json(404, { error: "not_found" });
    const offset = Math.max(0, Number.parseInt(url.searchParams.get("offset") || "0", 10) || 0);
    return json(200, await host.store.exportPage(offset));
  }
  // A browser cannot send this type to another site without a preflight, which gets no permission here.
  if (!(request.headers.get("content-type") || "").startsWith("application/json")) return json(415, { error: "type" });
  const maxBytes = url.pathname === "/v1/contributions" ? MAX_BATCH_BYTES : MAX_BYTES;
  if (Number(request.headers.get("content-length") || 0) > maxBytes) return json(413, { error: "too_large" });
  // A ceiling on everyone together, so many addresses at once cannot fill the database quickly.
  if (!(await host.limit("global", "all"))) return slowDown();
  const text = await readLimited(request, maxBytes);
  if (text === null) return json(413, { error: "too_large" });
  let body = null;
  try {
    body = JSON.parse(text);
  } catch (e) {
    if (!(e instanceof SyntaxError)) throw e;
  }
  if (url.pathname === "/v1/contributions") {
    if (body?.v !== PAYLOAD_VERSION) return json(400, { v: PAYLOAD_VERSION, error: "version" });
    const batch = parseContribution(body);
    if (batch === null) return json(400, { v: PAYLOAD_VERSION, error: "invalid" });
    const r = await host.store.contribute({ network: network.wide, narrow: network.narrow, device: batch.device, consent: batch.consent, votes: batch.votes, reports: batch.reports, mobile, deviceDaily: dailyRequests(host.syncIntervalHours) });
    if (!r.ok) return dailyLimit(r.reason);
    return json(202, { v: PAYLOAD_VERSION, ok: true, accepted: { votes: r.votes, reports: r.reports }, rejected: batch.rejected });
  }
  // /v1/mine and /v1/forget: the phone proves it is the one that shared by sending the secret behind its hash.
  const device = deviceOfSecret(body);
  if (device === null) return json(400, { error: "invalid" });
  if (url.pathname === "/v1/mine") return json(200, await host.store.mine(device));
  await host.store.forget(device);
  return json(200, { ok: true });
}

/** Today's limit is used (the phone's or its network's): 429 with the seconds until the next UTC day. */
function dailyLimit(reason) {
  const now = Date.now();
  const wait = Math.max(1, Math.ceil((Math.floor(now / 86_400_000) * 86_400_000 + 86_400_000 - now) / 1000));
  return json(429, { v: PAYLOAD_VERSION, error: reason === "network_daily" ? "network_daily_limit" : "daily_limit" }, { "retry-after": String(wait) });
}

/** Compares digests, so the time taken says nothing about the secret. */
async function sameSecret(header, token) {
  if (!token || token.length < 32 || !header) return false;
  const digest = async (s) => new Uint8Array(await crypto.subtle.digest("SHA-256", new TextEncoder().encode(s)));
  const [a, b] = await Promise.all([digest(header), digest(`Bearer ${token}`)]);
  return a.reduce((diff, byte, i) => diff | (byte ^ b[i]), 0) === 0;
}

async function readLimited(request, max) {
  if (!request.body) return "";
  const chunks = [];
  let size = 0;
  for await (const chunk of request.body) {
    size += chunk.byteLength;
    if (size > max) return null;
    chunks.push(chunk);
  }
  return new Blob(chunks).text();
}
