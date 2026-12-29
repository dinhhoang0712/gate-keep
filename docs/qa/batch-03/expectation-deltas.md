# BATCH-03 — canonical expectation deltas (history)

Written for: Technical Lead. The original canonical TC definitions in `test-cases.csv/json` are **unchanged**; this file records where the executed expectation differs and why.

| TC | Original expectation | Executed expectation | Basis | Status |
|---|---|---|---|---|
| TC-EVT-09-01 | upload answers `201`; the served image content-type is `image/png` for a PNG upload | upload answers **`201 Created`** with `Location` (implemented in the closure round to follow the canonical text; each accepted upload creates a new image resource, there is no content de-duplication, so the idempotent-retry `200` case does not exist). Input PNG/JPEG is validated by decoding; the stored and served rendition is a normalised **JPEG** (`image/jpeg`, banner ≤ 1600×900, thumbnail ≤ 480×270) | ADR-B03-10 (re-encode strips metadata and active content and bounds size); Technical Lead approval of JPEG normalisation (final closure decision §4) | PASS |
| TC-EVT-07-03 | reserve at 09:59 / 10:00 / 12:00 around the sales-window boundary, and paying an old hold within its TTL | BATCH-03 part executed: catalog sales state, exclusive sale-end boundary, valid window changes, existing holds keep their TTL and historical data | the transaction-level reserve boundary scenarios belong to BATCH-04 reservation behaviour | PARTIAL — approved cross-batch disposition (see below) |
| TC-CONC-11 | transfer under the shared lock comprehensively | focused regression only (lock path inspected; `CanonicalConcurrencyMatrixIT#M4/#M5`) | Technical Lead conditional deferral to BATCH-06 | DEFERRED (approved) |
| TC-MON-06 | PD-16 allocation `[5001,5001,5000,5000]` | not executed in BATCH-03 | owned and accepted by BATCH-04 | DEFERRED (approved) |

## Remaining assertions of TC-EVT-07-03 (owner: BATCH-04)

1. A reservation attempted at 09:59 (inside the window) succeeds; at 10:00 (exclusive sale end) it is refused with the sales-closed error; at 12:00 it is refused.
2. Paying an old hold within its TTL after the window changed is honoured.
3. Both assertions run through the reservation transaction (`ReserveTicketApplicationService`) that BATCH-04 changes; they must be executed when BATCH-04 is accepted.
