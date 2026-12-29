# BATCH-08 Phase 03 prerequisites: rulings, GAP-1/GAP-2, state model, S0, decision packet, PoC readiness

Status: DOCUMENTATION ONLY. PoC execution is NOT activated. Production implementation is NOT_AUTHORIZED.
Nothing in this document was executed. No production source, migration, runtime service, database or B07 artifact was touched.

## 1. Technical Lead rulings recorded (mapped to existing IDs)

| Ruling | Decision ID | Recorded as |
|---|---|---|
| D-15 Option A for MVP, no new marker | D-B08-02 (and D-B08-22 marker stays deferred) | APPROVED_OPTION_A_FOR_MVP |
| Clock parameters 30 min / 2 s / 5 s / 30 s / 2 s, conditional W_max 60 min | D-B08-23, D-B08-24 | SET_FOR_POC_ONLY, no extra margins |
| Restart needs online recalibration | D-B08-37 | APPROVED_FOR_POC |
| Authority state model | D-B08-34 | APPROVED_WITH_CONDITIONS (section 4) |
| Rule S0 | D-B08-36 | APPROVED_WITH_CONDITIONS (section 5) |
| Technology baseline | D-B08-28, D-B08-29 | BASELINE_SET (section 7) |
| Key lifecycle | D-B08-30 | DIRECTION_SET (section 6) |
| CP-B08-01 / 02 / 03 / 04 | register `requirement-traceability.csv` | accepted clarification / direction accepted / under review / withdrawn |

No BA document was changed. CP-B08-03 (NFR-06 wording) is not applied.

## 2. GAP-1 disposition: ticket validity consistency (CLOSED with source evidence)

Question: can `tickets.valid_from` diverge from `ticket_types.valid_from` after issuance, so that D-15 (which reads `ticket_types.valid_from`) misjudges?

Evidence (read-only inspection of the working tree at HEAD 01ad01f):
- The only HTTP surface on ticket types is create and list (`TicketTypeController`: `POST` and `GET` on `/api/event/{eventId}/ticket-types`). `TicketTypeApplicationService` has only `createTicketType` and `listTicketTypesForEvent`. There is no update endpoint.
- `ticketTypeRepositoryPort.save` is called in `CancelReservationApplicationService`, `ConfirmReservationApplicationService`, `InviteGuestsApplicationService`, `ReserveTicketApplicationService` (availability counters) and `TicketTypeApplicationService` (create). No caller of `setValidFrom` or `setValidUntil` exists.
- No `UPDATE ticket_types` or `UPDATE tickets ... valid_from` exists in main source, scripts or Flyway migrations. Migrations touching the table: V14 (CHECK `valid_until > valid_from`) and V9 (price copy).
- Ticket `valid_from` is copied from the type at reserve time (`ReserveTicketApplicationService:175`), at invite time in the same transaction (`InviteGuestsApplicationService:96-101`), and from the old ticket on transfer (`TransferTicketApplicationService:127,139`). The QR `vf` claim is taken from the ticket.

Conclusion: no application path can make the two values diverge today. Residual risks are direct SQL, seed scripts and a future update endpoint. Limits: this is static inspection. It is not proof about live data and no database was queried.

Proposed regression tests (not executed): TC-B08-P2-FIN-06 plus
1. an architecture/static test that no code outside create calls `TicketType.setValidFrom/setValidUntil`;
2. an integration test running reserve, cancel, confirm, invite and transfer and asserting `tickets.valid_from = ticket_types.valid_from`;
3. an operator preflight query (read-only, to be run by whoever owns the target database): `SELECT count(*) FROM tickets t JOIN ticket_types tt USING (ticket_type_id) WHERE t.valid_from <> tt.valid_from`.

If a validity-edit endpoint is ever added, D-15 must move to `tickets.valid_from` or the edit must be refused once tickets exist. Owner of that hardening is still open (D-B08-38, XB-B08-P2C-01); no code change is requested now.

## 3. GAP-2 (P0) locking design: refund claim vs offline designation and snapshot

