import { test, expect } from '@playwright/test';
import { api, psqlDb, waitForMail, newQaAccount } from './helpers/batch02Live.mjs';

// Application-level PostgreSQL regression for BATCH-02 (real Identity + real PostgreSQL), run against the DISPOSABLE
// instance started by scripts/qa-isolated-identity.ps1 (port 8097, database identity_qa_iso, real default throttle of
// 5/route/IP with an 8s window). The main dev database and the 120 seeded accounts are never touched.
const ISO = process.env.ISO_IDENTITY_URL || 'http://localhost:8097';
const DB = 'identity_qa_iso';
test.skip(process.env.RUN_LIVE_TESTS !== '1' || process.env.RUN_ISOLATED_TESTS !== '1', 'needs RUN_LIVE_TESTS=1 RUN_ISOLATED_TESTS=1 and scripts/qa-isolated-identity.ps1 -Action up');
test.describe.configure({ mode: 'serial' });

const q = (sql) => psqlDb(DB, sql);
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const activeAdmins = () => Number(q(`SELECT count(DISTINCT u.id) FROM users u JOIN user_roles r ON r.user_id=u.id WHERE u.status='ACTIVE' AND r.role='ADMIN'`));
const auditCount = () => Number(q('SELECT count(*) FROM admin_user_audit'));
const activeRefresh = (id) => Number(q(`SELECT count(*) FROM refresh_tokens WHERE user_id='${id}' AND revoked_at IS NULL AND expires_at > now()`));

// Throttle (5/60s default, 8s here) is per route per IP: keep register traffic well under it and pace it.
async function register(label) {
  const a = newQaAccount(label);
  for (let attempt = 0; attempt < 4; attempt++) {
    const r = await api('POST', `${ISO}/api/user/register`, { body: { email: a.email, password: a.password, fullName: a.fullName } });
    if (r.status === 201) { a.id = r.data.id; return a; }
    if (r.status !== 429) throw new Error(`register failed ${r.status}`);
    await sleep(Number(r.headers.get('retry-after') || 8) * 1000 + 300);
  }
  throw new Error('register throttled');
}
const login = async (a) => { const r = await api('POST', `${ISO}/api/user/login`, { body: { email: a.email, password: a.password } }); expect(r.status).toBe(200); return r.data; };
async function makeAdmin(label) {   // bootstrap through SQL only inside the disposable DB (no seeded admin exists there)
  const a = await register(label);
  q(`INSERT INTO user_roles(user_id, role) VALUES ('${a.id}','ADMIN') ON CONFLICT DO NOTHING; UPDATE users SET email_verified=true WHERE id='${a.id}'`);
  return a;
}

test.beforeAll(async () => {
  const h = await fetch(`${ISO}/actuator/health`).catch(() => null);
  if (!h?.ok) throw new Error('isolated identity is not running: scripts/qa-isolated-identity.ps1 -Action up');
  // Re-runnable: park admins left behind by an earlier run (disposable database only).
  q(`UPDATE users SET status='LOCKED' WHERE id IN (SELECT user_id FROM user_roles WHERE role='ADMIN')`);
});

