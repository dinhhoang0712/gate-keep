# 30 - Revised Work Packages and Decisions Requiring TL Review (Phase 02)

> **Phase 02 closure revision (TL review CHANGES_REQUIRED_BEFORE_POC_APPROVAL):** this document is superseded where it conflicts with docs 31-34. Known corrections: (1) decision-ID citations were mapped to the wrong Phase 01 IDs and are corrected here (see doc 34 section 1); (2) the financial exposure claim (`ticket remains refundable`) is withdrawn - see doc 32; (3) clock parameters are replaced by doc 33; (4) device-signed observations are OPTIONAL per Phase 01 D-B08-07 (defer). Original text is otherwise preserved.

Status: PROPOSED. **Review gate: nothing here is self-approved. No implementation is authorised.** Supersedes the ordering (not the content) of doc 22 once approved.

## 1. Gate conditions before any BATCH-08 implementation

G-1 TL records BATCH-07 acceptance (commit/tag). G-2 Post-B07 delta audit (doc 19 plan) completed and migration number, lock position and `/batch` shape re-derived. G-3 TL decisions D-B08-01..22 ruled. G-4 PoC authorisation (separate) and results reviewed. G-5 BLK-02 (durable revocation audit) closed by B07. G-6 Dataset v6.0 delivered (or TL waives).

## 2. Revised work packages

| WP | Title | Depends on | Changed vs Phase 01 |
|---|---|---|---|
| WP-0 | Post-B07 delta audit and baseline refresh | G-1 | unchanged |
| WP-1 | PoC-01/02/04/06 (browser: crypto, IDB, locks, clock) | G-4 | **new, before design freeze** |
| WP-2 | PoC-05/08 (sync under response loss, NGINX load) | G-4 | **new** |
| WP-3 | DB: designation/closure/ledger + additive columns | WP-0, D-B08-02/04 | numbering assigned only here |
| WP-4 | Backend: designation + activation + bundle issuing | WP-3, D-B08-06 | adds `authorityEpoch`, device pubkey |
| WP-5 | Backend: sync service + watermark + closure E1/E2 | WP-3 | adds partial-ack rules (doc 28) |
| WP-6 | D-15 closure-evidence exit (only if D-B08-02 = B and A7-0056 confirmed) | WP-5 | gated |
| WP-7 | Web: storage layer + queue state machine + multi-tab | WP-1 | replaces `checkinStore.js` |
| WP-8 | Web: offline verification, clock guard, trust bundle | WP-1, WP-4 | replaces `verifyOffline` |
| WP-9 | Web: sync client, update-deferral, UX (UX-01 ScannerShell alignment) | WP-5, WP-7 | – |
| WP-10 | Catalog keyring / rotation (optional) | D-B08-30 | optional |
| WP-11 | QA execution (isolated), Dataset v7.0, Scanner Lab | all | all tests currently NOT_EXECUTED |
| WP-12 | Docs, RTM, evidence, hand-off to TL acceptance | all | – |

Estimate not re-derived in this phase (UNVERIFIED); Phase 01 doc 22 estimate stands as indicative only.

## 3. Decisions requiring TL review (new or changed in Phase 02)

Phase 01 D-B08-01..21 remain as written in doc 21. New / amended:

| ID | Question | Recommendation |
|---|---|---|
| D-B08-22 | CP-B08-01: record a non-authoritative observed-entry marker usable by financial guards when server outcome is `EXPIRED_WINDOW`/`EVENT_NOT_ACTIVE` for a PROVISIONAL_ADMIT? | Yes for financial blocking only; never counts as admission |
| D-B08-23 | Accept clock-skew defaults: tolerance 30 s, guard band, offline disabled > 5 min (or > 1 h)? | 30 s / band / disabled > 5 min default; TL may relax to 1 h |
| D-B08-24 | `maxOfflineWindow` and certificate lifetime | propose 4 h, bounded by event end |
| D-B08-25 | Reject a whole sync batch from a REVOKED device (doc 28 rule 7) vs process and audit items | Refuse batch; keep items for E2 review |
| D-B08-26 | Queue cap per designation | 5000 items |
| D-B08-27 | Accept CP-B08-03 wording of NFR-06 (storage loss limitation) | Accept |
| D-B08-28 | Dexie: allow as new dependency after PoC-03? | Decide after PoC; default native |
| D-B08-29 | Workbox / vite-plugin-pwa / Background Sync: confirm DEFER / DEFER / REJECT | Confirm |
| D-B08-30 | Rotation in scope? (kid-keyed server verifier and JWKS) | Out of scope for first slice, fail closed on kid change |
| D-B08-31 | Per-IP rate limit for venue NAT | review limits for sync path |

## 4. What I did not do (honest scope limits)

- Did not re-read: `CheckinHistoryController`, `RateLimitFilter`, `CheckinDeviceController`, B07 test classes, transfer/void/cancel services, Centralized Audit docs 15/27/31/32, B06 financial guard documents, `Checkin.jsx`/`CameraScanner.jsx`/`checkinService.js`. Rows depending on them are marked DOC/UNKNOWN.
- Web research was partial (doc 26).
- No tests, builds, services, DB, Kafka, installs, migrations, branches, staging or commits.
