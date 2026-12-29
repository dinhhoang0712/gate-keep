import test from 'node:test';
import assert from 'node:assert/strict';
import { ServerClock, ClockState, CLOCK_PARAMS } from '../src/offline/clockPolicy.js';
import { newAuthority, transition, handover, mayAdmit, State, Resolution, provesNonUse, AuthorityError } from '../src/offline/authority.js';
import { verifyTrustBundle, verifyQr } from '../src/offline/trustBundle.js';
import { decide, Decision, eligibleForAdmissionEngine } from '../src/offline/admission.js';
import * as S from '../src/offline/syncCore.js';
import { newKey, makeQr, makeBundleJws, ids } from './offlineFixtures.mjs';

function clockHarness() {
  let wall = 1_000_000_000_000, mono = 5_000;
  const c = new ServerClock({ wall: () => wall, mono: () => mono });
  const adv = (ms, { wallExtra = 0 } = {}) => { mono += ms; wall += ms + wallExtra; };
  return { c, adv, setWall: (d) => { wall += d; }, get server() { return wall; }, get mono() { return mono; } };
}
const calibrate = (h, rtt = 800) => h.c.calibrate({ serverTimeMs: h.server, sentMono: h.mono - rtt, receivedMono: h.mono });

// ---- clock (TC-B08-P2-CLK-*)
test('CLK-01 calibration accepted, estimate tracks monotonic', () => {
  const h = clockHarness(); assert.equal(calibrate(h, 800).accepted, true);
  h.adv(10_000); const n = h.c.now(); assert.equal(n.state, ClockState.CALIBRATED); assert.ok(n.uncertaintyMs < 1000);
});
test('CLK-02 calibration with u_cal > 2s rejected', () => {
  const h = clockHarness(); const r = calibrate(h, 5_000); assert.equal(r.accepted, false); assert.equal(h.c.now().state, ClockState.UNCALIBRATED);
});
test('CLK-03 uncertainty beyond 5s stops admission', () => {
  const h = clockHarness(); calibrate(h, 400); h.c.absorb(5_000); assert.equal(h.c.now().state, ClockState.UNCERTAIN);
});
test('CLK-04 wall clock rollback >2s => CALIBRATION_LOST; recalibration restores', () => {
  const h = clockHarness(); calibrate(h); h.adv(1000); h.setWall(-3000);
  assert.equal(h.c.now().state, ClockState.CALIBRATION_LOST); calibrate(h); assert.equal(h.c.now().state, ClockState.CALIBRATED);
});
test('CLK-05 wall jump forward and monotonic stall (sleep emulation) both detected', () => {
  let h = clockHarness(); calibrate(h); h.setWall(+4000); assert.equal(h.c.now().state, ClockState.CALIBRATION_LOST);
  h = clockHarness(); calibrate(h); h.adv(0, { wallExtra: 60_000 }); assert.equal(h.c.now().state, ClockState.CALIBRATION_LOST);
});
test('CLK-06 restart discards calibration (fail closed)', () => {
  const h = clockHarness(); calibrate(h); assert.equal(ServerClock.afterRestart().now().state, ClockState.UNCALIBRATED);
});
test('CLK-08 lease beyond W_max => LEASE_EXPIRED', () => {
  const h = clockHarness(); calibrate(h); h.adv(CLOCK_PARAMS.offlineWindowMs + 1); assert.equal(h.c.now().state, ClockState.LEASE_EXPIRED);
});
test('CLK-09 timezone is irrelevant (UTC epoch arithmetic only)', () => {
  const h = clockHarness(); calibrate(h); const a = h.c.now().estimateMs; process.env.TZ = 'Asia/Tokyo'; assert.equal(h.c.now().estimateMs, a); delete process.env.TZ;
});

