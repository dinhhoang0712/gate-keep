#!/usr/bin/env node
// BATCH-14 load-test data, created only through public APIs, ONLY against the isolated perf stack (docker/perf).
//   node scripts/perf/seed.mjs base  <out.json>              buyers (200) and a browsable catalog (200 events)
//   node scripts/perf/seed.mjs offline <base.json> <offline.json>  S4: 10 gates with ACTIVE offline designation + 100 tickets each
//   node scripts/perf/seed.mjs round <out.json> <round.json> one measured run: 10 events x 100 tickets to reserve,
//                                                            10 x 100 issued tickets to scan, gate devices
// The output files hold device keys and QR payloads: keep them outside the repository.
import fs from 'node:fs';
import { randomUUID } from 'node:crypto';

const IDENTITY = process.env.IDENTITY_URL || 'http://localhost:18087';
const TICKETING = process.env.TICKETING_URL || 'http://localhost:18091';
for (const u of [IDENTITY, TICKETING]) if (/:(8087|8091|5173)\b/.test(u)) throw new Error(`refusing to seed the development stack: ${u}`);
// Public demo admin from db/dev-seed; the perf stack is the only place this script may run.
const ADMIN = { email: 'admin@ticketing.local', password: process.env.SEED_ADMIN_PASSWORD || 'Admin@12345' };
const BUYER_PASSWORD = 'Perf-buyer-password-1';
const BUYERS = Number(process.env.BUYERS || 200);

async function http(base, route, { method = 'GET', token, body } = {}) {
  const r = await fetch(base + route, {
    method,
    headers: { ...(token && { Authorization: `Bearer ${token}` }), ...(body !== undefined && { 'Content-Type': 'application/json' }) },
    body: body === undefined ? undefined : JSON.stringify(body),
    signal: AbortSignal.timeout(60000),
  });
  const text = await r.text();
  if (r.status >= 300) throw new Error(`${method} ${route}: HTTP ${r.status} ${text.slice(0, 200)}`);
  return text ? JSON.parse(text) : null;
}
const login = async (email, password) => (await http(IDENTITY, '/api/user/login', { method: 'POST', body: { email, password } })).accessToken;
async function pool(items, size, fn) {
  const out = new Array(items.length);
  let next = 0;
  await Promise.all(Array.from({ length: size }, async () => { while (next < items.length) { const i = next++; out[i] = await fn(items[i], i); } }));
  return out;
}
const range = (n) => Array.from({ length: n }, (_, i) => i);
const day = 86400000;
const iso = (offset) => new Date(Date.now() + offset).toISOString();

async function makeEvent(token, name, i) {
  const categories = ['MUSIC', 'SPORTS', 'SEMINAR', 'ARTS', 'COMMUNITY', 'OTHER'];
  return http(TICKETING, '/api/event', { method: 'POST', token, body: { name, venue: `Hall ${i % 20}`, description: 'Synthetic load-test event.', startsAt: iso((2 + (i % 60)) * day), endsAt: iso((3 + (i % 60)) * day), category: categories[i % 6] } });
}
const makeType = (token, eventId, name, priceCents, quota) => http(TICKETING, `/api/event/${eventId}/ticket-types`, { method: 'POST', token, body: { name, priceCents, quota, validFrom: iso(-3600000), validUntil: iso(90 * day) } });

const [mode, basePath, roundPath] = process.argv.slice(2);
const admin = await login(ADMIN.email, ADMIN.password);

