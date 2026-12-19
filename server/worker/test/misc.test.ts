import { describe, it, expect } from 'vitest';
import { setup } from './helpers';

describe('feedback', () => {
  it('stores feedback from the app with a valid integrity token', async () => {
    const t = setup();
    const res = await t.fetch(new Request('https://api.test/v1/feedback', {
      method: 'POST', headers: { 'x-integrity-token': 'good-token', 'content-type': 'application/json' },
      body: JSON.stringify({ app: 'sms', category: 'bug', text: 'The Finance tab is slow', app_version: '2026.12.19' }),
    }));
    expect(res.status).toBe(201);
    const row = t.db._raw.prepare('SELECT * FROM feedback').get() as any;
    expect(row.text).toBe('The Finance tab is slow');
    expect(Object.keys(row).sort()).toEqual(['app', 'app_version', 'category', 'created_at', 'id', 'screenshot', 'text']);
  });
  it('refuses without integrity, unknown app or category, and too much text', async () => {
    const t = setup();
    const post = (h: Record<string, string>, b: object) => t.fetch(new Request('https://api.test/v1/feedback', { method: 'POST', headers: h, body: JSON.stringify(b) }));
    expect((await post({}, { app: 'sms', category: 'bug', text: 'x' })).status).toBe(403);
    expect((await post({ 'x-integrity-token': 'good-token' }, { app: 'other', category: 'bug', text: 'x' })).status).toBe(400);
    expect((await post({ 'x-integrity-token': 'good-token' }, { app: 'sms', category: 'rant', text: 'x' })).status).toBe(400);
    expect((await post({ 'x-integrity-token': 'good-token' }, { app: 'sms', category: 'bug', text: 'x'.repeat(5001) })).status).toBe(413);
  });
});

describe('remote config', () => {
  it('serves the signed file and its signature', async () => {
    const t = setup();
    t.db._raw.prepare('INSERT INTO config (app, version, body, sig, updated_at) VALUES (?,?,?,?,?)').run('sms', 1, '{"schema":1}', 'c2ln', 1);
    const body = await t.fetch(new Request('https://api.test/config/sms/v1.json'));
    expect(body.status).toBe(200);
    expect(await body.text()).toBe('{"schema":1}');
    expect(body.headers.get('etag')).toBeTruthy();
    const sig = await t.fetch(new Request('https://api.test/config/sms/v1.json.sig'));
    expect(await sig.text()).toBe('c2ln');
  });
  it('answers 304 for a matching ETag and 404 for unknown apps', async () => {
    const t = setup();
    t.db._raw.prepare('INSERT INTO config (app, version, body, sig, updated_at) VALUES (?,?,?,?,?)').run('sms', 1, '{"schema":1}', 'c2ln', 1);
    const first = await t.fetch(new Request('https://api.test/config/sms/v1.json'));
    const etag = first.headers.get('etag')!;
    expect((await t.fetch(new Request('https://api.test/config/sms/v1.json', { headers: { 'if-none-match': etag } }))).status).toBe(304);
    expect((await t.fetch(new Request('https://api.test/config/nope/v1.json'))).status).toBe(404);
  });
});

describe('routing', () => {
  it('unknown routes are 404 and never echo input', async () => {
    const t = setup();
    const res = await t.fetch(new Request('https://api.test/v1/<script>'));
    expect(res.status).toBe(404);
    expect(await res.text()).not.toContain('<script>');
  });
  it('has no route that accepts message text for parsing', async () => {
    const t = setup();
    for (const p of ['/v1/parse', '/v1/classify', '/v1/sms']) {
      expect((await t.fetch(new Request('https://api.test' + p, { method: 'POST', body: '{}' }))).status).toBe(404);
    }
  });
});
