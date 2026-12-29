# 00 - Baseline and Handoff (BATCH-06 Phase 01)

Date: 2026-12-12. Scope: audit and planning only. Written for the Technical Lead review gate.

## Repository
| Item | Observed |
|---|---|
| Branch / HEAD | `main` @ `d153b0879ef43242f79aa9d8b2abab7faad57d75` (`d153b08`), equals `origin/main` |
| Working tree | clean at session start (before these artifacts); no staged changes |
| Tags | batch-02-v1.0, batch-03-v1.0, batch-04-v1.0, **batch-05-v1.0** (-> `d153b0879ef43242f79aa9d8b2abab7faad57d75`; local tag) |
| BATCH-05 checkpoint | **Immutable local checkpoint exists**: commits `45dc5cb`, `6fa38e4`, `d153b08` and tag `batch-05-v1.0` all on HEAD. No uncommitted BATCH-05 work, so no BATCH-05/06 mixing and no Git preparation review is outstanding. Tag is local only (not verified on the remote). |
| Migrations | V1..V17 files; Flyway applied max version 17, 17 successful rows; no V18 |
| Containers | postgres-ticketing-platform, postgres-identity-service, broker, zookeeper, kafka-ui, object-storage healthy |

## BA baseline
BA v2.1.1 `DECIDED_FOR_COURSE_SCOPE`. Files read: functional/TKT.md, functional/RFD.md, 04, 20, 23, 12 (grep), plus `requirements.json` (70 FR). Normalised sha256 policy (CRLF->LF only) is the one in `docs/ba/validate_baseline.py`; hashes of everything produced here are in `manifest.json`.

## Database baseline (read-only SELECTs, `SET default_transaction_read_only=on`)
| Measure | BATCH-05 report | Observed | Reconciliation |
|---|---|---|---|
| Accounts (identity DB, `users`) | 120 | 120 | match |
| Events | 60 | 60 (42 PUBLISHED, 12 DRAFT, 6 CANCELLED) | match |
| Ticket types | 200 | 200 | match |
| Reservations | 436 | 436 distinct `tickets.reservation_id` (no reservations table) | match |
| Tickets | 753 | 753 (511 ISSUED, 241 CANCELLED, 1 RESERVED); all `source=PURCHASE`, all `transfer_count=0` | match; **no transferred ticket exists in the database** |
| Payments (`payment_requests`) | 304 | 304 (FREE/COMPLETED 46, MOCK/COMPLETED 229, MOCK/FAILED 28, VNPAY_SANDBOX/PENDING 1) | match |
| Flyway | V17 | 17 | match |
| Financial cases / dispositions | - | 0 / 0 | none open; 0 ISSUED tickets on cancelled events |
| Refunds | - | refund_state NONE for all 304; refunded_at null for all | no refund ever executed |
| checkin_devices | - | 4, all REVOKED, all event-less (global) | no event-scoped (offline-authority) device now |
| checkin_records | - | 4 ACCEPTED + 4 DUPLICATE, ticket ids absent from `tickets` | see OI-B06-02 |
| voided_tickets | - | 274 rows, none matches `tickets` | see OI-B06-01 |
| outbox_events | - | 1719, 0 unpublished | healthy |

No row was changed to match expected counts.

## Unresolved historical VNPay payment (preserved)
Reservation `5b57661f-e469-4cf3-b726-d7d245ea3154` -> payment_request_id **`d6344a95-3f9e-476f-8191-be5268d0a915`**, provider VNPAY, environment VNPAY_SANDBOX, status PENDING, reconciliation_state SCHEDULED, refund_state NONE, amount_cents 12,000,000 (= 120,000 VND at the project's 1/100 VND unit, D-14), 1 ticket in RESERVED. Event `46d897b4-d6c6-4023-a8dc-56817e1a4733` (from the BATCH-05 handoff, not re-queried). Nothing in BATCH-06 may edit, delete, release or re-provider it (DEC-B06-12). Actual VNPay initiation/recovery/refund stay disabled.

## Handoff items inherited from BATCH-05
See 12-Cross-Batch-Dependencies and `docs/design/batch-05/15-BATCH-06-Handoff.md`. BATCH-05 is *accepted with deferred dependencies*; this phase does not treat its 188-TC matrix as proof (see 09 and 12).
