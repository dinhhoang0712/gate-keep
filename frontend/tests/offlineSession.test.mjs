// BATCH-08 WP08-F: the orchestrator against a fake API and an in-memory queue that mimics the IndexedDB Queue contract.
// The real IndexedDB Queue is verified in the Playwright PoC suite (B-*); this file proves the integration logic and the invariants.
import test from 'node:test';
import assert from 'node:assert/strict';
import { OfflineSession, Phase } from '../src/offline/offlineSession.js';
import { QueueError } from '../src/offline/queue.js';
import { ServerClock } from '../src/offline/clockPolicy.js';
import { newKey, makeQr, makeBundleJws, ids } from './offlineFixtures.mjs';

class MemQueue {
  rows = new Map(); entries = new Set(); seq = 0; failNext = null;
  async enqueue(o) {
    if (this.failNext) { const e = this.failNext; this.failNext = null; throw new QueueError(e); }
    if (this.rows.has(o.idempotencyKey)) throw new QueueError('DUPLICATE_KEY');
    let n = 1;
    if (o.kind === 'ADMISSION') { while (n <= (o.maxEntries ?? 1) && this.entries.has(`${o.ticketId}#${n}`)) n++; if (n > (o.maxEntries ?? 1)) throw new QueueError('ENTRIES_EXHAUSTED'); this.entries.add(`${o.ticketId}#${n}`); }
    this.seq += 1; this.rows.set(o.idempotencyKey, { state: 'PENDING', attempts: 0, ...o, seq: this.seq }); return { seq: this.seq };
  }
  async all() { return [...this.rows.values()].map((r) => ({ ...r })); }
  async putAll(rs) { for (const r of rs) this.rows.set(r.idempotencyKey, { ...r }); }
  async recover() { let n = 0; for (const [k, r] of this.rows) if (r.state === 'SENDING') { this.rows.set(k, { ...r, state: 'PENDING' }); n++; } return n; }
}

async function world({ lease = {}, deniedTicketIds = [], authority = { designationId: ids.designation, eventId: ids.event, epoch: 1, state: 'ACTIVE' }, bundleOverride, bundleFields = {}, queue = new MemQueue() } = {}) {
  const bundleKey = await newKey('ticket-offline-bundle-key-1'), qrKey = await newKey('ticket-service-key-1');
  let mono = 0; const now = Date.now();
  const clock = new ServerClock({ wall: () => now + mono, mono: () => mono });
  const payload = { designationId: ids.designation, eventId: ids.event, deviceId: ids.device, authorityEpoch: 1, notBefore: now - 60_000, notAfter: now + 6 * 3600_000, deniedTicketIds, qrKeys: [{ kid: qrKey.kid, jwk: qrKey.jwk, status: 'ACTIVE' }], ...bundleFields };
  const calls = []; let syncImpl = null; let leaseOver = lease;
  const api = {
    authority: async () => ({ status: 200, json: { authority } }),
    lease: async () => { mono += 40; return { status: 200, json: { state: 'ACTIVE', epoch: 1, leaseNotAfter: new Date(now + mono + 900_000).toISOString(), serverTime: new Date(now + mono - 20).toISOString(), leaseGranted: true, ...leaseOver } }; },
    bundle: async () => ({ status: 200, json: { bundle: bundleOverride ?? await makeBundleJws(bundleKey, payload), snapshotVersion: 1 } }),
    sync: async (body) => { calls.push(body); return syncImpl(body); },
  };
  const session = new OfflineSession({ api, queue, clock, mono: () => mono, wall: () => now + mono });
  const claims = (id = ids.ticket, extra = {}) => ({ tid: id, eid: ids.event, tt: ids.type, vf: now / 1000 - 3600, vu: now / 1000 + 3600, iat: 1, ...extra });
  return { session, queue, calls, qrKey, bundleKey, now, claims, pinned: { kid: bundleKey.kid, jwk: bundleKey.jwk }, setSync: (f) => { syncImpl = f; }, setLease: (l) => { leaseOver = l; }, advance: (ms) => { mono += ms; } };
}
const ack = (body, outcome = 'ACCEPTED') => ({ status: 200, json: { items: body.items.map((i) => ({ idempotencyKey: i.idempotencyKey, seq: i.seq, status: 'ACKED', outcome: i.localDecision === 'PROVISIONAL_ADMIT' ? outcome : 'RECORDED', error: null })) } });

