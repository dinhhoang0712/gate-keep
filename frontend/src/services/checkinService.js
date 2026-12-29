// Online-only scanner client (BATCH-07, D-B07-06). A network failure, timeout, 5xx or malformed answer is NEVER an admission:
// it yields an `unresolved` result the operator must retry with the SAME logical request (same idempotencyKey + clientCheckinAt)
// or abandon. Offline verification (checkinCrypto/checkinStore) is intentionally not used here; it is kept for BATCH-08.
const base = (import.meta.env?.VITE_TICKETING_SERVICE_URL || 'http://localhost:8091').replace(/\/$/, '');

export const KNOWN_OUTCOMES = ['ACCEPTED', 'DUPLICATE', 'INVALID_SIGNATURE', 'WRONG_EVENT', 'EXPIRED_WINDOW', 'TICKET_VOIDED',
  'EVENT_CANCELLED', 'EVENT_NOT_ACTIVE', 'DEVICE_NOT_FOUND', 'DEVICE_REVOKED'];
export const UNRESOLVED_MESSAGE = 'Chưa xác nhận được kết quả soát vé. Không cho phép vào cửa cho đến khi hệ thống xác nhận.';
export const MAX_QR_LENGTH = 4096;

/** One deliberate scan = one logical request. Retrying must reuse this object unchanged. */
export function newScanAttempt(payload, now = new Date(), uuid = () => crypto.randomUUID()) {
  return Object.freeze({ qrPayload: payload, idempotencyKey: uuid(), clientCheckinAt: now.toISOString() });
}

/** Pure: turn an HTTP status + parsed body into a scanner decision. Only a fully validated 2xx body can admit. */
export function interpretScanResponse(attempt, status, body) {
  if (status === 409) return { kind: 'conflict' };
  if (status === 429) return { kind: 'unresolved', reason: 'RATE_LIMITED' };
  if (status < 200 || status >= 300) return { kind: 'unresolved', reason: `HTTP_${status}` };
  const valid = body && typeof body === 'object' && KNOWN_OUTCOMES.includes(body.outcome) && !body.error
    && Number.isFinite(Date.parse(body.serverReceivedAt))
    && (!body.idempotencyKey || body.idempotencyKey === attempt.idempotencyKey)
    && (body.outcome !== 'ACCEPTED' || (body.ticketId && Number.isInteger(body.entryNo) && body.entryNo >= 1));
  if (!valid) return { kind: 'unresolved', reason: 'INVALID_RESPONSE' };
  return { kind: 'result', result: { ...body, clientCheckinAt: attempt.clientCheckinAt, idempotencyKey: attempt.idempotencyKey } };
}

async function call(path, key, { method = 'GET', body, timeoutMs = 12000 } = {}) {
  const headers = { 'X-Device-Key': key };
  if (body) headers['Content-Type'] = 'application/json';
  const response = await fetch(`${base}${path}`, { method, headers, ...(body ? { body: JSON.stringify(body) } : {}), signal: AbortSignal.timeout(timeoutMs) });
  let json = null;
  try { json = await response.json(); } catch { /* body is optional for error statuses */ }
  return { status: response.status, json };
}

export async function submitAttempt(key, attempt) {
  try {
    const { status, json } = await call('/api/checkin', key, { method: 'POST', body: { qrPayload: attempt.qrPayload, idempotencyKey: attempt.idempotencyKey, clientCheckinAt: attempt.clientCheckinAt } });
    return interpretScanResponse(attempt, status, json);
  } catch {
    return { kind: 'unresolved', reason: 'NETWORK' };
  }
}

/** Verifies the credential and returns the device's authorised scope; the key is only ever sent as a header. */
export async function fetchSession(key) {
  try {
    const { status, json } = await call('/api/checkin/device/session', key);
    if (status === 401) return { kind: 'unauthorized' };
    if (status === 200 && json?.deviceId) return { kind: 'ok', session: json };
    return { kind: 'unresolved' };
  } catch { return { kind: 'unresolved' }; }
}

export async function fetchRecent(key, limit = 20) {
  try {
    const { status, json } = await call(`/api/checkin/device/records?limit=${limit}`, key);
    if (status === 200 && Array.isArray(json)) return { kind: 'ok', rows: json };
    return { kind: status === 401 ? 'unauthorized' : 'unresolved' };
  } catch { return { kind: 'unresolved' }; }
}

/** Remove the credential stored by the pre-BATCH-07 portal (it is now memory-only). Touches that one key only. */
export function purgeLegacyStoredKey(storage = globalThis.localStorage) {
  try { storage?.removeItem('eventhub-device-key'); } catch { /* storage may be unavailable */ }
}
