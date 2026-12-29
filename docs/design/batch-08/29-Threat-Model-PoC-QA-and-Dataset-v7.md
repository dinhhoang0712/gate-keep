# 29 - Threat Model, PoC Plan, QA Delta, Dataset v7.0 and Offline Scanner Lab

Status: PROPOSED. **No PoC was executed. No test result in this phase is PASS.** PoC execution needs separate TL authorization, isolated environments only (Testcontainers / local browser profile), never the shared Development runtime.

## 1. Threat model (STRIDE-oriented, condensed)

| ID | Threat | Asset | Mitigation (design) | Residual |
|---|---|---|---|---|
| T-01 | Device owner edits IndexedDB (delete/alter scans) | queue integrity | hash chain + device signature + server gap/watermark; E2 for loss | evidence not prevention; R-QUE-01 |
| T-02 | XSS uses non-extractable key to sign forged observations | observation integrity | CSP, no inline script, short bundle life; server re-verifies QR on sync so forged tickets are rejected | forged *duplicates* of valid tickets only create conflicts |
| T-03 | Stolen device key | authority | revoke -> TERMINATING; bundle short life; revoked sync refused | cannot recall offline use |
| T-04 | Clock manipulation | window | ADR-B08-04 guards + server-time adjudication | R-CLK-01 |
| T-05 | Replay of old batch | duplicate admission | batchId digest + per-item idempotency + fingerprint | none known |
| T-06 | Unknown/rotated QR kid | acceptance of bad ticket | unknown kid -> NO_DECISION; server verifies again | rotation unsupported v1 |
| T-07 | Screenshot/duplicate printed QR at two gates | double entry | detection at sync (DUPLICATE) | **physical double-admit possible** (no global exactly-once) |
| T-08 | Bundle tampering | trust root | JWS re-verify; pinned key | attacker with full profile control |
| T-09 | SW poisoning / stale SW | availability | SW no-cache, version handshake | – |
| T-10 | Sync DoS / large batches | server | <=500 items, rate limits, per-item tx | per-IP shared NAT (see doc 28) |
| T-11 | Private key leakage | QR signing | no key export endpoint, dedicated bundle key, NFR-09 | key-file loss => `require-existing-key` ops risk |
| T-12 | Local storage eviction | queue loss | persist(), quota cap, loss detection, E2 | R-QUE-02 |

## 2. PoC plan (NOT executed; each needs TL authorization + isolated env)

| PoC | Question | Method | Pass criterion |
|---|---|---|---|
| PoC-01 | Web Crypto verifies the real QR format in Chromium, Firefox, WebKit incl. non-extractable import | headless browsers on synthetic keys | verify OK/invalid cases match server `TicketQrVerifier` on same vectors |
| PoC-02 | IndexedDB commit-before-display and crash recovery | Playwright with forced page kill mid-transaction | no acked-but-lost record; `SENDING` recovered |
| PoC-03 | Native IDB vs Dexie ergonomics/size | build both prototypes (needs approval for installing Dexie in a scratch dir) | decision data only |
| PoC-04 | Web Locks single writer, tab crash takeover | two pages | exactly one drain |
| PoC-05 | Partial-ack protocol under killed responses | Testcontainers PG + in-process server, response drops | 0 duplicate entries, 0 lost |
| PoC-06 | Clock guard cases | browser clock emulation | case matrix of ADR-B08-04 |
| PoC-07 | Persistence/quota behaviour per browser | `persist()`/`estimate()` | documented per browser |
| PoC-08 | NGINX 100-500 item POST + rate limit | local compose in isolated project | no 413/429 for the NFR-06 load |

## 3. QA delta (all NOT_EXECUTED)

Adds test cases for ADR rules to `docs/qa/batch-08/test-cases.json`? **Not edited in this phase** to avoid a competing baseline mid-review; the new cases are in `docs/qa/batch-08/failure-scenario-matrix.csv` (IDs `FS-*`) and map to Phase 01 TCs through `requirement-traceability.csv`. After TL approval they are folded into `test-cases.json`.

Levels: L1 unit (queue state machine, clock guard, canonicalisation), L2 browser (Playwright live + route-mock), L3 PostgreSQL Testcontainers (designation uniqueness, sync ledger), L4 concurrency (two-order tests with the B07 pattern), L5 security, L6 hardware-deferred (A7-0090/94).

## 4. Dataset v7.0 (design only)

Additive overlay on Standard Dataset v6.0 (not yet delivered, BLK-07). Synthetic entities only: events with window boundaries, tickets single/multi-entry, designated and non-designated devices, legacy-queue device, voided/refunded/transferred tickets (synthetic), clock-skew fixtures, tampered bundles. **No VNPay protected history, no fabricated financial transactions.** `dataset-v7-fixtures.json` from Phase 01 remains the fixture list; no seeder was written or run.

## 5. Offline Scanner Lab (design)

An isolated, local-only harness: two browser contexts (gate A designated, gate B online-only), controllable clock, network-cut toggle, response-drop proxy, camera replaced by pasted QR strings (hardware tests A7-0090/94 stay deferred). Outputs a JSON evidence file per run. Not built; not run.
