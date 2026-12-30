// Signs the published lists, so the app can tell a list really came from this service (and not from a hacked
// network, cache or look-alike server). ECDSA P-256 with SHA-256, the raw r||s form WebCrypto gives, in base64.
// The private key is a JWK kept as a secret (SIGNING_KEY); the app holds the matching public key.

/**
 * The same as [signerFromJwk], but the key is read on the first signature, inside the request that needs it, and only a
 * finished key is kept. A promise shared between requests never settles on Cloudflare when its first request has ended.
 */
export function lazySigner(jwkJson, report = null) {
  let ready = null;
  return async (text) => {
    ready ??= await signerFromJwk(jwkJson, report);
    return ready ? ready(text) : null;
  };
}

/** A function text -> base64 signature, or null when no usable key is configured (reported once to [report]). */
export async function signerFromJwk(jwkJson, report = null) {
  if (!jwkJson) return null;
  let key;
  try {
    key = await crypto.subtle.importKey("jwk", JSON.parse(jwkJson), { name: "ECDSA", namedCurve: "P-256" }, false, ["sign"]);
  } catch (e) {
    // A broken secret must not take the service down: lists are then simply not signed, and the app ignores them.
    console.error("signing key unusable");
    await report?.(e, { where: "signing_key" });
    return null;
  }
  return async (text) => {
    const sig = new Uint8Array(await crypto.subtle.sign({ name: "ECDSA", hash: "SHA-256" }, key, new TextEncoder().encode(text)));
    let s = "";
    for (const b of sig) s += String.fromCharCode(b);
    return btoa(s);
  };
}
