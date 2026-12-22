import { b64decode, canonicalString, sha256Hex, verifyDeviceSignature } from './signing';

export interface Env { DB: D1Database }

export interface Deps {
  now: () => number;
  /** Play Integrity check (Standard request). Production wiring lives in index.ts. */
  verifyIntegrity: (token: string, env: Env) => Promise<boolean>;
  /** Workers rate limiting binding, per device. */
  rateLimit: (key: string, env: Env) => Promise<boolean>;
}

const MAX_SKEW_MS = 5 * 60_000;
const JOIN_WINDOW_MS = 10 * 60_000;
const ITEM_TTL_MS = 30 * 86_400_000;
const MAX_ITEM_B64 = 64 * 1024;
const MAX_ITEMS_PER_POST = 50;
const CLIENT_ID = /^[A-Za-z0-9-]{8,64}$/;
const MAX_FEEDBACK = 5000;
/** Largest request body read (50 items of 64 KiB plus JSON). Anything larger is refused unread. */
const MAX_BODY_BYTES = 4 * 1024 * 1024;
/** Replay records are kept a little longer than the accepted clock difference. */
const REPLAY_KEEP_MS = 2 * MAX_SKEW_MS;
const APPS = new Set(['sms', 'security']);
const FEEDBACK_CATEGORIES = new Set(['bug', 'idea', 'other']);

const json = (status: number, body: unknown, headers: Record<string, string> = {}) =>
  new Response(JSON.stringify(body), { status, headers: { 'content-type': 'application/json', ...headers } });
const err = (status: number, code: string) => json(status, { error: code });

function randomId(prefix: string): string {
  const b = new Uint8Array(16);
  crypto.getRandomValues(b);
  return prefix + [...b].map(x => x.toString(16).padStart(2, '0')).join('');
}

class TooLarge extends Error {}

async function readJson(req: Request): Promise<{ raw: Uint8Array<ArrayBuffer>; data: any } | null> {
  const declared = Number(req.headers.get('content-length') ?? '0');
  if (Number.isFinite(declared) && declared > MAX_BODY_BYTES) throw new TooLarge();
  const raw = new Uint8Array(await req.arrayBuffer());
  if (raw.length > MAX_BODY_BYTES) throw new TooLarge();
  if (raw.length === 0) return { raw, data: null };
  try { return { raw, data: JSON.parse(new TextDecoder().decode(raw)) }; } catch { return null; }
}

/** Verifies the device signature; returns the device id or a Response to send. */
async function authenticate(req: Request, raw: Uint8Array<ArrayBuffer>, env: Env, deps: Deps): Promise<string | Response> {
  const id = req.headers.get('x-device-id');
  const ts = req.headers.get('x-timestamp');
  const sigB64 = req.headers.get('x-signature');
  if (!id || !ts || !sigB64 || !/^\d+$/.test(ts)) return err(401, 'unsigned');
  // The server's time goes back with 'stale', so a phone whose clock drifted while offline can correct itself.
  if (Math.abs(deps.now() - Number(ts)) > MAX_SKEW_MS) return json(401, { error: 'stale' }, { 'x-server-time': String(deps.now()) });
  const row = await env.DB.prepare('SELECT pubkey FROM device WHERE id = ?').bind(id).first<{ pubkey: string }>();
  const pub = row && b64decode(row.pubkey);
  const sig = b64decode(sigB64);
  if (!pub || !sig) return err(401, 'bad_signature');
  const url = new URL(req.url);
  const canonical = await canonicalString(req.method, url.pathname + url.search, ts, raw);
  if (!(await verifyDeviceSignature(pub, canonical, sig))) return err(401, 'bad_signature');
  if (!(await deps.rateLimit(id, env))) return err(429, 'rate_limited');
  // A captured POST or DELETE must not work twice. Reads may repeat (Ed25519 signatures are deterministic, and
  // a poll and an app-open refresh can fall in the same millisecond).
  if (req.method !== 'GET') {
    const r = await env.DB.prepare('INSERT OR IGNORE INTO seen_request (sig, created_at) VALUES (?, ?)').bind(sigB64, deps.now()).run();
    if (!r.meta || Number((r.meta as any).changes) === 0) return err(401, 'replay');
  }
  return id;
}

async function isMember(env: Env, householdId: string, deviceId: string) {
  return !!(await env.DB.prepare('SELECT 1 AS ok FROM member WHERE household_id = ? AND device_id = ?').bind(householdId, deviceId).first());
}

