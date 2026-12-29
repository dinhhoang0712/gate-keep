// Read-only study of the REAL audit API on the Dev stack. GET only (plus the login POST). Secrets are read at runtime and never printed or stored.
import fs from 'node:fs';
import path from 'node:path';
const BASE = process.env.AUDIT_BASE || 'http://localhost:5173';
const OUT = path.resolve(import.meta.dirname, '..', 'data');
const envText = fs.readFileSync('D:/Dev/project-secrets/dev-auth3.env', 'utf8');
const pw = (envText.match(/^SEED_ADMIN_PASSWORD=(.*)$/m) || [])[1]?.trim().replace(/^["']|["']$/g, '');
if (!pw) { console.log('NO_PASSWORD_KEY'); process.exit(1); }
const log = (...a) => console.log(...a);
const lr = await fetch(BASE + '/api/user/login', { method: 'POST', headers: { 'content-type': 'application/json' }, body: JSON.stringify({ email: 'admin@ticketing.local', password: pw }) });
log('login status', lr.status);
if (!lr.ok) { log('login body (truncated):', (await lr.text()).slice(0, 300).replace(pw, '***')); process.exit(2); }
const tok = (await lr.json()).accessToken;
const get = async (p) => { const r = await fetch(BASE + p, { headers: { authorization: 'Bearer ' + tok } }); const t = await r.text(); let j = null; try { j = JSON.parse(t); } catch {} return { status: r.status, json: j, text: t, headers: r.headers }; };
const maskEmail = (s) => s.replace(/([A-Za-z0-9._%+-])[A-Za-z0-9._%+-]*@([A-Za-z0-9-])[A-Za-z0-9.-]*(\.[A-Za-z]{2,})/g, '$1***@$2***$3');
const maskTree = (o) => { if (o == null) return o; if (typeof o === 'string') return maskEmail(o).replace(/eyJ[A-Za-z0-9_-]{10,}\.[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+/g, '[JWT]'); if (Array.isArray(o)) return o.map(maskTree); if (typeof o === 'object') return Object.fromEntries(Object.entries(o).map(([k, v]) => [k, /token|password|secret/i.test(k) ? '[REDACTED]' : maskTree(v)])); return o; };
const save = (name, obj) => fs.writeFileSync(path.join(OUT, name), JSON.stringify(maskTree(obj), null, 2));

const to = new Date(); const from = new Date(to.getTime() - 30 * 86400e3);
const q = (o) => new URLSearchParams(o).toString();
// 1) status + runs + failures + items
const st = await get('/api/admin/audit/reconciliation/status'); log('status', st.status); save('reconciliation-status.json', st.json ?? { status: st.status, body: st.text.slice(0, 400) });
const runs = await get('/api/admin/audit/reconciliation/runs?limit=50'); log('runs', runs.status); save('reconciliation-runs.json', runs.json ?? {});
const fails = await get('/api/admin/audit/ingestion-failures?limit=200'); log('failures', fails.status); save('ingestion-failures.json', fails.json ?? {});
const items = await get('/api/admin/audit/reconciliation/items?limit=200'); log('items', items.status); save('reconciliation-items.json', items.json ?? {});
// 2) all events in the last 30 days (paged, capped)
let all = [], cursor = null, pages = 0, asOf = null, firstErr = null;
do {
  const r = await get('/api/admin/audit/events?' + q({ from: from.toISOString(), to: to.toISOString(), limit: 200, ...(cursor ? { cursor } : {}) }));
  if (r.status !== 200) { firstErr = { status: r.status, body: r.text.slice(0, 300) }; break; }
  all.push(...r.json.items); cursor = r.json.nextCursor; asOf = r.json.asOf; pages++;
} while (cursor && pages < 60);
log('events fetched', all.length, 'pages', pages, 'err', JSON.stringify(firstErr));
if (firstErr) save('events-error.json', firstErr);
// 3) aggregates over everything fetched
const by = (f) => { const m = {}; for (const e of all) { const k = f(e); m[k] = (m[k] || 0) + 1; } return Object.fromEntries(Object.entries(m).sort((a, b) => b[1] - a[1])); };
const stats = {
  fetchedAt: to.toISOString(), window: { from: from.toISOString(), to: to.toISOString() }, total: all.length, capped: !!cursor,
  byDomain: by(e => e.domain), byAction: by(e => e.action), byOutcome: by(e => e.outcome), byActionOutcome: by(e => e.action + '|' + e.outcome),
  bySource: by(e => e.sourceService), byActorType: by(e => e.actor?.type), byReason: by(e => e.reasonCode ?? '(none)'), byResourceType: by(e => e.resource?.type),
  byOrigin: by(e => e.origin), byDay: by(e => e.occurredAt.slice(0, 10)), byHour: by(e => e.occurredAt.slice(0, 13)),
  distinctActors: new Set(all.map(e => e.actor?.id)).size, distinctCorrelations: new Set(all.map(e => e.correlationId)).size,
  nullCorrelation: all.filter(e => !e.correlationId).length, nullScope: all.filter(e => !e.scopeEventId).length,
  actorTypeWithNullId: all.filter(e => !e.actor?.id).length, oldest: all.at(-1)?.occurredAt, newest: all[0]?.occurredAt, asOf,
};
save('stats.json', stats);
// 4) sanitised sample: up to 3 per action|outcome + 150 newest
const seen = {}; const sample = []; for (const e of all) { const k = e.action + '|' + e.outcome; seen[k] = (seen[k] || 0) + 1; if (seen[k] <= 3) sample.push(e); }
const newest = all.slice(0, 150); const merged = [...new Map([...newest, ...sample].map(e => [e.eventId, e])).values()].sort((a, b) => b.occurredAt.localeCompare(a.occurredAt));
save('events-sample.json', { count: merged.length, items: merged });
// 5) details (SENSITIVE READ: each GET writes an AUDIT_SENSITIVE_READ self-event) for one per action|outcome, max 40
const details = []; const pick = []; const seen2 = new Set(); for (const e of all) { const k = e.action + '|' + e.outcome; if (!seen2.has(k)) { seen2.add(k); pick.push(e); } }
for (const e of pick.slice(0, 40)) { const d = await get('/api/admin/audit/events/' + e.eventId); if (d.status === 200) details.push(d.json); else log('detail', d.status, e.action); }
save('event-details-sample.json', { count: details.length, items: details });
// 6) correlation trace for the 3 correlations with most events (max 3 reads)
const cc = {}; for (const e of all) if (e.correlationId) cc[e.correlationId] = (cc[e.correlationId] || 0) + 1;
const top = Object.entries(cc).sort((a, b) => b[1] - a[1]).slice(0, 3); const traces = [];
for (const [cid] of top) { const t = await get('/api/admin/audit/correlations/' + encodeURIComponent(cid)); traces.push({ correlationId: cid, status: t.status, body: t.json }); }
save('correlation-samples.json', traces);
// 7) timelines
const someRes = all.find(e => e.resource?.id && e.resource.type === 'TICKET') || all.find(e => e.resource?.id);
if (someRes) { const t = await get(`/api/admin/audit/resources/${someRes.resource.type}/${encodeURIComponent(someRes.resource.id)}/timeline?limit=50`); log('resource timeline', t.status); save('resource-timeline-sample.json', t.json ?? {}); }
const someActor = all.find(e => e.actor?.id); if (someActor) { const t = await get(`/api/admin/audit/actors/${encodeURIComponent(someActor.actor.id)}/timeline?limit=50`); log('actor timeline', t.status); save('actor-timeline-sample.json', t.json ?? {}); }
// 8) probe export headers on a tiny window (GET, recorded as AUDIT_EXPORT_CREATED by the server)
const ex = await get('/api/admin/audit/export?' + q({ format: 'csv', from: new Date(to.getTime() - 3600e3).toISOString(), to: to.toISOString() }));
log('export', ex.status, 'rows', ex.headers.get('x-audit-export-count'));
save('export-probe.json', { status: ex.status, count: ex.headers.get('x-audit-export-count'), sha256: ex.headers.get('x-audit-export-sha256'), contentType: ex.headers.get('content-type'), firstLine: ex.text.split('\n')[0] });
log('done');
