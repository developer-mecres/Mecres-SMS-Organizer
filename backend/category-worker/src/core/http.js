// The whole HTTP behaviour, on web-standard Request and Response. A host supplies:
//   clientIp(request), limit(kind, key) -> Promise<boolean>, store { list(), vote(network, votes), exportPage(offset) },
//   cache { match(url) -> Response | undefined, put(url, response) }, adminToken (optional),
//   sign(text) -> Promise<base64> (optional; without it /v1/formats is not served).
//   store also: reportFormats(network, device, consent, reports), formats(), mine(device), forget(device).
//   report(error, { route, where }) (optional): sends an internal error to Sentry, see report.js.
import { PRIVACY_HTML } from "./privacy.js";
import { MAX_BYTES, consentOf, deviceOf, deviceOfSecret, networksOf, parseReports, parseVotes } from "./rules.js";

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
  "/privacy": "GET", "/v1/categories": "GET", "/v1/votes": "POST", "/v1/admin/export": "GET",
  "/v1/formats": "GET", "/v1/message-categories": "POST", "/v1/mine": "POST", "/v1/forget": "POST",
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
  if (!(await host.limit(method === "POST" ? "write" : "read", network.narrow))) return slowDown();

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
    const body = JSON.stringify(formats ? await host.store.formats() : { items: await host.store.list() });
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
  if (Number(request.headers.get("content-length") || 0) > MAX_BYTES) return json(413, { error: "too_large" });
  // A ceiling on everyone together, so many addresses at once cannot fill the database quickly.
  if (!(await host.limit("global", "all"))) return slowDown();
  const text = await readLimited(request, MAX_BYTES);
  if (text === null) return json(413, { error: "too_large" });
  let body = null;
  try {
    body = JSON.parse(text);
  } catch (e) {
    if (!(e instanceof SyntaxError)) throw e;
  }
  if (url.pathname === "/v1/votes") {
    const votes = parseVotes(body);
    if (votes === null || (body.device !== undefined && deviceOf(body) === null)) return json(400, { error: "invalid" });
    if (!votes.length) return json(202, { ok: true, accepted: 0 });
    return taken(await host.store.vote(network.wide, votes, deviceOf(body), consentOf(body), mobile));
  }
  if (url.pathname === "/v1/message-categories") {
    const parsed = parseReports(body);
    if (parsed === null) return json(400, { error: "invalid" });
    return taken(await host.store.reportFormats(network.wide, parsed.device, parsed.consent, parsed.reports, mobile));
  }
  // /v1/mine and /v1/forget: the phone proves it is the one that shared by sending the secret behind its hash.
  const device = deviceOfSecret(body);
  if (device === null) return json(400, { error: "invalid" });
  if (url.pathname === "/v1/mine") return json(200, await host.store.mine(device));
  await host.store.forget(device);
  return json(200, { ok: true });
}

/**
 * The answer to a contribution: how many were taken, or 429 "daily_limit" when today's limit was already used, with
 * the seconds until the next UTC day. An older store that returns nothing took everything.
 */
function taken(accepted) {
  if (typeof accepted !== "number") return json(202, { ok: true });
  if (accepted > 0) return json(202, { ok: true, accepted });
  const now = Date.now();
  const wait = Math.max(1, Math.ceil((Math.floor(now / 86_400_000) * 86_400_000 + 86_400_000 - now) / 1000));
  return json(429, { error: "daily_limit" }, { "retry-after": String(wait) });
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