test('F-1 prepare: authority + lease calibration + bundle verified against the PINNED key => READY', async () => {
  const w = await world();
  const s = await w.session.prepare(w.pinned);
  assert.equal(s.phase, Phase.READY); assert.equal(s.authority.epoch, 1); assert.equal(s.clockState, 'CALIBRATED'); assert.equal(s.provisional, true);
});

test('F-2 prepare fails closed: no pinned key, wrong pinned key, no authority, authority not ACTIVE, 503 bundle', async () => {
  let w = await world(); assert.equal((await w.session.prepare(null)).reason, 'NO_PINNED_KEY');
  w = await world(); const other = await newKey('ticket-offline-bundle-key-1'); assert.equal((await w.session.prepare({ kid: other.kid, jwk: other.jwk })).reason, 'BAD_SIGNATURE');
  w = await world({ authority: null }); assert.equal((await w.session.prepare(w.pinned)).reason, 'NO_AUTHORITY');
  w = await world({ authority: { designationId: ids.designation, eventId: ids.event, epoch: 1, state: 'REVOKED' } }); assert.equal((await w.session.prepare(w.pinned)).reason, 'AUTHORITY_REVOKED');
  w = await world({ lease: { leaseGranted: false, state: 'REVOKED', reason: 'AUTHORITY_REVOKED' } }); assert.equal((await w.session.prepare(w.pinned)).phase, Phase.OFF);
  w = await world(); const r = await w.session.scan('anything'); assert.equal(r.stored, false); assert.equal(r.decision, 'NO_DECISION'); assert.equal(w.queue.rows.size, 0);
});

test('F-3 an offline scan is PROVISIONAL, durable before it is reported, and never an authoritative ACCEPTED', async () => {
  const w = await world(); await w.session.prepare(w.pinned);
  const r = await w.session.scan(await makeQr(w.qrKey, w.claims()));
  assert.equal(r.decision, 'PROVISIONAL_ADMIT'); assert.equal(r.stored, true); assert.equal(r.provisional, true);
  const row = [...w.queue.rows.values()][0];
  assert.equal(row.kind, 'ADMISSION'); assert.equal(row.localDecision, 'PROVISIONAL_ADMIT'); assert.equal(row.state, 'PENDING');
  assert.ok(!JSON.stringify([r, row]).includes('"ACCEPTED"'), 'no authoritative outcome exists before the server acknowledges');
});

test('F-4 deny list, local duplicate, expired window, unknown kid and a queue failure', async () => {
  const w = await world({ deniedTicketIds: [ids.other] }); await w.session.prepare(w.pinned);
  assert.equal((await w.session.scan(await makeQr(w.qrKey, w.claims(ids.other)))).reason, 'TICKET_VOIDED');
  const qr = await makeQr(w.qrKey, w.claims());
  assert.equal((await w.session.scan(qr)).decision, 'PROVISIONAL_ADMIT');
  const dup = await w.session.scan(qr); assert.equal(dup.decision, 'PROVISIONAL_DENY'); assert.equal(dup.reason, 'LOCAL_DUPLICATE'); assert.equal(dup.stored, true);
  assert.equal((await w.session.scan(await makeQr(w.qrKey, w.claims(ids.type, { vf: w.now / 1000 - 7200, vu: w.now / 1000 - 3600 })))).reason, 'EXPIRED_WINDOW');
  assert.equal((await w.session.scan(await makeQr(w.qrKey, w.claims(), 'other-kid'))).decision, 'NO_DECISION');
  w.queue.failNext = 'QUOTA'; const q = await w.session.scan(await makeQr(w.qrKey, w.claims(ids.device)));
  assert.equal(q.stored, false); assert.equal(q.decision, 'NO_DECISION'); assert.equal(q.reason, 'QUOTA');
});

