# 31 - Phase 02 Technical Lead Closure (targeted)

Status: PROPOSED for TL review. **CHANGES_REQUIRED_BEFORE_POC_APPROVAL is the TL status; this document does not self-approve.** No PoC executed, no test run, no production file, migration, dependency, Kafka topic, runtime service or database touched. BATCH-07 remains pending acceptance. Canonical BA unchanged. Revision history: docs 23-30 are preserved with a correction banner; this and docs 32-34 supersede them where they conflict.

Evidence classes: `SRC` source read this phase; `SRC-NAMES` test file located and method names read, assertions not individually verified, **not executed**; `DOC` document read; `WEB-OFFICIAL` MDN/WebKit/vendor page seen via search snippet only; `WEB-WEAK` aggregator/mirror; `UNVERIFIED`.

## 1. Disposition of P02-C01..C12

| Item | Disposition | Where |
|---|---|---|
| C01 missing source verification | DONE with stated limits (section 2): upgraded DOC->SRC for 4 components, DOC->SRC-NAMES for B07 tests; test **bodies** not audited and nothing run | 2 |
| C02 financial safety / D-B08-22 / CP-B08-01 | DONE. Finding: reported vulnerability is **already prevented** by D-15 for voluntary refund/transfer/void; three narrower real gaps (GAP-1..3); my earlier claim withdrawn | doc 32 |
| C03 authority lifecycle | DONE, state model reconciled with the TL's six names (section 4) | 4 |
| C04 clock-skew | DONE, TL parameters applied; restart fails closed | doc 33 |
| C05 QR trust bundle / key lifecycle | DONE on design; actual B07 behaviour verified | doc 33 |
| C06 technology verification | PARTIAL: some items confirmed from official pages (snippets), others remain unconfirmed and are flagged, **no dependency is selected on weak evidence** | 6 |
| C07 IndexedDB queue | DONE (reconciled, invariant defined) | 7 |
| C08 synchronization v2 | DONE (per-item ack, rule S0 added) | 8 |
| C09 Centralized Audit | DONE against docs 15/27/31/32 | 9 |
| C10 BA change proposals | DONE: CP-B08-01..04 templates; CP-B08-01 downgraded, CP-B08-04 withdrawn | 5 |
| C11 decision register | DONE: mis-cited IDs corrected; exact register | doc 34 |
| C12 QA and PoC readiness | DONE as **proposal** (delta file + PoC plan); nothing executed | doc 34 |

## 2. Source verification (P02-C01)

