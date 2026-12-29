# 33 - Clock-Skew, Offline Window and QR Key Lifecycle Revision (P02-C04, P02-C05)

Status: PROPOSED. **All numeric values are experimental PoC parameters set by the TL, not measured or guaranteed production properties.** Supersedes the clock table (±30 s/5 min/1 h bands) and the certificate-lifetime wording of ADR-B08-04 and doc 25. Canonical BA PD-05 unchanged: server decides at `serverReceivedAt`.

## 1. TL parameters (initial PoC values)

| Name | Value | Meaning here |
|---|---|---|
| `W_max` (maxOfflineWindow) | 30 min | Maximum time from the **last successful server contact** during which new provisional admissions may be issued |
| `W_upper` | 60 min, **conditional** | Configurable upper bound; usable only after PoC metrics are reviewed by the TL |
| `u_accept` | 2 s | A calibration is accepted only if its uncertainty `u_cal <= 2 s` |
| `u_max` | 5 s | If estimated uncertainty exceeds this, provisional admission stops |
| `T_cal` | 30 s | While online the client recalibrates (and refreshes its lease) at this interval |
| `D_max` | 2 s | A wall-vs-monotonic discontinuity above this loses calibration |

Compatibility with canonical BA: BA fixes no offline duration or clock tolerance; it requires missing/wrong key or cache => no provisional (FR-CHK-06, AC-CHK-06-07) and server PD-05 adjudication. Phase 01 D-B08-09 proposed 12 h certificate lifetime and 2 h snapshot staleness; **those values are superseded** by `W_max` (to be recorded as an amendment of D-B08-09, TL-approved; see doc 34).

## 2. Time model

Notation: `m` = `performance.now()` (monotonic within one page lifetime), `w` = `Date.now()` (wall), `S` = server time.

**Calibration** (online): record `m0`, send authenticated request, read server time `S` (millisecond field in the body, not the 1-second `Date` header), record `m1`. The server stamped `S` somewhere between request send and response; therefore at `m1` the true server time lies in `[S, S + RTT]`, `RTT = m1 - m0`.
`S_cal = S + RTT/2`, `u_cal = RTT/2 + eps`, with `eps` a timer-resolution allowance (**PoC to measure**; I use 0.1 s as a placeholder because browsers may coarsen timers - UNVERIFIED). Accept only if `u_cal <= u_accept` (2 s); keep the best (smallest `u_cal`) of the last calibrations. A calibration also refreshes the **lease** (section 4).

**Estimate** (offline): `E(m) = S_cal + (m - m_cal)`; uncertainty `u(m) = u_cal + rho*(m - m_cal) + sum(|D_i|)` where `rho` is an assumed maximum relative error of the monotonic clock versus the server clock (placeholder 200 ppm; PoC measures) and `D_i` are sub-threshold discontinuities absorbed (below). The estimated interval is `[E - u, E + u]`. The wall clock `w` is **never** used as the time source; it is only a discontinuity detector.

**Discontinuity detector**: at every tick (1 s timer, plus at every scan, `visibilitychange`, `pageshow`, and Page-Lifecycle `resume`/`freeze` where present) compute `D = (w - w_prev) - (m - m_prev)`.
- `|D| <= D_max`: absorb, `u += |D|`.
- `|D| > D_max`: **calibration lost** (state `CALIBRATION_LOST`).
This detects: wall-clock rollback or forward jump (wall moves, monotonic does not), OS sleep and browser freeze (monotonic **may not advance** during OS sleep per MDN, while wall does - so `D` equals the sleep length; I do **not** claim `performance.now()` always advances during sleep, and the design is correct either way because any divergence beyond `D_max` is fatal to calibration), and tab throttling that skips time.
If `u > u_max` the state is `UNCERTAIN`.

