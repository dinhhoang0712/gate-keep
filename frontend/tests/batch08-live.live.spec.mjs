// BATCH-08 Phase 05 LIVE acceptance. Real browser -> NGINX (production build) -> Identity/Ticketing/Audit -> PostgreSQL/Kafka. No API mocks.
// Network faults are injected ONLY by (a) browser offline mode and (b) aborting/trimming the real response AFTER the real server committed.
// Every resource is labelled LIVE-B08-<stamp>. Credentials come from the throw-away stack.env under %TEMP% and are never printed.
import { test, expect } from '@playwright/test';
import fs from 'node:fs';
import path from 'node:path';
import { execFileSync } from 'node:child_process';

const enabled = process.env.B08_LIVE === '1';
const DEV = process.env.B08_TARGET === 'dev';
const WEB = DEV ? 'http://localhost:5173' : 'http://localhost:56173';
const envText = enabled && !DEV ? fs.readFileSync(path.join(process.env.TEMP, 'qa-b08', 'stack.env'), 'utf8') : '';
const setting = (n) => envText.match(new RegExp(`^${n}=(.*)$`, 'm'))?.[1].trim() || '';
const stamp = `LIVE-B08-${Date.now()}`;

async function api(request, p, { method = 'GET', token, key, data } = {}) {
  for (let attempt = 0; attempt < 6; attempt++) {
    const r = await request.fetch(`${WEB}${p}`, { method, headers: { ...(token ? { Authorization: `Bearer ${token}` } : {}), ...(key ? { 'X-Device-Key': key } : {}) }, ...(data === undefined ? {} : { data }) });
    if (r.status() === 429) { await new Promise((res) => setTimeout(res, 400 * (attempt + 1))); continue; }
    const text = await r.text(); let json = null; try { json = JSON.parse(text); } catch { /* none */ }
    return { status: r.status(), json };
  }
  throw new Error('rate limited');
}
const ok = (r, what) => { expect(r.status, `${what}: ${JSON.stringify(r.json)}`).toBeLessThan(300); return r.json; };
const pgContainer = () => DEV ? process.env.B08_DEV_PG : execFileSync('docker', ['ps', '--filter', 'label=com.docker.compose.project=qa-b08-live', '--filter', 'label=com.docker.compose.service=postgres', '--format', '{{.Names}}']).toString().trim();
const sql = (q, db = 'ticketing_platform') => execFileSync('docker', ['exec', '-e', `PGPASSWORD=${setting('POSTGRES_ADMIN_PASSWORD') || setting('IDENTITY_DB_PASSWORD')}`, pgContainer(), 'psql', '-U', 'postgres', '-d', db, '-tA', '-F', '|', '-c', q]).toString().trim();
const sqlRows = (q) => sql(q).split('\n').filter(Boolean).map((l) => l.split('|'));

let admin, holder;
test.beforeAll(async ({ request }) => {
  test.skip(!enabled, 'Set B08_LIVE=1 (isolated stack must be up: scripts/qa-b08-live.ps1 -Action up).');
  admin = ok(await api(request, '/api/user/login', { method: 'POST', data: { email: 'admin@ticketing.local', password: 'Admin@12345' } }), 'admin login').accessToken;
  const email = `${stamp.toLowerCase()}@example.test`; const password = 'Qa!Holder-' + Date.now();
  await api(request, '/api/user/register', { method: 'POST', data: { email, password, fullName: `${stamp} holder` } });
  holder = { email, token: ok(await api(request, '/api/user/login', { method: 'POST', data: { email, password } }), 'holder login').accessToken };
});

