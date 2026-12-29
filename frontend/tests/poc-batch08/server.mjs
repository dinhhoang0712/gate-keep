// BATCH-08 PoC scratch server. Binds 127.0.0.1 only, port from argv. Serves src/offline modules, lab pages and a built app dir.
// NOT production code. No outbound connections. No shared runtime endpoint is contacted.
import http from 'node:http';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
const here = path.dirname(fileURLToPath(import.meta.url));
const fe = path.resolve(here, '../..');
const port = Number(process.argv[2] || 47081);
const appRoot = path.join(fe, 'tmp', 'poc-b08-dist');
let version = 'v1'; const hits = { api: 0 };
const types = { '.html': 'text/html', '.js': 'text/javascript', '.css': 'text/css', '.svg': 'image/svg+xml', '.webmanifest': 'application/manifest+json', '.json': 'application/json' };
function send(res, code, body, type = 'text/plain', extra = {}) { res.writeHead(code, { 'content-type': type, ...extra }); res.end(body); }
function file(res, p, extra = {}) {
  if (!fs.existsSync(p) || !fs.statSync(p).isFile()) return false;
  send(res, 200, fs.readFileSync(p), types[path.extname(p)] || 'application/octet-stream', extra); return true;
}
http.createServer((req, res) => {
  const u = new URL(req.url, `http://127.0.0.1:${port}`); const p = decodeURIComponent(u.pathname);
  if (p === '/__set') { version = u.searchParams.get('v'); return send(res, 200, version); }
  if (p === '/__hits') return send(res, 200, JSON.stringify(hits), 'application/json');
  if (p === '/api/ping') { hits.api++; return send(res, 200, JSON.stringify({ serverTime: Date.now(), token: 'SECRET-TOKEN-SHOULD-NEVER-BE-CACHED' }), 'application/json', { 'cache-control': 'no-store' }); }
  if (p.startsWith('/src/offline/')) { if (file(res, path.join(fe, p), { 'cache-control': 'no-store' })) return; return send(res, 404, 'nf'); }
  if (p.startsWith('/lab/')) { if (file(res, path.join(here, p), { 'cache-control': 'no-store' })) return; return send(res, 404, 'nf'); }
  const root = path.join(appRoot, version);
  if (file(res, path.join(root, p), p === '/checkin-sw.js' ? { 'cache-control': 'no-cache' } : {})) return;
  if (p === '/checkin' || p === '/checkin/') return file(res, path.join(root, 'index.html'), { 'cache-control': 'no-cache' }) || send(res, 404, 'nf');
  return send(res, 404, 'nf');
}).listen(port, '127.0.0.1', () => console.log(`poc server ${port}`));
