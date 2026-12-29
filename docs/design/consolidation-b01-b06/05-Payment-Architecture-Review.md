# 05 - Payment Architecture Review (BATCH-05 deep review)

Source: `backend/ticketing-platform/src/main/java/com/ticketing/payment/**`, `catalog/**` payment adapters, `application.properties`, `.env.example`, `docker-compose.yml`, frontend and mobile checkout, B05 design/QA artifacts. Static review only. Per-component classification: `docs/qa/consolidation-b01-b06/payment-component-classification.csv` (33 components). **No source is deleted or changed.**

Classes: RR = RETAIN_REQUIRED, RQ = RETAIN_QA_ONLY, RH = RETAIN_HISTORICAL_COMPATIBILITY, EX = EXCLUDE_CURRENT_RELEASE, TR = REQUIRES_TECHNICAL_REVIEW.

## 1. Architecture as built

```
Buyer ──POST /api/payment/requests──> CreatePaymentRequestApplicationService
          (server decides method)         ├─ quote == 0  -> completeFree()            [FREE, always]
                                          ├─ MOCK        -> MockPaymentGatewayAdapter (sync) [needs mock.enabled + checkout/authorized]
                                          └─ VNPAY       -> startOnlinePayment()      [needs vnpay.enabled AND initiation-enabled]
Outcome -> payment_requests (+provider_environment, V17) -> outbox PaymentCompleted/Failed (same tx)
        -> Kafka -> catalog PaymentEventListener -> ConfirmReservation (issue tickets, QR RS256) / CancelReservation
VNPay-only (bean exists only when vnpay.enabled):
  IPN GET /api/payment/vnpay/ipn  |  sync POST /api/payment/vnpay/sync/{txnRef}  |  PaymentReconciliationJob (60 s)
  admin refund POST /api/payment/requests/{id}/refund  (+ refund-enabled flag)
Admin (always): /api/admin/payments/** read + financial cases + dispositions
```

Bean gating (`PaymentCapabilities.VNPAY_ENABLED_EXPRESSION`): `OnlinePaymentApplicationService`, `PaymentRefundApplicationService`, `VnpayGateway`, `PaymentReconciliationJob` exist only when `ticketing.payment.vnpay.enabled=true` (or legacy `provider=vnpay`). With the default configuration none of them exists, `PaymentController.online()` returns 404 and `Batch06ClosureIT#TC_XB_04` asserts exactly that under the test configuration (refund bean absent, VNPAY not in the capability snapshot).

## 2. Classification by area

### MOCK and FREE (RR)
* MOCK is complete and synchronous; `provider_environment=MOCK_SIMULATED`; replays return the stored payment; failed MOCK cancels the reservation and releases quota through the same outbox path as any provider.
* FREE is decided by the authoritative quote (`amountCents==0`) **before** method resolution; it is independent of every capability switch (`CreatePaymentRequestApplicationService.java:115`).
* Capabilities: server-controlled; MOCK is listed with purpose `CUSTOMER` when `mock.customer-checkout-enabled=true`, else `TEST` and only for `mock.authorized-accounts`.
* Verified-email gate applies to **new** payments only (BRule-004); existing obligations stay readable.

### Provider abstraction and capabilities (RR)
Two ports: `PaymentGatewayPort` (MOCK) and `OnlinePaymentPort` (VNPay). The BATCH-05 redesign replaced the earlier mutually exclusive provider property with independent switches; the legacy `ticketing.payment.provider` remains only as a fallback. This is the structure that makes a MOCK-only release a configuration state instead of a code removal.

### Payment lifecycle and request identity (RR)
`PENDING | COMPLETED | FAILED | REFUND_REQUIRED | REFUNDED`; one payment per reservation (BRule-006; storage constraint not re-read in this review); `chk_pr_environment` and an immutability trigger on `provider_environment`. Identity/replay rules (method-conflict, FREE-vs-requested) are provider-agnostic and shared.

### Transactional outbox (RR)
PaymentCompleted/Failed are written in the payment transaction and relayed by `OutboxRelayPublisher` (2 s). B06 proved issuance idempotency and recovery (`Batch06MessagingIT` on real Kafka, `ReservationPaymentFlowIT`). MOCK/FREE rely on it.

### Provider Simulator (RQ)
There is **no deployable simulator class** in `src/main`. The "simulator" is the in-process signed VNPay HTTP fake used by `PaymentProviderRegistryIT`, `PaymentRecoveryIT`, `VnpayPaymentFlowIT` and the legacy suites, plus the MOCK adapter with `forceOutcome`. This satisfies "isolated Dev/QA verification" only if the Technical Lead accepts test-code simulation (D-08; F-14).

