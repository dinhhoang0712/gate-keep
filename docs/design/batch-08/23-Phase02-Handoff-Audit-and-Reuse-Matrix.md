# 23 - Phase 02: B07 -> B08 Source-Level Handoff Audit, Reuse Matrix and Blocker Register

> **Phase 02 closure revision (TL review CHANGES_REQUIRED_BEFORE_POC_APPROVAL):** this document is superseded where it conflicts with docs 31-34. Known corrections: (1) decision-ID citations were mapped to the wrong Phase 01 IDs and are corrected here (see doc 34 section 1); (2) the financial exposure claim (`ticket remains refundable`) is withdrawn - see doc 32; (3) clock parameters are replaced by doc 33; (4) device-signed observations are OPTIONAL per Phase 01 D-B08-07 (defer). Original text is otherwise preserved.

Status: **DESIGN / RESEARCH ONLY - NOT APPROVED.** Updates (does not replace) docs 00-22. Where this document and a Phase 01 document disagree, this document records the delta and the Phase 01 text must be treated as superseded only after Technical Lead (TL) approval.

Baseline: HEAD `01ad01f`, branch `main`. BATCH-07 is **not accepted** by the TL. Backend/frontend B07 files are modified or untracked in the working tree. Nothing in this phase was executed (no test, service, DB, Kafka, install, branch, stage or commit).

Evidence legend: `READ` = I read the source in this phase; `DOC` = taken from B07 handoff/closure docs, source not re-read in this phase; `UNKNOWN` = not verified.

## 1. Verified facts that drive the design

