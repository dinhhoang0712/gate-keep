import { describe, expect, it } from 'vitest';
import { verifyWithKeys } from './qrVerify';

/**
 * Compatibility check against a REAL ticketing-platform: proves this verifier accepts what the
 * backend's TicketQrSigner actually produces (not just what our own test signer produces).
 * Skipped unless LIVE_QR and LIVE_JWKS are provided, e.g. by the script in docs/setup.md.
 */
const live = process.env.LIVE_QR && process.env.LIVE_JWKS;

describe.skipIf(!live)('live backend QR', () => {
  it('verifies a payload signed by the real backend using its published JWKS', async () => {
    const jwks = JSON.parse(process.env.LIVE_JWKS!);
    const keys = new Map<string, CryptoKey>();
    for (const jwk of jwks.keys) {
      keys.set(jwk.kid, await crypto.subtle.importKey('jwk', jwk, { name: 'RSASSA-PKCS1-v1_5', hash: 'SHA-256' }, false, ['verify']));
    }
    const result = await verifyWithKeys(process.env.LIVE_QR!, keys, Math.floor(Date.now() / 1000));
    expect(result.verdict).toBe('VALID');
    expect(result.claims?.ticketId).toBeTruthy();

    // Flip a character in the MIDDLE of the signature: the final base64url char only carries
    // padding bits, so changing it can decode to the identical bytes and not tamper anything.
    const [kid, payload, signature] = process.env.LIVE_QR!.split('.');
    const mid = Math.floor(signature.length / 2);
    const tampered = `${kid}.${payload}.${signature.slice(0, mid)}${signature[mid] === 'A' ? 'B' : 'A'}${signature.slice(mid + 1)}`;
    expect((await verifyWithKeys(tampered, keys, Math.floor(Date.now() / 1000))).verdict).toBe('INVALID_SIGNATURE');
  });
});
