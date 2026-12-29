# 32 - Financial Safety and Offline Uncertainty (P02-C02, D-B08-22, CP-B08-01 revision)

Status: PROPOSED for TL review. Nothing executed. Canonical BA not modified. Evidence tags: `SRC` = source read in this phase (path:line), `BA` = canonical BA text, `DOC` = accepted design document, `INFER` = my inference, `UNVERIFIED`.

## 1. TL direction recorded

TL approved the **fail-closed financial-safety direction**: absence of an authoritative ACCEPTED row does not prove a ticket was not physically used during offline operation; B06 D-15 is preserved; unresolved offline authority or unresolved admission evidence must prevent an unsafe unused-ticket refund decision; canonical cancellation and unfulfilled-obligation refund exceptions are preserved; device observations are never silently turned into authoritative ACCEPTED.

## 2. Correction of my Phase 02 claim (important)

Doc 23 section 4 (CP-B08-01), doc 24 table 4.1 row 3 and doc 28 section 4 (R-FIN-01) stated that after an offline admission ending `EXPIRED_WINDOW` "the ticket remains `ISSUED` and refundable". **That statement is withdrawn as inaccurate for voluntary refund, transfer and VOID**, because I had not read the refund and transfer call sites. The verified answer to "is the reported vulnerability already prevented by D-15?" is:

**Prevented in the current implementation for voluntary refund, transfer and manual void, for every event that has any event-scoped device row. Not prevented in three narrower situations (section 5), none of which is "an EXPIRED_WINDOW ticket is refundable".**

### Evidence
| # | Evidence | Source |
|---|---|---|
| E-1 | Voluntary refund claim: `eligibleKind` returns `VOLUNTARY` for a COMPLETED VNPAY payment of a non-cancelled event; then `claim` refuses it when `!ticketUsage.usageEstablishable(issuedTicketIds)` with the message "Offline gate admission may still be in progress ... refund is refused for now" | SRC `payment/application/service/PaymentRefundApplicationService.java:164-167`, `:204-226` |
| E-2 | `usageEstablishable` is false when, for any listed ticket, `ticket_types.valid_from <= now()` **and** a `checkin_devices` row with `event_id = ticket.event_id` exists (any status, ever). It reads no `checkin_records`, no device status, no sync state, no outcome | SRC `checkin/infrastructure/persistence/TicketUsageAdapter.java:57-81` (SQL at ~64-69) |
| E-3 | Therefore an `EXPIRED_WINDOW`, `DUPLICATE`, or missing observation after a local admission cannot change refund eligibility: the predicate does not depend on outcomes | INFER from E-2 |
| E-4 | Voluntary refunds are also closed 24 h before `startsAt`; any `TRANSFERRED` ticket anywhere in the order blocks voluntary refund (DEC-B06-05 lineage clause) | SRC `PaymentRefundApplicationService.java:220-226` |
| E-5 | Transfer and manual VOID both call `hasAcceptedAdmission` **and** `usageEstablishable` before `voidIfUnused` | SRC `catalog/application/service/TransferTicketApplicationService.java:105-113`, `VoidTicketApplicationService.java:67-74` |
| E-6 | `EVENT_CANCELLATION` and `CAPTURED_UNFULFILLED` kinds skip the usage check by design (cancellation holds tickets unconditionally; unfulfilled has no ticket) | SRC `PaymentRefundApplicationService.java:169-171, 211-219` |
| E-7 | B06 tests: `Batch06LifecycleIT#D15_offlineUsageUncertaintyIsConservative`, `Batch06ClosureIT#TC_D15_06_aRevokedDeviceReplacedByAnActiveOneStillBlocksBecauseTheRevocationProvesNothing` exist (names only; **not executed by me**) | SRC test files |
| E-8 | BA/PD: PD-03 (cancelled event: refund exception; offline not used if staff knows cancellation), PD-12 (ADMIN refund workflow, provider-confirmed full refund), PD-04/05, BRule-012 | BA `docs/ba/20-Policy-Decisions.md` |
| E-9 | B06 DEC-B06-10: "Keep conservative guard; BATCH-08 supplies synchronisation evidence"; "Do not weaken the guard" | DOC `docs/design/batch-06/18-Decision-Register.md` |
| E-10 | Release scope is MOCK/FREE only; `eligibleKind` refuses any non-VNPAY refund ("MOCK and FREE payments have no provider capture") so the VNPay voluntary-refund exposure is **latent** in the MOCK/FREE release, while the transfer/void guards stay live | SRC `PaymentRefundApplicationService.java:205-207`; memory `project-mock-only-release-decision` |

## 3. Financial-safety invariant (proposed, TL to approve)