test('last ACTIVE ADMIN: lock/demote rejected with 409, state and audit unchanged; allowed once a second ADMIN exists', async () => {
  const a = await makeAdmin('adm-a');
  const ta = (await login(a)).accessToken;
  expect(activeAdmins()).toBe(1);
  const before = auditCount();
  expect((await api('PATCH', `${ISO}/api/user/admin/users/${a.id}/status`, { token: ta, body: { status: 'LOCKED' } })).status).toBe(409);
  expect((await api('PATCH', `${ISO}/api/user/admin/users/${a.id}/roles`, { token: ta, body: { roles: ['USER'] } })).status).toBe(409);
  expect(q(`SELECT status FROM users WHERE id='${a.id}'`)).toBe('ACTIVE');
  expect(Number(q(`SELECT count(*) FROM user_roles WHERE user_id='${a.id}' AND role='ADMIN'`))).toBe(1);
  expect(auditCount()).toBe(before);                                   // rejected mutations leave no audit row
  expect(activeRefresh(a.id)).toBeGreaterThan(0);                      // and did not revoke sessions

  const b = await makeAdmin('adm-b');
  expect(activeAdmins()).toBe(2);
  const lock = await api('PATCH', `${ISO}/api/user/admin/users/${b.id}/status`, { token: ta, body: { status: 'LOCKED' } });
  expect(lock.status).toBe(200);
  expect(auditCount()).toBe(before + 1);
  expect(q(`SELECT actor_email||'|'||action||'|'||before_status||'>'||after_status FROM admin_user_audit ORDER BY id DESC LIMIT 1`)).toBe(`${a.email.toLowerCase()}|STATUS|ACTIVE>LOCKED`);
  expect(activeAdmins()).toBe(1);
  expect((await api('PATCH', `${ISO}/api/user/admin/users/${a.id}/roles`, { token: ta, body: { roles: ['USER'] } })).status).toBe(409);
  expect((await api('PATCH', `${ISO}/api/user/admin/users/${b.id}/status`, { token: ta, body: { status: 'ACTIVE' } })).status).toBe(200);
});

test('concurrent mutual lock of the only two ADMINs never leaves zero ACTIVE ADMINs (advisory lock)', async () => {
  q(`DELETE FROM refresh_tokens; UPDATE users SET status='LOCKED' WHERE id IN (SELECT user_id FROM user_roles WHERE role='ADMIN')`);
  const a = await makeAdmin('race-a'); const b = await makeAdmin('race-b');
  q(`UPDATE users SET status='ACTIVE' WHERE id IN ('${a.id}','${b.id}')`);
  expect(activeAdmins()).toBe(2);
  const ta = (await login(a)).accessToken, tb = (await login(b)).accessToken;
  const [r1, r2] = await Promise.all([
    api('PATCH', `${ISO}/api/user/admin/users/${b.id}/status`, { token: ta, body: { status: 'LOCKED' } }),
    api('PATCH', `${ISO}/api/user/admin/users/${a.id}/status`, { token: tb, body: { status: 'LOCKED' } }),
  ]);
  const codes = [r1.status, r2.status].sort();
  expect(activeAdmins()).toBe(1);
  expect(codes[0]).toBe(200);                              // exactly one wins ...
  expect([403, 409]).toContain(codes[1]);                  // ... the other is refused (409 last-admin, or 403 once locked)
});

test('lock revokes every refresh token; role change and ACTIVE restore are audited with before/after sets', async () => {
  const adm = await makeAdmin('adm-c'); const ta = (await login(adm)).accessToken;
  const u = await register('victim');
  await login(u); const second = await login(u);
  expect(activeRefresh(u.id)).toBe(2);
  const n = auditCount();
  expect((await api('PATCH', `${ISO}/api/user/admin/users/${u.id}/roles`, { token: ta, body: { roles: ['USER', 'ORGANIZER'] } })).status).toBe(200);
  expect(q(`SELECT before_role_set||'>'||after_role_set FROM admin_user_audit ORDER BY id DESC LIMIT 1`)).toMatch(/USER.*>.*ORGANIZER/);
  expect(activeRefresh(u.id)).toBe(2);                     // role change alone does not revoke sessions
  expect((await api('PATCH', `${ISO}/api/user/admin/users/${u.id}/status`, { token: ta, body: { status: 'LOCKED' } })).status).toBe(200);
  expect(activeRefresh(u.id)).toBe(0);
  expect((await api('POST', `${ISO}/api/user/refresh`, { body: { refreshToken: second.refreshToken } })).status).toBe(401);
  expect((await api('POST', `${ISO}/api/user/login`, { body: { email: u.email, password: u.password } })).status).toBe(423);
  expect(auditCount()).toBe(n + 2);
  expect((await api('PATCH', `${ISO}/api/user/admin/users/${u.id}/status`, { token: ta, body: { status: 'ACTIVE' } })).status).toBe(200);
  expect((await api('POST', `${ISO}/api/user/login`, { body: { email: u.email, password: u.password } })).status).toBe(200);
  expect((await api('PATCH', `${ISO}/api/user/admin/users/${u.id}/status`, { token: ta, body: { status: 'NOPE' } })).status).toBe(400);
  expect(auditCount()).toBe(n + 3);                        // invalid request: no audit
  expect((await api('PATCH', `${ISO}/api/user/admin/users/00000000-0000-0000-0000-000000000000/status`, { token: ta, body: { status: 'LOCKED' } })).status).toBe(404);
  expect(auditCount()).toBe(n + 3);
});

