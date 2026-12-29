# 01 - B01-B06 Consolidated Status

Machine-readable twin: `docs/qa/consolidation-b01-b06/batch-status.csv`. Counts below were recomputed from artifacts unless marked "reported".

## 1. One-page view

| Batch | Recorded status | What is really done | What is open | Reopen? |
|---|---|---|---|---|
| B01 BA baseline | DECIDED_FOR_COURSE_SCOPE (v2.1.1) | 70 FR / 277 AC baseline intact; hashes verified | text still describes VNPay as the payment mode (F-19) | no |
| B02 Identity | ACCEPTED_WITH_DEFERRED | 13 FR, 60 AC, 77 TC: 76 PASS, 1 DEFERRED; current authority, lockout, token lifecycle, admin audit | FR-PAY-09 remainder; distributed rate limit (B14); mobile | no |
| B03 Events | ACCEPTED_WITH_DEFERRED | 10 FR, 30 AC, 148 TC: 145 PASS, 1 PARTIAL, 2 DEFERRED; RustFS banners; cancellation gate | TC-EVT-07-03 partial; TC-MON-06 owned by B04; TC-CONC-11 later closed by B06 | no |
| B04 Reservation | ACCEPTED_WITH_DEFERRED | 29 AC (28 PASS + 1 with deferred assertion), 280 TC: 278 PASS, 1 DEFERRED, 1 SUPERSEDED; 27 findings verified | B05 handoffs F04-22/23/26, XB-16/18 depend on B05 TCs that are unexecuted | no |
| B05 Payment | MOCK/FREE accepted, external provider deferred | MOCK + FREE checkout, provider registry, durable reconciliation, financial cases, V17, admin UI; 9 regression PASS | **179 of 188 TC not verified** (see 08); F-01, F-02 | targeted corrections only |
| B06 Tickets | ACCEPTED_WITH_DEFERRED | 140 TC: 138 PASS, 1 DEFERRED (TC-ND-05 -> B11), 1 GAP (TC-TKT-08-S1 -> B12); V18; transfer/void/lineage; test isolation fix; Dataset v5.0 | B07/B08/B11/B12 handoffs | no |

## 2. What each batch actually completed

### B01 - baseline
Canonical BA v2.1.1: 16 domains, 70 FR (53 Must / 17 Should), 277 AC, 30 business rules, 18 policy decisions, role/permission matrix, state transitions, decision tables, RTM (277 rows). `validate_baseline.py` and the recomputed hashes agree. CR-SCOPE-001 (Web-first release) is the only approved baseline change.

### B02 - identity (accepted work packages WP-01..07, WP-08A)
Registration, login, refresh, logout, email verification, password reset, profile, user lookup, role change, lock/unlock; current authority resolved against Identity on every request (fail closed); account lockout; token lifecycle; admin integrity audit. Security guarantees are untouched by the MOCK-only decision (`10-Cross-Domain-Integrity.md` section 1).

### B03 - events
Event lifecycle DRAFT -> PUBLISHED -> CANCELLED, organizer ownership, ticket types, sales window, public catalog, banner pipeline on RustFS (V15), event gate lock (V14), cancellation classification. 25 of 30 findings resolved and verified, 5 deferred with approval.

### B04 - reservation and inventory
Reservation API, 10-minute hold TTL (server clock), physical ticket cap, quota restoration, account advisory lock, event gate, lock graph, V16 constraints, waitlist promotion, coupon/bundle allocation PD-16, 280-case matrix. Hold protection rule BRule-003: a payment-protected hold is never auto-released.

### B05 - payment (the batch most affected)
* Customer MOCK checkout (synchronous, `provider_environment=MOCK_SIMULATED`) and server-decided FREE completion.
* Capability registry replacing the mutually exclusive provider model; VNPay adapter (initiation, IPN, querydr, refund) retained but switched off by default.
* Durable reconciliation (claimed, bounded rechecks, alerts), financial cases and append-only dispositions (V17), provider event history, conservative refund claim with D-15/F-09 guards.
* Dataset v4.0 created through public APIs (146 more payments, MOCK/FREE).
* Real sandbox attempt G5-A stopped at the provider (merchant not approved). The unresolved PENDING VNPAY payment is preserved.
* **Not delivered as verified evidence:** 131 TC without per-TC rows, 25 partial, 9 external sandbox, 10 isolated live, 4 operational gates.

### B06 - tickets
Ticket lineage root + constraints (V18), transfer (max 2, cutoff 60 min), admin void, `REFUNDED` only through confirmed money (F6-03 fixed), lineage-aware refund guard, online admission refusal for cancelled events, non-financial case closure for MOCK/FREE (F6-09), QR exposure rules, test isolation from Development Kafka/DB (F6-12, P0), 803 backend tests, Playwright 17 (11 live). Standard Dataset v5.0.

## 3. Defects and obligations still standing (details in `findings.csv`)

| Id | Sev | Item | Group |
|---|---|---|---|
| F-01 | P1 | buyer `vnpay/sync` reaches the provider without the recovery switch | A |
| F-02 | P1 | forceOutcome/MOCK guard tied to VNPAY_PRODUCTION; `.env.example` enables forceOutcome | A/G |
| F-04 | P1 | planned revenue filter would zero the MOCK-only dashboard | D |
| F-03 | P2 | MOCK success-rate 0.9 | A |
| F-05 | P2 | no durable alert for the historical PENDING payment while recovery is off | A |
| F-06 | P2 | B05 conditions lack a TL decision record | H |
| F-07 | P2 | 179 unverified B05 TC (79 priority P1) | H |
| F-10 | P2 | B07 edits to shared security files and a B06 test | B |
| F-12, F-15, F-17, F-18, F-19 | P2 | alert gap, FR-PAY-09 closure, anomalies, D-15, BA text | E/H/E/C/A |
| F-08, F-09, F-11, F-13, F-14, F-16, F-20, F-21 | P3 | documentation, reconciliation, config, clarity | various |

No P0 defect was found. The P0 of B06 (F6-12, tests relaying to Development Kafka) is fixed and verified in B06 evidence (isolation diff empty).

## 4. Reopen assessment (summary)

No accepted batch has a demonstrated material defect that requires reopening it. F-01 and F-02 are small targeted corrections inside B05's payment module and a configuration/doc change; they do not invalidate B05's acceptance evidence. Detail in `11-Remaining-Work-And-Priorities.md` section 4.

## 5. Evidence quality caveat

Accepted does not mean uniformly verified. B05's tag says "MOCK/FREE accepted"; its own final report states that no AC is claimed PASS, 131 TC have no per-TC row, and the requirement to complete every mandatory assertion in local scope is stated as not fully met (paraphrase of `final-report-vi.md` section 30). This package keeps that wording: the batch is accepted with deferred dependencies, **not** verified.
