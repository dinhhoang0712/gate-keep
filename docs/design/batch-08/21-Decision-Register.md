# 21 - Decision Register (all PROPOSED; none self-approved)

Machine-readable: `docs/qa/batch-08/decision-register.csv`. "Blocks" = blocks implementation start (not Phase 01).

| ID | Area | Question | Proposal / status | Recommendation | Blocks |
|---|---|---|---|---|---|
| D-B08-01 | Scope | Confirm BATCH-08 = FR-CHK-06, FR-CHK-07, AC-CHK-01-06, AC-CHK-01-07 (14 ACs), Web only | Confirm; Mobile/Expo excluded | Confirm | YES |
| D-B08-02 | Financial | May D-15 be refined after closure evidence? A keep current rule; B relax per authority once every designation and legacy device is closed (sync or cessation); C also ignore never-designated post-B08 devices | Default A until ruled | B (C deferred) | YES |
| D-B08-03 | Contract | PROVISIONAL stays client-local; server never emits or stores it; no new canonical result code | Confirm | Confirm | YES |
| D-B08-04 | API | Sync transport: A new additive POST /api/checkin/offline/sync envelope; B optional fields on /batch; C /batch unchanged (no closure) | Need closure evidence | A | YES |
| D-B08-05 | Security | Approve persisting certificate, snapshot and unacknowledged queue in IndexedDB; keep device API key memory-only (no persistent credential) | Instruction 9 requires approval | Approve as described | YES |
| D-B08-06 | Security | Certificate signing key: dedicated key (new config/volume) vs reuse of QR signing key | Dedicated key adds runtime configuration | Dedicated key | YES |
| D-B08-07 | Security | Device-bound proof of possession (non-extractable key, signed queue records, cnf claim) now vs defer | Cloning resistance vs complexity | Defer; reserve claim | NO |
| D-B08-08 | Design | Snapshot size policy: cap on denied ids (e.g. 50k), behaviour above the cap (refuse provisioning vs shard) | Memory/IndexedDB cost | Cap + refuse with clear message | NO |
| D-B08-09 | Design | Lifetimes: certificate max offline window (12 h proposed), snapshot staleness limit (2 h proposed), refresh on every online contact | Config values | Approve defaults, configurable | NO |
| D-B08-10 | PWA | SW scope /checkin (explicit), precache only scanner-reachable assets, no auto skipWaiting, 3 s navigation timeout | Replaces current registration | Approve | NO |
| D-B08-11 | Infra | TLS/HTTPS for scanner devices (touches nginx/Docker contract; required for phones) | Requires configuration change outside this batch's files | Authorise a separate change | YES for phone tests |
| D-B08-12 | Security | Wrap pending QR payloads with a non-extractable AES-GCM key (defence in depth) | Marginal benefit, extra complexity | Optional later | NO |
| D-B08-13 | Sync | Items from a never-designated or closed-designation device: process as ordinary scans + notice (A) or refuse (B) | Server cannot prove they were offline | A | NO |
| D-B08-14 | Scope | Mobile/Expo reuse of this contract is a later batch | Confirm | Confirm | NO |
| D-B08-15 | Financial | Stale-snapshot gap (transfer/void between snapshot and gate opening): also refuse transfer/void while an ACTIVE authority holds an unexpired certificate | Strengthens guards; reduces transfer availability | Adopt | YES |
| D-B08-16 | Governance | Cessation procedure: ADMIN only, reason, evidence reference, risk acknowledgement; second approver mandatory or optional | Controlled documented procedure of PD-04 | ADMIN + optional second approver flag | YES |
| D-B08-17 | Financial | Revoked authority: close by cessation only (A) or add evidence-only intake of queued scans (B) | Evidence-only never admits | A for baseline, B follow-up | YES |
| D-B08-18 | Concurrency | Serialisation of certificate/snapshot issuance versus refund/transfer/void (CR8-04): design after B07 L7 acceptance | Open | Decide at IC-6 | YES |
| D-B08-19 | Environment | Authorise Docker/Testcontainers/Playwright/isolated Kafka for BATCH-08 Phase 02 evidence runs, after B07 acceptance | Same pattern as D-B07-09 | Authorise after B07 | YES |
| D-B08-20 | Dataset | Dataset v7.0 is additive on Standard Dataset v6.0 (BATCH-07 deliverable); if v6.0 is not accepted, v7.0 is re-planned | Dependency | Confirm | NO |
| D-B08-21 | Scope | Confirm global (event-less) devices never hold offline authority (consistent with D-B07-11) | Confirm | Confirm | NO |
