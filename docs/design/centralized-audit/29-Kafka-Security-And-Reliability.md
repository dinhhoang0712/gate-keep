# 29 - Kafka Security and Reliability

> **Status: ROUND-2 REVISION PROPOSAL (baseline v1.1) for Technical Lead review. Not approved, not implemented.** Direction approved by the TL (ARCHITECTURE_DIRECTION_APPROVED); detailed design changes are proposals. Tags: VERIFIED = read in this repository/this phase; PROPOSED = design choice; UNVERIFIED = not checked at runtime; EXPERIMENT = must be proven in an isolated environment before implementation.

## 1. Verified facts and what remains unverified
| Topic | Finding | Evidence / state |
|---|---|---|
| Versions | spring-boot-starter-parent 3.3.10; BOM sets kafka-clients 3.7.2 and spring-kafka 3.2.8; neither pom overrides them; broker image confluentinc/cp-kafka:7.5.0 + ZooKeeper | VERIFIED: pom files, BOM and jars in the local Maven repository (read-only). Effective runtime classpath not printed (no dependency:tree run) |
| Topic provisioning | No `NewTopic`/`TopicBuilder`/`KafkaAdmin` in backend main code; compose sets no `KAFKA_AUTO_CREATE_TOPICS_ENABLE` (only `scripts/qa-isolated-stack.ps1` sets it true) | VERIFIED absence. Therefore topics exist only by broker auto-creation (default true, `num.partitions` default 1 are Kafka defaults, UNVERIFIED on the running broker - E-05) |
| DLT partition trap | `DeadLetterPublishingRecoverer` is configured to publish to `<topic>.DLT` on the SAME partition number (KafkaConsumerConfig). An auto-created DLT has 1 partition: a failure on partition 2 would target a non-existing partition | VERIFIED code; consequence UNVERIFIED at runtime (E-06). Audit topics must be provisioned explicitly with DLT partitions >= source partitions |
| Broker retention | No retention override in compose | VERIFIED absence; effective value = Kafka default (documented 168 h) UNVERIFIED (E-05). Not relied on: durability comes from the ledger |
| Producer acknowledgements / idempotence | Only serializers are configured; `acks`, `enable.idempotence`, `delivery.timeout.ms` unset | VERIFIED absence; kafka-clients >= 3.0 defaults to acks=all and idempotence on (KIP-679) - must be asserted by TC-AUD-042, not assumed. The audit relay sets them explicitly |
| Identity outbox cleanup | No deletion code for outbox_events anywhere in identity-service main (search for OutboxCleanup / deletePublished / DELETE FROM) | VERIFIED by search: identity outbox rows are never deleted (unlike the 7-day cleanup in ticketing). Not an audit source |
| DLT publication guarantees | `DeadLetterPublishingRecoverer` exposes `setFailIfSendResultIsError` and `setWaitForSendResultTimeout`; shared bean is built with defaults | VERIFIED members present in spring-kafka-3.2.8.jar; default values and 'record redelivered when the DLT send fails' behaviour UNVERIFIED (E-07). The audit consumer sets both explicitly |
| Pausing back-off | `ContainerPausingBackOffHandler` class exists in 3.2.8; `setBackOffHandler` was not found by a string scan of `DefaultErrorHandler`/`FailedRecordProcessor` | VERIFIED class; wiring (constructor vs setter) UNVERIFIED (E-07) |
| Network exposure | Broker ports bound to 127.0.0.1 on the host; listeners PLAINTEXT inside the compose network; identity 8087 and ticketing 8091 published on all interfaces | VERIFIED docker-compose.yml |

## 2. Audit-consumer failure classification (separate handler; the shared 30 s handler is not used)
| Class | Examples | Action | DLT? |
|---|---|---|---|
| TRANSIENT_INFRASTRUCTURE | DB unavailable, connection pool exhausted, deadlock, timeout, `TransientDataAccessException`, `DataAccessResourceFailureException`, `CannotGetJdbcConnectionException` | retry indefinitely with capped back-off (1 s -> 30 s); **pause the partitions and keep polling** so `max.poll.interval.ms` is not exceeded; commit nothing | NEVER |
| VALIDATION | invalid JSON, schema violation, forbidden field, non-canonical timestamp/number, duplicate key, fingerprint recomputation mismatch | record sanitized failure row; publish sanitized DLT record (ids + reason code, no payload); commit offset | YES |
| INTEGRITY | same eventId different fingerprint (`INTEGRITY_CONFLICT`), `SEQ_COLLISION` | failure row; DLT; alert; never overwrite | YES |
| SOURCE_MISMATCH | envelope.sourceService differs from the topic's source | failure row; DLT | YES |
| UNEXPECTED | anything not classified | bounded retries (proposal 5), then quarantine as UNEXPECTED_ERROR + alert (so one poison record cannot block a partition forever) | YES, after bounds |
| FAILURE_RECORDING_FAILS | DB down while recording a permanent failure | treated as TRANSIENT: handling is retried; nothing else can be stored either | NO (until recordable) |
Rules: valid events are never discarded or permanently quarantined merely because the audit database is down for a long time. The consumer parses the message itself inside a try block and builds failure records from ids and reason codes only; **it never forwards parser exception text** (Jackson messages quote input fragments and the default DLT headers carry exception messages/stack traces, which could leak a rejected secret into the DLT). Offsets are committed only after the DB transaction commits.

