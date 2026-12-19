// Request signing shared with the Android app (sms/household RequestSigner):
// canonical = METHOD \n PATH(with query) \n TIMESTAMP_MS \n hex(SHA-256(body))
const enc = new TextEncoder();

export async function sha256Hex(data: Uint8Array<ArrayBuffer>): Promise<string> {
  const d = await crypto.subtle.digest('SHA-256', data);
  return [...new Uint8Array(d)].map(b => b.toString(16).padStart(2, '0')).join('');
}

export async function canonicalString(method: string, path: string, timestampMs: number | string, body: Uint8Array<ArrayBuffer>): Promise<string> {
  return [method.toUpperCase(), path, String(timestampMs), await sha256Hex(body)].join('\n');
}

export async function verifyDeviceSignature(publicKey: Uint8Array<ArrayBuffer>, canonical: string, signature: Uint8Array<ArrayBuffer>): Promise<boolean> {
  try {
    const key = await crypto.subtle.importKey('raw', publicKey, { name: 'Ed25519' }, false, ['verify']);
    return await crypto.subtle.verify({ name: 'Ed25519' }, key, signature, enc.encode(canonical));
  } catch {
    return false;
  }
}

export function b64decode(s: string): Uint8Array<ArrayBuffer> | null {
  if (!/^[A-Za-z0-9+/]*={0,2}$/.test(s) || s.length % 4 !== 0) return null;
  try {
    const bin = atob(s);
    return Uint8Array.from(bin, c => c.charCodeAt(0));
  } catch {
    return null;
  }
}
