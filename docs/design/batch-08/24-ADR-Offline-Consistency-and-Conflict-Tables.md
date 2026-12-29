# 24 - ADR-B08-01: Offline Consistency Model and Conflict Decision Tables

> **Phase 02 closure revision (TL: CHANGES_REQUIRED_BEFORE_POC_APPROVAL):** table 4.1 row 3/4 "financial effect: gap" and the observed-marker alternative C are corrected by doc 32 (D-15 already blocks voluntary refund/transfer/void); only observations with local decision PROVISIONAL_ADMIT are submitted to the engine (doc 31 s8 rule S0); authority/state names follow doc 31 s4; clock rules follow doc 33. Original text preserved.

Status: PROPOSED (not approved). Supersedes the informal wording of docs 02/11 only after TL approval; the 15 scenarios C1..C15 in doc 11 remain valid and are cross-referenced below.

## 1. Vocabulary (normative for B08)

| Term | Meaning | Where it exists |
|---|---|---|
| **Authoritative admission** | A `checkin_records` row with `outcome=ACCEPTED` and an `entry_no`, produced only by the B07 Admission Engine under G/L1/L6/L7 at server time | PostgreSQL |
| **Local provisional decision** | The scanner's own verdict from cached trust data, always labelled PROVISIONAL (`PROVISIONAL_ADMIT` / `PROVISIONAL_DENY` / `NO_DECISION`). Never rendered as "ACCEPTED" or "valid" without server confirmation | browser UI + queue |
| **Offline observation** | An immutable queue record: seq, QR payload, `clientCheckinAt` (byte-stable), local decision, certificate id, clock reading, hash-chain link, device signature | IndexedDB, later server ledger |
| **Offline authority** | The single designation (event + device) permitted to emit PROVISIONAL_ADMIT while disconnected | `checkin_offline_designations` |
| **Offline window** | Interval during which the authority may operate without server contact: `[activatedAt, certificate.notAfter]` | certificate |
| **Sync** | Submission of observations; each is adjudicated by the Admission Engine at server receive time | `/offline/sync` (proposal) |
| **Conflict** | Server outcome differs from the local decision, or two observations compete for one entry | sync result + UI |
| **Uncertain outcome** | The client does not know whether the server committed (timeout, lost response, `TEMPORARY_FAILURE`, `CHECKIN_REQUEST_CONFLICT`) | queue state `SENDING_UNKNOWN` |

## 2. Guarantees and explicit non-guarantees

Guaranteed (if designed and tested as specified):
1. Server never records two ACCEPTED rows beyond `maxEntries` for a ticket (V8 unique index + L6).
2. A replay of the same observation (same device, same fingerprint) returns the first stored result and adds no entry.
3. An observation is never reported as acknowledged unless the server returned a terminal outcome for exactly that item.
4. No local PROVISIONAL decision is ever shown or stored as `ACCEPTED`.
5. A UI "recorded" confirmation appears only after the IndexedDB transaction has committed.

**Not guaranteed (must appear in UI copy, runbook and TL report):**
- **Globally exactly-once physical admission is NOT claimed.** During a partition a second device, a manual door override, a duplicated printed QR or a screenshot can admit a second person. The system detects and reports this after sync; it cannot prevent it.
- A server revocation, event cancellation or ticket void does **not** disable a disconnected browser. There is no remote kill; exposure is bounded by `certificate.notAfter` and the snapshot staleness shown to staff.
- Browser storage can be lost (eviction, user clearing, profile reset, device loss). Loss is detected where possible and handled through closure evidence E2; it is never claimed impossible.
- Local time is not trusted (doc 25).

## 3. Decision rules

R1. The server decision is final (BRule-012, PD-04). The local decision is advisory and stored next to the server result; the two are never merged.
R2. The server evaluates every synced item with `receivedAt` = server clock at ingestion (V-04). It does not take `clientCheckinAt` into any admission decision (PD-05); `clientCheckinAt` feeds timeline `min(client, server)` only.
R3. A synced observation is evaluated exactly like an online scan; **no outcome is added** and no outcome is softened for offline source.
R4. Provenance (`source`, `offline_seq`, `designation_id`, `certificate_id`, `sync_batch_id`) is stored additively and used for display, audit and reporting, never for admission.
R5. Conflicts are surfaced to staff (PD-05: "luu ket qua va hien thi xung dot"); timestamps and entries are never rewritten.

## 4. Deterministic outcome tables

Notation: LD = local decision at scan time; SO = server outcome at sync. "Entered" = the person physically went through (unknowable to the system; staff action decides). Rows are exhaustive for the listed state combination.

### 4.1 Offline observation versus online state at sync time