| Component | Path | Class / method | Verified behaviour | Test evidence | Reuse limits | B08 extension |
|---|---|---|---|---|---|---|
| History controller | `backend/ticketing-platform/src/main/java/com/ticketing/checkin/web/CheckinHistoryController.java` | `records`, `session`, `deviceRecords`, private `activeDevice` | Manager route `GET /api/checkin/events/{eventId}/records` calls `access.assertCanManage` then `history.listForEvent` (outcome/device/from/to/page/size). Device routes `GET /api/checkin/device/session` and `/device/records` hash the `X-Device-Key` (`ApiKeyHasher`), accept only **ACTIVE** devices, otherwise `401 DEVICE_NOT_AUTHORIZED` (revoked and unknown are indistinguishable here, unlike `/api/checkin`) | SRC-NAMES `Batch07AdmissionIT#F7_10_historyIsScopedFilteredPagedAndCarriesNoPayload`, `Batch07HttpIT` (not read in full) | No offline provenance, no designation info; auth semantics differ from the scan path | Additive `source`, `offlineSeq`, conflict flag; sync/heartbeat must choose the scan-path semantics (structured, audited) not this 401 path |
| Rate limiter | `.../shared/web/ratelimit/RateLimitFilter.java`, `InMemoryRateLimiter.java` | `checkinDecision`, `doFilterInternal` | Applies only to **exact** URIs `POST /api/checkin`, `POST /api/checkin/batch`, `GET /api/checkin/device/session|records`. Two buckets: `checkin-ip|<ip>` 1500 per window and `checkin-device|sha256(key)` 300 per window; window default 60 s (`ticketing.rate-limit.window-seconds`); in memory, per instance; `trust-forwarded-for` default false (so behind NGINX every client shares one IP bucket unless configured); 429 with `Retry-After` and body code `RATE_LIMITED` | SRC-NAMES `Batch07RateLimitIT#theDeviceBudgetIsEnforcedPerCredentialAndCarriesRetryAfter` | New sync/heartbeat paths are **not covered**; limit counts requests not items (a 500-item batch = 1 request) | Add exact paths; decide item-weighted budget; resolve `trust-forwarded-for` for venue NAT (D-B08-31) |
| Device controller | `.../checkin/web/CheckinDeviceController.java` | `registerDevice`, `listDevices`, `revokeDevice` | `POST /api/checkin/devices`: no `eventId` => ADMIN only, else `access.assertCanManage`. `GET`: no `eventId` => ADMIN only. `PATCH /{id}/revoke`: not-yours => `DeviceNotFoundException` (404); actor passed as `AuthenticatedUser.email(jwt)` into `RevokeDeviceCommand`. **No designation endpoint exists.** Actor is not persisted by revoke (log only; CLOSURE-05 open) | SRC-NAMES `Batch07HttpIT`, `Batch07AdmissionIT#F7_12_repeatedRevocationKeepsTheOriginalFacts` | Class comment still says device events are never self-granted: good for AC-CHK-06-05 | Designation/closure endpoints reuse the same `ManagementAccess`; revoke hook moves designation to REVOKED in the same tx |
| Scanner page | `frontend/src/pages/CheckinPage/Checkin.jsx` (147 lines), `frontend/src/services/checkinService.js` (68 lines) | `newScanAttempt`, `submitAttempt`, `interpretScanResponse`, `purgeLegacyStoredKey`, `fetchSession/Recent` | Online only. API key held in memory (legacy stored key purged on mount). An attempt = frozen `{qrPayload, idempotencyKey: uuid, clientCheckinAt: ISO string}`; scanning is disabled while an `unresolved` attempt exists; only a fully validated 2xx admits; 429/5xx/network/invalid body => `unresolved` with retry of the **same** attempt. `navigator.onLine` is used for display. Does **not** use `checkinStore`/`verifyOffline` (comment: kept for B08) | SRC-NAMES `frontend/tests/checkinScanner.test.mjs` (per dependency register; DOC) | Single in-flight attempt, no queue, no multi-tab guard, no designation concept | Offline mode is additive; the unresolved-retry rule is the model for `SENDING_UNKNOWN`; key is memory-only so a restarted page needs the operator to re-enter the key before sync |
| B07 concurrency IT | `backend/ticketing-platform/src/test/java/com/ticketing/Batch07ClosureConcurrencyIT.java` (494 lines) | 14 test methods | Names: scan vs transfer (both orders), scan vs void (both orders), scan vs revocation (both orders), scan vs event cancellation (both orders), idempotency matrix (nine cases) + concurrent identical/conflicting, active refund hold blocks gate and release restores, failure after insert leaves no ACCEPTED row, no key/QR/hash in logs | SRC-NAMES; **not executed**; B07 claims 11 two-order tests PASS (DOC) | Evidence is B07's, unaccepted | Re-run as B08 regression after acceptance; add designation/sync interleavings |
| B07 admission IT | `.../Batch07AdmissionIT.java` (494 lines) | F7_01..F7_15 etc. | Includes randomised revoke vs scan rounds, `CHK_tenDevicesOnAnEntryTwoTicketGiveExactlyTwoAdmissions`, exact window boundaries, event states, batch independence, QR tamper, `aReplayIsNeverAnotherAdmission` | SRC-NAMES | same | same |
| B07 idempotency | `MigrationV19CheckinIdempotencyIT.java` (102 lines) | `v18ToV19KeepsHistoryAndScopesTheIdentifierUniqueness` | Migration upgrade test on an isolated DB | SRC-NAMES | same | none |
| B06 financial guards | `payment/application/service/PaymentRefundApplicationService.java:160-226`; `catalog/application/service/TransferTicketApplicationService.java:105-113`; `VoidTicketApplicationService.java:67-74`; `shared/application/port/TicketUsagePort.java`; `checkin/infrastructure/persistence/TicketUsageAdapter.java:57-81`; `TicketAvailabilityService.java:80-81` | `claim`, `eligibleKind`, `usageEstablishable`, `voidIfUnused`, `releaseRefundHold` | See doc 32 evidence E-1..E-10 | SRC-NAMES `Batch06LifecycleIT#D15_offlineUsageUncertaintyIsConservative`, `Batch06ClosureIT#TC_D15_06_*`; B06 accepted docs `docs/design/batch-06/09-*, 12-*, 18-*, 21-Acceptance-Record.md` (DEC-B06-05, DEC-B06-10) | `usageEstablishable` is read-only, lock-free; keyed on type `valid_from` | doc 32 section 5 |
| QR chain | `catalog/infrastructure/security/{TicketQrSigner,RsaKeyProvider}.java`, `catalog/web/JwksController.java`, `checkin/infrastructure/security/TicketQrVerifier.java` | `sign`, `init`, `jwks`, verify | doc 33 section 5.1 | none specific found | single key, kid ignored | doc 33 |
| Centralized Audit | `docs/design/centralized-audit/15-Online-Offline-Audit.md`, `27-Source-Ledger-And-Relay-Revision.md`, `31-B07-B08-Compatibility.md`, `32-Nginx-And-API-Routing.md` | - | section 9 | design only | PROPOSAL status, TL direction approved, details unapproved | section 9 |
| Canonical BA | `docs/ba/03-SRS.md:58,65,66,90,93`; `04-Business-Rules.md:18`; `06-Acceptance.md:515-516, 583-589, 596-600`; `20-Policy-Decisions.md:11-14,20,23` | FR-CHK-01/06/07, BRule-012, PD-03/04/05/12/15, NFR-06/09 | Verbatim in section 5 | - | - | - |

