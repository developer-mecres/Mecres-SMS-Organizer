// The whole HTTP behaviour, on web-standard Request and Response. A host supplies:
//   clientIp(request), limit(kind, key) -> Promise<boolean>, store { list(), vote(network, votes), exportPage(offset) },
//   cache { match(url) -> Response | undefined, put(url, response) }, adminToken (optional).
import { PRIVACY_HTML } from "./privacy.js";
import { MAX_BYTES, networksOf, parseVotes } from "./rules.js";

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

const ROUTES = { "/privacy": "GET", "/v1/categories": "GET", "/v1/votes": "POST", "/v1/admin/export": "GET" };

export async function handle(request, host) {
  try {
    return await route(request, host);
  } catch (e) {
    // The message of an internal error never reaches the caller, and nothing about the caller is logged.
    console.error("request failed", e?.name);
    return json(500, { error: "failed" });
  }
}

async function route(request, host) {
  const url = new URL(request.url);
  const method = Object.hasOwn(ROUTES, url.pathname) ? ROUTES[url.pathname] : null;
  if (!method) return json(404, { error: "not_found" });
  if (request.method !== method) return json(405, { error: "method" }, { allow: method });
  const network = networksOf(host.clientIp(request));
  if (!(await host.limit(method === "POST" ? "write" : "read", network.narrow))) return slowDown();

  if (url.pathname === "/privacy") {
    return new Response(PRIVACY_HTML, { headers: { "content-type": "text/html; charset=utf-8", "cache-control": "public, max-age=3600", ...SAFE } });
  }
  if (url.pathname === "/v1/categories") {
    // The whole list goes to everyone, so the service never learns which shop a phone asks about. One cache key,
    // whatever the query string, so a flood cannot go around the cache to the database.
    const key = `${url.origin}/v1/categories`;
    const hit = await host.cache.match(key);
    if (hit) return hit;
    const fresh = json(200, { items: await host.store.list() }, { "cache-control": "public, max-age=300" });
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
  let votes = null;
  try {
    votes = parseVotes(JSON.parse(text));
  } catch (e) {
    if (!(e instanceof SyntaxError)) throw e;
  }
  if (votes === null) return json(400, { error: "invalid" });
  if (votes.length) await host.store.vote(network.wide, votes);
  return json(202, { ok: true });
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
