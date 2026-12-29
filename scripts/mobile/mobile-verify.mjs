#!/usr/bin/env node
// Mobile gateway verification (read-only; no writes to any business data). Runs from the PC against the gateway with the project CA.
//   node scripts/mobile/mobile-verify.mjs --url https://192.168.0.105 --ca %USERPROFILE%\.gate-keep-dev-tls\gate-keep-dev-ca.crt [--resolve 127.0.0.1] [--json out.json]
// Optional: environment variable MV_DEVICE_KEY (never printed) enables the authenticated, read-only GET /device/session and /device/records checks.
import https from 'node:https';
import fs from 'node:fs';
const arg = (n, d) => { const i = process.argv.indexOf(`--${n}`); return i >= 0 ? process.argv[i + 1] : d; };
const base = new URL(arg('url', 'https://127.0.0.1')), ca = fs.readFileSync(arg('ca')), host = arg('resolve');
function request(path, { method = 'GET', headers = {}, body } = {}) {
  return new Promise((resolve, reject) => {
    const r = https.request({ host: host || base.hostname, port: base.port || 443, path, method, ca, servername: base.hostname, headers: { Host: base.host, ...headers } }, (res) => {
      const chunks = []; res.on('data', (c) => chunks.push(c)); res.on('end', () => resolve({ status: res.statusCode, headers: res.headers, text: Buffer.concat(chunks).toString('utf8') }));
    });
    r.setTimeout(10000, () => r.destroy(new Error('timeout'))); r.on('error', reject); if (body) r.write(body); r.end();
  });
}
const results = []; let failed = 0;
const check = (name, ok, detail = '') => { results.push({ name, ok: !!ok, detail }); if (!ok) failed++; console.log(`${ok ? 'PASS' : 'FAIL'}  ${name}${detail ? '  — ' + detail : ''}`); };
const json = (t) => { try { return JSON.parse(t); } catch { return null; } };

