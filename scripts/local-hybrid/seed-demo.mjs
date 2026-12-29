// Local Hybrid - demo accounts and events through the PUBLIC APIs of the local stack only (no SQL, no Dev target).
//   node seed-demo.mjs dry-run|accounts|events|validate        (environment: LH_WEB, SEED_ORGANIZER_PASSWORD, SEED_USER_PASSWORD, optional SEED_ADMIN_PASSWORD)
// SAFETY: refuses any web origin whose port is < 58000 (Dev is 5173/5174/8087/8091). Passwords come from the environment only and are never printed.
// Idempotent: accounts answer 409 on re-run; events and ticket types are looked up by their fixed names before being created.
// Journal-free on purpose (the v8/v9 dataset scripts write a journal into docs/qa, which would dirty the repository).
const WEB = (process.env.LH_WEB || 'http://localhost:58273').replace(/\/$/, '');
const mode = process.argv[2] || 'dry-run';
if (new URL(WEB).port < 58000) throw new Error(`refusing ${WEB}: local-hybrid only targets ports >= 58000`);
const ORG = { email: 'organizer.lh@example.test', name: 'LH Organizer', roles: ['ORGANIZER'], password: process.env.SEED_ORGANIZER_PASSWORD };
const USR = { email: 'user.lh@example.test', name: 'LH Buyer', roles: ['USER'], password: process.env.SEED_USER_PASSWORD };
const ADMIN_EMAIL = 'admin@ticketing.local';
const day = 864e5, iso = (ms) => new Date(Date.now() + ms).toISOString();
const EVENTS = [
  { name: 'LH Demo - Dem nhac Trinh Cong Son', venue: 'Nha hat Hoa Binh, TP.HCM', description: 'Su kien mau cho moi truong Local Hybrid: ve thuong, ve mien phi va ve gioi han de thu danh sach cho.', in: 30,
    types: [{ name: 'Ve Thuong', priceCents: 450000, quota: 100 }, { name: 'Ve Mien phi', priceCents: 0, quota: 50 }, { name: 'Ve VIP (gioi han)', priceCents: 900000, quota: 3 }] },
  { name: 'LH Demo - Hoi thao Chuyen doi so', venue: 'Ariyana, Da Nang', description: 'Hoi thao mot ngay (du lieu mau Local Hybrid).', in: 45,
    types: [{ name: 'Ve Tham du', priceCents: 300000, quota: 200 }] },
  { name: 'LH Demo - Le hoi Am thuc Hue', venue: 'Dai Noi, Hue', description: 'Le hoi am thuc ba ngay (du lieu mau Local Hybrid).', in: 60,
    types: [{ name: 'Ve Ngay', priceCents: 120000, quota: 500 }] },
];
if (mode === 'dry-run') { console.log(JSON.stringify({ web: WEB, accounts: [ADMIN_EMAIL, ORG.email, USR.email], events: EVENTS.map((e) => ({ name: e.name, types: e.types.map((t) => t.name) })), note: 'dry-run: nothing was sent' }, null, 2)); process.exit(0); }

const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
async function http(route, { method = 'GET', token, body } = {}) {
  for (let a = 0; a < 10; a++) {
    const headers = {}; if (token) headers.Authorization = `Bearer ${token}`; if (body !== undefined) headers['Content-Type'] = 'application/json';
    const r = await fetch(`${WEB}${route}`, { method, headers, ...(body !== undefined ? { body: JSON.stringify(body) } : {}), signal: AbortSignal.timeout(30000) });
    if (r.status === 429) { const ra = Number(r.headers.get('retry-after')); await sleep(Math.min(60000, (Number.isFinite(ra) && ra > 0 ? ra * 1000 : 3000 * (a + 1)) + 300)); continue; }
    const text = await r.text(); let json = null; try { json = JSON.parse(text); } catch { /* empty */ }
    return { status: r.status, json };
  }
  throw new Error('rate limited');
}
const must = (r, what) => { if (r.status >= 300) throw new Error(`${what} failed: HTTP ${r.status} ${JSON.stringify(r.json)?.slice(0, 240)}`); return r.json; };
const login = async (email, password) => { const r = await http('/api/user/login', { method: 'POST', body: { email, password } }); return r.status === 200 ? r.json.accessToken : null; };
for (const a of [ORG, USR]) if (!a.password) throw new Error('SEED_ORGANIZER_PASSWORD and SEED_USER_PASSWORD must be set (the script passes them from the ignored .env)');
async function adminToken() {
  // the dev-seed administrator (identity db/dev-seed V2/V3, public demo credential documented in .env.example) or SEED_ADMIN_PASSWORD
  for (const pw of [process.env.SEED_ADMIN_PASSWORD, 'Admin@12345'].filter(Boolean)) { const t = await login(ADMIN_EMAIL, pw); if (t) return t; }
  throw new Error('cannot log in as admin@ticketing.local');
}

