// Cloudflare adapter: rate limit bindings, the edge cache and one Durable Object holding the SQLite database.
import { DurableObject } from "cloudflare:workers";
import { handle } from "../core/http.js";
import { VoteStore } from "../core/store.js";

const LIMITERS = { read: "READ_LIMITER", write: "WRITE_LIMITER", global: "GLOBAL_LIMITER" };

export default {
  fetch(request, env, ctx) {
    const stub = () => env.STORE.get(env.STORE.idFromName("all"));
    return handle(request, {
      clientIp: (r) => r.headers.get("cf-connecting-ip"),
      limit: async (kind, key) => (await env[LIMITERS[kind]].limit({ key })).success,
      adminToken: env.ADMIN_TOKEN,
      store: {
        list: () => stub().list(),
        vote: (network, votes) => stub().vote(network, votes),
        exportPage: (offset) => stub().exportPage(offset),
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
    this.store = new VoteStore({ run: (q, ...p) => void sql.exec(q, ...p), all: (q, ...p) => sql.exec(q, ...p).toArray() });
  }

  list() {
    return this.store.list();
  }

  vote(network, votes) {
    return this.store.vote(network, votes);
  }

  exportPage(offset) {
    return this.store.exportPage(offset);
  }
}
