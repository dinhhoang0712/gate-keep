// Scenario 6b (soak): a moderate, constant, mixed workload for a long time (default 30 min). The point is not peak load but drift:
// heap, connection pool, backlog and latency must stay flat. Sampled outside k6 by soak-sampler.sh.
import exec from 'k6/execution';
import { Counter } from 'k6/metrics';
import { TICKETING, call, loginAll, pick, uuid } from './common.js';

const base = JSON.parse(open(__ENV.BASE_FILE));
const round = JSON.parse(open(__ENV.ROUND_FILE));
const DURATION = __ENV.DURATION || '30m';
const outcomes = { ACCEPTED: new Counter('scan_ACCEPTED'), DUPLICATE: new Counter('scan_DUPLICATE') };
const scanOther = new Counter('scan_unexpected');
const sold = new Counter('purchases_completed');

export const options = {
  setupTimeout: '3m',
  scenarios: {
    browse: { executor: 'constant-arrival-rate', rate: Number(__ENV.BROWSE_RATE || 15), timeUnit: '1s', duration: DURATION, preAllocatedVUs: 20, maxVUs: 100, exec: 'browse' },
    buy: { executor: 'constant-arrival-rate', rate: Number(__ENV.BUY_RATE || 1), timeUnit: '1s', duration: DURATION, preAllocatedVUs: 20, maxVUs: 100, exec: 'buy' },
    gate: { executor: 'constant-arrival-rate', rate: 1, timeUnit: (__ENV.GATE_EVERY_N_SECONDS || 2) + 's', duration: DURATION, preAllocatedVUs: 10, maxVUs: 50, exec: 'gate' },
  },
  thresholds: { server_errors: ['rate<=0.01'], http_req_duration: ['p(95)<=2000'], scan_unexpected: ['count==0'] },
  summaryTrendStats: ['avg', 'med', 'p(95)', 'p(99)', 'max'],
};

export function setup() { return { tokens: loginAll(base.buyers) }; }

export function browse() {
  call('GET', `${TICKETING}/api/event?page=${(Math.random() * 5) | 0}&size=20`, 'list');
  const id = pick(base.events);
  call('GET', `${TICKETING}/api/event/${id}`, 'detail');
  call('GET', `${TICKETING}/api/event/${id}/ticket-types`, 'types');
}

export function buy(data) {
  const n = exec.scenario.iterationInTest;
  const auth = { Authorization: `Bearer ${data.tokens[n % data.tokens.length]}` };
  const reserved = call('POST', `${TICKETING}/api/ticket-types/${pick(round.reserveTypes)}/reservations`, 'reserve', { quantity: 1, holderName: 'Soak Buyer', holderEmail: 'holder@perf.invalid' }, auth);
  if (reserved.status !== 201) return;
  const reservationId = reserved.json('reservationId');
  if (Math.random() < 0.1) return void call('POST', `${TICKETING}/api/reservations/${reservationId}/cancel`, 'cancel', undefined, auth);
  const paid = call('POST', `${TICKETING}/api/payment/requests`, 'pay', { reservationId, forceOutcome: Math.random() < 0.1 ? 'FAILED' : 'COMPLETED' }, auth);
  if (paid.status === 201) sold.add(1);
}

export function gate() {
  const n = exec.scenario.iterationInTest;
  const ticket = round.tickets[n % round.tickets.length];
  const device = round.devices[n % round.devices.length];
  const r = call('POST', `${TICKETING}/api/checkin`, 'checkin', { qrPayload: ticket.qr, idempotencyKey: uuid(), clientCheckinAt: new Date().toISOString() }, { 'X-Device-Key': device.apiKey });
  const outcome = r.status === 200 ? r.json('outcome') : `HTTP ${r.status}`;
  (outcomes[outcome] || scanOther).add(1);
}