/** Event + type(s) + tickets + event-bound device + ACTIVE offline authority; returns what the operator and the device would hold. */
async function scene(request, label, { tickets = 4, maxEntries = 1 } = {}) {
  const name = `${stamp} ${label}`;
  const event = ok(await api(request, '/api/event', { method: 'POST', token: admin, data: { name, venue: 'Live B08', description: 'Disposable.', startsAt: new Date(Date.now() + 864e5).toISOString(), endsAt: new Date(Date.now() + 2 * 864e5).toISOString(), status: 'PUBLISHED' } }), 'event');
  const type = ok(await api(request, `/api/event/${event.eventId}/ticket-types`, { method: 'POST', token: admin, data: { name: `${name} T`, priceCents: 0, quota: 50, validFrom: new Date(Date.now() - 6e5).toISOString(), validUntil: new Date(Date.now() + 2 * 864e5).toISOString(), maxEntries, bundleSize: 1 } }), 'type');
  const tix = [];
  for (let i = 0; i < tickets; i++) {
    const [g] = ok(await api(request, `/api/manage/events/${event.eventId}/guests`, { method: 'POST', token: admin, data: { ticketTypeId: type.ticketTypeId, guests: [{ name: `${name} ${i}`, email: holder.email }] } }), 'invite');
    tix.push({ id: g.ticketId, qr: ok(await api(request, `/api/ticket/${g.ticketId}`, { token: holder.token }), 'ticket').qrPayload });
  }
  const device = ok(await api(request, '/api/checkin/devices', { method: 'POST', token: admin, data: { eventId: event.eventId, label: `${name} gate` } }), 'device');
  const des = ok(await api(request, '/api/checkin/offline/designations', { method: 'POST', token: admin, data: { eventId: event.eventId, deviceId: device.deviceId } }), 'designate');
  const act = ok(await api(request, `/api/checkin/offline/designations/${des.designationId}/activate`, { method: 'POST', token: admin }), 'activate');
  const keys = act.pinnedBundleKeys; expect(keys, 'bundle signing key configured in the stack').toBeTruthy();
  return { eventId: event.eventId, typeId: type.ticketTypeId, tickets: tix, device: { id: device.deviceId, key: device.apiKey }, designationId: des.designationId, epoch: des.epoch,
    pinnedJson: JSON.stringify(keys.map((k) => ({ ...k.jwk, kid: k.kid }))), fingerprints: keys.map((k) => k.fingerprint).join(' ') };
}

async function connect(page, s) {
  await page.goto('/checkin');
  await page.getByLabel('Khóa thiết bị').fill(s.device.key);
  await page.getByRole('button', { name: 'Kết nối', exact: true }).click();
  await expect(page.getByTestId('device-session')).toBeVisible();
  await page.getByRole('tab', { name: 'Nhập tay' }).click();
}
async function prepare(page, s) {
  await page.getByLabel(/Khóa xác minh gói tin cậy/).fill(s.pinnedJson);
  await page.getByTestId('pin-fingerprint').fill(s.fingerprints);
  await page.getByRole('button', { name: /Chuẩn bị/ }).first().click();
  await expect(page.getByTestId('offline-panel')).toHaveAttribute('data-phase', 'READY', { timeout: 30000 });
}
const scanUi = async (page, qr) => {
  const button = page.getByRole('button', { name: 'Kiểm tra vé', exact: true });
  // WebKit can drop a fill that races the re-render after the previous scan: re-fill until the controlled input has taken the value
  await expect(async () => { await page.locator('#ci-payload').fill(qr); await expect(button).toBeEnabled({ timeout: 1500 }); }).toPass({ timeout: 20000 });
  await button.click();
};
const provisional = (page) => page.getByTestId('scan-provisional');
const queueText = (page) => page.getByTestId('offline-queue').innerText();
const idbCount = (page) => page.evaluate(() => new Promise((res, rej) => { const r = indexedDB.open('gate-keep-offline'); r.onsuccess = () => { const db = r.result; const q = db.transaction('observations').objectStore('observations').count(); q.onsuccess = () => { db.close(); res(q.result); }; }; r.onerror = () => rej(r.error); }));
const records = (eventId) => sqlRows(`SELECT outcome, count(*) FROM checkin_records WHERE event_id='${eventId}' GROUP BY outcome ORDER BY outcome`);

