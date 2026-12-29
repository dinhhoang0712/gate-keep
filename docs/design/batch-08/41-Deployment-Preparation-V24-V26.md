# BATCH-08 deployment preparation (PREPARATION ONLY — nothing here is applied to shared Development)

Status: prepared for the final integration verification. Applying any of this to Development, or replacing its running services, needs separate Project Owner authorization. MOCK/FREE payment stays enabled; VNPay initiation, recovery and refund stay disabled; no financial data is modified by any step below.

## 1. Migration plan V24 → V26 (ticketing-platform, Flyway, additive only)
| Version | Content | Effect on existing data |
|---|---|---|
| V24 `offline_authority` | tables `offline_designations`, `offline_snapshots`, `offline_snapshot_denied` + partial unique indexes (one open authority per event and per device) | none (new tables) |
| V25 `offline_observations` | tables `offline_sync_batches`, `offline_observations` (FK to `checkin_records`) | none (new tables) |
| V26 `offline_reconciliation` | `offline_observations.reconciliation_status` (default `NONE`), `recovered_by`, `offline_sync_batches.close_candidate` (default false), checks and a partial index | existing rows get neutral defaults; nothing is reclassified |
Evidence: `MigrationV24OfflineAuthorityIT`, `MigrationV26OfflineReconciliationIT` (populated V25 → V26, pre-V26 columns byte-identical, relationships and invariants intact, `flyway validate`).
Procedure (when authorized): 1) logical backup of the ticketing database (`pg_dump`, per docs/postgres-migration.md); 2) deploy the new ticketing image — Flyway applies V24–V26 on start (the runtime role cannot alter the ledger); 3) check `flyway_schema_history` shows 24, 25, 26 successful; 4) smoke: `GET /actuator/health`, a device sync answers 401 without a key.
Compatibility: the migrations are backward compatible with the previous application version (new tables/columns with defaults), so a rolled-back image still runs on the migrated schema. Flyway has no down scripts; do not edit an applied migration.

## 2. External Trust Bundle signing key (D-B08-43)
Never the JWT or QR key; RSA ≥ 2048, PKCS#8 PEM, outside the repository, read-only mount, stable across restarts, explicit kid. Fail-closed: unset/invalid → bundle endpoints answer 503 and nothing is issued.
```
TICKETING_CHECKIN_OFFLINE_BUNDLE_SIGNING_KEY_PATH=/run/secrets/bundle-key.pem
TICKETING_CHECKIN_OFFLINE_BUNDLE_KEY_ID=<explicit-kid>
TICKETING_CHECKIN_OFFLINE_BUNDLE_RETIRING_KEYS=<old-kid>=/run/secrets/old-bundle-public.pem   # only during a rotation
TICKETING_CHECKIN_OFFLINE_BUNDLE_TTL_SECONDS=21600                                              # default
```
Generate (example, outside the repo): `openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:3072 -out bundle-key.pem` (PKCS#8). Mount as a secret; never commit. Operators pin the public key by typing its RFC 7638 fingerprint received over a separate channel (D-B08-44).
Rotation compatibility: add the new key/kid, list the previous PUBLIC key under `…RETIRING_KEYS`, redeploy, pin the new fingerprint on scanners; bundles signed with the old kid keep verifying while the old key stays pinned; remove the retiring entry after the longest TTL. See doc 39 §2.

## 3. Mandatory offline audit
`ticketing.checkin.offline.audit-enabled` defaults to **true**; do not set it false in any deployment profile (it exists as a test switch). Requires the shared `audit-contract` build carrying the approved AE-OFF delta (58 actions, AE-OFF-012 included) on BOTH the ticketing and the audit service images — an older audit service would reject the new envelopes. Verified live: ledger → relay → Kafka → central ingestion for designation, state change, snapshot, batch received/acknowledged, observed, recovered; outage behaviour in doc 40 §4.

## 4. Docker image build
backend images use the `backend` directory as the build context (it carries the shared `audit-contract` module): `docker build -f backend/ticketing-platform/Dockerfile -t <registry>/ticketing-platform:<tag> backend` (the audit service uses its own Dockerfile under `backend/audit-service` with the same context, see docker-compose.yml); frontend: `docker build --build-arg VITE_USER_SERVICE_URL=<origin> --build-arg VITE_TICKETING_SERVICE_URL=<origin> frontend` (the unmodified Dockerfile; F8-25 is an intermittent, unexplained builder stall — retry with a time box, never substitute a host-built bundle without recording its provenance). Isolated verification stack: `scripts/qa-b08-live.ps1 -Action up|status|down` (own compose project `qa-b08-live`, ports 56xxx/57436 on 127.0.0.1, key and `.env` generated under %TEMP%, removes only its own volumes).

## 5. Dataset v7 deployment procedure
Isolated environments only. `node backend/ticketing-platform/scripts/seed-offline-dataset-v7.mjs dry-run|apply|validate --web <isolated origin> --env <stack.env>`. The script refuses Development ports and any target below port 56000, uses the public APIs only (no SQL writes), voids/transfers before registering devices (D-15), writes device keys only to the git-ignored `output/local-runtime/dataset-v7-demo-devices.private.json`, and `validate` checks every relationship. It is NOT applied to shared Development.

## 6. Rollback and recovery
- **Application rollback:** redeploy the previous image; the additive schema stays and is ignored. Offline endpoints then do not exist: scanners fall back to online-only (their local queues stay in the browser).
- **Disable offline admission without a rollback:** do not designate an authority (designation is the only way to start offline admission); revoke/close open authorities (`/revoke`, then `/close` with E1 or E2). With gate mode `off` designation fails closed.
- **Data recovery:** restore from the pre-migration `pg_dump`; observations of a lost device are imported by an administrator (`recovery-import`, RECOVERED_FOR_REVIEW) and closed with E2. Audit backlog is never lost: the source ledger retries delivery after a Kafka or Audit Service outage.
- **Kafka:** the existing ZooKeeper-based Kafka is kept; no KRaft migration; shared topics are not reset.

## 7. Open before final acceptance
One clean integrated backend regression (`mvnw clean verify -Pintegration-tests`) on the reproducible BATCH-08 acceptance snapshot that contains all approved Audit and BATCH-07 changes after AUTH-6; targeted frontend/deployment verification on that snapshot; hardware verification (Android/iOS, camera, mobile lifecycle) remains a deferred obligation.
