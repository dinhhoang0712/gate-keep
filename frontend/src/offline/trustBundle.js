// WP08-C: trust bundle (JWS RS256) and QR verification by kid (ADR-B08-03, D-B08-30). Native Web Crypto only.
const RSA = { name: 'RSASSA-PKCS1-v1_5', hash: 'SHA-256' };
const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
export function b64uToBytes(v) {
  if (typeof v !== 'string' || !/^[A-Za-z0-9_-]*$/.test(v)) throw new Error('BAD_B64');
  const s = v.replace(/-/g, '+').replace(/_/g, '/'); const p = s + '='.repeat((4 - (s.length % 4)) % 4);
  return Uint8Array.from(atob(p), (c) => c.charCodeAt(0));
}
export const bytesToB64u = (b) => btoa(String.fromCharCode(...b)).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
const dec = (b) => JSON.parse(new TextDecoder().decode(b));
async function importVerify(jwk) {
  if (!jwk || jwk.kty !== 'RSA') throw new Error('BAD_KEY');
  const { d, p, q, dp, dq, qi, ...pub } = jwk; void d; void p; void q; void dp; void dq; void qi; // never import private material
  return crypto.subtle.importKey('jwk', { ...pub, alg: 'RS256', ext: true }, RSA, false, ['verify']);
}
/**
 * Verify a bundle against a PINNED verification key (supplied at activation over the authenticated channel).
 * Keys embedded in the bundle are never used to verify the bundle itself (no self-trust).
 * clock: {estimateMs, uncertaintyMs}. Returns {ok, reason, bundle}.
 */
export async function verifyTrustBundle(jws, pinned, { clock, eventId } = {}) {
  try {
    // `pinned` is one {kid, jwk} or a list of them (manual rotation: the current key plus keys that still verify bundles in circulation).
    const pins = (Array.isArray(pinned) ? pinned : [pinned]).filter((p) => p?.jwk && p.kid);
    if (!pins.length) return { ok: false, reason: 'NO_PINNED_KEY' };
    const parts = String(jws).split('.'); if (parts.length !== 3) return { ok: false, reason: 'MALFORMED' };
    const header = dec(b64uToBytes(parts[0]));
    if (header.alg !== 'RS256') return { ok: false, reason: 'BAD_ALG' };
    const pin = pins.find((p) => p.kid === header.kid);
    if (!pin) return { ok: false, reason: 'UNKNOWN_BUNDLE_KID' };
    const key = await importVerify(pin.jwk);
    const ok = await crypto.subtle.verify(RSA, key, b64uToBytes(parts[2]), new TextEncoder().encode(`${parts[0]}.${parts[1]}`));
    if (!ok) return { ok: false, reason: 'BAD_SIGNATURE' };
    const b = dec(b64uToBytes(parts[1]));
    for (const f of ['designationId', 'eventId', 'deviceId']) if (!UUID.test(b[f] ?? '')) return { ok: false, reason: 'MALFORMED' };
    if (!Number.isInteger(b.authorityEpoch) || !Number.isFinite(b.notBefore) || !Number.isFinite(b.notAfter) || !Array.isArray(b.qrKeys)) return { ok: false, reason: 'MALFORMED' };
    if (eventId && b.eventId.toLowerCase() !== eventId.toLowerCase()) return { ok: false, reason: 'WRONG_EVENT' };
    if (!clock || !Number.isFinite(clock.estimateMs)) return { ok: false, reason: 'NO_TRUSTED_CLOCK' };
    const u = clock.uncertaintyMs ?? 0;
    if (!Number.isFinite(u) || u < 0) return { ok: false, reason: 'NO_TRUSTED_CLOCK' }; // an impossible uncertainty must never widen acceptance (a negative value would weaken the expiry check)
    if (clock.estimateMs + u >= b.notAfter) return { ok: false, reason: 'BUNDLE_EXPIRED' };
    if (clock.estimateMs - u < b.notBefore) return { ok: false, reason: 'BUNDLE_NOT_YET_VALID' };
    return { ok: true, bundle: b };
  } catch { return { ok: false, reason: 'MALFORMED' }; }
}
/** verdict: VALID | MALFORMED | UNKNOWN_KID | KEY_REVOKED | KEY_EXPIRED | INVALID_SIGNATURE | BAD_CLAIMS */
export async function verifyQr(payload, bundle, { nowSec } = {}) {
  try {
    if (typeof payload !== 'string' || payload.length > 4096) return { verdict: 'MALFORMED' };
    const parts = payload.split('.'); if (parts.length !== 3) return { verdict: 'MALFORMED' };
    const [kid, data, sig] = parts;
    const entry = bundle.qrKeys.find((k) => k.kid === kid);
    if (!entry) return { verdict: 'UNKNOWN_KID' };
    if (entry.status === 'REVOKED') return { verdict: 'KEY_REVOKED' };
    if (Number.isFinite(entry.verifyUntil) && Number.isFinite(nowSec) && nowSec > entry.verifyUntil) return { verdict: 'KEY_EXPIRED' };
    const key = await importVerify(entry.jwk);
    if (!await crypto.subtle.verify(RSA, key, b64uToBytes(sig), new TextEncoder().encode(data))) return { verdict: 'INVALID_SIGNATURE' };
    const c = dec(b64uToBytes(data));
    if (![c.tid, c.eid, c.tt].every((v) => typeof v === 'string' && UUID.test(v)) || !Number.isFinite(c.vf) || !Number.isFinite(c.vu) || c.vu <= c.vf) return { verdict: 'BAD_CLAIMS' };
    return { verdict: 'VALID', claims: { ticketId: c.tid.toLowerCase(), eventId: c.eid.toLowerCase(), ticketTypeId: c.tt.toLowerCase(), validFrom: c.vf, validUntil: c.vu, maxEntries: Number.isInteger(c.me) && c.me > 0 ? c.me : 1 } };
  } catch { return { verdict: 'MALFORMED' }; }
}
