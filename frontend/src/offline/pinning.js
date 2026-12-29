// BATCH-08: manual public-key pinning (D-B08-44). The keys come from the authenticated admin provisioning channel; the operator also types the
// fingerprint(s) read out of band, and every key must match one of them. A key found inside a bundle is never trusted (trustBundle.js).
const hex = (buf) => [...new Uint8Array(buf)].map((b) => b.toString(16).padStart(2, '0')).join('');

/** RFC 7638 SHA-256 thumbprint of an RSA public JWK, lower-case hex (matches the server's Nimbus computeThumbprint). */
export async function jwkFingerprint(jwk) {
  if (!jwk || jwk.kty !== 'RSA' || !jwk.n || !jwk.e) throw new Error('BAD_KEY');
  return hex(await crypto.subtle.digest('SHA-256', new TextEncoder().encode(`{"e":"${jwk.e}","kty":"RSA","n":"${jwk.n}"}`)));
}

/** keysText: a JWK or an array of JWKs (each with kid). fingerprintsText: fingerprints separated by whitespace/commas/semicolons. */
export async function parsePins(keysText, fingerprintsText) {
  let parsed;
  try { parsed = JSON.parse(keysText); } catch { return { ok: false, reason: 'NO_PINNED_KEY' }; }
  const list = Array.isArray(parsed) ? parsed : [parsed];
  const given = new Set(String(fingerprintsText || '').toLowerCase().split(/[\s,;:]+/).filter(Boolean));
  if (!given.size) return { ok: false, reason: 'FINGERPRINT_REQUIRED' };
  const pins = [];
  for (const jwk of list) {
    if (!jwk?.kid) return { ok: false, reason: 'NO_PINNED_KEY' };
    let fp; try { fp = await jwkFingerprint(jwk); } catch { return { ok: false, reason: 'NO_PINNED_KEY' }; }
    if (!given.has(fp)) return { ok: false, reason: 'FINGERPRINT_MISMATCH', kid: jwk.kid };
    const { d, p, q, dp, dq, qi, ...pub } = jwk; void d; void p; void q; void dp; void dq; void qi; // never keep private material
    pins.push({ kid: jwk.kid, jwk: pub, fingerprint: fp });
  }
  return { ok: true, pins };
}
