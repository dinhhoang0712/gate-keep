import { test, expect } from '@playwright/test';
import { execFileSync } from 'node:child_process';
import { IDENTITY, api, apiLogin, psql, waitForMail, newQaAccount, cleanupQaAccounts, roster, seedPassword, credentialGroup } from './helpers/batch02Live.mjs';

// Dependency regression (Bouncy Castle upgrade): Argon2id (existing + new hashes), legacy BCrypt, reset-driven migration, boundaries.
test.skip(process.env.RUN_LIVE_TESTS !== '1', 'live test: set RUN_LIVE_TESTS=1 with the local runtime running');
const created = [];
test.afterAll(() => cleanupQaAccounts(created));

const register = async (a) => { created.push(a.email); const r = await api('POST', `${IDENTITY}/api/user/register`, { body: { email: a.email, password: a.password, fullName: a.fullName } }); return r; };

test('existing Argon2id hashes of the Standard Dataset still verify (every ACTIVE credential group, 15 accounts)', async () => {
  const active = roster().filter((a) => a.status === 'ACTIVE');
  const seen = new Set(), sample = [];
  for (const a of active) { const k = a.roleSet + a.emailVerified; if (!seen.has(k)) { seen.add(k); sample.push(a); } }
  for (const a of active) { if (sample.length >= 15) break; if (!sample.includes(a)) sample.push(a); }
  for (const a of sample) {
    const r = await apiLogin(a.email, seedPassword(credentialGroup(a.roles)));
    expect(r.status, `${a.roleSet}`).toBe(200);
    expect(psql('identity', `SELECT password_hash LIKE '{argon2}%' FROM users WHERE email='${a.email}'`)).toBe('t');
    expect((await apiLogin(a.email, 'Wrong-' + Date.now())).status).toBe(401);
  }
});

test('new hashes are Argon2id; 8 and 128 code points accepted, 7 and 129 rejected; Unicode password round-trips', async () => {
  const a = newQaAccount('bc'); a.password = 'Pw1!' + 'é'.repeat(4);                 // 8 code points
  expect((await register(a)).status).toBe(201);
  expect(psql('identity', `SELECT password_hash LIKE '{argon2}%' FROM users WHERE email='${a.email}'`)).toBe('t');
  expect((await apiLogin(a.email, a.password)).status).toBe(200);
  const b = newQaAccount('bc2'); b.password = '😀'.repeat(128);                     // 128 code points
  expect((await register(b)).status).toBe(201); expect((await apiLogin(b.email, b.password)).status).toBe(200);
  expect((await apiLogin(b.email, '😀'.repeat(127))).status).toBe(401);
  const c = newQaAccount('bc3'); expect((await api('POST', `${IDENTITY}/api/user/register`, { body: { email: c.email, password: '1234567', fullName: c.fullName } })).status).toBe(400);
  expect((await api('POST', `${IDENTITY}/api/user/register`, { body: { email: c.email, password: 'a'.repeat(129), fullName: c.fullName } })).status).toBe(400);
});

test('legacy BCrypt hash still logs in; a successful login migrates it to Argon2id and a later reset still works', async () => {
  let legacy;
  try { legacy = execFileSync(process.env.PYTHON || 'python', ['-c', "import bcrypt,sys;print(bcrypt.hashpw(sys.argv[1].encode(),bcrypt.gensalt(10)).decode())", 'Legacy!Pass1'], { encoding: 'utf8' }).trim(); }
  catch { test.skip(true, 'python bcrypt module not available'); }
  const a = newQaAccount('legacy'); const since0 = Date.now() - 500;
  expect((await register(a)).status).toBe(201);
  psql('identity', `UPDATE users SET password_hash='${legacy}' WHERE email='${a.email}'`);
  expect(psql('identity', `SELECT password_hash LIKE '$2%' FROM users WHERE email='${a.email}'`)).toBe('t');   // precondition: raw legacy BCrypt
  expect((await apiLogin(a.email, 'Legacy!Pass2')).status).toBe(401);               // wrong password never migrates
  expect(psql('identity', `SELECT password_hash LIKE '$2%' FROM users WHERE email='${a.email}'`)).toBe('t');
  expect((await apiLogin(a.email, 'Legacy!Pass1')).status).toBe(200);              // BCrypt without prefix still verifies
  expect(psql('identity', `SELECT password_hash LIKE '{argon2}%' FROM users WHERE email='${a.email}'`)).toBe('t');   // migrated on successful login
  expect((await apiLogin(a.email, 'Legacy!Pass1')).status).toBe(200);              // and still verifies as Argon2id
  const since = Date.now() - 500;
  await api('POST', `${IDENTITY}/api/user/password/forgot`, { body: { email: a.email } });
  const mail = await waitForMail(a.email, 'password', since);
  expect((await api('POST', `${IDENTITY}/api/user/password/reset`, { body: { token: mail.token, newPassword: 'Migrated!Pass9' } })).status).toBe(204);
  expect(psql('identity', `SELECT password_hash LIKE '{argon2}%' FROM users WHERE email='${a.email}'`)).toBe('t');
  expect((await apiLogin(a.email, 'Migrated!Pass9')).status).toBe(200);
  expect((await apiLogin(a.email, 'Legacy!Pass1')).status).toBe(401);
});
