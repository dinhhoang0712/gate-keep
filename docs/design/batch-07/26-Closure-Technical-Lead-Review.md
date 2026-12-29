# 26 — BATCH-07 closure after the Technical Lead final review (CLOSURE-01 … CLOSURE-12)

Status: **proposed dispositions, awaiting Technical Lead review. Nothing here is self-acceptance.** No staging, commit, tag or push. No migration was created or applied beyond V19.
Tested source fingerprint: SHA-256 (first 16 hex) of the sorted content hashes of every modified/untracked file under `backend/ticketing-platform/src` = `c29082601bfe9094`, taken immediately before the final full regression (production `src/main` unchanged since the third full regression).
Evidence directory: `docs/qa/batch-07/evidence/` (paths below are relative to it).

## CLOSURE-01 — Idempotency contract (V19)

### Canonical text (docs/ba)
- SRS FR-CHK-09: "Active device check trước replay; **same device + same canonical data return prior outcome, khác device/payload 409 không record details**; invalid/revoked structured outcome không lấy replay."
- PD-13 (20-Policy-Decisions): "Check-in: xác thực key active trước replay; cùng device và cùng nội dung chuẩn hóa với cùng UUID trả bản ghi cũ; **khác device hoặc nội dung với UUID đã dùng → 409 không lộ record**. Thiết bị thiếu/sai/revoked cho outcome 200 có cấu trúc nhưng không được đọc replay của thiết bị hợp lệ, audit attempt riêng. Mỗi scan mới một UUID."
- AC-CHK-09-02: "Device B dùng X hoặc A đổi QR/time với X → 409 protocol conflict, không trả ticketId/outcome cũ."
- AC-CHK-08-03: "Key sai dùng UUID trùng scan khác → audit lỗi thiết bị riêng; không trả bản ghi cũ, **không chiếm quyền replay hợp lệ**." SRS FR-CHK-08: "invalid/revoked request audit độc lập không chiếm key valid."
- Decision table 13: unknown/revoked device → 200 structured outcome, independent audit, no replay data; active same device + exact canonical key/payload → 200 prior result, no extra audit; event mismatch → 200 WRONG_EVENT, audit, no entry.

### Determination
Logical request identity is **B/C hybrid that is globally unique for authenticated requests (option A semantics)**: the UUID belongs to the first *authenticated* request that used it, across all devices; any other device or any different canonical content with that UUID is a 409. Requests that fail authentication (unknown/revoked key) never own an identity. **V19 conforms to the canonical BA.** My earlier report wording "idempotency scoped by device" was imprecise and is corrected: only *replay* is bound to the device; the *identity* is global.

### Definitions
- V18 (V4 table): `idempotency_key UUID NOT NULL UNIQUE` → constraint `checkin_records_idempotency_key_key` (global, all outcomes).
- V19 (`V19__checkin_idempotency_scoping.sql`, applied, unmodified):
  ```sql
  ALTER TABLE checkin_records ADD COLUMN request_fingerprint VARCHAR(64);
  ALTER TABLE checkin_records DROP CONSTRAINT checkin_records_idempotency_key_key;
  CREATE UNIQUE INDEX idx_checkin_records_key_authenticated ON checkin_records (idempotency_key)
      WHERE outcome NOT IN ('DEVICE_NOT_FOUND', 'DEVICE_REVOKED');
  CREATE INDEX idx_checkin_records_idempotency_key ON checkin_records (idempotency_key);
  ```
  Live definition (pg_indexes, asserted by the IT): `UNIQUE … (idempotency_key) WHERE outcome <> ALL (ARRAY['DEVICE_NOT_FOUND','DEVICE_REVOKED'])` — **no device_id in the key**.
- Fingerprint (SHA-256 hex): canonical logical request = device, QR payload, client time. **Legacy rows** (fingerprint NULL) are compared on device + client time (µs) + ticket only; fingerprints are never reconstructed.
- Ordering in `SubmitCheckinApplicationService`: (1) authenticate device → unknown/revoked: structured outcome + own audit row, **no replay lookup**; (2) authenticated replay lookup by identifier → same device + same fingerprint ⇒ stored result, no new row; otherwise 409 (`CHECKIN_REQUEST_CONFLICT`, no ticket/outcome disclosed); (3) fresh request ⇒ `tryAccept` (G→L1→L6→L7) and `INSERT … ON CONFLICT DO NOTHING` + re-read, so a race loser becomes replay/409, never a 500.

