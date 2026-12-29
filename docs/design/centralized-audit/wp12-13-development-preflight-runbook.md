# Development cutover: read-only preflight and procedure

Status: PREPARED, NOT EXECUTED against shared Development. Nothing below is run until the Project Owner authorizes the specific step.
Authorization gates are marked **[AUTH]**. Steps without a gate are read-only.

## 0. What is authorized today

| Step | Touches shared Development? | Needs authorization |
|---|---|---|
| Preflight scripts (`scripts/audit-cutover/preflight.sh`) | Reads only (`BEGIN READ ONLY … ROLLBACK`) | **[AUTH-1]** requested because it connects to shared databases |
| Backup (`pg_dump`) | Reads only, writes files outside the DB | **[AUTH-2]** |
| Apply migrations / replace services | Yes | **[AUTH-3]** |
| Historical dry-run | Reads (identity: writes nothing; see 4) | **[AUTH-4]** |
| Historical execute | Writes to the service's own audit ledger | **[AUTH-5]** |
| Disable legacy writers | Config change | **[AUTH-6]**, only after verification |
| Anything that deletes records or drops tables | — | **Never part of this cutover** |

Existing Development containers (do not recreate): `postgres-identity-service`, `postgres-ticketing-platform`, `broker`, `zookeeper`,
`kafka-ui`, `object-storage`. The compose file of this repository uses one `postgres` container, so the Development topology differs; the
scripts take the container, database and user as arguments.

## 1. Preflight (read-only) — [AUTH-1]

```
scripts/audit-cutover/preflight.sh <identity-pg-container> identity   <db> <user> out/preflight-identity.txt
scripts/audit-cutover/preflight.sh <ticketing-pg-container> ticketing <db> <user> out/preflight-ticketing.txt
```
Output is stored under `docs/qa/centralized-audit/phase12/dev-preflight/` after review (it contains counts and flyway rows only, no row data).

Acceptance of the preflight:

1. **Flyway history.** Every row `success = true`. Identity must end at V8 with the V4/V5 file names handled by the compatibility note
   (`wp12-04-identity-migration-history-compatibility-vi.md`); ticketing must end at V19 or V21 (V20/V21 = device revocation, BATCH-07). Any
   unexpected version, failed row, or checksum that differs from the acceptance tree (`acceptance-snapshot-manifest.txt`) stops the cutover.
2. **Audit objects absent** (`audit_source_event`, `audit_delivery_state`) unless a previous partial run exists; if present, stop and review.
3. **Inventory** (section 4/3 of each script) is recorded as the expected counts. Expected eligible rows are an upper bound; the dry-run is exact.
4. **Business baseline** (users, payment requests, provider events, voided tickets, tickets by status) is recorded; the same queries are re-run
   after cutover and must be identical, which proves no financial or account data changed.
5. **Time-zone evidence** (below).

### 1.1 Source time-zone evidence (legacy `TIMESTAMP` columns)

The two identity legacy tables store `TIMESTAMP` without zone. The writer used `Timestamp.from(Instant.now())` through JDBC, which stores the
wall time of the **JVM default time zone of the identity process**; the column default `CURRENT_TIMESTAMP` uses the **PostgreSQL session time zone**.
So the zone is not a property of the column; it is a property of how the writer ran. Collect, read-only:

| Evidence | Command |
|---|---|
| JVM zone of the running identity process | `docker exec identity-service sh -c 'date +%Z%z; echo "TZ=$TZ"'` and `docker inspect identity-service --format '{{json .Config.Env}}'` filtered for `TZ`/`user.timezone` (do not print other variables) |
| PostgreSQL zone | `SHOW timezone` (in the preflight output) |
| Whether the process ever ran outside a container | ask the owner; a host-run identity (e.g. Windows, local zone) writes local wall time |
| Reference records | after cutover step 3 the live events link legacy rows; the tool derives the offset from those pairs (`EVIDENCE_LINKED_LIVE_EVENTS`) |
| Independent anchor | the newest legacy row against a row with a real instant, e.g. `users.updated_at`/`created_at` if they are `TIMESTAMPTZ` |

