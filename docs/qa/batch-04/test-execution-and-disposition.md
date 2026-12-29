# BATCH-04 — Test execution matrix, findings disposition, cross-batch obligations

Status values are real: PASS = executed in this working tree and passed; PARTIAL / NOT_RUN / DEFERRED as stated. Nothing here is an acceptance decision.

## 1. Execution evidence (this working tree, Windows, Java 21, PostgreSQL 16 Testcontainers)

| Suite | Result |
|---|---|
| Backend unit (`verify`) | 260 / 0 failures |
| Backend `verify -Pintegration-tests` (Stage A closure, after last production change) | 260 unit + 233 IT, 0 failures, BUILD SUCCESS |
| `CanonicalReservationApiIT` (added after closure run; test-only change) | 33 / 33 PASS (run alone) |
| `Batch04ReservationConcurrencyIT` | 14 / 14 (inside closure run) |
| `MigrationV16GuardIT` | 5 / 5 (isolated PG) |
| Inherited: `CanonicalLateIpnIT` 2/2, `CanonicalConcurrencyMatrixIT` 6/6, `CanonicalConcurrencyIT` 2/2, `EventAdmissionContentionIT`, `CanonicalEventApiIT` 84/84 | PASS |
| Frontend lint / unit (27) / build | PASS |
| Playwright mocked buyer suite | 20 / 20 |
| Playwright regression config | 117 passed, 1 skipped |
| Playwright **live** `batch04-web.live.spec.mjs` (real Identity + Ticketing + Vite) | 4 / 4 |
| BA validator (`docs/ba/validate_baseline.py`, jsonschema 4.26 in an isolated venv) | PASS 26/26; canonical requirements hash prefix `19f3ad2a…` unchanged |
| `docker compose --env-file .env.example config --quiet` | exit 0 |
| Dataset v3.0 `validate` / repeated `apply` | OK / no change in row counts |

Not executed: Identity-service regression (no Identity change in this batch), `playwright.batch03` live suite (assumes a 30-event catalog; dataset has 60), artifact validator `validate_batch03_artifacts.py` (BATCH-03-specific; no BATCH-04 equivalent written), VNPay sandbox flows.

## 2. Canonical test cases → executable evidence

All in `CanonicalReservationApiIT` (method names `TC_RES_xx_yy…`) unless noted. All PASS.

- TC-RES-01-01 … 01-12: PASS (01-02 unverified+outside window → 403; 01-05 inactive account → 403; 01-06 hidden DRAFT → 404; 01-07 cap 429 before quota 409).
- TC-RES-02-01..03: PASS (60 buyers vs 10 tickets → exactly 10 winners, only 201/409).
- TC-RES-03-01..04: PASS (exclusive boundary incl. 1 µs before; PENDING/COMPLETED protected; double run releases once; unresolved payment protected).
- TC-RES-04-01..03: PASS for 10th allowed / 11th blocked / concurrent. **PARTIAL for the "11th reserve request per IP per 60 s → 429" clause**: covered by `RateLimitFilterTest` (unit), not by an HTTP IT (the IT raises the limit).
- TC-RES-05-01..04: PASS (payment-vs-cancel race 10 rounds with strict status assertions).
- TC-TYP-02-01..03: PASS.
- Inherited TC-EVT-07-03 (reserve before start / at start / just before and at exclusive end / schedule change / payment inside TTL): PASS (`TC_EVT_07_03_reserveHonours…`); "payment after TTL" is covered by TC-RES-03 expiry cases.
- Inherited TC-MON-06: PASS at calculator (`PriceCalculatorTest`), persisted API (`[5001,5001,5000,5000]`), and Web (mocked Playwright, total 20 002). Live Web uses a bundle-size-1 type, so bundle allocation on the live UI is not exercised.
- The previously reported "251 designed cases" cannot be reproduced as enumerated ids from retained material; this matrix lists only cases that exist and ran.

## 3. Findings F04-01 … F04-27 disposition (only what evidence supports)

| Finding area | Disposition |
|---|---|
| Account-cap race (F04-01/03/19) | FIXED — advisory lock A (`0x0B04_0001`), cap recounted after lock; `Batch04ReservationConcurrencyIT`, TC-RES-04-03 |
| Validation precedence (F04-02) | FIXED — IT-verified 401→403→404→409→429→409→400 |
| Buyer cancel (F04-04) | FIXED — endpoint, ownership first, idempotent; real stale-entity defect found and fixed (scalar ownership check) |
| PD-16 allocation (F04-05/27) | FIXED — reservation-wide allocation + tests |
| Expiry boundary (F04-07) | FIXED — `now >= expiresAt` evaluated after locks |
| Unbounded/fragile expiry job (F04-08) | FIXED — keyset batches, per-item transactions |
| Reservation detail (F04-14) | FIXED — `GET /api/reservations/{id}` |
| Waitlist leave when cancel blocked (F04-06b) | FIXED — 409, entry stays OFFERED |
| Cancelled-event holds (F04-23) | FIXED — released by the same use case, bounded |
| Cap semantics (F04-22) | FIXED — physical RESERVED tickets per normalized owner |
| Route security (F04-25) | FIXED — SecurityConfig + CurrentAuthorityFilter; RateLimitFilter intentionally unchanged |
| Counter / status / price integrity (F04-12) | FIXED in code (V16); **applied to main DB** with validated constraints |
| F04-09/10/11/13/15/16/17/18/20/21/24/26 | NOT individually re-dispositioned in this pass (not claimed fixed); waitlist guest priority (F04-13) unchanged |

## 4. Disclosed deviations and open items

1. D-09: reserving a DRAFT event returns **404** (hidden), superseding the BATCH-03 matrix cell `Reserve × DRAFT = 409`; BATCH-03 docs not edited — needs TL confirmation.
2. Inherited fixture `CanonicalEventApiIT#TC_EVT_06_S2` used non-domain status `EXPIRED`; changed to real statuses because V16 forbids it.
3. Seeder used a gateway outcome value the MOCK provider ignores → 11 randomly failed payments; fixed and re-driven. Main DB keeps 13 FAILED payments (11 seeding history + 2 pre-existing) and their CANCELLED tickets as honest history.
4. Tag `batch-03-v1.0` exists locally but not on the remote; not pushed (Project Owner decision).
5. Final regression ran before the last test-only edits; production code unchanged since. A fresh full run is recommended before acceptance.
6. Nothing staged, committed or pushed; new/modified files are untracked or modified in the working tree.

## 5. Cross-batch obligations
- XB-16 (TC-EVT-07-03) and XB-18 (TC-MON-06): evidence provided above, awaiting TL closure.
- XB-19 refund execution for REFUND_REQUIRED holds → BATCH-05 (unchanged; this batch only releases the hold and preserves the obligation).
- Distributed rate limiting → BATCH-14.
