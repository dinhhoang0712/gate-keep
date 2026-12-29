# 11 - Conflict Resolution (server authority, commit order)

Principle (BRule-012, PD-05): the **server's commit order and clock decide**; physical order at the gate is evidence, not authority. A conflict never converts into a silently contradictory ACCEPTED. A conflicting item is stored with its canonical outcome and shown to the operator as a conflict (PD-05 "hiển thị xung đột cho staff").

| # | Scenario | Authoritative handling (existing pipeline unless noted) | Operator-visible result | TC |
|---|---|---|---|---|
| C1 | Same ticket scanned by two devices (single entry) | `tryAccept` under L6 + unique `(ticket_id, entry_no)`: first commit ACCEPTED, second DUPLICATE (`CheckinRecordRepositoryAdapter.java:117-126`). Defensive only, not a supported operating mode (AC-CHK-06-03, 07-05) | second device: "Vé đã được ghi nhận vào cổng trước đó" | TC-CHK-07-05 |
| C2 | Offline scan vs online scan of the same ticket | same: commit order; the offline item arriving later gets DUPLICATE even if physically first | conflict notice with `firstCheckinAt` | TC-B08-S08 |
| C3 | Repeated offline synchronization | exact replay by UUID returns the stored record; no new row (FR-CHK-09) | no change | TC-CHK-07-02 |
| C4 | Same `idempotencyKey`, different payload (or other device) | 409 / per-item `CHECKIN_REQUEST_CONFLICT`, no old data disclosed | "Yêu cầu xung đột" - item `PROTOCOL_CONFLICT`, never auto-retried, kept | TC-B08-S09 |
| C5 | Ticket transferred after the offline scan | While the ticket window is open D-15 blocks transfer if any unresolved authority exists (`TransferTicketApplicationService.java:109`). Before the window opens, an old QR may be in a stale snapshot; at sync the old ticket is TRANSFERRED => `TICKET_VOIDED`; the new ticket (new id) remains separately admissible => two bodies may have entered (**residual risk R-03**, bounded by snapshot refresh before gate open and by D-B08-15) | "Vé không còn hiệu lực" + incident flag | TC-B08-S12 |
| C6 | Ticket VOID after the offline scan | manual void blocked by D-15 once window open (`VoidTicketApplicationService.java:70`); stale-snapshot case as C5 => `TICKET_VOIDED` at sync | same | TC-B08-S13 |
| C7 | Refund claim during offline authorization | **voluntary** refund refused while uncertain (D-15). Involuntary (event cancellation, provider) refunds proceed; their hold `voidIfUnused` only voids if no ACCEPTED row is visible, so a later sync of a provisional scan yields `TICKET_VOIDED` (admitted body, refunded buyer: accepted business risk of involuntary refunds, documented, no financial exposure beyond what the refund already is) | conflict notice | TC-B08-S14 |
| C8 | Event cancelled before sync | `EVENT_CANCELLED` (WIP) for every pending item; stored; no ACCEPTED | "Sự kiện đã bị hủy; các lượt vào tạm thời không còn giá trị" | TC-B08-S15 |
| C9 | Device revoked before sync | all items `DEVICE_REVOKED` audit rows; no ACCEPTED (FR-CHK-03); queue kept locally; closure only via cessation (doc 04) | "Thiết bị đã bị thu hồi - liên hệ ban tổ chức" | TC-B08-S16 |
| C10 | Sync at/after `validUntil` | `EXPIRED_WINDOW`; `clientCheckinAt` and prior acknowledged results unchanged (AC-CHK-07-04) | conflict notice | TC-CHK-07-04 |
| C11 | Client clock manipulation | Server never uses `clientCheckinAt` for authority; local clock guard (doc 06) reduces *provisional* misuse; server re-evaluates at its own time. Back-dated `clientCheckinAt` can only affect timeline `min(client, server)` | none | TC-B08-S17 |
| C12 | Provisional admitted but server says ticket already fully used | DUPLICATE with `firstCheckinAt` | conflict notice | TC-CHK-07-03 |
| C13 | Item from a device not designated (or designation CLOSED) | processed as ordinary scan, flagged `OFFLINE_NOT_DESIGNATED` (D-B08-13) | notice | TC-B08-S18 |
| C14 | Two designations raced (two admins designate two devices) | partial unique index: exactly one commit wins, other gets 409 | 409 | TC-B08-S19 |
| C15 | Re-designate while old authority TERMINATING | 409 `OFFLINE_AUTHORITY_NOT_CLOSED`; replacement online-only | message | TC-CHK-06-06 |

## No silent contradictions
- A provisional UI decision is never rewritten to "ACCEPTED" locally; the sync result is stored beside it (`local` and `server` both kept).
- A rejected-after-admission item raises a persistent, countable conflict list (doc 16) until acknowledged by the operator (audited local disposition, not a server change).
- Server never changes `serverReceivedAt` or a prior acknowledged outcome.
