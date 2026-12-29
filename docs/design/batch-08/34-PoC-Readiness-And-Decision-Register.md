# 34 - PoC Readiness, Decision Register and QA Baseline Delta (P02-C11, P02-C12)

Status: PROPOSED. **No PoC executed. All test cases NOT_EXECUTED. No self-approval.** Machine-readable copies: `docs/qa/batch-08/decision-register.csv` (extended), `test-cases-delta-proposal.json`, `failure-scenario-matrix.csv`, `poc-plan.json`.

## 1. Decision-ID reconciliation (P02-C11)

I read the Phase 01 register (`docs/qa/batch-08/decision-register.csv`, D-B08-01..21) and found that **D-B08-22..31 were introduced by my own Phase 02 doc 30** - the TL's message refers to them but they have no Phase 01 text. They are kept with the meanings I gave them; TL decisions in the Phase 02 review are mapped below. No meaning is invented for any other ID.

Citations I got wrong in docs 23, 25-28 and 30 (now corrected in place):
| I cited | Phase 01 meaning of that ID | Correct reference |
|---|---|---|
| D-B08-04 (provenance passthrough) | sync transport A/B/C | new D-B08-32 |
| D-B08-05 (maxOfflineWindow) | approve persisting cert/snapshot/queue in IndexedDB | D-B08-24 (and amendment of D-B08-09) |
| D-B08-08 (key rotation) | snapshot size cap | D-B08-30 |
| D-B08-09 (clock skew) | lifetimes: cert 12 h, snapshot 2 h | D-B08-23 (and amendment of D-B08-09) |
| D-B08-10 (Dexie) | service-worker scope and precache | D-B08-28 |
| D-B08-11 (queue cap) | TLS/HTTPS for scanner devices | D-B08-26 |
| D-B08-12 (revoked batch) | wrap queued QR with AES-GCM | D-B08-25 |

## 2. TL dispositions recorded in this review

| TL statement | Maps to | Recorded disposition |
|---|---|---|
| "Approve the fail-closed financial-safety direction ... preserve B06 D-15" | **D-B08-22** (direction), compatible with Phase 01 D-B08-02 option A | `APPROVED_DIRECTION`; mechanism details (marker, GAP-1/2/3) remain for TL |
| maxOfflineWindow 30 min, upper 60 min conditional | **D-B08-24**; amends Phase 01 D-B08-09 (12 h) | `SET_FOR_POC_ONLY`; amendment of D-B08-09 proposed, not final |
| uncertainty 2 s, max 5 s, calibration 30 s, discontinuity 2 s | **D-B08-23** | `SET_FOR_POC_ONLY` (experimental, not guarantees) |
| Preserve RS256, no KMS, automatic rotation not mandatory, rotation compatibility designed and tested | **D-B08-30**, relates to Phase 01 D-B08-06 | `DIRECTION_SET`: rotation compatibility yes, automation no; bundle-signing key choice still open |
| Dexie, Workbox, vite-plugin-pwa conditional; native IDB and SW baseline; no Dexie Cloud | **D-B08-28, D-B08-29** | `BASELINE_SET`: native; candidates conditional; **no dependency approved** |
| PoC not approved yet | Phase 01 D-B08-19 | `NOT_AUTHORISED` |
Everything else: `PROPOSED` (no TL ruling yet). I do not self-approve.

## 3. Exact register

(Questions for D-B08-01..21 are exactly as in Phase 01; the CSV preserves them. Table below shows Phase 02 changes plus the new IDs.)