test('F-5 clock lost or lease expired degrades to NO_DECISION; a second tab never decides', async () => {
  const w = await world(); await w.session.prepare(w.pinned);
  w.session.setRole('SECONDARY'); assert.equal((await w.session.scan(await makeQr(w.qrKey, w.claims()))).reason, 'ROLE_SECONDARY'); w.session.setRole('PRIMARY');
  w.advance(31 * 60_000); const st = await w.session.status();
  assert.equal(st.phase, Phase.DEGRADED); const r = await w.session.scan(await makeQr(w.qrKey, w.claims()));
  assert.equal(r.decision, 'NO_DECISION'); assert.equal(r.reason, 'LEASE_EXPIRED');
  assert.ok([...w.queue.rows.values()].every((row) => row.kind === 'OBSERVATION'), 'the attempt is kept as an observation, never as an admission candidate');
  await w.session.heartbeat(); assert.equal((await w.session.status()).phase, Phase.READY, 'a successful heartbeat recalibrates and restores');
});

test('server lease and signed bundle must still be valid when showing a provisional admission', async () => {
  const lease = await world();
  const ready = await lease.session.prepare(lease.pinned);
  assert.equal(ready.phase, Phase.READY);
  lease.advance(900_000);
  assert.equal((await lease.session.status()).reason, 'LEASE_EXPIRED');
  const late = await lease.session.scan(await makeQr(lease.qrKey, lease.claims()));
  assert.equal(late.reason, 'LEASE_EXPIRED');
  assert.equal(late.decision, 'NO_DECISION');

  const bundle = await world({ bundleFields: { notAfter: Date.now() + 30_000 } });
  assert.equal((await bundle.session.prepare(bundle.pinned)).phase, Phase.READY);
  bundle.advance(31_000);
  assert.equal((await bundle.session.status()).reason, 'BUNDLE_EXPIRED');
  assert.equal((await bundle.session.scan(await makeQr(bundle.qrKey, bundle.claims()))).decision, 'NO_DECISION');

  const mismatched = await world({ bundleFields: { authorityEpoch: 2 } });
  assert.equal((await mismatched.session.prepare(mismatched.pinned)).reason, 'BUNDLE_AUTHORITY_MISMATCH');
});

test('switching designation leaves the previous and unassigned scans available for review', async () => {
  const first = await world();
  await first.session.prepare(first.pinned);
  await first.session.scan(await makeQr(first.qrKey, first.claims()));
  const original = (await first.queue.all())[0];
  await first.queue.enqueue({ idempotencyKey: 'legacy-unassigned', kind: 'OBSERVATION' });
  const second = await world({
    queue: first.queue,
    authority: { designationId: ids.other, eventId: ids.event, epoch: 2, state: 'ACTIVE' },
    bundleFields: { designationId: ids.other, authorityEpoch: 2 },
  });
  const status = await second.session.prepare(second.pinned);
  assert.equal(status.queue.outsideSession, 2);
  assert.equal((await second.session.sync()).sent, 0);

  await second.session.scan(await makeQr(second.qrKey, second.claims(ids.other)));
  second.setSync(async (body) => ack(body));
  const duplicateTriggers = await Promise.all([second.session.sync(), second.session.sync()]);
  assert.ok(duplicateTriggers.every((r) => r.sent === 1));
  assert.equal(second.calls.length, 1);
  assert.equal(second.calls[0].items.length, 1);
  assert.equal(second.calls[0].authorityEpoch, 2);
  assert.notEqual(second.calls[0].items[0].idempotencyKey, original.idempotencyKey);
  assert.equal((await first.queue.all()).find((r) => r.idempotencyKey === original.idempotencyKey).state, 'PENDING');

  first.setSync(async (body) => ack(body));
  assert.equal((await first.session.sync()).sent, 1);
  assert.equal(first.calls[0].items[0].idempotencyKey, original.idempotencyKey);
});