| # | Fact | Evidence | Consequence for B08 |
|---|---|---|---|
| V-01 | Check order: resolve device -> (unknown/revoked => audited outcome, no replay) -> authenticated replay lookup by idempotency key (same device + same fingerprint, else 409) -> QR signature -> device event scope -> `tryAccept` | READ `SubmitCheckinApplicationService` | Sync items must go through the same path; no second adjudicator |
| V-02 | Fingerprint = SHA-256 hex of `"v1\n"+deviceId+"\n"+qrPayload+"\n"+clientCheckinAt(micros)` | READ | Queue must store `clientCheckinAt` as a byte-stable string and the full QR payload until terminal ACK |
| V-03 | `tryAccept` lock order G (advisory shared, ns `0x0B03_0001`) -> L1 (`events FOR SHARE`) -> L6 (per-ticket advisory xact) -> L7 (`checkin_devices FOR SHARE`) | READ `CheckinRecordRepositoryAdapter` | Any new lock (Phase 01 "L8") must be re-derived after B07 acceptance; **not assumed** |
| V-04 | Window, event-active and ticket checks use **server receive time** (`receivedAt`), half-open `[validFrom, validUntil)` | READ | Late sync => `EXPIRED_WINDOW` / `EVENT_NOT_ACTIVE`. This matches BA PD-05 / AC-CHK-07-04, so it is **not a defect**, but it creates the physical-entry gap in section 4 (CP-B08-01) |
| V-05 | Entry limit enforced by unique partial index `idx_checkin_records_accepted_entry` on `(ticket_id, entry_no) WHERE outcome='ACCEPTED'` (V8) plus count under L6 | READ V8 | Resolves the Phase 01 uncertainty about V4's one-per-ticket index: it was dropped in V8 |
| V-06 | V19: `request_fingerprint`, partial unique index on `idempotency_key` excluding `DEVICE_NOT_FOUND/DEVICE_REVOKED`, plus non-unique index | READ | Existing; B08 migrations must not touch these |
| V-07 | `/api/checkin/batch`: <= 500 items, sequential, each item its own commit, response is a bare position-preserving array; per-item `CHECKIN_REQUEST_CONFLICT` / `TEMPORARY_FAILURE` | READ + DOC | Cannot carry watermark/closing metadata => additive endpoint (doc 15 option stays) |
| V-08 | `TicketUsageAdapter.usageEstablishable` blocks voluntary refund when `valid_from <= now()` and **any** `checkin_devices` row exists for the event (any status, ever); global devices ignored; silent active devices only logged | READ | D-15 is conservative and has no closure-evidence exit. B08 may only add an exit after TL approval (D-B08-02) |
| V-09 | QR format `<kid>.<b64url(json)>.<b64url(sig)>`, RS256 over `parts[1]`; **server verifier ignores kid** and uses the single `RsaKeyProvider` key (`KEY_ID = ticket-service-key-1`); JWKS publishes that single key | READ `TicketQrVerifier`, `TicketQrSigner`, `RsaKeyProvider`, `JwksController` | Rotation/unknown-kid behaviour exists only in the client prototype; server rotation is unimplemented (ADR doc 25) |
| V-10 | `RsaKeyProvider` regenerates a missing key unless `require-existing-key=true` | READ | Key-loss risk invalidates all QR; PoC and ops must set the flag; carry as risk R-CRY-05 |
| V-11 | Legacy web prototype retained but inert: `checkinStore.js` (IndexedDB `gate-keep-checkin` v1, stores `scans`, `settings`), `checkinCrypto.verifyOffline`, `checkinPwa.js` Vite plugin, generated `checkin-sw.js`, `checkin.webmanifest` | READ | Prototype is a *reference*, not a design: it has no designation, no hash chain, no queue states, no multi-tab control, `verifyOffline` returns `ACCEPTED` locally (violates AC-CHK-06-01 wording "PROVISIONAL") |
| V-12 | `checkin-sw.js`: cache-first for hashed assets, network-first navigation fallback to cached `/checkin`; no API caching; `clients.claim()` on activate; no `skipWaiting` | READ | Acceptable base; must add "no reload with unsynced records" and update-prompt flow |
| V-13 | NGINX is single origin: `/api/user*` -> identity, `/api/*` -> ticketing, `/.well-known/jwks.json` -> ticketing, `limit_req` 10 r/s burst 30 per IP, `client_max_body_size 6m`, SW served `no-cache` with `Service-Worker-Allowed: /`, **no proxy retries configured** | READ `frontend/nginx.conf` | A 100-500 item sync batch fits the body limit; per-IP limit (many gates behind one NAT) must be reviewed; no `proxy_next_upstream` retry duplicates exist today |
| V-14 | `checkin_devices` has `created_by`, `revoked_at`, `last_seen_at`, nullable `event_id`; **no `revoked_by`** | READ | Durable revocation audit (CLOSURE-05, F7-12) is an **open B07 gate**; B08 must not absorb or defer it silently |
| V-15 | Highest observed migration file is V19 (untracked in working tree, reported applied by B07) | READ | B08 migration numbers are **not assigned here** (section 3 of doc 28) |

## 2. Component reuse matrix

Classes: `REUSE_AS_IS`, `REUSE_WITH_EXTENSION`, `REQUIRES_REDESIGN`, `B07_BLOCKER`, `B08_NEW_COMPONENT`. Machine-readable copy: `docs/qa/batch-08/component-reuse-matrix.csv`.