**AC-CHK-01-06 / AC-CHK-01-07 verbatim (BA `06-Acceptance.md:515-516`):** AC-CHK-01-06 *Given* "Event đã có ACTIVE offline-designated device" *When* "Organizer/Admin thử designation device thứ hai" *Then* "409; event vẫn chỉ có tối đa một ACTIVE offline authority." AC-CHK-01-07 *Given* "Organizer/Admin đang online và device thuộc event được authorize, chưa có offline authority ACTIVE" *When* "register và designate device" *Then* "device được designation duy nhất cho event; identity/key/cache cần thiết được provision trước khi cho phép offline admission." (Scope inventory: BATCH-08 = FR-CHK-06, FR-CHK-07, AC-CHK-01-06/07, AC-CHK-06-01..07, AC-CHK-07-01..05 = 14 AC/TC pairs, matching Phase 01 D-B08-01.)

Still **DOC / not upgraded**: the bodies of the B07/B06 tests; `frontend/tests/checkinScanner.test.mjs`; `CheckinRecordRepositoryAdapter` lock order as stated by B07 docs beyond what I read; Centralized Audit lock-order string `L0>A>G>L1>L2>L5>L3>L4>L6>L7` (from that design, consistent with the portion I read).

## 3. Corrections to my Phase 02 documents

1. Financial claim withdrawn (doc 32 section 2).
2. Decision-ID citations were wrong: I cited Phase 01 IDs D-B08-04/05/08/09/10/11/12 for meanings those IDs do not have (they are transport, IndexedDB approval, snapshot cap, lifetimes, service worker scope, TLS, payload wrapping). Corrected in docs 23, 25-28, 30; see doc 34.
3. Doc 25 made device-signed observations part of the design; Phase 01 D-B08-07 recommends **defer**. Reverted to optional.
4. Doc 28 sent every queue item through the Admission Engine; that would let the server ACCEPT a ticket for a person who was **denied** at the gate (rule S0, section 8).
5. Clock table bands replaced by the TL parameters (doc 33).
6. Doc 23 said the engine lock order is G->L1->L6->L7; the Centralized Audit design states the global order as L0>A>G>L1>L2>L5>L3>L4>L6>L7 (UNVERIFIED by me beyond the `tryAccept` portion).

## 4. Offline authority lifecycle (P02-C03)

Policy preserved: at most one designated offline device per event (BA FR-CHK-01/06, PD-04); designation only online by an authorised Organizer/Admin; no self-designation; non-designated devices online-only; no unsafe offline handover; replacement offline only after the previous authority ended safely or controlled cessation; otherwise replacement online-only.

### 4.1 State model (reconciled with the TL's six names)
Stored columns: `state in {GRANTED, ACTIVE, REVOKED, EXPIRED, CLOSED}` and `resolution in {UNRESOLVED, RECONCILED, CESSATION}`.
Invariants: `GRANTED/ACTIVE => resolution = UNRESOLVED`; `REVOKED/EXPIRED => UNRESOLVED`; `CLOSED => RECONCILED or CESSATION`. Partial unique index: one designation per event with `state <> 'CLOSED'`.

