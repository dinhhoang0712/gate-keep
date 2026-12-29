# 07 - Ticket Ownership and Lineage

| Lineage element | Today | Gap |
|---|---|---|
| Current owner | `ownerEmail` (lower-case JWT subject) | recipient may not yet have an account (BA); email-based ownership |
| Original owner | not stored; derivable by walking `transferredFrom` to a PURCHASE ticket | no root id |
| Parent | `transferredFrom` (UUID, no FK) | unique-per-parent not enforced |
| Replacement | child with `transferredFrom=old` | multiple children not prevented by DB |
| Previous owner | owner of parent row | only via walk; `statusReason` carries *recipient* email |
| Transfer count | `transferCount` on each ticket = parent+1 | no CHECK; at most 2 by app (`ticketing.transfer.max-per-ticket`, default 2) |
| Transfer timestamp | child `issuedAt`/`createdAt` | |
| Payment provenance | `reservationId` copied to child; `priceCents` copied | revenue counts `source=PURCHASE` only |
| QR | new id+QR per child; old QR dies via `voidIfUnused` | parent's `qr_payload` remains stored |

## Possible violations (static) and prevention
| Risk | Prevented by | Strength |
|---|---|---|
| Two usable tickets in a lineage | L2 + ticket FOR UPDATE + status check | app only (F6-06) |
| Count reset | child built from parent+1 | app only |
| QR reuse | new id, new signature | strong |
| Unauthorized ownership change | no endpoint edits owner; transfer is owner-only | strong |
| Cycle | UUIDv4 ids, parent must exist and be ISSUED | practically impossible, unenforced |
| History loss | rows never deleted by B06 paths | OK |

Proposed constraints: V18 (14-Migration-Proposal). A separate `ticket_transfers` history table is **not** proposed unless audit requirements demand it (DEC-B06-07 option C).
