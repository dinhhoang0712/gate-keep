# 25 - ADRs: Offline Authority and Handover, Cryptography, Clock Skew (APP-07)

> **Phase 02 closure revision (TL review CHANGES_REQUIRED_BEFORE_POC_APPROVAL):** this document is superseded where it conflicts with docs 31-34. Known corrections: (1) decision-ID citations were mapped to the wrong Phase 01 IDs and are corrected here (see doc 34 section 1); (2) the financial exposure claim (`ticket remains refundable`) is withdrawn - see doc 32; (3) clock parameters are replaced by doc 33; (4) device-signed observations are OPTIONAL per Phase 01 D-B08-07 (defer). Original text is otherwise preserved.

Status: PROPOSED (not approved). Builds on docs 04, 05, 06. Combined into one file; each ADR is separately decidable (ADR-B08-02 / 03 / 04).

---

## ADR-B08-02 Offline authority lifecycle and handover

### Context
BA: at most one event-scoped ACTIVE device per event is offline authority; designation online by Organizer/Admin; no self-designation; no unsafe offline handover; replacement offline only after previous authority ended safely or documented cessation; otherwise replacement is online-only.

### Decision
States (extends doc 04): `REQUESTED -> GRANTED -> ACTIVE -> TERMINATING -> CLOSED_SYNCED | CLOSED_CESSATION`. A partial unique index on `(event_id) WHERE state IN ('GRANTED','ACTIVE','TERMINATING')` makes a second authority impossible at the database level (409 `OFFLINE_AUTHORITY_EXISTS` / `OFFLINE_AUTHORITY_NOT_CLOSED`).

| Step | Actor | Preconditions | Effect | Failure behaviour (fail-closed) |
|---|---|---|---|---|
| Grant | Organizer (owner) / Admin, online | device event-scoped, ACTIVE, belongs to event; no non-closed designation | row GRANTED | refuse; no cert issued |
| Activation | Device, online, authenticated by `X-Device-Key` | GRANTED; device generates non-extractable ECDSA P-256 key and sends public key | server issues trust bundle + certificate; row ACTIVE; `activatedAt` | no activation -> device stays online-only |
| Validity | Device | clock guard passes (ADR-B08-04); `now` within `[notBefore, notAfter)`; event not known cancelled; device not known revoked | may emit PROVISIONAL_ADMIT | any failure -> `NO_DECISION` / online-required (AC-CHK-06-07) |
| Revocation / cancel known | Server | device revoked or event cancelled | designation -> TERMINATING in the **same tx** as revoke (hook CR-10) | **A disconnected device is not disabled.** Exposure ends at `notAfter` or on next contact |
| Expiry | Device | `now >= notAfter` | provisional admission stops; queue kept | UI "reconnect and sync" |
| Closure E1 | Device + server | closing sync: all seq `1..chainHead` acknowledged with terminal outcomes, chain verified | CLOSED_SYNCED | missing seq -> stays TERMINATING |
| Closure E2 | ADMIN, documented procedure | evidence note (reason, who, when), device marked unrecoverable/destroyed | CLOSED_CESSATION; unresolved seq recorded as `LOST_UNSYNCED` | needs durable audit row (BLK-02 linkage) |
| Handover | Organizer/Admin | previous designation CLOSED_*; new device online | new GRANTED allowed | otherwise replacement online-only (AC-CHK-06-06) |
| Recovery (device lost/browser cleared) | Admin | detection: device reconnects with unknown chain, or reported lost | E2 | never silently re-activate the same seq space; a re-activated device gets a **new `authorityEpoch`** and seq restarts, old epoch must be closed first |

### Constraints
- No claim that the server fencing token (`authorityEpoch`) disables an offline browser; it only lets the **server** reject sync batches from a superseded epoch and lets a reconnecting device learn it was superseded.
- D-15 (doc 12) is preserved: `usageEstablishable` stays conservative; closure evidence E1/E2 is the **only** proposed exit and requires TL approval (D-B08-02). A7-0056 remains outstanding.
- Designation transitions are durable rows (who/when/why), independent of BATCH-12.

### Alternatives rejected
Auto-handover on timeout (unsafe: the old device may still be admitting); multiple authorities with merge (contradicts BA); designation by device request (BA forbids self-designate).

---

## ADR-B08-03 Cryptography and trust bundle

### Context
NFR-09: alter payload/signature, wrong key/event/window => 0 invalid accepted; **no private key on the client**. Server verifier currently ignores `kid` and has one RSA key (V-09, V-10).

