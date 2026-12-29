// Cloudflare adapter: rate limit bindings, the edge cache and one Durable Object holding the SQLite database.
import { DurableObject } from "cloudflare:workers";
import { handle } from "../core/http.js";
import { signerFromJwk } from "../core/signing.js";
import { isMobileAsn } from "../core/rules.js";
import { VoteStore } from "../core/store.js";
import { reporter } from "../core/report.js";

const LIMITERS = { read: "READ_LIMITER", write: "WRITE_LIMITER", global: "GLOBAL_LIMITER" };

// SENTRY_DSN (a secret) turns error reports on; SENTRY_ENVIRONMENT keeps staging off the production views.
let reports = null;
let reportsDsn;
function reporting(env) {
  if (reports === null || reportsDsn !== env.SENTRY_DSN) {
    reportsDsn = env.SENTRY_DSN;
    reports = reporter({ dsn: env.SENTRY_DSN, environment: env.SENTRY_ENVIRONMENT || "production", runtime: "cloudflare" });
  }
  return reports;
}

let signer = null;
let signerKey = null;
function signing(env) {
  if (!env.SIGNING_KEY) return undefined;
  if (signerKey !== env.SIGNING_KEY) {
    signerKey = env.SIGNING_KEY;
    signer = signerFromJwk(env.SIGNING_KEY, (e, c) => reporting(env).capture(e, c));
  }
  return async (text) => (await signer)?.(text) ?? null;
}

export default {
  // The daily cron in wrangler.toml: deletes contributions older than a year, even when nobody writes. No web address
  // can start it; only Cloudflare's scheduler calls this.
  scheduled(event, env, ctx) {
    const purge = Promise.resolve()
      .then(() => env.STORE.get(env.STORE.idFromName("all")).purge())
      .catch(async (e) => {
        console.error("purge failed", e?.name);
        await reporting(env).capture(e, { where: "purge" });
        // Still a failed run in Cloudflare's own cron log.
        throw e;
      });
    ctx.waitUntil(purge);
  },

  fetch(request, env, ctx) {
    const stub = () => env.STORE.get(env.STORE.idFromName("all"));
    return handle(request, {
      clientIp: (r) => r.headers.get("cf-connecting-ip"),
      // Cloudflare tells us the network number (ASN) of each request; MOBILE_ASNS can replace the default list.
      isMobile: (r) => isMobileAsn(r.cf?.asn, env.MOBILE_ASNS),
      limit: async (kind, key) => (await env[LIMITERS[kind]].limit({ key })).success,
      adminToken: env.ADMIN_TOKEN,
      sign: signing(env),
      // The response does not wait for Sentry.
      report: (e, c) => void ctx.waitUntil(reporting(env).capture(e, c)),
      store: {
        list: () => stub().list(),
        vote: (network, votes, device, consent, mobile) => stub().vote(network, votes, device, consent, mobile),
        exportPage: (offset) => stub().exportPage(offset),
        reportFormats: (network, device, consent, reports, mobile) => stub().reportFormats(network, device, consent, reports, mobile),
        formats: () => stub().formats(),
        mine: (device) => stub().mine(device),
        forget: (device) => stub().forget(device),
      },
      cache: {
        match: (url) => caches.default.match(url),
        put: (url, response) => ctx.waitUntil(caches.default.put(url, response)),
      },
    });
  },
};

export class Store extends DurableObject {
  constructor(ctx, env) {
    super(ctx, env);
    const sql = ctx.storage.sql;
    // transactionSync: the schema update is all or nothing. The constructor runs before the object takes any request.
    this.store = new VoteStore({
      run: (q, ...p) => void sql.exec(q, ...p),
      all: (q, ...p) => sql.exec(q, ...p).toArray(),
      transaction: (fn) => ctx.storage.transactionSync(fn),
    });
  }

  list() {
    return this.store.list();
  }

  vote(network, votes, device, consent, mobile) {
    return this.store.vote(network, votes, device, consent, mobile);
  }

  reportFormats(network, device, consent, reports, mobile) {
    return this.store.reportFormats(network, device, consent, reports, mobile);
  }

  formats() {
    return this.store.formats();
  }

  mine(device) {
    return this.store.mine(device);
  }

  forget(device) {
    return this.store.forget(device);
  }

  purge() {
    return this.store.purge();
  }

  exportPage(offset) {
    return this.store.exportPage(offset);
  }
}