if (mode === 'base') {
  const buyers = range(BUYERS).map((i) => ({ email: `b14-buyer-${i}@perf.invalid`, password: BUYER_PASSWORD }));
  // 409 = already registered by an earlier, interrupted run of this seed: keep going.
  await pool(buyers, 8, (b) => http(IDENTITY, '/api/user/register', { method: 'POST', body: { ...b, fullName: 'Perf Buyer' } }).catch((e) => { if (!/HTTP 409/.test(e.message)) throw e; }));
  const events = await pool(range(200), 8, async (i) => {
    const event = await makeEvent(admin, `Catalog event ${i}`, i);
    await makeType(admin, event.eventId, 'General', 5000000, 500);
    return event.eventId;
  });
  fs.writeFileSync(basePath, JSON.stringify({ buyers, events }));
  console.log(`base: ${buyers.length} buyers, ${events.length} events`);
} else if (mode === 'round') {
  const base = JSON.parse(fs.readFileSync(basePath, 'utf8'));
  const tag = randomUUID().slice(0, 8);
  const reserveTypes = [], gateEvents = [], devices = [], tickets = [];
  for (const i of range(10)) {
    const sale = await makeEvent(admin, `Sale ${tag}-${i}`, i);
    reserveTypes.push((await makeType(admin, sale.eventId, 'Hot', 5000000, Number(process.env.SALE_QUOTA || 100))).ticketTypeId);
  }
  const owners = base.buyers.slice(0, 100);
  for (const i of range(10)) {
    const gate = await makeEvent(admin, `Gate ${tag}-${i}`, i);
    const type = await makeType(admin, gate.eventId, 'Gate', 0, 100);
    await http(TICKETING, `/api/manage/events/${gate.eventId}/guests`, { method: 'POST', token: admin, body: { ticketTypeId: type.ticketTypeId, guests: owners.map((o) => ({ name: 'Perf Guest', email: o.email })) } });
    gateEvents.push(gate.eventId);
  }
  // Each owner now holds exactly one ticket per gate event of this round; only the owner can read the QR.
  const wanted = new Set(gateEvents);
  await pool(owners, 4, async (o) => {
    const token = await login(o.email, o.password);
    for (let page = 0; ; page++) {
      const mine = await http(TICKETING, `/api/my/tickets?page=${page}&size=200&sort=createdAt,desc`, { token });
      const rows = Array.isArray(mine) ? mine : mine.content;
      for (const t of rows) if (wanted.has(t.eventId) && t.qrPayload) tickets.push({ ticketId: t.ticketId, qr: t.qrPayload });
      if (Array.isArray(mine) || page + 1 >= mine.totalPages || rows.every((t) => !wanted.has(t.eventId))) break;
    }
  });
  for (const i of range(6)) devices.push(await http(TICKETING, '/api/checkin/devices', { method: 'POST', token: admin, body: { label: `perf-${tag}-${i}` } }));
  const revoked = devices.pop();
  await http(TICKETING, `/api/checkin/devices/${revoked.deviceId}/revoke`, { method: 'PATCH', token: admin });
  fs.writeFileSync(roundPath, JSON.stringify({ tag, reserveTypes, gateEvents, devices, revoked, tickets }));
  console.log(`round ${tag}: ${reserveTypes.length} sale types, ${tickets.length} scannable tickets, ${devices.length} devices + 1 revoked`);
  if (tickets.length !== 1000) process.exitCode = 1;
} else if (mode === 'offline') {
  // S4: 10 events, each with an ACTIVE offline designation on its own gate device and 100 issued tickets.
  const base = JSON.parse(fs.readFileSync(basePath, 'utf8'));
  const tag = randomUUID().slice(0, 8);
  const owners = base.buyers.slice(0, 100);
  const gates = [];
  for (const i of range(10)) {
    const gate = await makeEvent(admin, `Offline ${tag}-${i}`, i);
    const type = await makeType(admin, gate.eventId, 'Gate', 0, 100);
    await http(TICKETING, `/api/manage/events/${gate.eventId}/guests`, { method: 'POST', token: admin, body: { ticketTypeId: type.ticketTypeId, guests: owners.map((o) => ({ name: 'Perf Guest', email: o.email })) } });
    const device = await http(TICKETING, '/api/checkin/devices', { method: 'POST', token: admin, body: { label: `offline-${tag}-${i}`, eventId: gate.eventId } });
    const designation = await http(TICKETING, '/api/checkin/offline/designations', { method: 'POST', token: admin, body: { eventId: gate.eventId, deviceId: device.deviceId } });
    await http(TICKETING, `/api/checkin/offline/designations/${designation.designationId}/activate`, { method: 'POST', token: admin });
    gates.push({ eventId: gate.eventId, apiKey: device.apiKey, designationId: designation.designationId, epoch: designation.epoch, tickets: [] });
  }
  const byEvent = new Map(gates.map((g) => [g.eventId, g]));
  await pool(owners, 4, async (o) => {
    const token = await login(o.email, o.password);
    for (let page = 0; ; page++) {
      const mine = await http(TICKETING, `/api/my/tickets?page=${page}&size=200&sort=createdAt,desc`, { token });
      const rows = Array.isArray(mine) ? mine : mine.content;
      for (const t of rows) if (byEvent.has(t.eventId) && t.qrPayload) byEvent.get(t.eventId).tickets.push({ ticketId: t.ticketId, qr: t.qrPayload });
      if (Array.isArray(mine) || page + 1 >= mine.totalPages || rows.every((t) => !byEvent.has(t.eventId))) break;
    }
  });
  fs.writeFileSync(roundPath, JSON.stringify({ tag, gates }));
  console.log(`offline ${tag}: ${gates.length} gates, ${gates.reduce((n, g) => n + g.tickets.length, 0)} tickets`);
  if (gates.some((g) => g.tickets.length !== 100)) process.exitCode = 1;
} else {
  throw new Error('mode must be base | round | offline');
}
