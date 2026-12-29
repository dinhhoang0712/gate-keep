# 27 - Source Ledger and Relay Revision (supersedes doc 08 sections 2-7)

> **Status: ROUND-2 REVISION PROPOSAL (baseline v1.1) for Technical Lead review. Not approved, not implemented.** Direction approved by the TL (ARCHITECTURE_DIRECTION_APPROVED); detailed design changes are proposals. Tags: VERIFIED = read in this repository/this phase; PROPOSED = design choice; UNVERIFIED = not checked at runtime; EXPERIMENT = must be proven in an isolated environment before implementation.

## 1. Why the v1.0 ledger was revised
v1.0 put `published_at` and `publish_attempts` on the audit row and relied on the relay holding row locks (as the existing relay does). VERIFIED in the existing relay: `relayPendingEvents()` is `@Transactional`, selects up to 100 rows `FOR UPDATE SKIP LOCKED` and calls `kafkaTemplate.send(...).get(5s)` for each row **inside that transaction** - the row locks and a JDBC connection stay held across network I/O (worst case ~100 x 5 s). D-A03 requires immutable content separated from mutable delivery state and no DB lock during Kafka I/O.

## 2. Tables (illustrative DDL, NOT a migration; numbers per D-A17 at BATCH-12)
```sql
CREATE TABLE audit_source_event (            -- IMMUTABLE
  source_seq     BIGSERIAL    PRIMARY KEY,     -- discovery order only; NOT commit order
  event_id       UUID         NOT NULL UNIQUE,
  schema_version VARCHAR(8)   NOT NULL,
  fingerprint    CHAR(64)     NOT NULL CHECK (fingerprint ~ '^[0-9a-f]{64}$'),
  envelope       JSONB        NOT NULL,        -- complete envelope incl. fingerprint
  occurred_at    TIMESTAMPTZ  NOT NULL,        -- source server time (UTC)
  created_at     TIMESTAMPTZ  NOT NULL DEFAULT now()
);
-- trigger: BEFORE UPDATE OR DELETE raises; BEFORE TRUNCATE raises; no role holds UPDATE/DELETE/TRUNCATE

CREATE TABLE audit_delivery_state (          -- MUTABLE
  event_id         UUID PRIMARY KEY REFERENCES audit_source_event (event_id),   -- same database: FK allowed
  status           VARCHAR(10) NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING','CLAIMED','PUBLISHED')),
  claim_owner      VARCHAR(64),
  claim_token      UUID,
  lease_expires_at TIMESTAMPTZ,
  attempts         INT         NOT NULL DEFAULT 0,
  next_attempt_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
  last_error       VARCHAR(200),
  published_at     TIMESTAMPTZ,
  updated_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
  CONSTRAINT chk_claim_shape CHECK ((status = 'CLAIMED') = (claim_token IS NOT NULL AND lease_expires_at IS NOT NULL)),
  CONSTRAINT chk_published   CHECK ((status = 'PUBLISHED') = (published_at IS NOT NULL))
);
CREATE INDEX idx_delivery_open ON audit_delivery_state (next_attempt_at) WHERE status <> 'PUBLISHED';
```
Both tables exist in `identity_service` and `ticketing_platform`. No cross-database FK. PUBLISHED rows are kept (D-A08); the partial index keeps the hot set small.

## 3. Atomic creation
In the **business transaction** (or in the `REQUIRES_NEW` transaction for denied/failed operations, doc 08 section 5) the application inserts one `audit_source_event` row and one `audit_delivery_state` row (`PENDING`). Both commit or both roll back. Rejected alternative: create delivery state lazily by anti-join - it reintroduces a scan of the immutable table and a window where an event has no delivery record.
The ledger insert is the **last** statement of the transaction: it takes no lock on shared business rows, so the lock order of B06/B07 is unchanged (doc 31).

