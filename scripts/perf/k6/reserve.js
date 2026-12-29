// Scenario 2 (NFR-11): 60 concurrent buyers compete for 10 x 100 tickets; MOCK payment, forced failures and cancellations.
import exec from 'k6/execution';
import { Counter } from 'k6/metrics';
import { TICKETING, call, loginAll, pick, serverErrors } from './common.js';

const base = JSON.parse(open(__ENV.BASE_FILE));
const round = JSON.parse(open(__ENV.ROUND_FILE));
const VUS = Number(__ENV.VUS || 60);
const statuses = { 201: new Counter('reserve_201'), 409: new Counter('reserve_409'), 429: new Counter('reserve_429'), 503: new Counter('reserve_503') };
const other = new Counter('reserve_other');

export const options = {
  setupTimeout: '3m',
  scenarios: { sale: { executor: 'shared-iterations', vus: VUS, iterations: Number(__ENV.ITERATIONS || 1600), maxDuration: '5m' } },
  thresholds: { server_errors: ['rate<=0.01'], 'http_req_duration{name:reserve}': ['p(95)<=2000'], 'http_req_duration{name:pay}': ['p(95)<=2000'], 'http_req_duration{name:cancel}': ['p(95)<=2000'] },
  summaryTrendStats: ['avg', 'med', 'p(95)', 'p(99)', 'max'],
};

export function setup() { return { tokens: loginAll(base.buyers) }; }

export default function (data) {
  const n = exec.scenario.iterationInTest;
  const auth = { Authorization: `Bearer ${data.tokens[n % data.tokens.length]}` };
  const reserved = call('POST', `${TICKETING}/api/ticket-types/${pick(round.reserveTypes)}/reservations`, 'reserve',
    { quantity: 1, holderName: 'Perf Buyer', holderEmail: 'holder@perf.invalid' }, auth);
  (statuses[reserved.status] || other).add(1);
  if (reserved.status !== 201) return;
  const reservationId = reserved.json('reservationId');
  const dice = Math.random();
  if (dice < 0.1) return void call('POST', `${TICKETING}/api/reservations/${reservationId}/cancel`, 'cancel', undefined, auth);
  const body = { reservationId, forceOutcome: dice < 0.2 ? 'FAILED' : 'COMPLETED' };
  const paid = call('POST', `${TICKETING}/api/payment/requests`, 'pay', body, auth);
  // A replay of the same payment must return the first result, never charge twice.
  if (n % 7 === 0 && paid.status === 201) serverErrors.add(call('POST', `${TICKETING}/api/payment/requests`, 'pay_replay', body, auth).json('paymentRequestId') !== paid.json('paymentRequestId'));
}
