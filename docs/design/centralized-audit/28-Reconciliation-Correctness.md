# 28 - Reconciliation Correctness (supersedes doc 11 section 'Algorithm')

> **Status: ROUND-2 REVISION PROPOSAL (baseline v1.1) for Technical Lead review. Not approved, not implemented.** Direction approved by the TL (ARCHITECTURE_DIRECTION_APPROVED); detailed design changes are proposals. Tags: VERIFIED = read in this repository/this phase; PROPOSED = design choice; UNVERIFIED = not checked at runtime; EXPERIMENT = must be proven in an isolated environment before implementation.

## 1. What was wrong in v1.0
v1.0 advanced `verified_through_seq` to a `maxStableSeq` and trusted a 120 s "stability lag". Two flaws:
1. **Sequence order is not commit order.** `BIGSERIAL` values are allocated at insert time (`nextval` is non-transactional); transaction T1 can take 100, transaction T2 takes 101 and commits, and T1 commits minutes later. A scan that reached 101 and moved a watermark above 100 never looks at 100 again.
2. **A time window is not a guarantee.** Any transaction held longer than the window (stuck connection, debugger, prepared transaction) defeats it.
Therefore `MAX(source_seq)` and any window are **not** used for correctness anywhere.

## 2. Principle
Completeness is a property of **set difference by event id over the whole scope**, recomputed every run. A run does not remember "what was verified"; it re-derives it. The sequence number is only a paging convenience (never used) - the manifest is keyed by `event_id`.

## 3. Source manifest endpoint (internal, read-only, dedicated service credential - D-A06)
- `GET /internal/audit-source/manifest?afterEventId=<uuid|null>&limit=1000` -> `[{eventId, fingerprint, deliveryStatus, publishedAt, createdAt}]`, ordered by `event_id` ascending (UUID byte order), `nextAfterEventId`. Keyset on the UNIQUE `event_id` index; no OFFSET; each page is its own short read transaction (READ COMMITTED).
- `GET /internal/audit-source/events/{eventId}` -> the stored envelope or 404 (point lookup, used for orphan confirmation and gap ingestion).
- Not routed through nginx (doc 32). No payload other than ids/fingerprints/status in the manifest.

## 4. Algorithm (per source; sources: identity-service, ticketing-platform; `audit-service` self-events are central-origin and are not reconciled)
```
run = INSERT audit_reconciliation_runs (source, started_at=now(), status=RUNNING)
cursor = null
repeat:
  page = manifest(afterEventId=cursor, limit=1000)            -- on failure: run.status = SOURCE_UNAVAILABLE, STOP (no items created from a failed page)
  lo, hi = first/last eventId of page (or end of space)
  central = SELECT event_id, fingerprint FROM audit_events
             WHERE source_service=:s AND event_id > :cursor AND event_id <= :hi          -- same id interval, no overlap gaps
  merge-compare the two sorted lists:
     in page, not in central ........ classify (section 5); open/refresh an item
     in both, fingerprint differs ... CONFLICT item (security-relevant)
     in both, equal ................. matched; close any open item for the id
     in central, not in page ........ ORPHAN candidate -> source point lookup; 404 => ORPHAN_IN_CENTRAL item; 200 => ignore (page was read before that row committed)
  cursor = hi
until page is the last
run.status = COMPLETED; checkpoint = (run_id, started_at, source_count, central_count, open_item_count)
```
Pages for the interval after the last source event id still compare the central tail (orphan detection for ids greater than every source id).

## 5. Classification (labels are operational; they never gate correctness)
| Kind | Condition |
|---|---|
| NOT_YET_PUBLISHED | absent centrally; deliveryStatus != PUBLISHED |
| PUBLISHED_NOT_INGESTED | absent centrally; PUBLISHED; no failure/DLT evidence; younger than the ingest SLA (proposal 10 min) |
| IN_DLT | absent centrally; an audit_ingestion_failures row exists for the id (unresolved) |
| MISSING_IN_CENTRAL | absent centrally; PUBLISHED; older than the ingest SLA; no failure evidence |
| CONFLICT | central fingerprint differs from the source fingerprint |
| SOURCE_UNAVAILABLE | a manifest/lookup call failed; run-level status, no per-event MISSING is derived from it |
| ORPHAN_IN_CENTRAL | central event id absent in the source ledger after a point lookup (forged/injected event or source-ledger regression); added beyond the 7 required kinds because of the Kafka threat model (doc 29) |
| DUPLICATE | benign: duplicate deliveries are absorbed by idempotent insert and counted as a metric (audit_ingest_duplicates_total); no per-event row is stored because audit_events is append-only and has no mutable counter. Deviation to be accepted by the TL |
Every non-matched, non-benign id keeps an OPEN item until a later run finds it matched; an item is never closed by age.

## 6. Why late commits cannot be overlooked
Let e commit at time t. Any run **started after t** reads manifest pages with READ COMMITTED snapshots taken after t, so e appears in the page covering its `event_id`. Either e is already central (matched) or it becomes a discrepancy and is ingested from the ledger. A run that started before t may miss e - but the next run cannot, and no state ("watermark") from the earlier run can hide e, because nothing is carried over. Therefore e is verified by the first run that starts after its commit, **regardless of sequence order, transaction duration or elapsed time**. Pages are read at different instants within one run; a row committing mid-run may or may not be seen, which is harmless for the same reason.
Hold-up cases: a transaction stuck for hours is simply invisible until it commits, exactly like any other uncommitted business data.

## 7. Checkpoint semantics (audit_source_checkpoints)
`last_complete_run_id`, `last_complete_started_at`, counts, `open_discrepancies`. Meaning: "every event of this source committed before `last_complete_started_at` was, at run time, matched or has an open item". It is **not** a skip-watermark (the next run starts from scratch) and **not** a deletion permit (D-A08).

## 8. Scheduling and cost
Default: run on demand and on a slow schedule (proposal hourly in development; the interval is a parameter). Cost O(N) manifest rows per run: 1,000 rows per page, so 1,000,000 events = 1,000 calls. Measure with E-04. If the cost becomes a problem, **exact** optimizations exist but are deferred (EXPERIMENT, not needed for MVP correctness):
- Bucket digests: source returns per event-id-prefix bucket `(count, sha256 of sorted "eventId:fingerprint")`; only differing buckets are paged. Exact (cryptographic equality of the full set), not count-only.
- Transaction-horizon incremental scan: store `tx_id xid8 DEFAULT pg_current_xact_id()` on ledger rows and scan only rows with `tx_id < pg_snapshot_xmin(pg_current_snapshot())` since the previous horizon. Exact, but the horizon can be held back by unrelated long transactions in that database and needs proof under PG16 (UNVERIFIED).

## 9. Gap ingestion
For MISSING_IN_CENTRAL (and, by operator choice, IN_DLT after the producer is fixed): fetch envelope via the point endpoint, pass through the same validator/idempotent insert as the Kafka consumer (including `SOURCE_MISMATCH` check). Original eventId, occurredAt, actor, fingerprint preserved; if the source returns 404, the result is `UNRECOVERABLE` and nothing is synthesized.

## 10. Test design
TC-AUD-013 (held transaction: allocate seq N, commit N+1.., run twice, commit N, run again - N found; assertions never reference MAX(seq) or time), E-03, E-04, E-10. AC-35..AC-37, AC-43.
