// Error reports to Sentry with no library, on web-standard fetch, so the same code runs on Cloudflare, Node, Azure or
// Oracle. What goes: the error's type, its message with long numbers masked and cut short, its stack, the route and
// which host runs the service. What never goes: the caller's address, headers, body, device or network hash.
// Without a DSN nothing is sent. A report never throws, never waits for long, and at most 30 go out a minute, so a
// flood of failing requests cannot become a flood of reports.

const MAX_MESSAGE = 300;
const TIMEOUT_MILLIS = 3_000;

/** "https://<key>@<host>/<project>" -> where to send and the key; null for anything else. */
export function parseDsn(dsn) {
  if (typeof dsn !== "string" || !dsn) return null;
  let u;
  try {
    u = new URL(dsn);
  } catch {
    return null;
  }
  const project = u.pathname.replace(/^\/+|\/+$/g, "");
  if (u.protocol !== "https:" || !u.username || !/^\d+$/.test(project)) return null;
  return { url: `https://${u.host}/api/${project}/envelope/?sentry_version=7&sentry_key=${encodeURIComponent(u.username)}`, dsn: `https://${u.username}@${u.host}/${project}` };
}

/** Long numbers (phone numbers, ids, amounts) become #, so a message can never carry one. */
export function scrub(text) {
  return String(text ?? "").replace(/\d{4,}/g, "#").slice(0, MAX_MESSAGE);
}

function frames(stack) {
  const out = [];
  for (const line of String(stack ?? "").split("\n").slice(1, 30)) {
    const m = /at (?:(.+?) \()?(.+?):(\d+):(\d+)\)?$/.exec(line.trim());
    if (m) out.push({ function: m[1] || "?", filename: m[2].replace(/^.*\/(src\/)/, "$1"), lineno: Number(m[3]), colno: Number(m[4]), in_app: !m[2].includes("node:") });
  }
  // Sentry lists the frame that threw last.
  return out.reverse();
}

function eventId() {
  const b = crypto.getRandomValues(new Uint8Array(16));
  return Array.from(b, (x) => x.toString(16).padStart(2, "0")).join("");
}

/**
 * capture(error, { route, where }) -> Promise that always resolves. [environment] keeps test and staging reports off
 * the production views; [runtime] says which host runs the code ("cloudflare", "node").
 */
export function reporter({ dsn, fetch: send = globalThis.fetch, environment = "production", release = "category-worker", runtime = "unknown", now = Date.now, maxPerMinute = 30 } = {}) {
  const target = parseDsn(dsn);
  let windowStart = 0;
  let sent = 0;
  return {
    enabled: target !== null,
    async capture(error, context = {}) {
      if (!target || typeof send !== "function") return;
      const t = now();
      if (t - windowStart >= 60_000) { windowStart = t; sent = 0; }
      if (sent >= maxPerMinute) return;
      sent++;
      try {
        const id = eventId();
        const event = {
          event_id: id,
          timestamp: t / 1000,
          platform: "javascript",
          level: "error",
          environment,
          release,
          tags: { runtime, route: scrub(context.route ?? "none"), where: scrub(context.where ?? "request") },
          exception: { values: [{ type: scrub(error?.name ?? "Error"), value: scrub(error?.message ?? error), stacktrace: { frames: frames(error?.stack) } }] },
        };
        const body = `${JSON.stringify({ event_id: id, sent_at: new Date(t).toISOString(), dsn: target.dsn })}\n${JSON.stringify({ type: "event" })}\n${JSON.stringify(event)}`;
        const timeout = AbortSignal.timeout?.(TIMEOUT_MILLIS);
        await send(target.url, { method: "POST", headers: { "content-type": "application/x-sentry-envelope" }, body, signal: timeout });
      } catch {
        // Reporting must never break the service; the console line from the caller still records the failure.
      }
    },
  };
}