### Verified behaviour (real PostgreSQL; `Batch07ClosureConcurrencyIT#idempotencyMatrix_*`, `Batch07AdmissionIT#F7_03/F7_04`, `Batch07HttpIT#replayIsIdempotent…`)
| # | Case | Result |
|---|---|---|
| 1 | same active device, same id, same payload | prior result, same entryNo, no new row |
| 2 | same device, same id, different payload | 409 conflict |
| 3 | other active device, same id, same payload | 409 (HTTP 409 `CHECKIN_REQUEST_CONFLICT`, body free of ticket id / outcome) |
| 4 | other active device, same id, different payload | 409 |
| 5 | unauthenticated requester, existing id | 200 `DEVICE_NOT_FOUND`, never the stored record; own audit row; the valid device's identity is not occupied (3 rows for one key in `F7_04`) |
| 6 | revoked device replays its old request | `DEVICE_REVOKED`, no entry, accepted history intact |
| 7 | authenticated device not allowed for the ticket's event | `WRONG_EVENT`, no admission |
| 8 | 12 concurrent identical + cross-device requests (5 rounds) | only records or 409; exactly 1 row per id; ≤ 1 admission |
| 9 | concurrent conflicting payloads/devices (same rounds) | same |
Legacy fingerprint-less row: exact replay returns the stored entry; a different device is 409.

Disposition: **CLOSED — V19 conforms; no V20 needed for idempotency.**

## CLOSURE-02 / 03 / 04 — Deterministic two-order concurrency (`Batch07ClosureConcurrencyIT`, 11 tests, all PASS)
Method: a latch inside a `TransactionTemplate` holds ONE transaction open at a checkpoint; the competitor is started on another thread; the test then polls `pg_stat_activity` + `pg_blocking_pids()` until PostgreSQL itself reports the competitor blocked (no fixed sleep), prints the waiter's wait event and statement, releases the holder, and asserts the committed state. Raw lines: `closure-concurrency-evidence.txt`. Hierarchy preserved: L0→A→G→L1→L2→L5→L3→L4→L6→L7. Finite-run evidence; **no universal deadlock-freedom claim**.

| Scenario | Holder (lock owner) | Waiter (blocked on) | Release → commit order | Final state / outcome |
|---|---|---|---|---|
| scan vs transfer, A | admission tx holding L6 (per-ticket advisory) | transfer, `pg_advisory_xact_lock` (Lock/advisory) | admission commits, then transfer evaluates | admission ACCEPTED; transfer rejected `ALREADY_USED`; ticket ISSUED; 0 successor; no voided row; ticket-type quota row identical; no HTTP 5xx path |
| scan vs transfer, B | transfer tx holding L6 | scan, same advisory lock | transfer commits, then scan | old QR → `TICKET_VOIDED`, 0 ACCEPTED; old TRANSFERRED; successor ISSUED, exactly 1 valid ticket in lineage; quota unchanged; replacement QR scans ACCEPTED |
| scan vs void, A | admission holding L6 | void, advisory lock | admission first | void rejected `ALREADY_USED`; ticket ISSUED; no `voided_tickets` row; admission kept |
| scan vs void, B | void holding L6 | scan, advisory lock | void first | scan `TICKET_VOIDED`; 0 ACCEPTED; ticket VOID; `voided_tickets` row with reason, timestamp; status_reason contains reason and actor; quota unchanged; **retried void → controlled `InvalidTicketStatusTransitionException`**, still exactly 1 voided row |
| scan vs revoke, A (revoke first) | revocation holding the exclusive device row | scan's `UPDATE checkin_devices SET last_seen_at …` (Lock/transactionid) | revoke commits | scan `DEVICE_REVOKED`; the throttled `last_seen` UPDATE then affects nothing (it matches the row but writes only `last_seen_at`, never `status`) |
| scan vs revoke, B (scan first) | admission holding shared device row (L7) | revoke `UPDATE … SET status='REVOKED'` (Lock/transactionid) | admission commits | device REVOKED; accepted history preserved; later scan `DEVICE_REVOKED` |
| scan vs cancel, A (cancel first) | event cancellation (gate/event row) | scan `pg_advisory_xact_lock_shared` (gate G) | cancel commits | scan `EVENT_CANCELLED`; 0 ACCEPTED |
| scan vs cancel, B (scan first) | admission holding G shared + event FOR SHARE | cancel `pg_advisory_xact_lock` (gate, exclusive) | admission commits | accepted entry kept; next scan `EVENT_CANCELLED` |
Randomised rounds (25 each) remain as supplementary evidence only; both orders are now proven deterministically.

