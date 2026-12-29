# 14 - Ticketing Platform Integration

> **Status: PROPOSAL for Technical Lead review. Nothing here is approved or implemented.** Evidence tags: VERIFIED = read in this repository during this phase; PROPOSED = design choice; UNVERIFIED = not checked.

Modules stay as they are; the ledger lives in `shared` infrastructure (like `OutboxEventPublisherAdapter`), a port in `shared.application.port`, and each module calls the port from its application services (business logic stays in the owning module).

| Module | Events | Notes |
|---|---|---|
| catalog | AE-EVT-*, AE-RSV-*, AE-TKT-* | No history tables today (SRC-05/06): ledger becomes the first durable history; actor on void/transfer must be captured at call site |
| payment | AE-PAY-* | Reuse `payment_dispositions` semantics (actor, actor_role, previous/new state); **VNPay obligations and protected rows are never modified**; MOCK/FREE remain release scope |
| checkin | AE-DEV-*, AE-ADM-* | Docs 15 and 31; device events derive from the B07 durable record (XA-01, XA-16); deterministic transition ids |
| notification | none mandatory | `ticket_email_deliveries` is supplementary state |

## Rules
1. Ledger insert inside the module's existing `@Transactional` boundary.
2. No module imports the Audit Service client (there is none): the only outward path is the relay.
3. Authoritative tables are not duplicated; the envelope references them (`resource.id`, `metadata.record_id`).
4. Migration numbering waits for V19's fate (XB-B08-06).
