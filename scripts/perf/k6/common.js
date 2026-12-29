import http from 'k6/http';
import { check } from 'k6';
import { Rate } from 'k6/metrics';

export const IDENTITY = __ENV.IDENTITY_URL || 'http://identity-service:8087';
export const TICKETING = __ENV.TICKETING_URL || 'http://ticketing-platform:8080';
export const serverErrors = new Rate('server_errors');

export const uuid = () => 'xxxxxxxx-xxxx-4xxx-8xxx-xxxxxxxxxxxx'.replace(/x/g, () => ((Math.random() * 16) | 0).toString(16));
export const pick = (list) => list[(Math.random() * list.length) | 0];

/** Sends a request, counts 5xx/transport failures as server errors and tags it with a stable name. */
export function call(method, url, name, body, headers = {}) {
  const response = http.request(method, url, body === undefined ? null : JSON.stringify(body), {
    headers: { 'Content-Type': 'application/json', ...headers },
    tags: { name },
    // 4xx are expected business answers (sold out, conflict); only 5xx and transport errors fail a run.
    responseCallback: http.expectedStatuses({ min: 200, max: 499 }),
  });
  serverErrors.add(response.status === 0 || response.status >= 500);
  return response;
}

export function loginAll(buyers) {
  return buyers.map((b) => {
    const response = call('POST', `${IDENTITY}/api/user/login`, 'login', { email: b.email, password: b.password });
    check(response, { 'login ok': (r) => r.status === 200 });
    return response.json('accessToken');
  });
}
