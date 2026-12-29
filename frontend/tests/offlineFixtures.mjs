import { bytesToB64u } from '../src/offline/trustBundle.js';
const RSA = { name: 'RSASSA-PKCS1-v1_5', hash: 'SHA-256', modulusLength: 2048, publicExponent: new Uint8Array([1, 0, 1]) };
export async function newKey(kid) {
  const k = await crypto.subtle.generateKey(RSA, true, ['sign', 'verify']);
  const jwk = await crypto.subtle.exportKey('jwk', k.publicKey);
  return { kid, priv: k.privateKey, jwk: { ...jwk, kid } };
}
const enc = (s) => new TextEncoder().encode(s);
const sign = async (k, s) => bytesToB64u(new Uint8Array(await crypto.subtle.sign('RSASSA-PKCS1-v1_5', k.priv, enc(s))));
export const json64 = (o) => bytesToB64u(enc(JSON.stringify(o)));
export async function makeQr(key, claims, kid = key.kid) {
  const data = json64(claims); return `${kid}.${data}.${await sign(key, data)}`;
}
export async function makeBundleJws(key, payload, header = { alg: 'RS256', kid: key.kid }) {
  const h = json64(header), p = json64(payload); return `${h}.${p}.${await sign(key, `${h}.${p}`)}`;
}
export const ids = { event: '11111111-1111-4111-8111-111111111111', ticket: '22222222-2222-4222-8222-222222222222', type: '33333333-3333-4333-8333-333333333333', designation: '44444444-4444-4444-8444-444444444444', device: '55555555-5555-4555-8555-555555555555', other: '66666666-6666-4666-8666-666666666666' };
