# 09 - B06 Ticket and Issuance Review

Scope: ticket issuance, payment-to-ticket flow, outbox/Kafka, idempotency, signed QR, status, lineage, transfer, old-QR invalidation, admin VOID, non-financial disposition, refund protection, admission history, D-15, V18, test isolation, anomalies, B07/B08 handoff. Evidence: HEAD source (accepted B06), `docs/qa/batch-06`, `docs/design/batch-06`. B07 working-tree changes are excluded.

## 1. Result in one paragraph
B06 is internally consistent and independent of the payment provider. Every ticket behaviour it accepted works the same for MOCK and FREE payments, because tickets are issued from the `payment-completed` outbox event, not from provider details. The MOCK-only decision changes nothing in B06 acceptance. B06's remaining obligations are handoffs to B07, B08, B11 and B12.

## 2. Accepted ticket behaviour to preserve

| Area | Accepted fact | Source |
|---|---|---|
| Statuses | `RESERVED, ISSUED, CANCELLED, VOID, REFUNDED, TRANSFERRED`. **No `USED`/`CHECKED_IN` enum**; admission usage is an authoritative `checkin_records` concern. `ISSUED` is the only check-in-eligible state | `TicketStatus.java`; B06 `06-Ticket-State-Machine.md` |
| Issuance | `payment-completed` outbox event -> `PaymentEventListener` -> `ConfirmReservation`: all RESERVED tickets -> ISSUED, quota reserved->issued, QR signed; idempotent under redelivery; recovery job every 60 s | `Batch06MessagingIT` (5, real Kafka), `ReservationPaymentFlowIT` |
| Signed QR | RS256 (`TicketQrSigner`, `RsaKeyProvider`), JWKS endpoint, claims carry opaque ids and times only; private key path configured, key file git-ignored | `TC_QR_01...`, `RsaKeyProviderTest` |
| Lineage (V18) | `root_ticket_id`, `transferred_from`, `transfer_count` 0..2 CHECK, one replacement per parent, trigger for cross-row rules, preflight guards that abort the migration on legacy inconsistencies | `V18__ticket_lineage_integrity.sql`; `MigrationV18LineageIT` |
| Transfer | max two transfers; allowed while `now < startsAt - 60 min` (F6-01 equality fixed); refused for cancelled events (F6-02), during active refund claims (F6-11), for non-ISSUED; old ticket becomes TRANSFERRED and its QR is refused | `Batch06LifecycleIT`, `Batch06ClosureIT#TC_TKT_05_S4` |
| Old QR invalidation | `voided_tickets` deny list read by admission; transferred/void/refunded tickets are refused online | `CheckinRecordRepositoryAdapter.tryAccept` |
| Admin VOID | only from ISSUED; takes the L2 + ticket + advisory scan lock; no refund implied | F6-04 |
| `REFUNDED` | only with confirmed money; manual `PATCH status=REFUNDED` removed (F6-03, P0) | `Batch06ClosureIT` |
| Non-financial disposition | event cancellation with MOCK COMPLETED opens a `CAPTURE_ON_CANCELLED_EVENT_ISSUED` case that closes `NON_FINANCIAL_CLOSE`; FREE/GUEST never produce a refund transaction | F6-09; `09-Refund-and-Financial-Safety.md` |
| Refund protection | lineage-aware guard (transferred tickets are not refundable), active claim blocks transfer and scan, 24 h cutoff `now.isAfter(start-24h)` | `PaymentRefundBoundaryTest` (12) |
| Online admission | refuses tickets of CANCELLED events (F6-08) | `Batch06LifecycleIT` |
| Historical admission | check-in history is the authority for "used" | D-15 handoff to B08 |

## 3. MOCK/FREE are not real refunds
* A MOCK or FREE payment never creates a refund id, a provider command or a REFUNDED payment. The refund route refuses non-VNPAY providers (409/403 per AC-PAY-07-02); event-cancellation closes the obligation as `NON_FINANCIAL_CLOSE`; an admin who voids a ticket gets status VOID, "the only honest label" (B06 `09-...md`).
* UI and notification text must not promise money back for MOCK/FREE (XC-23, B13).
* A MOCK-only release makes real `REFUNDED` reachable only through the simulator or the historical record.

## 4. D-15 offline uncertainty
Unchanged and still open for B08: a voluntary refund is refused while an ACTIVE event-scoped designated device exists and the ticket's validity window is open; revoking the device, window end or elapsed time never lifts it (offline scans may be unsynchronised). With refund submission disabled this cannot affect the release; it is a **blocker before any real refund** (G5-C) and a B08 deliverable (per-device sync watermark, XB-B08-01/02).

## 5. V18 and test environment isolation
* V18 applied to the Development database (Flyway 18 clean, post-V18 checks in `evidence/`), forward-only, no row deleted.
* P0 incident F6-12: 11 `@SpringBootTest` classes without a Kafka container relayed outbox events to the dev broker; fixed by test properties/support (`499480e`); isolation diffs before/after the final regression are empty (`isolation-diff-final-closure.txt`). B07 tests must keep the isolation (the working tree adds `Batch07*IT` classes; they were not evaluated here).

## 6. Historical anomalies (E)
See `10-Cross-Domain-Integrity.md` section 6 and obligation XC-13.

## 7. Defects and open items inside B06
| Id | Item | Disposition |
|---|---|---|
| TC-ND-05 | notification-delivery assertion deferred | approved deferral to B11 (recorded against XB-B11-01) |
| TC-TKT-08-S1 / OI-B06-05 / F-12 | no alert when payment completed but tickets unissued > 5 min | supplementary GAP -> B12 |
| OI-B06-07 / XC-14 | QR credential persists in terminal ticket rows, outbox events and email deliveries (B06 states 30 days after publish in the issue text and 7 days in its resolution text - inconsistent; B12 settles) | redaction decision B12 |
| OI-B06-01/02 | 274 orphan voided rows, 8 orphan check-ins | preserved; B12 |
| F-10 | B07 changed 5 assertions of `Batch06LifecycleIT` (`TICKET_VOIDED` -> `EVENT_CANCELLED`) | B07 gate must justify |

No P0/P1 defect remains open in B06 acceptance evidence. This review did not re-run B06's 803 tests.

## 8. Handoffs (from `cross-batch-obligations.csv` of B06, verified present)
| Id | To | Content |
|---|---|---|
| XB-B07-01 | B07 | gate refuses scans while a refund claim is active |
| XB-B07-02 | B07 | gate refuses tickets of CANCELLED events (minimum guard exists in B06) |
| XB-B08-01/02 | B08 | per-device sync watermark; revocation = unknown until sync |
| XB-B11-01 | B11 | report semantics (see F-04: needs MOCK-only decision) |
| XB-B12-01 | B12 | OSIV pre-lock load audit of new paths |
| XB-B14-01 | B14 | route-policy matrix |
| XB-B06-ISO-01 | B12 | historical anomaly remediation |

## 9. Verdict on reopening B06
Not required. B06 did not depend on external payment evidence (it used B05's MOCK/FREE state and signed simulator for refund-claim behaviour), so the Owner's decision does not invalidate any B06 assertion.