// ---- authority (D-B08-34)
const A0 = () => newAuthority({ designationId: ids.designation, eventId: ids.event, deviceId: ids.device, epoch: 1 });
test('AUT-01 valid chain and invariants', () => {
  let a = transition(A0(), State.ACTIVE); a = transition(a, State.REVOKED); assert.equal(a.resolution, Resolution.UNRESOLVED);
  const c = transition(a, State.CLOSED, { kind: 'E1' }); assert.equal(c.resolution, Resolution.RECONCILED);
  assert.equal(transition(transition(transition(A0(), State.ACTIVE), State.EXPIRED), State.CLOSED, { kind: 'E2' }).resolution, Resolution.CESSATION);
});
test('AUT-01 forbidden transitions', () => {
  const a = transition(A0(), State.ACTIVE);
  for (const to of [State.GRANTED, State.CLOSED]) assert.throws(() => transition(a, to, { kind: 'E1' }), AuthorityError);
  const r = transition(a, State.REVOKED);
  for (const to of [State.EXPIRED, State.ACTIVE, State.GRANTED]) assert.throws(() => transition(r, to), (e) => e.code === 'FORBIDDEN_TRANSITION');
  assert.throws(() => transition(r, State.CLOSED), (e) => e.code === 'EVIDENCE_REQUIRED');
  const c = transition(r, State.CLOSED, { kind: 'E1' });
  for (const to of Object.values(State)) assert.throws(() => transition(c, to, { kind: 'E1' }));
});
test('AUT-03 handover only after CLOSED, epoch increments, CESSATION never proves non-use', () => {
  const open = transition(A0(), State.ACTIVE);
  assert.throws(() => handover(open, { designationId: ids.other, deviceId: ids.other }), (e) => e.code === 'OPEN_AUTHORITY_EXISTS');
  const closed = transition(transition(open, State.EXPIRED), State.CLOSED, { kind: 'E2' });
  assert.equal(handover(closed, { designationId: ids.other, deviceId: ids.other }).epoch, 2);
  assert.equal(provesNonUse(closed), false);
});
test('mayAdmit requires ACTIVE, epoch, event, non-revoked', () => {
  const a = transition(A0(), State.ACTIVE);
  assert.equal(mayAdmit(a, { epoch: 1, eventId: ids.event }).ok, true);
  assert.equal(mayAdmit(a, { epoch: 2, eventId: ids.event }).reason, 'EPOCH_MISMATCH');
  assert.equal(mayAdmit(A0(), { epoch: 1, eventId: ids.event }).reason, 'AUTHORITY_NOT_ACTIVE');
  assert.equal(mayAdmit(a, { epoch: 1, eventId: ids.event, deviceRevoked: true }).reason, 'DEVICE_REVOKED');
});