test('LIVE-1 complete offline workflow: prepare, offline scans, reload, reconnect, sync, replay, reconcile, close', async ({ page, context, request }) => {
  const s = await scene(request, 'main', { tickets: 5 });
  const [tA, tB, tC, tD, tE] = s.tickets;
  const other = await scene(request, 'other-event', { tickets: 1 }); // a genuine ticket of a DIFFERENT event
  const syncBodies = []; page.on('request', (r) => { if (r.url().endsWith('/api/checkin/offline/sync') && r.method() === 'POST') syncBodies.push(r.postDataJSON()); });

  await connect(page, s); await prepare(page, s);
  // financial restriction (Phase 04): while an offline authority is ACTIVE a manual void cannot establish usage, so it is refused fail-closed
  const voidTry = await api(request, `/api/ticket/${tD.id}/status`, { method: 'PATCH', token: admin, data: { status: 'VOID', reason: 'live b08 void during offline authority' } });
  expect(voidTry.status).toBe(409); expect(voidTry.json.code).toBe('USAGE_UNCERTAIN');

  await context.setOffline(true);
  await expect(page.locator('.ci-connection')).toContainText('Mất mạng');
  await scanUi(page, tA.qr); await expect(provisional(page)).toHaveAttribute('data-outcome', 'PROVISIONAL_ADMIT');
  await expect(provisional(page)).toHaveAttribute('data-authoritative', 'false');
  await scanUi(page, tA.qr); await expect(provisional(page)).toContainText('LOCAL_DUPLICATE');                    // local duplicate prevention
  await scanUi(page, tB.qr); await expect(provisional(page)).toHaveAttribute('data-outcome', 'PROVISIONAL_ADMIT');
  await scanUi(page, other.tickets[0].qr); await expect(provisional(page)).toContainText('WRONG_EVENT');          // genuine ticket, wrong event
  const forged = tC.qr.replace(/\.[^.]+$/, '.AAAA');
  await scanUi(page, forged); await expect(provisional(page)).toHaveAttribute('data-outcome', 'PROVISIONAL_DENY'); // invalid signature
  await scanUi(page, tD.qr); await expect(provisional(page)).toHaveAttribute('data-outcome', 'PROVISIONAL_ADMIT'); // not voidable while the authority is active
  await expect.poll(() => idbCount(page)).toBe(6);

  // reload while offline: the shell is served by the service worker, the queue survives, the in-memory credential and offline readiness do not
  await page.reload(); await expect(page.locator('#root')).not.toBeEmpty({ timeout: 20000 });
  expect(await idbCount(page)).toBe(6);
  expect(await page.evaluate(() => JSON.stringify({ ...localStorage, ...sessionStorage }))).not.toContain(s.device.key);

  await context.setOffline(false);
  expect(syncBodies).toHaveLength(0);                                      // nothing left the device while offline
  await connect(page, s); await prepare(page, s);                           // online again: calibration + bundle re-established
  await expect.poll(async () => queueText(page), { timeout: 60000 }).toContain('6 đã xác nhận');

  // authoritative outcomes (server clock, engine rules, financial state) override every provisional claim
  const outcomes = sqlRows(`SELECT o.offline_seq, o.local_decision, o.authoritative_outcome, o.checkin_record_id IS NOT NULL FROM offline_observations o WHERE o.designation_id='${s.designationId}' ORDER BY o.offline_seq`);
  expect(outcomes.map((r) => `${r[1]}>${r[2]}>${r[3]}`)).toEqual([
    'PROVISIONAL_ADMIT>ACCEPTED>t', 'PROVISIONAL_DENY>RECORDED>f', 'PROVISIONAL_ADMIT>ACCEPTED>t', 'PROVISIONAL_DENY>RECORDED>f', 'PROVISIONAL_DENY>RECORDED>f', 'PROVISIONAL_ADMIT>ACCEPTED>t']);
  expect(records(s.eventId).map((r) => `${r[0]}:${r[1]}`)).toEqual(['ACCEPTED:3']);
  expect(sql(`SELECT count(*) FROM checkin_records WHERE event_id='${s.eventId}' AND ticket_id IS NOT NULL AND idempotency_key IS NULL`)).toBe('0');
  expect(sql(`SELECT count(*) FROM (SELECT ticket_id FROM checkin_records WHERE event_id='${s.eventId}' AND outcome='ACCEPTED' GROUP BY ticket_id HAVING count(*) > 1) x`)).toBe('0');
  // every linked record belongs to the same device, event and key (no cross-linking)
  expect(sql(`SELECT count(*) FROM offline_observations o JOIN checkin_records c ON c.id=o.checkin_record_id WHERE o.designation_id='${s.designationId}' AND (c.device_id<>o.device_id OR c.event_id<>o.event_id OR c.idempotency_key<>o.idempotency_key)`)).toBe('0');
  await expect(page.getByTestId('offline-queue')).toContainText('0 chờ');

  // replaying the exact same synchronisation: identical answers, no new rows
  const before = sql(`SELECT (SELECT count(*) FROM checkin_records WHERE event_id='${s.eventId}') || '/' || (SELECT count(*) FROM offline_observations WHERE designation_id='${s.designationId}')`);
  expect(syncBodies.length).toBeGreaterThan(0);
  for (const body of syncBodies) {
    const r = await api(request, '/api/checkin/offline/sync', { method: 'POST', key: s.device.key, data: body });
    expect(r.status).toBe(200); expect(r.json.items.every((i) => i.status === 'ACKED')).toBe(true);
  }
  expect(sql(`SELECT (SELECT count(*) FROM checkin_records WHERE event_id='${s.eventId}') || '/' || (SELECT count(*) FROM offline_observations WHERE designation_id='${s.designationId}')`)).toBe(before);

  // safe closure: the authority is revoked, the device performs a CLOSING synchronisation, only then E1 is accepted
  ok(await api(request, `/api/checkin/offline/designations/${s.designationId}/revoke`, { method: 'POST', token: admin }), 'revoke');
  expect((await api(request, `/api/checkin/offline/designations/${s.designationId}/close`, { method: 'POST', token: admin, data: { evidenceKind: 'E1', evidenceRef: 'no closing sync yet' } })).status).toBe(400);
  const closing = ok(await api(request, '/api/checkin/offline/sync', { method: 'POST', key: s.device.key, data: { batchId: crypto.randomUUID(), designationId: s.designationId, authorityEpoch: s.epoch, closing: true,
    items: [{ idempotencyKey: crypto.randomUUID(), seq: 7, kind: 'OBSERVATION', localDecision: 'NO_DECISION', localReason: 'CLOSING', qrPayload: tE.qr, clientCheckinAt: new Date(Date.now() - 5000).toISOString() }] } }), 'closing sync');
  expect(closing.closeCandidate).toBe(true);
  ok(await api(request, `/api/checkin/offline/designations/${s.designationId}/close`, { method: 'POST', token: admin, data: { evidenceKind: 'E1', evidenceRef: 'closing sync acknowledged' } }), 'close');
  expect(sql(`SELECT state||'/'||resolution FROM offline_designations WHERE designation_id='${s.designationId}'`)).toBe('CLOSED/RECONCILED');

  // centralized audit: facts that already exist for this scope reached the Audit Service through the real relay. AE-OFF-* are PENDING_CONTRACT.
  await expect.poll(async () => { const r = await api(request, `/api/admin/audit/resources/DEVICE/${s.device.id}/timeline`, { token: admin }); return r.status === 200 ? JSON.stringify(r.json) : `HTTP_${r.status}`; }, { timeout: 90000 }).toContain('DEVICE_REGISTERED');
  // AE-OFF facts, emitted in the business transaction and delivered by the real relay to the central Audit Service (shared contract with the AE-OFF delta)
  const timeline = async (type, id) => { const r = await api(request, `/api/admin/audit/resources/${type}/${id}/timeline`, { token: admin }); return r.status === 200 ? JSON.stringify(r.json) : `HTTP_${r.status}`; };
  await expect.poll(() => timeline('OFFLINE_DESIGNATION', s.designationId), { timeout: 90000 }).toContain('OFFLINE_AUTHORITY_CLOSED');
  const designationTimeline = await timeline('OFFLINE_DESIGNATION', s.designationId);
  for (const a of ['OFFLINE_AUTHORITY_DESIGNATED', 'OFFLINE_AUTHORITY_STATE_CHANGED']) expect(designationTimeline).toContain(a);
  const batchId = syncBodies[0].batchId;
  const batchTimeline = await timeline('SYNC_BATCH', batchId);
  for (const a of ['SYNC_BATCH_RECEIVED', 'SYNC_BATCH_ACKNOWLEDGED']) expect(batchTimeline).toContain(a);
  expect(designationTimeline + batchTimeline).not.toContain(s.device.key);
  expect(designationTimeline + batchTimeline).not.toContain(tA.qr);
  expect(sql(`SELECT count(*) FROM audit_source_event WHERE envelope->>'action'='LOCAL_PROVISIONAL_ADMISSION_OBSERVED' AND envelope->'scope'->>'eventId'='${s.eventId}'`)).toBe('7');
  await page.screenshot({ path: 'tmp/b08-live-main.png' });
});

