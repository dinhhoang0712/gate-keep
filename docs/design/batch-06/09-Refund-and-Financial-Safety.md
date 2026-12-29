# 09 - Refund and Financial Safety

## Classes
| Class | Mechanism today | MOCK/FREE/GUEST |
|---|---|---|
| Voluntary refund | ADMIN `POST /api/payment/requests/{id}/refund`; claim (L2->L5->L6) -> SUBMITTING gate -> provider call outside tx -> apply | refused: provider != VNPAY |
| Event-cancellation refund | same flow, kind EVENT_CANCELLATION, holds tickets unconditionally | MOCK COMPLETED opens CAPTURE_ON_CANCELLED_EVENT_ISSUED case; closes `NON_FINANCIAL_CLOSE` (B05); no refund id |
| Captured-but-unfulfilled | payment REFUND_REQUIRED -> kind CAPTURED_UNFULFILLED | n/a |
| Issued-ticket cancellation (no money) | PATCH VOID | the only honest label; REFUNDED would be false (F6-03) |
| Actual provider refund | **disabled** (`vnpay.refund-enabled=false`, `auto-submit-unfulfilled=false`) | never |

## Safety properties re-read in code (static)
- Durable claim before provider call; `markRefundSubmitting` is the exactly-once gate; recovery `reconcile()` looks up refund state instead of resubmitting; unconfirmed -> `UNCONFIRMED` + case `REFUND_UNCONFIRMED`; `releaseRefundHold` only after definitive rejection. This addresses F-09 on paper; evidence is **Provider Simulator only** and per-TC evidence is partial (below).
- Eligibility requires verified capture (`providerTxnNo`, `providerPaidAt`).
- 24 h cutoff: `now.isAfter(start-24h)` -> equality allowed, matching "start >= 24 h".
- Quota is not restored.

## Gaps
1. F6-07 transferred order vs D-15 text.
2. Refund recipient: always the original payment (payer). Not assumed to be the holder (DEC-B06-05).
3. F6-03 manual REFUNDED label.
4. F6-09 no linked ticket disposition for MOCK/FREE.
5. Evidence: BATCH-06-critical BATCH-05 assertions and their disposition:

| Group | B05 TC | AC | Disposition | Evidence | Executed by |
|---|---|---|---|---|---|
| Ticket issuance / duplicate settlement | TC-PAY-05-01 | AC-PAY-05-01 | NO_PER_TC_EVIDENCE_NOT_CLAIMED | - | - |
| Ticket issuance / duplicate settlement | TC-PAY-05-02 | AC-PAY-05-02 | NO_PER_TC_EVIDENCE_NOT_CLAIMED | - | - |
| Ticket issuance / duplicate settlement | TC-PAY-05-03 | AC-PAY-05-03 | NO_PER_TC_EVIDENCE_NOT_CLAIMED | - | - |
| Ticket issuance / duplicate settlement | TC-PAY-06-01 | AC-PAY-06-01 | NO_PER_TC_EVIDENCE_NOT_CLAIMED | - | - |
| Refund eligibility | TC-PAY-07-01 | AC-PAY-07-01 | NO_PER_TC_EVIDENCE_NOT_CLAIMED | - | - |
| Refund eligibility | TC-PAY-07-02 | AC-PAY-07-02 | NO_PER_TC_EVIDENCE_NOT_CLAIMED | - | - |
| Refund eligibility | SUP-RF-01 | AC-PAY-07-01 | PARTIALLY_VERIFIED | PARTIAL_EVIDENCE | PaymentRecoveryIT#refundNeedsAReason... |
| Refund eligibility | SUP-RF-02 | AC-PAY-07-01 | PARTIALLY_VERIFIED | PARTIAL_EVIDENCE | PaymentRecoveryIT#refundNeedsAReason... |
| Refund eligibility | SUP-RF-03 | AC-PAY-07-02 | PARTIALLY_VERIFIED | PARTIAL_EVIDENCE | PaymentRecoveryIT#refundNeedsAReason... |
| Refund eligibility | SUP-RF-04 | AC-PAY-07-02 | NO_PER_TC_EVIDENCE_NOT_CLAIMED | - | - |
| Refund eligibility | SUP-RF-05 | AC-PAY-07-01 | NO_PER_TC_EVIDENCE_NOT_CLAIMED | - | - |
| Refund eligibility | SUP-RF-06 | AC-PAY-07-02 | NO_PER_TC_EVIDENCE_NOT_CLAIMED | - | - |
| Refund claims / ambiguity (F-09) | TC-PAY-07-03 | AC-PAY-07-03 | NO_PER_TC_EVIDENCE_NOT_CLAIMED | - | - |
| Refund claims / ambiguity (F-09) | SUP-RF-11 | AC-PAY-07-03 | PARTIALLY_VERIFIED | PARTIAL_EVIDENCE | PaymentRecoveryIT#anActiveRefundClaimBlocksTransferAndScan.. |
| Refund claims / ambiguity (F-09) | SUP-RF-13 | AC-PAY-07-03 | PARTIALLY_VERIFIED | PARTIAL_EVIDENCE | VnpayGatewayTest#refundLookupNotFoundNeverConfirmsOrRejectsT |
| Refund claims / ambiguity (F-09) | SUP-RF-15 | AC-PAY-07-03 | PARTIALLY_VERIFIED | PARTIAL_EVIDENCE | PaymentRecoveryIT (3 crash windows: before claim commit / af |
| Refund claims / ambiguity (F-09) | SUP-RF-16 | AC-PAY-07-03 | NO_PER_TC_EVIDENCE_NOT_CLAIMED | - | - |
| Refund claims / ambiguity (F-09) | SUP-RF-17 | AC-PAY-07-03 | NO_PER_TC_EVIDENCE_NOT_CLAIMED | - | - |
| Transfer / admission protection | SUP-RF-07 | AC-PAY-07-02 | PARTIALLY_VERIFIED | PARTIAL_EVIDENCE | PaymentRecoveryIT#anActiveRefundClaimBlocksTransferAndScan.. |
| Transfer / admission protection | SUP-RF-08 | AC-PAY-07-02 | NO_PER_TC_EVIDENCE_NOT_CLAIMED | - | - |
| Transfer / admission protection | SUP-RF-09 | AC-PAY-07-02 | PARTIALLY_VERIFIED | PARTIAL_EVIDENCE | PaymentRecoveryIT#aRefundRacingAScanNeverRefundsAnAdmittedTi |
| Transfer / admission protection | SUP-RF-10 | AC-PAY-07-02 | PARTIALLY_VERIFIED | PARTIAL_EVIDENCE | PaymentRecoveryIT#anActiveRefundClaimBlocksTransferAndScan.. |
| Transfer / admission protection | SUP-RF-18 | AC-PAY-07-02 | PARTIALLY_VERIFIED | PARTIAL_EVIDENCE | PaymentRecoveryIT (3 offline-authority tests) |
| Event cancellation / protected inventory | TC-PAY-10-01 | AC-PAY-10-01 | NO_PER_TC_EVIDENCE_NOT_CLAIMED | - | - |
| Event cancellation / protected inventory | TC-PAY-10-03 | AC-PAY-10-03 | NO_PER_TC_EVIDENCE_NOT_CLAIMED | - | - |
| Event cancellation / protected inventory | SUP-EC-01 | AC-PAY-10-01 | NO_PER_TC_EVIDENCE_NOT_CLAIMED | - | - |
| Event cancellation / protected inventory | SUP-EC-02 | AC-PAY-10-01 | NO_PER_TC_EVIDENCE_NOT_CLAIMED | - | - |
| Event cancellation / protected inventory | SUP-RF-12 | AC-PAY-10-03 | NO_PER_TC_EVIDENCE_NOT_CLAIMED | NOT_RUN | - |
| Event cancellation / protected inventory | SUP-RF-14 | AC-PAY-10-07 | NO_PER_TC_EVIDENCE_NOT_CLAIMED | - | - |
| Locks | SUP-LK-01 | AC-PAY-06-02 | PARTIALLY_VERIFIED | PARTIAL_EVIDENCE | PaymentRecoveryIT#mixedWorkloadLockObservation (pg_stat_data |
| Locks | SUP-LK-02 | AC-PAY-06-02 | NO_PER_TC_EVIDENCE_NOT_CLAIMED | - | - |
| Locks | SUP-LK-03 | AC-PAY-10-03 | PARTIALLY_VERIFIED | PARTIAL_EVIDENCE | read-only code audit + PaymentRecoveryIT in-flight refund te |
| Locks | SUP-LK-04 | AC-PAY-06-01 | NO_PER_TC_EVIDENCE_NOT_CLAIMED | - | - |
| Locks | SUP-LK-05 | AC-PAY-06-01 | NO_PER_TC_EVIDENCE_NOT_CLAIMED | - | - |

22 of 34 listed prerequisites carry **NO_PER_TC_EVIDENCE_NOT_CLAIMED**; none is inherited as PASS. The rest are only PARTIALLY_VERIFIED, from Simulator-based tests, not VNPay interoperability.

## D-15 disposition proposal
Keep the structural block (any event-scoped device once admission opened). **Add** (pending DEC-B06-05) a lineage clause. Do not relax before BATCH-08 delivers synchronisation evidence (XB-B08-01). Revocation, expiry and silence stay non-evidence.
## F-09 disposition proposal
Keep as BATCH-05 code; BATCH-06 only re-verifies with executed, mapped Simulator tests (SUP-RF-11/13/15/16/17) and confirms the transfer/scan protection for UNCONFIRMED claims (SUP-RF-07/10). Remaining missing evidence: crash-window tests are one aggregated record; no test names a "no blind retry with new request id" assertion explicitly.


> Phase 01 is read-only and static: no production source, migration, dataset or provider call was changed or made. Nothing here is a test result.
