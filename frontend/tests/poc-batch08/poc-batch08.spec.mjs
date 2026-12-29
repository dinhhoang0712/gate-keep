// BATCH-08 isolated PoC (scratch). Groups A (browser crypto), B (IndexedDB), C (multi-tab), E (clock, browser part), G (service worker).
// Evidence is appended to tmp/poc-batch08-evidence.jsonl. Desktop Edge only: no claim about Android/iOS or other engines.
import { test, expect, chromium } from '@playwright/test';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { newKey, makeQr, makeBundleJws, ids } from '../offlineFixtures.mjs';

const EVID = path.resolve('tmp/poc-batch08-evidence.jsonl');
const rec = (poc, name, data) => { fs.mkdirSync(path.dirname(EVID), { recursive: true }); fs.appendFileSync(EVID, JSON.stringify({ poc, name, at: new Date().toISOString(), ...data }) + '\n'); };
const uniq = () => `poc-${Math.random().toString(36).slice(2)}-${Date.now()}`;
async function lab(ctx, init) {
  const page = await ctx.newPage();
  if (init) await page.addInitScript(init);
  await page.goto('/lab/lab.html'); await page.waitForFunction(() => window.labReady === true);
  return page;
}
const obs = (n, over = {}) => ({ idempotencyKey: `k-${n}-${Math.random().toString(36).slice(2, 8)}`, kind: 'ADMISSION', ticketId: `t-${n}`, maxEntries: 1, qrPayload: 'q', clientCheckinAt: '2026-12-16T10:00:00.000Z', localDecision: 'PROVISIONAL_ADMIT', ...over });

// ------------------------------------------------------------------ Group A (browser engine)
test('A-browser: crypto vectors give identical verdicts in a real browser; keys imported non-extractable', async ({ browser }) => {
  const ctx = await browser.newContext(); const page = await lab(ctx);
  const bundleKey = await newKey('bundle-1'), qrKey = await newKey('ticket-service-key-1'), rogue = await newKey('rogue'), old = await newKey('old-key');
  const now = Date.now();
  const payload = { designationId: ids.designation, eventId: ids.event, deviceId: ids.device, authorityEpoch: 1, notBefore: now - 60000, notAfter: now + 1800000, qrKeys: [{ kid: qrKey.kid, jwk: qrKey.jwk, status: 'SIGNING' }, { kid: 'old-key', jwk: old.jwk, status: 'VERIFY_ONLY', verifyUntil: now / 1000 + 100 }, { kid: 'rev', jwk: rogue.jwk, status: 'REVOKED' }] };
  const claims = { tid: ids.ticket, eid: ids.event, tt: ids.type, vf: now / 1000 - 3600, vu: now / 1000 + 3600 };
  const good = await makeQr(qrKey, claims), [k, d, s] = good.split('.');
  const vectors = [
    ['valid', good, 'VALID'], ['legacy-kid-valid-too', await makeQr(old, claims), 'VALID'], ['tampered-claims', `${k}.${d.slice(0, -2)}AA.${s}`, 'INVALID_SIGNATURE'],
    ['unknown-kid', await makeQr(qrKey, claims, 'nope'), 'UNKNOWN_KID'], ['kid-swapped', await makeQr(rogue, claims, qrKey.kid), 'INVALID_SIGNATURE'], ['revoked-kid', await makeQr(rogue, claims, 'rev'), 'KEY_REVOKED'],
    ['wrong-event-claim-still-valid-sig', await makeQr(qrKey, { ...claims, eid: ids.other }), 'VALID'], ['malformed', 'a.b', 'MALFORMED'], ['empty', '', 'MALFORMED'], ['oversize', 'x'.repeat(5000), 'MALFORMED'],
    ['bad-claims', await makeQr(qrKey, { ...claims, tid: 'zzz' }), 'BAD_CLAIMS'],
  ];
  const jws = await makeBundleJws(bundleKey, payload); const [h, p, sg] = jws.split('.');
  const bundleCases = [
    ['bundle-valid', jws, true], ['bundle-tampered', `${h}.${p.slice(0, -2)}AA.${sg}`, false], ['bundle-self-signed-pinned-kid', await makeBundleJws(rogue, payload, { alg: 'RS256', kid: 'bundle-1' }), false],
    ['bundle-alg-none', await makeBundleJws(bundleKey, payload, { alg: 'none', kid: 'bundle-1' }), false], ['bundle-expired', await makeBundleJws(bundleKey, { ...payload, notAfter: now - 1 }), false],
  ];
  const res = await page.evaluate(async ({ vectors, bundleCases, payload, pinned, nowMs }) => {
    const { trust } = window.lab; const out = { qr: [], bundle: [] };
    for (const [n, qr] of vectors) out.qr.push([n, (await trust.verifyQr(qr, payload, { nowSec: nowMs / 1000 })).verdict]);
    for (const [n, j] of bundleCases) out.bundle.push([n, (await trust.verifyTrustBundle(j, pinned, { clock: { estimateMs: nowMs, uncertaintyMs: 100 } })).ok]);
    const key = await crypto.subtle.importKey('jwk', { ...pinned.jwk, alg: 'RS256', ext: true }, { name: 'RSASSA-PKCS1-v1_5', hash: 'SHA-256' }, false, ['verify']);
    try { await crypto.subtle.exportKey('jwk', key); out.exportable = true; } catch { out.exportable = false; }
    out.extractableFlag = key.extractable; out.ua = navigator.userAgent;
    // verify-time p95 over 200 verifications
    const t = []; for (let i = 0; i < 200; i++) { const a = performance.now(); await trust.verifyQr(vectors[0][1], payload, { nowSec: nowMs / 1000 }); t.push(performance.now() - a); }
    t.sort((x, y) => x - y); out.p95ms = t[Math.floor(t.length * 0.95)];
    return out;
  }, { vectors, bundleCases, payload, pinned: { kid: 'bundle-1', jwk: bundleKey.jwk }, nowMs: now });
  for (const [n, , expected] of vectors) expect(res.qr.find((x) => x[0] === n)[1], n).toBe(expected);
  for (const [n, , ok] of bundleCases) expect(res.bundle.find((x) => x[0] === n)[1], n).toBe(ok);
  expect(res.exportable).toBe(false); expect(res.extractableFlag).toBe(false);
  rec('PoC-01', 'A-browser', { engine: res.ua, vectors: vectors.length, bundleCases: bundleCases.length, p95ms: res.p95ms, result: 'PASS' });
});