test('refresh token used concurrently: exactly one rotation succeeds, one new token exists, replays get 401', async () => {
  const u = await register('refresh'); const s = await login(u);
  const rs = await Promise.all(Array.from({ length: 6 }, () => api('POST', `${ISO}/api/user/refresh`, { body: { refreshToken: s.refreshToken } })));
  expect(rs.filter((r) => r.status === 200)).toHaveLength(1);
  expect(rs.filter((r) => r.status === 401)).toHaveLength(5);
  expect(activeRefresh(u.id)).toBe(1);
  expect(Number(q(`SELECT count(*) FROM refresh_tokens WHERE user_id='${u.id}'`))).toBe(2);   // original (revoked) + rotated
});

test('reset and verification tokens are single-use under concurrency; reset revokes prior sessions', async () => {
  const u = await register('tokens');
  const since = Date.now() - 1000;
  const vmail = await waitForMail(u.email, 'Verify your email', since);
  const v = await Promise.all(Array.from({ length: 4 }, () => api('POST', `${ISO}/api/user/email/verify`, { body: { token: vmail.token } })));
  expect(v.filter((r) => r.status < 300)).toHaveLength(1);
  expect(v.filter((r) => r.status === 400)).toHaveLength(3);
  expect(q(`SELECT email_verified FROM users WHERE id='${u.id}'`)).toBe('t');

  const old = await login(u);
  const s2 = Date.now();
  expect((await api('POST', `${ISO}/api/user/password/forgot`, { body: { email: u.email } })).status).toBeLessThan(300);
  const rmail = await waitForMail(u.email, 'password', s2);
  const newPw = 'Reset!Pw-9xQ2';
  const r = await Promise.all(Array.from({ length: 4 }, () => api('POST', `${ISO}/api/user/password/reset`, { body: { token: rmail.token, newPassword: newPw } })));
  expect(r.filter((x) => x.status < 300)).toHaveLength(1);
  expect(r.filter((x) => x.status === 400)).toHaveLength(3);
  expect(activeRefresh(u.id)).toBe(0);
  expect((await api('POST', `${ISO}/api/user/refresh`, { body: { refreshToken: old.refreshToken } })).status).toBe(401);
  expect((await api('POST', `${ISO}/api/user/login`, { body: { email: u.email, password: u.password } })).status).toBe(401);
  expect((await api('POST', `${ISO}/api/user/login`, { body: { email: u.email, password: newPw } })).status).toBe(200);
});

