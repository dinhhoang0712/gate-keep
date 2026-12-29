# 21 - BATCH-06 Acceptance Record (authoritative)

Decision: **ACCEPTED_WITH_DEFERRED_DEPENDENCIES** — recorded by the Technical Lead (final acceptance message of the BATCH-06 closure turn). Release tag: `batch-06-v1.0` (local; not pushed).

## Accepted scope and evidence
- Backend 803 tests (354 unit/slice + 449 integration), 0 failures/errors/skips; `./mvnw -B -ntp verify -Pintegration-tests`, 20:25 min; retained reports `backend/ticketing-platform/target/{surefire,failsafe}-reports/` (build output, not committed) and `docs/qa/batch-06/evidence/regression-summary-closure.txt`.
- Frontend: lint clean, 35 unit, production build OK, Playwright 17 (11 actual live, 6 `[route-mock]`).
- 140 TC: 138 PASS, 1 DEFERRED (TC-ND-05), 1 supplementary GAP (TC-TKT-08-S1). This is **not** 140/140.
- 178 assertions: 172 mandatory PASS, 1 mandatory DEFERRED (A6-0123), 4 supplementary PASS, 1 supplementary open (A6-0097).
- Primary scope: 8 FR / 25 AC (FR-TKT-01..08). 23 AC fully verified; AC-TKT-06-01 (TC-ND-05 part) and AC-TKT-08-01 (TC-TKT-08-S1 part) carry the approved limitations. Shared FR-PAY-07: 3 AC verified (BATCH-05 owned, BATCH-06 lineage/transfer responsibilities reconciled by TC-RF-*, TC-CONC-TR-RF-01, TC-XB-*). Context FRs (PAY-10, CHK-04/05/06/07/09, EVT-10) are owned by other batches and have no BATCH-06 TC.
- Findings: F6-01..F6-14 (11 original findings F6-01..F6-11, plus F6-12 isolation incident P0, F6-13, F6-14) all fixed and verified; see `docs/qa/batch-06/findings.csv`.

## Approved limitations (visible, not closed)
- TC-ND-05 / A6-0123 → BATCH-11 (reporting has no MOCK_SIMULATED distinction).
- TC-TKT-08-S1 / A6-0097 → BATCH-12: the alert for a paid reservation that stays unissued for more than five minutes does not exist. Outstanding improvement (OI-B06-05).
- Historical anomalies (326 `voided_tickets` rows without a ticket: 274 provenance unproven + 52 confirmed contamination; 8 orphan `checkin_records`) preserved; investigation/cleanup → BATCH-12 (XB-B06-ISO-01). No cleanup authorized.
- Live QA fixtures (see below) preserved; controlled cleanup is a separate task needing authorization.
- Full device/online check-in → BATCH-07; offline sync and D-15 remaining → BATCH-08; external-provider interoperability not claimed; BATCH-05 DWP-TC-MAP debt; comprehensive isolated live regression → BATCH-15/16.

## Data reconciliation (read-only, Development database)
| Group | voided_tickets rows | events | tickets |
|---|---|---|---|
| Historical anomalies (no matching ticket) | 326 (274 + 52) | — | — |
| Standard Dataset v5.0 (events `Dataset v5.0*`) | 6 | 2 | 11 |
| BATCH-06 live QA fixtures (`QA-B06-LIVE*`, 9 runs) | 18 | 18 | 37 |
| Total | 350 | | |
The 24 rows above the 326 all join to existing tickets (6 Dataset v5.0 + 18 live QA) — none is classified as contamination. Exact identifiers: `docs/qa/batch-06/live-qa-fixture-inventory.csv`, `docs/qa/batch-06/evidence/playwright-live/live-fixtures-*.json`, `evidence/dataset/`, `evidence/anomalies/`. Live QA counts are not Standard Dataset statistics.

## Protected VNPay payment
`d6344a95-3f9e-476f-8191-be5268d0a915` / reservation `5b57661f-e469-4cf3-b726-d7d245ea3154`: PENDING, VNPAY_SANDBOX, 12,000,000, refund NONE, reconciliation SCHEDULED, ticket RESERVED — unchanged (evidence/protected-payment-*.txt).

## BATCH-07 handoff
Full online/offline device check-in gate, comprehensive `TC-XB-CHK-EC-01` regression, keep F6-08 guard, reuse `Batch06MessagingIT` and `LockOrderProbe` patterns. BATCH-07 is not started by this record.

## Evidence hygiene
Screenshots that displayed scannable QR images of valid Development tickets were removed during release preparation; the Playwright specs now mask `img[alt^="QR vé"]` in every screenshot, and the two Dataset-based screenshots were regenerated masked. No QR payload, token or credential is retained in evidence.
