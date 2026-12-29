# 01 - Requirement Inventory (canonical, verified against BA files)

Scope per BATCH-07 handoff (D-B07-01) and verified here: **FR-CHK-06, FR-CHK-07 + AC-CHK-01-06, AC-CHK-01-07 = 14 ACs** (7 + 5 + 2). Confirmed: `06-Acceptance.md` lines 515-516 (01-06/07), 583-589 (06-01..07), 596-600 (07-01..05); `07-Backlog.md` lines 63-64 list exactly these AC ids. The "reported total 14" is correct.

| FR / AC | Canonical wording (Vietnamese BA, abridged - see `06-Acceptance.md`) | Kind |
|---|---|---|
| FR-CHK-06 | Offline provisional admission only by the single event-scoped ACTIVE device designated by Organizer/Admin while online; identity/designation/key/cache prepared before network loss; no self-designation; others online only; missing/wrong key/cache, known cancellation/revocation or no designation => no provisional; no unsafe offline handover; replacement designated only after previous authority ended safely or cessation established by controlled documented procedure; otherwise replacement online-only; every local outcome PROVISIONAL; server adjudication final; no global physical uniqueness during partition | FR |
| FR-CHK-07 | Batch keeps order and UUID; server adjudication decides; two queued scans of one single-entry ticket synced in window => one ACCEPTED + one DUPLICATE in server order; sync at/after validUntil => EXPIRED_WINDOW; queue kept until ACK; exact UUID retry safe; cross-device conflict is a defensive test only | FR |
| AC-CHK-01-06 | Event already has an ACTIVE offline-designated device; designating a second => 409; at most one ACTIVE offline authority | AC |
| AC-CHK-01-07 | Organizer/Admin online, device belongs to the authorised event, no ACTIVE offline authority: register and designate => the device is the unique designation; identity/key/cache provisioned before offline admission allowed | AC |
| AC-CHK-06-01 | Cache/device prepared, network off, valid QR => PROVISIONAL + queue persisted, shown as not server-confirmed | AC |
| AC-CHK-06-02 | Cache missing key or bad signature => no provisional, local error recorded, never fake ACCEPTED | AC |
| AC-CHK-06-03 | Defensive fixture with legacy-device conflicting queue; restart + adjudication => queue not lost, local result stays PROVISIONAL; does not permit multiple offline authorities | AC |
| AC-CHK-06-04 | Another (non-designated) device scans offline => no PROVISIONAL, requires online | AC |
| AC-CHK-06-05 | Device without prepared designation tries to self-designate then scan => self-designation fails, no PROVISIONAL | AC |
| AC-CHK-06-06 | Old authority not confirmed safely ended; try to enable offline for replacement => replacement online-only, no second authority | AC |
| AC-CHK-06-07 | Designated device with wrong key/cache or known event cancellation / device revocation scans offline => no PROVISIONAL; online or manual procedure that never fabricates ACCEPTED | AC |
| AC-CHK-07-01 | Queue of 3, network back inside window => 3 outcomes in order; ACKed items not re-sent | AC |
| AC-CHK-07-02 | Response lost after commit; retry same UUID => no extra accept; prior result for same device | AC |
| AC-CHK-07-03 | Two queued scans, same single-entry ticket, synced in window, server receive order => one ACCEPTED + one DUPLICATE; UUID retry keeps result | AC |
| AC-CHK-07-04 | Local scan before validUntil, server receives at/after => EXPIRED_WINDOW; acknowledged result kept; timestamp not changed | AC |
| AC-CHK-07-05 | Defensive fixture with two conflicting old queues/devices => server adjudicates in commit order; does not define concurrent multi-offline operation | AC |

Quoted result vocabulary: **PROVISIONAL** is canonical wording for the *local* result (AC-CHK-06-01/03). Server outcomes remain the existing set (ACCEPTED, DUPLICATE, INVALID_SIGNATURE, WRONG_EVENT, EXPIRED_WINDOW, TICKET_VOIDED, DEVICE_NOT_FOUND, DEVICE_REVOKED + target EVENT_CANCELLED/EVENT_NOT_ACTIVE). **No new canonical result code is introduced by this design**; PROVISIONAL stays client-local and the server never emits it (D-B08-03).

## Shared requirements and dependencies
| Shared item | Link |
|---|---|
| FR-CHK-01 (register device, scope) | AC-CHK-01-06/07 extend it; AC-01..05 are BATCH-07 |
| FR-CHK-03 (revoke permanently; active key cannot accept after commit) | AC-CHK-06-07, doc 04 |
| FR-CHK-04/05/09 (online admission, entries, replay) | sync reuses the same `submitCheckin` pipeline |
| FR-CHK-08 (append-only audit, no raw QR/key) | local queue/audit retention rules |
| NFR-06 (10 min offline, 100 queued scans, restart, 0 lost unacknowledged) | doc 08/09, TC-NFR-06 |
| NFR-09 (QR authenticity, no private key on client) | doc 06 |
| PD-04, PD-05, PD-13, BRule-012 | doc 02 |
| FR-TKT-05/07/08, payment refund (BATCH-05/06) | **financial safety dependencies**: D-15, voluntary refund/transfer/void guards (doc 12) |
| FR-EVT-* cancellation (BATCH-03/05) | known-cancellation rule, EVENT_CANCELLED at sync |

## Out of scope here
Mobile/Expo (BA lists MOBILE in the RTM channel column; this phase designs Web only per instruction), reporting (BATCH-11), notification, external payment integration, dataset seeding.
