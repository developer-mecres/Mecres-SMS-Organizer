// Pure rules: what is accepted and what is published. No I/O, so they are unit tested with node.
// Spending categories only (app ids 1-9 and 12-24). Income, transfers and ignored items are never sent.
export const CATEGORIES = ["food_dining", "groceries", "shopping", "transport", "bills", "entertainment", "health", "travel", "other",
  "housing", "loans_emi", "insurance", "education", "children", "gifts_donations", "taxes_fees", "cash_atm",
  "personal_care", "fitness", "pets", "business", "investment"];
export const RAILS = ["UPI", "IMPS", "NEFT", "CARD", "OTHER"];
export const MAX_VOTES = 20;
/**
 * How often, in hours, the app sends what is queued and downloads the community's updates (Arif, 30 Dec 2026: every 4
 * hours for now, back to 24 when adoption grows). The owner changes it with the SYNC_INTERVAL_HOURS setting, with no
 * app update: the app reads it from the signed /v1/formats list. Kept within 1 to 24 hours.
 */
export const SYNC_INTERVAL_HOURS = 4;
export const MIN_SYNC_HOURS = 1;
export const MAX_SYNC_HOURS = 24;
/** The interval from the owner's setting: whole hours within the bounds, or the default when unset or not a number. */
export function intervalOf(raw) {
  if (raw === undefined || raw === null || String(raw).trim() === "") return SYNC_INTERVAL_HOURS;
  const n = Math.floor(Number(raw));
  if (!Number.isFinite(n)) return SYNC_INTERVAL_HOURS;
  return Math.min(MAX_SYNC_HOURS, Math.max(MIN_SYNC_HOURS, n));
}
/** Requests one phone may send in a UTC day at that interval: one per window (a part window counts) plus 2 retries. */
export function dailyRequests(hours) {
  return Math.ceil(24 / intervalOf(hours)) + 2;
}
/** Requests with contributions one phone can send per UTC day at the default interval (8 at 4 hours). */
export const DEVICE_DAILY = dailyRequests(SYNC_INTERVAL_HOURS);
/** Requests with contributions one network address can send per UTC day, whoever sends them (Arif: "1000 per Network"). */
export const NETWORK_DAILY = 1000;
/** Votes and format reports together in one batch (/v1/contributions), and its size in bytes. */
export const MAX_BATCH_ITEMS = 50;
export const MAX_BATCH_BYTES = 65_536;
/** The version of the /v1/contributions payload ("v"), so a later app can change it while older phones keep working. */
export const PAYLOAD_VERSION = 1;
export const MAX_BYTES = 8192;
/** Networks that must agree before an entry is given to anyone. */
export const MIN_VOTERS = 3;

/**
 * A shop name or seller id that is safe to keep, or null. Anything that could carry a phone, account or card number
 * is refused: five or more digits, ignoring the separators people write between them.
 */