| ID | Original question | Alternatives | Proposed final decision | TL disposition | Required evidence | Remaining uncertainty | PoC dep. | Impl. dep. |
|---|---|---|---|---|---|---|---|---|
| D-B08-02 | May D-15 be refined after closure evidence? | A keep; B relax per authority once all designations closed; C also ignore never-designated post-B08 devices | **A** for the MVP slice (refined by INV-FIN-1..4); B only after A7-0056 confirmed and per-ticket marker | direction compatible with A; not separately ruled | A7-0056 confirmation; GAP-2 resolved | marker policy | PoC-10 | B07 acceptance |
| D-B08-06 | Certificate signing key: dedicated vs reuse QR key | dedicated / reuse | dedicated if the TL accepts one more key file; otherwise reuse with the stated limits (doc 33 5.2) | open | key-handling note | ops burden | PoC-01 | none |
| D-B08-07 | Device-bound proof of possession | defer / now | **defer; reserve claim** (Phase 02 doc 25 attempt to require it is withdrawn) | open | - | cloning risk | - | - |
| D-B08-09 | Lifetimes: cert 12 h, snapshot 2 h | values | **amend**: lease/offline window `W_max` = 30 min (60 min conditional), snapshot refreshed with each contact | TL parameters set for PoC | PoC-09 metrics | real-world restart frequency | PoC-09 | - |
| D-B08-15 | Refuse transfer/void while ACTIVE authority holds unexpired certificate | adopt/not | adopt (already implied by D-15 for devices with any row) | open | GAP-2 test | duplicates D-15? | PoC-10 | - |
| D-B08-17 | Revoked authority closure | A cessation only / B evidence-only intake | A baseline | open | - | - | - | - |
| D-B08-18 | Serialisation of issuance vs refund/transfer/void | decide at IC-6 | **must be resolved before provisioning is built**; position derived after B07 acceptance | open | PoC-10 two-order tests | global lock position | PoC-10 | B07 acceptance |
| D-B08-19 | Authorise Docker/Testcontainers/Playwright/Kafka evidence runs after B07 acceptance | - | **not authorised**; PoC authorisation is a separate TL decision | `NOT_AUTHORISED` | - | browsers not installed locally | all | B07 acceptance |
| D-B08-22 | Observed-entry marker (CP-B08-01) | A marker now; B defer to D-15 refinement; C none | **B**: baseline relies on D-15; marker only with refinement | `APPROVED_DIRECTION` (fail-closed) | doc 32 | marker retention | - | - |
| D-B08-23 | Clock-skew defaults | ±30 s/5 min/1 h bands (old) vs TL parameters | TL parameters of doc 33; restart fails closed | `SET_FOR_POC_ONLY` | PoC-09 | timer resolution, sleep behaviour | PoC-09 | - |
| D-B08-24 | maxOfflineWindow / certificate lifetime | 30/60 min; 4 h (old) | 30 min; 60 min conditional | `SET_FOR_POC_ONLY` | PoC-09 | operations fit | PoC-09 | - |
| D-B08-25 | Batch from a REVOKED device | A refuse, keep items (non-terminal); B process per item as DEVICE_REVOKED | A | open | audit behaviour | B07 audit semantics | PoC-05 | CLOSURE-05 |
| D-B08-26 | Queue cap per designation | 5000 / other | 5000 + warning at 80% | open | quota PoC | per-browser quota | PoC-07 | - |
| D-B08-27 | NFR-06 storage-loss wording (CP-B08-03) | accept / reject | accept qualified wording | open | - | - | - | - |
| D-B08-28 | Dexie dependency | native / Dexie after PoC | native baseline; Dexie only if PoC-03 shows material benefit | `BASELINE_SET` (native) | version, React 19/Vite 8 compat., pinned lockfile audit | latest version unresolved | PoC-03 | TL approval |
| D-B08-29 | Workbox / vite-plugin-pwa / Background Sync | adopt/defer/reject | Workbox DEFER, vite-plugin-pwa DEFER, Background Sync REJECT | `BASELINE_SET` (conditional candidates) | Vite 8.3 support for vite-plugin-pwa unconfirmed | - | - | - |
| D-B08-30 | Key rotation scope | none / compatibility only / automatic | **compatibility semantics + tests, no automation** | `DIRECTION_SET` | doc 33 5.3 vectors | strict-kid change in production verifier | PoC-11 | approval of verifier change |
| D-B08-31 | Venue NAT rate limit | review | add exact sync/heartbeat paths; configure `trust-forwarded-for` correctly behind NGINX; consider item-weighted budget | open | PoC-08 | - | PoC-08 | - |
| D-B08-32 | Provenance passthrough in the engine port (`source`, `offlineSeq`, ...) | extend port / wrapper that writes provenance in the same tx | extend port with optional metadata, no outcome branching | open | B07 port review | touches accepted B07 code | - | B07 acceptance |
| D-B08-33 | D-15 early activation margin (GAP-3) | none / margin `W_max` before `valid_from` | margin for events with an offline-capable device | open | refund UX impact | changes B06 behaviour | - | - |
| D-B08-34 | Rename Phase 01 states to ACTIVE/REVOKED/EXPIRED/CLOSED + resolution | keep TERMINATING / adopt | adopt | open | - | - | - | - |
| D-B08-35 | Lease/heartbeat endpoint returning server time | new endpoint / reuse `/device/session` | new additive endpoint | open | contract review | shared API contract | PoC-09 | - |
| D-B08-36 | Rule S0: only PROVISIONAL_ADMIT enters the engine | confirm | confirm | open | doc 31 section 8 | - | PoC-05 | - |
| D-B08-37 | Post-restart policy (fail closed until online recalibration) | fail closed / widened-uncertainty resume | fail closed | open | PoC-09 restart frequency | operational impact | PoC-09 | - |
| D-B08-38 | GAP-1 hardening owner (D-15 on ticket `valid_from`) | B06 follow-up / B08 | register as cross-batch obligation XB-B08-P2C-01 | open | validity-edit path check | edit path unverified | - | - |