// ---- crypto (PoC group A in node Web Crypto; browser engines are a separate PoC)
async function world() {
  const bundleKey = await newKey('bundle-1'), qrKey = await newKey('ticket-service-key-1'), other = await newKey('rogue');
  const now = 1_800_000_000_000;
  const payload = { designationId: ids.designation, eventId: ids.event, deviceId: ids.device, authorityEpoch: 1, notBefore: now - 60_000, notAfter: now + 1_800_000, qrKeys: [{ kid: qrKey.kid, jwk: qrKey.jwk, status: 'SIGNING' }] };
  const claims = { tid: ids.ticket, eid: ids.event, tt: ids.type, vf: now / 1000 - 3600, vu: now / 1000 + 3600, iat: 1 };
  return { bundleKey, qrKey, other, now, payload, claims, pinned: { kid: bundleKey.kid, jwk: bundleKey.jwk }, clock: { estimateMs: now, uncertaintyMs: 500 } };
}
test('A: valid bundle accepted; tampered/bad alg/unknown kid/self-trust/expired/wrong event rejected', async () => {
  const w = await world(); const jws = await makeBundleJws(w.bundleKey, w.payload);
  assert.equal((await verifyTrustBundle(jws, w.pinned, { clock: w.clock, eventId: ids.event })).ok, true);
  const [h, p, s] = jws.split('.');
  const tampered = `${h}.${p.slice(0, -2)}AA.${s}`; assert.equal((await verifyTrustBundle(tampered, w.pinned, { clock: w.clock })).ok, false);
  const none = await makeBundleJws(w.bundleKey, w.payload, { alg: 'none', kid: 'bundle-1' }); assert.equal((await verifyTrustBundle(none, w.pinned, { clock: w.clock })).reason, 'BAD_ALG');
  const hs = await makeBundleJws(w.bundleKey, w.payload, { alg: 'HS256', kid: 'bundle-1' }); assert.equal((await verifyTrustBundle(hs, w.pinned, { clock: w.clock })).reason, 'BAD_ALG');
  const unk = await makeBundleJws(w.bundleKey, w.payload, { alg: 'RS256', kid: 'x' }); assert.equal((await verifyTrustBundle(unk, w.pinned, { clock: w.clock })).reason, 'UNKNOWN_BUNDLE_KID');
  // attacker signs with own key and embeds it, claiming the pinned kid: must fail (bundle never self-trusts)
  const selfSigned = await makeBundleJws(w.other, { ...w.payload, qrKeys: [{ kid: 'rogue', jwk: w.other.jwk, status: 'SIGNING' }] }, { alg: 'RS256', kid: 'bundle-1' });
  assert.equal((await verifyTrustBundle(selfSigned, w.pinned, { clock: w.clock })).reason, 'BAD_SIGNATURE');
  assert.equal((await verifyTrustBundle(jws, w.pinned, { clock: { estimateMs: w.now + 1_800_000, uncertaintyMs: 0 } })).reason, 'BUNDLE_EXPIRED');
  assert.equal((await verifyTrustBundle(jws, w.pinned, { clock: w.clock, eventId: ids.other })).reason, 'WRONG_EVENT');
  assert.equal((await verifyTrustBundle(jws, w.pinned, {})).reason, 'NO_TRUSTED_CLOCK');
  assert.equal((await verifyTrustBundle('a.b', w.pinned, { clock: w.clock })).reason, 'MALFORMED');
});
test('A: QR verification by kid (legacy, verify-only, revoked, unknown, mismatch, tamper, malformed)', async () => {
  const w = await world(); const b = w.payload;
  const qr = await makeQr(w.qrKey, w.claims); const r = await verifyQr(qr, b, { nowSec: w.now / 1000 });
  assert.equal(r.verdict, 'VALID'); assert.equal(r.claims.maxEntries, 1);
  assert.equal((await verifyQr(await makeQr(w.qrKey, w.claims, 'unknown-kid'), b)).verdict, 'UNKNOWN_KID');
  assert.equal((await verifyQr(await makeQr(w.other, w.claims, w.qrKey.kid), b)).verdict, 'INVALID_SIGNATURE'); // kid swapped, other key's signature
  const [k, d, s] = qr.split('.'); assert.equal((await verifyQr(`${k}.${d.slice(0, -2)}AA.${s}`, b)).verdict, 'INVALID_SIGNATURE');
  for (const bad of ['', 'a.b', 'a.b.c.d', 'x'.repeat(5000)]) assert.equal((await verifyQr(bad, b)).verdict, 'MALFORMED');
  const old = await newKey('old-key'); const withOld = { ...b, qrKeys: [...b.qrKeys, { kid: 'old-key', jwk: old.jwk, status: 'VERIFY_ONLY', verifyUntil: w.now / 1000 + 100 }] };
  assert.equal((await verifyQr(await makeQr(old, w.claims), withOld, { nowSec: w.now / 1000 })).verdict, 'VALID');
  assert.equal((await verifyQr(await makeQr(old, w.claims), withOld, { nowSec: w.now / 1000 + 200 })).verdict, 'KEY_EXPIRED');
  const revoked = { ...b, qrKeys: [{ ...b.qrKeys[0], status: 'REVOKED' }] }; assert.equal((await verifyQr(qr, revoked)).verdict, 'KEY_REVOKED');
  assert.equal((await verifyQr(await makeQr(w.qrKey, { ...w.claims, vu: w.claims.vf - 1 }), b)).verdict, 'BAD_CLAIMS');
  assert.equal((await verifyQr(await makeQr(w.qrKey, { ...w.claims, tid: 'nope' }), b)).verdict, 'BAD_CLAIMS');
});
test('A: private key material in a JWK is never imported/leaked', async () => {
  const w = await world(); const privJwk = await crypto.subtle.exportKey('jwk', w.qrKey.priv);
  const b = { ...w.payload, qrKeys: [{ kid: w.qrKey.kid, jwk: { ...w.qrKey.jwk, d: privJwk.d }, status: 'SIGNING' }] };
  assert.equal((await verifyQr(await makeQr(w.qrKey, w.claims), b)).verdict, 'VALID'); // d stripped; import is verify-only
});