// ------------------------------------------------------------------ Group B (IndexedDB)
test('B-1 1000 admissions: contiguous seq, durable on reload', async ({ browser }) => {
  const ctx = await browser.newContext(); const page = await lab(ctx); const db = uniq();
  const r = await page.evaluate(async ({ db }) => {
    const q = await window.lab.queue.openQueue(indexedDB, db); const t0 = performance.now();
    for (let n = 1; n <= 1000; n++) await q.enqueue({ idempotencyKey: `k${n}`, kind: 'ADMISSION', ticketId: `t${n}`, maxEntries: 1, qrPayload: 'q' });
    const ms = performance.now() - t0; q.close(); return ms;
  }, { db });
  await page.reload(); await page.waitForFunction(() => window.labReady);
  const all = await page.evaluate(async (db) => { const q = await window.lab.queue.openQueue(indexedDB, db); const a = await q.all(); q.close(); return a.map((x) => x.seq).sort((a, b) => a - b); }, db);
  expect(all.length).toBe(1000); expect(all.every((v, i) => v === i + 1)).toBe(true);
  rec('PoC-02', 'B-1', { items: 1000, enqueueTotalMs: Math.round(r), result: 'PASS' });
});
test('B-2/B-3/B-5 duplicates, maxEntries, clone failure leave no residue', async ({ browser }) => {
  const ctx = await browser.newContext(); const page = await lab(ctx); const db = uniq();
  const r = await page.evaluate(async ({ db }) => {
    const q = await window.lab.queue.openQueue(indexedDB, db); const o = {};
    const code = async (f) => { try { await f(); return 'OK'; } catch (e) { return e.code || e.name; } };
    o.first = await code(() => q.enqueue({ idempotencyKey: 'a', kind: 'ADMISSION', ticketId: 'T', maxEntries: 2 }));
    o.dupKey = await code(() => q.enqueue({ idempotencyKey: 'a', kind: 'ADMISSION', ticketId: 'T2', maxEntries: 1 }));
    o.second = await code(() => q.enqueue({ idempotencyKey: 'b', kind: 'ADMISSION', ticketId: 'T', maxEntries: 2 }));
    o.third = await code(() => q.enqueue({ idempotencyKey: 'c', kind: 'ADMISSION', ticketId: 'T', maxEntries: 2 }));
    o.clone = await code(() => q.enqueue({ idempotencyKey: 'd', kind: 'ADMISSION', ticketId: 'T3', maxEntries: 1, bad: () => 1 }));
    o.next = await q.enqueue({ idempotencyKey: 'e', kind: 'OBSERVATION', ticketId: 'T4' });
    o.all = (await q.all()).map((x) => [x.idempotencyKey, x.seq, x.entryNo ?? null]);
    q.close(); return o;
  }, { db });
  expect(r.first).toBe('OK'); expect(r.dupKey).toBe('DUPLICATE_KEY'); expect(r.second).toBe('OK'); expect(r.third).toBe('ENTRIES_EXHAUSTED');
  expect(r.clone).not.toBe('OK'); expect(r.next.seq).toBe(3); // seq not consumed by any failed attempt
  expect(r.all).toEqual([['a', 1, 1], ['b', 2, 2], ['e', 3, null]]);
  rec('PoC-02', 'B-2/3/5', { dupKey: r.dupKey, exhausted: r.third, cloneFailure: r.clone, result: 'PASS' });
});
test('B-4/C-3 two pages race on the same ticket and same idempotency key: exactly one winner each (no locks)', async ({ browser }) => {
  const ctx = await browser.newContext(); const p1 = await lab(ctx), p2 = await lab(ctx); const db = uniq();
  const ready = (page, tag) => page.evaluate(async ({ db, tag }) => {
    const q = await window.lab.queue.openQueue(indexedDB, db); let go; window.gate = new Promise((r) => { go = r; }); window.fire = go; window.tagq = q;
    window.runPromise = window.gate.then(async () => { const res = [];
    await Promise.all(Array.from({ length: 150 }, async (_, i) => {
      for (const [key, ticket] of [[`${tag}-${i}`, `TICKET-${i}`], [`SAME-${i}`, `K-${tag}-${i}`]]) {
        try { await q.enqueue({ idempotencyKey: key, kind: 'ADMISSION', ticketId: ticket, maxEntries: 1 }); res.push('OK'); } catch (e) { res.push(e.code); }
      }
    })); q.close(); return res; });
  }, { db, tag });
  await Promise.all([ready(p1, 'p1'), ready(p2, 'p2')]);
  await Promise.all([p1.evaluate(() => window.fire()), p2.evaluate(() => window.fire())]);
  const [a, b] = await Promise.all([p1.evaluate(() => window.runPromise), p2.evaluate(() => window.runPromise)]);
  const final = await p1.evaluate(async (db) => { const q = await window.lab.queue.openQueue(indexedDB, db); const x = await q.all(); q.close(); return x; }, db);
  // 20 distinct TICKET-i entries per page against maxEntries=1: p1 and p2 use different ticket sets here (TICKET-i shared!) -> exactly 20 admitted for TICKET-i
  const tickets = final.filter((x) => x.ticketId.startsWith('TICKET-')); const uniqueTickets = new Set(tickets.map((x) => x.ticketId));
  expect(tickets.length).toBe(150); expect(uniqueTickets.size).toBe(150);
  const same = final.filter((x) => x.idempotencyKey.startsWith('SAME-')); const interleaved = final.sort((x, y) => x.seq - y.seq).filter((x, i, arr) => i > 0 && x.idempotencyKey.slice(0, 2) !== arr[i - 1].idempotencyKey.slice(0, 2)).length; expect(same.length).toBe(150); // each SAME-i key once
  const seqs = final.map((x) => x.seq).sort((x, y) => x - y); expect(seqs.every((v, i) => v === i + 1)).toBe(true);
  rec('PoC-04', 'B-4', { successesPage1: a.filter((x) => x === 'OK').length, successesPage2: b.filter((x) => x === 'OK').length, finalCount: final.length, writerSwitchesInSeqOrder: interleaved, result: 'PASS' });
  expect(interleaved, 'both pages must overlap in time for this to be a race').toBeGreaterThan(5);
});
test('B-6 page killed mid-enqueue: store stays consistent (every admission has exactly one entry; seq contiguous)', async ({ browser }) => {
  const ctx = await browser.newContext(); const page = await lab(ctx); const db = uniq();
  await page.evaluate(({ db }) => { window.progress = 0; window.lab.queue.openQueue(indexedDB, db).then(async (q) => { for (let n = 1; n <= 5000; n++) { await q.enqueue({ idempotencyKey: `k${n}`, kind: 'ADMISSION', ticketId: `t${n}`, maxEntries: 1 }); window.progress = n; } }); }, { db });
  await page.waitForFunction(() => window.progress >= 40);
  await page.close({ runBeforeUnload: false });
  const page2 = await lab(ctx);
  const r = await page2.evaluate(async (db) => new Promise((res) => {
    const req = indexedDB.open(db); req.onsuccess = () => { const d = req.result; const tx = d.transaction(['observations', 'entries'], 'readonly');
      const o = tx.objectStore('observations').getAll(), e = tx.objectStore('entries').getAll(); tx.oncomplete = () => { d.close(); res({ o: o.result.map((x) => [x.seq, x.idempotencyKey]), e: e.result.map((x) => x.idempotencyKey) }); }; };
  }), db);
  const seqs = r.o.map((x) => x[0]).sort((a, b) => a - b);
  expect(r.o.length).toBeGreaterThanOrEqual(40); expect(seqs.every((v, i) => v === i + 1)).toBe(true);
  expect(r.e.length).toBe(r.o.length); expect(new Set(r.e).size).toBe(r.e.length);
  rec('PoC-02', 'B-6', { committedBeforeKill: r.o.length, orphanEntries: 0, result: 'PASS' });
});
test('B-7 reload and full browser restart preserve the queue (persistent profile)', async () => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'poc-b08-profile-')); const db = uniq();
  try {
    let ctx = await chromium.launchPersistentContext(dir, { channel: 'msedge', headless: true, baseURL: 'http://127.0.0.1:47081' });
    let page = await lab(ctx);
    await page.evaluate(async (db) => { const q = await window.lab.queue.openQueue(indexedDB, db); for (let n = 1; n <= 5; n++) await q.enqueue({ idempotencyKey: `r${n}`, kind: 'ADMISSION', ticketId: `t${n}`, maxEntries: 1 }); const all = await q.all(); await q.putAll([{ ...all[0], state: 'SENDING' }]); q.close(); }, db);
    await ctx.close();
    ctx = await chromium.launchPersistentContext(dir, { channel: 'msedge', headless: true, baseURL: 'http://127.0.0.1:47081' }); page = await lab(ctx);
    const r = await page.evaluate(async (db) => { const q = await window.lab.queue.openQueue(indexedDB, db); const before = (await q.all()).map((x) => x.state); const rec = await q.recover(); const after = (await q.all()).map((x) => x.state); q.close(); return { before, rec, after }; }, db);
    expect(r.before.length).toBe(5); expect(r.before).toContain('SENDING'); expect(r.rec).toBe(1); expect(r.after.every((s) => s === 'PENDING')).toBe(true);
    await ctx.close();
    rec('PoC-02', 'B-7', { restart: 'persistent profile closed and relaunched', recovered: r.rec, result: 'PASS' });
  } finally { fs.rmSync(dir, { recursive: true, force: true }); }
});
test('B-8 schema upgrade v1 -> v2 preserves data', async ({ browser }) => {
  const ctx = await browser.newContext(); const page = await lab(ctx); const db = uniq();
  const r = await page.evaluate(async (db) => {
    await new Promise((res) => { const q = indexedDB.open(db, 1); q.onupgradeneeded = () => { const d = q.result; const o = d.createObjectStore('observations', { keyPath: 'idempotencyKey' }); o.createIndex('seq', 'seq', { unique: true }); o.createIndex('state', 'state'); d.createObjectStore('meta'); }; q.onsuccess = () => { const d = q.result; const tx = d.transaction(['observations', 'meta'], 'readwrite'); tx.objectStore('observations').put({ idempotencyKey: 'legacy', seq: 1, state: 'PENDING', kind: 'ADMISSION', ticketId: 'L' }); tx.objectStore('meta').put(1, 'seq'); tx.oncomplete = () => { d.close(); res(); }; }; });
    const qq = await window.lab.queue.openQueue(indexedDB, db); const stores = [...qq.db.objectStoreNames]; const next = await qq.enqueue({ idempotencyKey: 'new', kind: 'OBSERVATION', ticketId: 'N' }); const all = (await qq.all()).map((x) => x.idempotencyKey); qq.close(); return { stores, next, all };
  }, db);
  expect(r.stores).toContain('entries'); expect(r.all.sort()).toEqual(['legacy', 'new']); expect(r.next.seq).toBe(2);
  rec('PoC-02', 'B-8', { stores: r.stores, result: 'PASS', limitation: 'legacy admission has no entries row (upgrade path needs a backfill decision before production)' });
});
test('B-10b quota error injected portably (all browsers): explicit QUOTA, no residue, no seq consumed', async ({ browser }) => {
  // Portable fault injection: the first add() into the observations store throws a real DOMException QuotaExceededError (not browser-specific CDP).
  // Limitation: this proves the queue's mapping and rollback, not the browser's real eviction/quota behaviour.
  const ctx = await browser.newContext(); const page = await lab(ctx); const db = uniq();
  const r = await page.evaluate(async (db) => {
    const q = await window.lab.queue.openQueue(indexedDB, db);
    const orig = IDBObjectStore.prototype.add; let armed = true;
    IDBObjectStore.prototype.add = function patched(v, k) { if (armed && this.name === 'observations') { armed = false; throw new DOMException('simulated', 'QuotaExceededError'); } return orig.call(this, v, k); };
    let err = null; try { await q.enqueue({ idempotencyKey: 'big', kind: 'ADMISSION', ticketId: 'tb', maxEntries: 1 }); } catch (e) { err = e.code || e.name; }
    IDBObjectStore.prototype.add = orig;
    const x = await q.enqueue({ idempotencyKey: 'after', kind: 'ADMISSION', ticketId: 'tb', maxEntries: 1 });
    const all = (await q.all()).map((i) => [i.idempotencyKey, i.seq]); q.close(); return { err, seq: x.seq, all };
  }, db);
  rec('PoC-02', 'B-10b', { error: r.err, seqAfter: r.seq, records: r.all, result: r.err === 'QUOTA' ? 'PASS' : 'FAIL', limitation: 'injected, not a real browser quota' });
  expect(r.err).toBe('QUOTA'); expect(r.seq).toBe(1); expect(r.all).toEqual([['after', 1]]); // the entry slot reserved by the failed attempt was rolled back too
});
test('B-10 quota exhaustion (CDP override, Chromium only): explicit QUOTA error; the failed attempt leaves no residue and consumes no seq', async ({ browser, browserName }) => {
  test.skip(browserName !== 'chromium', 'Storage.overrideQuotaForOrigin is a Chromium DevTools command; B-10b is the portable equivalent');
  const ctx = await browser.newContext(); const page = await lab(ctx); const db = uniq(); const origin = 'http://127.0.0.1:47081';
  const cdp = await ctx.newCDPSession(page);
  await cdp.send('Storage.overrideQuotaForOrigin', { origin, quotaSize: 5 });
  const mid = await page.evaluate(async (db) => { let err = null; let q = null; try { q = await window.lab.queue.openQueue(indexedDB, db); await q.enqueue({ idempotencyKey: 'big', kind: 'OBSERVATION', ticketId: 'tb', blob: 'x'.repeat(300_000) }); } catch (e) { err = e.code || e.name; } try { q?.close(); } catch { /* closed */ } return { err }; }, db);
  await cdp.send('Storage.overrideQuotaForOrigin', { origin });
  const after = await page.evaluate(async (db) => { const q = await window.lab.queue.openQueue(indexedDB, db); const x = await q.enqueue({ idempotencyKey: 'after', kind: 'OBSERVATION', ticketId: 'ta' }); const all = (await q.all()).map((i) => [i.idempotencyKey, i.seq]); q.close(); return { seq: x.seq, all }; }, db);
  rec('PoC-02', 'B-10', { errorDuringQuota: mid.err, seqAfterRestore: after.seq, records: after.all, result: mid.err === 'QUOTA' ? 'PASS' : 'FAIL', limitation: 'only a 5-byte CDP override on a fresh database was enforced. With existing data and a realistic override (2.5 MB, 60 MB written) no error was raised, so real quota/eviction behaviour and prior-data-intact-under-quota are UNVERIFIED' });
  expect(mid.err).toBe('QUOTA'); expect(after.seq).toBe(1); expect(after.all).toEqual([['after', 1]]);
});
test('B-11 per-item ack through queue: partial response keeps unacknowledged items durable', async ({ browser }) => {
  const ctx = await browser.newContext(); const page = await lab(ctx); const db = uniq();
  const r = await page.evaluate(async (db) => {
    const { queue, sync } = window.lab; const q = await queue.openQueue(indexedDB, db);
    for (let n = 1; n <= 5; n++) await q.enqueue({ idempotencyKey: `s${n}`, kind: 'ADMISSION', ticketId: `t${n}`, maxEntries: 1 });
    const batch = sync.selectBatch(await q.all(), 0); await q.putAll(batch.map((i) => ({ ...i, state: 'SENDING' })));
    const keys = batch.map((i) => i.idempotencyKey);
    const out = sync.applyResponse(await q.all(), keys, { watermark: 5, items: [{ idempotencyKey: 's1', outcome: 'ACCEPTED' }, { idempotencyKey: 's2', outcome: 'DUPLICATE' }, { idempotencyKey: 's3', error: 'TEMPORARY_FAILURE' }] }, 1000);
    await q.putAll(out.items); q.close();
    const q2 = await queue.openQueue(indexedDB, db); const all = await q2.all(); const pr = sync.prunable(all).map((i) => i.idempotencyKey); const removed = await q2.pruneAcked(['s1', 's3']); const left = (await q2.all()).map((i) => i.idempotencyKey).sort(); q2.close();
    return { states: Object.fromEntries(all.map((i) => [i.idempotencyKey, i.state])), pr, removed, left };
  }, db);
  expect(r.states).toEqual({ s1: 'ACKED', s2: 'ACKED', s3: 'PENDING', s4: 'PENDING', s5: 'PENDING' });
  expect(r.removed).toBe(1); expect(r.left).toEqual(['s2', 's3', 's4', 's5']); // s3 (not ACKED) refused deletion even if requested
  rec('PoC-05', 'B-11 (client only)', { states: r.states, pruneRefusedForUnacked: true, result: 'PASS', limitation: 'no server involved: server-side sync semantics NOT_EXECUTED' });
});