test('FINAL-02: audit persistence failure rolls the whole admin mutation back (role and status paths); recovers once the fault is removed', async () => {
  // Controlled fault injection INSIDE the disposable database only: a trigger that rejects audit inserts. No production hook.
  const adm = await makeAdmin('adm-fault'); const ta = (await login(adm)).accessToken;
  const v = await register('fault-victim'); await login(v); await login(v);
  expect(activeRefresh(v.id)).toBe(2);
  const snapshot = () => q(`SELECT u.status||'|'||u.updated_at::text||'|'||coalesce((SELECT string_agg(role,',' ORDER BY role) FROM user_roles WHERE user_id=u.id),'')||'|'||(SELECT count(*) FROM refresh_tokens WHERE user_id=u.id AND revoked_at IS NULL) FROM users u WHERE u.id='${v.id}'`);
  const auditBefore = auditCount(); const before = snapshot();
  q(`CREATE OR REPLACE FUNCTION qa_reject_audit() RETURNS trigger AS $$ BEGIN RAISE EXCEPTION 'qa injected audit failure'; END $$ LANGUAGE plpgsql`);
  q(`CREATE TRIGGER qa_reject_audit_trg BEFORE INSERT ON admin_user_audit FOR EACH ROW EXECUTE FUNCTION qa_reject_audit()`);
  try {
    const roles = await api('PATCH', `${ISO}/api/user/admin/users/${v.id}/roles`, { token: ta, body: { roles: ['USER', 'ORGANIZER'] } });
    expect(roles.status).toBe(500);                                   // transaction failure surfaced, not reported as success
    const lock = await api('PATCH', `${ISO}/api/user/admin/users/${v.id}/status`, { token: ta, body: { status: 'LOCKED' } });
    expect(lock.status).toBe(500);
    expect(snapshot()).toBe(before);                                  // role set, status, updated_at and ACTIVE sessions: nothing partial (separate connection)
    expect(auditCount()).toBe(auditBefore);                           // no admin audit row persisted
    expect((await api('POST', `${ISO}/api/user/login`, { body: { email: v.email, password: v.password } })).status).toBe(200);   // account still ACTIVE
  } finally {
    q('DROP TRIGGER IF EXISTS qa_reject_audit_trg ON admin_user_audit; DROP FUNCTION IF EXISTS qa_reject_audit()');
  }
  expect(Number(q(`SELECT count(*) FROM pg_trigger WHERE tgname='qa_reject_audit_trg'`))).toBe(0);   // fault injection removed
  const n = auditCount();
  expect((await api('PATCH', `${ISO}/api/user/admin/users/${v.id}/roles`, { token: ta, body: { roles: ['USER', 'ORGANIZER'] } })).status).toBe(200);
  expect(auditCount()).toBe(n + 1);                                   // the very same mutation now succeeds and is audited
  expect((await api('PATCH', `${ISO}/api/user/admin/users/${v.id}/status`, { token: ta, body: { status: 'LOCKED' } })).status).toBe(200);
  expect(activeRefresh(v.id)).toBe(0);
  expect(auditCount()).toBe(n + 2);
});

test('FINAL-03: concurrent wrong passwords lock a normal account exactly once (no lost count, no 5xx) and persist one ACCOUNT_LOCKOUT security event', async () => {
  const u = await register('burst');
  const rs = await Promise.all(Array.from({ length: 10 }, () => api('POST', `${ISO}/api/user/login`, { body: { email: u.email, password: 'Wrong!Password-2' } })));
  const codes = rs.map((r) => r.status);
  expect(codes.every((c) => c === 401 || c === 423)).toBe(true);        // never a 5xx / lost update
  expect(codes.filter((c) => c === 401).length).toBeLessThanOrEqual(4);  // the 5th serialized failure already locks
  expect(q(`SELECT status FROM users WHERE id='${u.id}'`)).toBe('LOCKED');
  expect(Number(q(`SELECT count(*) FROM security_event WHERE event_type='ACCOUNT_LOCKOUT' AND subject_email='${u.email.toLowerCase()}'`))).toBe(1);
  expect((await api('POST', `${ISO}/api/user/login`, { body: { email: u.email, password: u.password } })).status).toBe(423);   // right password no longer works
  expect(activeRefresh(u.id)).toBe(0);
});