| TL name | Representation | Phase 01 name |
|---|---|---|
| ACTIVE | `state=ACTIVE` | ACTIVE |
| REVOKED | `state=REVOKED, resolution=UNRESOLVED` | TERMINATING (cause revoked) |
| EXPIRED | `state=EXPIRED, resolution=UNRESOLVED` | TERMINATING (cause expired) |
| UNRESOLVED | `resolution=UNRESOLVED` (any non-CLOSED state) | TERMINATING |
| RECONCILED | `CLOSED + RECONCILED` | CLOSED_SYNCED |
| CLOSED (cessation) | `CLOSED + CESSATION` | CLOSED_CESSATION |
This renames Phase 01 states (doc 04) and needs TL approval (D-B08-34).

### 4.2 Transitions
| From | Trigger | To | Guard | Offline-device effect |
|---|---|---|---|---|
| (none) | Organizer/Admin designate | GRANTED | event-scoped ACTIVE device; no non-CLOSED designation; no voluntary refund claim in flight (GAP-2); online | none yet |
| GRANTED | device activation online | ACTIVE | provisioning succeeds, snapshot taken under the serialisation of doc 32 GAP-2 | device may admit provisionally |
| ACTIVE | device revoked | REVOKED | same tx as revoke | **none: a disconnected browser keeps its lease until `leaseNotAfter` (<= W_max after last contact)** |
| ACTIVE | event cancelled | stays ACTIVE until the device learns; staff warning | - | device learns at next contact |
| ACTIVE | `lastContact + W_max + u_max` passes | EXPIRED | server clock | none; label only |
| REVOKED/EXPIRED | closing sync with contiguous chain and all terminal | CLOSED+RECONCILED | E1 | - |
| REVOKED/EXPIRED/ACTIVE | ADMIN cessation with evidence | CLOSED+CESSATION | E2 | usage still **not** establishable (INV-FIN-3) |
| CLOSED | - | terminal | - | a later sync from that designation is processed as an ordinary scan with a notice (D-B08-13 A) and never reopens authority |

Expiration and revocation never prove non-use. An epoch/fencing token (`authorityEpoch`) lets the **server** refuse sync batches presented as a superseded epoch and tells a reconnecting browser it was superseded; it cannot disable a disconnected browser, and no document may claim it can.

### 4.3 Safe handover conditions (all required)
H1 previous designation `CLOSED` (RECONCILED, or CESSATION). H2 CESSATION needs ADMIN, reason, evidence reference, acknowledgement that usage evidence remains unestablished, and (D-B08-16) optional second approver. H3 new designation increments `authorityEpoch` and restarts the sequence space. H4 until H1 the replacement is online-only and designation attempts return 409 `OFFLINE_AUTHORITY_NOT_CLOSED`. H5 the previous device, if recovered, may still sync; it cannot gain authority back.

### 4.4 Online-versus-offline conflict decision tables
Single-entry ticket T; gate A offline-designated, gate B online. "Phys" = what physically happened.
| # | Order of events | Server outcomes | Classification | Financial effect |
|---|---|---|---|---|
| O-1 | B online scans T (ACCEPTED), later A had admitted T offline, A syncs | A's item: `DUPLICATE` | CONFLICT_DUPLICATE; phys double entry possible | usage established (ACCEPTED exists) |
| O-2 | A admits T offline, A syncs first (ACCEPTED), B scans T later | B: `DUPLICATE` | normal duplicate detection | established |
| O-3 | A admits T offline (unsynced); B scans T online and server ACCEPTs; A syncs | A's item: `DUPLICATE` (server order) | phys double entry; server record shows B's scan as the admission | established |
| O-4 | A admits T offline; **voluntary transfer/void/refund attempted** | blocked by D-15 when device row exists and `valid_from` passed | none | prevented |
| O-5 | A admits T offline; event cancelled; A syncs after | `EVENT_CANCELLED` | CONFLICT_CANCELLED; BA exception | cancellation refund allowed |
| O-6 | A admits T offline; device revoked; A syncs | batch refused or per-item `DEVICE_REVOKED` per D-B08-25 | evidence retained until closure | blocked (D-15) |
| O-7 | A admits T offline; A syncs after `validUntil` | `EXPIRED_WINDOW` (PD-05) | CONFLICT_LATE_SYNC; result stored, shown to staff, timestamps unchanged | blocked (D-15) |
| O-8 | Two offline devices (defensive only) both admit T | commit order: ACCEPTED then DUPLICATE; with `me=2` both ACCEPTED | defensive fixture only | established |
| O-9 | Device storage lost | no items arrive | UNRESOLVED -> CESSATION only | blocked (INV-FIN-3) |
| O-10 | A denied T (PROVISIONAL_DENY/NO_DECISION), person routed to online gate B | B ACCEPTED normally; A's denied observation never reaches the engine (S0) | no conflict | n/a |