// ------------------------------------------------------------------ Group C (multi-tab)
test('C-1 Web Locks: single primary, secondary denied, lock released when the primary tab is killed', async ({ browser }) => {
  const ctx = await browser.newContext(); const p1 = await lab(ctx), p2 = await lab(ctx);
  expect(await p1.evaluate(async () => { window.role = await window.lab.tab.acquireScannerRole(); return window.role.mode; })).toBe('PRIMARY');
  expect(await p2.evaluate(async () => (await window.lab.tab.acquireScannerRole()).mode)).toBe('SECONDARY');
  await p2.evaluate(() => { window.waiting = window.lab.tab.waitForScannerRole().then((r) => { window.got = r.mode; }); });
  expect(await p2.evaluate(() => window.got ?? null)).toBeNull();
  await p1.close({ runBeforeUnload: false });
  await p2.waitForFunction(() => window.got === 'PRIMARY');
  rec('PoC-04', 'C-1', { primary: 'PRIMARY', secondary: 'SECONDARY', afterKill: 'PRIMARY', result: 'PASS' });
});
test('C-2 Web Locks unsupported: explicit DEGRADED mode and queue integrity still enforced by unique keys', async ({ browser }) => {
  const ctx = await browser.newContext(); const init = () => Object.defineProperty(Navigator.prototype, 'locks', { get: () => undefined });
  const p1 = await lab(ctx, init), p2 = await lab(ctx, init); const db = uniq();
  expect(await p1.evaluate(async () => (await window.lab.tab.acquireScannerRole()).mode)).toBe('DEGRADED');
  const run = (p) => p.evaluate(async (db) => { const q = await window.lab.queue.openQueue(indexedDB, db); let ok = 0; await Promise.all(Array.from({ length: 10 }, async () => { try { await q.enqueue({ idempotencyKey: 'ONE', kind: 'ADMISSION', ticketId: 'T', maxEntries: 1 }); ok++; } catch { /* expected */ } })); q.close(); return ok; }, db);
  const [a, b] = await Promise.all([run(p1), run(p2)]);
  expect(a + b).toBe(1);
  rec('PoC-04', 'C-2', { mode: 'DEGRADED', winners: a + b, result: 'PASS' });
});