Stale device-write paths (static review of every writer of `checkin_devices`): `RegisterDeviceApplicationService` → `save` of a **new** entity (INSERT); `touchLastSeen` → `UPDATE … SET last_seen_at` only (no status/revoked_at); `revoke` → `UPDATE … WHERE status='ACTIVE'` only. No path writes `status='ACTIVE'` after REVOKED; the pre-fix whole-entity `save()` from the scan path no longer exists (F7-01). There is no DB trigger enforcing irreversibility — noted as a residual risk, not changed.

Disposition: **CLOSED.**

## CLOSURE-05 — Durable revocation audit
Findings (source: `RevokeDeviceApplicationService`, `CheckinDeviceRepositoryAdapter.revoke`, migrations V4/V7/V19):
| Facet | Today |
|---|---|
| Structured application log | `AUDIT device.revoke device=… actor=… previous=… result=… transitioned=… revokedAt=…` with MDC correlation id (`CorrelationIdFilter`) — **not durable** (file log, rotation/retention not guaranteed) |
| Persistent business audit | **none** (no table; `checkin_devices` has `created_by` (V7) but no `revoked_by`) |
| Original revocation timestamp | durable: `revoked_at` kept; repeated revoke does not overwrite (`WHERE status='ACTIVE'`; `Batch07AdmissionIT#F7_12_*`) |
| Device id / previous / resulting state | log only (`previous`, `result`, `transitioned`) |
| Actor, reason | actor: log only; reason: not captured (no input) |
| Request/correlation id | log only (correlation id) |
Canonical FR-CHK-03: "Owner event/Admin revoke vĩnh viễn; global admin only; **audit**; active key không thể accept sau commit; retry revoke an toàn." An *audit* of a permanent security action that survives only in a log file does not meet a durable-audit reading of the requirement, and no existing durable store (admin_user_audit/security_event are in the identity DB; payment_dispositions is financial) can hold it. Therefore: **OPEN — Technical Lead decision gate. No migration created or applied.**

Proposal for approval (forward-only `V20__checkin_device_revocation_audit.sql`, NOT in the migration directory):
```sql
-- Minimal: durable actor on the device row (set once, on the ACTIVE→REVOKED transition only).
ALTER TABLE checkin_devices ADD COLUMN revoked_by VARCHAR(255);
-- Preferred if lifecycle history is wanted (append-only, never updated/deleted by the application):
CREATE TABLE checkin_device_audit (
    id             BIGSERIAL PRIMARY KEY,
    device_id      UUID         NOT NULL,
    action         VARCHAR(20)  NOT NULL CHECK (action IN ('REGISTERED','REVOKED')),
    actor          VARCHAR(255),
    previous_state VARCHAR(20),
    new_state      VARCHAR(20)  NOT NULL,
    correlation_id VARCHAR(64),
    occurred_at    TIMESTAMPTZ  NOT NULL DEFAULT now()
);
CREATE INDEX idx_checkin_device_audit_device ON checkin_device_audit (device_id, occurred_at);
```
Implementation sketch (not done): `revoke()` inserts the audit row in the same transaction only when `transitioned = true`, so a retry never duplicates or overwrites the original facts; existing rows get NULL (no fabricated history). Rollback: unused column/table, drop is safe before any dependent code. Existing Docker volumes: additive, nullable, no rewrite. A reason field would need a request-contract change and is **not** proposed.

