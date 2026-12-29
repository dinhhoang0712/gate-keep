# BATCH-05 — Provider/capability architecture, lock hierarchy and transaction graph (design)

Implements D-09, D-11. Everything stays inside the existing Payment module (ports and adapters). No new service, framework, dependency or infrastructure.

## 1. Current provider wiring (verified in source)
- `CreatePaymentRequestApplicationService` receives `PaymentGatewayPort` (MOCK adapter, always a bean) and `ObjectProvider<OnlinePaymentPort>` (present only when `ticketing.payment.provider=vnpay`).
- `OnlinePaymentApplicationService`, `PaymentRefundApplicationService`, `VnpayGateway`, `PaymentReconciliationJob` are all `@ConditionalOnProperty(ticketing.payment.provider=vnpay)`.
- `PaymentController.online()` answers 404 for every online route when the bean is absent, including the buyer's read of an existing payment (F-16).
- Consequence: the provider choice for **new** payments also controls whether **recovery, IPN, lookup and refund** exist. That coupling is what D-11/D-12 remove.

## 2. Target: bounded provider registry in the Payment module
```
payment/application/port/
  PaymentMethodCapabilityPort        -- what may be offered for (reservation, amount) right now
  PaymentProviderRegistry            -- id -> ProviderDescriptor (MOCK | VNPAY | FREE), fixed set, no plug-ins
payment/application/service/
  PaymentCapabilityService           -- server-side rules, below
  PaymentLookupService               -- provider-independent read of stored payments (buyer + admin)
payment/infrastructure/
  vnpay/VnpayGateway (unchanged contract, hardened)   mock/MockPaymentGatewayAdapter (unchanged)
```
A descriptor has: `id`, `initiationEnabled`, `recoveryEnabled`, `environment`, `amountEligible(long)`. The registry is a closed enum-like set; adding a provider later is a code change reviewed like any other.