### Decision
1. **QR verification on device** with Web Crypto `RSASSA-PKCS1-v1_5`/SHA-256 using public JWK(s) from the trust bundle, matched **by `kid`**. `importKey(..., extractable=false)`.
2. **Trust bundle** = JSON `{bundleVersion, designationId, eventId, deviceId, authorityEpoch, issuedAt, notBefore, notAfter, serverTime, qrKeys:[{kid, jwk, notAfter?}], denyListDigest, snapshotId}` signed as **JWS RS256 by a dedicated "offline-bundle" signing key**, separate from the QR key (D-B08-06). Public part of that key is delivered through the authenticated provisioning response over TLS, pinned per device at activation.
3. **Unknown `kid`** -> `NO_DECISION` (PENDING; online required), never PROVISIONAL_ADMIT. **Bad signature / malformed claims / wrong event** -> `PROVISIONAL_DENY` with reason; **expired window per ADR-B08-04** -> `PROVISIONAL_DENY`.
4. **Rotation**: bundle carries current + previous kid. Server currently has a single key and ignores kid; true rotation requires a catalog-side keyring and kid-aware verifier (CR-06/07). First B08 slice may declare rotation unsupported and fail closed on any kid change (D-B08-30).
5. **Tampering of the bundle** in storage: bundle JWS is re-verified at every app start and before each decision cache refresh; failure -> offline disabled.
6. **Observation integrity**: each observation is `hash = SHA-256(prevHash || canonical(record))` and signed with the device's non-extractable ECDSA key. The server stores the public key at activation and can detect gaps, reorders and edits.
7. **Private keys**: server private keys (QR key, bundle key) are **never** sent to the browser; no endpoint exports them; logs and docs must never contain them.

### Honest limits
- Non-extractable Web Crypto keys prevent export through JS but are **not hardware-backed** and can be used by any script running in the origin (XSS) or by someone with browser-profile access. The chain/signature gives tamper **evidence**, not tamper prevention.
- An attacker who controls the browser storage can replace both bundle and pinned verification key; defence is the short certificate lifetime, sync-time server verification of every QR signature (server re-verifies everything), and revocation of the device key.
- Offline QR validity does not prove the ticket is unrevoked; only the snapshot deny-list (with its age shown) narrows that.

### Test hooks (all NOT_EXECUTED)
altered payload byte, altered signature, swapped event, unknown kid, previous kid, expired bundle, tampered bundle JWS, replaced device key, truncated chain.

---

## ADR-B08-04 Clock skew and time handling (APP-07)

### Context
Device wall clock (`Date.now()`) is user-controllable; server time is authoritative for admission (PD-05). Offline, the device must still decide whether the ticket window and certificate are valid.

### Decision
**Time sources on device**: (a) wall clock `W`, (b) monotonic `M = performance.now()` (does not jump with wall clock changes while the page lives, resets on process restart), (c) server anchor `(serverTime S0, W0, M0)` captured at provisioning/last successful contact.

**Estimated server time** `E = S0 + (M - M0)` while the same page session lives; after restart: `E = S0 + (W - W0)` bounded by a persisted high-water mark `H = max(W observed)`.

**Guards** (fail closed):
1. Rollback: `W < H - 30 s` -> clock anomaly -> `NO_DECISION` until online re-anchor.
2. Forward jump: `W - H > maxGap` where `maxGap = 6 h` (tunable) without contact -> flag anomaly, require re-anchor.
3. Drift vs anchor: `|W - E| = d`:

| d | Behaviour |
|---|---|
| <= 30 s | normal |
| 30 s - 5 min | PROVISIONAL allowed except within a **guard band of `d + 30 s`** around `validFrom`/`validUntil`/`notAfter`; banner "clock off by X" |
| 5 min - 1 h | PROVISIONAL_DENY near boundaries only if inside band; otherwise offline disabled recommended - **default: offline disabled** (D-B08-23) |
| > 1 h | offline disabled, online required |

4. Window checks use the half-open interval `[validFrom, validUntil)` in UTC epoch seconds with `E`, not `W`.
5. Certificate: valid only if `notBefore <= E < notAfter`; unknown/expired -> no decision.
6. Timezone: all comparisons in epoch seconds; the device timezone only affects display.
7. Restart / sleep: persisted `H` and `(S0, W0)`; `M` is reset so after restart `E` uses wall clock and is marked `LOWER_CONFIDENCE`.
8. Late sync: nothing client-side can fix it; server evaluates at its own time (R2). `clientCheckinAt` is stored byte-for-byte and used for timeline only (`min(client, server)`).
9. Fabricated timestamps: server never trusts `clientCheckinAt` for admission; it stores `serverReceivedAt` and `observedSkew = serverReceivedAt - clientCheckinAt` at batch level for anomaly reporting (not decisions). Timestamps in the future beyond `+5 min` of server time are flagged.

### Case matrix (all design; NOT_EXECUTED)

| Case | Expected |
|---|---|
| +30 s / -30 s | normal / normal (edge of tolerance) |
| +5 min | banner, boundary guard band 5.5 min |
| -5 min | same |
| +1 h / -1 h | offline disabled (default) |
| Rollback by user | detected by `H`; NO_DECISION |
| Forward jump 1 day | anomaly; re-anchor needed |
| App restart mid-window | `E` from wall clock, LOWER_CONFIDENCE; guard band widened by 30 s |
| Timezone change | no effect on decisions |
| Certificate expires at 18:00:00 | scan at 17:59:59 permitted, 18:00:00 denied (half-open) |
| Scan exactly at `validFrom` / `validUntil` | admit / deny |
| Sync after validUntil | `EXPIRED_WINDOW` server side |
| Fabricated far-future `clientCheckinAt` | stored, flagged, ignored for admission |

### Limits
A device whose user set the clock consistently from the start of the offline window and never re-anchors can still widen the window. Bound = certificate `notAfter` anchored by `S0`. Documented as residual risk R-CLK-01.
