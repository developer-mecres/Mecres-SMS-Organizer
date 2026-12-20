// Review 2026-12-19: races, replays and malformed input found in the security review.
import { describe, it, expect, beforeEach } from 'vitest';
import { setup, newDevice, register, signed, sha256hex, type Device } from './helpers';
import { createHandler } from '../src/handler';

describe('household review cases', () => {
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
    householdId = ((await res.json()) as any).household_id;
  });

  const join = async (dev: Device, ts = t.getNow()) =>
    t.fetch(await signed(dev, 'POST', `/v1/household/${householdId}/join`, JSON.stringify({ join_token: joinToken, sealed_key: 'c2VhbGVk', hmac: 'aG1hYw==' }), ts));

  it('two partners joining at the same moment cannot make three members', async () => {
    const [r1, r2] = await Promise.all([join(b), join(m)]);
    expect([r1.status, r2.status].sort()).toEqual([200, 409]);
    const n = (t.db._raw.prepare('SELECT COUNT(*) AS n FROM member WHERE household_id = ?').get(householdId) as any).n;
    expect(n).toBe(2);
  });

  it('joining twice, or the creator joining, is a clean 409 and not a server error', async () => {
    expect((await join(a)).status).toBe(409); // the creator is already a member
    expect((await join(b)).status).toBe(200);
    expect((await join(b, t.getNow() + 1)).status).toBe(409);
  });

  it('a replayed state-changing request is refused', async () => {
    const req = await signed(a, 'POST', `/v1/household/${householdId}/items`, JSON.stringify({ items: ['aXRlbQ=='] }), t.getNow());
    const copy = req.clone() as unknown as Request;
    expect((await t.fetch(req)).status).toBe(201);
    expect((await t.fetch(copy)).status).toBe(401);
    const n = (t.db._raw.prepare('SELECT COUNT(*) AS n FROM item').get() as any).n;
    expect(n).toBe(1);
  });

  it('the same read twice is fine (polling and app open can coincide)', async () => {
    const r1 = await signed(a, 'GET', `/v1/household/${householdId}/items?after=0`, null, t.getNow());
    const r2 = await signed(a, 'GET', `/v1/household/${householdId}/items?after=0`, null, t.getNow());
    expect((await t.fetch(r1)).status).toBe(200);
    expect((await t.fetch(r2)).status).toBe(200);
  });

  it('a very large body is refused before it is read in full', async () => {
    const huge = JSON.stringify({ items: ['A'.repeat(5 * 1024 * 1024)] });
    const res = await t.fetch(await signed(a, 'POST', `/v1/household/${householdId}/items`, huge, t.getNow()));
    expect(res.status).toBe(413);
  });

  it('purge also forgets old replay records', async () => {
    const { purgeOld } = await import('../src/handler');
    await t.fetch(await signed(a, 'POST', `/v1/household/${householdId}/items`, JSON.stringify({ items: ['aXRlbQ=='] }), t.getNow()));
    await purgeOld(t.env, t.getNow() + 60 * 60_000);
    const n = (t.db._raw.prepare('SELECT COUNT(*) AS n FROM seen_request').get() as any).n;
    expect(n).toBe(0);
  });
});

describe('unexpected failures', () => {
  it('a database error becomes a plain 500 without details', async () => {
    const handler = createHandler({ now: () => 1, verifyIntegrity: async () => true, rateLimit: async () => true });
    const env = { DB: { prepare: () => { throw new Error('SECRET internal detail'); } } } as any;
    const res = await handler(new Request('https://api.test/v1/household/devices', { method: 'POST', headers: { 'x-integrity-token': 't' }, body: JSON.stringify({ public_key: Buffer.alloc(32).toString('base64') }) }), env);
    expect(res.status).toBe(500);
    expect(await res.text()).not.toContain('SECRET');
  });
});