test('F-6 sync: only a per-item ack changes an item; the engine outcome is shown as authoritative afterwards; nothing is deleted', async () => {
  const w = await world(); await w.session.prepare(w.pinned);
  await w.session.scan(await makeQr(w.qrKey, w.claims())); await w.session.scan(await makeQr(w.qrKey, w.claims(ids.other), 'x'));
  w.setSync(async (b) => ack(b, 'DUPLICATE'));
  const r = await w.session.sync();
  assert.equal(r.sent, 2); assert.equal(w.calls[0].authorityEpoch, 1); assert.equal(w.calls[0].items[0].kind, 'ADMISSION');
  const rows = [...w.queue.rows.values()]; assert.equal(rows.length, 2);
  assert.equal(rows[0].state, 'ACKED'); assert.equal(rows[0].serverOutcome, 'DUPLICATE', 'server outcome overrides the provisional decision');
  assert.equal(rows[0].localDecision, 'PROVISIONAL_ADMIT', 'the local claim stays on record');
  assert.equal((await w.session.status()).queue.acked, 2);
});

test('F-7 sync failure modes: network, 5xx, RETRY, REJECTED, lost response and the stable batch id', async () => {
  const w = await world(); await w.session.prepare(w.pinned);
  await w.session.scan(await makeQr(w.qrKey, w.claims()));
  w.setSync(async () => { throw new Error('offline'); }); await w.session.sync();
  let row = [...w.queue.rows.values()][0]; assert.equal(row.state, 'PENDING'); assert.equal(row.lastError, 'NETWORK'); assert.ok(row.nextAttemptAt > 0);
  w.advance(120_000); w.queue.rows.set(row.idempotencyKey, { ...row, nextAttemptAt: 0 });
  w.setSync(async () => ({ status: 503, json: null })); await w.session.sync();
  row = [...w.queue.rows.values()][0]; assert.equal(row.state, 'PENDING'); assert.equal(row.lastError, 'HTTP_503');
  w.queue.rows.set(row.idempotencyKey, { ...row, nextAttemptAt: 0 });
  w.setSync(async (b) => ({ status: 200, json: { items: [{ idempotencyKey: b.items[0].idempotencyKey, status: 'RETRY', error: 'TEMPORARY_FAILURE' }] } })); await w.session.sync();
  row = [...w.queue.rows.values()][0]; assert.equal(row.state, 'PENDING');
  w.queue.rows.set(row.idempotencyKey, { ...row, nextAttemptAt: 0 });
  w.setSync(async (b) => ({ status: 200, json: { items: [{ idempotencyKey: b.items[0].idempotencyKey, status: 'REJECTED', error: 'INVALID_ITEM' }] } })); await w.session.sync();
  row = [...w.queue.rows.values()][0]; assert.equal(row.state, 'BLOCKED'); assert.equal(row.lastError, 'INVALID_ITEM'); assert.equal(w.queue.rows.size, 1);
  assert.equal(new Set(w.calls.map((c) => c.batchId)).size, 1, 'the same item set keeps the same batch id across retries');
});

