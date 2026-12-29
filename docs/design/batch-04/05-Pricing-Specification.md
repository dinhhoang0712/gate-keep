# BATCH-04 — Pricing Specification (PD-16 / BRule-016)

Integer units only (`price_cents`, 1/100 VND), `long`, checked arithmetic (`Math.multiplyExact/addExact`): an overflow is an `ArithmeticException`, never a wrong price.

1. `discountPerUnit = min(coupon.discountFor(unitPrice), unitPrice)`; FIXED = value, PERCENT = `floor(unitPrice × pct / 100)` computed as `(p/100)×v + ((p%100)×v)/100` (exact, no overflow of `p×v`).
2. `net = (unitPrice − discountPerUnit) × units`; `N = bundleSize × units` physical tickets.
3. `base = net / N`, `r = net % N`; ticket `i` (ordinal order) gets `base + (i < r ? 1 : 0)` → exact sum preservation.

Canonical example (TC-MON-06): unit 10001, bundle 2, 2 units → total 20002 over 4 tickets = `[5001, 5001, 5000, 5000]`; the former per-bundle result `[5001, 5000, 5001, 5000]` is rejected. Historical ticket prices are never rewritten.

`MAX_PRICE_CENTS = (2^53 − 1) / 10` in `TicketTypeApplicationService` is the Web-safe-integer guard for the *internal display scale*, not a currency conversion; it is unchanged by BATCH-04 and no new blanket price limit was added.