## 3. Topics (revised): source-specific
`audit.events.identity.v1`, `audit.events.ticketing.v1`, each with `.DLT`. Reason: ACLs bind a principal to a topic; with one shared topic every producer can write every source's events. The consumer maps topic -> expected `sourceService` and rejects mismatches. Explicit provisioning (partitions e.g. 3, retention e.g. 30 days, DLT retention longer, DLT partitions >= source) - method open (`NewTopic` beans in the audit service vs a script; E-06). Key: `<resourceType>|<resourceId>` (fallback eventId).

## 4. Producer authentication options (area D)
| Option | What it gives | Cost / dependency | Residual risk |
|---|---|---|---|
| A. Shared topic, PLAINTEXT, `sourceService` field + SHA-256 (v1.0) | nothing cryptographic: any client that reaches the broker can claim any source | none | Anyone on the compose network can inject or spoof any source. The fingerprint detects accidents, not forgery (it is public, unkeyed) |
| B. Source-specific topics, PLAINTEXT | naming separation and consumer-side SOURCE_MISMATCH check; prerequisite for ACLs | topic provisioning only | Spoofing still possible for anyone who can publish to a topic; detected only after the fact (ORPHAN_IN_CENTRAL) |
| C. B + SASL/SCRAM-SHA-512 + `kafka-acls` per principal (write only own topic; consumer read-only) | real producer authentication and authorization at the broker | compose/broker config change (shared contract), credentials in `.env`, client config in 3 apps, ZooKeeper-mode ACL authorizer on cp-kafka 7.5.0 - feasibility UNVERIFIED (E-08) | Compromised source credential can write that source's topic; TLS absent unless added (SASL_PLAINTEXT exposes credentials on the wire inside the compose network) |
| D. Mutual TLS | strong identity + encryption | PKI, keystores, rotation: heavy for the course project | operational complexity |
| E. Application-level envelope signature (per-source key, e.g. HMAC/Ed25519 over the fingerprint) | authenticates the producer independent of the transport; works with any broker | key distribution, rotation, verification code; interacts with the canonical fingerprint; DEFERRED with D-A11 | Key theft; replay of an old valid event is idempotent and harmless |

## 5. Recommendation and MVP threat model
Recommended baseline v1.1: **B now (cost ~0, enables everything else), C as the target if E-08 proves it fits the compose environment, E and D deferred.** If C is not adopted in the MVP the residual risk is explicit and accepted by the TL: *any process able to reach `broker:29092` can publish forged audit events*. Compensating controls that exist regardless: (1) idempotent insert never overwrites a real event; (2) forged events with random ids are detected as `ORPHAN_IN_CENTRAL`; (3) forged events reusing a real id are `INTEGRITY_CONFLICT`; (4) the ledger is the authority - a central row without a ledger row is evidence of tampering, not history. They detect, they do not prevent. D-A15 remains OPEN for the TL.
| Threat | Prevented by | Detected by | Residual |
|---|---|---|---|
| Forged event, new id | C (ACL) if adopted | ORPHAN_IN_CENTRAL | B-only: not prevented |
| Forged event, existing id | C | INTEGRITY_CONFLICT | not prevented under B |
| Replay of an old valid event | idempotent insert | duplicate metric | harmless |
| Modified in transit | fingerprint recomputation (accidental), E (deliberate) | VALIDATION failure | deliberate re-computation possible under A-D |
| Consumer impersonation / reading audit topics | C (read ACL) | - | audit payloads are allowlisted; no secrets |
| Broker disk loss / Kafka retention expiry | ledger + pull recovery (doc 30) | reconciliation | none for mandatory events |
| DLT leaks a secret via exception text | sanitized DLT records, no default exception headers | TC-AUD-019 | none expected |
| Poison message blocks a partition | UNEXPECTED bound + quarantine | alert | partition blocked during DB outage by design |

## 6. Experiments / tests
E-05, E-06, E-07, E-08. TC-AUD-002, 009, 019, 042, 044. AC-38..AC-42.
