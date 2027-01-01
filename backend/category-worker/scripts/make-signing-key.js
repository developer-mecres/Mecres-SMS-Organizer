// Makes the key pair that signs the published lists. Run once, before the first deploy:
//   node scripts/make-signing-key.js
// Then: npx wrangler secret put SIGNING_KEY   (paste the private key line)
// and put the public key line in the app (Community.PUBLIC_KEY). Keep the private key nowhere else.
const pair = await crypto.subtle.generateKey({ name: "ECDSA", namedCurve: "P-256" }, true, ["sign", "verify"]);
const jwk = await crypto.subtle.exportKey("jwk", pair.privateKey);
const spki = new Uint8Array(await crypto.subtle.exportKey("spki", pair.publicKey));
console.log("Private key (SIGNING_KEY secret):");
console.log(JSON.stringify(jwk));
console.log("\nPublic key (app):");
console.log(Buffer.from(spki).toString("base64"));
