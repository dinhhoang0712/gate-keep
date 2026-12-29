# 06 - External Payment Exposure Audit

**Static findings only.** Everything below comes from reading source, configuration and existing evidence. Nothing was started, probed or queried; no statement here is a live runtime verification. Inventory: `docs/qa/consolidation-b01-b06/payment-entry-point-inventory.csv` (17 entry points).

Verdict legend: PASS_STATIC / CONDITIONAL / FAIL_STATIC / NOT_VERIFIABLE_STATICALLY.

## 1. The nine questions

| # | Question | Static verdict | Basis |
|---|---|---|---|
| 1 | Do customer-facing capabilities expose MOCK and FREE appropriately? | **PASS_STATIC** | `PaymentCapabilities.snapshotFor` lists MOCK (purpose CUSTOMER when `customer-checkout-enabled`, else TEST for authorized accounts) and never lists VNPAY unless `vnpay.enabled && initiation-enabled`. FREE is not a method: it is the outcome of a zero authoritative quote and runs before method resolution. Frontend `Checkout.jsx` renders only what `/api/payment/capabilities` returns. `Batch06ClosureIT#TC_XB_04` asserts VNPAY absent for a buyer under test config (test context, not the live stack). |
| 2 | Is VNPay initiation disabled? | **PASS_STATIC** | `ticketing.payment.vnpay.initiation-enabled` default false; `resolveMethod` throws `PaymentMethodUnavailableException` for VNPAY; `startOnlinePayment` re-checks (`CreatePaymentRequestApplicationService.java:143-170`). .env.example sets it false; compose never passes it (default applies). |
| 3 | Is VNPay recovery disabled? | **CONDITIONAL / FAIL_STATIC for one path** | Scheduled path: `PaymentReconciliationJob.run()` calls `reconcile()` only if `vnpayRecoveryEnabled()` (default false) - PASS. **Buyer sync path bypasses the switch** (`OnlinePaymentApplicationService.sync` calls `provider.query` for PENDING payments without checking recovery) - FAIL for the "no external call" claim whenever `vnpay.enabled=true` (finding **F-01**). |
| 4 | Is actual refund execution disabled? | **PASS_STATIC** | `refund-enabled` default false; `refund()` throws before claim/ticket void; `reconcile()` skips unsent CLAIMED refunds; `auto-submit-unfulfilled=false`; route is ROLE_ADMIN. With `vnpay.enabled=false` the refund service bean does not exist (asserted by `TC_XB_04`). |
| 5 | Can any alternate API initiate an external payment? | **PASS_STATIC** | Single creation entry `POST /api/payment/requests`. Payment constructors are used only inside `CreatePaymentRequestApplicationService` (MOCK, FREE, VNPAY branches). Guest, waitlist, coupon, transfer paths create reservations/tickets, not payments. Admin controllers have no create route (SUP-AD-04 "no arbitrary state-mutation endpoint" is a B05 TC without per-TC evidence). Residual: the IPN is an inbound state-changing route (question 3/9). |
| 6 | Does any scheduled task unexpectedly call an external provider? | **PASS_STATIC with F-01 caveat** | Schedulers found: `PaymentReconciliationJob` (gated), `ExpireReservationsJob`, `WaitlistPromotionJob`, `EventImageService` cleanup (object storage, not payment), `OutboxRelayPublisher`/`OutboxCleanupJob` (Kafka). Only payment-module classes reference `OnlinePaymentPort`/`VnpayGateway` (grep). |
| 7 | Is a public tunnel required? | **PASS_STATIC / NOT_VERIFIABLE_STATICALLY (process state)** | Release flows (MOCK/FREE) have no inbound callback. B05 evidence (`13-...md` section 6) states cloudflared and the restricted proxy were stopped by process id; this review did not re-check running processes (governance). `scripts/vnpay-ipn-proxy.mjs` and logs under `output/local-runtime` are preserved, not required. |
| 8 | Are test-only forceOutcome controls disabled in normal runtime? | **CONDITIONAL (F-02)** | Code default false (`application.properties:124`), compose default false (`docker-compose.yml:101`), `start-local.ps1` defaults false. **`.env.example` sets `TICKETING_PAYMENT_ALLOW_FORCE_OUTCOME=true`**, so a fresh copy enables it. The only startup guard fires for `vnpay.environment=VNPAY_PRODUCTION`, a value a MOCK-only release never uses. B06 reports the live `.env` had it false at the end of B06 (`final-report-vi.md` section 21); not re-read here. |
| 9 | Can QA simulator capabilities become ordinary buyer options? | **CONDITIONAL** | Provider Simulator is test code; not deployable. `forceOutcome` is a request field honoured only when `allow-force-outcome=true` and then for any authenticated buyer (it can force MOCK success: free tickets). MOCK with purpose `TEST` appears only for `mock.authorized-accounts`. VNPAY cannot appear without initiation enabled. So the ordinary-buyer risk is the forceOutcome flag, not the simulator. |

