# Database Migration Plan

## Scope

This plan covers database work proposed by GROUP-A through GROUP-C. It is
design-only; no migration was created or executed.

## Identity Service

| Change | Plan | Backfill/index | Compatibility |
| --- | --- | --- | --- |
| ADMIN mutation audit (WP-02) | New additive Flyway migration after V1 creates append-only `admin_user_audit` with actor/target/action/before/after/time. | Index `(target_user_id, created_at DESC)` and `(actor_user_id, created_at DESC)`. No existing-row backfill. | Keep V1 immutable. New table can be deployed before application code; rollback retains the table/history. |
| Token consumption (WP-03) | Likely no schema change: use conditional updates on current hash/type/expiry/used/revoked columns. | Existing unique token-hash indexes support lookup; inspect query plan before adding any index. | Preserve stored token hashes. Keep JPA persistence context clear/refresh after bulk updates. |
| Lockout serialization (WP-04) | No schema change for row locking; automatic lockout and last-admin coordination use WP-02's shared advisory guard. A throttle timestamp may require an additive column if it cannot be safely represented in the existing account state. | None initially; decide after persistence mapping review. | CR-IDN-001 is approved. All writers use the shared guard. |
| Password hash version (WP-05) | New/reset credentials use Argon2id; persist an explicit scheme marker and full encoded verifier. Current `password_hash` is VARCHAR(255); verify capacity and add an additive column/width migration if needed. | No bulk rehash. Legacy BCrypt verifies within safe boundary and upgrades after successful login. | Reader supports both schemes; rollback must retain Argon2id verification. Bouncy Castle provider dependency must be explicitly added and version-reviewed. |
| Validation bounds (WP-05) | No field width change; current email/full-name columns allow 255. | Optional DB check constraints are deferred until normalized write paths and legacy rows are audited. | Reject invalid requests at API before mutation. |
| Profile/pagination (WP-06) | No schema change. | Stable deterministic sort may use current primary key. | Public DTO and ADMIN DTO remain distinct. |

### Audit table proposal

`admin_user_audit` fields: generated ID, actor UUID/email snapshot, target UUID,
action, JSONB before values, JSONB after values, server timestamp. Keep history
after account lifecycle changes; do not cascade delete. Record only status and
sorted role names. No passwords, hashes, access/refresh tokens, verification or
reset tokens, raw service secrets, or unrelated PII.

## Ticketing Platform

WP-01 needs no Ticketing database change. Ticketing calls the Identity authority
endpoint and preserves existing local ownership checks.

WP-08A remains a read-only lookup with no new schema. WP-08B cannot define its
projection/schema until BATCH-05 resolves the authoritative source for alerts,
unresolved risk, dispositions, and evidence. Do not create invented alert
records or placeholder tables. Any approved source/history migration must be
additive and owned by the module responsible for that lifecycle.

## Operational safeguards

- Follow `docs/postgres-migration.md`; never edit an applied migration.
- Preserve existing Compose volumes and developer databases.
- Do not run volume deletion, schema reset, or destructive backfill.
- Migration rollback is forward-compatible application rollback; do not drop
  durable audit/history tables as routine rollback.
- Validate production-like PostgreSQL separately from H2; concurrency semantics
  require PostgreSQL 16 integration evidence.


## Password storage migration and rollback
New and reset credentials use encoded Argon2id with m=19,456 KiB, t=2, p=1, unique random salt; benchmark actual environment and concurrent login load before final approval. Retain legacy BCrypt verification and atomically upgrade on successful login with explicit scheme marker. Reject ambiguous legacy passwords beyond 72 UTF-8 bytes and direct users to password reset. Before migration inspect the actual hash column length and encoding; use additive Flyway changes only. A rollback image must understand Argon2id hashes or deployment must remain on the upgraded reader; reverting to BCrypt-only code after issuing Argon2id credentials strands those accounts. Never downgrade hashes, use a custom prehash, or store plaintext. No migration is created in this design-only change.
