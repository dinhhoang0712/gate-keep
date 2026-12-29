# 09 - Kafka Architecture (baseline v1.1)

> **Status: ROUND-2 REVISION PROPOSAL (baseline v1.1) for Technical Lead review. Not approved, not implemented.** Direction approved by the TL (ARCHITECTURE_DIRECTION_APPROVED); detailed design changes are proposals. Tags: VERIFIED = read in this repository/this phase; PROPOSED = design choice; UNVERIFIED = not checked at runtime; EXPERIMENT = must be proven in an isolated environment before implementation.

Detailed verification, failure classification and security options: **doc 29**. Summary:

## Topics
| Topic | Producer | Notes |
|---|---|---|
| `audit.events.identity.v1` / `.DLT` | identity-service relay | explicit provisioning; DLT partitions >= source |
| `audit.events.ticketing.v1` / `.DLT` | ticketing-platform relay | same |
No replay topic: recovery is a pull from the ledger through the same validator.

## Producer
Audit relay (doc 27): `acks=all`, `enable.idempotence=true`, bounded `delivery.timeout.ms`, asserted by test (TC-AUD-042). Key `<resourceType>|<resourceId>` (fallback eventId). Value: envelope JSON string (same headerless-JSON convention as existing apps).

## Consumer
Group `audit-service-ingest` subscribing to both source topics; topic implies expected `sourceService`. Manual acknowledgement after DB commit. Dedicated error handling (doc 29 section 2): transient -> pause + indefinite retry, never DLT; validation/integrity/mismatch -> sanitized failure row + sanitized DLT; unexpected -> bounded retries then quarantine. `max.poll.records` modest.

## Ordering and delivery (explicit limitations)
Order only per partition/key; **no global ordering**; relay workers and lease re-delivery also reorder. Consumers sort by `occurredAt`; `sourceSeq` is discovery order only. At-least-once + idempotent persistence; **no end-to-end exactly-once claim**.

## Verified environment (doc 29 section 1)
kafka-clients 3.7.2, spring-kafka 3.2.8 (Boot 3.3.10 BOM), cp-kafka 7.5.0 + ZooKeeper, single broker, no provisioning/retention/producer-acks configuration in the repository, PLAINTEXT listeners.