| ID | Component (path / method) | Contract and auth | DB / lock / tx | Test evidence (B07 claims) | Class | Required extension / note | Uncertainty |
|---|---|---|---|---|---|---|---|
| CR-01 | `SubmitCheckinApplicationService.submit` | device-key auth, replay bound to device+fingerprint, fixed check order | per-call tx, G->L1->L6->L7 | `Batch07AdmissionIT` etc. (DOC; NOT re-run by me) | REUSE_WITH_EXTENSION | Add optional provenance (`source=OFFLINE_SYNC`, `offlineSeq`, `designationId`) passed through without changing decision logic. Must not branch outcome on provenance | provenance plumbing touches B07 port signatures: needs TL ruling (D-B08-32) |
| CR-02 | `submitCheckinBatch` | position-preserving, per-item commit | N tx | DOC | REUSE_WITH_EXTENSION | New sync service iterates the same per-item path and adds batch ledger; **do not** change `/batch` response shape | none |
| CR-03 | `CheckinRecordRepositoryAdapter.tryAccept` | ACCEPT/reject under locks | G,L1,L6,L7; `INSERT ... ON CONFLICT DO NOTHING` | `Batch07ClosureConcurrencyIT` 11 two-order tests (DOC) | REUSE_AS_IS | Server-time evaluation is retained (PD-05) | adding an offline lock (old "L8") needs re-derivation |
| CR-04 | Request fingerprint (`v1` canonical form) | fixed contract | n/a | DOC | REUSE_AS_IS | Queue stores identical `clientCheckinAt` string | any fingerprint version bump invalidates queued items - freeze |
| CR-05 | V19 idempotency indexes | unique per authenticated key | partial unique index | `MigrationV19CheckinIdempotencyIT` (DOC) | REUSE_AS_IS | none | B07 not accepted |
| CR-06 | `TicketQrVerifier` | verifies RS256, ignores kid | pure | DOC | REQUIRES_REDESIGN (only for rotation) | Keyring by kid, previous-key grace, unknown-kid => `INVALID_SIGNATURE` with distinct reason. Not needed for first B08 slice if rotation is out of scope (D-B08-30) | catalog owns the key; cross-module change |
| CR-07 | `RsaKeyProvider` / `JwksController` | single key published | file key | none for rotation | REQUIRES_REDESIGN (rotation only) | Multi-key JWKS; **never** add private-key export | module boundary: catalog |
| CR-08 | `TicketUsageAdapter` (D-15 guards) | `usageEstablishable`, `voidIfUnused`, `releaseRefundHold`, MANDATORY propagation + L6 | L6 | B06 ACCEPTED (DOC) | REUSE_WITH_EXTENSION | Closure-evidence exit (D-B08-02) and optional observed-entry marker (CP-B08-01). Until approved: unchanged | A7-0056 CLAIMED/UNCONFIRMED safety assertion open |
| CR-09 | `RegisterDeviceApplicationService` / device key (SHA-256 at rest, shown once) | ORGANIZER owner/ADMIN | n/a | DOC | REUSE_AS_IS | Designation references an existing event-scoped ACTIVE device | none |
| CR-10 | `RevokeDeviceApplicationService` + adapter `revoke` | idempotent `UPDATE ... WHERE status='ACTIVE'`; audit = log only | row update | DOC | B07_BLOCKER (for audit) / REUSE_WITH_EXTENSION (hook) | Hook: designation -> TERMINATING in the **same transaction**. Durable `revoked_by`/audit stays a B07 responsibility (CLOSURE-05, V20 proposed, not created) | whether B07 adds hook points differently |
| CR-11 | `CheckinDeviceController` ownership via `ManagementAccess` | role/ownership checks | n/a | DOC | REUSE_AS_IS | Designation endpoints reuse the same ownership guard | not re-read in this phase |
| CR-12 | `CheckinHistoryController` (`/events/{id}/records`, `/device/session`, `/device/records`) | B07 unaccepted | read-only | DOC | REUSE_WITH_EXTENSION | Additive `source`, `offlineSeq`, conflict flags | UNKNOWN until accepted |
| CR-13 | `RateLimitFilter` (device-hash + IP on `/api/checkin`, `/batch`) | B07 | in-memory | DOC | REUSE_WITH_EXTENSION | Add rules for sync and provisioning paths; 100-500 item batch must not be starved by IP limit | not re-read |
| CR-14 | `CheckinOutcome` / `AcceptResult` / `CheckinResultResponse` | 10 outcomes | n/a | DOC | REUSE_AS_IS | **No new authoritative outcome**; offline data is provenance + sync status, never a synthetic `ACCEPTED` | none |
| CR-15 | `voided_tickets` read model + payment REFUNDED check | deny holds | read | DOC | REUSE_AS_IS | Snapshot deny-list derived from these | snapshot staleness is inherent |
| CR-16 | Transactional outbox (V2) | at-least-once events | outbox row in tx | B06 | REUSE_WITH_EXTENSION | Only if TL approves new event names; **no Kafka topic is created here** | event names are shared contracts |
| CR-17 | Web scanner `Checkin.jsx` / `checkinService.js` (online-only, memory-only key, unresolved/conflict UX) | B07 WIP | n/a | node tests (DOC) | REUSE_WITH_EXTENSION | Offline mode is a new mode behind designation; online path unchanged | not re-read in this phase |
| CR-18 | `checkinStore.js` (IndexedDB `gate-keep-checkin` v1) | prototype | no tx discipline | none | REQUIRES_REDESIGN | Replace with `gate-keep-gate-v2` (doc 08/27); legacy store inspected, never auto-deleted | legacy scans may exist |
| CR-19 | `checkinCrypto.verifyOffline` | returns `ACCEPTED` locally | n/a | none | REQUIRES_REDESIGN | Must return `PROVISIONAL_*` decisions, check trust bundle, designation, clock guard | none |
| CR-20 | `checkinPwa.js` + `checkin-sw.js` | asset precache, nav fallback | Cache API | none | REUSE_WITH_EXTENSION | Add update-deferral rule and version/queue-schema handshake | none |
| CR-21 | Designation, certificate/trust bundle, closure evidence, sync batch ledger, device observation key | n/a | new tables | none | B08_NEW_COMPONENT | docs 04, 05, 10, 14, 28 | numbering and lock position pending |
| CR-22 | Offline queue + state machine + multi-tab coordinator | n/a | IndexedDB | none | B08_NEW_COMPONENT | doc 29 | PoC needed |
| CR-23 | Centralized Audit source ledger | BATCH-12 | n/a | n/a | B08_NEW_COMPONENT (consumer side only) | B08 only produces durable source rows; no dependency on the audit service | design not finalised by its owner |