## CLOSURE-06 — Admission history live browser verification
`tests/batch07-history.live.spec.mjs` (real backend, 5 tests, PASS; run 2×, the second inside the 11/11 live set): ADMIN sees 25 real rows (1 ACCEPTED entry 1 + 24 DUPLICATE), paged 20 + 5, filters (ACCEPTED→1, DUPLICATE→24), device label and rendered timestamp; the page HTML, session storage and the history API response contain no device key, no QR payload, no holder e-mail, no `qrPayload`/`apiKey` field; ORGANIZER owner sees the owned event, loading and empty states render; other organizer, nonexistent event → the same neutral message (existence not disclosed); ordinary USER → "Không có quyền truy cập" and no table. The API-error test uses a **stubbed 500 route and is labelled as error-handling coverage, not live API evidence**. Disposition F7-10: **CLOSED**.

## CLOSURE-07 — `CanonicalEventApiIT.TC_EVT_06_S1` intermittent failure
- Failure: variant 2 returned 400; request `startsAt=2026-12-23T13:07+07:00` (note: **no seconds**).
- Root cause (established): the test built that value with `OffsetDateTime.toString()`, which **omits `:00` seconds** when second-of-minute and nanos are 0; the strict ISO parser answers 400. The fixture truncates to whole seconds, so any run that created the event at second 00 (~1 in 60) failed; the second regression ran 13:00–13:16 and hit :07:00.
- Reproduction (deterministic, `flaky-TC_EVT_06_S1-reproduction.txt`): event on a minute boundary + old format ⇒ HTTP 400. JShell-level check: `toString=…13:07+07:00` vs `ISO_OFFSET_DATE_TIME=…13:07:00+07:00`.
- Correction (test only; production unchanged, nothing disabled/retried/slept): use `DateTimeFormatter.ISO_OFFSET_DATE_TIME`; added deterministic `TC_EVT_06_S1b_…ZeroSecondBoundary…`. `CanonicalEventApiIT` 85/85; the final full regression is green.
- Observation for the product owner (no change made): the API rejects a seconds-less offset timestamp (ISO 8601 permits it); documented, not altered.
Disposition: **CLOSED (test-fixture defect).**

## CLOSURE-08 — Clean frontend install
`npm ci` (Node 20.20.1, npm 10.8.2, registry.npmjs.org): 216 packages added in 10 s, exit 0. `package-lock.json` byte-identical before/after and clean in git; `package.json` differs from HEAD only in the two script lists that add `tests/checkinScanner.test.mjs`; no dependency added (`jsqr` pre-existed). Then: lint clean; `test:unit` 39/39; build OK; regression Playwright 147 passed/1 skipped; live batch07 11 passed. `npm audit` was not run and nothing was auto-fixed. (The dev server pid I had started was stopped for the reinstall and restarted afterwards.) Disposition: **CLOSED.**

## CLOSURE-09 — QA inventory reconciliation
Original inventory (Phase 01): 47 TC / 82 assertions (76 mandatory + 6 supplementary). Added in Phase 02: TC-SCN-01..14 with 14 mandatory assertions. Final: **61 TC, 96 assertions = 90 mandatory + 6 supplementary.**
Final results (`assertion-coverage-matrix.csv`, `test-execution-results.csv`): TC 58 PASS, 3 PASS_WITH_LIMITATION, 0 FAIL, 0 NOT_EXECUTED. Assertions: 93 PASS (87 mandatory + 6 supplementary), **3 mandatory PASS_WITH_LIMITATION**, 0 FAIL, 0 NOT_EXECUTED. A previous reading showed 18 assertions as limited, several only because their test was still `NEW_TEST_REQUIRED`; those were implemented and executed in this closure.
Remaining limitations (exact missing parts):
| Assertion | Class | Kind | Missing |
|---|---|---|---|
| A7-0056 (TC-XB-CHK-RF-01) | mandatory | PARTIAL | refund states `CLAIMED` and `UNCONFIRMED` are not fixture-tested at the gate (SUBMITTING, CONFIRMED, REJECTED→released and the state-agnostic hold rule are executed) |
| A7-0090 (TC-SCN-08) | mandatory | deferred hardware | real camera on a physical handset (logic verified with mocked `getUserMedia`/synthetic stream) |
| A7-0094 (TC-SCN-12) | mandatory | deferred hardware | request from a second physical device on the LAN (verified from the PC) |
Physical-device-only: A7-0090, A7-0094. Deferred (non-hardware): none. No mandatory assertion was downgraded.