test('LIVE-2 response lost after commit and a partial acknowledgement never duplicate or lose an item', async ({ page, context, request }) => {
  const s = await scene(request, 'lost-response', { tickets: 3 });
  await connect(page, s); await prepare(page, s);
  await context.setOffline(true);
  for (const t of s.tickets) { await scanUi(page, t.qr); await expect(provisional(page)).toHaveAttribute('data-outcome', 'PROVISIONAL_ADMIT'); }
  await context.setOffline(false);
  let phase = 0;
  await page.route('**/api/checkin/offline/sync', async (route) => {
    if (phase === 0) { phase = 1; await route.fetch(); await route.abort('connectionreset'); return; }           // the server COMMITTED, the device never hears
    if (phase === 1) { phase = 2; const res = await route.fetch(); const body = await res.json(); body.items = body.items.slice(0, 1); await route.fulfill({ response: res, json: body }); return; } // partial ack
    await route.continue();
  });
  await expect.poll(async () => queueText(page), { timeout: 90000 }).toContain('3 đã xác nhận');
  expect(records(s.eventId).map((r) => `${r[0]}:${r[1]}`)).toEqual(['ACCEPTED:3']);
  expect(sql(`SELECT count(*) FROM offline_observations WHERE designation_id='${s.designationId}'`)).toBe('3');
  expect(sql(`SELECT count(DISTINCT idempotency_key) FROM checkin_records WHERE event_id='${s.eventId}'`)).toBe('3');
});