### Reconciliation and recovery (RH)
Durable claim/lease engine (`claimDueReconciliations`, `ReconciliationSchedule`), bounded rechecks, alert/queue semantics. Kept because (a) it proves the financial-safety invariants on the simulator and (b) the historical PENDING payment can only ever be resolved through it. Runtime: job runs every 60 s but calls the provider only if `vnpay.recovery-enabled=true` (default false). **Gap:** see sync endpoint, F-01.

### Financial cases and dispositions (RR)
`payment_financial_cases`, append-only `payment_dispositions`, SLA fields (V17); admin endpoints read/acknowledge/dispose. B06 added NON_FINANCIAL_CLOSE for MOCK/FREE (F6-09) so event cancellation can close an obligation without pretending to refund money.

### External VNPay adapter and initiation (EX / RH)
`VnpayGateway` (initiation URL, querydr, refund, refund lookup) and `VnpaySigner`: retained. New initiation is **EX**: `vnpay.initiation-enabled=false` (default) and `resolveMethod` rejects VNPAY with `PaymentMethodUnavailableException`. The adapter stays RH because IPN verification and querydr are needed to settle the historical record.

### Callback/IPN (RH)
Public by necessity (`SecurityConfig`: `permitAll`), authenticity = HMAC; returns 404 when the bean is absent; non-2xx on persistence failure for provider retry. Under the Owner's rule nothing may simulate a callback against the historical record.

### Refund execution (EX) and refund safety (RR)
`PaymentRefundApplicationService.refund` throws `PaymentNotRefundableException` ("disabled in this environment") **before** any claim or ticket void when `vnpay.refund-enabled=false`; `reconcile()` skips unsent CLAIMED refunds; `auto-submit-unfulfilled=false`. The guard logic (D-15, lineage, F-09 ambiguity) stays RR: it must keep passing even though submission is off.

### Provenance and pending obligations (RH)
`payment_provider_events` (sanitized, append-only), `provider_environment` attribution, `UNKNOWN_LEGACY` backfill for pre-V17 VNPAY rows. The protected payment is the only known PENDING obligation (`07-Historical-Payment-Protection.md`).

## 3. Component verdicts that need a Technical Lead look (TR)

| Id | Component | Why |
|---|---|---|
| PC-16 | `vnpay/sync` and its web/mobile callers | outbound provider call independent of the recovery switch (F-01) |
| PC-23 | MOCK success-rate 0.9 | random 10% failures for every buyer when customer checkout is on (F-03) |
| PC-31 | mobile checkout | no capabilities call; auto-calls sync; VNPay button for existing paymentUrl |
| PC-33 | revenue reporting | planned production-only filter conflicts with a MOCK-only dashboard (F-04) |

## 4. Configuration contract for the release (proposal)

| Property | Release value | Source default |
|---|---|---|
| `ticketing.payment.mock.enabled` | true | true |
| `ticketing.payment.mock.customer-checkout-enabled` | true | true |
| `ticketing.payment.vnpay.enabled` | **false** for a clean release; true only where the historical record must stay inspectable via IPN/lookup beans (B05 Dev state) | false (unless legacy provider=vnpay) |
| `...vnpay.initiation-enabled` / `recovery-enabled` / `refund-enabled` | false / false / false | false / false / false |
| `ticketing.payment.allow-force-outcome` | false | false in `application.properties` and compose; **true in `.env.example`** (F-02) |
| `ticketing.payment.success-rate` | TL decision (D-04) | 0.9 |
| `ticketing.require-verified-email` | true | true |

Trade-off for `vnpay.enabled`: `false` removes IPN, sync, refund and reconciliation entirely (strongest exposure reduction, fixes F-01 as a side effect) but also removes the ability to settle the historical payment if the provider ever answers; `true` keeps that ability and requires the F-01 fix. Recommended: `false` for the graded release build, `true` only at an authorized recovery checkpoint (D-02).

## 5. Verdict

The B05 design is sound for a MOCK-only release and needs **no redesign and no code removal**. Required corrections are small: F-01 (gate sync), F-02 (config guard and example file), decisions D-04/D-05. The real risk of B05 is evidence, not design: 179 of 188 test cases are unverified (`08-B05-QA-Debt-Reconciliation.md`).
