# BATCH-05 → BATCH-06 handoff (preparation; BATCH-06 not started)

## 1. Payment behavior now
- **MOCK** (Dev/Demo, customer checkout on) and **FREE** (authoritative zero total, never client selected) are the live methods. Production refuses to start with MOCK or forceOutcome. forceOutcome is off (it was enabled only while Dataset v4.0 ran).
- **VNPay**: code, adapter, IPN/sync/lookup beans and history are preserved; initiation, recovery and refund are disabled. No VNPay row was fabricated.
- Switches (verified against `PaymentCapabilities`): `ticketing.payment.mock.enabled`, `…mock.customer-checkout-enabled`, `…mock.authorized-accounts`, `…vnpay.enabled`, `…vnpay.initiation-enabled`, `…vnpay.recovery-enabled`, `…vnpay.refund-enabled`, `…vnpay.environment`, `ticketing.payment.allow-force-outcome`, `ticketing.require-verified-email`.

## 2. Architecture BATCH-06 must preserve
- **Provider registry (D-11)**: providers coexist; the server decides methods per caller; the client never chooses an environment.
- **State machine and durable reconciliation**: persisted schedule, SKIP LOCKED claim, D-01 (timeout/NOT_FOUND/ambiguous never means FAILED; browser return is never settlement).
- **Financial cases**: append-only dispositions, alerts, `NON_FINANCIAL_CLOSE` for MOCK/FREE, `EXTERNAL_REFUND_RECORDED` needs evidence and never sets REFUNDED.
- **Refund claim**: states NONE/CLAIMED/SUBMITTING/UNCONFIRMED/CONFIRMED/REJECTED; claim voids tickets; refund is ADMIN-triggered only (`auto-submit-unfulfilled=false`) and additionally off by `vnpay.refund-enabled=false`. MOCK/FREE/GUEST have no monetary refund.
- Lock order: L0 waitlist → A account → G event gate → L1 event → L2 reservation → L5 payment → L3 ticket type → L4 coupon → L6 ticket; provider HTTP never inside a transaction.

## 3. Open uncertainty
- **D-15 (offline usage)**: refund guard stays conservative (any event-scoped designated device once admission opens blocks; revocation, window end or elapsed time are not proof). A refinement is a blocker before G5-C, not before BATCH-06. BATCH-06 must not weaken the guard.
- **F-09 (ambiguous refund)**: a `querydr` result can never be "rejected"; code 91 leaves the refund UNCONFIRMED; no new refund id is created from ambiguity.
- **Unresolved VNPay payment**: provider VNPAY, env VNPAY_SANDBOX, `PENDING`, reconciliation `SCHEDULED`, refund `NONE`, reservation `5b57661f-e469-4cf3-b726-d7d245ea3154` (event `46d897b4-d6c6-4023-a8dc-56817e1a4733`, 120,000 VND, 1 ticket `RESERVED`). Recovery is suspended. Do not delete the event, release the ticket, edit the row, or create a replacement payment. **Unverified risk (not a proven defect):** behavior of event cancellation or reservation/ticket sweeps against this PENDING payment with recovery off has no dedicated test; BATCH-06 must treat it as protected inventory and test that path before touching it.

## 4. Cross-batch obligations
`docs/qa/batch-05/cross-batch-obligations.json` (19 items: 12 OPEN, 5 HANDOFF, 2 CLOSED_VERIFIED) and `obligation-traceability.csv`. BATCH-06 owns the lifecycle parts noted there (e.g. detect in BATCH-05 / lifecycle in BATCH-06).

## 5. Migration integrity
V1–V17 present; all 17 file checksums equal the applied Flyway checksums (V17 = 532635762); V1–V16 files unchanged against HEAD; no V18. Never edit V17; schema needs go in a forward-only V18 with separate approval.

## 6. Dataset
Standard Dataset v3.0 plus v4.0 (additive). Manifest: `docs/qa/batch-05/evidence/seed-manifest-v4.json`; seeder: `backend/ticketing-platform/scripts/seed-standard-reservation-dataset-v4.ps1` (`-Mode dry-run|validate|apply`; apply needs `allow-force-outcome=true` temporarily and `SEED_*_PASSWORD` in `.env`). Do not truncate; fixtures are identified by manifest ids.

## 7. Deferred external payment integration
`14-Deferred-External-Payment-Integration-WP.md` (DWP-EXT-PAY) and `docs/design/zalopay/` drafts (ZaloPay, Stripe addendum; no code, no V18). Reassess before final release or when the Owner has working merchant credentials.

## 8. QA debt
`docs/qa/batch-05/dwp-tc-map-outstanding.csv` (DWP-TC-MAP and other deferred gates). Isolated live regression deferred to BATCH-15/16.
