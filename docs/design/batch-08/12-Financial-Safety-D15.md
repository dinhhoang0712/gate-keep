# 12 - Financial Safety and D-15 Analysis

BATCH-05/06/07 protections that BATCH-08 must keep: voluntary refund, ticket transfer and manual VOID each take the per-ticket advisory lock (L6) and call `TicketUsagePort.usageEstablishable` (`PaymentRefundApplicationService.java:164`, `TransferTicketApplicationService.java:109`, `VoidTicketApplicationService.java:70`); refund claim holds the ticket (`voided_tickets`, `REFUND_HOLD_REASON`); scan denies held/refunded tickets (`CheckinRecordRepositoryAdapter.java:110-116`). **BATCH-08 must not weaken any of them.** No external payment integration is touched.

## D-15 as implemented (SOURCE, HEAD-identical file)
`usageEstablishable(ticketIds)` returns **false** if for any ticket the type's `valid_from <= now()` and the event has **any** `checkin_devices` row with that `event_id` (ACTIVE or REVOKED; designated or not) (`TicketUsageAdapter.java:62-77`). The only effect of time/revocation/silence is a warning log. Safe, but the rule has **no exit**: once any device was ever registered for an event, voluntary refund/transfer/void is blocked for tickets of that event from window opening, forever.

## When historical offline authorization creates unresolved admission uncertainty
Let `T(E)` be the event's tickets whose window has opened. Admission uncertainty exists for `E` when at least one **authority** could have admitted a ticket offline without the server knowing:
1. a designation of `E` in ACTIVE or TERMINATING (certificate may be live or the queue unsynced);
2. a designation CLOSED neither by `CLOSED_SYNCED` nor `CLOSED_CESSATION` - impossible by construction, listed for completeness;
3. a **legacy** event-scoped device (pre-B08, no designation row): the HEAD client let it admit offline with no authority check;
4. a device whose designation was issued and later **revoked** - until closure evidence.
The uncertainty window starts at the **first certificate issuance** (legacy: device creation) and ends only at closure evidence for every authority of the event.

## What is NOT evidence (must be asserted by tests)
| Claim | Why it proves nothing |
|---|---|
| Device REVOKED | A disconnected scanner never learns it; scans may predate revocation; revoked submissions are rejected, so the server may *never* receive them |
| Certificate `exp` / window end / event end | Time passing does not upload anything |
| No ACCEPTED row for the ticket | Absence of data from a partitioned device |
| `lastSeenAt` old / device silent | Silence != empty queue (the current code only logs this) |
| Device logout / browser disconnect | Queue persists by design (DR-08) |
| An HTTP 200 on sync with items unprocessed | Only per-item authoritative results count |

## Closure evidence (design)
| Kind | Content | Strength |
|---|---|---|
| E1 closing sync | `closing=true` batch accepted: contiguous `seq` 1..N committed for this designation, chain head matches, client declares queue empty | proves *the platform received everything the device claims it has*; trusts honesty of the device about completeness |
| E2 controlled cessation | ADMIN record: designation/device id, reason, evidence reference (e.g. device surrendered/wiped, handover log), timestamp, acknowledgement of residual risk, second approver optional (D-B08-16) | procedural; the "controlled documented procedure" of PD-04 |
Neither is available for a *revoked* device through the sync path (its items are rejected), so revoked authorities close by E2 only (or by the evidence-only intake option, doc 04/D-B08-17).

## Proposed refined guard (needs D-B08-02; **keep current D-15 until approved**)
```
offlineUncertain(ticket) =
   window opened(ticket)
   AND EXISTS authority a of ticket.event WHERE a.state IN (ACTIVE, TERMINATING)
        OR a is LEGACY_UNRESOLVED
usageEstablishable(tickets) = NOT any offlineUncertain
```
- After E1/E2 for every authority, `usageEstablishable` becomes true and the decision then rests on `hasAcceptedAdmission` (exact) - the existing code already blocks refund/transfer/void when an ACCEPTED row exists.
- Devices registered **after** B08 go-live that were never designated cannot hold a certificate; whether they stay in D-15 is a policy decision: they could still be abused by a modified client, but they are outside the platform's sanctioned offline mechanism and a late upload would be adjudicated as an ordinary scan. Conservative default: **they remain in D-15 until the Technical Lead says otherwise** (D-B08-02 option B).
- Global (event-less) devices stay ignored as today (D-B07-11).

## Residual financial scenarios
| # | Scenario | Outcome | Mitigation |
|---|---|---|---|
| FR-1 | Voluntary refund requested while authority unresolved | refused (`REFUND_NOT_ALLOWED`-class behaviour already in place) | unchanged |
| FR-2 | Refund race with designation/certificate issuance (guard says "no authority", then designation + snapshot commit before the refund's void commits) | snapshot may omit the soon-voided ticket; provisional admission possible; sync => `TICKET_VOIDED` | candidate serialisation in doc 13 (CR8-04); checkpoint after B07 L7 acceptance |
| FR-3 | Involuntary refund (cancellation) with unsynced provisional | allowed; later sync `TICKET_VOIDED/EVENT_CANCELLED`; buyer already refunded, attendee admitted to a cancelled event | accepted, no net financial loss to the platform beyond cancellation refunds |
| FR-4 | Refund approved, device later syncs old scan | `TICKET_VOIDED` stored as evidence | none needed |
| FR-5 | Cessation recorded, then the "ceased" device syncs | items evidence-only (`DEVICE_REVOKED`-like), never ACCEPTED | residual risk acknowledged in the cessation record |

## Dataset/protection note
The protected unresolved VNPay payment (BATCH-06 retained facts, `docs/design/batch-07/00`) must stay untouched; BATCH-08 tests use isolated fixtures (doc 18) and never refund it.