## 5. BA change proposals CP-B08-01..04 (P02-C10)

Nothing here edits canonical BA. "Clarification" = no business-policy change; "Material" = changes a business rule.

### CP-B08-01 - Offline physical entry vs unresolved evidence (revised)
- **Current canonical BA.** PD-05: "Nếu đồng bộ sau validUntil thì EXPIRED_WINDOW dù scan cục bộ trước đó; lưu kết quả và hiển thị xung đột cho staff. Không tự đổi timestamp hoặc override lượt." FR-CHK-07: "Sync tại hoặc sau validUntil trả EXPIRED_WINDOW dù local scan time sớm hơn." BRule-012: "Offline admission is PROVISIONAL and server commit order/time is final ... no global uniqueness guarantee during partition." PD-03: ISSUED tickets are not auto-REFUNDED; offline not used if staff know of cancellation. PD-12: provider-confirmed full refund only.
- **Omission (not contradiction).** BA does not state how unresolved offline evidence affects *unused-ticket* decisions (refund/transfer/void). B06 D-15 supplies that rule in code.
- **Proposed text (clarification, optional for the baseline).** Append to BRule-012: "Until usage is established, a voluntary refund, transfer, or void-if-unused of a ticket of an event that has or had an offline-designated device is refused. Revocation, expiry, silence, elapsed time and loss of a device are not evidence of non-use. A device observation is evidence of possible use and is never an authoritative admission or an admitted-entry count."
- **Rationale.** Makes the existing fail-closed D-15 behaviour explicit and testable.
- **Technical impact.** None for the baseline (already implemented). If D-15 is later refined: observed-entry marker (doc 32 section 6).
- **Security impact.** Neutral/positive. **Financial impact.** Preserves B06; no relaxation. Cancellation/unfulfilled exceptions untouched.
- **Affected FR/AC.** FR-CHK-06, FR-CHK-07, FR-PAY-07; AC-CHK-07-04; B06 AC-PAY-07-02, AC-TKT-05/06 families (not re-verified).
- **Affected tests.** TC-CHK-07-04, TC-B08-S14, S29, S21 plus `TC-B08-P2-FIN-01..07`.
- **Backward compatibility.** Full.
- **Classification.** Clarification. **TL recommendation:** accept as clarification; do not introduce the marker in the MVP slice.

### CP-B08-02 - Offline preparation validity and "not closed" designation
- **Current BA.** FR-CHK-06: "Device identity, designation, verification key và cache cần thiết phải được chuẩn bị trước khi mất mạng ... replacement chỉ được designation sau khi authority cũ đã kết thúc an toàn hoặc cessation ... Nếu chưa xác nhận authority cũ kết thúc, replacement online-only." AC-CHK-01-06: 409 when the event "đã có ACTIVE offline-designated device".
- **Omission.** No bound on how long prepared data stays usable; AC-CHK-01-06 literally speaks of ACTIVE, while FR-CHK-06 also forbids a second authority while the first is unresolved (REVOKED/EXPIRED).
- **Proposed text.** "Prepared offline data is usable only within a configured maximum offline window measured from the last server contact. A designation request is refused with 409 while any earlier designation of the event is not closed (ACTIVE, REVOKED or EXPIRED and unresolved)."
- **Impact.** Technical: `W_max` (30 min PoC) and the partial unique index of section 4.1. Security: reduces exposure. Financial: none. **FR/AC:** FR-CHK-01, FR-CHK-06; AC-CHK-01-06, AC-CHK-06-06, AC-CHK-06-07. **Tests:** TC-CHK-01-06, TC-CHK-06-06, TC-B08-S19/S20. **Compat.:** compatible (stricter 409 only where BA already requires online-only).
- **Classification.** Clarification (window value is a parameter; BA PD-10 treats limits as targets). **TL recommendation:** accept.

