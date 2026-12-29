# 02 - Business Rules (canonical rules preserved; derived design rules marked)

## Canonical (quoted by meaning, not rewritten)
| Id | Rule | Source |
|---|---|---|
| BRule-012 | Offline admission PROVISIONAL; server commit order/time final; one event-scoped ACTIVE designated device; late sync rejected; no global uniqueness during partition | 04-Business-Rules.md:18 |
| PD-04 | Online is final; max one designated authority per event; designation online by Organizer/Admin; identity, key/cache and verification data prepared before network loss; device cannot self-designate; no unsafe handover; replacement offline only after previous authority ended safely or cessation established by controlled documented procedure, else online-only; missing/wrong key/cache, known cancellation/revocation, missing designation => not provisional | 20-Policy-Decisions.md:12 |
| PD-05 | Window `[validFrom, validUntil)` UTC; `serverReceivedAt` decides; client time only timeline `min(client, server)`; sync at/after validUntil => EXPIRED_WINDOW, stored and shown to staff as conflict, no timestamp or turn override | :13 |
| PD-13 | Check-in: authenticate key before replay; same device + same canonical content + same UUID returns old record; other device/content => 409 without leaking; unknown/revoked => structured 200 + own audit; new UUID per scan; **batch 1..500**, item outcomes independent; on infrastructure failure keep unconfirmed items | :21 |
| D-15 (Technical Lead, BATCH-06) | Revocation, inactivity, window end, elapsed time never prove offline scans reached the server | `TicketUsageAdapter.java:62-65` (SOURCE) |
| NFR-06 / NFR-09 | 10 min offline, 100 queued, restart, reconnect: 0 lost unacknowledged; altered/wrong-key/event/window QR never ACCEPTED, no private key on client | 03-SRS.md:90,93 |
| BRule-019 / FR-CHK-08 | Append-only audit; exact replay adds no record; no raw QR/key in audit | 04, 03-SRS |

## Derived design rules (PROPOSAL; each needs Technical Lead confirmation via doc 21)
| Id | Rule | Why |
|---|---|---|
| DR-01 | PROVISIONAL is a **client-local** state. The server never returns or stores it as an outcome; sync always yields a canonical server outcome | "Do not invent canonical result codes"; BRule-012 |
| DR-02 | A device may admit provisionally only while it holds an unexpired, server-signed **offline authorization certificate** bound to (device, event, designation) *and* a signed admission snapshot not older than the staleness limit | AC-CHK-06-04/05/07; "prepared before network loss" |
| DR-03 | Designation is created only by an authenticated Organizer/Admin (JWT) for a device they can manage; the device (API key) can only *fetch* what was designated | AC-CHK-06-05 |
| DR-04 | At most one designation per event in state ACTIVE or TERMINATING (unresolved); enforced by a partial unique index, not application code alone | AC-CHK-01-06, 06-06 |
| DR-05 | Termination (revoke, replace, remove, event end/cancel) moves ACTIVE -> TERMINATING. Only **closure evidence** (closing sync with contiguous watermark, or controlled cessation record) moves it to CLOSED. Revocation, certificate expiry, event end, elapsed time or "no ACCEPTED row" are never closure evidence | D-15, FR-CHK-06 |
| DR-06 | While any designation of the event is not CLOSED (or a legacy event-scoped device is unresolved), D-15 guards stay in force | doc 12 |
| DR-07 | Server authority: the window, event state, ticket state, void/refund holds, entry count, device status are evaluated **at server commit time** under the existing locks; nothing in a certificate or local snapshot can make the server accept | PD-05, BRule-012 |
| DR-08 | Unacknowledged local records are never deleted automatically (not on logout, revocation, certificate expiry or app update); only an authoritative ACK or an explicit audited operator/Admin disposition removes the payload | NFR-06, Data Dictionary LocalQueue (`25-Data-Dictionary.md:54`) |
| DR-09 | A certificate/snapshot never contains a private key, a device API key, buyer PII, or any reusable QR payload | NFR-09 |
| DR-10 | Client clock is untrusted for authority: offline validity is bounded by certificate `notAfter`, a monotonic-clock sanity check against the last server time, and server-side re-evaluation at sync | PD-05 |

## Conflicts between canonical sources (SOURCE)
1. `docs/business-flows.md:95` and `docs/api/ticketing-platform.md` still describe the **pre-BATCH-07** automatic offline flow ("device self-verifies and queues"). It contradicts PD-04 (designation). Registered as F8-11; the BA wins, docs need a BATCH-08 update.
2. `07-Backlog.md:63-64` / RTM show MOBILE among the channels; the instruction limits this phase to Web. No conflict, a scoping note (D-B08-14).
3. `03-SRS` FR-CHK-07 says "Batch giữ thứ tự và UUID"; the current endpoint response preserves array order but correlates by position for the old client. Design correlates **by idempotencyKey** (doc 10).