> **INV-FIN-1 (fail-closed usage evidence).** A decision that depends on "this ticket was not used to enter" (voluntary unused-ticket refund, voluntary transfer, `voidIfUnused`-based hold for a voluntary refund) is permitted **only if** (a) no authoritative `ACCEPTED` row exists for the ticket **and** (b) usage is *establishable*: for the ticket's event no offline authority exists that is not provably **RECONCILED** with respect to that ticket.
>
> **INV-FIN-2 (no silent promotion).** A device observation or a local PROVISIONAL decision is never written as, counted as, or displayed as authoritative `ACCEPTED`. Authoritative state changes only through the B07 Admission Engine.
>
> **INV-FIN-3 (evidence classes).** Revocation, expiry, silence, validity-window end, elapsed time, queue absence, storage loss and device loss are **not** evidence of non-use. Only a **RECONCILED** closure (every sequence 1..chainHead received with a terminal server outcome, chain verified) is evidence, and it is evidence about *the observations that were received*, not about observations that may never have been created.
>
> **INV-FIN-4 (exceptions preserved).** Event cancellation refunds and captured-but-unfulfilled refunds remain exempt from INV-FIN-1 exactly as in the current code and BA.

Because INV-FIN-3 means a loss-type closure (CESSATION) can never prove non-use, **D-15 is not relaxed by B08 closure of any kind in the baseline**. Option B of D-B08-02 (relax per authority on reconciliation) is retained only as a future, separately approved refinement that would additionally require per-ticket observation evidence (section 6) and A7-0056 confirmed.

## 4. Scenario analysis (current behaviour, required B08 behaviour, gap)

`D-15 today` = verified behaviour of `usageEstablishable` (E-2). `Gap` = difference between D-15 today and INV-FIN-1..4.

| # | Scenario | D-15 today (voluntary refund / transfer / void) | Required B08 behaviour | Gap? |
|---|---|---|---|---|
| S-1 | Active offline authority | Blocked once `valid_from <= now` (device row exists) | unchanged; designation never relaxes | none |
| S-2 | REVOKED, unresolved | Blocked (device row persists, revocation is not evidence) | resolution stays UNRESOLVED; blocked | none |
| S-3 | EXPIRED, unresolved | Blocked (expiry is not evidence) | blocked | none |
| S-4 | Missing queue (device never syncs, queue empty on server) | Blocked | blocked; reconcile only by E1; else cessation = still blocked | none |
| S-5 | Lost device | Blocked | CESSATION closes handover only; usage stays non-establishable | none |
| S-6 | Browser storage eviction / cleared | Blocked | detection by next contact; CESSATION; still blocked | none |
| S-7 | Local PROVISIONAL admission, synced `ACCEPTED` | `hasAcceptedAdmission` true => void/transfer refused; voluntary refund blocked | unchanged | none |
| S-8 | Local PROVISIONAL admission, late sync `EXPIRED_WINDOW` / `EVENT_NOT_ACTIVE` | Blocked (E-3) | unchanged; record observation provenance for staff; **no marker needed while D-15 is unrelaxed** | none (CP-B08-01 as drafted overstated) |
| S-9 | Local admission, sync `DUPLICATE` | Blocked; a prior ACCEPTED exists anyway | unchanged | none |
| S-10 | CLAIMED / UNCONFIRMED voluntary refund | Impossible when an event-scoped device exists (E-1). If no device row existed at claim time, the hold row blocks the gate online | **Designation must not be creatable while any voluntary claim is CLAIMED or UNCONFIRMED for a ticket of the event, and the snapshot must include the hold** (see GAP-2) | **GAP-2** |
| S-11 | CLAIMED/UNCONFIRMED `EVENT_CANCELLATION` | Hold placed unconditionally; entry after cancellation is conflict `EVENT_CANCELLED`/`TICKET_VOIDED` | BA exception preserved; staff warning | none (BA-approved) |
| S-12 | Ticket lineage (transfer chain) | Any TRANSFERRED ticket in the order blocks voluntary refund; transfer needs `usageEstablishable` | unchanged. A single QR-per-ticket means each ticket id has its own observations; reconciliation per ticket id | none for current rules |
| S-13 | Multiple allowed entries (`me > 1`) | `hasAcceptedAdmission` = any ACCEPTED row; `usageEstablishable` independent of count | observations count locally per device only; server assigns entry numbers; any observation = used | none |
| S-14 | Event-scoped device registered **after** `valid_from` and refund already claimed | Claim passed because no device row yet | see GAP-2 | **GAP-2** |
| S-15 | Ticket `valid_from` (tickets table, baked in QR) differs from `ticket_types.valid_from` used by D-15 | D-15 uses `ticket_types.valid_from`; gate uses ticket/QR `vf` | predicate should use the ticket's own `valid_from` | **GAP-1** (conditional) |
| S-16 | Device clock fabricated early (admits before `vf`) | D-15 false before type `valid_from`; voluntary refund passes pre-opening | see GAP-3; mitigation by clock rule and optional margin | **GAP-3** (residual) |