## 4. QA baseline delta (proposal, no competing baseline)

`test-cases.json` (67 TC, definitions only) is **unchanged**. The delta is `docs/qa/batch-08/test-cases-delta-proposal.json` (`schema: batch08-test-cases-delta/1`): MODIFY entries for existing TC ids whose expected values change, ADD entries `TC-B08-P2-*`, and a mapping of all failure scenarios. Applying it to `test-cases.json` is a TL-gated step. Exact expected outcomes for financial safety, clock uncertainty, authority lifecycle, key rotation, IndexedDB durability and synchronization are in that file. Counting: see `validation-report.json` (computed by script).

## 5. Isolated PoC plan (not authorised, not executed)

Common rules: **separate TL authorization required**; B07 accepted (or TL waiver); no shared runtime, no shared DB, no Kafka topic creation; scratch directory outside the repo; evidence only in a new `docs/qa/batch-08/poc-evidence/` created at authorised run time. Prerequisite found: the Playwright Chromium headless binary is **not installed** on this machine (UX-01 finding); installing browser engines is an install requiring explicit authorisation, as is any package.

Details per PoC are in `docs/qa/batch-08/poc-plan.json` (environment, allowed dependencies, inputs, expected outcomes, metrics, resource limits, isolation, cleanup, stop conditions). Summary:

| PoC | Question | Key expected outcome | Main stop condition |
|---|---|---|---|
| PoC-01 | Web Crypto RS256 verify, non-extractable import, bundle JWS on real engines | verify results equal server verifier on the same vectors | any engine lacking the algorithm => record, do not work around |
| PoC-02 | IndexedDB atomic admit + strict durability + crash recovery | no "recorded" UI before `oncomplete`; no lost acked item after forced kill | data inconsistency found |
| PoC-03 | Native vs Dexie (scratch only) | decision data | needs new dependency authorisation |
| PoC-04 | Web Locks + unique-index multi-tab correctness | exactly one writer; stale tab write aborts | - |
| PoC-05 | Sync partial ack/replay/duplicate/gap under response loss (isolated PG) | 0 duplicate ACCEPTED, 0 lost, items never dropped by max-seq | shared endpoint contact |
| PoC-06 | Restart / sleep / suspension detection behaviour per browser | calibration lost when `D > 2 s`, no false admission | - |
| PoC-07 | persist()/estimate()/quota/eviction behaviour per browser; iOS installed app is hardware-deferred | documented matrix | - |
| PoC-08 | NGINX body size and rate limit with 100/500 items | no 413/429 on NFR-06 load with configured limits | touches shared compose |
| PoC-09 | Clock estimator characterisation (RTT/2, `D` noise floor, `rho`) | measured `u` distribution vs 2 s/5 s thresholds | - |
| PoC-10 | Refund-claim vs designation/snapshot race (GAP-2), both orders | no interleaving yields claim + unaware offline authority | lock-order violation or deadlock |
| PoC-11 | Key-rotation vectors against a prototype keyring verifier (scratch, not production) | unknown/revoked/mismatched kid rejected; legacy QR valid | would require editing production |

## 6. Remaining blockers and Phase 03 recommendation

Blockers unchanged: BATCH-07 acceptance; F7-12 durable revocation audit; A7-0056; A7-0090/94 hardware deferrals; DB credential rotation; Dataset v6.0; TL rulings D-B08-02/06/18/25/30-38; PoC authorisation; Playwright browsers not installed; Web-support tables for Service Worker/IndexedDB/Web Crypto algorithms/`durability` not first-hand verified.

**Recommendation for Phase 03 (TL to decide):** authorise **PoC execution only** after (1) B07 acceptance and (2) TL rulings on D-B08-18 (race), D-B08-25, D-B08-34..37, starting with the lowest-risk set PoC-01, 02, 04, 05, 09, 10 in isolated environments; defer PoC-03 until a dependency decision is wanted. No production implementation until PoC results are reviewed.
