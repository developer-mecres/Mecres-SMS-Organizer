// Plain Node host, for an Azure or Oracle container or VM. Put it behind the provider's HTTPS load balancer.
//   DB_PATH, PORT, ADMIN_TOKEN, SIGNING_KEY (see scripts/make-signing-key.js), TRUST_PROXY=1 (read the client address the proxy adds).
import { createServer } from "node:http";
import { Readable } from "node:stream";
import { handle } from "../core/http.js";
import { VoteStore } from "../core/store.js";
import { signerFromJwk } from "../core/signing.js";
import { sqlite } from "./db.js";
import { fixedWindow, ttlCache } from "./limits.js";

export function createApp({ db, adminToken, signingKey, trustProxy = false, now = Date.now, purgeEveryMillis = 86_400_000 }) {
  const store = new VoteStore(db, { now });
  // The daily purge of contributions older than a year: once at start, then on a timer that never keeps the process up.
  const purge = () => {
    try {
      store.purge();
    } catch (e) {
      console.error("purge failed", e?.name);
    }
  };
  purge();
  const timer = setInterval(purge, purgeEveryMillis);
  timer.unref?.();
  const limiters = { read: fixedWindow(30), write: fixedWindow(10), global: fixedWindow(1000) };
  const cache = ttlCache(300_000);
  const signer = signerFromJwk(signingKey);
  const sign = signingKey ? async (text) => (await signer)?.(text) ?? null : undefined;

  const server = createServer(async (req, res) => {
    try {
      // The last entry is the one our own proxy added; earlier ones can be made up by the caller.
      const forwarded = trustProxy ? String(req.headers["x-forwarded-for"] || "").split(",").pop().trim().replace(/:\d+$/, (port) => (String(req.headers["x-forwarded-for"]).includes(".") ? "" : port)) : "";
      const ip = forwarded || req.socket.remoteAddress;
      const hasBody = req.method !== "GET" && req.method !== "HEAD";
      const request = new Request(new URL(req.url, "http://service"), { method: req.method, headers: req.headers, ...(hasBody ? { body: Readable.toWeb(req), duplex: "half" } : {}) });
      const response = await handle(request, { clientIp: () => ip, limit: async (kind, key) => limiters[kind](key), store, cache, adminToken, sign });
      res.writeHead(response.status, Object.fromEntries(response.headers));
      res.end(Buffer.from(await response.arrayBuffer()));
    } catch (e) {
      console.error("request failed", e?.name);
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
