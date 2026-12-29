# 07 - Historical VNPay Payment Protection

## 1. The protected record

| Field | Value | Source |
|---|---|---|
| Payment request | `d6344a95-3f9e-476f-8191-be5268d0a915` | `docs/qa/batch-06/evidence/protected-payment-*.txt` |
| Reservation | `5b57661f-e469-4cf3-b726-d7d245ea3154` | B05 `13-...md` section 5; B06 `final-report-vi.md` (protected-payment section) |
| Provider / environment | VNPAY / VNPAY_SANDBOX | same |
| Status | PENDING | same |
| Amount | 12,000,000 internal minor units = 120,000 VND (D-14: 1/100 VND; stored in `amount_cents`) | OI-B06-08 |
| Refund state / reconciliation | NONE / SCHEDULED | `protected-payment-final-runtime.txt` |
| Ticket | one ticket, RESERVED | B05 `13-...md` section 5 |

Latest observation available (B06 final runtime, 2026-12-12): `d6344a95-...~PENDING~VNPAY~NONE~SCHEDULED`, unchanged before and after the final regression. It was **not re-queried** in this review (no database access); the state below is "last recorded", not "current".

## 2. Why it exists
B05's only real sandbox attempt (G5-A, 120,000 VND) stopped on the provider's error page before card entry (merchant terminal not approved, SCR-05-01 section 2). The local row was created before the provider could answer. There is no authoritative provider evidence of success, failure or non-collection, so none of those conclusions may be written.

## 3. Prohibitions (restated from the Owner) and how the system honours them

| Prohibition | Mechanism that currently honours it | Residual risk |
|---|---|---|
| Delete the record | no delete API; admin has read-only + case workflow; V17 constraints | operator SQL |
| Force FAILED | only `resolveByQuery`/IPN with verified provider answers change PENDING; no admin "set status" (SUP-AD-04 untested) | F-01 path could settle on a *verified* answer (legitimate) |
| Release protected inventory | `ReservationPaymentGuardAdapter` + BRule-003: hold with PENDING payment is not swept or cancelled (SUP-IV-01, no per-TC evidence); `Batch06ClosureIT#TC_EC_02`: a payment pending at event cancellation is reconciled and becomes a refund obligation only when captured | needs executed SUP-IV-* evidence |
| Rewrite provenance | `provider_environment` immutable trigger; `payment_provider_events` append-only | none known |
| Simulate a real provider callback | policy: never send; IPN route is HMAC-gated and bean-gated | any signed callback would be accepted by design |
| Mark REFUNDED without provider evidence | `REFUNDED` requires confirmed refund; B06 F6-03 removed manual REFUNDED | none known |
| Reactivate external processing | `initiation=false`, `recovery=false`, `refund-enabled=false` | **F-01** sync path |

## 4. Gaps specific to this record
1. **F-01**: the owner's browser/mobile can trigger an outbound `querydr` through sync (web `PaymentResult.jsx`, mobile checkout) if VNPay beans are enabled.
2. **F-05**: AC-PAY-06-04 (durable alert at 5 minutes) and 06-06 (24 h follow-up) cannot be produced by the suspended job. Mitigation in place: admin warning banner while any VNPAY PENDING payment exists; filter by provider/status/reconciliation state.
3. The reservation's ticket is RESERVED forever, holding one unit of quota and one place in the account's active-hold cap (F04-22, SUP-IV-03). Accepted consequence of protecting an unresolved obligation.
4. Test evidence for protection (SUP-IV-01..04, SUP-RS-02/03, PAY-06-02) has no per-TC rows (see `08-...md`).
5. **D-15**: even if the provider confirmed success later, a voluntary refund would be refused by the offline-uncertainty guard; fulfilment through the normal issuance path would apply instead.

## 5. Resolution paths (preserved, not executed)
| Provider outcome | Allowed system reaction | Not allowed |
|---|---|---|
| Signed query/IPN says collected, hold still valid or reservation still fulfillable | COMPLETED -> issue ticket | any manual state edit |
| Signed answer says collected but reservation can no longer be fulfilled | REFUND_REQUIRED (one durable case) | auto-REFUNDED |
| Provider authoritatively confirms the transaction never completed | admin case flow records evidence; FAILED/hold release by the engine | SQL edit |
| Provider cannot answer | stay PENDING | timeout-based FAILED |
Recovery is resumed only by an explicit `recovery-enabled=true` at an approved checkpoint.

## 6. Planned live verification (authorized later checkpoint)
Read-only; Owner + QA present; no provider traffic.

1. Run the same single-row query used in B06 (`protected-payment-before/after` pattern): payment id, status, provider, environment, amount, refund state, reconciliation state, plus `payment_provider_events` count and the ticket status for the reservation. Compare to section 1; any difference is an incident.
2. Capture `payment_requests` and `tickets` md5 fingerprints as B06 did (`tickets_md5`, `payments_md5`) before and after the checkpoint's regression.
3. Verify the admin payments page shows the banner (screenshot with no identifiers beyond ids already in the repository).
4. Verify effective flags from the startup log (recovery false) and that no outbound connection to the provider host occurs during the checkpoint (network log).
5. Do **not** call `vnpay/sync` for this payment, and do not create or replay IPN calls.

## 7. Decision needed
D-06: accept the documented release exception for AC-PAY-06-04/06-06 on this record, or require a read-only, provider-free alert. D-07: schedule the live checkpoint (suggested: before B16 final regression and again before release sign-off).
