// Every query, against a tiny database interface so any host can supply one:
//   db.run(sql, ...params), db.all(sql, ...params) -> rows, and db.transaction(fn) (all or nothing, write lock held).
import { MIGRATIONS } from "./migrations.js";
import { CODE_RAMP, DEVICE_DAILY, FOLD_MIN_NETWORKS, MIN_FORMAT_VOTERS, MIN_VOTERS, NETWORK_CAP, NETWORK_DAILY, RECENT, vendorKey, voteState } from "./rules.js";

const DAY = 86_400_000;
const MAX_ITEMS = 20_000;
/** When full, unconfirmed entries older than this make room, so junk cannot fill the database for good. */
const STALE = 30 * DAY;
const CACHE_MILLIS = 300_000;
/** Contributions older than this are deleted (privacy policy: "kept for one year"). */
export const RETENTION = 365 * DAY;
const MAX_FORMAT_ITEMS = 50_000;

export class VoteStore {
  constructor(db, { now = Date.now, maxRows = 200_000, limits = { device: DEVICE_DAILY, network: NETWORK_DAILY } } = {}) {
    this.db = db;
    this.now = now;
    this.limits = limits;
    this.maxRows = maxRows;
    this.cached = null;
    this.cachedFormats = null;
    this.expiredAt = 0;
    this.migrate();
  }

  /**
   * Brings the schema up to date. Safe on the first request after a deploy, whoever gets there first:
   * - it runs inside one transaction that holds the write lock from the start, so a second host (or process) starting
   *   at the same moment waits, then finds the work done, and a failure half way leaves the database as it was;
   * - every step can run again: tables and indexes say IF NOT EXISTS, and a column that is already there is skipped,
   *   so even a database left half updated by an older, non-transactional run is finished, not stuck.
   * On Cloudflare one Durable Object holds the database and runs this once, in its constructor, before any request.
   */
  migrate() {
    const apply = () => {
      this.db.run("CREATE TABLE IF NOT EXISTS meta (key TEXT PRIMARY KEY, value TEXT NOT NULL)");
      for (let i = Number(this.meta("schema") || 0); i < MIGRATIONS.length; i++) {
        for (const sql of MIGRATIONS[i]) this.runStep(sql);
        this.setMeta("schema", String(i + 1));
      }
    };
    if (typeof this.db.transaction === "function") this.db.transaction(apply);
    else apply();
  }