if (mode === 'accounts') {
  const admin = await adminToken();
  for (const a of [ORG, USR]) {
    const reg = await http('/api/user/register', { method: 'POST', body: { email: a.email, password: a.password, fullName: a.name } });
    if (reg.status >= 400 && reg.status !== 409) throw new Error(`register ${a.email}: HTTP ${reg.status} ${JSON.stringify(reg.json)?.slice(0, 160)}`);
    const list = must(await http('/api/user/admin/users?size=100', { token: admin }), 'list users');
    const row = (list.content ?? list).find((u) => u.email === a.email); if (!row) throw new Error(`user ${a.email} not found after register`);
    must(await http(`/api/user/admin/users/${row.id ?? row.userId}/roles`, { method: 'PATCH', token: admin, body: { roles: a.roles } }), `roles ${a.email}`);
    console.log(`account ready: ${a.email} roles=${a.roles.join(',')}`);
  }
  console.log('NEXT: verify e-mail in the isolated identity DB (seed.ps1 does it), then run: events');
  process.exit(0);
}
if (mode === 'events') {
  const tok = await login(ORG.email, ORG.password); if (!tok) throw new Error('organizer cannot log in (is the e-mail verified? run seed.ps1 -Mode apply)');
  const mine = (await http('/api/manage/events', { token: tok })).json ?? [];
  for (const e of EVENTS) {
    let ev = (Array.isArray(mine) ? mine : mine.content ?? []).find((x) => x.name === e.name);
    if (!ev) ev = must(await http('/api/event', { method: 'POST', token: tok, body: { name: e.name, venue: e.venue, description: e.description, startsAt: iso(e.in * day), endsAt: iso((e.in + 1) * day), status: 'PUBLISHED' } }), `event ${e.name}`);
    const have = must(await http(`/api/event/${ev.eventId}/ticket-types`), 'types');
    for (const t of e.types) if (!have.find((x) => x.name === t.name))
      must(await http(`/api/event/${ev.eventId}/ticket-types`, { method: 'POST', token: tok, body: { name: t.name, priceCents: t.priceCents, quota: t.quota, validFrom: iso(-day), validUntil: iso((e.in + 1) * day), maxEntries: 1, bundleSize: 1 } }), `type ${t.name}`);
    console.log(`event ready: ${e.name} (${e.types.length} ticket types)`);
  }
  process.exit(0);
}
if (mode === 'validate') {
  const problems = [];
  const pub = (await http('/api/event')).json; const list = Array.isArray(pub) ? pub : pub?.content ?? [];
  for (const e of EVENTS) if (!list.find((x) => x.name === e.name)) problems.push(`event missing from the public catalog: ${e.name}`);
  for (const a of [ORG, USR]) if (!(await login(a.email, a.password))) problems.push(`cannot log in ${a.email}`);
  if (!(await adminToken().catch(() => null))) problems.push('admin login failed');
  console.log(JSON.stringify({ result: problems.length ? 'FAIL' : 'PASS', problems })); process.exit(problems.length ? 1 : 0);
}
throw new Error('mode must be dry-run | accounts | events | validate');