### 3.1 Existing mechanisms (verified by reading)
- Hierarchy: L0 waitlist, A account, **G event admission gate** (advisory lock, namespace `0x0B03_0001`, shared or exclusive, mode `ticketing.catalog.event-admission-gate`), L1 event row, L2 reservation anchor, L5 payment, L3 ticket type, L4 coupon, L6 ticket, then B07 L7 `checkin_devices`.
- `EventRepositoryAdapter.lockShared` = G shared then L1 `FOR SHARE`; `lockForLifecycle` = G exclusive then L1.
- Refund claim (`PaymentRefundApplicationService.claim`) takes L2, L5, then for voluntary kind calls `usageEstablishable` (a read with no lock), then L6 per ticket (`voidIfUnused`). **It takes neither G nor L1.** Transfer takes G shared (`lockShared`, line 69) but the manual void and refund claim do not. Device registration and designation currently take no gate.

### 3.2 The race
Claim C reads `usageEstablishable` = true (no device row yet). Designation D commits a device row and a snapshot that does not contain C's hold. C then commits its hold. An offline device now holds a snapshot that admits a ticket whose voluntary refund is in flight. The same exposure exists for transfer and manual void.

### 3.3 Proposed design (reuses G; no new lock level)
- **Designation activation and snapshot generation** run in one transaction taking G **exclusive**, then L1 (the same pattern as event cancellation), then the designation row (L7 level). Inside it: refuse when any voluntary refund hold (CLAIMED or UNCONFIRMED), pending transfer or manual void exists for the event; build the snapshot from the committed hold, voided and non-ISSUED state read after G is held.
- **Voluntary refund claim, transfer, manual void** take G **shared** first (the existing `lockShared` pattern, order G, L1, L2, L5, L6), then run the unchanged D-15 check and hold. Event-cancellation and unfulfilled-obligation refund kinds keep their exception and still may take G shared; they never wait on a designation (cancellation already takes G exclusive and runs ahead of designation).
- Fail closed: if the gate mode is `off`, designation activation is refused.
- Order stays G, L1, L2, L5, L6, L7; no inversion of the approved hierarchy.

Consequence: C and D serialise. Either D commits first (C then sees the device row and refuses voluntary refund) or C commits first (D sees the hold and refuses or includes it in the snapshot).

### 3.4 Approval required
Adding G shared to the claim and manual-void paths changes accepted B06 payment/ticket code and the claim's lock footprint; it needs Technical Lead approval and B07 acceptance (D-B08-18 stays OPEN until then). Alternatives rejected: designate-then-snapshot ordering alone (still races), per-ticket L6 over all event tickets (heavy, deadlock-prone), re-check inside `voidIfUnused` (still races).

### 3.5 Deterministic test design (TC-B08-S21 revised, TC-B08-P2-FIN-04, PoC-10)
Use latches or advisory-lock handshakes, not sleeps; where randomised, N at least 25 and always both orders.
1. D first: D holds G exclusive, C starts, blocks on G shared, D commits, C proceeds and is refused (voluntary).
2. C first: C holds G shared after reading, D starts, blocks, C commits hold, D proceeds; snapshot includes the held ticket or D is refused.
3. Concurrent transfer vs D, and manual void vs D, both orders.
4. Rollback: C rolls back after D committed; D rolls back after C committed; no hold or snapshot residue; locks released.
5. Authority grant vs financial protection; snapshot generation vs financial protection.
6. Cancellation refund exception still succeeds when a designation exists.
7. Gate mode `off` refuses designation.
Assertions: no ticket both refund-held and present as admissible in a snapshot; no deadlock (lock timeout fails the test); exactly one winner per pair.
MOCK/FREE scope does not weaken any of these.

## 4. D-B08-34 authority state model (APPROVED_WITH_CONDITIONS)

State names: `GRANTED`, `ACTIVE`, `REVOKED`, `EXPIRED`, `CLOSED`. Resolution: `UNRESOLVED`, `RECONCILED`, `CESSATION`. One designation per event with state other than CLOSED (partial unique index, as in doc 31). GRANTED/ACTIVE/REVOKED/EXPIRED imply UNRESOLVED; CLOSED implies RECONCILED or CESSATION.