### CP-B08-03 - NFR-06 and browser storage limits
- **Current BA.** NFR-06 (`03-SRS.md:90`): "Device offline 10min with 100 queued scans; app restart; reconnect before validity end ... 0 lost unacknowledged queue items; within 60s after reconnect for 100 items; explicit terminal outcome; no duplicate server entry." PD-10: NFRs are release targets for the project, not measurements.
- **Omission.** Browser storage may be evicted, cleared by the user, or lost with the device; no web implementation can guarantee zero loss.
- **Proposed text.** Add to NFR-06 conditions: "Under ordinary browser restart with storage persistence granted or not evicted. Loss of local storage or the device is detected on next contact and handled by controlled cessation; unacknowledged items lost this way are reported as unresolved, never as unused."
- **Impact.** Technical: persist() request, quota cap, loss detection. Security: none. Financial: loss => usage non-establishable (INV-FIN-3). **FR/AC:** NFR-06, FR-CHK-07; AC-CHK-07-01/02. **Tests:** TC-B08-S04/S24, FS-QUE-04/05. **Compat.:** weakens an absolute target to a qualified one. **Classification:** clarification of a target, but arguably a **material change to an acceptance target**; TL decides. **Recommendation:** accept with the "ordinary restart" wording; keep the 100-items/60 s target.

### CP-B08-04 - Prototype returns ACCEPTED locally (WITHDRAWN as a BA proposal)
- **Current BA.** AC-CHK-06-01: "PROVISIONAL + queue persisted, hiển thị chưa được server xác nhận."
- **Finding.** No BA contradiction: only the retained, unused prototype `checkinCrypto.verifyOffline` returns `ACCEPTED`. It is not wired to the scanner page.
- **Disposition.** Withdrawn as a CP; tracked as implementation requirement CR-19 (rewrite) and test TC-B08-S38. No BA text change. **Recommendation:** close.

## 6. Technology verification (P02-C06)

Method: official-site search results (snippets only, no page-level reading). `WEB-OFFICIAL` = MDN/WebKit/vendor; `WEB-WEAK` = mirrors/aggregators. **Project versions** (`frontend/package.json`): React ^19.2.8, Vite ^8.3.0, react-router-dom ^7.18.4.

| Candidate | Verified | Not verified / conflict | Disposition |
|---|---|---|---|
| Service Worker (native) | Existing in repo (`checkinPwa.js`) | MDN baseline/support not retrieved | RETAIN as baseline; **browser-support still UNVERIFIED** |
| IndexedDB (native) | MDN: `IDBTransaction.durability` has `"strict"` (commit confirmed on persistent storage), `"relaxed"`, `"default"` (WEB-OFFICIAL); Firefox-only experimental `readwriteflush` | browser support table for `durability` not retrieved | BASELINE; request `"strict"` in PoC, treat as hint |
| Web Crypto | MDN: `CryptoKey` is serialisable and storable in IndexedDB; `extractable:false` blocks `exportKey/wrapKey`; secure context only (WEB-OFFICIAL) | algorithm support matrix per browser (RSA PKCS1 verify, ECDSA P-256) not retrieved | BASELINE; PoC-01 verifies on real engines |
| Web Locks | MDN "Baseline widely available" since March 2022; caniuse first versions Chrome 69, Edge 79, Firefox 96, Safari 15.4; secure context (WEB-OFFICIAL) | current-version tables | ADOPT as coordination aid with fail-closed fallback; **not the sole correctness mechanism** |
| BroadcastChannel | MDN shows "Baseline" (WEB-OFFICIAL snippet) | exact dates | ADOPT advisory only |
| StorageManager | MDN: `persist()` is a **request**; Chromium decides by heuristic, Firefox prompts; persistent origins are protected from browser-initiated eviction but users can still clear; proactive eviction of unused origins exists **only in Safari** (WEB-OFFICIAL) | WebKit: ITP deletes script-writable storage (incl. IndexedDB, SW registrations) after 7 days of no user interaction, **home-screen web apps are exempt** per WebKit's tracking-prevention page, but 2020/2022 bug reports show disputes about cookies (WEB-OFFICIAL, dated) | ADOPT `persist()`/`estimate()`; for iOS require the installed home-screen app; hardware-deferred TC-B08-S50 stays deferred |
| Background Sync | MDN: "Limited availability"; caniuse: Chrome/Edge supported, Safari not supported (all listed versions), Firefox not supported to the versions listed (data ~515 days old) (WEB-OFFICIAL/WEB-WEAK) | currency of Firefox/Safari rows | REJECT as correctness mechanism (confirmed) |
| `performance.now()` | MDN: spec says it should tick during sleep, but browsers do not reliably do so; `Date.now()` is suggested for long durations (WEB-OFFICIAL) | per-browser sleep behaviour | design assumes it may stall (doc 33) |
| Workbox | npm/aggregators show v7.4.0 as latest seen (WEB-WEAK); repository states MIT (licence changed from Apache-2.0 to MIT at v4.0.0) (WEB-OFFICIAL, GitHub) | official current release/maintenance cadence | DEFER; not needed for baseline; `workbox-background-sync` REJECTED (second queue) |
| vite-plugin-pwa | v1.2.0 is MIT, peer Vite 3.1-7, requires workbox-build/window ^7.4.0 (jsDelivr `package.json`, WEB-WEAK); v1.3.0 release notes list "Add vite 8 peer dependency support" (aggregator, WEB-WEAK) | **no first-hand confirmation that a released version supports Vite 8.3**; project is on Vite ^8.3.0 so **1.2.0 is incompatible** | DEFER/CONDITIONAL; do not select; would need 1.3.0+ verified from npm |
| Dexie.js | Apache-2.0 (npm, Snyk, Socket pages agree; WEB-WEAK) | **latest version unresolved** (4.0.11, 4.2.1, 4.4.3, 4.4.7 all seen); React 19/Vite 8 compatibility not checked; a Socket.dev page title mentions an npm supply-chain incident ("Shai-Hulud ... 834 packages compromised"); I did not read it and it is not shown to involve Dexie, but it is a reminder to pin and audit any new dependency | CONDITIONAL; native IndexedDB stays the baseline; any dependency needs TL approval + lockfile pinning + integrity audit |
| Dexie Cloud / external sync | out of scope | - | REJECT |

