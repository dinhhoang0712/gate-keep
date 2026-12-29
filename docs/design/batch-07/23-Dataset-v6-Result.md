# 23 - Standard Dataset v6.0 (applied)

Seeder: `backend/ticketing-platform/scripts/seed-standard-checkin-dataset-v6.mjs` (`dry-run` | `apply` | `validate`; Node, no dependency). Created **only through the public APIs** (events, ticket types, guest invitations, device registration, real scans, event cancellation). No SQL write, no fabricated ACCEPTED row, no payment, no refund, no baseline row edited or deleted. A second `apply` is refused while `seed-manifest-v6.json` exists (`--another-copy` creates an additive copy).

| Scenario | Fixture | Result recorded |
|---|---|---|
| DS6-01 | A: single-entry ticket | ACCEPTED entry 1 (then DS6-09 replay returns the same result, no new row) |
| DS6-02 | A: two-entry ticket | ACCEPTED 1/2 (one entry left) |
| DS6-03 | A: ticket admitted at DEV-1, re-scanned at global DEV-2 | ACCEPTED then DUPLICATE |
| DS6-04 | A: four unused single-entry tickets | untouched, ready for demos |
| DS6-05 | DEV-3 admits one ticket, is revoked, then scans | ACCEPTED, then DEVICE_REVOKED; accepted history kept |
| DS6-06 | ticket of event B at A-scoped DEV-1 | WRONG_EVENT (recorded under event B, the ticket's event) |
| DS6-07 | event C: one admission, event cancelled, 2 re-scans | ACCEPTED, then EVENT_CANCELLED x2 |
| DS6-08 | tampered QR | INVALID_SIGNATURE |

Devices: DS6-DEV-1 (event A), DS6-DEV-2 (global, created by ADMIN), DS6-DEV-3 (event A, revoked), DS6-DEV-4 (event B). Holders: the last four verified USER accounts of the standard roster. The three usable demo keys are in the git-ignored `output/local-runtime/dataset-v6-demo-devices.private.json`; the committed manifest (`docs/qa/batch-07/evidence/dataset/seed-manifest-v6.json`) has ids, counts and deltas only (no keys, no QR).

**Exact Development DB delta of `apply`** (before -> after, measured by read-only counts): events +3, ticket_types +6, tickets +11, checkin_devices +4, checkin_records +11 (ACCEPTED +5), payments 0, reservations 0, voided_tickets 0, payment_financial_cases 0 - equal to the plan's `expectedDeltas`. The protected VNPay payment string was identical before and after. `validate`: 12/12 checks PASS (history counts per event via the API, zero financial deltas, protected payment unchanged).