export function createHandler(deps: Deps) {
  const inner = createInner(deps);
  return async function handle(req: Request, env: Env): Promise<Response> {
    try {
      return await inner(req, env);
    } catch (e) {
      if (e instanceof TooLarge) return err(413, 'too_large');
      console.error('unhandled', e instanceof Error ? e.name : 'error'); // never the message: it can hold input
      return err(500, 'internal');
    }
  };
}

function createInner(deps: Deps) {
  return async function handle(req: Request, env: Env): Promise<Response> {
    const url = new URL(req.url);
    const path = url.pathname;
    const m = req.method;

    // Remote config: signed JSON + detached signature (handoff S10).
    const cfg = path.match(/^\/config\/([a-z]+)\/v(\d+)\.json(\.sig)?$/);
    if (cfg && m === 'GET') {
      const row = await env.DB.prepare('SELECT body, sig FROM config WHERE app = ? AND version = ?').bind(cfg[1], Number(cfg[2])).first<{ body: string; sig: string }>();
      if (!row) return err(404, 'not_found');
      const content = cfg[3] ? row.sig : row.body;
      const etag = '"' + (await sha256Hex(new TextEncoder().encode(content))).slice(0, 32) + '"';
      if (req.headers.get('if-none-match') === etag) return new Response(null, { status: 304, headers: { etag } });
      return new Response(content, { status: 200, headers: { 'content-type': cfg[3] ? 'text/plain' : 'application/json', etag, 'cache-control': 'max-age=3600' } });
    }

    if (path === '/v1/feedback' && m === 'POST') {
      const token = req.headers.get('x-integrity-token');
      if (!token || !(await deps.verifyIntegrity(token, env))) return err(403, 'integrity');
      const body = await readJson(req);
      const d = body?.data;
      if (!d || !APPS.has(d.app) || !FEEDBACK_CATEGORIES.has(d.category) || typeof d.text !== 'string' || !d.text.trim()) return err(400, 'invalid');
      if (d.text.length > MAX_FEEDBACK) return err(413, 'too_large');
      await env.DB.prepare('INSERT INTO feedback (app, category, text, app_version, screenshot, created_at) VALUES (?,?,?,?,?,?)')
        .bind(d.app, d.category, d.text, typeof d.app_version === 'string' ? d.app_version.slice(0, 20) : null, null, deps.now()).run();
      return json(201, { ok: true });
    }

    if (path === '/v1/household/devices' && m === 'POST') {
      const token = req.headers.get('x-integrity-token');
      if (!token || !(await deps.verifyIntegrity(token, env))) return err(403, 'integrity');
      const body = await readJson(req);
      const pub = typeof body?.data?.public_key === 'string' ? b64decode(body.data.public_key) : null;
      if (!pub || pub.length !== 32) return err(400, 'invalid_key');
      const id = randomId('d_');
      await env.DB.prepare('INSERT INTO device (id, pubkey, created_at) VALUES (?,?,?)').bind(id, body!.data.public_key, deps.now()).run();
      return json(201, { device_id: id });
    }

    const hh = path.match(/^\/v1\/household(?:\/(h_[0-9a-f]{32}))?(?:\/(join|items|ack|members))?$/);
    if (!hh) return err(404, 'not_found');
    const householdId = hh[1];
    const action = hh[2];

    const body = await readJson(req);
    if (!body) return err(400, 'invalid_json');
    const auth = await authenticate(req, body.raw, env, deps);
    if (auth instanceof Response) return auth;
    const device = auth;

    if (!householdId && !action && m === 'POST') {
      const hash = body.data?.join_token_hash;
      if (typeof hash !== 'string' || !/^[0-9a-f]{64}$/.test(hash)) return err(400, 'invalid');
      const id = randomId('h_');
      await env.DB.batch([
        env.DB.prepare('INSERT INTO household (id, creator_device, join_token_hash, created_at) VALUES (?,?,?,?)').bind(id, device, hash, deps.now()),
        env.DB.prepare('INSERT INTO member (household_id, device_id, joined_at) VALUES (?,?,?)').bind(id, device, deps.now()),
      ]);
      return json(201, { household_id: id });
    }
    if (!householdId) return err(404, 'not_found');

    const house = await env.DB.prepare('SELECT * FROM household WHERE id = ?').bind(householdId).first<{ id: string; join_token_hash: string; created_at: number }>();
    if (!house) return err(404, 'not_found');

    if (action === 'join' && m === 'POST') {
      if (deps.now() - house.created_at > JOIN_WINDOW_MS) return err(410, 'expired');
      const d = body.data;
      if (typeof d?.join_token !== 'string' || typeof d?.sealed_key !== 'string' || typeof d?.hmac !== 'string') return err(400, 'invalid');
      if ((await sha256Hex(new TextEncoder().encode(d.join_token))) !== house.join_token_hash) return err(403, 'bad_token');
      if (await isMember(env, householdId, device)) return err(409, 'already_member');
      // One statement, so two partners joining at the same moment cannot both pass a separate count check.
      const r = await env.DB.prepare(
        'INSERT OR IGNORE INTO member (household_id, device_id, sealed_key, hmac, joined_at) ' +
        'SELECT ?,?,?,?,? WHERE (SELECT COUNT(*) FROM member WHERE household_id = ?) < 2')
        .bind(householdId, device, d.sealed_key, d.hmac, deps.now(), householdId).run();
      if (Number((r.meta as any)?.changes ?? 0) === 0) return err(409, 'full');
      return json(200, { ok: true });
    }

    if (!(await isMember(env, householdId, device))) return err(403, 'not_member');

    if (action === 'members' && m === 'GET') {
      const { results } = await env.DB.prepare('SELECT device_id, sealed_key, hmac FROM member WHERE household_id = ?').bind(householdId).all();
      return json(200, { members: results });
    }

    if (action === 'items' && m === 'POST') {
      const items = body.data?.items;
      if (!Array.isArray(items) || items.length === 0 || items.length > MAX_ITEMS_PER_POST) return err(400, 'invalid');
      // Each item is { id, blob } (id chosen by the phone, so a resend after a lost answer is ignored) or, from
      // older builds, a bare blob string.
      const rows: { id: string | null; blob: string }[] = [];
      for (const it of items) {
        const blob = typeof it === 'string' ? it : it?.blob;
        const id = typeof it === 'string' ? null : it?.id;
        if (typeof blob !== 'string' || !b64decode(blob)) return err(400, 'invalid_item');
        if (id !== null && (typeof id !== 'string' || !CLIENT_ID.test(id))) return err(400, 'invalid_item');
        if (blob.length > MAX_ITEM_B64) return err(413, 'too_large');
        rows.push({ id, blob });
      }
      await env.DB.batch(rows.map(r =>
        env.DB.prepare('INSERT OR IGNORE INTO item (household_id, from_device, client_id, blob, created_at) VALUES (?,?,?,?,?)')
          .bind(householdId, device, r.id, r.blob, deps.now())));
      return json(201, { ok: true });
    }

    if (action === 'items' && m === 'GET') {
      const after = Number(url.searchParams.get('after') ?? '0');
      if (!Number.isFinite(after) || after < 0) return err(400, 'invalid');
      const { results } = await env.DB.prepare('SELECT seq, blob, created_at FROM item WHERE household_id = ? AND from_device != ? AND seq > ? ORDER BY seq LIMIT 500')
        .bind(householdId, device, after).all();
      return json(200, { items: results });
    }

    if (action === 'ack' && m === 'POST') {
      const seq = Number(body.data?.seq);
      if (!Number.isInteger(seq) || seq < 0) return err(400, 'invalid');
      await env.DB.prepare('DELETE FROM item WHERE household_id = ? AND from_device != ? AND seq <= ?').bind(householdId, device, seq).run();
      return json(200, { ok: true });
    }

    if (!action && m === 'DELETE') {
      await env.DB.batch([
        env.DB.prepare('DELETE FROM item WHERE household_id = ?').bind(householdId),
        env.DB.prepare('DELETE FROM member WHERE household_id = ?').bind(householdId),
        env.DB.prepare('DELETE FROM household WHERE id = ?').bind(householdId),
      ]);
      return json(200, { ok: true });
    }

    return err(404, 'not_found');
  };
}

/** Daily cron: delete items older than 30 days (handoff 15). */
export async function purgeOld(env: Env, nowMs: number): Promise<void> {
  await env.DB.prepare('DELETE FROM item WHERE created_at < ?').bind(nowMs - ITEM_TTL_MS).run();
  await env.DB.prepare('DELETE FROM seen_request WHERE created_at < ?').bind(nowMs - REPLAY_KEEP_MS).run();
}