Conclusion: the baseline (native SW, native IndexedDB, Web Crypto, Web Locks+BroadcastChannel as aids, StorageManager) needs **no dependency**. Browser **support tables for Service Worker, IndexedDB, Web Crypto algorithms and `durability` are still not first-hand verified**; PoC-01/02/07 must verify on real engines before any support claim. I did not install anything.

## 7. IndexedDB queue reconciliation (P02-C07)

Doc 27 stores kept: `meta, authority, snapshot, scans, outbox_batches, audit_local`. Reconciled changes: `scans` now carries `localDecision in {PROVISIONAL_ADMIT, PROVISIONAL_DENY, NO_DECISION}`; **only `PROVISIONAL_ADMIT` rows have `syncable=true`**; deny/no-decision rows stay as local evidence and are reported in a separate non-admitting diagnostics field if the TL wants them server-side.
**Atomic invariant (I-IDB-1).** For a provisional local admission, one `readwrite` transaction covering `scans`, `meta` (`lastSeq`, `chainHead`) and, if present, `outbox` bookkeeping writes the observation, the local-admission state and the queue entry together. The UI shows "recorded/permitted" **only in `transaction.oncomplete`**; `onerror/onabort/QuotaExceeded` => "NOT RECORDED, do not rely"; no gate-open action is offered on failure. `durability: "strict"` requested.
**Multi-tab.** Correctness: IndexedDB transaction atomicity plus a **unique index on `idempotencyKey`**, a **unique `seq` key**, and an **epoch/lock-token record in `meta`** (`writerToken`, compared inside every writing transaction) so a stale tab's write aborts. Web Locks (`gate:<designationId>:scanner`) and BroadcastChannel only reduce contention and notify UI. **Unsupported Web Locks => offline authority is not offered** (fail-closed; online scanning still works). Unsupported BroadcastChannel => polling on focus.
**Loss modes.** Ordinary restart: data persists (verified by PoC-02 before claiming). Eviction, user clearing, quota failure, transaction failure, device loss: detection via `meta` missing/`chainHead` mismatch with server watermark; consequence = designation stays UNRESOLVED until CESSATION; usage stays non-establishable.

## 8. Synchronization v2 revalidation (P02-C08)