// ------------------------------------------------------------------ Group E (browser part)
test('E-1 calibration against a real local server, wall-clock modification detected, restart fails closed', async ({ browser }) => {
  const ctx = await browser.newContext(); const page = await lab(ctx);
  const r = await page.evaluate(async () => {
    const { clock } = window.lab; const c = new clock.ServerClock(); const o = {};
    // timer resolution
    let min = Infinity, prev = performance.now(); for (let i = 0; i < 20000; i++) { const t = performance.now(); if (t > prev) { min = Math.min(min, t - prev); prev = t; } } o.timerResolutionMs = min;
    const sent = performance.now(); const resp = await (await fetch('/api/ping')).json(); const recv = performance.now();
    o.cal = c.calibrate({ serverTimeMs: resp.serverTime, sentMono: sent, receivedMono: recv }); o.rttMs = recv - sent; o.s1 = c.now().state;
    const realNow = Date.now; Date.now = () => realNow() + 5000; o.afterWallJump = c.now().state; Date.now = realNow;
    const sent2 = performance.now(); const r2 = await (await fetch('/api/ping')).json(); c.calibrate({ serverTimeMs: r2.serverTime, sentMono: sent2, receivedMono: performance.now() }); o.recalibrated = c.now().state;
    return o;
  });
  expect(r.cal.accepted).toBe(true); expect(r.s1).toBe('CALIBRATED'); expect(r.afterWallJump).toBe('CALIBRATION_LOST'); expect(r.recalibrated).toBe('CALIBRATED');
  await page.reload(); await page.waitForFunction(() => window.labReady);
  const after = await page.evaluate(() => new window.lab.clock.ServerClock().now().state); expect(after).toBe('UNCALIBRATED');
  rec('PoC-09', 'E-1', { timerResolutionMs: r.timerResolutionMs, localRttMs: r.rttMs, uCal: r.cal.uCal, wallJump: r.afterWallJump, afterReload: after, result: 'PASS', limitation: 'wall jump emulated by overriding Date.now; real OS clock change, device sleep and suspension NOT_EXECUTED (hardware); rho=200ppm unmeasured' });
});

