# 16 - Security and Threat Model

> **Status: PROPOSAL for Technical Lead review. Nothing here is approved or implemented.** Evidence tags: VERIFIED = read in this repository during this phase; PROPOSED = design choice; UNVERIFIED = not checked.

## Never in audit events
Passwords; password hashes (unless a separately approved requirement); JWT access tokens; refresh tokens and `token_hash`; device API keys and `api_key_hash`; private keys; reusable signed QR payloads; DB credentials; unnecessary personal data (emails, names). Enforcement: producer allowlists, schema key denylist, consumer re-validation, log-redaction test (TC-AUD-019).

## Database privileges (proposal)
| Role | Privileges | Used by |
|---|---|---|
| audit_migrator | owner; DDL; Flyway | migration step only |
| audit_app | INSERT,SELECT audit_events; INSERT,SELECT,UPDATE failures/reconciliation/checkpoints; no DDL, no DELETE/TRUNCATE on audit_events | audit-service runtime |
| audit_maint | none in the MVP (no deletion exists, D-A08) | reserved for a future approved retention procedure |
| audit_readonly | SELECT | humans/BI, via approved path |
Triggers block UPDATE/DELETE on `audit_events` even for the owner unless the trigger is dropped; **a database superuser or table owner can still tamper** - this is stated, not hidden. Mitigation options: separate instance (D-A02), off-host backups, DEFERRED hash-chain checkpoints (D-A11).

## Threat model (STRIDE-oriented)
| Threat | Vector | Control | Residual |
|---|---|---|---|
| Spoofing a source | forged message on Kafka | fingerprint recheck; PLAINTEXT Kafka is an accepted risk (D-A15); optional HMAC/signature of envelope is DEFERRED | Anyone with broker write access can inject; reconciliation exposes events absent from source ledgers (CONFLICT/unknown ids) |
| Tampering with history | SQL UPDATE/DELETE | privileges + trigger | superuser/owner |
| Tampering in transit | modified payload | fingerprint recomputation | attacker who recomputes it (needs signature) |
| Repudiation | admin denies action | actor id + server-resolved roles + request/correlation ids | stale-role window closed by server-side resolution |
| Information disclosure | audit read by unauthorized | ADMIN-only, access log, no secrets stored | admin over-reading (access log) |
| Disclosure via payload | secret placed in metadata | allowlist+denylist | new field misuse caught by tests |
| DoS: ingestion flood | bad messages / DLT growth | bounded retries, failure rows, rate limits at sources | storage growth |
| DoS: unauthenticated check-in spam | each rejection audited (amplification) | B07 rate limits; D-A09 | needs load data |
| Elevation: audit as auth source | ticketing calls audit for decisions | forbidden by ADR-AUD-12; no client in ticketing | review |
| Replay abuse | admin replays to rewrite | replay preserves stored envelope; audited; idempotent | none |
| Service-to-service abuse | manifest API misuse | read-only credential, internal-only route (not in nginx) | key leakage (D-A06) |

## Round-2 additions
- **Producer authentication** (area D): detailed options and the MVP threat model are in doc 29; a `sourceService` field and an unkeyed SHA-256 do not authenticate a producer. Recommended: source-specific topics now, Kafka SASL/SCRAM + ACL if E-08 succeeds; residual risk if not adopted: anyone on the compose network can publish forged events, detected after the fact (ORPHAN_IN_CENTRAL / INTEGRITY_CONFLICT), not prevented.
- **Service credentials** (D-A06 APPROVED): dedicated, per source, read-only, valid only for `/internal/audit-source/**`; user JWTs rejected there; `/internal/` returns 404 at nginx (doc 32).
- **DLT leakage**: DLT records and failure rows carry ids and reason codes only; no parser/exception text (AC-41).
- **Data minimization** (D-A04): no email/IP by default; per-action allowlists.
- **Self-audit** (D-A12): export, replay, event detail and correlation trace create AuditEvents.

## Tamper-evident checkpoints (optional extension, DEFERRED - D-A11)
Periodic hash over `(event_id, fingerprint)` ranges, chained, with the head stored outside the database (file/WORM/off-host). Cost: complexity, key/anchor management. Value: detects owner-level edits after the fact, not prevention. Decide at B14 (D-A11).