Revalidated against V19 and the B07 engine:
- **Global logical identity preserved**: `idempotencyKey` is globally unique for authenticated outcomes (V19 partial unique index); sync items carry the same key and the same `clientCheckinAt` string; fingerprint `v1` unchanged.
- **Authentication before replay**: the sync endpoint authenticates the device first (same resolve step as `SubmitCheckinApplicationService`), then per item replays by key only if device and fingerprint match; otherwise per-item `CHECKIN_REQUEST_CONFLICT` (non-terminal).
- **Rule S0 (new).** Only `PROVISIONAL_ADMIT` observations are sent to the Admission Engine. A denied/no-decision scan must never become a server ACCEPTED.
- **Per-item ack (corrected wording).** Doc 28's `ackedThroughSeq` is a **derived convenience value**; it is computed only as the highest seq `k` such that **every** seq `<= k` has an individually recorded terminal outcome; clients must still mark individual items from the `results[]` array and **never** delete an item because a larger seq was acknowledged. A response that omits an item leaves it unacknowledged.
- Failure matrix (design): lost response after commit => replay returns stored result; duplicate batch same id/same digest => stored results; same id/different digest => 409 `BATCH_DIGEST_MISMATCH`, none processed; same item id/different payload => per-item conflict; out-of-order => adjudicated independently, watermark advances contiguously only; sequence gap => `closure.missingSeqs`, closing refused; revoked device => D-B08-25 (default: refuse batch, items stay); authority expired => items still accepted for adjudication (they are evidence; server time decides) but flagged `LATE_AUTHORITY`; partial batch failure => per item; client restart mid-sync => `SENDING` recovered to `SENDING_UNKNOWN` and resent byte-identical.
- Retryable vs authoritative: HTTP 429/5xx/network/timeouts and per-item `TEMPORARY_FAILURE`/`CHECKIN_REQUEST_CONFLICT` are **retryable/non-terminal**; `ACCEPTED, DUPLICATE, INVALID_SIGNATURE, WRONG_EVENT, EXPIRED_WINDOW, TICKET_VOIDED, EVENT_CANCELLED, EVENT_NOT_ACTIVE` are **authoritative business results**.
- Reuse: the sync service loops over the existing per-item engine path; it must not hold a DB connection across items (CLOSURE-12); lock order untouched (G, L1, ... L6, L7); designation/closure rows are written outside the per-ticket critical section and their position in the global order is derived after B07 acceptance (D-B08-18).

## 9. Centralized Audit compatibility (P02-C09)

Verified from the audit design (PROPOSAL, direction approved): independent Audit Service + dedicated PostgreSQL `audit_service` + Kafka; durable **source ledger** in each service DB (`audit_source_event` immutable, `audit_delivery_state` mutable); ledger insert is the **last** statement of the business transaction and takes no lock on shared business rows; no synchronous Audit Service/Kafka call in the admission transaction; NGINX routing `^~ /api/admin/audit/` -> audit service, `/internal/` -> 404, no Spring Cloud Gateway. Doc 15 principle: device observation => outcome `OBSERVED`, never authoritative; authoritative result is a separate event linked by `causationId`. Doc 31 (audit) says: if B07 does not approve `revoked_by`/`checkin_device_audit`, FR-CHK-03 audit stays unmet and the audit ledger **must not** quietly become the only revocation store - consistent with my position that **F7-12 stays a B07 obligation**.

Proposed B08 event contracts (all PROPOSED, no topic or event name created; names are shared contracts):
| Event | Producer / when | Authoritative? | Correlation / causation |
|---|---|---|---|
| `OFFLINE_AUTHORITY_GRANTED` | designation tx | yes (server decision) | correlationId = designationId |
| `OFFLINE_AUTHORITY_ACTIVATED`, `..._REVOKED`, `..._EXPIRED`, `..._CLOSED` (kind RECONCILED/CESSATION) | state-transition tx (deterministic event id per transition) | yes | causation = grant event; REVOKED links the B07 revocation record |
| `LOCAL_OBSERVATION_RECEIVED` | sync tx per item | **no** - content is client-generated, untrusted; stores sync receipt (batchId, seq, fingerprint prefix) | causation = grant |
| `LOCAL_PROVISIONAL_DECISION_OBSERVED` | same | **no**, outcome `OBSERVED`, actor DEVICE | causation = observation |
| `SYNC_BATCH_RECEIVED` | sync tx | yes (server receipt) | correlation = batchId |
| `AUTHORITATIVE_ADMISSION_RESULT` | derived from `checkin_records` in the engine tx | yes | causationId = observation event |
| `OFFLINE_RECONCILED` | closure tx | yes | causation = last batch |
The audit service never gates admission; a Kafka/Audit outage cannot block sync. Client-supplied fields are stored as claims, never as audited facts. Dependency on B07 closure: designation REVOKED link requires CLOSURE-05's durable actor.
