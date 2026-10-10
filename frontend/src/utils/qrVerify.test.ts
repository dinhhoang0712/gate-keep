import { beforeAll, describe, expect, it } from 'vitest';
import { verifyWithKeys, type KeyStore } from './qrVerify';

const RSA = { name: 'RSASSA-PKCS1-v1_5', hash: 'SHA-256' } as const;
const NOW = 1_800_000_000;

function b64url(bytes: Uint8Array): string {
  let binary = '';
  bytes.forEach((b) => (binary += String.fromCharCode(b)));
  return btoa(binary).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
}

/** Builds a payload exactly the way the backend's TicketQrSigner does. */
async function sign(privateKey: CryptoKey, kid: string, claims: Record<string, unknown>): Promise<string> {
  const payload = b64url(new TextEncoder().encode(JSON.stringify(claims)));
  const signature = new Uint8Array(await crypto.subtle.sign(RSA, privateKey, new TextEncoder().encode(payload)));
  return `${kid}.${payload}.${b64url(signature)}`;
}

const claims = (vf: number, vu: number) => ({ tid: 't-1', eid: 'e-1', tt: 'tt-1', vf, vu, iat: vf });

describe('verifyWithKeys', () => {
  let privateKey: CryptoKey;
  let keys: KeyStore;

  beforeAll(async () => {
    const pair = await crypto.subtle.generateKey({ ...RSA, modulusLength: 2048, publicExponent: new Uint8Array([1, 0, 1]) }, true, [
      'sign',
      'verify',
    ]);
    privateKey = pair.privateKey;
    keys = new Map([['k1', pair.publicKey]]);
  });

  it('accepts a genuine ticket inside its window and exposes its claims', async () => {
    const qr = await sign(privateKey, 'k1', claims(NOW - 100, NOW + 100));
    const result = await verifyWithKeys(qr, keys, NOW);
    expect(result.verdict).toBe('VALID');
    expect(result.claims).toMatchObject({ ticketId: 't-1', eventId: 'e-1', validUntil: NOW + 100 });
  });

  it('reads the entry limit from the signed `me` claim and defaults to a single entry', async () => {
    const plain = await verifyWithKeys(await sign(privateKey, 'k1', claims(NOW - 100, NOW + 100)), keys, NOW);
    expect(plain.claims?.maxEntries).toBe(1);
    const pass = await verifyWithKeys(await sign(privateKey, 'k1', { ...claims(NOW - 100, NOW + 100), me: 3 }), keys, NOW);
    expect(pass.claims?.maxEntries).toBe(3);
  });

  it('rejects a payload whose claims were tampered with after signing', async () => {
    const qr = await sign(privateKey, 'k1', claims(NOW - 100, NOW + 100));
    const [kid, , sig] = qr.split('.');
    const forged = b64url(new TextEncoder().encode(JSON.stringify(claims(NOW - 100, NOW + 999_999))));
    expect((await verifyWithKeys(`${kid}.${forged}.${sig}`, keys, NOW)).verdict).toBe('INVALID_SIGNATURE');
  });

  it('rejects a signature made by a different key', async () => {
    const other = await crypto.subtle.generateKey({ ...RSA, modulusLength: 2048, publicExponent: new Uint8Array([1, 0, 1]) }, true, ['sign', 'verify']);
    const qr = await sign(other.privateKey, 'k1', claims(NOW - 100, NOW + 100));
    expect((await verifyWithKeys(qr, keys, NOW)).verdict).toBe('INVALID_SIGNATURE');
  });

  it('distinguishes not-yet-valid from expired', async () => {
    const early = await sign(privateKey, 'k1', claims(NOW + 50, NOW + 100));
    const late = await sign(privateKey, 'k1', claims(NOW - 100, NOW - 50));
    expect((await verifyWithKeys(early, keys, NOW)).verdict).toBe('NOT_YET_VALID');
    expect((await verifyWithKeys(late, keys, NOW)).verdict).toBe('EXPIRED_WINDOW');
  });

  it('reports UNVERIFIABLE (not INVALID) when no key has ever been cached', async () => {
    const qr = await sign(privateKey, 'k1', claims(NOW - 100, NOW + 100));
    expect((await verifyWithKeys(qr, new Map(), NOW)).verdict).toBe('UNVERIFIABLE');
  });

  it('rejects malformed input without throwing', async () => {
    for (const junk of ['', 'garbage', 'a.b', 'k1.!!!.???']) {
      expect((await verifyWithKeys(junk, keys, NOW)).verdict).toBe('INVALID_SIGNATURE');
    }
  });
});
