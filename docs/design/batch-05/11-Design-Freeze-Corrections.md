# BATCH-05 — Design freeze v1.1 (Technical Lead review corrections)

Supersedes conflicting statements in 00–10. Authority: Technical Lead "Design Approval and Implementation Authorization".

## 1. Authorization boundary
Authorized: Backend implementation, isolated migration verification, simulator testing, applicable Web implementation, main V17 after safety gates. **Not authorized:** real VNPay initiation/recovery, any provider call, tunnel installation, `.env` modification, Dataset v4.0 seeding, BATCH-06, commit/push.

## 2. QA classification (replaces "exactly one mandatory case per AC")
All cases were reviewed individually. 182 of 188 are MANDATORY; each carries `mandatory_basis` (AC, FINANCIAL_INVARIANT, SECURITY_INVARIANT, CROSS_BATCH_OBLIGATION, SANDBOX_INTEGRATION, MIGRATION_PRESERVATION, REGRESSION_PRESERVATION) and `acceptance_stage` (IMPLEMENTATION, WEB_GATE, SANDBOX_GATE, MAIN_MIGRATION_GATE). Supplementary (6): SUP-ENV-04, SUP-WB-01, SUP-WB-05, SUP-WB-06, SUP-DS-01, SUP-DS-02. Seven cases were added (SUP-RS-06, SUP-RS-07, SUP-RF-17..19, SUP-FC-09, SUP-MN-05). Identifiers unchanged. **An AC passes only when every mandatory case mapped to it is PASS with execution evidence**; cases in a later stage keep the AC open.

## 3. Open items
| Item | Category | Disposition |
|---|---|---|
| OI-01 | decided | Conservative authoritative settlement (section 4) |
| OI-02 | decided default | uncertainty_since is the 5-minute anchor |
| OI-03 | decided default | auto refund submission OFF by default; ADMIN-triggered |
| OI-04 | decided default | 6 h follow-up cadence after 24 h, bounded, configurable |
| OI-05 | Sandbox activation + final acceptance dependency | not an implementation blocker |
| OI-06 | Sandbox activation blocker | Owner action; not blocking provider-independent work |
| OI-07 | decided default | EXTERNAL_REFUND_RECORDED needs evidence text and never sets REFUNDED |
| OI-08 | Sandbox activation blocker | Owner action |

## 4. Provider outcome policy (OI-01)
The four code spaces are kept distinct: IPN `vnp_ResponseCode`, `vnp_TransactionStatus`, querydr API `vnp_ResponseCode`, refund API codes, and the merchant acknowledgment `RspCode` we return. Only verified, internally consistent success evidence settles COMPLETED. Anything else unresolved (04, 07, conflicting pairs, NOT_FOUND, timeout, bad signature, unknown) never becomes FAILED and never releases a protected hold. The earlier "allowlist" is retained only as documented test vectors; no code path derives FAILED from "ResponseCode != 00" or "TransactionStatus != 00". The current `FAILED` settlements that remain are the user-cancelled/declined results that the contract states explicitly; for the first implementation they are limited to the IPN ResponseCode+TransactionStatus pairs proven in simulator vectors and are re-verified at the Sandbox stage. Expiry of the payment window alone never releases inventory.

## 5. Refund reason
`reason` is required, trimmed, non-blank, maximum 500 characters; no default is invented. Breaking change applied to backend validation, Web form, callers, fixtures and docs.

## 6. Refund safety
`RefundClaimGuardPort` is a bounded abstraction implemented as an atomic claim written under the existing lock order (L2 reservation → L5 payment), with per-ticket L6 acquisition done by the guard-aware transfer/check-in paths in the established order; no L6→L2/L5 reversal. Usage that cannot be established safely (offline authority) refuses the refund.

## 7. Main migration conditions
Read-only preflight, exact process identification, backup outside the repository, isolated restore rehearsal, controlled shutdown, forward-only Flyway, restart, schema/runtime verification. No drop/truncate/volume deletion. A guard failure stops the migration and is reported.

## 8. Sequence
Corrections → QA reclassification and validator → V17 isolated → backend WPs → simulator/concurrency/migration gates → backend regression → main V17 → Web → local Web/MOCK regression → Sandbox activation-readiness report. Stop before provider activation.