test('LIVE-3 revoked device: batch refused, queue preserved, administrator recovery for review, only cessation closes', async ({ page, context, request }) => {
  const s = await scene(request, 'revoked', { tickets: 2 });
  await connect(page, s); await prepare(page, s);
  await context.setOffline(true);
  await scanUi(page, s.tickets[0].qr); await expect(provisional(page)).toHaveAttribute('data-outcome', 'PROVISIONAL_ADMIT');
  await scanUi(page, s.tickets[1].qr); await expect(provisional(page)).toHaveAttribute('data-outcome', 'PROVISIONAL_ADMIT');
  ok(await api(request, `/api/checkin/devices/${s.device.id}/revoke`, { method: 'PATCH', token: admin }), 'revoke device');
  await context.setOffline(false);
  await page.evaluate(() => window.dispatchEvent(new Event('online')));
  await expect(page.getByTestId('offline-notice')).toBeVisible({ timeout: 60000 });
  expect(await idbCount(page)).toBe(2);                                    // preserved on the device
  expect(sql(`SELECT count(*) FROM offline_observations WHERE designation_id='${s.designationId}'`)).toBe('0');
  expect(records(s.eventId)).toEqual([]);
  const exported = await page.evaluate(() => new Promise((res) => { const r = indexedDB.open('gate-keep-offline'); r.onsuccess = () => { const q = r.result.transaction('observations').objectStore('observations').getAll(); q.onsuccess = () => res(q.result.map((o) => ({ idempotencyKey: o.idempotencyKey, seq: o.seq, kind: o.kind, localDecision: o.localDecision, localReason: o.localReason, qrPayload: o.qrPayload, clientCheckinAt: o.clientCheckinAt }))); }; }));
  const rec = ok(await api(request, `/api/checkin/offline/designations/${s.designationId}/recovery-import`, { method: 'POST', token: admin, data: { items: exported } }), 'recovery');
  expect(rec.items.every((i) => i.status === 'ACKED' && i.outcome === 'RECORDED')).toBe(true);
  expect(records(s.eventId)).toEqual([]);                                   // never an admission
  expect(sql(`SELECT count(*) FROM offline_observations WHERE designation_id='${s.designationId}' AND reconciliation_status='RECOVERED_FOR_REVIEW'`)).toBe('2');
  // AE-OFF-012 replay safety: importing the same file again adds no event
  const again = ok(await api(request, `/api/checkin/offline/designations/${s.designationId}/recovery-import`, { method: 'POST', token: admin, data: { items: exported } }), 'recovery replay').items;
  expect(again).toHaveLength(2);
  ok(await api(request, `/api/checkin/offline/designations/${s.designationId}/revoke`, { method: 'POST', token: admin }), 'revoke authority');
  expect((await api(request, `/api/checkin/offline/designations/${s.designationId}/close`, { method: 'POST', token: admin, data: { evidenceKind: 'E1', evidenceRef: 'x' } })).status).toBe(400);
  ok(await api(request, `/api/checkin/offline/designations/${s.designationId}/close`, { method: 'POST', token: admin, data: { evidenceKind: 'E2', evidenceRef: 'reviewed recovered queue' } }), 'close E2');
  expect(sql(`SELECT resolution FROM offline_designations WHERE designation_id='${s.designationId}'`)).toBe('CESSATION');
  // AE-OFF-012: one success event for the recovery, a replay of the same import adds none, and it reaches the central Audit Service exactly once
  // a repeat after the authority is closed is REJECTED and records nothing
  const afterClose = await api(request, `/api/checkin/offline/designations/${s.designationId}/recovery-import`, { method: 'POST', token: admin, data: { items: exported } });
  expect(afterClose.status).toBe(403);
  expect(sql(`SELECT count(*) FROM audit_source_event WHERE envelope->>'action'='OFFLINE_OBSERVATIONS_RECOVERED' AND envelope->'resource'->>'id'='${s.designationId}'`)).toBe('1');
  await expect.poll(async () => { const r = await api(request, `/api/admin/audit/resources/OFFLINE_DESIGNATION/${s.designationId}/timeline`, { token: admin }); return r.status === 200 ? (JSON.stringify(r.json).split('"OFFLINE_OBSERVATIONS_RECOVERED"').length - 1) : -1; }, { timeout: 90000 }).toBe(1);
});

