# 22 - Implementation Work Packages (PROPOSAL; blocked until BATCH-07 acceptance + delta audit + decisions)

Scope statements follow AGENTS.md: backend change stays in the ticketing platform **`checkin` module** (new designation/offline classes live there); the only cross-module touch is the existing `TicketUsagePort` adapter (`checkin/infrastructure/persistence/TicketUsageAdapter`, already in the checkin module) - no change to `catalog`/`payment` code is planned. Frontend changes are confined to the scanner (`/checkin`) and the event Devices tab. Touching routes, DTOs, migrations, Docker/nginx (D-B08-11) needs the named approvals. Focused tests only per work package (no full regression unless requested). Sizes are relative (S/M/L), not time estimates.

| WP | Title | Depends on | Likely files (new unless noted) | Contract/approval needed | Size | Exit (focused checks) |
|---|---|---|---|---|---|---|
| WP-0 | Post-B07 delta audit (doc 19) | B07 accepted | docs only | - | S | Delta report approved |
| WP-1 | Migration M8-1..6 | WP-0, D-B08-02/04/17, IC-4 | `db/migration/V<next>__offline_authority.sql` | new Flyway migration (forward-only) | M | `MigrationM8IT` (S35), preflight + dump/restore on scratch DB |
| WP-2 | Designation domain, rules and management API | WP-1 | `checkin/domain/model/OfflineDesignation*`, `application/service/OfflineDesignation*`, `web/OfflineDesignationController`, DTOs, `SecurityConfig` matchers (existing file) | routes 1-4, errors | M | TC-CHK-01-06/07, 06-05/06, S19, S20, S45, S48 |
| WP-3 | Certificate, snapshot, provisioning, JWKS second key | WP-2, D-B08-05/06/08/09 | `infrastructure/security/OfflineCertificateSigner`, `OfflineSnapshotBuilder`, provisioning controller; `JwksController` additive (catalog file - flag as cross-module) | route 5, new key/config | L | S02, S26, S31, S32 |
| WP-4 | Sync endpoint, watermark, closure | WP-1..3, D-B08-04 | `OfflineSyncApplicationService`, controller, repository adapter additions, `RateLimitFilter` rule (existing file) | route 6 | L | TC-CHK-07-01..05, S08-S11, S16-S18, S23, S27, S28, S33, S34, S46, S52 |
| WP-5 | D-15 refinement + financial guards tests | WP-2, WP-4, D-B08-02/15/18 | `TicketUsageAdapter` (existing), financial ITs | guard semantics | M | S12-S14, S21, S22, S29, S30, S36 |
| WP-6 | Locking and concurrency evidence | WP-2..5, IC-1..6 | `LockOrderProbe` usage, concurrency ITs | L8 position | M | S19-S23, S25, S26 (N>=25 each), pg_locks samples |
| WP-7 | Frontend offline module (verifier, store, queue, sync client) | WP-3, WP-4 contracts | `frontend/src/services/offline/*` (new), retire use of `checkinCrypto`/`checkinStore` | none beyond API | L | S01-S05, S24, S43, S44, S47 (node:test + IDB tests) |
| WP-8 | PWA hardening | WP-7, D-B08-10/11 | `frontend/checkinPwa.js`, registration in scanner page | scope/cache change | M | S06, S07 |
| WP-9 | Scanner UX + admin UX | WP-7, UX-01 components | `CheckinPage/*`, Devices tab | UI only | M | S38-S42, 06-01/04/07 |
| WP-10 | Dataset v7.0 seeder | v6.0 delivered | `scripts/seed-...-v7.ps1` | none | M | manifest idempotency |
| WP-11 | Documentation updates (F8-11) | WP-2..4 | `docs/api`, `docs/business-flows.md`, `docs/architecture.md` | - | S | S53 |
| WP-12 | Execution + evidence + acceptance record | all, D-B08-19 | `docs/qa/batch-08/*` | environment authorisation | M | all MANDATORY TCs with evidence |
| WP-13 | Physical phone verification | WP-8, D-B08-11 | evidence only | HTTPS | S | S49-S51 |

Critical path: WP-0 -> WP-1 -> WP-2 -> WP-3 -> WP-4 -> (WP-5, WP-6) -> WP-12; WP-7..9 parallel from WP-3/4 contracts.
Order of risk retirement: designation uniqueness (AC-CHK-01-06) and closure evidence first, because every later guard depends on them.
Stop rules: any change that would alter an existing route/DTO/event name, or weaken a BATCH-05/06/07 financial guard, stops the work package and returns to the Technical Lead.