// 1. shell, security headers
const shell = await request('/checkin');
check('GET /checkin 200 (TLS verified against project CA)', shell.status === 200);
check('Permissions-Policy allows camera for self', /camera=\(self\)/.test(shell.headers['permissions-policy'] || ''));
check('CSP present, no inline-script allowance', /script-src 'self'/.test(shell.headers['content-security-policy'] || '') && !/script-src[^;]*unsafe-inline/.test(shell.headers['content-security-policy'] || ''));
check('X-Content-Type-Options nosniff', shell.headers['x-content-type-options'] === 'nosniff');
// 2. assets referenced by the shell + the SW precache list
const assets = [...new Set([...shell.text.matchAll(/(?:src|href)="(\/[^"]+\.(?:js|css|svg|png|webmanifest|ico))"/g)].map((m) => m[1]))];
check('shell references assets', assets.length > 0, `${assets.length} assets`);
let assetBad = []; let bundleText = '';
for (const a of assets) { const r = await request(a); if (r.status !== 200) assetBad.push(`${a}:${r.status}`); if (/\.js$/.test(a)) bundleText += r.text; }
check('every asset referenced by /checkin returns 200', assetBad.length === 0, assetBad.join(' '));
const sw = await request('/checkin-sw.js');
check('Service Worker script 200, JavaScript, no-cache', sw.status === 200 && /javascript/.test(sw.headers['content-type'] || '') && /no-cache/.test(sw.headers['cache-control'] || ''));
check('Service-Worker-Allowed header "/"', sw.headers['service-worker-allowed'] === '/');
const list = json((/const ASSETS = (\[.*?\]);/s.exec(sw.text) || [])[1]);
check('SW precache list parsed', Array.isArray(list) && list.length > 2, list && `${list.length} urls`);
const swBad = []; for (const u of list || []) { const r = await request(u); if (r.status !== 200) swBad.push(`${u}:${r.status}`); }
check('every SW precache URL returns 200', swBad.length === 0, swBad.join(' '));
const mf = await request('/checkin.webmanifest'); const mj = json(mf.text);
check('manifest 200 + valid JSON with start_url/scope/display', mf.status === 200 && mj?.start_url === '/checkin' && mj?.scope === '/checkin' && mj?.display === 'standalone');
check('manifest icons reachable', (mj?.icons || []).length > 0 && (await Promise.all(mj.icons.map((i) => request(i.src)))).every((r) => r.status === 200));
// A bare "http://localhost" is a URL-parsing placeholder inside the router library; an API target always carries a port (:5173/:8091/:8087).
check('bundle has no hard-coded localhost/127.0.0.1:<port> API URL', !/(localhost|127\.0\.0\.1):\d{2,5}/.test(bundleText), (bundleText.match(/(localhost|127\.0\.0\.1):\d{2,5}/g) || []).slice(0, 3).join(' '));
const pr = await request('/mv-probe/'); const pj = await request('/mv-probe/probe.js');
check('browser probe page served by the gateway', pr.status === 200 && pj.status === 200 && /Permissions-Policy|camera/.test(pr.headers['permissions-policy'] || ''));
// 3. JWKS
const jw = await request('/.well-known/jwks.json'); const jj = json(jw.text);
check('JWKS 200 with RSA keys (public only)', jw.status === 200 && Array.isArray(jj?.keys) && jj.keys.length > 0 && jj.keys.every((k) => k.kty === 'RSA' && !k.d && !k.p && !k.q));
// 4. API without / with wrong key -> device authentication enforced at the backend
const wrong = { 'X-Device-Key': 'invalid-key-for-gateway-test' };
const s0 = await request('/api/checkin/device/session'); const s1 = await request('/api/checkin/device/session', { headers: wrong });
check('session without X-Device-Key rejected (401)', s0.status === 401, `status ${s0.status}`);
check('session with wrong X-Device-Key rejected (401)', s1.status === 401, `status ${s1.status}`);
const U0 = '00000000-0000-4000-8000-000000000001', JSON_H = { ...wrong, 'Content-Type': 'application/json' };
for (const p of ['authority', 'lease', 'bundle']) { const r = await request(`/api/checkin/offline/${p}`, { method: 'POST', headers: JSON_H, ...(p === 'authority' ? {} : { body: JSON.stringify({ designationId: U0, authorityEpoch: 1 }) }) }); check(`offline/${p} with wrong key rejected (401)`, r.status === 401, `status ${r.status}`); }
const sy = await request('/api/checkin/offline/sync', { method: 'POST', headers: JSON_H, body: JSON.stringify({ batchId: U0, designationId: U0, authorityEpoch: 1, closing: false, items: [{ idempotencyKey: '00000000-0000-4000-8000-000000000002', seq: 1, kind: 'OBSERVATION', localDecision: 'NO_DECISION', qrPayload: 'x', clientCheckinAt: new Date().toISOString() }] }) }); check('offline/sync with wrong key rejected (401)', sy.status === 401, `status ${sy.status}`);
const sc = await request('/api/checkin', { method: 'POST', headers: { ...wrong, 'Content-Type': 'application/json' }, body: JSON.stringify({ qrPayload: 'x', idempotencyKey: 'gateway-test', clientCheckinAt: new Date().toISOString() }) });
check('POST /api/checkin with wrong key admits nothing', sc.status !== 200 || json(sc.text)?.outcome === 'DEVICE_NOT_FOUND', `status ${sc.status} ${json(sc.text)?.outcome || ''}`);
// Browser-style requests carry an Origin header; the backend CORS list rejects unknown origins with 403 unless the gateway removes it (found on a real iPhone).
const ORIG = { Origin: base.origin };
const bo = await request('/api/checkin', { method: 'POST', headers: { ...JSON_H, ...ORIG }, body: JSON.stringify({ qrPayload: 'x', idempotencyKey: '00000000-0000-4000-8000-000000000003', clientCheckinAt: new Date().toISOString() }) });
check('browser-style POST /api/checkin with Origin is not CORS-rejected (no 403)', bo.status !== 403 && !/CORS/i.test(bo.text), `status ${bo.status}`);
const bs = await request('/api/checkin/offline/sync', { method: 'POST', headers: { ...JSON_H, ...ORIG }, body: JSON.stringify({ batchId: U0, designationId: U0, authorityEpoch: 1, closing: false, items: [{ idempotencyKey: '00000000-0000-4000-8000-000000000004', seq: 1, kind: 'OBSERVATION', localDecision: 'NO_DECISION', qrPayload: 'x', clientCheckinAt: new Date().toISOString() }] }) });
check('browser-style POST offline/sync with Origin reaches the device check (401, not CORS 403)', bs.status === 401, `status ${bs.status}`);
// 5. nothing else is reachable through the gateway
const denied = ['/api/user', '/api/user/me', '/api/admin/audit/events', '/api/admin/payments', '/api/payment/requests', '/api/events', '/api/tickets', '/api/checkin/devices', '/api/checkin/offline/designations', '/api/checkin/events/00000000-0000-0000-0000-000000000000/records', '/api/checkin/batch', '/internal/audit/manifest', '/actuator/health', '/actuator/prometheus', '/api/checkin/', '/api/checkin/offline/sync/extra'];
const leaked = []; for (const p of denied) { const r = await request(p); if (r.status !== 404) leaked.push(`${p}:${r.status}`); }
check(`${denied.length} admin/internal/other paths are 404 at the gateway`, leaked.length === 0, leaked.join(' '));
const post = await request('/api/checkin/devices', { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: '{}' });
check('device registration (POST /api/checkin/devices) not reachable', post.status === 404, `status ${post.status}`);
// 6. optional authenticated read-only checks
if (process.env.MV_DEVICE_KEY) {
  const k = { 'X-Device-Key': process.env.MV_DEVICE_KEY };
  const a = await request('/api/checkin/device/session', { headers: k }); const aj = json(a.text);
  check('authenticated session 200, no key echoed', a.status === 200 && aj?.status && !a.text.includes(process.env.MV_DEVICE_KEY), `device status ${aj?.status || '?'}`);
  const b = await request('/api/checkin/device/records?limit=5', { headers: k });
  check('authenticated records 200', b.status === 200);
  const o = await request('/api/checkin/offline/authority', { method: 'POST', headers: k }); check('offline/authority answers for a valid key', o.status === 200, `status ${o.status}`);
} else console.log('SKIP  authenticated checks (set MV_DEVICE_KEY to enable)');
console.log(`\n${results.length - failed}/${results.length} passed`);
if (arg('json')) fs.writeFileSync(arg('json'), JSON.stringify({ at: new Date().toISOString(), url: base.origin, results }, null, 1));
process.exit(failed ? 1 : 0);