Decision rule (TL ruling 1): UTC only if the evidence supports it. Pass `AUDIT_BACKFILL_SOURCE_TIMEZONE=<zone id>` only after the owner has
confirmed it in writing; the manifest then states `OPERATOR_CONFIRMED`. Without a confirmation and without reference records the tool imports
**nothing** from these two tables and reports `excluded:TIMEZONE_UNRESOLVED` (exit code 0 for dry-run; execute warns). Ticketing tables use
`TIMESTAMPTZ`/instants and are not affected.

## 2. Backup — [AUTH-2]

```
docker exec <pg> pg_dump -U <user> -Fc <db> > backup/<db>-<UTC-stamp>.dump      # both databases
docker exec <pg> pg_restore --list < backup/<file>.dump | head                   # readable
sha256sum backup/*.dump > backup/SHA256SUMS
```
A restore rehearsal into a scratch database (never the live one) is done once: `createdb <db>_restore_check; pg_restore -d <db>_restore_check`,
then the ledger/legacy row counts must equal the preflight. Rehearsed on the isolated stack in rehearsal step C6.

## 3. Deployment order — [AUTH-3]

1. Kafka security and topics (existing broker; SASL_PLAINTEXT is accepted for isolated Development only; TLS is BATCH-14).
2. Database roles for the services (`docker/postgres/provision-service-roles.sh` logic) and the audit database.
3. audit-service (migrations V1..V4), healthy, no producers yet.
4. identity-service and ticketing-platform with **relay disabled** (`AUDIT_RELAY_ENABLED=false`): applies V6..V8 / V22..V23; legacy writers stay **on**.
5. Smoke: login, one role change; the ledger gets the live event and the legacy row; the live event links the legacy row.
6. Time-zone decision (1.1) using the now-available reference records.

## 4. Historical import — [AUTH-4] dry-run, [AUTH-5] execute

One-shot container per service, web server off, relay off, own database account:
`AUDIT_BACKFILL_MODE=dry-run|execute|verify`, `AUDIT_BACKFILL_MANIFEST_PATH`, optional `AUDIT_BACKFILL_LIMIT` for staged runs.
`dry-run` and `verify` write nothing (no ledger row, no sequence value). Evidence per run: manifest JSON with per-source counters and the
SHA-256 of the sorted eligible event ids. Expected sequence:

1. `dry-run` → counts equal the preflight expectation (minus unsupported/incomplete rows, which are listed as exclusions).
2. `execute` with a small `LIMIT`, `verify`, then full `execute`; interrupted runs resume without duplicates.
3. `verify` exits 0; a second `execute` inserts nothing.
4. Overlap check: rows linked to live events are `ALREADY_PRESENT_LINKED_LIVE`; any `CONFLICT` stops the cutover for review (never overwritten).

## 5. Relay, reconciliation and read path

Enable relays; wait until every ledger row is `PUBLISHED`; compare source ledger and central store by event id and fingerprint (exact equality);
run reconciliation to completion with zero open MISSING/CONFLICT/ORPHAN; confirm `origin=IMPORTED` only for imported events; confirm an ADMIN
query through NGINX returns an imported event with its original time. Re-run the business baseline of section 1 — identical.

## 6. Legacy writer retirement — [AUTH-6], later

Only after sections 4 and 5 passed in Development and every dependent reader was re-checked (code search for readers of `admin_user_audit` and
`security_event`; at this snapshot none exist; operational dashboards and SQL reports outside the repository must be confirmed by the owner).
Set `AUDIT_LEGACY_ADMIN_USER_AUDIT_ENABLED=false` / `AUDIT_LEGACY_SECURITY_EVENT_ENABLED=false`; tables stay. Rollback = set back to `true`.

## 7. Rollback and recovery boundaries

| Point | Rollback |
|---|---|
| Before step 3 | nothing changed |
| After migrations (3.4) | additive objects only; restore the backup if the schema must return to the previous state (stop services first) |
| After dry-run | nothing to undo |
| After execute | imported events are append-only by design; reverting means restoring the pre-import backup of that database (rehearsed); central store is rebuilt by replay |
| After relay enablement | central events can be re-derived from the ledgers by reconciliation + replay; do not delete central rows by hand |
| After legacy writer off | flip the flag back |

## 8. Credential prerequisites

Rotate any credential that appeared in a log or a shared file before the cutover; real values live only in the ignored `.env`. Service accounts for
Kafka SCRAM and the audit database roles are created by the provisioning scripts; their passwords are never printed in reports.

