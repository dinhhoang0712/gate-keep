import { test, expect } from '@playwright/test';
import { IDENTITY, TICKETING, api, psql, newQaAccount, cleanupQaAccounts, stableAccount, apiLogin } from './helpers/batch02Live.mjs';

// GAP-PAY-002: new payment creation requires a CURRENT verified email; recovery of an existing payment does not.
// Live, MOCK provider only (no real payment). Uses a dedicated QA event/ticket type and @qa.local accounts.
test.skip(process.env.RUN_LIVE_TESTS !== '1', 'live test: set RUN_LIVE_TESTS=1 with the local runtime running');
test.describe.configure({ mode: 'serial' });

const created = [];
let adminToken; let ticketTypeId; let eventId; let orgEmail;
const tdb = (sql) => psql('ticketing', sql);
const idb = (sql) => psql('identity', sql);
const setVerified = (email, v) => idb(`UPDATE users SET email_verified=${v} WHERE email='${email}'`);
const payments = (reservationId) => Number(tdb(`SELECT count(*) FROM payment_requests WHERE reservation_id='${reservationId}'`));
const stateHash = (reservationId) => tdb(`SELECT md5(coalesce((SELECT string_agg(t::text,'|' ORDER BY id) FROM tickets t WHERE reservation_id='${reservationId}'),'') || (SELECT string_agg(tt::text,'|' ORDER BY id) FROM ticket_types tt WHERE ticket_type_id='${ticketTypeId}'))`);

async function qa(label, roles = ['USER']) {
  const a = newQaAccount(label); created.push(a.email);
  const r = await api('POST', `${IDENTITY}/api/user/register`, { body: { email: a.email, password: a.password, fullName: a.fullName } });
  expect(r.status).toBe(201); a.id = r.data.id;
  if (roles.length > 1) expect((await api('PATCH', `${IDENTITY}/api/user/admin/users/${a.id}/roles`, { token: adminToken, body: { roles } })).status).toBe(200);
  setVerified(a.email, true);
  a.token = async () => (await apiLogin(a.email, a.password)).data.accessToken;
  return a;
}
const pay = (token, reservationId) => api('POST', `${TICKETING}/api/payment/requests`, { token, body: { reservationId } });

test.afterAll(() => {
  if (eventId) { tdb(`DELETE FROM payment_requests WHERE reservation_id IN (SELECT reservation_id FROM tickets WHERE ticket_type_id='${ticketTypeId}')`); tdb(`DELETE FROM tickets WHERE ticket_type_id='${ticketTypeId}'`); tdb(`DELETE FROM ticket_types WHERE event_id='${eventId}'`); tdb(`DELETE FROM events WHERE event_id='${eventId}'`); }
  cleanupQaAccounts(created);
});

test('setup: QA organizer publishes an event and a ticket type', async () => {
  const adm = stableAccount('ADMIN'); adminToken = (await apiLogin(adm.email, adm.password)).data.accessToken;
  const org = await qa('payorg', ['USER', 'ORGANIZER']); orgEmail = org.email; const ot = await org.token();
  const ev = await api('POST', `${TICKETING}/api/event`, { token: ot, body: { name: 'QA payment gate event', venue: 'QA', startsAt: '2031-01-01T10:00:00Z', endsAt: '2031-01-01T12:00:00Z' } });
  expect(ev.status).toBe(201); eventId = ev.data.eventId;
  const tt = await api('POST', `${TICKETING}/api/event/${eventId}/ticket-types`, { token: ot, body: { name: 'QA tt', priceCents: 1000, quota: 10, validFrom: '2031-01-01T09:00:00Z', validUntil: '2031-01-01T13:00:00Z' } });
  expect(tt.status).toBe(201); ticketTypeId = tt.data.ticketTypeId;
});

test('verified owner starts an eligible new MOCK payment; unverified owner is rejected with 403 and nothing changes; recovery stays available', async () => {
  const buyer = await qa('payer');
  const oldToken = await buyer.token();                                   // JWT issued while verified (claim email_verified=true)
  const res = await api('POST', `${TICKETING}/api/ticket-types/${ticketTypeId}/reservations`, { token: oldToken, body: { quantity: 1, holderName: 'QA Payer', holderEmail: buyer.email } });
  expect(res.status).toBe(201); const rid = res.data.reservationId;

  // 1. rejection path: email becomes unverified in Identity after the JWT was issued
  setVerified(buyer.email, false);
  const before = stateHash(rid); const providerCallsBefore = payments(rid);
  const rejected = await pay(oldToken, rid);                               // stale "verified" claim must NOT help
  expect(rejected.status).toBe(403);
  const rejectedFresh = await pay(await buyer.token(), rid);               // fresh JWT, unverified
  expect(rejectedFresh.status).toBe(403);
  expect(payments(rid)).toBe(providerCallsBefore); expect(payments(rid)).toBe(0);   // no payment record => provider never charged
  expect(stateHash(rid)).toBe(before);                                     // reservation tickets and inventory untouched
  expect(tdb(`SELECT count(*) FROM outbox_events WHERE topic LIKE 'payment-%' AND payload LIKE '%${rid}%'`)).toBe('0');

  // 2. ownership is enforced even for another verified user
  const other = await qa('other');
  expect((await pay(await other.token(), rid)).status).toBe(404);
  expect(payments(rid)).toBe(0);

  // 3. verified owner starts the new MOCK payment
  setVerified(buyer.email, true);
  const ok = await pay(await buyer.token(), rid);
  expect(ok.status).toBe(201); expect(['COMPLETED', 'FAILED']).toContain(ok.data.status);
  expect(payments(rid)).toBe(1);
  expect(tdb(`SELECT provider FROM payment_requests WHERE reservation_id='${rid}'`)).toBe('MOCK');
  expect(ok.data.amountCents).toBe(1000);                                  // server price, VND x 100 unchanged

  // 4. recovery of the existing obligation is not blocked for an (again) unverified owner, and creates nothing
  setVerified(buyer.email, false);
  const recovered = await pay(await buyer.token(), rid);
  expect(recovered.status).toBe(201); expect(recovered.data.paymentRequestId).toBe(ok.data.paymentRequestId);
  expect(payments(rid)).toBe(1);
  // (GET by-reservation is a VNPay-only poll and answers 404 under the MOCK provider by design; recovery here is the idempotent POST.)
  setVerified(buyer.email, true);
});

test('locked account with an old JWT gets 403 on payment initiation and nothing is created', async () => {
  const buyer = await qa('locked');
  const token = await buyer.token();
  const res = await api('POST', `${TICKETING}/api/ticket-types/${ticketTypeId}/reservations`, { token, body: { quantity: 1, holderName: 'QA Locked', holderEmail: buyer.email } });
  expect(res.status).toBe(201); const rid = res.data.reservationId;
  expect((await api('PATCH', `${IDENTITY}/api/user/admin/users/${buyer.id}/status`, { token: adminToken, body: { status: 'LOCKED' } })).status).toBe(200);
  const before = stateHash(rid);
  expect((await pay(token, rid)).status).toBe(403);
  expect(payments(rid)).toBe(0); expect(stateHash(rid)).toBe(before);
});