// ---- admission decision + Rule S0
test('decision table: admit / deny / no-decision / boundary', async () => {
  const w = await world(); const act = transition(A0(), State.ACTIVE); const ai = { epoch: 1, eventId: ids.event };
  const mk = async (c) => verifyQr(await makeQr(w.qrKey, c), w.payload);
  const clk = (est, u = 500) => ({ state: ClockState.CALIBRATED, estimateMs: est, uncertaintyMs: u });
  const d = (qr, clock, authority = act, bundleOk = true) => decide({ qr, authority, authorityInput: ai, clock, bundleOk });
  assert.equal(d(await mk(w.claims), clk(w.now)).decision, Decision.PROVISIONAL_ADMIT);
  assert.equal(d(await mk({ ...w.claims, eid: ids.other }), clk(w.now)).reason, 'WRONG_EVENT');
  assert.equal(d(await mk({ ...w.claims, vf: w.now / 1000 + 10_000, vu: w.now / 1000 + 20_000 }), clk(w.now)).reason, 'EXPIRED_WINDOW');
  const vu = w.now / 1000 + 100; const q = await mk({ ...w.claims, vu });
  assert.equal(d(q, clk((vu - 0.5) * 1000, 2400)).decision, Decision.NO_DECISION); // worked example doc 33: boundary within u
  assert.equal(d(q, clk((vu - 0.5) * 1000, 100)).decision, Decision.PROVISIONAL_ADMIT);
  assert.equal(d(q, clk(vu * 1000, 100)).reason, 'NEAR_BOUNDARY'); // E within u of vu: online required
  assert.equal(d(q, clk(vu * 1000 + 100, 100)).reason, 'EXPIRED_WINDOW'); // E-u >= vu: half-open, vu excluded
  assert.equal(d(await mk(w.claims), { state: ClockState.CALIBRATION_LOST }).decision, Decision.NO_DECISION);
  assert.equal(d(await mk(w.claims), clk(w.now), A0()).decision, Decision.NO_DECISION); // not ACTIVE
  assert.equal(d(await mk(w.claims), clk(w.now), act, false).reason, 'NO_TRUSTED_BUNDLE');
  assert.equal(d({ verdict: 'UNKNOWN_KID' }, clk(w.now)).decision, Decision.NO_DECISION);
  assert.equal(d({ verdict: 'INVALID_SIGNATURE' }, clk(w.now)).decision, Decision.PROVISIONAL_DENY);
  assert.equal(eligibleForAdmissionEngine(Decision.PROVISIONAL_DENY), false);
  assert.equal(eligibleForAdmissionEngine(Decision.NO_DECISION), false);
  assert.equal(eligibleForAdmissionEngine(Decision.PROVISIONAL_ADMIT), true);
});

// ---- sync core (SYN-*)
const item = (n, over = {}) => ({ idempotencyKey: `k${n}`, seq: n, kind: S.Kind.ADMISSION, state: S.Item.PENDING, attempts: 0, ...over });
test('SYN-01 Rule S0: only admissions are batched; observations separate; kindFor', () => {
  const items = [item(1), item(2, { kind: S.Kind.OBSERVATION }), item(3)];
  assert.deepEqual(S.selectBatch(items, 0).map((i) => i.seq), [1, 3]); assert.deepEqual(S.selectObservations(items, 0).map((i) => i.seq), [2]);
  assert.equal(S.kindFor('PROVISIONAL_DENY'), S.Kind.OBSERVATION); assert.equal(S.kindFor('NO_DECISION'), S.Kind.OBSERVATION); assert.equal(S.kindFor('PROVISIONAL_ADMIT'), S.Kind.ADMISSION);
});
test('SYN-02 per-item ack; missing/temporary stay; watermark never acks or deletes', () => {
  const sending = [1, 2, 3, 4].map((n) => item(n, { state: S.Item.SENDING }));
  const resp = { watermark: 99, items: [{ idempotencyKey: 'k1', outcome: 'ACCEPTED' }, { idempotencyKey: 'k2', error: 'TEMPORARY_FAILURE' }, { idempotencyKey: 'k4', outcome: 'EXPIRED_WINDOW' }] };
  const { items } = S.applyResponse(sending, ['k1', 'k2', 'k3', 'k4'], resp, 1000);
  const st = Object.fromEntries(items.map((i) => [i.idempotencyKey, i.state]));
  assert.deepEqual(st, { k1: 'ACKED', k2: 'PENDING', k3: 'PENDING', k4: 'ACKED' });
  assert.equal(items[2].lastError, 'MISSING_IN_RESPONSE'); assert.ok(items[1].nextAttemptAt > 1000);
  assert.deepEqual(S.prunable(items).map((i) => i.idempotencyKey), ['k1', 'k4']); assert.equal(items.length, 4);
});
test('SYN-03/04 duplicate batch response is idempotent; ACKED is never regressed', () => {
  const acked = item(1, { state: S.Item.ACKED, serverOutcome: 'ACCEPTED' });
  const { items } = S.applyResponse([acked], ['k1'], { items: [{ idempotencyKey: 'k1', outcome: 'DUPLICATE' }] }, 5);
  assert.equal(items[0].serverOutcome, 'ACCEPTED');
});
test('SYN-05/06 conflict blocks, unknown outcome is not success, gaps are informational', () => {
  const s = [item(1, { state: S.Item.SENDING }), item(5, { state: S.Item.SENDING })];
  const { items } = S.applyResponse(s, ['k1', 'k5'], { items: [{ idempotencyKey: 'k1', error: 'CHECKIN_REQUEST_CONFLICT' }, { idempotencyKey: 'k5', outcome: 'WHATEVER' }] }, 0);
  assert.equal(items[0].state, 'BLOCKED'); assert.equal(items[1].state, 'PENDING');
  assert.deepEqual(S.localGaps([item(1), item(2), item(5)]), [3, 4]);
});
test('SYN-07 revoked/expired authority: batch refused, items kept BLOCKED, none deleted', () => {
  const s = [item(1, { state: S.Item.SENDING }), item(2, { state: S.Item.SENDING })];
  const out = S.applyBatchRefused(s, ['k1', 'k2'], 'DEVICE_REVOKED'); assert.equal(out.length, 2); assert.ok(out.every((i) => i.state === 'BLOCKED' && i.lastError === 'DEVICE_REVOKED'));
  assert.equal(S.selectBatch(out, 1e12).length, 0); assert.equal(S.prunable(out).length, 0);
});
test('SYN-09 response loss / restart: SENDING returns to PENDING with backoff, deterministic', () => {
  const s = [item(1, { state: S.Item.SENDING })];
  const a = S.applyRequestFailure(s, ['k1'], 1000, 'NETWORK', 0.5); assert.equal(a[0].state, 'PENDING'); assert.equal(a[0].nextAttemptAt, 1000 + S.backoffMs(1, 0.5));
  assert.equal(S.recoverSending(s)[0].state, 'PENDING');
  assert.ok(S.backoffMs(30) <= S.BACKOFF.maxMs); assert.ok(S.backoffMs(3, 0) < S.backoffMs(3, 1));
  assert.equal(S.selectBatch([a[0]], 1000).length, 0); assert.equal(S.selectBatch([a[0]], a[0].nextAttemptAt).length, 1);
});
test('batch size capped at 500 (PD-13)', () => {
  const many = Array.from({ length: 700 }, (_, n) => item(n + 1)); assert.equal(S.selectBatch(many, 0, 10_000).length, 500);
});