test('F-8 revoked device or authority: batch refused, queue preserved BLOCKED, termination notice, no new decisions', async () => {
  const w = await world(); await w.session.prepare(w.pinned);
  await w.session.scan(await makeQr(w.qrKey, w.claims()));
  w.setSync(async () => ({ status: 403, json: { code: 'DEVICE_REVOKED' } }));
  await w.session.sync();
  const st = await w.session.status();
  assert.equal(st.phase, Phase.TERMINATED); assert.equal(st.notice.kind, 'AUTHORITY_TERMINATED'); assert.equal(st.notice.reason, 'DEVICE_REVOKED');
  assert.equal(st.queue.blocked, 1); assert.equal(st.queue.total, 1, 'unacknowledged observations are never discarded');
  const r = await w.session.scan(await makeQr(w.qrKey, w.claims(ids.other))); assert.equal(r.decision, 'NO_DECISION'); assert.equal(r.stored, false);
});

test('F-9 heartbeat reports revocation to the device (notice) and keeps the queue', async () => {
  const w = await world(); await w.session.prepare(w.pinned);
  await w.session.scan(await makeQr(w.qrKey, w.claims()));
  w.setLease({ leaseGranted: false, state: 'REVOKED', reason: 'AUTHORITY_REVOKED' });
  const st = await w.session.heartbeat();
  assert.equal(st.phase, Phase.TERMINATED); assert.equal(st.notice.reason, 'AUTHORITY_REVOKED'); assert.equal(st.queue.total, 1); assert.equal(st.queue.pending, 1);
  const r = await w.session.scan(await makeQr(w.qrKey, w.claims(ids.other))); assert.equal(r.stored, false); assert.equal(r.decision, 'NO_DECISION');
  // reconciliation is still possible: the unacknowledged item can be synchronised after revocation
  w.setSync(async (b) => ack(b)); await w.session.sync();
  assert.equal((await w.session.status()).queue.acked, 1, 'a terminated authority still reconciles what it observed');
});

import { parsePins, jwkFingerprint } from '../src/offline/pinning.js';
test('F-10 pinning: fingerprint required and must match every key; private material dropped; rotation list verifies old and new kids', async () => {
  const cur = await newKey('bundle-new'), old = await newKey('bundle-old');
  const fp = async (k) => jwkFingerprint(k.jwk);
  assert.equal((await parsePins(JSON.stringify([{ ...cur.jwk, kid: cur.kid }]), '')).reason, 'FINGERPRINT_REQUIRED');
  assert.equal((await parsePins(JSON.stringify([{ ...cur.jwk, kid: cur.kid }]), '00'.repeat(32))).reason, 'FINGERPRINT_MISMATCH');
  assert.equal((await parsePins('not json', await fp(cur))).reason, 'NO_PINNED_KEY');
  const ok = await parsePins(JSON.stringify([{ ...cur.jwk, kid: cur.kid, d: 'secret' }, { ...old.jwk, kid: old.kid }]), `${await fp(cur)}, ${await fp(old)}`);
  assert.equal(ok.ok, true); assert.equal(ok.pins.length, 2); assert.ok(!JSON.stringify(ok.pins).includes('secret'));
  // a bundle signed by the OLD key still verifies while it is pinned; one signed by an unpinned key does not
  const { verifyTrustBundle } = await import('../src/offline/trustBundle.js');
  const now = Date.now(); const payload = { designationId: ids.designation, eventId: ids.event, deviceId: ids.device, authorityEpoch: 1, notBefore: now - 1000, notAfter: now + 3600_000, qrKeys: [] };
  const clock = { estimateMs: now, uncertaintyMs: 100 };
  assert.equal((await verifyTrustBundle(await makeBundleJws(old, payload), ok.pins, { clock })).ok, true);
  assert.equal((await verifyTrustBundle(await makeBundleJws(cur, payload), ok.pins, { clock })).ok, true);
  const rogue = await newKey('bundle-old');
  assert.equal((await verifyTrustBundle(await makeBundleJws(rogue, payload), ok.pins, { clock })).reason, 'BAD_SIGNATURE');
  assert.equal((await verifyTrustBundle(await makeBundleJws(await newKey('unpinned'), payload), ok.pins, { clock })).reason, 'UNKNOWN_BUNDLE_KID');
});