Valid transitions:
- none to GRANTED (designate; section 3.3 conditions).
- GRANTED to ACTIVE (certificate and snapshot delivered and acknowledged by the device).
- GRANTED or ACTIVE to REVOKED (explicit revoke, device revoke).
- GRANTED or ACTIVE to EXPIRED (window or lease end).
- REVOKED or EXPIRED to CLOSED with RECONCILED (closing synchronisation, evidence E1) or CESSATION (operator cessation, evidence E2).

Forbidden: any transition out of CLOSED; ACTIVE to GRANTED; REVOKED to EXPIRED or back; EXPIRED or REVOKED to ACTIVE; CLOSED without E1 or E2; changing resolution outside the move to CLOSED; closing straight from GRANTED/ACTIVE.

Handover to a new device: only when no non-CLOSED designation exists for the event; the new designation increments the authority epoch (fencing token).
Admission conditions: state ACTIVE, epoch matches, inside the offline window, clock uncertainty at most 5 s, credential and snapshot valid, device not revoked.
Resolution conditions: RECONCILED needs all pending observations acknowledged per item; CESSATION needs the E2 record.
Financial implications: CESSATION is not proof the tickets were unused. D-15 stays Option A: a device row for the event keeps voluntary refund, transfer and manual void closed; absence of an ACCEPTED record is not non-use. Closure, revocation, expiry and designation removal must never weaken D-15 (test TC-B08-P2-FIN-02).
Legacy compatibility: Phase 01 names map TERMINATING to REVOKED or EXPIRED with UNRESOLVED, CLOSED_SYNCED to CLOSED with RECONCILED, CLOSED_CESSATION to CLOSED with CESSATION. The mapping is a renaming only; semantics are those of doc 31 section 4, with no BA semantic change. Anything the BA text does not already support stays pending CP-B08-02.

## 5. Rule S0 (APPROVED_WITH_CONDITIONS)
- Only an observation whose local decision is PROVISIONAL_ADMIT enters the authoritative Admission Engine. The client-supplied decision is not sufficient: the server still checks authority, credential, payload, ticket, event, financial state and idempotency.
- All other observations go to a durable observation/audit path and are never silently discarded.
- Per-item acknowledgement is returned only after durable processing of that item.
- V19 global request identity and authentication-before-replay are preserved.
- `ackedThroughSeq` is derived and is never permission to delete an unacknowledged observation.
- The audit path depends on F7-12 (durable revocation audit, OPEN_DECISION_GATE in B07).

## 6. Clock and key rulings
Clock (PoC only): offline window 30 min; initial uncertainty 2 s; max 5 s; calibration every 30 s; discontinuity threshold 2 s; conditional maximum 60 min; no further margins; no claim of defeating a malicious device. After an offline browser restart no new provisional admission until online calibration; pending observations and queue are preserved. PoC-06/09 must characterise sleep, rollback, jump, suspension, restart and calibration loss.
Keys: keep RS256; explicit kid verification; legacy QR compatibility; historic public keys verify-only; unknown kid rejected; signed trust bundle with expiry and a trust bootstrap; a bundle is never trusted merely because it carries a self-declared signing key; no KMS, automatic rotation or device observation signatures (D-B08-07 stays deferred). The server verifier currently ignores kid (single key), so the explicit-kid change is a future production change, not authorised now.

## 7. Technology
Allowed baseline: native Service Worker, IndexedDB, Web Crypto, existing React, Vite and jsQR. Conditional (feature-detected, with explicit unsupported-platform behaviour): Web Locks, BroadcastChannel, StorageManager. Deferred: Dexie, Workbox, vite-plugin-pwa, Background Sync, device observation signatures. No new JavaScript or Java dependency in wave 1. Compatibility claims remain unverified until a PoC proves them. Playwright browser download is authorised only after execution is activated, using the existing locked version; `package.json` and lockfiles must not change; record version, engine, OS, install result and limitations. Desktop browsers do not verify physical Android or iOS behaviour.

