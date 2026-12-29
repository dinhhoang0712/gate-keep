// Scenario 4: offline synchronisation. 10 gate devices (one ACTIVE designation each) upload their offline observations
// concurrently: normal batches, an identical replay, the same batch id with other content, a second device-side batch carrying the
// SAME idempotency keys (duplicate observations), a reused sequence number, forged QR codes and observation-only items.
// Server-side invariants are verified in SQL afterwards (verify-offline.sql).
import exec from 'k6/execution';
import { check } from 'k6';
import { Counter } from 'k6/metrics';
import { TICKETING, call, uuid } from './common.js';

const gates = JSON.parse(open(__ENV.OFFLINE_FILE)).gates;
const items = new Counter('items_total');
const unexpected = new Counter('outcome_unexpected');
const acked = new Counter('items_acked');
const rejected = new Counter('items_rejected');

export const options = {
  scenarios: { devices: { executor: 'per-vu-iterations', vus: gates.length, iterations: 1, maxDuration: '10m' } },
  thresholds: { server_errors: ['rate<=0.01'], 'http_req_duration{name:offline-sync}': ['p(95)<=2000'], outcome_unexpected: ['count==0'], checks: ['rate==1'] },
  summaryTrendStats: ['avg', 'med', 'p(95)', 'p(99)', 'max'],
};

function sync(gate, batchId, list, closing = false) {
  const r = call('POST', `${TICKETING}/api/checkin/offline/sync`, 'offline-sync',
    { batchId, designationId: gate.designationId, authorityEpoch: gate.epoch, closing, items: list }, { 'X-Device-Key': gate.apiKey });
  items.add(list.length);
  return r;
}
const item = (qrPayload, seq, key = uuid(), over = {}) => ({ idempotencyKey: key, seq, kind: 'ADMISSION', localDecision: 'PROVISIONAL_ADMIT', localReason: null, qrPayload, clientCheckinAt: new Date().toISOString(), ...over });

export default function () {
  const gate = gates[exec.vu.idInTest - 1];
  // 1) 80 valid admissions (seq 1..80) in two batches of 40.
  const mine = gate.tickets.slice(0, 80).map((t, i) => item(t.qr, i + 1));
  for (const part of [mine.slice(0, 40), mine.slice(40)]) {
    const batch = uuid();
    const r = sync(gate, batch, part);
    check(r, { 'batch accepted': (x) => x.status === 200 });
    if (r.status === 200) for (const it of r.json('items')) { if (it.status === 'ACKED') acked.add(1); else unexpected.add(1); }
    // 2) identical replay of the same batch: same answers, nothing new
    const again = sync(gate, batch, part);
    check(again, { 'replay accepted': (x) => x.status === 200 });
  }
  // 3) same batch id, different content -> refused
  const conflictBatch = uuid();
  sync(gate, conflictBatch, [item(gate.tickets[80].qr, 81)]);
  const clash = sync(gate, conflictBatch, [item(gate.tickets[81].qr, 82)]);
  check(clash, { 'batch id reuse with other content is refused': (x) => x.status >= 400 && x.status < 500 });
  // 4) duplicate observations: the same keys resent in a NEW batch id (device retry after a lost ack)
  const dup = sync(gate, uuid(), mine.slice(0, 20));
  check(dup, { 'duplicate keys are acked idempotently': (x) => x.status === 200 && x.json('items').every((i) => i.status === 'ACKED') });
  // 5) another key claiming an already used sequence number -> rejected, not a second admission
  const seq = sync(gate, uuid(), [item(gate.tickets[90].qr, 5)]);
  check(seq, { 'seq reuse rejected': (x) => x.status === 200 && x.json('items.0.status') === 'REJECTED' });
  rejected.add(1);
  // 6) forged QR admission and observation-only item
  const forged = sync(gate, uuid(), [item(`${gate.tickets[91].qr.slice(0, -6)}AAAAAA`, 101), item(gate.tickets[92].qr, 102, uuid(), { kind: 'OBSERVATION', localDecision: 'NO_DECISION' })]);
  check(forged, { 'forged/observation handled': (x) => x.status === 200 });
  // 7) a ticket admitted twice offline under two different keys -> only one ACCEPTED server-side
  const twice = sync(gate, uuid(), [item(gate.tickets[93].qr, 103), item(gate.tickets[93].qr, 104)]);
  check(twice, { 'double admission handled': (x) => x.status === 200 });
}