test('LIVE-4 expiry: late delivery is reconciled only up to the boundary and a sync never revives the authority', async ({ request }) => {
  const s = await scene(request, 'expiry', { tickets: 2 });
  const item = (t, seq, at) => ({ idempotencyKey: crypto.randomUUID(), seq, kind: 'ADMISSION', localDecision: 'PROVISIONAL_ADMIT', localReason: 'INSIDE_WINDOW', qrPayload: t.qr, clientCheckinAt: at.toISOString() });
  const before = item(s.tickets[0], 1, new Date(Date.now() - 30000));
  ok(await api(request, `/api/checkin/offline/designations/${s.designationId}/expire`, { method: 'POST', token: admin }), 'expire');
  const lease = ok(await api(request, '/api/checkin/offline/lease', { method: 'POST', key: s.device.key, data: { designationId: s.designationId, authorityEpoch: s.epoch } }), 'lease');
  expect(lease.leaseGranted).toBe(false); expect(lease.state).toBe('EXPIRED');
  const after = item(s.tickets[1], 2, new Date(Date.now() + 60000));
  const r = ok(await api(request, '/api/checkin/offline/sync', { method: 'POST', key: s.device.key, data: { batchId: crypto.randomUUID(), designationId: s.designationId, authorityEpoch: s.epoch, closing: false, items: [before, after] } }), 'sync');
  expect(r.items.map((i) => i.outcome)).toEqual(['ACCEPTED', 'NOT_AUTHORIZED']);
  expect(sql(`SELECT state FROM offline_designations WHERE designation_id='${s.designationId}'`)).toBe('EXPIRED');
  expect(records(s.eventId).map((x) => `${x[0]}:${x[1]}`)).toEqual(['ACCEPTED:1']);
  expect(sql(`SELECT reconciliation_status FROM offline_observations WHERE idempotency_key='${after.idempotencyKey}'`)).toBe('AFTER_AUTHORITY');
});