| # | LD | State at server `receivedAt` | SO | UI / ledger classification | Financial effect |
|---|---|---|---|---|---|
| 1 | PROVISIONAL_ADMIT | Within window, ticket ISSUED, entries left | `ACCEPTED` (entry_no n) | CONFIRMED | Usage established |
| 2 | PROVISIONAL_ADMIT | Within window, entries exhausted by another earlier-committed scan | `DUPLICATE` (ALL_ENTRIES_USED) | CONFLICT_DUPLICATE (physical double-admit possible) | Usage already established by earlier ACCEPTED |
| 3 | PROVISIONAL_ADMIT | `receivedAt >= validUntil` | `EXPIRED_WINDOW` | CONFLICT_LATE_SYNC (AC-CHK-07-04) | **Gap**: ticket not ACCEPTED -> CP-B08-01 |
| 4 | PROVISIONAL_ADMIT | Event ended / not PUBLISHED | `EVENT_NOT_ACTIVE` | CONFLICT_LATE_SYNC | same gap |
| 5 | PROVISIONAL_ADMIT | Event cancelled | `EVENT_CANCELLED` | CONFLICT_CANCELLED | Cancellation refund path applies independently |
| 6 | PROVISIONAL_ADMIT | Ticket VOID / refunded / transferred before sync | `TICKET_VOIDED` | CONFLICT_VOID (admitted a voided ticket) | Needs staff review; D-15 should have blocked voluntary void while a designation is not closed |
| 7 | PROVISIONAL_ADMIT | Device revoked before sync | `DEVICE_REVOKED` (audited, no replay) | CONFLICT_REVOKED; whole batch unusable | Items remain uncommitted; closure via E2 only |
| 8 | PROVISIONAL_DENY | any | whatever engine returns | INFO; a local deny that the server would accept is a false deny (staff impact) | none |
| 9 | any | signature invalid | `INVALID_SIGNATURE` | REJECTED | none |
| 10 | any | wrong event | `WRONG_EVENT` | REJECTED | none |
| 11 | any | same key, same fingerprint already stored | stored outcome (replay) | DUPLICATE_REPLAY, no new entry | none |
| 12 | any | same key, different fingerprint/device | HTTP/item `CHECKIN_REQUEST_CONFLICT` | UNCONFIRMED (not terminal) | none; client keeps item |

### 4.2 Two offline devices for the same event (defensive only)

BA forbids operating more than one offline authority. This table exists for AC-CHK-06-03 / 07-05 defensive fixtures.

| Case | Server behaviour | Result |
|---|---|---|
| Both synced inside window, single-entry ticket | Commit order decides | first = `ACCEPTED`, second = `DUPLICATE` (AC-CHK-07-03) |
| Both synced inside window, `me=2` | Both may be ACCEPTED (entry 1, 2) | allowed |
| One synced after `validUntil` | `EXPIRED_WINDOW` for that one | conflict displayed |
| Second device not designated | Its observations are never PROVISIONAL (AC-CHK-06-04); online it admits normally | n/a |
| Legacy device queue found after replacement | Treated as defensive fixture; replacement stays online-only until closure evidence (AC-CHK-06-06) | no second authority |

### 4.3 Lifecycle events racing with an offline authority

| Event while offline | Server effect | Offline device sees it? | Rule |
|---|---|---|---|
| Ticket transferred | old ticket `TRANSFERRED`, new `ISSUED`; D-15 blocks voluntary transfer once `valid_from <= now()` and a device row exists | Only via snapshot deny-list refresh | If the transfer happened before scan and sync: SO = `TICKET_VOIDED` for old QR, conflict row 6 |
| Admin VOID | `voided_tickets` row | same | same |
| Cancellation (event) | `EVENT_CANCELLED` | not until online | conflict row 5 |
| Refund (verified REFUNDED) | deny hold | not until online | conflict row 6; the claim-hold path in TicketUsageAdapter is outstanding-aware (A7-0056) |
| Device revocation | device REVOKED, designation -> TERMINATING | **No** (cannot recall) | row 7; exposure bounded by notAfter |
| Multi-entry (`me>1`) | counted per accepted rows | local count is per-device only | local PROVISIONAL must never promise entry number; server assigns |

## 5. Mapping to Phase 01 scenarios

C1/C2 -> 4.1 rows 1-2; C3 -> row 3; C4/C5 -> rows 5-6; C6 -> row 7; C7 -> 4.2; C8..C15 unchanged in doc 11 (loss, partial ack, replay, clock). No Phase 01 scenario is contradicted.

## 6. Alternatives considered

- **A. Add a new authoritative outcome `ACCEPTED_OFFLINE`.** Rejected: weakens "ACCEPTED means server admitted", breaks BA outcome list and stats, and every consumer would need review.
- **B. Treat offline observations as ACCEPTED when `clientCheckinAt` is inside the window.** Rejected: contradicts PD-05 and trusts a forgeable client time.
- **C (recommended).** Engine unchanged; provenance additive; optional observed-entry marker for financial guards only (CP-B08-01).

## 7. Consequences / risks

Late sync is the main operational failure mode (staff must sync before `validUntil`; closing sync is mandatory evidence). The marker in C needs a TL ruling and a defined retention rule. Everything here is NOT_EXECUTED design.