test('FINAL-03: token-consuming transactions roll back atomically (verification and reset), token stays usable after the fault is removed', async () => {
  const u = await register('txn'); const since = Date.now() - 1000;
  const vmail = await waitForMail(u.email, 'Verify your email', since);
  const tokenState = (type) => q(`SELECT count(*)||':'||count(used_at) FROM user_tokens WHERE user_id='${u.id}' AND type='${type}'`);
  const verifyType = q(`SELECT type FROM user_tokens WHERE user_id='${u.id}' ORDER BY created_at LIMIT 1`);
  const usedBefore = tokenState(verifyType);
  q(`CREATE OR REPLACE FUNCTION qa_reject_users() RETURNS trigger AS $$ BEGIN RAISE EXCEPTION 'qa injected users failure'; END $$ LANGUAGE plpgsql`);
  q(`CREATE TRIGGER qa_reject_verify BEFORE UPDATE ON users FOR EACH ROW WHEN (NEW.email_verified IS DISTINCT FROM OLD.email_verified) EXECUTE FUNCTION qa_reject_users()`);
  try {
    expect((await api('POST', `${ISO}/api/user/email/verify`, { body: { token: vmail.token } })).status).toBe(500);
    expect(q(`SELECT email_verified FROM users WHERE id='${u.id}'`)).toBe('f');
    expect(tokenState(verifyType)).toBe(usedBefore);                    // token NOT consumed by the failed transaction
  } finally { q('DROP TRIGGER IF EXISTS qa_reject_verify ON users'); }
  expect((await api('POST', `${ISO}/api/user/email/verify`, { body: { token: vmail.token } })).status).toBeLessThan(300);   // same token works now
  expect(q(`SELECT email_verified FROM users WHERE id='${u.id}'`)).toBe('t');

  const session = await login(u); const s2 = Date.now();
  expect((await api('POST', `${ISO}/api/user/password/forgot`, { body: { email: u.email } })).status).toBeLessThan(300);
  const rmail = await waitForMail(u.email, 'password', s2);
  const hashBefore = q(`SELECT md5(password_hash) FROM users WHERE id='${u.id}'`);
  const usedTokensBefore = q(`SELECT count(used_at) FROM user_tokens WHERE user_id='${u.id}'`);
  q(`CREATE TRIGGER qa_reject_reset BEFORE UPDATE ON users FOR EACH ROW WHEN (NEW.password_hash IS DISTINCT FROM OLD.password_hash) EXECUTE FUNCTION qa_reject_users()`);
  try {
    expect((await api('POST', `${ISO}/api/user/password/reset`, { body: { token: rmail.token, newPassword: 'Txn!Reset-77aB' } })).status).toBe(500);
    expect(q(`SELECT md5(password_hash) FROM users WHERE id='${u.id}'`)).toBe(hashBefore);                 // password unchanged
    expect(q(`SELECT count(used_at) FROM user_tokens WHERE user_id='${u.id}'`)).toBe(usedTokensBefore);    // reset token not consumed
    expect(activeRefresh(u.id)).toBeGreaterThan(0);                                                          // sessions not revoked
    expect((await api('POST', `${ISO}/api/user/refresh`, { body: { refreshToken: session.refreshToken } })).status).toBe(200);
  } finally { q('DROP TRIGGER IF EXISTS qa_reject_reset ON users; DROP FUNCTION IF EXISTS qa_reject_users()'); }
  expect((await api('POST', `${ISO}/api/user/password/reset`, { body: { token: rmail.token, newPassword: 'Txn!Reset-77aB' } })).status).toBeLessThan(300);
  expect((await api('POST', `${ISO}/api/user/login`, { body: { email: u.email, password: 'Txn!Reset-77aB' } })).status).toBe(200);
  expect(Number(q(`SELECT count(*) FROM pg_trigger WHERE tgname LIKE 'qa_reject%'`))).toBe(0);
});