## 2. Findings

### F-01 (P1) Buyer `vnpay/sync` reaches the provider regardless of the recovery switch
* `POST /api/payment/vnpay/sync/{txnRef}` (authenticated; owner only) -> `OnlinePaymentApplicationService.sync` -> `provider.query(p)` for `PENDING` payments (and recently closed ones) -> may settle the payment through `resolveByQuery`.
* The route works whenever the VNPay beans exist (`vnpay.enabled=true`, the B05 Development state, `13-...md` section 7). Default and Docker-Compose-launched stacks do not create the beans (compose passes no `VNPAY_ENABLED`; with `provider` default `mock` the expression is false).
* Mobile `checkout/[id].tsx` calls `syncPayment` automatically for any non-terminal payment with a `txnRef` (`:69-70`), so opening the protected reservation as its owner on a stack with VNPay beans triggers an outbound querydr. Web `PaymentResult.jsx:27` calls the same endpoint whenever the result page is opened with a `txnRef`; `Checkout.jsx:227` links to that page for any payment that has one, so the web path exists too.
* Impact: contradicts "VNPay recovery is disabled" and the historical-protection rule "do not reactivate external payment processing". The call is read-style (signed query); a verified SUCCESS answer could move the historical payment to COMPLETED - which is exactly the evidence-driven path the Owner wants to keep for later, but not at an uncontrolled moment.
* Proposed (not implemented): gate `sync` on `capabilities.vnpayRecoveryEnabled()` and otherwise return the stored payment; add an IT with recovery off proving zero provider calls (mirror of AC-PAY-05-02). Decision D-02. Alternative: run the graded release with `vnpay.enabled=false`.

### F-02 (P1) forceOutcome/MOCK protection depends on VNPAY_PRODUCTION
`PaymentCapabilities` refuses to start only when `vnpay.environment=VNPAY_PRODUCTION` and (`mock.enabled` or `allow-force-outcome`). A MOCK-only release is by definition never VNPAY_PRODUCTION, so the guard is inert for the very configuration the release will use. Combined with `.env.example=true`, the control is operator discipline only. Proposed: a release-profile check (property naming an explicit non-release profile) and `.env.example` default false (D-03).

### Other observations
* F-13 (P3): `docker-compose.yml` passes `TICKETING_PAYMENT_PROVIDER` and `VNPAY_*` values only; the explicit capability flags cannot be set through Compose. Safe for the release (defaults), misleading for documentation.
* F-16 (P3): `refund-enabled` is read by `@Value` in the refund service, not by `PaymentCapabilities`; the capabilities response cannot report it.
* Inbound IPN (`permitAll`, HMAC): with `vnpay.enabled=true` a correctly signed callback can still settle the historical payment. That is by design (BRule-008) and is a reason not to publish any route to the Internet; nothing may "simulate a provider callback" against the protected record.

## 3. What a live verification must prove (planned, not executed)

At an authorized later checkpoint (Owner + QA, read-only unless stated):

1. Effective configuration: capability log line at startup (`mock(enabled=..., customerCheckout=...) vnpay(enabled=..., initiation=..., recovery=...)`) and `refund-enabled`, `allow-force-outcome`, `success-rate` values - from application logs, not from `.env` contents.
2. `GET /api/payment/capabilities` as a buyer: only MOCK; no VNPAY.
3. `POST /api/payment/requests` with `method=VNPAY` and with `forceOutcome` set: both refused.
4. With recovery off: `POST /api/payment/vnpay/sync/{txnRef}` on a **synthetic simulator payment** (never the protected one) produces no outbound connection (network log / simulator delivery log).
5. `POST .../refund` as ADMIN: 409 or 404; zero refund-state changes.
6. Process list: no `cloudflared`, no `vnpay-ipn-proxy`.
7. Protected payment row unchanged (see `07-...md`).

Until that checkpoint, every row of the inventory carries `runtime_verified = NO`.