## CLOSURE-10 — Dataset / fixture reconciliation (Development DB)
Baseline (before BATCH-07) → final: events 80→150, ticket_types 220→342, tickets 801→1380, reservations 462→483, payments 330→351, voided_tickets 350→350, financial_cases 10→10, checkin_devices 5→200, checkin_records 10→543. Subset fingerprints of baseline rows (checkin / devices / tickets) are **identical**; `voided_md5 0704c953…` unchanged; protected VNPay payment unchanged (`after-closure-fingerprint.txt`, `after-closure-subset-check.txt`).
Provenance of every added row (`fixture-provenance.txt`, by event-name prefix):
| Source | Events | Tickets | Created by | Paid-workflow? |
|---|---|---|---|---|
| Standard Dataset v6.0 `[DS6 …]` | 3 | 11 | seeder via public APIs (complimentary guest invitations) | no payments/reservations (validated: delta 0) |
| Virtual Scanner Lab `LAB-B07-*` | 42 | 524 | lab via public APIs (guest invitations; holder logins for QR) | no (reservation_id NULL) |
| Live scanner `LIVE-B07-<ts>` | 4 | 16 | live spec, guest invitations | no |
| Live history `LIVE-B07-HIST-*` | 6 | 6 | live spec, guest invitations | no |
| Live organizer `LIVE-B07-ORG-*` | 2 | 0 | live spec (device UI), event only | no |
| **Live purchase `LIVE-B07-BUY-*`** | 12 | 21 | live spec: **real reservation → FREE/MOCK payment → issuance → scan** | **yes**: +21 reservations, +21 payments (FREE 11, MOCK 10 incl. 1 MOCK/FAILED→ticket CANCELLED, the gateway's configured random failure) |
| Diagnostic `dbg` | 1 | 1 | my own debug script | no |
`dbg` identifiers (kept, not deleted): event `76847589-0af7-4475-8400-9d11dcd7d3fc`; ticket `066b1cbb-4a46-4306-b8d1-fe13d6b829d6` (`dbg-x@example.test`). One probe script also created a purchase-fixture event (`LIVE-B07-BUY-*`, 2 ticket types, no ticket: reservation call returned 400).
Statement: the Standard Dataset v6.0 does **not** claim paid issuance; it uses complimentary guest tickets only and says so in its manifest. Guest-invited tickets are not evidence of payment-to-ticket execution; the payment-to-ticket chain is evidenced only by the `LIVE-B07-BUY-*` runs (and by BATCH-06 suites). The seeder's validator now attributes payments/reservations from `LIVE-B07-BUY-*` explicitly and still fails on any other change (12/12). No historical anomaly cleanup, no deletes.

## CLOSURE-11 — Credential exposure
- Facts (no value reproduced): the string that appeared in tool output **is the effective local ticketing DB password** (it equals `TICKETING_DB_PASSWORD` in the git-ignored `.env`) **and** is the documented default in the committed `.env.example`. So it was a published default in use, not a secret that was newly leaked from Git.
- Exposure surface: the Postgres port is bound to `127.0.0.1` only (`docker ps`: `127.0.0.1:5437->5432`, `127.0.0.1:5436->5432`); no LAN/public mapping. Impact therefore limited to local processes/users and this session transcript.
- Fix verified: the seeder passes the password only through the child's environment and prints only the first line of stderr (`seed-standard-checkin-dataset-v6.mjs` lines 41–46); no command line carries it. I removed the literal from `docs/design/batch-07/*` (0 occurrences left under `docs/`).
- Final secret audit over the changed/untracked set (excluding the other agents' directories and `output/`): no `.env` password, private-key block, JWT, device key or reusable QR; TLS/CA keys live only in `%USERPROFILE%\.gate-keep-dev-tls` (outside Git).
- Rotation procedure for the Project Owner (not executed): (1) choose a new random value; (2) `docker exec -it postgres-ticketing-platform psql -U ticketing_app -d ticketing_platform -c "ALTER ROLE ticketing_app PASSWORD '<new>'"` typed interactively (not in shell history or scripts); (3) update `TICKETING_DB_PASSWORD` in `.env` only; (4) restart the ticketing service with `scripts\start-local.ps1 -Services ticketing`; (5) change the `.env.example` default only if the project decides to publish a non-working placeholder. No Docker volume is touched.
- LAN trust: `Cert:\CurrentUser\Root` contains no Gate-Keep certificate (checked); cleanup steps are in `scanner-lan-https-demo-vi.md` ("Dọn dẹp sau buổi demo"). OS trust stores were not modified.
Disposition: **CLOSED with Owner action recommended (rotation).**

## CLOSURE-12 — Connection-pool starvation
- Observation (`pool-starvation-reproduction.txt`): Hikari `total=10, active=10, waiting=11` with ≥ 10 concurrent HTTP scans; the Lab hung 30 s.
- Root cause: open-in-view pins one connection per request; the check-in JDBC adapters (`JdbcTemplate`) ran outside a transaction and needed a second connection per request.
- Fix: `@Transactional` on the JDBC adapter methods of the request path (`CheckinRecordRepositoryAdapter`, `CheckinDeviceRepositoryAdapter`, `CheckinHistoryJdbcAdapter`, `CheckinResponseMapper` read-only). Affected endpoints: `POST /api/checkin`, `GET /api/checkin/events/{id}/records`, `GET /api/checkin/device/{session,records}`.
- Verification: `Batch07HttpIT#concurrentHttpScansNeverStarveTheConnectionPool` (pre-fix reproduction, post-fix 9/9 class), live Lab 19/19, p95 ≈ 136–186 ms, 0×5xx; final full regression green.
- Limits: not claimed for other endpoints. Registered for **BATCH-14 (XB-B14-02)**: open-in-view policy, JDBC transaction participation and propagation, connection-acquisition patterns, Hikari metrics, mixed-workload contention, timeout/recovery. No infrastructure redesign performed.

---

## 27. Final Closure and Acceptance Readiness (2026-12-16)

Scope: B07 docs/QA/tests only; **no production file edited by SESSION-B07 in this phase**. Evidence: `docs/qa/batch-07/evidence/final-closure-focused-run.txt` (focused run, current working tree, reactor command per AGENTS.md; **no full regression**).

| Finding | Result | Evidence |
|---|---|---|
| C01 idempotency | VERIFIED: V19 (partial unique, no device_id), fingerprint = device+QR+client time; identical retry no duplicate; conflicting fingerprint → 409 + one `ADMISSION_IDEMPOTENCY_CONFLICT` DENIED event (id derived from key+device+fingerprint, so repeated identical conflict adds none); independent duplicate scan = `DUPLICATE` outcome (`ADMISSION_DUPLICATE`), distinct from replay | Batch07ClosureConcurrencyIT idempotency matrix, MigrationV19CheckinIdempotencyIT, Wp1205AuditIT |
| C02 concurrency | VERIFIED deterministic, both orders (transfer, void, revoke, cancel); no universal deadlock-freedom claim (lock order L0→A→G→L1→L2→L5→L3→L4→L6→L7 is documented, tested for these pairs only) | Batch07ClosureConcurrencyIT 13/13 |
| C03 revocation | VERIFIED: V20 `revoked_by` (email subject), V21 `revoked_by_user_id` (stable UUID), original timestamp+actor preserved on repeat, legacy NULL stays unknown (not back-filled), CHECK constraints reject actor on ACTIVE; `DEVICE_REVOKED` audit event only on the actual transition, same tx (`recordOnce`, id from device+REVOKED); repeat records nothing | Batch07AdmissionIT V20_*/V21_* (24/24), Wp1205AuditIT 17/17, DeviceApplicationServiceTest |
| C04 financial | **A7-0056 CLOSED**: `anActiveRefundClaimInStateBlocksTheGate[CLAIMED]` and `[UNCONFIRMED]` (real `payment_requests` rows; `RefundClaimGuardAdapter` active; hold blocks gate, no ACCEPTED; REJECTED releases → ACCEPTED). SUBMITTING/CONFIRMED/REJECTED + transfer/void/refund restrictions + event-cancellation exception already covered (PaymentRecoveryIT, Batch06LifecycleIT D15_*; not re-run this phase). D-15 untouched | Batch07ClosureConcurrencyIT |
| C05 history/auth | Reused: Batch07HttpIT 9/9 + `batch07-history.live.spec.mjs` 5/5 (2026-12-13; frontend not re-run: no frontend change) | prior evidence still applicable |
| C06 flaky | `TC_EVT_06_S1` = fixture defect (`OffsetDateTime.toString()` drops `:00`), reproduced deterministically; production unchanged; not re-run this phase | flaky-TC_EVT_06_S1-reproduction.txt |
| C07 hardware | A7-0090 and A7-0094 remain DEFERRED_HARDWARE (see procedure below) | — |
| C08 data/env | Not re-measured this phase; no migration applied to Development, no credential rotated, no data deleted. V20–V23 are **not applied** to the shared Dev DB. Rotation procedure (CLOSURE-11) pending Owner. | — |

### Audit compatibility (read-only verification, nothing in audit-contract/audit-service/relay/Kafka touched)
* Registration `DEVICE_REGISTERED` (same tx; key, hash, label never copied); revocation as above; admission: one event per new `checkin_records` row, same tx, id from record id (replay/lost race creates none); ACCEPTED = SUCCESS (mandatory, atomic with the admission decision, audit insert last statement, no business lock taken), DUPLICATE/REJECTED/unauthenticated = DENIED; idempotency conflict recorded durably in its own short tx and swallowed on failure so the 409 never changes.
* Audit/Kafka unavailable: Kafka is inert (`localhost:1`) in these ITs and admission still passes; the ledger is local, so relay failure cannot block admission. Source-ledger write failure for a *mandatory SUCCESS* rolls the tx back by design (AE-ADM-001) — an accepted design decision of SESSION-AUDIT, not a B07 defect; flagged here for TL.
* Observation for SESSION-AUDIT (no defect filed): device-authored events carry `AuditActor.device(deviceId)`; user actor id/email for revocation comes from `audit.currentActor()`.

### Hardware acceptance procedure (A7-0090, A7-0094)
1. A7-0090: on a physical phone (HTTPS demo per `scanner-lan-https-demo-vi.md`) open the scanner; deny camera permission → UI shows the camera-denied state and manual entry remains usable; revoke permission mid-session → same; device without camera → same. Record device model/browser/OS, screenshots with no QR/key visible.
2. A7-0094: second physical device on the LAN reaches only the three exposed routes through the proxy; every other path refused; no admin API reachable; record proxy log excerpt without tokens.
3. Owner/TL signs the result; until then both stay PASS_WITH_LIMITATION. Remove `%USERPROFILE%\.gate-keep-dev-tls` afterwards.

### Recommendation
**READY_FOR_FINAL_INTEGRATION_VERIFICATION** (proposed, not accepted). Conditions: integrated gate (WP12-10 full regression) on the merged tree incl. V20–V23; TL acceptance; Owner hardware sign-off for 2 assertions; Dev DB migration/credential actions authorised by Owner.

---

## 28. Technical Lead final ruling (2026-12-17)
Final status **ACCEPTED_WITH_DEFERRED_HARDWARE_VERIFICATION** (Development scope). Integration obligations satisfied by BATCH-12 WP12-10 (1159 tests, 0 failures), AUTH-3 deployment (smoke 74/74 incl. admission and revocation) and AUTH-6 cutover; see `final-report-vi.md` (last section) for the evidence table and sources. F7-12 and A7-0056 closed. A7-0090 / A7-0094 remain deferred physical-device verification (procedure in §27). No implementation reopened; no production change; no additional regression.