## 4. Relay algorithm (no lock during Kafka I/O)
```
loop every ~1-2 s per worker (no @Transactional on the loop itself):
  -- T1 CLAIM (short transaction, committed before any network call)
  WITH c AS (
    SELECT event_id FROM audit_delivery_state
     WHERE status <> 'PUBLISHED' AND next_attempt_at <= now()
       AND (status = 'PENDING' OR lease_expires_at < now())      -- expired lease = reclaimable
     ORDER BY next_attempt_at, event_id LIMIT :batch FOR UPDATE SKIP LOCKED)
  UPDATE audit_delivery_state d
     SET status='CLAIMED', claim_owner=:worker, claim_token=gen_random_uuid(),
         lease_expires_at = now() + :lease, attempts = attempts + 1, updated_at = now()
    FROM c WHERE d.event_id = c.event_id
  RETURNING d.event_id, d.claim_token;                           -- COMMIT: locks released
  -- NETWORK: read envelope from audit_source_event (plain SELECT), producer.send(...) and wait ack. No transaction open.
  -- T2 ACK (short transaction)
  UPDATE audit_delivery_state SET status='PUBLISHED', published_at=now(), claim_owner=NULL, claim_token=NULL, lease_expires_at=NULL, updated_at=now()
   WHERE event_id=:id AND claim_token=:token AND status='CLAIMED';  -- 0 rows => lease lost; harmless duplicate
  -- on send failure: T2' UPDATE SET status='PENDING', next_attempt_at = now() + backoff(attempts), last_error=:code, claim_token=NULL ... WHERE event_id=:id AND claim_token=:token
```
Parameters (PROPOSED, to be tuned by E-02): batch 100, lease 60 s (> producer `delivery.timeout.ms` e.g. 30 s), backoff 1 s doubling to 5 min cap, alert when `attempts >= 10` or oldest pending age > 5 min. Time comes from the database (`now()`), never from application clocks, so lease comparisons use one clock.

## 5. Semantics
| Property | Statement |
|---|---|
| Lease ownership | `claim_token` is a fence: only the holder of the current token may acknowledge or fail the row |
| Lease expiration | `lease_expires_at < now()` makes a CLAIMED row eligible for the next claim query; no separate sweeper |
| Publication | producer `acks=all`, idempotence on, bounded `delivery.timeout.ms`; ack confirms **broker** receipt only |
| Acknowledgement | T2 flips to PUBLISHED; PUBLISHED never means "stored centrally" (reconciliation, doc 28) |
| Delivery guarantee | at-least-once; duplicates after lease expiry or lost T2 are expected and absorbed by idempotent ingest |
| Ordering | none guaranteed between events (multiple workers, retries, partitions); consumers must not rely on it |
| Poison row | never terminal: backoff capped, alert on attempts; envelope size is bounded by the schema so a permanent send failure indicates config/broker issues |

## 6. Crash recovery
| Crash point | State | Recovery |
|---|---|---|
| Before business commit | nothing persisted | none |
| After business commit, before any claim | PENDING | next claim |
| After T1, before send | CLAIMED, lease running | lease expires -> reclaimed |
| During send | CLAIMED | lease expires -> republished; broker may hold one copy already |
| After send ack, before T2 | CLAIMED | lease expires -> republished (duplicate) |
| After T2 | PUBLISHED | nothing |
| Worker stalls past lease, then acks | token mismatch if reclaimed | UPDATE affects 0 rows |
| Source service restart | state durable | workers resume |

## 7. Transition events: deterministic ids
For facts that are a unique state transition (device revoke, ticket void, event cancel, designation closure) the event id is a deterministic name-based UUID of `(resourceType, resourceId, transition)`. A second code path or a retry then hits `UNIQUE(event_id)` and cannot create a second permanent record (doc 31). Implementation without a new dependency: JDK `UUID.nameUUIDFromBytes` (version 3); decision on the UUID version is an implementation detail (E-12).

## 8. Relation to the existing outbox
Unchanged: `outbox_events`, `OutboxRelayPublisher`, `OutboxCleanupJob`. The audit relay is a separate component; the existing relay's `@Transactional`-around-send pattern is **not** copied. Rejected: reusing `outbox_events` (7-day cleanup, no immutability, mixed semantics).

## 9. Metrics
`audit_ledger_pending_total`, `audit_ledger_oldest_pending_seconds`, `audit_ledger_expired_leases_total`, `audit_ledger_ack_lost_total` (0-row acks), `audit_source_write_failures_total`. No payload values in metrics.

## 10. Experiments / tests
E-01, E-02; TC-AUD-006, 017, 040, 041, 045. AC-31..AC-34, AC-47.
