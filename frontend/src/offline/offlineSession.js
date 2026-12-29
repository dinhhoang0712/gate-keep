// BATCH-08 WP08-F: orchestrates the offline modules for the real scanner page. Framework-free so it is unit-testable.
// Invariants (never relaxed here): a local decision is PROVISIONAL and is never shown or stored as an authoritative ACCEPTED; only a per-item
// server acknowledgement changes a queue item; the watermark never deletes anything; any doubt (no bundle, clock, authority, lease, second tab)
// means "no offline decision" and the operator must scan online.
import { ServerClock, ClockState } from './clockPolicy.js';
import { newAuthority, transition, State } from './authority.js';
import { verifyTrustBundle, verifyQr } from './trustBundle.js';
import { decide, Decision } from './admission.js';
import { Item, kindFor, selectBatch, selectObservations, applyResponse, applyRequestFailure, applyBatchRefused, BATCH_MAX } from './syncCore.js';

export const Phase = Object.freeze({ OFF: 'OFF', PREPARING: 'PREPARING', READY: 'READY', DEGRADED: 'DEGRADED', TERMINATED: 'TERMINATED' });
const sha256hex = async (s) => [...new Uint8Array(await crypto.subtle.digest('SHA-256', new TextEncoder().encode(s)))].map((b) => b.toString(16).padStart(2, '0')).join('');

function belongsTo(item, authority) {
  return authority && item.designationId === authority.designationId
    && item.authorityEpoch === authority.epoch && item.deviceId === authority.deviceId;
}

export class OfflineSession {
  #api; #queue; #clock; #mono; #wall; #uuid; #state; #syncing;
  constructor({ api, queue, clock = new ServerClock(), mono = () => performance.now(), wall = () => Date.now(), uuid = () => crypto.randomUUID() }) {
    this.#api = api; this.#queue = queue; this.#clock = clock; this.#mono = mono; this.#wall = wall; this.#uuid = uuid;
    this.#state = { phase: Phase.OFF, reason: 'NOT_PREPARED', authority: null, bundle: null, denied: new Set(), role: 'PRIMARY', lastSyncError: null, notice: null, leaseNotAfter: null };
  }