// ---- Phase 06 §1: bundle time safety (F8-23). The 60 s back-dating of notBefore is an ACCEPTANCE tolerance for the bundle only.
test('TIME: bundle notBefore/notAfter boundaries, future start, invalid calibration and clock uncertainty', async () => {
  const w = await world(); const jws = await makeBundleJws(w.bundleKey, w.payload);          // notBefore = now - 60 s, notAfter = now + 30 min
  const check = (clock) => verifyTrustBundle(jws, w.pinned, { clock, eventId: ids.event });
  // newly issued bundle (server back-dates notBefore by 60 s): usable at once with a normal calibration
  assert.equal((await check({ estimateMs: w.now, uncertaintyMs: 500 })).ok, true);
  assert.equal((await check({ estimateMs: w.now, uncertaintyMs: 60_000 })).ok, true);       // exactly at the tolerance
  assert.equal((await check({ estimateMs: w.now, uncertaintyMs: 60_001 })).reason, 'BUNDLE_NOT_YET_VALID'); // uncertainty beyond the tolerance never helps
  // future authority start: the tolerance does not make a bundle that starts later usable, whatever the uncertainty
  const future = await makeBundleJws(w.bundleKey, { ...w.payload, notBefore: w.now + 10_000 });
  for (const u of [0, 500, 11_000]) assert.equal((await verifyTrustBundle(future, w.pinned, { clock: { estimateMs: w.now, uncertaintyMs: u } })).reason, 'BUNDLE_NOT_YET_VALID');
  assert.equal((await verifyTrustBundle(future, w.pinned, { clock: { estimateMs: w.now + 10_000, uncertaintyMs: 0 } })).ok, true);      // starts exactly then
  // expiry is never extended: notAfter is exclusive and the uncertainty only makes it stricter
  const na = w.payload.notAfter;
  assert.equal((await check({ estimateMs: na - 1, uncertaintyMs: 0 })).ok, true);
  assert.equal((await check({ estimateMs: na, uncertaintyMs: 0 })).reason, 'BUNDLE_EXPIRED');
  assert.equal((await check({ estimateMs: na - 1_000, uncertaintyMs: 1_000 })).reason, 'BUNDLE_EXPIRED');
  // invalid calibration: nothing is accepted on a clock that is missing, non-finite or has an impossible uncertainty
  for (const bad of [undefined, null, {}, { estimateMs: NaN }, { estimateMs: Infinity, uncertaintyMs: 0 }, { estimateMs: w.now, uncertaintyMs: -1 }, { estimateMs: w.now, uncertaintyMs: -1e12 }, { estimateMs: w.now, uncertaintyMs: NaN }]) {
    assert.equal((await verifyTrustBundle(jws, w.pinned, { clock: bad })).ok, false, `clock ${JSON.stringify(bad)} must be refused`);
  }
});