## 8. Decision packet (only PoC- or implementation-blocking, still open)

| ID | Original question | Recommended disposition |
|---|---|---|
| D-B08-18 | Serialise certificate/snapshot issuance vs refund/transfer/void (CR8-04) | Adopt section 3.3 after B07 acceptance; TL approves touching claim and manual-void lock footprint |
| D-B08-25 | Refuse the whole batch from a revoked device (keep items), or process per item as DEVICE_REVOKED | A: refuse batch, keep items (blocks TC-B08-P2-SYN-07, S33) |
| D-B08-31 | Venue NAT rate limit | exact sync/heartbeat paths; trust-forwarded-for; optional item-weighted budget (PoC-08, not wave 1) |
| D-B08-32 | Provenance passthrough in the engine port | extend port with optional metadata, no outcome branching (touches B07 code) |
| D-B08-33 | D-15 early-activation margin (GAP-3) | Under Option A, none now; revisit only if a later D-15 refinement is authorised |
| D-B08-35 | Lease/heartbeat endpoint | new additive endpoint (shared API contract; blocks TC-B08-P2-CLK-08) |
| D-B08-38 | Owner of GAP-1 hardening | register XB-B08-P2C-01 as B06 follow-up (no code change now) |
| D-B08-06 | Certificate signing key dedicated vs QR key | dedicated key (needs config/volume approval) |
| D-B08-26, D-B08-27 | Queue cap; NFR-06 wording | cap at an operationally sized value after PoC-02; NFR-06 per CP-B08-03 review |

Not blocking the PoC wave: D-B08-26, 27, 31, 32, 33, 38. Blocking the PoC wave: D-B08-18 (PoC-10 harness shape), D-B08-25 (PoC-05 revoked-device cases), D-B08-35 (CLK-08 only).

## 9. First-wave PoC readiness (PoC-01, 02, 04, 05, 09, 10)
Plan file: `docs/qa/batch-08/poc-plan.json` (status PROPOSED_NOT_AUTHORISED, nothing executed).
- PoC-01 Web Crypto verification and bundle JWS: matches the cryptography/trust-bundle capability.
- PoC-02 IndexedDB atomic admission and crash recovery: matches atomic persistence.
- PoC-04 Web Locks and unique-constraint multi-tab: matches multi-tab correctness, not a lifecycle check.
- PoC-05 sync under loss, duplicates, gaps, partial failure (isolated PostgreSQL): matches synchronisation reliability; revoked-device cases wait for D-B08-25.
- PoC-09 clock estimator characterisation: matches clock uncertainty; restart/sleep detail belongs to PoC-06, which is not in wave 1.
- PoC-10 refund claim vs designation/snapshot (isolated PostgreSQL): matches financial concurrency; its harness must copy the section 3 order and is gated by D-B08-18.

**Discrepancy:** no listed PoC covers the Service Worker install/update/offline-app-shell lifecycle, which the ruling names as the offline application lifecycle capability. PoC-04 (locking) and PoC-06 (restart, sleep) do not cover it. I stopped there; a new PoC definition needs TL approval and was not added. Also, PoC-01/02/09 plans declare a Testcontainers PostgreSQL isolation line copied across all PoCs although they are browser-only; that line should be trimmed when the plan is reviewed.
Other facts: Playwright browser binaries are not installed (download authorised only after activation); no scratch location outside production trees has been named yet; PoC-03 (Dexie) deferred.

## 10. B07 dependency status
`docs/qa/batch-07/progress.json` reads `IMPLEMENTED_PENDING_TECHNICAL_LEAD_REVIEW` (updated 2026-12-13; 58 PASS and 3 PASS_WITH_LIMITATION recorded there, F7-12 OPEN_DECISION_GATE, V19 created). No Technical Lead acceptance is recorded, B07 changes are uncommitted and untagged, and no `batch-07` tag exists. Gate (1) is therefore not met and PoC execution stays inactive. Not re-verified here: B07 test results (not rerun).