export function cleanName(value) {
  if (typeof value !== "string") return null;
  const v = value.normalize("NFKC").toLowerCase().replace(/\s+/g, " ").trim();
  if (v.length < 2 || v.length > 60) return null;
  if (!/^[\p{L}\p{M}\p{N} &'().,_@*\/+-]+$/u.test(v)) return null;
  if ((v.match(/\p{N}/gu) || []).length >= 5) return null;
  if (/https?:|www\./.test(v)) return null;
  return v;
}

/** The votes of a request, or null when the request is not exactly what the app sends. */
export function parseVotes(body) {
  if (!body || !Array.isArray(body.votes) || body.votes.length < 1 || body.votes.length > MAX_VOTES) return null;
  const votes = [];
  for (const [entry, raw] of body.votes.entries()) {
    const rows = voteRows(raw, entry);
    if (rows === null) return null;
    votes.push(...rows);
  }
  return votes;
}

/**
 * The rows one vote gives (its shop name and its UPI id, each cleaned), or null when the vote is not one the app
 * sends. Unknown fields are dropped, so nothing else is ever stored. [entry] keeps both rows of a vote together.
 */
function voteRows(raw, entry) {
  if (!raw || typeof raw !== "object" || !CATEGORIES.includes(raw.category) || !RAILS.includes(raw.rail)) return null;
  const rows = [];
  for (const name of [cleanName(raw.vendor), cleanName(raw.sellerId)]) {
    if (name) rows.push({ name, rail: raw.rail, category: raw.category, entry });
  }
  return rows;
}

/** Rows {name, rail, category, voters} to the published list: enough voters, and more than half of them agree. */
export function consensus(rows) {
  const byKey = new Map();
  for (const r of rows) {
    const key = `${r.name}\n${r.rail}`;
    const e = byKey.get(key) || { total: 0, best: null };
    e.total += r.voters;
    if (!e.best || r.voters > e.best.voters) e.best = r;
    byKey.set(key, e);
  }
  return [...byKey.values()]
    .filter((e) => e.best.voters >= MIN_VOTERS && e.best.voters * 2 > e.total)
    .map((e) => [e.best.name, e.best.rail, e.best.category]);
}

/**
 * The network an address belongs to, as wide as one subscriber can easily move within: IPv4 /24 or IPv6 /64 for
 * counting who agrees (`wide`), and the single IPv4 address or the same IPv6 /64 for rate limits (`narrow`).
 */
export function networksOf(ip) {
  if (typeof ip !== "string" || !ip) return { narrow: "unknown", wide: "unknown" };
  if (!ip.includes(":")) return { narrow: ip, wide: ip.split(".").slice(0, 3).join(".") };
  const [head, tail] = ip.toLowerCase().split("::");
  const left = head ? head.split(":") : [];
  const right = tail ? tail.split(":") : [];
  const groups = tail === undefined ? left : [...left, ...Array(Math.max(0, 8 - left.length - right.length)).fill("0"), ...right];
  const norm = groups.map((g) => g.replace(/^0+(?=.)/, ""));
  // A /64 is one home or one phone (Arif, 29 Dec 2026: count phones, not whole carrier blocks).
  return { narrow: norm.slice(0, 4).join(":"), wide: norm.slice(0, 4).join(":") };
}

/**
 * Mobile carriers that put many unrelated phones behind one IPv4 address (CGNAT). Their votes are not capped per
 * network; a code counts there once it is [CODE_RAMP] old instead. The owner can replace the list with MOBILE_ASNS.
 * Default: Reliance Jio, Bharti Airtel (mobile), Vodafone India, Idea Cellular. Check the numbers before deploying.
 */
export const MOBILE_ASNS = [55836, 45609, 38266, 45271];
/** How many votes one fixed network (a home or office on Wi-Fi) can count for one format or shop. */
export const NETWORK_CAP = 2;
/** How old a contributor code must be before its votes count on a mobile carrier network. */
export const CODE_RAMP = 7 * 86_400_000;

/** True when [asn] is a mobile carrier's network number: from [list] (comma separated) if given, else the default. */
export function isMobileAsn(asn, list) {
  const n = Number(asn);
  if (!Number.isInteger(n) || n <= 0) return false;
  const known = typeof list === "string" && list.trim() ? list.split(",").map((x) => Number(x.trim())) : MOBILE_ASNS;
  return known.includes(n);
}

// ---- Message formats: corrections of a message's category, as a masked template the app made on the phone. ----

export const MESSAGE_CATEGORIES = ["personal", "transactions", "promotions", "otp", "services", "government"];
export const MAX_REPORTS = 20;
/**
 * Community voting (Arif, 29 Dec 2026), the same for message formats and shops. One vote per network and per phone.
 * - Fewer than [CONFIRM_VOTES] votes: an open question ("Which category is this?") with no answer shown, so the first
 *   people are not nudged towards it.
 * - [CONFIRM_VOTES] who all agree: confirmed. Nobody is asked again, and it is everyone's starting category.
 * - Anyone disagrees: disputed. People are asked with the counts shown ("4 say this, 1 says that").
 * - The leader's lead reaches [SETTLE_LEAD]: settled. Nobody is asked again.
 * - [REOPEN_MIN] or more votes in the last [RECENT] disagree with what the older votes chose, and outnumber the recent
 *   votes for it (a bank changed a format, a shop changed trade): reopened. Only recent votes count while it is.
 * A starting category needs at least [CONFIRM_VOTES] votes and more than half of them.
 */
export const CONFIRM_VOTES = 3;
export const SETTLE_LEAD = 10;
export const REOPEN_MIN = 3;
export const RECENT = 90 * 86_400_000;
/** Before 29 Dec 2026 a format needed 5 networks; Arif's rule confirms at 3, for formats and shops alike. */
export const MIN_FORMAT_VOTERS = CONFIRM_VOTES;
/**
 * On "Delete my shared data" a vote is kept as a plain count only for a format or shop at least this many networks
 * reported; anything rarer is deleted outright, because a format only one or two networks ever saw (a small local
 * bank, say) could still point to someone.
 */
export const FOLD_MIN_NETWORKS = 3;
const MAX_COUNTS = 4;

const whole = (v) => (Number.isFinite(Number(v)) && Number(v) > 0 ? Math.floor(Number(v)) : 0);

/**
 * The state of one format or shop from its rows {category, n, recent}: n networks chose that category, recent of them
 * in the last [RECENT]. Returns {state: open|confirmed|disputed|settled, category (starting category or null),
 * counts ([[category, n]] for a dispute, else null), reopened}.
 */
export function voteState(rows) {
  const clean = (Array.isArray(rows) ? rows : [])
    .map((r) => ({ category: String(r?.category), n: whole(r?.n), recent: Math.min(whole(r?.recent), whole(r?.n)) }))
    .filter((r) => r.n > 0);
  const order = (key) => clean.filter((r) => r[key] > 0).sort((a, b) => b[key] - a[key] || (a.category < b.category ? -1 : 1)).map((r) => [r.category, r[key]]);
  const all = order("n");
  if (!all.length) return { state: "open", category: null, counts: null, reopened: false };
  // Reopening compares recent votes with what the older votes said, so old votes cannot hold off a real change.
  const older = clean.filter((r) => r.n - r.recent > 0).sort((x, y) => y.n - y.recent - (x.n - x.recent) || (x.category < y.category ? -1 : 1))[0];
  const dissent = older ? clean.filter((r) => r !== older).reduce((sum, r) => sum + r.recent, 0) : 0;
  const reopened = older !== undefined && dissent >= REOPEN_MIN && dissent > older.recent;
  const base = reopened ? order("recent") : all;
  const total = base.reduce((sum, c) => sum + c[1], 0);
  const first = base[0]?.[1] ?? 0;
  const second = base[1]?.[1] ?? 0;
  let state;
  if (first - second >= SETTLE_LEAD) state = "settled";
  else if (reopened) state = "disputed";
  else if (total < CONFIRM_VOTES) state = "open";
  else state = second === 0 ? "confirmed" : "disputed";
  const category = state !== "open" && first >= CONFIRM_VOTES && first * 2 > total ? base[0][0] : null;
  return { state, category, counts: state === "disputed" ? base.slice(0, MAX_COUNTS) : null, reopened };
}

/** How a shop is named in the published questions: a hash of its cleaned name and rail, never the name itself. */
export function vendorKey(name, rail) {
  return sha256Hex(`${name}\n${rail}`);
}
const PLACEHOLDERS = new Set(["<W>", "<NUM>", "<ID>", "<URL>", "<UPI>", "<AMT>", "<DATE>", "<TIME>", "<ACCT>"]);
const TEMPLATE_CHARS = /^(?:<[A-Z]+>|[a-z]|[ '/.&,:;!?()+%*#"₹$£€-])*$/u;
const SENDER = /^[A-Z0-9]{2,11}$/;
const HEX = /^[0-9a-f]{64}$/;
const SECRET = /^[A-Za-z0-9_-]{43}$/;

/** True when a template is what the app's masker writes: lower-case words, known placeholders, no digits, no ids. */
export function validTemplate(t) {
  if (typeof t !== "string" || t.length < 10 || t.length > 600 || !TEMPLATE_CHARS.test(t)) return false;
  if (/\d|@|https?|www/.test(t)) return false;
  for (const p of t.match(/<[A-Z]+>/g) || []) if (!PLACEHOLDERS.has(p)) return false;
  const words = t.replace(/<[A-Z]+>/g, " ").match(/[a-z]+(?:['/.&-][a-z]+)*/g) || [];
  return words.length >= 3;
}

const pick = (v, re) => (typeof v === "string" && re.test(v) ? v : null);

/** The device hash a request carries, or null. Never required: old app versions send none. */
export function deviceOf(body) {
  return pick(body?.device, HEX);
}

export function consentOf(body) {
  return pick(body?.consent, /^\d{4}-\d{2}-\d{2}$/);
}

/** The reports of a request, or null when the request is not exactly what the app sends. */
export function parseReports(body) {
  if (!body || !Array.isArray(body.reports) || body.reports.length < 1 || body.reports.length > MAX_REPORTS) return null;
  if (body.device !== undefined && deviceOf(body) === null) return null;
  const reports = [];
  for (const r of body.reports) {
    const report = reportOf(r);
    if (report === null) return null;
    reports.push(report);
  }
  return { device: deviceOf(body), consent: consentOf(body), reports };
}

/** One format report as stored, or null when it is not one the app sends. */
function reportOf(r) {
  // from may equal to: a yes to the community's category is a vote too (Arif, 29 Dec 2026).
  if (!r || typeof r !== "object" || !MESSAGE_CATEGORIES.includes(r.from) || !MESSAGE_CATEGORIES.includes(r.to)) return null;
  const sender = pick(r.sender, SENDER);
  // A name with five or more digits could be a phone number written as a sender; short codes have at most six.
  if (!sender || (/[A-Z]/.test(sender) && (sender.match(/\d/g) || []).length >= 5) || (!/[A-Z]/.test(sender) && sender.length > 6)) return null;
  if (!validTemplate(r.template)) return null;
  // Unknown fields are dropped, so nothing else is ever stored. The hash is the server's own, never the caller's.
  return {
    sender, template: r.template, hash: sha256Hex(r.template), from: r.from, to: r.to,
    country: pick(r.country, /^[A-Z]{2}$/), locale: pick(r.locale, /^[a-z]{2,3}$/), app: pick(r.app, /^\d{4}\.\d{2}\.\d{2}$/),
  };
}

/**
 * One phone's daily batch (/v1/contributions): its votes and format reports together, at most [MAX_BATCH_ITEMS] in
 * all, with the phone's code. Each item is checked on its own: the good ones are kept and the refused ones named by
 * their place in [rejected], so one stale item cannot lose the rest. Null when the batch itself is not what the app
 * sends.
 */
export function parseContribution(body) {
  if (!body || typeof body !== "object") return null;
  const device = deviceOf(body);
  if (device === null) return null;
  const rawVotes = body.votes ?? [];
  const rawReports = body.reports ?? [];
  if (!Array.isArray(rawVotes) || !Array.isArray(rawReports)) return null;
  const items = rawVotes.length + rawReports.length;
  if (items < 1 || items > MAX_BATCH_ITEMS) return null;
  const votes = [];
  const reports = [];
  const rejected = { votes: [], reports: [] };
  for (const [entry, raw] of rawVotes.entries()) {
    const rows = voteRows(raw, entry);
    if (rows === null || rows.length === 0) rejected.votes.push(entry);
    else votes.push(...rows);
  }
  for (const [i, raw] of rawReports.entries()) {
    const report = reportOf(raw);
    if (report === null) rejected.reports.push(i);
    else reports.push(report);
  }
  return { device, consent: consentOf(body), votes, reports, rejected };
}

/** The device hash for a secret, or null. The secret is sent only to see or delete a phone's data. */
export function deviceOfSecret(body) {
  const s = pick(body?.secret, SECRET);
  return s ? sha256Hex(s) : null;
}

/** Rows {sender, hash, category, voters} to the published list: enough voters, and more than half of them agree. */
export function formatConsensus(rows) {
  const byKey = new Map();
  for (const r of rows) {
    const key = `${r.sender}\n${r.hash}`;
    const e = byKey.get(key) || { total: 0, best: null };
    e.total += r.voters;
    if (!e.best || r.voters > e.best.voters) e.best = r;
    byKey.set(key, e);
  }
  return [...byKey.values()]
    .filter((e) => e.best.voters >= MIN_FORMAT_VOTERS && e.best.voters * 2 > e.total)
    .map((e) => [e.best.sender, e.best.hash, e.best.category]);
}

// Synchronous SHA-256 (FIPS 180-4) so parsing stays synchronous on every host. Inputs are at most 600 characters.
const K = new Uint32Array([
  0x428a2f98, 0x71374491, 0xb5c0fbcf, 0xe9b5dba5, 0x3956c25b, 0x59f111f1, 0x923f82a4, 0xab1c5ed5, 0xd807aa98, 0x12835b01,
  0x243185be, 0x550c7dc3, 0x72be5d74, 0x80deb1fe, 0x9bdc06a7, 0xc19bf174, 0xe49b69c1, 0xefbe4786, 0x0fc19dc6, 0x240ca1cc,
  0x2de92c6f, 0x4a7484aa, 0x5cb0a9dc, 0x76f988da, 0x983e5152, 0xa831c66d, 0xb00327c8, 0xbf597fc7, 0xc6e00bf3, 0xd5a79147,
  0x06ca6351, 0x14292967, 0x27b70a85, 0x2e1b2138, 0x4d2c6dfc, 0x53380d13, 0x650a7354, 0x766a0abb, 0x81c2c92e, 0x92722c85,
  0xa2bfe8a1, 0xa81a664b, 0xc24b8b70, 0xc76c51a3, 0xd192e819, 0xd6990624, 0xf40e3585, 0x106aa070, 0x19a4c116, 0x1e376c08,
  0x2748774c, 0x34b0bcb5, 0x391c0cb3, 0x4ed8aa4a, 0x5b9cca4f, 0x682e6ff3, 0x748f82ee, 0x78a5636f, 0x84c87814, 0x8cc70208,
  0x90befffa, 0xa4506ceb, 0xbef9a3f7, 0xc67178f2,
]);

export function sha256Hex(text) {
  const bytes = new TextEncoder().encode(text);
  const len = bytes.length;
  const blocks = Math.ceil((len + 9) / 64);
  const m = new Uint8Array(blocks * 64);
  m.set(bytes);
  m[len] = 0x80;
  const bits = len * 8;
  const view = new DataView(m.buffer);
  view.setUint32(m.length - 4, bits >>> 0);
  view.setUint32(m.length - 8, Math.floor(bits / 2 ** 32));
  const h = new Uint32Array([0x6a09e667, 0xbb67ae85, 0x3c6ef372, 0xa54ff53a, 0x510e527f, 0x9b05688c, 0x1f83d9ab, 0x5be0cd19]);
  const w = new Uint32Array(64);
  const rotr = (x, n) => (x >>> n) | (x << (32 - n));
  for (let b = 0; b < blocks; b++) {
    for (let i = 0; i < 16; i++) w[i] = view.getUint32(b * 64 + i * 4);
    for (let i = 16; i < 64; i++) {
      const s0 = rotr(w[i - 15], 7) ^ rotr(w[i - 15], 18) ^ (w[i - 15] >>> 3);
      const s1 = rotr(w[i - 2], 17) ^ rotr(w[i - 2], 19) ^ (w[i - 2] >>> 10);
      w[i] = (w[i - 16] + s0 + w[i - 7] + s1) >>> 0;
    }
    let [a, bb, c, d, e, f, g, hh] = h;
    for (let i = 0; i < 64; i++) {
      const t1 = (hh + (rotr(e, 6) ^ rotr(e, 11) ^ rotr(e, 25)) + ((e & f) ^ (~e & g)) + K[i] + w[i]) >>> 0;
      const t2 = ((rotr(a, 2) ^ rotr(a, 13) ^ rotr(a, 22)) + ((a & bb) ^ (a & c) ^ (bb & c))) >>> 0;
      hh = g; g = f; f = e; e = (d + t1) >>> 0; d = c; c = bb; bb = a; a = (t1 + t2) >>> 0;
    }
    h[0] += a; h[1] += bb; h[2] += c; h[3] += d; h[4] += e; h[5] += f; h[6] += g; h[7] += hh;
  }
  return [...h].map((x) => x.toString(16).padStart(8, "0")).join("");
}
