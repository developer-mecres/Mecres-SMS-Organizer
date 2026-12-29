// Pure rules: what is accepted and what is published. No I/O, so they are unit tested with node.
// Spending categories only (app ids 1-9 and 12-24). Income, transfers and ignored items are never sent.
export const CATEGORIES = ["food_dining", "groceries", "shopping", "transport", "bills", "entertainment", "health", "travel", "other",
  "housing", "loans_emi", "insurance", "education", "children", "gifts_donations", "taxes_fees", "cash_atm",
  "personal_care", "fitness", "pets", "business", "investment"];
export const RAILS = ["UPI", "IMPS", "NEFT", "CARD", "OTHER"];
export const MAX_VOTES = 20;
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
  for (const raw of body.votes) {
    if (!raw || !CATEGORIES.includes(raw.category) || !RAILS.includes(raw.rail)) return null;
    // Unknown fields are dropped, so nothing else is ever stored.
    for (const name of [cleanName(raw.vendor), cleanName(raw.sellerId)]) {
      if (name) votes.push({ name, rail: raw.rail, category: raw.category });
    }
  }
  return votes;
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
 * The network an address belongs to, as wide as one subscriber can easily move within: IPv4 /24 or IPv6 /48 for
 * counting who agrees (`wide`), and the single IPv4 address or IPv6 /64 for rate limits (`narrow`).
 */
export function networksOf(ip) {
  if (typeof ip !== "string" || !ip) return { narrow: "unknown", wide: "unknown" };
  if (!ip.includes(":")) return { narrow: ip, wide: ip.split(".").slice(0, 3).join(".") };
  const [head, tail] = ip.toLowerCase().split("::");
  const left = head ? head.split(":") : [];
  const right = tail ? tail.split(":") : [];
  const groups = tail === undefined ? left : [...left, ...Array(Math.max(0, 8 - left.length - right.length)).fill("0"), ...right];
  const norm = groups.map((g) => g.replace(/^0+(?=.)/, ""));
  return { narrow: norm.slice(0, 4).join(":"), wide: norm.slice(0, 3).join(":") };
}
