# 18 - Dataset v7.0 Plan (PLAN ONLY; nothing is seeded or mutated)

Standard Dataset **v6.0 is a BATCH-07 deliverable that does not exist yet** (D-B08-20, DEP-17). v7.0 is designed as an **additive overlay** on v6.0 (which is additive on v5.0). If v6.0 changes shape, this plan is re-baselined at the delta audit. The seeder will be a new script `scripts/seed-standard-offline-checkin-dataset-v7.ps1` with a manifest `seed-manifest-v7.json` (not created now; existing dataset scripts untouched).

## Determinism rules
- IDs: UUIDv5 over a fixed v7 namespace and the fixture key (e.g. `B8-DEV-AUTH`) - identical on every run and machine.
- All windows relative to a fixed anchor instant (`2027-03-01T10:00:00Z`); integration tests use the injectable `Clock`; live QA seeds absolute future timestamps derived from the anchor at seed time and records them in the manifest.
- Idempotent upsert by deterministic key; no DELETE, no volume reset; device API keys for fixtures are generated at seed time and written only to the ignored local manifest/`.env`-style file, never committed (AGENTS.md secrets rule).
- Marker prefix `B8-` on every label/name/reason; counts and md5 fingerprints recorded before/after.
- Preserved untouched: v5.0/v6.0 rows, BATCH-06 live QA fixtures and anomaly manifest, and the **protected pending VNPay payment** (never referenced, never refunded).

## Fixture map (`docs/qa/batch-08/dataset-v7-fixtures.json`)
| Required scenario | Fixture |
|---|---|
| Authorized offline device | `B8-DEV-AUTH` on `B8-EV-OPEN`, designation ACTIVE, valid certificate (exp anchor+8h), snapshot |
| Unauthorized device | `B8-DEV-UNAUTH` (event-scoped, no designation) |
| Revoked device | `B8-DEV-REVOKED` on `B8-EV-REVOKED`, designation TERMINATING, unsynced evidence rows |
| Replaced device | `B8-DEV-OLD` CLOSED_SYNCED -> `B8-DEV-NEW` ACTIVE on `B8-EV-REPLACED`; blocked replacement `B8-DEV-REPL-BLOCKED` while the predecessor on `B8-EV-REVOKED` is TERMINATING |
| Valid offline scan | `B8-T-VALID-01..20` (+ `B8-T-MULTI` me=3) |
| Duplicate offline scan | `B8-T-DUP-A/B`, queue fixture `B8-Q-CONFLICT` |
| Pending synchronization | `B8-Q-PENDING` (3), `B8-Q-100` (NFR-06) |
| Partial synchronization | `B8-Q-PARTIAL` (acked, duplicate, conflict, retry x2) |
| Successful synchronization | `B8-Q-SUCCESS` |
| Conflict | two-device same-ticket, reused key different payload |
| Expired window | `B8-T-LATE` (validUntil anchor+30min), `B8-Q-EXPIRED` |
| Historical authorization | `B8-Q-HISTORICAL` (closed designation, superseded certificates); `B8-DEV-LEGACY` + `B8-Q-LEGACY` (pre-B08 store) |
| Financially protected ticket | `B8-T-FIN-PROTECTED` (voluntary refund requested while authority unresolved), `B8-T-REFUND-HOLD`, `B8-T-TRANSFERRED`, `B8-T-VOID` |

Client-side queue fixtures are JSON used to seed IndexedDB inside Playwright (`page.evaluate`), never injected into a real user profile. One designation per event is respected: scenarios needing several authorities use separate events.

## Acceptance of the dataset (Phase 02)
Manifest with counts and md5 of the v7 rows; re-run produces identical manifest; running the seeder twice changes nothing; no row outside the `B8-` marker or fixture ids changes (before/after fingerprint of unrelated tables).