**Restart**: `performance.timeOrigin` changes and `m` restarts, so calibration is lost. A restarted page cannot prove how much real time passed (the persisted wall clock could have been changed). **Decision: fail closed - after a browser restart no new provisional admission is issued until an online recalibration.** The queue and observations are preserved and syncable. (Alternative considered and rejected for the PoC: resume from the persisted wall clock with widened uncertainty; it cannot be bounded against a user-set clock.) The cost is operational: a restart while offline degrades the gate to online-only until contact; this must be measured in PoC-06 and shown to the TL.

**Timezone / DST / locale changes**: epoch arithmetic is timezone-free; only display changes; `D` stays ~0.

**Certificate and window boundaries**: all comparisons use epoch milliseconds; half-open intervals as in PD-05.

## 3. Provisional admission rule (complete required validity interval)

A local `PROVISIONAL_ADMIT` is allowed only if **all** hold at scan:
1. State is `CALIBRATED`; `u <= u_max`.
2. `m - m_lastContact <= W_max` (lease still within the offline window; contact = last successful authenticated server response).
3. Let `lo = max(ticket.vf, bundle.notBefore, lease.notBefore)` and `hi = min(ticket.vu, bundle.notAfter, lease.notAfter, event.endsAt)`. Require **`E - u >= lo` and `E + u < hi`** (the whole uncertainty interval lies inside the half-open validity interval).
4. Trust bundle valid, QR signature verifies under a bundle key whose own validity covers the interval (section 5), event/device not known cancelled/revoked, authority ACTIVE in the bundle, snapshot deny-list does not contain the ticket.
Otherwise: `PROVISIONAL_DENY` with a reason (clear violation: bad signature, wrong event, outside window by more than `u`) or `NO_DECISION` (insufficient confidence: uncertain/lost clock, unknown kid, lease expired, near a boundary) which requires online verification. **Neither DENY nor NO_DECISION observations are submitted to the Admission Engine as admissions** (see doc 31 section 7 rule S0).

Worked boundary example: `vu = 18:00:00`, `u = 2.4 s` => last admissible `E` is just below `17:59:57.6`; at `E = 17:59:58` the scan is `NO_DECISION` (online required) even though the nominal clock says inside. This is intentionally conservative; staff impact (queueing at the end of validity) is a PoC metric.

## 4. Lease (refreshes the offline window)

While online, every `T_cal` the client calls a calibration/heartbeat that returns `{serverTimeMs, designationId, authorityEpoch, authorityState, leaseNotAfter = serverTime + W_max}`, signed by the bundle signing key. `leaseNotAfter` is checked with the same interval rule. The bundle (keys, deny-list digest) is re-fetched only when its digest changes. A heartbeat endpoint is an **API proposal** (not created, no contract changed). A signed lease provides integrity against accidental corruption and gives the server a durable statement of what authority the device held; it does **not** stop a party with write access to browser storage from replaying an older still-valid lease (bounded by `W_max`).

The server records the last lease/contact time per designation. The server may compute `exposureHorizon = lastContact + W_max + u_max` for staff display, but **expiry of the horizon is not evidence of non-use** (doc 32, INV-FIN-3); it only labels the authority `EXPIRED` (state, doc 31 section 4).

## 5. QR trust bundle and key lifecycle (actual B07 behaviour first)

### 5.1 Verified current behaviour (SRC)
- Wire format `<kid>.<b64url(json)>.<b64url(sig)>`, RS256 (`SHA256withRSA`) over the ASCII of the payload segment; signer writes the constant `RsaKeyProvider.KEY_ID = "ticket-service-key-1"` (`TicketQrSigner.java`, `RsaKeyProvider.java`).
- `TicketQrVerifier` splits on `.`, **ignores the `kid`**, and verifies with the single `RsaKeyProvider` public key.
- `JwksController` serves `/.well-known/jwks.json` with that one key and that `kid`; NGINX routes it to ticketing-platform; the key is loaded from `ticketing.qr.private-key-path`; `require-existing-key=false` allows silent regeneration for a first bootstrap, which would invalidate every issued QR (documented in the class comment).
- Client prototype `checkinCrypto.verifyOffline` matches JWKS by `kid`, returns `PENDING` for an unknown kid, but returns `ACCEPTED` locally (to be replaced).

