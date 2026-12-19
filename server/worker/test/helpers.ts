import { webcrypto as c } from 'node:crypto';
import { createHandler, type Deps } from '../src/handler';
import { makeD1 } from './d1-shim';

const enc = new TextEncoder();
export const b64 = (b: Uint8Array) => Buffer.from(b).toString('base64');
export const hex = (b: ArrayBuffer) => Buffer.from(b).toString('hex');

export async function newDevice() {
  const kp = (await c.subtle.generateKey({ name: 'Ed25519' }, true, ['sign', 'verify'])) as CryptoKeyPair;
  const pub = new Uint8Array(await c.subtle.exportKey('raw', kp.publicKey));
  return { kp, pub, id: '' };
}

export type Device = Awaited<ReturnType<typeof newDevice>>;

export function setup(overrides: Partial<Deps> = {}) {
  const db = makeD1();
  let now = 1_766_163_420_000;
  const limiterCalls: string[] = [];
  const deps: Deps = {
    now: () => now,
    verifyIntegrity: async (token: string) => token === 'good-token',
    rateLimit: async (key: string) => { limiterCalls.push(key); return true; },
    ...overrides,
  };
  const handler = createHandler(deps);
  const env = { DB: db } as any;
  return {
    db, env, limiterCalls,
    setNow: (n: number) => { now = n; },
    getNow: () => now,
    fetch: (req: Request) => handler(req, env),
  };
}

export async function signed(dev: Device, method: string, path: string, body: string | null, ts: number) {
  const bodyBytes = enc.encode(body ?? '');
  const bodyHash = hex(await c.subtle.digest('SHA-256', bodyBytes));
  const canonical = [method, path, String(ts), bodyHash].join('\n');
  const sig = new Uint8Array(await c.subtle.sign({ name: 'Ed25519' }, dev.kp.privateKey, enc.encode(canonical)));
  return new Request('https://api.test' + path, {
    method,
    body: body ?? undefined,
    headers: { 'content-type': 'application/json', 'x-device-id': dev.id, 'x-timestamp': String(ts), 'x-signature': b64(sig) },
  });
}

export async function register(t: ReturnType<typeof setup>, dev: Device) {
  const res = await t.fetch(new Request('https://api.test/v1/household/devices', {
    method: 'POST', headers: { 'content-type': 'application/json', 'x-integrity-token': 'good-token' },
    body: JSON.stringify({ public_key: b64(dev.pub), package: 'com.mecres.smsorganizer' }),
  }));
  const json = (await res.json()) as any;
  dev.id = json.device_id;
  return res;
}

export async function sha256hex(s: Uint8Array<ArrayBuffer>) { return hex(await c.subtle.digest('SHA-256', s)); }
