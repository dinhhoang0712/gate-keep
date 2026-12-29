// Scenario 6: step the browsing load up and back down to find where latency degrades and whether it recovers.
import { sleep } from 'k6';
import { TICKETING, call, pick } from './common.js';

const base = JSON.parse(open(__ENV.BASE_FILE));
const steps = [60, 150, 300, 500];
// One scenario per level, so the summary reports each level separately; the last one is the recovery at 60.
const levels = [...steps.map((vus) => [`vu${vus}`, vus]), ['recovery60', 60]];
export const options = {
  scenarios: Object.fromEntries(levels.map(([name, vus], i) => [name, { executor: 'constant-vus', vus, duration: '40s', startTime: `${i * 45}s` }])),
  thresholds: Object.fromEntries(levels.map(([name]) => [`http_req_duration{scenario:${name}}`, ['p(95)<=2000']])),
  summaryTrendStats: ['med', 'p(95)', 'p(99)', 'max'],
};
export default function () {
  call('GET', `${TICKETING}/api/event?page=${(Math.random() * 5) | 0}&size=20`, 'list');
  const id = pick(base.events);
  call('GET', `${TICKETING}/api/event/${id}`, 'detail');
  call('GET', `${TICKETING}/api/event/${id}/ticket-types`, 'types');
  sleep(0.2);
}