### Capability rules (server-controlled; the client never chooses an unavailable or forbidden method)
| Method | Offered when |
|---|---|
| FREE | the authoritative reservation total is exactly 0. The client cannot select FREE for a positive total (409 `PAYMENT_METHOD_NOT_AVAILABLE`). |
| MOCK | `ticketing.payment.mock.enabled=true` **and** the active profile is an approved development/test profile. Default: enabled only while `ticketing.payment.provider=mock` (today's behavior preserved). |
| VNPAY | `ticketing.payment.vnpay.initiation-enabled=true`, credentials present, `provider_environment` configured, and the amount satisfies the provider ceiling (12-digit `vnp_Amount`, D-14). |
| (all) | initiation requires the reservation to be payable under the existing rules; capabilities are computed from the persisted ticket total, never from client input. |

### Separation of initiation from recovery (D-11, D-12)
New properties (names are design proposals; defaults keep today's runtime unchanged):
| Property | Default | Meaning |
|---|---|---|
| `ticketing.payment.provider` | `mock` | unchanged: default method for backward-compatible clients |
| `ticketing.payment.mock.enabled` | `true` iff provider=mock | MOCK available |
| `ticketing.payment.vnpay.initiation-enabled` | `true` iff provider=vnpay | new VNPAY payments |
| `ticketing.payment.vnpay.recovery-enabled` | `true` iff provider=vnpay (**stays false until gate G5**) | IPN, sync, reconciliation, refund executor, historical lookups for existing VNPAY rows |
| `ticketing.payment.vnpay.environment` | required when any VNPAY flag is true | `SANDBOX` or `PRODUCTION`; startup validation compares with the pay-URL host and fails fast on mismatch |
Disabling initiation therefore never disables safe recovery or lookup of an existing VNPAY transaction. Lookups of stored payments (`PaymentLookupService`) read the repository directly and do not depend on any provider bean.

### Migration from provider-conditional behavior (no disruption of MOCK)
1. Introduce the registry and capability service behind the existing property; with `provider=mock` the observable API is identical (additive fields only).
2. Switch the bean conditions of recovery/refund/IPN/reconciliation from `provider=vnpay` to `vnpay.recovery-enabled`.
3. Make the buyer by-reservation lookup use `PaymentLookupService` (fixes F-16).
4. Existing MOCK tests (`ReservationPaymentFlowIT`, live MOCK journey) are regression gates for every step (`SUP-CP-04`).

## 3. Lock hierarchy (unchanged, D-09)
`L0 waitlist entry -> A account advisory lock -> G event admission gate -> L1 event -> L2 reservation/tickets -> L5 payment -> L3 ticket type -> L4 coupon -> L6 check-in/per-ticket`.
Namespaces: A = `0x0B04_0001`, G = `0x0B03_0001`. New tables (cases, dispositions, provider events) are leaf inserts taken after L5 and are never locked first.

### 3.1 Reconciliation of "payment paths do not acquire G"
Source: `EventRepositoryAdapter.acquireGate` (lines ~57-90) is invoked by `lockShared` and `lockForLifecycle`. `lockShared(eventId)` = `pg_advisory_xact_lock_shared(0x0B03_0001, hash(eventId))` then the event row `FOR SHARE`.
| Payment-related path | Entry lock call | G acquired? | Sequence |
|---|---|---|---|
| New payment (`lockReservationForNewPayment`) | `eventRepositoryPort.lockShared` | **yes (shared)** | G -> L1(S) -> L2 -> L5 insert |
| Confirm / issuance (`ConfirmReservationApplicationService`) | `lockShared` | **yes (shared)** | G -> L1(S) -> L2 -> payment read -> L3 |
| Settlement `settle()` (IPN/sync/scheduler) | `reservations.lockReservation` | no | L2 -> L5 conditional UPDATE |
| Refund `claim` / `applyOutcome` | `lockReservation` | no | L2 -> L5 -> (L3 -> L4 -> L6 inside `refundReservation`) |
| Expiry sweep | `lockShared` | yes | G -> L1 -> L2 -> payment-status guard -> L3 -> L4 |
| Event cancel / lifecycle | `lockForLifecycle` | **yes (exclusive)** | G(X) -> L1(X) -> L2 per hold |
| Transfer | `lockReservation` then ticket row | no | L2 -> ticket row -> L6 (`voidIfUnused`) |
| Check-in scan | per-ticket advisory only | no | L6 |
Why settle may stay G-free: it never acquires G, L1 or any lower level **after** L2 except L5, so it cannot invert. Its event-cancelled read is unlocked, but the race is covered because Confirm re-checks the event under G+L1 and turns a captured, unfulfilled payment into REFUND_REQUIRED (T09); evidence: `CanonicalLateIpnIT#TC_FIN_02_ipnRacingCancellation...`. Taking G inside settle **after** L2 would invert the order and is forbidden; taking G first would make IPN wait behind queued lifecycle mutators and is not adopted.
No universal deadlock-freedom is claimed; the discipline is verified by sampled lock order (`SUP-LK-01`) and by the existing contention suites.

### 3.2 Paths added by this design
| New path | Locks | Notes |
|---|---|---|
| Reconciliation **claim** | none on business rows: `UPDATE payment_requests SET claimed_by, claim_expires_at ... WHERE id IN (SELECT id ... ORDER BY next_query_at FOR UPDATE SKIP LOCKED LIMIT n)` (short tx, row lock on the payment row only for the claim) | no L2 |
| Provider query | **no locks, no transaction** | HTTP outside any tx |
| Apply result | L2 -> L5 (conditional UPDATE guarded by `status` and by claim token) -> leaf inserts (event, case) | re-reads current payment state first (SUP-RC-07) |
| Refund tx1 (claim) | L2 -> L5 -> L6 per ticket in ticket-id order (used-check + claim flag) | commit before any provider call |
| Refund provider call | none | `SUBMITTING` persisted in a small tx first |
| Refund tx2 (apply) | L2 -> L5 -> L3 -> L4 -> L6 (existing `refundReservation`) | |
| Case creation on event cancel (D-10) | inside lifecycle tx (G(X) -> L1 -> L2) or a follow-up tx after commit; payment row only read | idempotent via dedup key |
| Admin acknowledge / disposition | single-row locks on the case row only | no payment locks |

### 3.3 Stale managed entities and conditional UPDATE
- All settlement writes remain native/JPQL conditional UPDATEs (`updateSettlement ... WHERE status = :expected`) with `clearAutomatically = true`; the new claim/refund/reconciliation writes follow the same pattern and never save a possibly stale entity.
- `handleIpn` reads the payment before taking locks; this stays safe only because the conditional UPDATE is the arbiter. The design keeps that property and adds a test (`SUP-LK-02`).
- OSIV is untouched (BATCH-12). New services must not rely on an entity loaded before its lock (`SUP-LK-05`).

## 4. Transaction boundaries (summary)
| Operation | Transactions |
|---|---|
| IPN | one tx: verify (pure) -> load -> L2 -> conditional UPDATE -> event/case/outbox insert -> commit; failure -> 5xx |
| Sync | tx A (ownership read) -> provider query (no tx) -> tx B (apply) |
| Scheduler cycle | claim tx -> per item: provider query (no tx) -> apply tx; per-item isolation |
| Refund | tx1 claim -> tx(start marker) -> provider call -> tx2 apply |
| Fulfilment | unchanged (Kafka + recovery job) |