## 3. B07 blocker and dependency register (delta)

Open B07 items as given by the user, plus what each means for B08. None may be "silently deferred to BATCH-12".

| ID | Item | Status as of this audit | Blocks | B08 stance |
|---|---|---|---|---|
| BLK-01 | Final TL acceptance of BATCH-07 | NOT RECEIVED | B08 implementation start; post-B07 delta audit (doc 19) | Design only; delta audit re-run after acceptance |
| BLK-02 | F7-12 durable revocation audit (`revoked_by`, CLOSURE-05, proposed V20 not created) | OPEN | Any B08 claim of "revocation evidence"; designation TERMINATING audit link | B07 responsibility. B08 stores only its own designation transition rows and **links** to the revocation row when it exists |
| BLK-03 | A7-0056 CLAIMED / UNCONFIRMED financial safety assertion | PASS_WITH_LIMITATION (partial) | Relaxing D-15 | Treated as **outstanding**: D-15 stays as-is; no relaxation until assertion is confirmed and TL approves D-B08-02 |
| BLK-04 | A7-0090 physical camera verification | approved hardware deferral | Real-camera offline scanning evidence | B08 camera-dependent TCs stay `NOT_EXECUTED`/hardware-deferred |
| BLK-05 | A7-0094 physical handset verification | approved hardware deferral | Real-handset PWA/storage/clock behaviour | Same; Offline Scanner Lab covers it with synthetic input only |
| BLK-06 | Owner DB credential rotation (CLOSURE-11) | OWNER ACTION | Any shared-runtime work | PoCs use isolated Testcontainers only |
| BLK-07 | Standard Dataset v6.0 (DEP-17) | UNKNOWN | Dataset v7.0 baseline | v7.0 designed as additive overlay; re-baseline after v6.0 |
| BLK-08 | Centralized Audit service (BATCH-12) | design round 2 at TL | Cross-service audit | B08 produces durable local source rows only (doc 28 section 5) |
| BLK-09 | Hikari pool starvation fix (CLOSURE-12), registered for BATCH-14 | fixed for JDBC adapters | Sync service transaction design | Sync service must not hold a DB connection across items or across network |
| BLK-10 | Abuse controls (BATCH-14) and historical anomaly cleanup (BATCH-12) | OPEN | Production readiness | Carried, not owned |