  /** Phase + reason + counters for the UI. `provisional` is always true for anything this session decides. */
  async status() {
    const all = await this.#queue.all();
    const items = all.filter((item) => belongsTo(item, this.#state.authority));
    const outsideSession = all.filter((item) => item.state !== Item.ACKED && !belongsTo(item, this.#state.authority)).length;
    const count = (s) => items.filter((i) => i.state === s).length;
    const clock = this.#clock.now();
    let { phase, reason } = this.#state;
    const unavailable = phase === Phase.READY && this.#unavailable(clock);
    if (unavailable) { phase = Phase.DEGRADED; reason = unavailable; }
    return { phase, reason, authority: this.#state.authority && { designationId: this.#state.authority.designationId, epoch: this.#state.authority.epoch, state: this.#state.authority.state },
      clockState: clock.state, leaseNotAfter: this.#state.leaseNotAfter, notice: this.#state.notice, lastSyncError: this.#state.lastSyncError,
      queue: { pending: count(Item.PENDING), sending: count(Item.SENDING), acked: count(Item.ACKED), blocked: count(Item.BLOCKED), total: items.length, outsideSession }, provisional: true };
  }

  /** Crash recovery: SENDING items have an unknown outcome and return to PENDING; server idempotency resolves duplicates. */
  recoverQueue() { return this.#queue.recover(); }

  setRole(mode) { this.#state.role = mode; }

  /** Online preparation: learn the authority, fetch + verify the bundle against the PINNED key, calibrate the clock. */
  async prepare(pinned, pinReason = null) {
    if (!pinned || (Array.isArray(pinned) && !pinned.length)) return this.#fail(Phase.OFF, pinReason || 'NO_PINNED_KEY');
    this.#state = { ...this.#state, phase: Phase.PREPARING, reason: 'PREPARING', notice: null };
    try {
      const a = await this.#api.authority();
      const open = a.status === 200 ? a.json?.authority : null;
      if (!open) return this.#fail(Phase.OFF, a.status === 200 ? 'NO_AUTHORITY' : `HTTP_${a.status}`);
      if (open.state !== State.ACTIVE) return this.#fail(Phase.OFF, `AUTHORITY_${open.state}`);
      const hb = await this.#lease(open.designationId, open.epoch);
      if (!hb.ok) return this.#fail(Phase.OFF, hb.reason);
      if (!this.#recordLease(hb)) return this.#fail(Phase.OFF, 'NO_TRUSTED_CLOCK');
      const b = await this.#api.bundle(open.designationId, open.epoch);
      if (b.status !== 200 || !b.json?.bundle) return this.#fail(Phase.OFF, b.json?.code || `HTTP_${b.status}`);
      const now = this.#clock.now();
      const verdict = await verifyTrustBundle(b.json.bundle, pinned, { clock: now, eventId: open.eventId });
      if (!verdict.ok) return this.#fail(Phase.OFF, verdict.reason);
      if (verdict.bundle.designationId !== open.designationId || verdict.bundle.authorityEpoch !== open.epoch) {
        return this.#fail(Phase.OFF, 'BUNDLE_AUTHORITY_MISMATCH');
      }
      let authority = newAuthority({ designationId: open.designationId, eventId: open.eventId, deviceId: verdict.bundle.deviceId, epoch: open.epoch });
      authority = transition(authority, State.ACTIVE);
      this.#state = { ...this.#state, phase: Phase.READY, reason: 'READY', authority, bundle: verdict.bundle, denied: new Set((verdict.bundle.deniedTicketIds ?? []).map((t) => t.toLowerCase())) };
      return this.status();
    } catch { return this.#fail(Phase.OFF, 'NETWORK'); }
  }

  /** Heartbeat: re-calibrates and reports revocation. A non-ACTIVE answer terminates NEW provisional admissions; the queue is kept. */
  async heartbeat() {
    const state = this.#state;
    const a = state.authority;
    if (!a || state.phase === Phase.PREPARING || state.role !== 'PRIMARY') return this.status();
    try {
      const r = await this.#lease(a.designationId, a.epoch);
      if (state === this.#state) {
        if (r.ok) this.#recordLease(r);
        else if (r.terminal) this.#terminate(r.reason);
      }
    } catch { /* offline: the clock simply ages and the session degrades by itself */ }
    return this.status();
  }

  async #lease(designationId, epoch) {
    const sent = this.#mono();
    const res = await this.#api.lease(designationId, epoch);
    const received = this.#mono();
    if (res.status === 403 || res.status === 401) return { ok: false, reason: res.json?.code || `HTTP_${res.status}`, terminal: true };
    if (res.status !== 200 || !res.json) return { ok: false, reason: `HTTP_${res.status}` };
    if (!res.json.leaseGranted) return { ok: false, reason: res.json.reason || `AUTHORITY_${res.json.state}`, terminal: true };
    if (!Number.isFinite(Date.parse(res.json.leaseNotAfter))) return { ok: false, reason: 'INVALID_LEASE' };
    return {
      ok: true,
      notAfter: res.json.leaseNotAfter,
      sample: { serverTimeMs: Date.parse(res.json.serverTime), sentMono: sent, receivedMono: received },
    };
  }

  #recordLease(lease) {
    if (!this.#clock.calibrate(lease.sample).accepted) return false;
    this.#state.leaseNotAfter = lease.notAfter;
    return true;
  }

  #unavailable(clock) {
    if (this.#state.role !== 'PRIMARY') return `ROLE_${this.#state.role}`;
    if (clock.state !== ClockState.CALIBRATED) return clock.state;
    const latest = clock.estimateMs + clock.uncertaintyMs;
    if (latest >= Date.parse(this.#state.leaseNotAfter)) return 'LEASE_EXPIRED';
    if (latest >= this.#state.bundle.notAfter) return 'BUNDLE_EXPIRED';
    return null;
  }

  /** Provisional offline decision. Never returns or stores ACCEPTED. */
  async scan(payload, original) {
    if (original && original.qrPayload !== payload) return { stored: false, decision: Decision.NO_DECISION, reason: 'ATTEMPT_MISMATCH' };
    const s = this.#state;
    if (s.phase !== Phase.READY || !s.authority) return { stored: false, decision: Decision.NO_DECISION, reason: s.reason };
    if (s.role !== 'PRIMARY') return { stored: false, decision: Decision.NO_DECISION, reason: `ROLE_${s.role}` };
    const clock = this.#clock.now();
    const qr = await verifyQr(payload, s.bundle, { nowSec: clock.estimateMs ? clock.estimateMs / 1000 : undefined });
    if (s !== this.#state) return { stored: false, decision: Decision.NO_DECISION, reason: this.#state.reason };
    const decisionClock = this.#clock.now();
    const unavailable = this.#unavailable(decisionClock);
    let verdict = unavailable
      ? { decision: Decision.NO_DECISION, reason: unavailable }
      : decide({ qr, authority: s.authority, authorityInput: { epoch: s.authority.epoch, eventId: s.authority.eventId }, clock: decisionClock, bundleOk: true });
    const ticketId = qr.claims?.ticketId;
    if (verdict.decision === Decision.PROVISIONAL_ADMIT && s.denied.has(ticketId)) verdict = { decision: Decision.PROVISIONAL_DENY, reason: 'TICKET_VOIDED' };
    // Cross-channel retries have to match the original server fingerprint, including the timestamp.
    const base = { idempotencyKey: original?.idempotencyKey ?? this.#uuid(), kind: kindFor(verdict.decision), localDecision: verdict.decision, localReason: String(verdict.reason).slice(0, 40), qrPayload: payload,
      designationId: s.authority.designationId, authorityEpoch: s.authority.epoch, deviceId: s.authority.deviceId,
      clientCheckinAt: original?.clientCheckinAt ?? new Date(decisionClock.estimateMs ?? this.#wall()).toISOString(), ticketId, maxEntries: qr.claims?.maxEntries ?? 1 };
    let stored;
    try { stored = await this.#queue.enqueue(base); } catch (e) {
      if (e.code === 'ENTRIES_EXHAUSTED') { // already admitted locally as many times as the ticket allows: keep the claim as a denial observation
        const d = { ...base, kind: 'OBSERVATION', localDecision: Decision.PROVISIONAL_DENY, localReason: 'LOCAL_DUPLICATE' };
        stored = await this.#queue.enqueue(d); return { stored: true, decision: d.localDecision, reason: d.localReason, seq: stored.seq, provisional: true };
      }
      return { stored: false, decision: Decision.NO_DECISION, reason: e.code || 'QUEUE_FAILED' }; // not durable => no decision may be shown
    }
    return { stored: true, decision: verdict.decision, reason: verdict.reason, seq: stored.seq, provisional: true };
  }

  /** One flush attempt. Nothing is deleted; an item changes state only through its own acknowledgement. */
  async sync() {
    if (this.#state.role !== 'PRIMARY') return { sent: 0, reason: `ROLE_${this.#state.role}` };
    this.#syncing ??= this.#flush().finally(() => { this.#syncing = null; });
    return this.#syncing;
  }

  async #flush() {
    const s = this.#state;
    if (!s.authority) return { sent: 0, reason: 'NO_AUTHORITY' };
    const now = this.#wall();
    let items = (await this.#queue.all()).filter((item) => belongsTo(item, s.authority));
    const ready = [...selectBatch(items, now), ...selectObservations(items, now)].sort((x, y) => x.seq - y.seq).slice(0, BATCH_MAX);
    if (!ready.length) return { sent: 0, reason: 'NOTHING_PENDING' };
    const keys = ready.map((i) => i.idempotencyKey);
    await this.#queue.putAll(ready.map((i) => ({ ...i, state: Item.SENDING })));
    items = (await this.#queue.all()).filter((item) => belongsTo(item, s.authority));
    const body = { batchId: await this.#batchId(ready), designationId: s.authority.designationId, authorityEpoch: s.authority.epoch, closing: false,
      items: ready.map((i) => ({ idempotencyKey: i.idempotencyKey, seq: i.seq, kind: i.kind, localDecision: i.localDecision, localReason: i.localReason, qrPayload: i.qrPayload, clientCheckinAt: i.clientCheckinAt })) };
    let next;
    try {
      const res = await this.#api.sync(body);
      if (res.status === 200) { next = applyResponse(items, keys, res.json, now).items; this.#state.lastSyncError = null; }
      else if (res.status === 403 || res.status === 401) { next = applyBatchRefused(items, keys, res.json?.code || `HTTP_${res.status}`); this.#terminate(res.json?.code || `HTTP_${res.status}`); this.#state.lastSyncError = res.json?.code || `HTTP_${res.status}`; }
      else { next = applyRequestFailure(items, keys, now, `HTTP_${res.status}`); this.#state.lastSyncError = `HTTP_${res.status}`; }
    } catch { next = applyRequestFailure(items, keys, now, 'NETWORK'); this.#state.lastSyncError = 'NETWORK'; }
    await this.#queue.putAll(next.filter((i) => keys.includes(i.idempotencyKey)));
    return { sent: keys.length, reason: this.#state.lastSyncError };
  }

  async #batchId(ready) { // stable for the same set of items, so a retry after a lost response is the same batch
    const h = await sha256hex(ready.map((i) => i.idempotencyKey).join(','));
    return `${h.slice(0, 8)}-${h.slice(8, 12)}-4${h.slice(13, 16)}-8${h.slice(17, 20)}-${h.slice(20, 32)}`;
  }

  #terminate(reason) {
    this.#state = { ...this.#state, phase: Phase.TERMINATED, reason, notice: { kind: 'AUTHORITY_TERMINATED', reason } };
  }

  #fail(phase, reason) { this.#state = { ...this.#state, phase, reason }; return this.status(); }
}
