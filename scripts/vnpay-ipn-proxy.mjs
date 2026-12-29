// Restricted reverse proxy for VNPay Sandbox IPN (temporary, local). Built-in Node modules only.
// Forwards exactly `GET /api/payment/vnpay/ipn?<query>` to the ticketing backend and rejects everything else
// before any upstream connection. Never logs query strings (they carry signed provider data).
// Usage: node scripts/vnpay-ipn-proxy.mjs   (env: IPN_PROXY_PORT=8095, IPN_UPSTREAM_PORT=8091)
import http from 'node:http';

const LISTEN_HOST = '127.0.0.1';
const LISTEN_PORT = Number(process.env.IPN_PROXY_PORT || 8095);
const UPSTREAM_HOST = '127.0.0.1';
const UPSTREAM_PORT = Number(process.env.IPN_UPSTREAM_PORT || 8091);
const ALLOWED_PATH = '/api/payment/vnpay/ipn';
const MAX_QUERY = 2048;
const MAX_CONCURRENT = 20;
const UPSTREAM_TIMEOUT_MS = 10000;
const MAX_RESPONSE_BYTES = 4096;
// Headers that try to change the method or the target are refused. Client-supplied forwarding headers (X-Forwarded-*, Forwarded,
// X-Real-IP, CF-*) are never trusted or forwarded: the upstream request is built from scratch. (Cloudflare's edge itself adds
// X-Forwarded-For/Proto, so they must be ignored, not rejected, or legitimate callbacks would fail.)
const FORBIDDEN_HEADERS = ['x-http-method-override', 'x-http-method', 'x-method-override', 'x-original-url', 'x-rewrite-url'];

let inFlight = 0;

function reply(res, status, body = '') {
  res.writeHead(status, { 'content-type': 'text/plain; charset=utf-8', 'cache-control': 'no-store', 'content-length': Buffer.byteLength(body) });
  res.end(body);
}

const server = http.createServer((req, res) => {
  const raw = req.url || '';
  const q = raw.indexOf('?');
  const rawPath = q === -1 ? raw : raw.slice(0, q);
  const query = q === -1 ? '' : raw.slice(q + 1);
  const log = (status) => console.log(`${new Date().toISOString()} ${req.method} ${rawPath === ALLOWED_PATH ? 'ipn' : 'other'} -> ${status}`);

  // Path first: byte-exact match only (no case folding, trailing slash, dot segments, %-encoding, ';' parameters).
  if (rawPath !== ALLOWED_PATH) { log(404); return reply(res, 404, 'Not found'); }
  if (req.method !== 'GET') { res.setHeader('allow', 'GET'); log(405); return reply(res, 405, 'Method not allowed'); }
  if (query.length === 0 || query.length > MAX_QUERY) { log(400); return reply(res, 400, 'Bad request'); }
  if (FORBIDDEN_HEADERS.some((h) => h in req.headers)) { log(400); return reply(res, 400, 'Bad request'); }
  if ((req.headers['content-length'] && req.headers['content-length'] !== '0') || req.headers['transfer-encoding']) { log(400); return reply(res, 400, 'Bad request'); }
  if (inFlight >= MAX_CONCURRENT) { log(503); return reply(res, 503, 'Busy'); }

  inFlight++;
  const upstream = http.request({
    host: UPSTREAM_HOST, port: UPSTREAM_PORT, method: 'GET', path: `${ALLOWED_PATH}?${query}`,
    headers: { host: `${UPSTREAM_HOST}:${UPSTREAM_PORT}`, accept: 'application/json', connection: 'close' }, timeout: UPSTREAM_TIMEOUT_MS,
  }, (up) => {
    const chunks = []; let size = 0;
    up.on('data', (c) => { size += c.length; if (size <= MAX_RESPONSE_BYTES) chunks.push(c); });
    up.on('end', () => {
      inFlight--;
      if (size > MAX_RESPONSE_BYTES) { log(502); return reply(res, 502, 'Bad gateway'); }
      const body = Buffer.concat(chunks);
      log(up.statusCode);
      res.writeHead(up.statusCode || 502, { 'content-type': up.headers['content-type'] || 'application/json', 'cache-control': 'no-store', 'content-length': body.length });
      res.end(body);
    });
  });
  upstream.on('timeout', () => upstream.destroy(new Error('timeout')));
  upstream.on('error', () => { inFlight--; if (!res.headersSent) { log(502); reply(res, 502, 'Bad gateway'); } });
  upstream.end();
});

server.headersTimeout = 5000;
server.requestTimeout = 10000;
server.maxHeadersCount = 40;
server.maxRequestsPerSocket = 20;
server.listen(LISTEN_PORT, LISTEN_HOST, () => console.log(`vnpay-ipn-proxy listening on ${LISTEN_HOST}:${LISTEN_PORT} -> ${UPSTREAM_HOST}:${UPSTREAM_PORT}${ALLOWED_PATH} (GET only)`));