## 4. BA contradictions / gaps and change proposals

The canonical BA is **not modified**. Proposals go to the TL.

**CP-B08-01 - Physical entry vs `EXPIRED_WINDOW` (gap, not a contradiction).** BA FR-CHK-07 / PD-05 require `EXPIRED_WINDOW` when sync happens at/after `validUntil`, and PD-05 requires "save the result and show the conflict to staff; do not change timestamps or override the entry". Consequence: a person who was physically admitted offline can end with **no server ACCEPTED row** and the ticket remains `ISSUED`, so a later voluntary refund/transfer is not blocked by the accepted-admission check. D-15 mitigates only while the event has any device row. Proposal: record the observation as provenance (`source=OFFLINE_SYNC`, local decision PROVISIONAL_ADMIT, server outcome as adjudicated) and let `TicketUsagePort.hasAcceptedAdmission`-style guards optionally consider a *non-authoritative observed-entry marker* **for financial blocking only**, never for counting entries or stats. Needs TL ruling (D-B08-22). Without it, the BA-conformant behaviour is retained and the exposure is documented.

**CP-B08-02 - "Device identity cache" wording.** FR-CHK-06 lists "device identity, designation, verification key and cache" prepared before network loss. BA does not say how long the preparation stays valid. Proposal: certificate `notAfter = min(issuedAt + maxOfflineWindow, event.endsAt)` (doc 05). Needs a TL value for `maxOfflineWindow` (D-B08-24).

**CP-B08-03 - NFR-06 "0 lost unacknowledged queue items" vs browser storage.** Browser storage can be evicted or cleared by the user. The BA target cannot be unconditionally guaranteed on the web. Proposal: restate as "no loss under normal browser operation including restart, with persistence requested; eviction/clear is detected and escalated to closure evidence E2 (documented cessation)". See doc 27 section 6. Needs TL acceptance as a documented limitation.

**CP-B08-04 - AC-CHK-06-01 "PROVISIONAL" wording vs the retained prototype** that returns `ACCEPTED`. No BA change needed; the prototype is REQUIRES_REDESIGN (CR-19).

No direct contradiction was found between FR-CHK-06/07, BRule-012, PD-04, PD-05 and the B07 engine.

## 5. Canonical B08 scope (verified against `docs/ba`)

- FR-CHK-06 (Must; PD-04, PD-05) and FR-CHK-07 (Must; PD-04, PD-05, PD-13) - verified verbatim in `docs/ba/03-SRS.md` lines 65-66.
- AC-CHK-06-01..07 (7 ACs, TC-CHK-06-01..07) and AC-CHK-07-01..05 (5 ACs, TC-CHK-07-01..05) = **12 AC/TC pairs** from `06-Acceptance.md`. Phase 01 states "AC-CHK-01-06/07 (14 ACs)"; the extra two are the FR-CHK-01 offline-designation ACs (`TC-CHK-01-06`, `-07`) already present in `docs/qa/batch-08/test-cases.json`. I did not re-verify AC-CHK-01-06/07 text in this phase (**UNVERIFIED**; Phase 01 doc 01 is the source).
- Related: BRule-012, NFR-06, NFR-09 (no private key on client), PD-04, PD-05, PD-13.

Traceability matrix: `docs/qa/batch-08/requirement-traceability.csv`.
