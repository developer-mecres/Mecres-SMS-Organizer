import { describe, it, expect, beforeEach } from 'vitest';
import { readFileSync } from 'node:fs';
import { setup, newDevice, register, signed, b64, sha256hex, type Device } from './helpers';
import { canonicalString, verifyDeviceSignature } from '../src/signing';

const vector = JSON.parse(readFileSync(new URL('./vectors/signing.json', import.meta.url), 'utf8'));

describe('signed request format (shared with the Android app)', () => {
  it('builds the same canonical string as the Kotlin RequestSigner', async () => {
    const c = await canonicalString(vector.method, vector.path, vector.timestamp_ms, new TextEncoder().encode(vector.body));
    expect(c).toBe(vector.canonical);
  });
  it('verifies the Kotlin-compatible test vector', async () => {
    const pub = Uint8Array.from(Buffer.from(vector.public_key_b64, 'base64'));
    const ok = await verifyDeviceSignature(pub, vector.canonical, Uint8Array.from(Buffer.from(vector.signature_b64, 'base64')));
    expect(ok).toBe(true);
  });
});

describe('device registration', () => {
  it('needs a valid Play Integrity token', async () => {
    const t = setup();
    const dev = await newDevice();
    const res = await t.fetch(new Request('https://api.test/v1/household/devices', {
      method: 'POST', headers: { 'x-integrity-token': 'bad' }, body: JSON.stringify({ public_key: b64(dev.pub), package: 'com.mecres.smsorganizer' }),
    }));
    expect(res.status).toBe(403);
  });
  it('stores only the public key', async () => {
    const t = setup();
    const dev = await newDevice();
    const res = await register(t, dev);
    expect(res.status).toBe(201);
    expect(dev.id).toMatch(/^d_[0-9a-f]{32}$/);
    const row = t.db._raw.prepare('SELECT * FROM device').get() as any;
    expect(Object.keys(row).sort()).toEqual(['created_at', 'id', 'pubkey']);
  });
  it('rejects a malformed public key', async () => {
    const t = setup();
    const res = await t.fetch(new Request('https://api.test/v1/household/devices', {
      method: 'POST', headers: { 'x-integrity-token': 'good-token' }, body: JSON.stringify({ public_key: 'abc', package: 'com.mecres.smsorganizer' }),
    }));
    expect(res.status).toBe(400);
  });
});

