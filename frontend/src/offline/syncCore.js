// WP08-E: sync v2 client core (PROPOSAL contract, not approved: D-B08-04). Pure, deterministic.
// Invariants: only per-item acknowledgements change an item's terminal state; ackedThroughSeq/watermark are
// informational and NEVER authorise deletion; nothing is removed from the queue by this module.
export const Item = Object.freeze({ PENDING: 'PENDING', SENDING: 'SENDING', ACKED: 'ACKED', BLOCKED: 'BLOCKED' });
export const Kind = Object.freeze({ ADMISSION: 'ADMISSION', OBSERVATION: 'OBSERVATION' });
export const BATCH_MAX = 500;
export const BACKOFF = Object.freeze({ baseMs: 1_000, maxMs: 60_000 });

export function backoffMs(attempts, rand01 = 0.5) {
  const exp = Math.min(BACKOFF.maxMs, BACKOFF.baseMs * 2 ** Math.max(0, attempts - 1));
  return Math.round(exp * (0.5 + rand01 / 2)); // equal-jitter; rand01 injected for determinism
}
/** Classify at capture time (Rule S0): only PROVISIONAL_ADMIT is an admission candidate. */
export const kindFor = (decision) => (decision === 'PROVISIONAL_ADMIT' ? Kind.ADMISSION : Kind.OBSERVATION);

/** Choose items for the next admission batch: ascending seq, ready, <= max. Does not mutate. */
export function selectBatch(items, now, max = BATCH_MAX) {
  return items.filter((i) => i.kind === Kind.ADMISSION && i.state === Item.PENDING && (i.nextAttemptAt ?? 0) <= now)
    .sort((a, b) => a.seq - b.seq).slice(0, Math.min(max, BATCH_MAX));
}
export function selectObservations(items, now, max = BATCH_MAX) {
  return items.filter((i) => i.kind === Kind.OBSERVATION && i.state === Item.PENDING && (i.nextAttemptAt ?? 0) <= now)
    .sort((a, b) => a.seq - b.seq).slice(0, Math.min(max, BATCH_MAX));
}
const TERMINAL_OUTCOMES = new Set(['ACCEPTED', 'DUPLICATE', 'INVALID_SIGNATURE', 'EXPIRED_WINDOW', 'TICKET_VOIDED', 'EVENT_CANCELLED', 'EVENT_NOT_ACTIVE', 'WRONG_EVENT', 'DEVICE_REVOKED', 'AUTHORITY_EXPIRED', 'NOT_AUTHORIZED', 'RECORDED']);
const TEMP_ERRORS = new Set(['TEMPORARY_FAILURE']);

/**
 * Apply a response to the SENDING items of one request. Returns new item array (immutable) + summary.
 * response: {items:[{idempotencyKey, outcome?|error?}], watermark?, gaps?}
 * An item missing from the response, or with a temporary/unknown error, returns to PENDING with backoff.
 * A payload-level error is never treated as success. watermark is ignored for state decisions.
 */
export function applyResponse(items, requestKeys, response, now, rand01 = 0.5) {
  const byKey = new Map((response?.items ?? []).map((r) => [r.idempotencyKey, r]));
  const sent = new Set(requestKeys);
  const out = items.map((i) => {
    if (!sent.has(i.idempotencyKey) || i.state !== Item.SENDING) return i;
    const r = byKey.get(i.idempotencyKey);
    if (r && !r.error && TERMINAL_OUTCOMES.has(r.outcome)) return { ...i, state: Item.ACKED, serverOutcome: r.outcome, ackedAt: now };
    const attempts = (i.attempts ?? 0) + 1;
    if (r?.status === 'REJECTED' || r?.error === 'CHECKIN_REQUEST_CONFLICT' || r?.error === 'OFFLINE_SEQ_CONFLICT') return { ...i, state: Item.BLOCKED, lastError: r.error, attempts };
    if (!r || TEMP_ERRORS.has(r.error) || r.error || !TERMINAL_OUTCOMES.has(r.outcome)) return { ...i, state: Item.PENDING, attempts, nextAttemptAt: now + backoffMs(attempts, rand01), lastError: r?.error ?? (r ? 'UNKNOWN_OUTCOME' : 'MISSING_IN_RESPONSE') };
    return i;
  });
  return { items: out, summary: { acked: out.filter((i, n) => i.state === Item.ACKED && items[n].state === Item.SENDING).length } };
}
/** Whole-request failure (network error, timeout, response loss, 5xx): all SENDING of that request go back to PENDING. */
export function applyRequestFailure(items, requestKeys, now, error = 'NETWORK', rand01 = 0.5) {
  const sent = new Set(requestKeys);
  return items.map((i) => {
    if (!sent.has(i.idempotencyKey) || i.state !== Item.SENDING) return i;
    const attempts = (i.attempts ?? 0) + 1;
    return { ...i, state: Item.PENDING, attempts, nextAttemptAt: now + backoffMs(attempts, rand01), lastError: error };
  });
}
/** Revoked/expired authority: server refused the batch (D-B08-25 recommendation A). Items stay, BLOCKED, never deleted. */
export function applyBatchRefused(items, requestKeys, code) {
  const sent = new Set(requestKeys);
  return items.map((i) => (sent.has(i.idempotencyKey) && i.state === Item.SENDING ? { ...i, state: Item.BLOCKED, lastError: code } : i));
}
/** On start: SENDING cannot be trusted after a crash (outcome unknown) -> PENDING; server idempotency resolves duplicates. */
export const recoverSending = (items) => items.map((i) => (i.state === Item.SENDING ? { ...i, state: Item.PENDING, lastError: 'RECOVERED_AFTER_RESTART' } : i));
/** Local gap detection over seq values (informational). */
export function localGaps(items) {
  const s = items.map((i) => i.seq).sort((a, b) => a - b); const g = [];
  for (let n = 1; n < s.length; n++) for (let v = s[n - 1] + 1; v < s[n]; v++) g.push(v);
  return g;
}
/** Items that may be pruned by an explicit operator/housekeeping step: only ACKED with a recorded server outcome. watermark is not an input. */
export const prunable = (items) => items.filter((i) => i.state === Item.ACKED && i.serverOutcome);