### 5.2 Design (RS256 retained; no KMS; no private key in the browser)
| Topic | Design |
|---|---|
| Key identifiers | `kid` is a stable opaque id; the existing id `ticket-service-key-1` is kept for the existing key so **all legacy QRs remain valid** |
| Server keyring (future) | `kid -> {publicKey, status: SIGNING | VERIFY_ONLY | REVOKED, notBefore, verifyUntil}`; exactly one SIGNING key; verification selects the key by `kid`; **unknown or REVOKED kid => reject (`INVALID_SIGNATURE`)**; kid/key mismatch => reject |
| MVP | One key. The only change needed for safety is **strict kid check** (reject any kid other than the keyring's) and tests; the current "ignore kid" behaviour is not unsafe today because the signer only ever emits one kid, but it makes rotation impossible to reason about. Any verifier change is a production change needing approval at implementation |
| Public-key distribution | (a) JWKS endpoint: all `SIGNING` and `VERIFY_ONLY` keys; (b) the signed bundle: the same set plus `status`, `notBefore`, `verifyUntil` and `keyringVersion` |
| Signed trust bundle | JWS RS256. Signing key: D-B08-06 (Phase 01) recommends a **dedicated** key; reusing the QR key is the alternative that adds no new key material. No new KMS either way; key stored like the QR key. TL to decide |
| Trust bootstrap | First provisioning is an authenticated HTTPS request on the same origin using the device key. The bundle's verification key is delivered in that response, so the bundle signature does **not** protect against a compromised origin or an attacker who can write the device's storage; it provides integrity/versioning across reloads and a signed server statement for audit. Stated plainly so the TL does not over-rely on it |
| Bundle expiry | `bundle.notAfter = lease/issue + W_max`; expired bundle => offline disabled (NO_DECISION), observations preserved |
| Rotation procedure (manual, not automated) | 1) add key2 as VERIFY_ONLY to keyring/JWKS; 2) wait >= `W_max` + refresh margin so every online gate fetched it; 3) switch SIGNING to key2; 4) keep key1 VERIFY_ONLY until the last ticket signed by key1 expires (`max(vu)`) plus grace; 5) retire. A device partitioned longer than the pre-publish wait sees an unknown kid for key2-signed QRs and returns `NO_DECISION` (online required) - never ACCEPT |
| Unknown key | Offline: `NO_DECISION` (the ticket may be genuine). Server: `INVALID_SIGNATURE` |
| Compromised key during partition | Revocation of a kid reaches an offline device only on next contact; maximum exposure = remaining lease (<= `W_max`). A forged QR admitted in that window is detected when the server verifies it at sync (`INVALID_SIGNATURE`), but the physical entry has happened. Residual risk R-CRY-06, accepted only by TL |
| Browser keys | A non-extractable `CryptoKey` cannot be exported through the Web Crypto API but is **not hardware-backed**; any script in the origin can use it and a profile-level attacker may copy storage. Device-signed observations remain **optional** per Phase 01 D-B08-07 (defer; reserve claim). The Phase 02 ADR text that required them is withdrawn; the hash chain alone detects accidental loss/reorder, not malicious edits |
| Private keys | Never sent to browsers; no export endpoint; never logged |

### 5.3 Rotation-compatibility tests (design; NOT_EXECUTED)
Legacy QR with `ticket-service-key-1`; key2 QR with bundle containing key2; key2 QR with stale bundle (NO_DECISION); VERIFY_ONLY key1 after switch; REVOKED kid; kid swapped with valid signature of another key; truncated JWKS; bundle with key whose `verifyUntil` is inside the window; `require-existing-key=true` start without key (hard fail).

## 6. Information still unmeasured (PoC-06/07)

Timer resolution per browser; real RTT/2 distribution on venue Wi-Fi; `D` noise floor; sleep/freeze behaviour per browser/OS (iOS Safari, Android Chrome, desktop); restart frequency. No value above is a performance claim.
