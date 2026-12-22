// Offline review 2026-12-21 (REQUESTS.md O-02, O-05, O-12): the phone resends after a lost answer, and a phone whose
// clock drifted while offline can correct itself.
import { describe, it, expect, beforeEach } from 'vitest';
import { newDevice, register, setup, signed, sha256hex, type Device } from './helpers';

describe('household sync on a flaky network', () => {
  let t: ReturnType<typeof setup>;
  let a: Device, b: Device;
  let hh = '';
  const token = 'join-token-from-the-qr-code-0123456789';

  beforeEach(async () => {
    t = setup();
    a = await newDevice(); b = await newDevice();
    await register(t, a); await register(t, b);
    const res = await t.fetch(await signed(a, 'POST', '/v1/household', JSON.stringify({ join_token_hash: await sha256hex(new TextEncoder().encode(token)) }), t.getNow()));
    hh = ((await res.json()) as any).household_id;
    await t.fetch(await signed(b, 'POST', `/v1/household/${hh}/join`, JSON.stringify({ join_token: token, sealed_key: 'c2VhbGVk', hmac: 'aG1hYw==' }), t.getNow()));
  });

  const post = async (items: unknown[], at = t.getNow()) =>
    t.fetch(await signed(a, 'POST', `/v1/household/${hh}/items`, JSON.stringify({ items }), at));
  const pullB = async () => ((await (await t.fetch(await signed(b, 'GET', `/v1/household/${hh}/items?after=0`, null, t.getNow()))).json()) as any).items;

  it('ignores an item id it already has, so a resend after a lost answer makes no duplicate', async () => {
    expect((await post([{ id: 'c0ffee00-0001', blob: 'AAEC' }, { id: 'c0ffee00-0002', blob: 'AwQF' }])).status).toBe(201);
    // Answer lost; the phone signs again (new timestamp) and resends the same ids, plus one new item.
    t.setNow(t.getNow() + 1);
    expect((await post([{ id: 'c0ffee00-0001', blob: 'AAEC' }, { id: 'c0ffee00-0002', blob: 'AwQF' }, { id: 'c0ffee00-0003', blob: 'BgcI' }])).status).toBe(201);
    expect((await pullB()).map((i: any) => i.blob)).toEqual(['AAEC', 'AwQF', 'BgcI']);
  });

  it('the same id from the partner is a different item', async () => {
    await post([{ id: 'c0ffee00-0001', blob: 'AAEC' }]);
    const r = await t.fetch(await signed(b, 'POST', `/v1/household/${hh}/items`, JSON.stringify({ items: [{ id: 'c0ffee00-0001', blob: 'AwQF' }] }), t.getNow()));
    expect(r.status).toBe(201);
    expect((t.db._raw.prepare('SELECT COUNT(*) AS n FROM item').get() as any).n).toBe(2);
  });

  it('still accepts bare blobs from older builds, each one a new item', async () => {
    await post(['AAEC']);
    t.setNow(t.getNow() + 1);
    await post(['AAEC']);
    expect(await pullB()).toHaveLength(2);
  });

  it('refuses bad item ids', async () => {
    for (const id of ['short', 'has space in it', 'x'.repeat(65), 42, '']) {
      expect((await post([{ id, blob: 'AAEC' }])).status).toBe(400);
    }
    expect((await post([{ id: 'c0ffee00-0001' }])).status).toBe(400);
  });

  it('a stale timestamp gets the server time so the phone can correct its clock', async () => {
    const res = await t.fetch(await signed(a, 'GET', `/v1/household/${hh}/items?after=0`, null, t.getNow() - 20 * 60_000));
    expect(res.status).toBe(401);
    expect(((await res.json()) as any).error).toBe('stale');
    expect(Number(res.headers.get('x-server-time'))).toBe(t.getNow());
    // Re-signed with the corrected time it works.
    const ok = await t.fetch(await signed(a, 'GET', `/v1/household/${hh}/items?after=0`, null, Number(res.headers.get('x-server-time'))));
    expect(ok.status).toBe(200);
  });

  it('other 401s do not reveal the server time', async () => {
    const res = await t.fetch(new Request(`https://api.test/v1/household/${hh}/items?after=0`));
    expect(res.status).toBe(401);
    expect(res.headers.get('x-server-time')).toBeNull();
  });

  it('an acknowledgement sent twice (answer lost) is harmless', async () => {
    await post([{ id: 'c0ffee00-0001', blob: 'AAEC' }]);
    const seq = (await pullB())[0].seq;
    for (let i = 0; i < 2; i++) {
      t.setNow(t.getNow() + 1);
      const r = await t.fetch(await signed(b, 'POST', `/v1/household/${hh}/ack`, JSON.stringify({ seq }), t.getNow()));
      expect(r.status).toBe(200);
    }
    expect(await pullB()).toEqual([]);
  });
});
