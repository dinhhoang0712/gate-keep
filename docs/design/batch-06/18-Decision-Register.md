# 18 - Decision Register (for Technical Lead)

None of these is self-approved.

| ID | Topic | Evidence | Options | Recommendation |
|---|---|---|---|---|
| DEC-B06-01 | Scope of BATCH-06 FR/AC | No canonical document assigns FRs to batches (BATCH-05 design 00-Scope notes the same caveat). | A) PRIMARY = FR-TKT-01..08 (25 AC), SHARED = FR-PAY-07 (3 AC, B05-owned) as refund/lifecycle regression, CONTEXT = FR-CHK-04/05/09, FR-EVT-10, FR-PAY-10.  B) TKT-03..07 only (15 AC), leave issuance/recovery to B04/B05.  C) Include PAY-07 as PRIMARY. | A: TKT-01/02/08 are issuance/recovery halves of the payment->ticket chain whose lifecycle half is B06; PAY-07 stays B05-owned but its lineage guard is B06 (XB-B06-01). |
| DEC-B06-02 | Transfer cutoff boundary | PD-06 'now < startsAt-60min'; AC-TKT-05-02 'now = startsAt-60min -> 409'. | A) Fix comparator to reject at equality (canonical). B) Keep current. | A. Canonical text is explicit. |
| DEC-B06-03 | Transfer after event cancellation | PD-06 'event not cancelled'; code does not check. | A) Reject with 409. B) Allow. | A. |
| DEC-B06-04 | Manual REFUNDED status | AC-TKT-06-03; PD-12. | A) Keep PATCH accepting REFUNDED only when payment.status=REFUNDED (provider-confirmed) else 409. B) Remove REFUNDED from PATCH (VOID only; REFUNDED written by refund flow). C) Keep as is. | B (clearer; contract narrowing needs approval). A is the compatible fallback. |
| DEC-B06-05 | Voluntary refund of an order with transferred tickets / refund recipient | D-15 text says lineage/transfer blocks voluntary refund; code allows. BA PAY-07 silent about recipient. Original payment owner = payer. | A) Block voluntary refund once any ticket of the order has been transferred (literal D-15); event-cancellation and captured-unfulfilled refunds still allowed. B) Allow, refund payer, void current ticket (current behaviour). C) Allow only if recipient consents (new capability). | A until a business rule for payer-vs-holder is approved. Never assume holder = refund recipient. |
| DEC-B06-06 | Voiding a ticket that was already admitted | BA FR-TKT-06 silent. | A) Refuse VOID of an admitted ticket. B) Allow with audit.  | A for organizer; B only for ADMIN with reason (fraud after entry). |
| DEC-B06-07 | Lineage model hardening (V18) | F6-06. | A) App-only (status quo). B) Minimal V18: root_ticket_id + UNIQUE(transferred_from) partial + CHECKs. C) Separate ticket_transfers history table. | B now (0 TRANSFER rows, trivially compatible); C only if audit history requirement is approved. |
| DEC-B06-08 | Server-side QR eligibility projection | F6-05. | A) Additive DTO fields + null qrPayload when not usable. B) New endpoint. C) Leave to client. | A. |
| DEC-B06-09 | MOCK/FREE ticket disposition on event cancellation | F6-09; PD-03 no bulk commands. | A) Per-ticket (or per-order) ADMIN VOID with reason, closing the financial case NON_FINANCIAL_CLOSE. B) Automatic bulk void on cancel. | A. B forbidden by PD-03 intent. |
| DEC-B06-10 | D-15 refinement boundary | D-15 mandatory correction before G5-C. | A) Keep conservative guard; BATCH-08 supplies synchronisation evidence (sync watermark per device). B) Implement partial offline evidence in B06. | A. Do not weaken the guard; register BATCH-08 dependencies. |
| DEC-B06-11 | Recipient policy | PD-06; OI-B06-06. | A) No extra policy (email valid, != owner). B) Reject recipients whose account is LOCKED. | A (BA forbids invention). |
| DEC-B06-12 | Manual Phase-01 handling of unresolved VNPay payment | Payment d6344a95-3f9e-476f-8191-be5268d0a915 (reservation 5b57661f-…), PENDING, reconciliation SCHEDULED, 1 ticket RESERVED. | A) Leave untouched (recommended). B) Release.  | A. No B06 work package may modify it; fixtures must exclude it. |

## Technical Lead decisions recorded at implementation start (2026-12-12)

| ID | Decision | Status |
|---|---|---|
| DEC-B06-01 | Primary scope FR-TKT-01..08 (25 AC); shared FR-PAY-07 (3 AC); context FR-PAY-10, FR-CHK-04/05/06/07/09, FR-EVT-10 | APPROVED |
| DEC-B06-04 | Remove manual REFUNDED from generic PATCH ticket status; reject deterministically (409 `MANUAL_REFUNDED_NOT_ALLOWED`); admin VOID with reason remains | APPROVED - implemented |
| DEC-B06-05 | Block voluntary refund when any ticket of the original payment was transferred; no partial refund; event-cancellation and captured-but-unfulfilled obligations unaffected | APPROVED - implemented |
| DEC-B06-06 | Reject manual VOID of used tickets (ACCEPTED admission evidence); unknown offline usage is not "unused" | APPROVED - implemented |

Other register entries (DEC-B06-02, 03, 07..12) were approved in principle where they resolve the recorded issue; their implementation status is in `final-report-vi.md`.

## D-B06-FINAL - Technical Lead acceptance
BATCH-06 accepted as ACCEPTED_WITH_DEFERRED_DEPENDENCIES; approved deferrals TC-ND-05 (BATCH-11) and supplementary TC-TKT-08-S1 (BATCH-12); no cleanup of historical anomalies or live QA fixtures authorized. Authoritative record: `21-Acceptance-Record.md`.