test('AC-IDN-02-06/07: final ACTIVE ADMIN is throttled (429 + fixed Retry-After), never locked, sessions kept, expiry not extended; recovers after expiry', async () => {
  q(`UPDATE users SET status='LOCKED' WHERE id IN (SELECT user_id FROM user_roles WHERE role='ADMIN')`);
  const a = await makeAdmin('final-admin');
  expect(activeAdmins()).toBe(1);
  const session = await login(a);
  const wrong = () => api('POST', `${ISO}/api/user/login`, { body: { email: a.email, password: 'Wrong!Password-1' } });
  for (let i = 0; i < 4; i++) expect((await wrong()).status).toBe(401);
  const fifth = await wrong();
  expect(fifth.status).toBe(429);
  const retry1 = Number(fifth.headers.get('retry-after'));
  expect(retry1).toBeGreaterThan(0); expect(retry1).toBeLessThanOrEqual(900);
  expect(q(`SELECT status FROM users WHERE id='${a.id}'`)).toBe('ACTIVE');
  const until1 = q(`SELECT password_throttle_until FROM users WHERE id='${a.id}'`);
  expect(until1).not.toBe('');
  expect(activeRefresh(a.id)).toBeGreaterThan(0);                                    // existing sessions not revoked
  expect(Number(q(`SELECT count(*) FROM security_event WHERE event_type='FINAL_ADMIN_PASSWORD_THROTTLE' AND subject_email='${a.email.toLowerCase()}'`))).toBe(1);
  const during = await api('POST', `${ISO}/api/user/login`, { body: { email: a.email, password: a.password } });   // even the right password
  expect(during.status).toBe(429);
  expect(Number(during.headers.get('retry-after'))).toBeLessThanOrEqual(retry1);
  expect(q(`SELECT password_throttle_until FROM users WHERE id='${a.id}'`)).toBe(until1);   // expiry not extended
  expect(q(`SELECT status FROM users WHERE id='${a.id}'`)).toBe('ACTIVE');
  expect((await api('POST', `${ISO}/api/user/refresh`, { body: { refreshToken: session.refreshToken } })).status).toBe(200);   // existing session still usable
  q(`UPDATE users SET password_throttle_until = now() - interval '1 second' WHERE id='${a.id}'`);   // disposable DB only: simulate expiry
  expect((await api('POST', `${ISO}/api/user/login`, { body: { email: a.email, password: a.password } })).status).toBe(200);
});

test('IP throttle on register/forgot/resend: 6th request in the window gets 429, other routes unaffected, service recovers after the window', async () => {
  await sleep(9000);                                                // let earlier registers leave the 8s window
  const email = `qa-throttle-${Date.now().toString(36)}@qa.local`;
  const codes = [];
  for (let i = 0; i < 6; i++) codes.push((await api('POST', `${ISO}/api/user/password/forgot`, { body: { email } })));
  expect(codes.slice(0, 5).every((r) => r.status < 300)).toBe(true);
  expect(codes[5].status).toBe(429);
  const resend = await api('POST', `${ISO}/api/user/email/verify/resend`, { body: {} });
  expect(resend.status).not.toBe(429);                              // per-route bucket (401 here: anonymous)
  await sleep(8500);                                                // window is 8s in the isolated instance
  expect((await api('POST', `${ISO}/api/user/password/forgot`, { body: { email } })).status).toBeLessThan(300);   // recovered
});

const parkAdmins = () => q(`UPDATE users SET status='LOCKED' WHERE id IN (SELECT user_id FROM user_roles WHERE role='ADMIN')`);
const wrongLogin = (a) => api('POST', `${ISO}/api/user/login`, { body: { email: a.email, password: 'Wrong!Password-3' } });

