# 02 - APP-07 Assignment Traceability

Instructor assignment APP-07: *Reliable Event Ticketing with signed QR check-in, simulated ticket purchasing, intermittent-network tolerance, duplicate detection, offline queue, dashboard, audit trail, concurrency testing, clock-skew testing and load testing.* Full matrix: `docs/qa/consolidation-b01-b06/assignment-traceability.csv` (14 rows). Original instructor requirements are separated from expanded product functionality (row 14).

## 1. Matrix (13 original items)

| # | Assignment item | Canonical FR / AC | Owner | Actual source (HEAD unless noted) | Execution evidence | Status | Remaining work |
|---|---|---|---|---|---|---|---|
| 1 | Event | FR-EVT-01..10 (30 AC), FR-TYP-01..02 (6) | B03 | `catalog/web/EventController`, `EventApplicationService`, `TicketTypeController` | B03 145/148 TC PASS | accepted with deferrals | FR-EVT-10 wording for MOCK; TC-EVT-07-03 (B04) |
| 2 | Ticket | FR-TKT-01..08 (25), FR-RES-01..05 (26) | B04, B06 | Reserve/Confirm/Transfer/Void services; V16, V18 | B04 278/280; B06 138/140 | accepted with deferrals | TC-TKT-08-S1 (B12), TC-ND-05 (B11) |
| 3 | Simulated payment | FR-PAY-01,02,03,08,09; 07-02; 10-07 | B05 | `CreatePaymentRequestApplicationService`, `MockPaymentGatewayAdapter`, `PaymentCapabilities` | 9 regression PASS, 25 partial, 131 unmapped; Dataset v4.0 live journeys | implemented, **QA debt** | worklist RA-001..179; F-01, F-02, F-03 |
| 4 | Signed QR payload | FR-TKT-01, FR-CHK-04; CT-11 | B06 issue, B07 verify | `TicketQrSigner` (RS256), `RsaKeyProvider`, `JwksController`; signing key file is git-ignored | `TC_QR_01` opaque ids only; `RsaKeyProviderTest` | issuance accepted; verification in B07 working tree | B07 acceptance of tamper/expiry (CT-11); QR retention (B12) |
| 5 | Check-in application | FR-CHK-01..05, 08, 09 (26 AC; offline FR-CHK-06/07 are row 6) | B07 | `CheckinController` (`/api/checkin`, `/api/checkin/batch`), device controller, web CheckinPage, mobile checkin | B07 not accepted | **in progress** | B07 gate |
| 6 | Offline queue | FR-CHK-06, 07 (12 AC) | B08 | web `checkinService.js`, `checkinCrypto.js`; B08 design untracked | none accepted | **not accepted** | B08 + D-15 watermark |
| 7 | Duplicate detection | FR-CHK-05, 09 | B07 | `CheckinRecordRepositoryAdapter.tryAccept`, entry_no unique index, V19 (untracked) | B07 ITs in working tree | in progress | B07 gate |
| 8 | Dashboard | FR-RPT-01..05 (16), FR-CHK-08 | B11 | `reporting/web/*`, `CheckinDashboardController`, ReportsPage | legacy only | **not accepted** | B11; revenue semantics D-05 first |
| 9 | Audit trail | FR-CHK-08; admin audit (B02); payment dispositions/provider events | B02, B05, B07 | `checkin_records`, `payment_dispositions`, `payment_provider_events` | B02 accepted; B05 partial (SUP-FC-04, SUP-PE-*) | partial | per-TC evidence; B12 orphan records |
| 10 | Concurrency tests | FR-RES-02; CT-03 | B04, B05, B06 | `Batch04ConcurrencyMatrixIT`, `CanonicalConcurrencyIT`, `Batch06ClosureIT` lock-order | strongest area: B04 278 PASS, B06 lock-order | strong for reservation/ticket; payment races not per-TC evidenced | SUP-RS-01..07, SUP-LK-01..05 |
| 11 | Offline tests | FR-CHK-06/07 | B08/B16 | none | none | not started | B08, B16 |
| 12 | Clock-skew cases | **no dedicated FR/AC**; CT-11 exact validFrom/validUntil | B07/B08/B16 | server-authoritative times (V1 comment), B07 design mentions skew | none accepted | **gap** | propose TC set (D-10) |
| 13 | Load test | CT-13 reference load (60 concurrent, p95 <= 2 s) | B16 | only historical `output/evidence/vt-048` (fake gateway, 60 tasks) | not a release run | not started | B16 |
| 14 | Expanded functionality | wallet/coupon/bundle/waitlist/guest/transfer/CSV/analytics/mobile | various | - | partly accepted | out of the critical path | do not prioritize ahead of rows 5-13 |

(AC counts were computed from `machine-readable-ac.json`.)

## 2. Reading the matrix

1. **Done and strong:** events, tickets, reservation concurrency, QR issuance, security of identity.
2. **Implemented but under-evidenced:** simulated payment. The code and live journeys exist, but 179 B05 TC need execution evidence; the instructor-visible "simulated purchase" depends on this.
3. **Not yet done and on the critical path:** check-in verification (B07, in progress), offline queue (B08), dashboard (B11), clock-skew and load testing (B16). These five items are the bulk of what a grader of APP-07 will look for and none is accepted.
4. **Gap in the BA itself:** clock-skew testing has no canonical FR/AC. The assignment names it; the baseline does not. A decision is needed (D-10): add TCs under FR-CHK-04/06 in B07/B08 without renumbering the baseline.
5. **Payment simplification helps this critical path**: excluding external VNPay frees review and QA effort for rows 5-13 (see `11-Remaining-Work-And-Priorities.md`).

## 3. Priority rule applied

Rows 3-13 are original instructor requirements and rank above any expanded product feature (row 14). Within a row, financial-safety and duplicate-admission tests rank above UI polish.
