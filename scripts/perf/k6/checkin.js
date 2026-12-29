// Scenario 3 (NFR-11): 60 concurrent scans. Every ticket is scanned by two different gates at about the same time,
// plus replays, forged payloads and a revoked device. The invariant itself is verified in SQL afterwards (verify.sql).
import exec from 'k6/execution';
import { check } from 'k6';
import { Counter } from 'k6/metrics';
import { TICKETING, call, uuid } from './common.js';

const round = JSON.parse(open(__ENV.ROUND_FILE));
const VUS = Number(__ENV.VUS || 60);
const names = ['ACCEPTED', 'DUPLICATE', 'INVALID_SIGNATURE', 'DEVICE_REVOKED'];
const outcomes = Object.fromEntries(names.map((o) => [o, new Counter(`outcome_${o}`)]));
const unexpected = new Counter('outcome_unexpected');

export const options = {
  scenarios: { gate: { executor: 'shared-iterations', vus: VUS, iterations: round.tickets.length * 2, maxDuration: '5m' } },
  thresholds: { server_errors: ['rate<=0.01'], 'http_req_duration{name:checkin}': ['p(95)<=2000'], outcome_unexpected: ['count==0'], checks: ['rate==1'] },
  summaryTrendStats: ['avg', 'med', 'p(95)', 'p(99)', 'max'],
};

// A replay is the identical request (same device, key, payload and client time); anything else is a conflict by contract.
function scan(device, qrPayload, key, expected, clientCheckinAt = new Date().toISOString()) {
  const response = call('POST', `${TICKETING}/api/checkin`, 'checkin', { qrPayload, idempotencyKey: key, clientCheckinAt }, { 'X-Device-Key': device.apiKey });
  const outcome = response.status === 200 ? response.json('outcome') : `HTTP ${response.status}`;
  if (expected.includes(outcome)) outcomes[outcome].add(1); else unexpected.add(1);
  return outcome;
}

export default function () {
  const n = exec.scenario.iterationInTest;
  const ticket = round.tickets[(n >> 1) % round.tickets.length]; // iterations 2k and 2k+1 race for the same ticket
  const device = round.devices[n % round.devices.length];
  const key = uuid();
  const scannedAt = new Date().toISOString();
  const first = scan(device, ticket.qr, key, ['ACCEPTED', 'DUPLICATE'], scannedAt);
  if (n % 10 === 0) check(scan(device, ticket.qr, key, [first], scannedAt), { 'replay returns the original outcome': (o) => o === first });
  if (n % 25 === 0) scan(device, `${ticket.qr.slice(0, -6)}AAAAAA`, uuid(), ['INVALID_SIGNATURE']);
  if (n % 40 === 0) scan(round.revoked, ticket.qr, uuid(), ['DEVICE_REVOKED']);
}
