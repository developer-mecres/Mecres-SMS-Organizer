// Plain Node host, for an Azure or Oracle container or VM. Put it behind the provider's HTTPS load balancer.
//   DB_PATH, PORT, ADMIN_TOKEN, SIGNING_KEY (see scripts/make-signing-key.js), TRUST_PROXY=1 (read the client address the proxy adds),
//   SENTRY_DSN and SENTRY_ENVIRONMENT (error reports, see src/core/report.js; never sent while node --test runs).
import { createServer } from "node:http";
import { Readable } from "node:stream";
import { handle } from "../core/http.js";
import { VoteStore } from "../core/store.js";
import { signerFromJwk } from "../core/signing.js";
import { isMobileAsn } from "../core/rules.js";
import { reporter } from "../core/report.js";
import { sqlite } from "./db.js";
import { fixedWindow, ttlCache } from "./limits.js";

// asnOf(ip) -> network number (ASN) or null: the host's own lookup (for example a MaxMind GeoLite2 ASN database on
// Azure or Oracle). Without one every address counts as a fixed network, capped at 2 votes per item.
export function createApp({ db, adminToken, signingKey, syncIntervalHours = process.env.NODE_TEST_CONTEXT ? undefined : process.env.SYNC_INTERVAL_HOURS, trustProxy = false, now = Date.now, purgeEveryMillis = 86_400_000, asnOf = null, mobileAsns = process.env.MOBILE_ASNS, report = reporter({ dsn: process.env.NODE_TEST_CONTEXT ? undefined : process.env.SENTRY_DSN, environment: process.env.SENTRY_ENVIRONMENT || "production", runtime: "node" }) }) {
  const store = new VoteStore(db, { now });
  const capture = (e, c) => report.capture(e, c);
  // The daily purge of contributions older than a year: once at start, then on a timer that never keeps the process up.
  const purge = () => {
    try {
      store.purge();
    } catch (e) {
      console.error("purge failed", e?.name);
      void capture(e, { where: "purge" });
    }
  };
  purge();
  const timer = setInterval(purge, purgeEveryMillis);
  timer.unref?.();
  // Only a ceiling for everyone together per minute; contributions are limited per phone and per network a day.
  const limiters = { global: fixedWindow(1000) };
  const cache = ttlCache(300_000);
  const signer = signerFromJwk(signingKey, capture);
  const sign = signingKey ? async (text) => (await signer)?.(text) ?? null : undefined;

  const server = createServer(async (req, res) => {
    try {
      // The last entry is the one our own proxy added; earlier ones can be made up by the caller.
      const forwarded = trustProxy ? String(req.headers["x-forwarded-for"] || "").split(",").pop().trim().replace(/:\d+$/, (port) => (String(req.headers["x-forwarded-for"]).includes(".") ? "" : port)) : "";
      const ip = forwarded || req.socket.remoteAddress;
      const hasBody = req.method !== "GET" && req.method !== "HEAD";
      const request = new Request(new URL(req.url, "http://service"), { method: req.method, headers: req.headers, ...(hasBody ? { body: Readable.toWeb(req), duplex: "half" } : {}) });
      const isMobile = async () => isMobileAsn(asnOf ? await asnOf(ip) : null, mobileAsns);
      const response = await handle(request, { clientIp: () => ip, isMobile, limit: async (kind, key) => limiters[kind](key), store, cache, adminToken, sign, syncIntervalHours, report: capture });
      res.writeHead(response.status, Object.fromEntries(response.headers));
      res.end(Buffer.from(await response.arrayBuffer()));
    } catch (e) {
      console.error("request failed", e?.name);
      void capture(e, { where: "node_server" });
      if (!res.headersSent) res.writeHead(400);
      res.end();
    }
  });
  // Slow or idle connections are dropped, so a few callers cannot hold them all.
  server.requestTimeout = 10_000;
  server.headersTimeout = 5_000;
  server.keepAliveTimeout = 5_000;
  server.maxConnections = 1000;
  server.maxHeadersCount = 50;
  server.on("close", () => clearInterval(timer));
  return server;
}

if (process.argv[1] && import.meta.url.endsWith("/src/node/server.js") && process.argv[1].replaceAll("\\", "/").endsWith("src/node/server.js")) {
  createApp({ db: sqlite(process.env.DB_PATH || "categories.db"), adminToken: process.env.ADMIN_TOKEN, signingKey: process.env.SIGNING_KEY, trustProxy: process.env.TRUST_PROXY === "1" })
    .listen(Number(process.env.PORT || 8080));
}