test('TC-IDN-02-05: an ordinary ADMIN (another ACTIVE ADMIN remains) is LOCKED on the fifth wrong password, with a security event', async () => {
  parkAdmins();
  const a = await makeAdmin('ord-a'); await makeAdmin('ord-b');
  expect(activeAdmins()).toBe(2);
  const codes = []; for (let i = 0; i < 5; i++) codes.push((await wrongLogin(a)).status);
  expect(codes).toEqual([401, 401, 401, 401, 423]);
  expect(q(`SELECT status FROM users WHERE id='${a.id}'`)).toBe('LOCKED');
  expect(activeAdmins()).toBe(1);
  expect(Number(q(`SELECT count(*) FROM security_event WHERE event_type='ACCOUNT_LOCKOUT' AND subject_email='${a.email.toLowerCase()}'`))).toBe(1);
  expect(q(`SELECT coalesce(detail,'') FROM security_event WHERE subject_email='${a.email.toLowerCase()}' ORDER BY id DESC LIMIT 1`)).not.toContain('Wrong!Password');   // no credential data (the generic policy text may mention the word)
});

test('TC-IDN-02-08/09: throttle expiry restarts a zero failure window; a password reset clears throttle and failures and revokes sessions', async () => {
  parkAdmins();
  const a = await makeAdmin('window'); const first = await login(a);
  for (let i = 0; i < 4; i++) expect((await wrongLogin(a)).status).toBe(401);
  expect((await wrongLogin(a)).status).toBe(429);
  q(`UPDATE users SET password_throttle_until = now() - interval '1 second' WHERE id='${a.id}'`);      // known server time reached (disposable DB)
  expect((await wrongLogin(a)).status).toBe(401);                                                       // evaluated after clearing: counts as failure #1
  expect(q(`SELECT failed_login_attempts||':'||coalesce(password_throttle_until::text,'null') FROM users WHERE id='${a.id}'`)).toBe('1:null');
  for (let i = 0; i < 3; i++) expect((await wrongLogin(a)).status).toBe(401);
  expect((await wrongLogin(a)).status).toBe(429);                                                       // normal five-attempt threshold again
  expect(q(`SELECT password_throttle_until IS NOT NULL FROM users WHERE id='${a.id}'`)).toBe('t');
  const since = Date.now(); await sleep(9000);                                                          // keep the forgot route inside its own window
  expect((await api('POST', `${ISO}/api/user/password/forgot`, { body: { email: a.email } })).status).toBeLessThan(300);
  const mail = await waitForMail(a.email, 'password', since);
  const pw = 'Window!Reset-31xZ';
  expect((await api('POST', `${ISO}/api/user/password/reset`, { body: { token: mail.token, newPassword: pw } })).status).toBeLessThan(300);
  expect(q(`SELECT failed_login_attempts||':'||coalesce(password_throttle_until::text,'null') FROM users WHERE id='${a.id}'`)).toBe('0:null');
  expect(activeRefresh(a.id)).toBe(0);
  expect((await api('POST', `${ISO}/api/user/refresh`, { body: { refreshToken: first.refreshToken } })).status).toBe(401);
  expect((await api('POST', `${ISO}/api/user/login`, { body: { email: a.email, password: pw } })).status).toBe(200);
});

test('TC-IDN-02-10 / 11-05 / 12-05: automatic lockout and admin mutations race behind one guard; at least one ACTIVE ADMIN always remains and failed mutations leave no audit', async () => {
  for (let round = 0; round < 3; round++) {
    parkAdmins();
    const a = await makeAdmin(`race2-a${round}`); const b = await makeAdmin(`race2-b${round}`);
    const ta = (await login(a)).accessToken, tb = (await login(b)).accessToken;
    const auditBefore = auditCount();
    const rs = await Promise.all([
      api('PATCH', `${ISO}/api/user/admin/users/${b.id}/roles`, { token: ta, body: { roles: ['USER'] } }),          // role removal
      api('PATCH', `${ISO}/api/user/admin/users/${a.id}/status`, { token: tb, body: { status: 'LOCKED' } }),        // status change
      ...Array.from({ length: 5 }, () => wrongLogin(a)),                                                             // automatic lockout of A
    ]);
    const codes = rs.map((r) => r.status);
    expect(codes.some((c) => c >= 500), `5xx in ${JSON.stringify(codes)}`).toBe(false);
    expect(activeAdmins()).toBeGreaterThanOrEqual(1);
    const succeeded = [rs[0], rs[1]].filter((r) => r.status === 200).length;
    expect(auditCount() - auditBefore).toBe(succeeded);                      // every rejected reduction rolled back its audit row
    expect([rs[0].status, rs[1].status].every((c) => [200, 403, 409].includes(c))).toBe(true);
  }
});