## 9. Scripts and their verification (TL ruling, AUTH-1 readiness)

| Script | Purpose | Gate | Verified on an isolated PostgreSQL 16 (pre-cutover schema: identity V1,V4,V5; ticketing V1..V21) |
|---|---|---|---|
| `scripts/audit-cutover/preflight.sh` + `preflight-identity.sql` / `preflight-ticketing.sql` | flyway history, legacy inventory and eligibility upper bound, timestamp types, ledger presence, financial baseline, database/schema/owner/role/trigger inventory | AUTH-1 | ran rc=0 on both; output stored as `docs/qa/centralized-audit/phase13/auth1-isolated-verification/expected-preflight-*.txt` |
| `scripts/audit-cutover/preflight-env.sh` | container list, mounts, environment **key names** (values only for an allowlist of non-secret keys), clock inside the container | AUTH-1 | a dummy container with `DB_PASSWORD`/`*_API_KEY` leaked nothing (0 occurrences) |
| `scripts/audit-cutover/backup-and-verify.sh` | `pg_dump -Fc`, SHA-256, restore into a **throwaway** container, exact row-count comparison | AUTH-2 | identity 8 tables and ticketing 17 tables identical after restore; throwaway removed |

Safety properties (each tested): the SQL runs in `BEGIN READ ONLY … ROLLBACK` (a write inside the same transaction shape fails: `readonly-proof.txt`, user count unchanged);
`statement_timeout 20 s`, `lock_timeout 2 s`, idle-in-transaction 60 s, `LIMIT` on every listing, 90 s wall-clock bound per call; no password argument exists (authentication
happens inside the database container); `pg_authid` is never read (only `pg_roles`); output passes a redaction filter.
Not covered by the isolated run (to be observed at AUTH-1): the Kafka part. `preflight-env.sh` lists broker container metadata only; a topic/ACL listing needs the SCRAM
credential and is **not** attempted without it. The owner decides whether to provide a read-only Kafka credential for AUTH-1.
Expected differences on the real Development: more flyway rows (real checksums), real counts, Development role names, and the identity V2/V3 gap handled by the compatibility note.

## 10. Reporting of unresolved historical rows

Every manifest separates: `WOULD_INSERT/INSERTED` (migrated), `ALREADY_PRESENT*` (already audited), `excluded:<reason>` (not eligible by design, with reason),
`excluded:TIMEZONE_UNRESOLVED` (eligible except for the zone) and `CONFLICT`. The cutover is **not** declared complete while `TIMEZONE_UNRESOLVED` or `CONFLICT`
is non-zero; the report states migrated and unresolved counts side by side and never a single "migrated" figure.

## 11. Gates AUTH-2 … AUTH-6 (prepared, never automatic)

| Gate | Preconditions | Evidence required before the next gate |
|---|---|---|
| AUTH-2 backup | AUTH-1 accepted | dump + SHA-256 + restore verification (`backup-and-verify.sh`) for both databases; **no migration before this passes** |
| AUTH-3 migrate and deploy | AUTH-2 verified; volumes preserved (no `down -v`, no volume removal); MOCK/FREE kept, VNPay disabled | flyway history success, services healthy, business baseline of preflight sections 5/7 identical |
| AUTH-4 dry-run | AUTH-3 done; time-zone decision recorded | manifest counts equal the preflight upper bound minus exclusions; no ledger change |
| AUTH-5 execute | AUTH-4 reviewed | idempotent re-run inserts 0; verify exits 0; source-ledger vs central equality; zero open reconciliation items; unresolved rows reported |
| AUTH-6 disable legacy writers | AUTH-5 + owner confirmation that no external reader uses `admin_user_audit`/`security_event` | flag flipped, new events still audited; **tables are never dropped** |

### Credential remediation (previously exposed Development database credential)
During AUTH-3 (the controlled deployment, when services restart anyway): create the new credential in the ignored `.env`/secret store (never in a report or script);
the owner runs `ALTER ROLE <role> PASSWORD …` out of band; restart the dependent service; verify it connects with the new value and that the old value is rejected;
record only "rotated at <time>" in the evidence. If the exposed credential belongs to a shared superuser role, rotate it last, after all dependants use their own runtime roles.