describe('household', () => {
  let t: ReturnType<typeof setup>;
  let a: Device, b: Device, m: Device;
  const joinToken = 'join-token-from-the-qr-code-0123456789';
  let householdId = '';

  beforeEach(async () => {
    t = setup();
    a = await newDevice(); b = await newDevice(); m = await newDevice();
    await register(t, a); await register(t, b); await register(t, m);
    const body = JSON.stringify({ join_token_hash: await sha256hex(new TextEncoder().encode(joinToken)) });
    const res = await t.fetch(await signed(a, 'POST', '/v1/household', body, t.getNow()));
    expect(res.status).toBe(201);
    householdId = ((await res.json()) as any).household_id;
  });

  const join = async (dev: Device, token = joinToken) =>
    t.fetch(await signed(dev, 'POST', `/v1/household/${householdId}/join`, JSON.stringify({ join_token: token, sealed_key: 'c2VhbGVk', hmac: 'aG1hYw==' }), t.getNow()));

  it('rejects unsigned and wrongly signed requests', async () => {
    const res = await t.fetch(new Request(`https://api.test/v1/household/${householdId}/items?after=0`));
    expect(res.status).toBe(401);
    const forged = await signed(m, 'GET', `/v1/household/${householdId}/items?after=0`, null, t.getNow());
    forged.headers.set('x-device-id', a.id);
    expect((await t.fetch(forged)).status).toBe(401);
  });

  it('rejects timestamps older than five minutes and far in the future', async () => {
    const old = await signed(a, 'GET', `/v1/household/${householdId}/items?after=0`, null, t.getNow() - 5 * 60_000 - 1);
    expect((await t.fetch(old)).status).toBe(401);
    const future = await signed(a, 'GET', `/v1/household/${householdId}/items?after=0`, null, t.getNow() + 5 * 60_000 + 1);
    expect((await t.fetch(future)).status).toBe(401);
  });

  it('lets the partner join only with the QR join token', async () => {
    expect((await join(b, 'wrong-token')).status).toBe(403);
    expect((await join(b)).status).toBe(200);
  });

  it('allows at most two members', async () => {
    await join(b);
    expect((await join(m)).status).toBe(409);
  });

  it('closes joining ten minutes after the household is created', async () => {
    t.setNow(t.getNow() + 10 * 60_000 + 1);
    expect((await join(b)).status).toBe(410);
  });

  it('relays the sealed key to the creator', async () => {
    await join(b);
    const res = await t.fetch(await signed(a, 'GET', `/v1/household/${householdId}/members`, null, t.getNow()));
    const json = (await res.json()) as any;
    expect(json.members.find((x: any) => x.device_id === b.id).sealed_key).toBe('c2VhbGVk');
  });

  it('syncs opaque items to the other device only, in order', async () => {
    await join(b);
    const post = await t.fetch(await signed(a, 'POST', `/v1/household/${householdId}/items`, JSON.stringify({ items: ['AAEC', 'AwQF'] }), t.getNow()));
    expect(post.status).toBe(201);
    const pulledByB = (await (await t.fetch(await signed(b, 'GET', `/v1/household/${householdId}/items?after=0`, null, t.getNow()))).json()) as any;
    expect(pulledByB.items.map((i: any) => i.blob)).toEqual(['AAEC', 'AwQF']);
    expect(pulledByB.items[0].seq).toBeLessThan(pulledByB.items[1].seq);
    const pulledByA = (await (await t.fetch(await signed(a, 'GET', `/v1/household/${householdId}/items?after=0`, null, t.getNow()))).json()) as any;
    expect(pulledByA.items).toEqual([]);
    const after = (await (await t.fetch(await signed(b, 'GET', `/v1/household/${householdId}/items?after=${pulledByB.items[0].seq}`, null, t.getNow()))).json()) as any;
    expect(after.items.map((i: any) => i.blob)).toEqual(['AwQF']);
  });

  it('refuses non-members', async () => {
    await join(b);
    expect((await t.fetch(await signed(m, 'GET', `/v1/household/${householdId}/items?after=0`, null, t.getNow()))).status).toBe(403);
    expect((await t.fetch(await signed(m, 'POST', `/v1/household/${householdId}/items`, JSON.stringify({ items: ['AA=='] }), t.getNow()))).status).toBe(403);
  });

  it('rejects items that are not base64 or too large', async () => {
    await join(b);
    expect((await t.fetch(await signed(a, 'POST', `/v1/household/${householdId}/items`, JSON.stringify({ items: ['not base64!'] }), t.getNow()))).status).toBe(400);
    const big = Buffer.alloc(70_000).toString('base64');
    expect((await t.fetch(await signed(a, 'POST', `/v1/household/${householdId}/items`, JSON.stringify({ items: [big] }), t.getNow()))).status).toBe(413);
  });

  it('deletes rows once the other device acknowledges', async () => {
    await join(b);
    await t.fetch(await signed(a, 'POST', `/v1/household/${householdId}/items`, JSON.stringify({ items: ['AAEC'] }), t.getNow()));
    const pulled = (await (await t.fetch(await signed(b, 'GET', `/v1/household/${householdId}/items?after=0`, null, t.getNow()))).json()) as any;
    const ack = await t.fetch(await signed(b, 'POST', `/v1/household/${householdId}/ack`, JSON.stringify({ seq: pulled.items[0].seq }), t.getNow()));
    expect(ack.status).toBe(200);
    expect((t.db._raw.prepare('SELECT COUNT(*) AS n FROM item').get() as any).n).toBe(0);
  });

  it('a device cannot acknowledge away its own unread items', async () => {
    await join(b);
    await t.fetch(await signed(a, 'POST', `/v1/household/${householdId}/items`, JSON.stringify({ items: ['AAEC'] }), t.getNow()));
    await t.fetch(await signed(a, 'POST', `/v1/household/${householdId}/ack`, JSON.stringify({ seq: 999 }), t.getNow()));
    expect((t.db._raw.prepare('SELECT COUNT(*) AS n FROM item').get() as any).n).toBe(1);
  });

  it('purges items older than 30 days', async () => {
    await join(b);
    await t.fetch(await signed(a, 'POST', `/v1/household/${householdId}/items`, JSON.stringify({ items: ['AAEC'] }), t.getNow()));
    const { purgeOld } = await import('../src/handler');
    await purgeOld(t.env, t.getNow() + 30 * 86_400_000 - 1);
    expect((t.db._raw.prepare('SELECT COUNT(*) AS n FROM item').get() as any).n).toBe(1);
    await purgeOld(t.env, t.getNow() + 30 * 86_400_000 + 1);
    expect((t.db._raw.prepare('SELECT COUNT(*) AS n FROM item').get() as any).n).toBe(0);
  });

  it('unlink deletes every row of the household', async () => {
    await join(b);
    await t.fetch(await signed(a, 'POST', `/v1/household/${householdId}/items`, JSON.stringify({ items: ['AAEC'] }), t.getNow()));
    const del = await t.fetch(await signed(b, 'DELETE', `/v1/household/${householdId}`, null, t.getNow()));
    expect(del.status).toBe(200);
    for (const table of ['household', 'member', 'item']) {
      expect((t.db._raw.prepare(`SELECT COUNT(*) AS n FROM ${table}`).get() as any).n).toBe(0);
    }
  });

  it('server rows hold no plaintext: only ciphertext, ids, keys and times', async () => {
    await join(b);
    const plaintextMarkers = ['BigBasket', '1250.00', 'INR', 'debited', 'XX1234'];
    // The client encrypts before upload; the server must store the blob exactly as given and nothing else.
    await t.fetch(await signed(a, 'POST', `/v1/household/${householdId}/items`, JSON.stringify({ items: ['q83vEjRWeJA='] }), t.getNow()));
    const dump = JSON.stringify(t.db._raw.prepare("SELECT name FROM sqlite_master WHERE type='table'").all()
      .map((r: any) => t.db._raw.prepare(`SELECT * FROM ${r.name}`).all()));
    for (const p of plaintextMarkers) expect(dump).not.toContain(p);
    const cols = t.db._raw.prepare('PRAGMA table_info(item)').all().map((c: any) => c.name).sort();
    expect(cols).toEqual(['blob', 'client_id', 'created_at', 'from_device', 'household_id', 'seq']); // client_id: a random id from the phone (offline review)
  });

  it('rate limits per device', async () => {
    const limited = setup({ rateLimit: async () => false });
    const d = await newDevice();
    await register(limited, d);
    const res = await limited.fetch(await signed(d, 'POST', '/v1/household', JSON.stringify({ join_token_hash: 'a'.repeat(64) }), limited.getNow()));
    expect(res.status).toBe(429);
  });
});
