/**
 * On-device verification of a ticket's signed QR payload, so a scanner can tell a genuine ticket
 * from a forged/expired one with NO network. Mirrors the server's TicketQrVerifier exactly:
 * payload = "<kid>.<base64url(json)>.<base64url(RS256 signature)>", signature computed over the
 * ASCII bytes of the middle segment, json keys tid/eid/tt/vf/vu/iat (vf/vu/iat in epoch seconds)
 * plus an optional `me` (max entries, written only when above 1).
 *
 * The verdict is PROVISIONAL: it can never prove a ticket hasn't already been used elsewhere, or
 * been voided after issuance - only the server can decide that (and always re-verifies on sync).
 */

import { TICKETING_SERVICE_URL } from '../api/client';

export type LocalVerdict =
  | 'VALID'
  | 'INVALID_SIGNATURE'
  | 'NOT_YET_VALID'
  | 'EXPIRED_WINDOW'
  /** No public key available (never fetched while online, or unknown kid while offline). */
  | 'UNVERIFIABLE';

export interface TicketClaims {
  ticketId: string;
  eventId: string;
  ticketTypeId: string;
  validFrom: number;
  validUntil: number;
  issuedAt: number;
  /** Scans this ticket allows (claim `me`, absent = 1). */
  maxEntries: number;
}

export interface LocalVerification {
  verdict: LocalVerdict;
  claims?: TicketClaims;
}

export type KeyStore = ReadonlyMap<string, CryptoKey>;

const RSA_PARAMS = { name: 'RSASSA-PKCS1-v1_5', hash: 'SHA-256' } as const;
const JWKS_STORAGE_KEY = 'ticketing.jwks';

function base64UrlToBytes(value: string): Uint8Array {
  const padded = value.replace(/-/g, '+').replace(/_/g, '/').padEnd(Math.ceil(value.length / 4) * 4, '=');
  const binary = atob(padded);
  const bytes = new Uint8Array(binary.length);
  for (let i = 0; i < binary.length; i++) bytes[i] = binary.charCodeAt(i);
  return bytes;
}

/** Pure and synchronous apart from the signature check - the part worth unit-testing. */
export async function verifyWithKeys(qrPayload: string, keys: KeyStore, nowSeconds: number): Promise<LocalVerification> {
  const parts = qrPayload.trim().split('.');
  if (parts.length !== 3) return { verdict: 'INVALID_SIGNATURE' };
  const [kid, payloadB64, signatureB64] = parts;

  const key = keys.get(kid);
  if (!key) return { verdict: keys.size === 0 ? 'UNVERIFIABLE' : 'INVALID_SIGNATURE' };

  let valid: boolean;
  try {
    valid = await crypto.subtle.verify(
      RSA_PARAMS,
      key,
      base64UrlToBytes(signatureB64) as BufferSource,
      new TextEncoder().encode(payloadB64) as BufferSource,
    );
  } catch {
    return { verdict: 'INVALID_SIGNATURE' };
  }
  if (!valid) return { verdict: 'INVALID_SIGNATURE' };

  let claims: TicketClaims;
  try {
    const json = JSON.parse(new TextDecoder().decode(base64UrlToBytes(payloadB64)));
    claims = {
      ticketId: json.tid,
      eventId: json.eid,
      ticketTypeId: json.tt,
      validFrom: json.vf,
      validUntil: json.vu,
      issuedAt: json.iat,
      maxEntries: Number.isInteger(json.me) && json.me > 1 ? json.me : 1,
    };
  } catch {
    return { verdict: 'INVALID_SIGNATURE' };
  }

  if (nowSeconds < claims.validFrom) return { verdict: 'NOT_YET_VALID', claims };
  if (nowSeconds > claims.validUntil) return { verdict: 'EXPIRED_WINDOW', claims };
  return { verdict: 'VALID', claims };
}

interface Jwk extends JsonWebKey {
  kid?: string;
}

async function importJwks(jwks: { keys: Jwk[] }): Promise<Map<string, CryptoKey>> {
  const keys = new Map<string, CryptoKey>();
  for (const jwk of jwks.keys) {
    if (!jwk.kid) continue;
    try {
      keys.set(jwk.kid, await crypto.subtle.importKey('jwk', jwk, RSA_PARAMS, false, ['verify']));
    } catch {
      // A malformed key in the set must not disable verification with the good ones.
    }
  }
  return keys;
}

let cache: Map<string, CryptoKey> | null = null;
let lastRefreshAttempt = 0;
const MIN_REFRESH_INTERVAL_MS = 30_000;

/** Loads keys cached from a previous online session (survives reloads and offline starts). */
async function loadCached(): Promise<Map<string, CryptoKey>> {
  if (cache) return cache;
  try {
    const raw = localStorage.getItem(JWKS_STORAGE_KEY);
    cache = raw ? await importJwks(JSON.parse(raw)) : new Map();
  } catch {
    cache = new Map();
  }
  return cache;
}

/** Fetches the ticket-signing public key set and caches it. Returns false if it could not (offline). */
export async function refreshPublicKeys(): Promise<boolean> {
  try {
    const response = await fetch(`${TICKETING_SERVICE_URL}/.well-known/jwks.json`);
    if (!response.ok) return false;
    const jwks = await response.json();
    const keys = await importJwks(jwks);
    if (keys.size === 0) return false;
    cache = keys;
    try {
      localStorage.setItem(JWKS_STORAGE_KEY, JSON.stringify(jwks));
    } catch {
      // Storage full/unavailable: keys still work for this session.
    }
    return true;
  } catch {
    return false;
  }
}

export async function hasCachedKeys(): Promise<boolean> {
  return (await loadCached()).size > 0;
}

/** Verifies a scanned payload with whatever keys are available, fetching them only if needed and possible. */
export async function verifyScan(qrPayload: string, nowSeconds = Math.floor(Date.now() / 1000)): Promise<LocalVerification> {
  let keys = await loadCached();
  const kid = qrPayload.trim().split('.')[0];
  if (!keys.has(kid) && navigator.onLine && Date.now() - lastRefreshAttempt > MIN_REFRESH_INTERVAL_MS) {
    lastRefreshAttempt = Date.now(); // throttled: garbage/forged codes must not hammer the JWKS endpoint
    // Unknown kid (first run, or the server rotated its key): try once to refresh.
    if (await refreshPublicKeys()) keys = await loadCached();
  }
  return verifyWithKeys(qrPayload, keys, nowSeconds);
}