test('TC-IDN-LOCKOUT-02: a correct login racing wrong passwords never errors and leaves counters consistent with the lock state', async () => {
  const u = await register('mix');
  for (let i = 0; i < 3; i++) expect((await wrongLogin(u)).status).toBe(401);
  const rs = await Promise.all([api('POST', `${ISO}/api/user/login`, { body: { email: u.email, password: u.password } }), wrongLogin(u), wrongLogin(u), wrongLogin(u)]);
  const codes = rs.map((r) => r.status);
  expect(codes.every((c) => [200, 401, 423].includes(c))).toBe(true);
  const state = q(`SELECT status||':'||failed_login_attempts FROM users WHERE id='${u.id}'`).split(':');
  const events = Number(q(`SELECT count(*) FROM security_event WHERE event_type='ACCOUNT_LOCKOUT' AND subject_email='${u.email.toLowerCase()}'`));
  if (state[0] === 'LOCKED') expect(events).toBe(1); else { expect(events).toBe(0); expect(Number(state[1])).toBeLessThan(5); }
});

test('TC-IDN-TOKEN-01: failure while issuing the rotated refresh token rolls the consumption back (old token still usable)', async () => {
  const u = await register('rtfault'); const s = await login(u);
  q(`CREATE OR REPLACE FUNCTION qa_reject_rt() RETURNS trigger AS $$ BEGIN RAISE EXCEPTION 'qa injected refresh insert failure'; END $$ LANGUAGE plpgsql`);
  q(`CREATE TRIGGER qa_reject_rt_trg BEFORE INSERT ON refresh_tokens FOR EACH ROW EXECUTE FUNCTION qa_reject_rt()`);
  try {
    expect((await api('POST', `${ISO}/api/user/refresh`, { body: { refreshToken: s.refreshToken } })).status).toBe(500);
    expect(activeRefresh(u.id)).toBe(1);                                                  // original token NOT consumed
    expect(Number(q(`SELECT count(*) FROM refresh_tokens WHERE user_id='${u.id}'`))).toBe(1);
  } finally { q('DROP TRIGGER IF EXISTS qa_reject_rt_trg ON refresh_tokens; DROP FUNCTION IF EXISTS qa_reject_rt()'); }
  const ok = await api('POST', `${ISO}/api/user/refresh`, { body: { refreshToken: s.refreshToken } });
  expect(ok.status).toBe(200);
  expect(activeRefresh(u.id)).toBe(1);
});

test('TC-IDN-06-03: sixth verification resend in the window is 429 and creates no new verification token', async () => {
  await sleep(9000);
  const u = await register('resend'); const s = await login(u);
  const tokens = () => Number(q(`SELECT count(*) FROM user_tokens WHERE user_id='${u.id}'`));
  const codes = [];
  for (let i = 0; i < 5; i++) codes.push((await api('POST', `${ISO}/api/user/email/verify/resend`, { token: s.accessToken, body: {} })).status);
  expect(codes.every((c) => c < 300)).toBe(true);
  const before = tokens();
  expect((await api('POST', `${ISO}/api/user/email/verify/resend`, { token: s.accessToken, body: {} })).status).toBe(429);
  expect(tokens()).toBe(before);
});