  runStep(sql) {
    try {
      this.db.run(sql);
    } catch (e) {
      // ALTER TABLE ... ADD COLUMN has no IF NOT EXISTS in SQLite: an existing column means the step was done.
      if (/^\s*ALTER TABLE \w+ ADD COLUMN/i.test(sql) && /duplicate column/i.test(String(e?.message))) return;
      throw e;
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

  /**
   * Who a vote is from (`voter`): the phone's device hash, or for old app versions without one, the salted network
   * hash, which also goes in `net`. [mobile] votes come from a mobile carrier's shared address and are counted per
   * phone, without the per-network cap.
   */
  async sender(network, device, mobile) {
    const net = await this.voterOf(network);
    return { who: device || net, net, mobile: device && mobile ? 1 : 0 };
  }

  noteCode(who, device, now) {
    if (device) this.db.run("INSERT INTO codes (who, first_at) VALUES (?, ?) ON CONFLICT (who) DO NOTHING", who, now);
  }

  /**
   * One phone's daily batch (Arif, 30 Dec 2026): admitted when the phone has sent fewer than [DEVICE_DAILY] requests
   * today (UTC) and its network address fewer than [NETWORK_DAILY]; then every vote and report in it is stored. The
   * check, the counts and the rows are one transaction, so requests arriving together cannot both pass. A refused
   * request changes nothing. Returns { ok, votes, reports } or { ok: false, reason: "device_daily" | "network_daily" }.
   * [network] counts agreement (wide); [narrow] is the address the flood cap counts.
   */
  async contribute({ network, narrow = network, device, consent = null, votes = [], reports = [], mobile = false, deviceDaily }) {
    // The service passes the limit for its current sync interval; anything else falls back to this store's own.
    const deviceLimit = Number.isInteger(deviceDaily) && deviceDaily > 0 ? deviceDaily : this.limits.device;
    const { who, net, mobile: m } = await this.sender(network, device, mobile);
    const flood = `n:${await this.voterOf(`flood|${narrow}`)}`;
    const now = this.now();
    this.expireDaily(now);
    this.makeRoom(now);
    let result = null;
    this.atomically(() => {
      const day = Math.floor(now / DAY);
      const used = (key) => {
        const row = this.db.all("SELECT day, n FROM quota WHERE who = ?", key)[0];
        return row && Number(row.day) === day ? Number(row.n) : 0;
      };
      const mine = device ? used(device) : 0;
      const theirs = used(flood);
      if (device && mine >= deviceLimit) { result = { ok: false, reason: "device_daily" }; return; }
      if (theirs >= this.limits.network) { result = { ok: false, reason: "network_daily" }; return; }
      const bump = (key, n) => this.db.run("INSERT INTO quota (who, day, n) VALUES (?, ?, ?) ON CONFLICT (who) DO UPDATE SET day = excluded.day, n = excluded.n", key, day, n + 1);
      if (device) bump(device, mine);
      bump(flood, theirs);
      const storedVotes = this.insertVotes(who, net, m, device, consent, votes, now);
      const storedReports = this.insertReports(who, net, m, device, consent, reports, now);
      this.noteCode(who, device, now);
      result = { ok: true, votes: storedVotes, reports: storedReports };
    });
    return result;
  }

  /** When the database is full, unconfirmed entries older than [STALE] make room, so junk cannot fill it for good. */
  makeRoom(now) {
    if (this.count() >= this.maxRows) {
      this.db.run("DELETE FROM votes WHERE at < ? AND (name, rail) IN (SELECT name, rail FROM votes GROUP BY name, rail HAVING COUNT(*) < ?)", now - STALE, MIN_VOTERS);
    }
    if (this.countFormats() >= this.maxRows) {
      this.db.run("DELETE FROM format_votes WHERE at < ? AND (sender, hash) IN (SELECT sender, hash FROM format_votes GROUP BY sender, hash HAVING COUNT(*) < ?)", now - STALE, MIN_FORMAT_VOTERS);
      this.dropOrphanTemplates();
    }
  }

  /** Stores votes (rows from parseContribution); returns how many votes the app sent were stored. Inside a transaction. */
  insertVotes(who, net, m, device, consent, votes, now) {
    let rows = this.count();
    const stored = new Set();
    for (const [i, v] of votes.entries()) {
      if (rows >= this.maxRows) break;
      // One vote per phone: the same phone on another network moves its vote instead of adding one.
      this.db.run(
        "INSERT INTO votes (name, rail, voter, net, category, at, device, consent, mobile) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?) ON CONFLICT (name, rail, voter) DO UPDATE SET net = excluded.net, category = excluded.category, at = excluded.at, device = excluded.device, consent = excluded.consent, mobile = excluded.mobile",
        v.name, v.rail, who, net, v.category, now, device, consent, m,
      );
      stored.add(v.entry ?? i);
      rows++;
    }
    return stored.size;
  }

  /** Stores format reports; one phone's latest choice per format counts once. Inside a transaction. */
  insertReports(who, net, m, device, consent, reports, now) {
    let rows = this.countFormats();
    let stored = 0;
    for (const r of reports) {
      if (rows >= this.maxRows) break;
      // One vote per phone: the same phone on another network moves its vote instead of adding one.
      this.db.run(
        "INSERT INTO format_votes (sender, hash, voter, net, device, category, from_category, country, locale, app, consent, at, mobile) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) ON CONFLICT (sender, hash, voter) DO UPDATE SET net = excluded.net, device = excluded.device, category = excluded.category, from_category = excluded.from_category, country = excluded.country, locale = excluded.locale, app = excluded.app, consent = excluded.consent, at = excluded.at, mobile = excluded.mobile",
        r.sender, r.hash, who, net, device, r.to, r.from, r.country, r.locale, r.app, consent, now, m,
      );
      this.db.run("INSERT INTO templates (hash, template, at) VALUES (?, ?, ?) ON CONFLICT (hash) DO NOTHING", r.hash, r.template, now);
      stored++;
      rows++;
    }
    return stored;
  }

  /**
   * Stores votes with no daily limit: for tests, imports and tools on this side. Requests from phones go through
   * [contribute]. Returns how many votes were stored.
   */
  async vote(network, votes, device = null, consent = null, mobile = false) {
    const { who, net, mobile: m } = await this.sender(network, device, mobile);
    const now = this.now();
    this.expireDaily(now);
    this.makeRoom(now);
    let stored = 0;
    this.atomically(() => {
      stored = this.insertVotes(who, net, m, device, consent, votes, now);
      this.noteCode(who, device, now);
    });
    return stored;
  }

  /** Runs [fn] all or nothing where the host can (the delete and insert of a moved vote belong together). */
  atomically(fn) {
    if (typeof this.db.transaction === "function") this.db.transaction(fn);
    else fn();
  }

  /** Rows for [voteState], grouped by [keys], from [table]. */
  stateRows(table, keys) {
    const k = keys.join(", ");
    // Which votes count (Arif, 29 Dec 2026): on a fixed network (home or office Wi-Fi), the newest [NETWORK_CAP] per
    // network per item; on a mobile carrier's shared address, every phone, once its code is [CODE_RAMP] old.
    const now = this.now();
    const rows = this.db.all(
      `SELECT ${k}, category, COUNT(*) AS n, SUM(CASE WHEN at > ? THEN 1 ELSE 0 END) AS recent, MAX(at) AS last FROM (
         SELECT t.*, c.first_at, ROW_NUMBER() OVER (PARTITION BY ${keys.map((x) => `t.${x}`).join(", ")}, COALESCE(t.net, t.voter), t.mobile ORDER BY t.at DESC, t.voter) AS rn
         FROM ${table} t LEFT JOIN codes c ON c.who = t.device
       ) WHERE (mobile = 0 AND rn <= ?) OR (mobile = 1 AND first_at IS NOT NULL AND first_at <= ?)
       GROUP BY ${k}, category ORDER BY ${k}`,
      now - RECENT, NETWORK_CAP, now - CODE_RAMP,
    );
    const groups = new Map();
    for (const r of rows) {
      const id = keys.map((key) => r[key]).join("\n");
      const g = groups.get(id) || { key: keys.map((key) => r[key]), rows: [], last: 0 };
      g.rows.push({ category: r.category, n: Number(r.n), recent: Number(r.recent) });
      g.last = Math.max(g.last, Number(r.last));
      groups.set(id, g);
    }
    // Items whose votes do not count yet (new codes on a mobile carrier) are still open questions.
    for (const r of this.db.all(`SELECT ${k}, MAX(at) AS last FROM ${table} GROUP BY ${k}`)) {
      const id = keys.map((key) => r[key]).join("\n");
      if (!groups.has(id)) groups.set(id, { key: keys.map((key) => r[key]), rows: [], last: Number(r.last) });
    }
    return [...groups.values()].map((g) => ({ ...g, ...voteState(g.rows) }));
  }

  /**
   * Starting categories from the plain counts of deleted votes, for formats or shops with no live vote left. They
   * never make a question and never count while anyone still votes on the same thing, so deleting and sharing again
   * with a new code cannot stack votes: those counts only matter once every live vote has gone.
   */
  foldedDefaults(kind, live) {
    const groups = new Map();
    for (const r of this.db.all("SELECT k1, k2, category, n FROM folded WHERE kind = ? ORDER BY k1, k2", kind)) {
      const id = `${r.k1}\n${r.k2}`;
      if (live.has(id)) continue;
      const g = groups.get(id) || { key: [r.k1, r.k2], rows: [] };
      g.rows.push({ category: r.category, n: Number(r.n), recent: 0 });
      groups.set(id, g);
    }
    return [...groups.values()].map((g) => ({ key: g.key, category: voteState(g.rows).category })).filter((g) => g.category);
  }

  list() {
    if (this.cached && this.now() - this.cached.at < CACHE_MILLIS) return this.cached.items;
    // A shop is named only once it has a starting category: at least 3 networks and more than half of them agree.
    const live = this.stateRows("votes", ["name", "rail"]);
    const folded = this.foldedDefaults("vendor", new Set(live.map((g) => g.key.join("\n"))));
    const items = [...live, ...folded].filter((g) => g.category).map((g) => [g.key[0], g.key[1], g.category]);
    this.cached = { at: this.now(), items: items.slice(0, MAX_ITEMS) };
    return this.cached.items;
  }

  /** One page of everything, for moving to another host. */
  exportPage(offset, limit = 5000) {
    return {
      salt: this.meta("salt") || null,
      votes: this.db.all("SELECT name, rail, voter, net, category, at, device, consent, mobile FROM votes ORDER BY name, rail, voter LIMIT ? OFFSET ?", limit, offset),
      formatVotes: this.db.all("SELECT sender, hash, voter, net, device, category, from_category, country, locale, app, consent, at, mobile FROM format_votes ORDER BY sender, hash, voter LIMIT ? OFFSET ?", limit, offset),
      codes: this.db.all("SELECT who, first_at FROM codes ORDER BY who LIMIT ? OFFSET ?", limit, offset),
      templates: this.db.all("SELECT hash, template, at FROM templates ORDER BY hash LIMIT ? OFFSET ?", limit, offset),
      folded: this.db.all("SELECT kind, k1, k2, category, n FROM folded ORDER BY kind, k1, k2, category LIMIT ? OFFSET ?", limit, offset),
    };
  }

  /** Loads an exported page. Running it again changes nothing. */
  importPage({ salt, votes = [], formatVotes = [], templates = [], folded = [], codes = [] }) {
    if (salt) this.setMeta("salt", salt);
    // An export made before 29 Dec 2026 has no `net`: its `voter` was the network, so it moves there for a device row.
    const keyOf = (r) => (r.net === undefined && r.device ? { voter: r.device, net: r.voter } : { voter: r.voter, net: r.net ?? null });
    for (const v of votes) {
      const k = keyOf(v);
      this.db.run(
        "INSERT INTO votes (name, rail, voter, net, category, at, device, consent, mobile) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?) ON CONFLICT (name, rail, voter) DO NOTHING",
        v.name, v.rail, k.voter, k.net, v.category, v.at, v.device ?? null, v.consent ?? null, v.mobile ? 1 : 0,
      );
    }
    for (const f of formatVotes) {
      const k = keyOf(f);
      this.db.run(
        "INSERT INTO format_votes (sender, hash, voter, net, device, category, from_category, country, locale, app, consent, at, mobile) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) ON CONFLICT (sender, hash, voter) DO NOTHING",
        f.sender, f.hash, k.voter, k.net, f.device ?? null, f.category, f.from_category, f.country ?? null, f.locale ?? null, f.app ?? null, f.consent ?? null, f.at, f.mobile ? 1 : 0,
      );
    }
    for (const c of codes) this.db.run("INSERT INTO codes (who, first_at) VALUES (?, ?) ON CONFLICT (who) DO NOTHING", c.who, c.first_at);
    for (const t of templates) this.db.run("INSERT INTO templates (hash, template, at) VALUES (?, ?, ?) ON CONFLICT (hash) DO NOTHING", t.hash, t.template, t.at);
    for (const f of folded) this.db.run("INSERT INTO folded (kind, k1, k2, category, n) VALUES (?, ?, ?, ?, ?) ON CONFLICT (kind, k1, k2, category) DO NOTHING", f.kind, f.k1, f.k2, f.category, f.n);
    this.cached = null;
    this.cachedFormats = null;
  }

  countFormats() {
    return Number(this.db.all("SELECT COUNT(*) AS n FROM format_votes")[0].n);
  }

  /** Stores format reports with no daily limit, like [vote]. Returns how many were stored. */
  async reportFormats(network, device, consent, reports, mobile = false) {
    const { who, net, mobile: m } = await this.sender(network, device, mobile);
    const now = this.now();
    this.expireDaily(now);
    this.makeRoom(now);
    let stored = 0;
    this.atomically(() => {
      stored = this.insertReports(who, net, m, device, consent, reports, now);
      this.noteCode(who, device, now);
    });
    return stored;
  }

  /**
   * The signed community list:
   * - items: [[sender, hash, category]], each format's starting category (see voteState);
   * - questions: [[sender, hash, "open"]] or [[sender, hash, "disputed", [[category, n]]]], formats to ask about;
   * - vendorQuestions: the same for shops, named by vendorKey(name, rail), never by name.
   * Confirmed and settled ones are not asked about. An open question carries no answer, so nobody is nudged.
   */
  formats() {
    if (this.cachedFormats && this.now() - this.cachedFormats.at < CACHE_MILLIS) return this.cachedFormats.list;
    const formats = this.stateRows("format_votes", ["sender", "hash"]);
    const vendors = this.stateRows("votes", ["name", "rail"]);
    const ask = (g) => g.state === "open" || g.state === "disputed";
    // Disputes first, then the most recently voted on, so a full list drops the stalest open questions.
    const byNeed = (a, b) => (b.state === "disputed") - (a.state === "disputed") || b.last - a.last;
    const question = (key, g) => (g.state === "disputed" ? [...key, "disputed", g.counts] : [...key, "open"]);
    const folded = this.foldedDefaults("format", new Set(formats.map((g) => g.key.join("\n"))));
    const items = [...formats, ...folded].filter((g) => g.category).map((g) => [g.key[0], g.key[1], g.category]).slice(0, MAX_FORMAT_ITEMS);
    const questions = formats.filter(ask).sort(byNeed).slice(0, MAX_FORMAT_ITEMS).map((g) => question(g.key, g));
    const vendorQuestions = vendors.filter(ask).sort(byNeed).slice(0, MAX_FORMAT_ITEMS).map((g) => question([vendorKey(g.key[0], g.key[1])], g));
    const version = [...formats, ...vendors].reduce((m, g) => Math.max(m, g.last), 0);
    const list = { version, items, questions, vendorQuestions };
    this.cachedFormats = { at: this.now(), list };
    return list;
  }

  /** Everything one phone shared (by the hash of its secret), for "see what I shared" and access requests. */
  mine(device) {
    return {
      reports: this.db.all(
        "SELECT f.sender, f.category AS \"to\", f.from_category AS \"from\", f.country, f.locale, f.app, f.consent, f.at, t.template FROM format_votes f LEFT JOIN templates t ON t.hash = f.hash WHERE f.device = ? ORDER BY f.at",
        device,
      ),
      votes: this.db.all("SELECT name, rail, category, consent, at FROM votes WHERE device = ? ORDER BY at", device),
    };
  }

  /**
   * "Delete my shared data" (Arif, 29 Dec 2026): every row one phone shared goes at once, for good. A vote on a format
   * or shop that at least [FOLD_MIN_NETWORKS] networks reported (live votes plus earlier plain counts) is first kept as a plain count (what, which
   * category, how many: no device, network, time, country or language); anything rarer goes without a trace.
   * Templates nobody else sent and no count needs go too. Running it twice changes nothing more.
   */
  forget(device) {
    this.atomically(() => {
      for (const r of this.db.all("SELECT sender, hash, category FROM format_votes WHERE device = ?", device)) {
        if (this.reach("format", "format_votes", "sender = ? AND hash = ?", r.sender, r.hash) >= FOLD_MIN_NETWORKS) this.fold("format", r.sender, r.hash, r.category);
      }
      for (const r of this.db.all("SELECT name, rail, category FROM votes WHERE device = ?", device)) {
        if (this.reach("vendor", "votes", "name = ? AND rail = ?", r.name, r.rail) >= FOLD_MIN_NETWORKS) this.fold("vendor", r.name, r.rail, r.category);
      }
      this.db.run("DELETE FROM format_votes WHERE device = ?", device);
      this.db.run("DELETE FROM votes WHERE device = ?", device);
      this.db.run("DELETE FROM codes WHERE who = ?", device);
      this.db.run("DELETE FROM quota WHERE who = ?", device);
      this.dropOrphanTemplates();
    });
    this.cached = null;
    this.cachedFormats = null;
  }

  /** How many networks reported a format or shop: its live votes plus the plain counts of earlier deletions. */
  reach(kind, table, where, k1, k2) {
    // Distinct networks, not phones: a format only one or two households ever saw stays too rare to keep.
    const live = Number(this.db.all(`SELECT COUNT(DISTINCT COALESCE(net, voter)) AS n FROM ${table} WHERE ${where}`, k1, k2)[0].n);
    const kept = Number(this.db.all("SELECT COALESCE(SUM(n), 0) AS n FROM folded WHERE kind = ? AND k1 = ? AND k2 = ?", kind, k1, k2)[0].n);
    return live + kept;
  }

  fold(kind, k1, k2, category) {
    this.db.run("INSERT INTO folded (kind, k1, k2, category, n) VALUES (?, ?, ?, ?, 1) ON CONFLICT (kind, k1, k2, category) DO UPDATE SET n = folded.n + 1", kind, k1, k2, category);
  }

  /** Deletes contributions older than [RETENTION]. */
  expire(now = this.now()) {
    this.purge(now);
  }

  /**
   * Deletes, for good, every contribution older than [RETENTION] and the templates nobody holds any more, then works
   * the published lists out again. Hosts call it on a schedule (Cloudflare: a daily cron; Node: a daily timer), so old
   * data goes even when nobody writes. Returns how many rows went. There is no soft delete anywhere: "Delete my shared
   * data" ([forget]) is immediate, so nothing waits here for a later purge.
   */
  purge(now = this.now()) {
    const cutoff = now - RETENTION;
    const formatVotes = Number(this.db.all("SELECT COUNT(*) AS n FROM format_votes WHERE at < ?", cutoff)[0].n);
    const votes = Number(this.db.all("SELECT COUNT(*) AS n FROM votes WHERE at < ?", cutoff)[0].n);
    this.atomically(() => {
      this.db.run("DELETE FROM format_votes WHERE at < ?", cutoff);
      this.db.run("DELETE FROM votes WHERE at < ?", cutoff);
      this.db.run("DELETE FROM codes WHERE who NOT IN (SELECT device FROM format_votes WHERE device IS NOT NULL) AND who NOT IN (SELECT device FROM votes WHERE device IS NOT NULL)");
      // Only today's count is needed for the daily limit.
      this.db.run("DELETE FROM quota WHERE day < ?", Math.floor(now / DAY));
      this.dropOrphanTemplates();
    });
    this.expiredAt = now;
    this.cached = null;
    this.cachedFormats = null;
    return { formatVotes, votes };
  }

  expireDaily(now) {
    if (now - this.expiredAt >= DAY) this.expire(now);
  }

  dropOrphanTemplates() {
    this.db.run("DELETE FROM templates WHERE hash NOT IN (SELECT hash FROM format_votes) AND hash NOT IN (SELECT k2 FROM folded WHERE kind = 'format')");
  }
}