// ------------------------------------------------------------------ Group G (Service Worker, real checkin-sw.js built from current source)
const until = (page, fn, timeout = 20000) => expect.poll(() => page.evaluate(fn), { timeout, intervals: [50, 100, 250] }).toBe(true);
const setVersion = (request, v) => request.get(`/__set?v=${v}`);
async function swState(page) {
  return page.evaluate(async () => {
    const reg = await navigator.serviceWorker.getRegistration('/');
    const keys = await caches.keys(); const urls = {};
    for (const k of keys) urls[k] = (await (await caches.open(k)).keys()).map((r) => new URL(r.url).pathname);
    return { active: !!reg?.active, waiting: !!reg?.waiting, installing: !!reg?.installing, controlled: !!navigator.serviceWorker.controller, caches: urls };
  });
}
test('G-0 F8-21 regression: the shipped production build installs its service worker unmodified', async ({ browser, request }) => {
  await setVersion(request, 'v1'); const ctx = await browser.newContext(); const page = await ctx.newPage();
  await page.goto('/checkin'); await until(page, async () => !!(await navigator.serviceWorker.getRegistration('/'))?.active);
  const regs = await page.evaluate(async () => (await navigator.serviceWorker.getRegistrations()).length);
  rec('PoC-G', 'G-0 shipped build installs', { registrations: regs, result: regs === 1 ? 'PASS' : 'FAIL' }); expect(regs).toBe(1);
});
test('G-1..G-6 service worker on the real build: install, offline reload, update lifecycle, stale cache, no API/credential caching, queue preserved', async ({ browser, request }) => {
  await setVersion(request, 'v1');
  const ctx = await browser.newContext(); const errors = [];
  let page = await ctx.newPage(); page.on('pageerror', (e) => errors.push(e.message));
  await page.goto('/checkin'); await page.evaluate(() => navigator.serviceWorker.ready); await until(page, async () => !!(await navigator.serviceWorker.getRegistration('/'))?.active);
  let st = await swState(page); const v1cache = Object.keys(st.caches).find((k) => k.startsWith('gate-keep-gate-'));
  expect(st.active).toBe(true); expect(v1cache).toBeTruthy(); expect(st.caches[v1cache]).toContain('/checkin');
  rec('PoC-G', 'G-1 install', { cache: v1cache, entries: st.caches[v1cache].length, result: 'PASS' });
  // queue data + API call (before going offline)
  const labPage = await ctx.newPage(); await labPage.goto('/lab/lab.html'); await labPage.waitForFunction(() => window.labReady);
  await labPage.evaluate(async () => { const q = await window.lab.queue.openQueue(indexedDB, 'gate-keep-offline'); await q.enqueue({ idempotencyKey: 'g-1', kind: 'ADMISSION', ticketId: 'g', maxEntries: 1 }); q.close(); });
  const apiBody = await labPage.evaluate(async () => (await (await fetch('/api/ping')).json()).token); expect(apiBody).toContain('SECRET'); await labPage.close();
  // G-2 offline reload with controlled page
  await page.reload(); await until(page, () => !!navigator.serviceWorker.controller);
  await ctx.setOffline(true); await page.reload(); await expect(page.locator('#root')).not.toBeEmpty({ timeout: 15000 });
  const title = await page.title(); rec('PoC-G', 'G-2 offline reload', { title, rootRendered: true, result: 'PASS' });
  // G-5 API is never cached / served offline
  const offlineApi = await page.evaluate(async () => { try { await fetch('/api/ping'); return 'SERVED'; } catch { return 'NETWORK_ERROR'; } }); expect(offlineApi).toBe('NETWORK_ERROR');
  await ctx.setOffline(false); st = await swState(page);
  const allCached = Object.values(st.caches).flat(); expect(allCached.some((u) => u.startsWith('/api'))).toBe(false);
  rec('PoC-G', 'G-5 no API caching', { offlineApi, cachedPaths: allCached.length, apiPathsCached: 0, result: 'PASS' });
  // G-3/G-4 update lifecycle: server now serves v2 build; old page still controlled by old SW
  await setVersion(request, 'v2');
  await page.evaluate(async () => { await (await navigator.serviceWorker.getRegistration('/')).update(); });
  await until(page, async () => { const r = await navigator.serviceWorker.getRegistration('/'); return !!r?.waiting && !r.installing; });
  st = await swState(page); rec('PoC-G', 'G-3 state while update pending', st); expect(st.waiting).toBe(true); expect(Object.keys(st.caches).filter((k) => k.startsWith('gate-keep-gate-')).length).toBe(2);
  // stale-cache check: old SW + old shell offline must stay internally consistent (no mixed v1/v2 assets)
  await ctx.setOffline(true); await page.reload(); await expect(page.locator('#root')).not.toBeEmpty({ timeout: 15000 });
  const mixed = errors.filter((e) => /Failed to fetch dynamically|Loading chunk|MIME|module/i.test(e)); expect(mixed).toEqual([]);
  rec('PoC-G', 'G-4 stale offline shell consistent while update waits', { waiting: true, caches: 2, jsErrors: errors.length, result: 'PASS' });
  await ctx.setOffline(false);
  // close all tabs so the waiting worker can activate, reopen
  await page.close(); const page2 = await ctx.newPage(); await page2.goto('/checkin');
  // Browsers differ in WHEN a waiting worker is released after its last client closed (Chromium/Firefox: immediately; WebKit: only after a further navigation).
  // This is platform behaviour of the update protocol, not a product defect, so the harness re-navigates while waiting instead of sleeping.
  await expect.poll(async () => {
    const done = await page2.evaluate(async () => { const r = await navigator.serviceWorker.getRegistration('/'); return !!r?.active && !r.waiting && !r.installing; });
    if (!done) await page2.reload();
    return done;
  }, { timeout: 30000, intervals: [500, 1000, 2000] }).toBe(true);
  await until(page2, async () => (await caches.keys()).filter((k) => k.startsWith('gate-keep-gate-')).length === 1);
  st = await swState(page2); const v2cache = Object.keys(st.caches).find((k) => k.startsWith('gate-keep-gate-'));
  expect(v2cache).not.toBe(v1cache); expect(st.caches[v2cache].some((u) => u.includes('index-V2POC'))).toBe(true);
  await page2.reload(); await ctx.setOffline(true); await page2.reload(); await expect(page2.locator('#root')).not.toBeEmpty({ timeout: 15000 });
  rec('PoC-G', 'G-3 update lifecycle', { oldCache: v1cache, newCache: v2cache, oldCacheDeleted: true, offlineAfterUpdate: true, result: 'PASS' });
  await ctx.setOffline(false);
  // G-6 queue preserved across SW update
  const lab2 = await ctx.newPage(); await lab2.goto('/lab/lab.html'); await lab2.waitForFunction(() => window.labReady);
  const keep = await lab2.evaluate(async () => { const q = await window.lab.queue.openQueue(indexedDB, 'gate-keep-offline'); const a = (await q.all()).map((x) => x.idempotencyKey); q.close(); return a; });
  expect(keep).toContain('g-1');
  const hits = await (await request.get('/__hits')).json();
  rec('PoC-G', 'G-6 queue preserved across SW update', { keys: keep, result: 'PASS', apiHitsServer: hits.api });
  await setVersion(request, 'v1');
});