## 5. Genuine gaps found

| ID | Gap | Why it is real | Severity | Owner | Proposal |
|---|---|---|---|---|---|
| **GAP-1** | D-15 keys on `ticket_types.valid_from` (current), while admission keys on the ticket's `valid_from` copied at reservation and baked into the QR (`ConfirmReservationApplicationService.issueOne`, `schema V1`). The two are equal unless a ticket type's validity is mutated after tickets exist; I found no update path in the `*TicketType*` services by grep, but did not prove none exists. **UNVERIFIED** | Admission can open at ticket `vf` earlier than the type's value | Low, conditional | B06 area (TicketUsageAdapter); not B08-scope | Record as B06/B07 hardening obligation XB-B08-P2C-01: evaluate on `tickets.valid_from`; add a test that fails if type validity can be shifted |
| **GAP-2** | `usageEstablishable` is read-only and takes no lock; refund claim and device registration/designation/snapshot issuance are not serialised. A claim can pass E-1 just before a device row commits, and the hold may be created after the offline snapshot was built | Race between voluntary refund claim and offline provisioning (Phase 01 CR8-04, D-B08-18) | Medium for VNPay path (latent while MOCK/FREE) | B08 (designation/snapshot) | Designation and snapshot issuance run inside one transaction that (i) takes the event admission gate in a mode that orders against refund claims and transfers (position to be derived after B07 acceptance, **not assumed**), (ii) refuses while any CLAIMED/UNCONFIRMED voluntary hold exists for the event, (iii) puts every current `voided_tickets` row and refund hold into the snapshot. Test: TC-B08-S21 (existing) strengthened, plus `TC-B08-P2-FIN-04` |
| **GAP-3** | A device with a falsified clock can physically admit before the server-side `valid_from`, when D-15 is not yet active | Clock is client-controlled | Low | B08 | The client rule in doc 33 (admission only if the whole uncertainty interval is inside the window, time anchored on server calibration, wall-clock discontinuity => stop) bounds an **honest** device. For a malicious device only a server margin helps: optionally treat D-15 as active from `valid_from - maxOfflineWindow` for events with an offline-capable device. Needs TL decision (D-B08-33) because it changes B06 behaviour |

`A7-0056` (CLAIMED/UNCONFIRMED safety assertion) remains outstanding; nothing in this document upgrades it.

## 6. Local permission to enter and eligibility (answers the TL question)

"Evidence of local permission to enter" means a local PROVISIONAL_ADMIT observation. Its effect on voluntary unused-ticket refund eligibility:

1. **Baseline (recommended, no BA change):** it has **no direct effect** because D-15 already fails closed for the whole event. Observations are stored with provenance for staff and reporting.
2. **If D-15 is later refined (D-B08-02 option B):** per-ticket evidence becomes necessary. Rule: usage is establishable for ticket T only if all designations of the event are RECONCILED **and** no observation row (any server outcome, including `EXPIRED_WINDOW`, `EVENT_NOT_ACTIVE`, `DUPLICATE`, `TICKET_VOIDED`) references T with local decision PROVISIONAL_ADMIT. This uses a **non-authoritative observed-entry marker** that is read **only** by financial guards. It never counts toward `entry_no`, `acceptedCount`, unique attendees or stats. That is the substance of the earlier CP-B08-01, narrowed.
3. Loss closures (CESSATION) never produce establishable usage (INV-FIN-3).

## 7. CP-B08-01 revision

See doc 31 section 5 for the full template. Summary of the revision: **downgraded from "genuine gap" to "clarification + future-gated mechanism"**:
- Clarify (BA text change optional, not required for the baseline) that device observations and unresolved offline authority are inputs to usage-evidence decisions and never to admission counts.
- Defer the observed-entry marker to the D-15 refinement (not part of the MVP slice).
- Add GAP-1/GAP-2/GAP-3 as obligations; GAP-2 is B08-owned.

## 8. Required tests (all NOT_EXECUTED; added to the delta in doc 34)

`TC-B08-P2-FIN-01..07`: unchanged refund block after EXPIRED_WINDOW / DUPLICATE / revoked / expired / lost-device / eviction; transfer and void guards; cancellation exception intact; GAP-2 race in both orders; GAP-1 mutation test (if a validity edit path exists); no financial fixture touches protected VNPay history.
