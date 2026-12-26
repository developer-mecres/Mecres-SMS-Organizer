// In-memory stand-ins for Cloudflare's rate limiter and edge cache. One server process only.
export function fixedWindow(limit, periodMillis = 60_000, now = Date.now) {
  let start = 0;
  let counts = new Map();
  return (key) => {
    if (now() - start >= periodMillis) {
      start = now();
      counts = new Map();
    }
    // A flood of new addresses cannot grow memory without end.
    if (counts.size >= 100_000 && !counts.has(key)) return false;
    const n = (counts.get(key) || 0) + 1;
    counts.set(key, n);
    return n <= limit;
  };
}

export function ttlCache(millis, now = Date.now) {
  const entries = new Map();
  return {
    match: async (key) => {
      const e = entries.get(key);
      return e && now() - e.at < millis ? e.response.clone() : undefined;
    },
    // Only the one list address is ever stored, but the host name in it comes from the caller.
    put: async (key, response) => {
      if (entries.size >= 4) entries.clear();
      entries.set(key, { at: now(), response });
    },
  };
}
