// Scenario 1: many visitors search, filter and open events; signed-in buyers open their ticket list.
import { sleep } from 'k6';
import { TICKETING, call, loginAll, pick } from './common.js';

const base = JSON.parse(open(__ENV.BASE_FILE));
const VUS = Number(__ENV.VUS || 60);

export const options = {
  scenarios: { browse: { executor: 'constant-vus', vus: VUS, duration: __ENV.DURATION || '2m' } },
  thresholds: { server_errors: ['rate<=0.01'], 'http_req_duration{scenario:browse}': ['p(95)<=2000'], 'http_req_duration{name:list}': ['p(95)<=2000'], 'http_req_duration{name:search}': ['p(95)<=2000'], 'http_req_duration{name:detail}': ['p(95)<=2000'], 'http_req_duration{name:types}': ['p(95)<=2000'], 'http_req_duration{name:my_tickets}': ['p(95)<=2000'] },
  summaryTrendStats: ['avg', 'med', 'p(95)', 'p(99)', 'max'],
};

export function setup() { return { tokens: loginAll(base.buyers.slice(0, 40)) }; }

export default function (data) {
  call('GET', `${TICKETING}/api/event?page=${(Math.random() * 5) | 0}&size=20`, 'list');
  call('GET', `${TICKETING}/api/event?q=event%201&category=${pick(['MUSIC', 'SPORTS', 'ARTS'])}&page=0&size=20`, 'search');
  const id = pick(base.events);
  call('GET', `${TICKETING}/api/event/${id}`, 'detail');
  call('GET', `${TICKETING}/api/event/${id}/ticket-types`, 'types');
  if (Math.random() < 0.3) call('GET', `${TICKETING}/api/my/tickets?page=0&size=20`, 'my_tickets', undefined, { Authorization: `Bearer ${pick(data.tokens)}` });
  sleep(Number(__ENV.THINK || 0.5));
}
