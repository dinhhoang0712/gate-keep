# 05 - Database Integrity Audit (read-only)

## `tickets` (from `pg_indexes`, `pg_constraint`)
Constraints: `tickets_pkey(id)`, `UNIQUE(ticket_id)`, `chk_tickets_status` (value list only), `chk_tickets_price >= 0`, FKs to `events(event_id)` and `ticket_types(ticket_type_id)`.
Indexes: reservation, event, ticket_type, owner(+created_at), partial RESERVED owner/expiry/id.
**Absent:** any constraint or index on `transferred_from`; CHECK on `transfer_count`; FK or uniqueness for lineage; `root_ticket_id`; any link from `tickets.reservation_id` to a reservation table (reservation is a group key); any DB-level rule that a ticket in state ISSUED implies a COMPLETED payment.

## Other tables
`voided_tickets(ticket_id PK, reason, voided_at)` - no FK; `checkin_records` - UNIQUE(idempotency_key) and partial UNIQUE (ticket_id, entry_no) WHERE ACCEPTED (V8), no FK to tickets; `checkin_devices` (event_id nullable = global device); `payment_requests` (34 columns incl. refund_*); `payment_financial_cases`, `payment_dispositions` (V17). Table list: checkin_devices, checkin_records, coupons, event_images, event_views, events, flyway_schema_history, outbox_events, payment_dispositions, payment_financial_cases, payment_provider_events, payment_requests, ticket_email_deliveries, ticket_types, tickets, voided_tickets, waitlist_entries.

## Data observations
- 0 ticket rows with source TRANSFER; lineage columns are unexercised in the live DB.
- 274 `voided_tickets` rows (all "transferred to another account") match no ticket (OI-B06-01). 8 `checkin_records` refer to absent tickets (OI-B06-02). Not touched.
- All 304 payments `refund_state=NONE`.

## Transactional consistency
Issuance, transfer, void and refund application are each one transaction with outbox writes in-transaction (outbox pattern). Refund claim: DB-only tx, provider call outside any tx, outcome applied in a later tx.

Proposals: 14-Migration-Proposal (V18, not created).
