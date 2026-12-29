# 16 - Dataset v5.0 Plan (proposal; nothing seeded)

Existing: Standard Dataset v3.0 + v4.0 (manifest `docs/qa/batch-05/evidence/seed-manifest-v4.json`; seeder `backend/ticketing-platform/scripts/seed-standard-reservation-dataset-v4.ps1`, modes dry-run|validate|apply, additive, never truncates). Observed: 0 transferred tickets, 0 financial cases, 0 refunds, 4 revoked global devices.

Principles: use application workflows (reserve -> MOCK settle -> consume -> transfer/void API); no direct SQL inserts; **no fabricated VNPay success or provider refund**; manifest with deterministic fixture keys (uuid-v5 of `batch06:<key>` where an API lets ids be chosen, otherwise recorded after dry-run); dry-run -> validate -> apply; preservation check before/after.

| Key | Scenario | Notes |
|---|---|---|
| DS5-01 | original ISSUED MOCK ticket, never transferred | baseline |
| DS5-02 | first transfer (count 1) | child ISSUED, parent TRANSFERRED |
| DS5-03 | second transfer (count 2) | |
| DS5-04 | third transfer attempt on DS5-03 child -> 409 | negative evidence only |
| DS5-05 | historical transferred (terminal) tickets for list/UI | |
| DS5-06 | valid replacement QR + old QR rejected at gate | needs a global test device |
| DS5-07 | MOCK ticket VOID with non-financial disposition | |
| DS5-08 | event CANCELLED with issued MOCK ticket -> CAPTURE_ON_CANCELLED_EVENT_ISSUED case | |
| DS5-09 | refund-related ops case (Simulator profile on isolated DB only) | **not on main DB** |
| DS5-10 | boundary events: start = now+60m+/-, now+24h+/- | clock-controlled test DB |
| DS5-11 | event-scoped designated device (D-15 blocked refund) | |
| PRESERVE | payment d6344a95-3f9e-476f-8191-be5268d0a915, reservation 5b57661f-..., ticket RESERVED | byte-compare before/after |

Validation: dry-run prints plan and counts; validate asserts expected counts (current 753/304 plus manifest delta) and that no fixture touches the preserved rows; apply is a separate approval. Boundary scenarios (DS5-10) belong to isolated PostgreSQL, not the main database.

## Result note (closure)
Dataset v5.0 was not re-seeded in the closure turn. Additional `QA-B06-LIVE*` events/tickets created by the live Playwright runs are a separate, labelled fixture set (`docs/qa/batch-06/live-qa-fixture-inventory.csv`); they are not Dataset v5.0 statistics.
