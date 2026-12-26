// Every query, against a tiny database interface so any host can supply one:
//   db.run(sql, ...params)  and  db.all(sql, ...params) -> rows
import { MIGRATIONS } from "./migrations.js";
import { MIN_VOTERS, consensus } from "./rules.js";

const DAY = 86_400_000;
const PER_VOTER_PER_DAY = 100;
const MAX_ITEMS = 20_000;
/** When full, unconfirmed entries older than this make room, so junk cannot fill the database for good. */
const STALE = 30 * DAY;
const CACHE_MILLIS = 300_000;

export class VoteStore {
  constructor(db, { now = Date.now, maxRows = 200_000 } = {}) {
    this.db = db;
    this.now = now;
    this.maxRows = maxRows;
    this.cached = null;
    this.migrate();
  }

  migrate() {
    this.db.run("CREATE TABLE IF NOT EXISTS meta (key TEXT PRIMARY KEY, value TEXT NOT NULL)");
    for (let i = Number(this.meta("schema") || 0); i < MIGRATIONS.length; i++) {
      for (const sql of MIGRATIONS[i]) this.db.run(sql);
      this.setMeta("schema", String(i + 1));
    }
  }

  meta(key) {
    return this.db.all("SELECT value FROM meta WHERE key = ?", key)[0]?.value;
  }

  setMeta(key, value) {
    this.db.run("INSERT INTO meta (key, value) VALUES (?, ?) ON CONFLICT (key) DO UPDATE SET value = excluded.value", key, value);
  }

  /** A voter is a salted hash of the network; no address is kept. */
  async voterOf(network) {
    if (!this.meta("salt")) this.setMeta("salt", crypto.randomUUID());
    const hash = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(`${this.meta("salt")}|${network}`));
    return [...new Uint8Array(hash)].map((b) => b.toString(16).padStart(2, "0")).join("");
  }

  count(where = "", ...params) {
    return Number(this.db.all(`SELECT COUNT(*) AS n FROM votes ${where}`, ...params)[0].n);
  }

  async vote(network, votes) {
    const voter = await this.voterOf(network);
    const now = this.now();
    let used = this.count("WHERE voter = ? AND at > ?", voter, now - DAY);
    let rows = this.count();
    if (rows >= this.maxRows) {
      this.db.run("DELETE FROM votes WHERE at < ? AND (name, rail) IN (SELECT name, rail FROM votes GROUP BY name, rail HAVING COUNT(*) < ?)", now - STALE, MIN_VOTERS);
      rows = this.count();
    }
    for (const v of votes) {
      if (used >= PER_VOTER_PER_DAY || rows >= this.maxRows) break;
      this.db.run(
        "INSERT INTO votes (name, rail, voter, category, at) VALUES (?, ?, ?, ?, ?) ON CONFLICT (name, rail, voter) DO UPDATE SET category = excluded.category, at = excluded.at",
        v.name, v.rail, voter, v.category, now,
      );
      used++;
      rows++;
    }
  }

  list() {
    if (this.cached && this.now() - this.cached.at < CACHE_MILLIS) return this.cached.items;
    // Names fewer networks than the threshold know are never read out.
    const rows = this.db.all(
      "SELECT name, rail, category, COUNT(*) AS voters FROM votes WHERE (name, rail) IN (SELECT name, rail FROM votes GROUP BY name, rail HAVING COUNT(*) >= ?) GROUP BY name, rail, category",
      MIN_VOTERS,
    );
    this.cached = { at: this.now(), items: consensus(rows.map((r) => ({ ...r, voters: Number(r.voters) }))).slice(0, MAX_ITEMS) };
    return this.cached.items;
  }

  /** One page of everything, for moving to another host. */
  exportPage(offset, limit = 5000) {
    return {
      salt: this.meta("salt") || null,
      votes: this.db.all("SELECT name, rail, voter, category, at FROM votes ORDER BY name, rail, voter LIMIT ? OFFSET ?", limit, offset),
    };
  }

  /** Loads an exported page. Running it again changes nothing. */
  importPage({ salt, votes }) {
    if (salt) this.setMeta("salt", salt);
    for (const v of votes) {
      this.db.run("INSERT INTO votes (name, rail, voter, category, at) VALUES (?, ?, ?, ?, ?) ON CONFLICT (name, rail, voter) DO NOTHING", v.name, v.rail, v.voter, v.category, v.at);
    }
    this.cached = null;
  }
}
