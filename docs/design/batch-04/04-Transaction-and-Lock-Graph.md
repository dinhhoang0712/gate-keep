# BATCH-04 — Transaction and Lock Graph

```
L0 Waitlist entry → A Account advisory lock → G Event Admission Gate → L1 Event row
  → L2 Reservation (anchor ticket row) → L5 Payment → L3 TicketType row → L4 Coupon row → L6 check-in advisory lock
```

Only participating resources are locked. A precedes G; G precedes L1. No universal deadlock-freedom or strict FIFO fairness is claimed — only the tested scenarios in `docs/qa/batch-04/concurrency-matrix.md`.

| Path | Locks in order |
|---|---|
| Reserve (ordinary) | scalar preview → `lock_timeout` → A(owner) → G(shared) + L1(FOR SHARE) → window check (409) → cap (429) → L3 FOR UPDATE → quota → waitlist → L4 → insert |
| Waitlist promote | L0 (entry, SKIP LOCKED) → Reserve as above (A → G → L1 → L3 → L4) |
| Waitlist leave / giveUp / settleOffers | L0 (entry FOR UPDATE) → Cancel (L2 → L3 → L4) |
| Buyer cancel | scalar ownership → Cancel (L2 → L3 → L4); no entity loaded before L2 |
| Expiry (per reservation, own transaction) | `lock_timeout` → L1 (FOR SHARE via gate) → L2 → guard (payment status) → L3 → L4 |
| Confirm | L1 SHARE → L2 → (RB-1: payment row) (BATCH-03, unchanged) |
| New payment | L1 SHARE → L2 → L5 (BATCH-03, unchanged) |

Rules enforced in code: scalar projections before locks (`findPreviewByTicketTypeId`, `isReservationOwnedBy`, `findEntryIdsByStatus`); no network call under a business lock; no lock upgrades; `lock_timeout` is transaction-local.

**Defect found and fixed during BATCH-04 testing:** an owner check that loaded `Ticket` entities before the reservation lock let concurrent cancels act on stale RESERVED copies (second release → `chk_reserved_nonneg` violation). Fixed with a scalar ownership query; regression `Batch04ReservationConcurrencyIT#duplicateAndConcurrentCancellationReleaseExactlyOnce`.


## Financial invariant (precise wording, WP04-QA01)
- A hold with a `PENDING` or `COMPLETED` payment is never released by expiry or buyer cancellation.
- A captured payment that cannot be fulfilled (event cancelled before fulfilment, RB-1) becomes `REFUND_REQUIRED`. That state does **not** protect the hold (D-15′), so the inventory **is** released while the captured money is still owed: captured funds can coexist with released inventory. The obligation is durable on the preserved `payment_requests` row (`status = REFUND_REQUIRED`, amount, provider and ids unchanged) and is executed by BATCH-05 (XB-19). The earlier phrasing "captured funds can never coexist with released inventory" is therefore **withdrawn**; it was only true for `PENDING`/`COMPLETED`.
