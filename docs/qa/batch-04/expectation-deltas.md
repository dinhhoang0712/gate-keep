# BATCH-04 — Expectation deltas (design baseline vs implemented/verified behaviour)

The BATCH-03 results and tag are **not rewritten**; these are the places where the BATCH-04 expectation differs from the original design catalog
(`design-baseline-recovered.md`) or from a BATCH-03 matrix, each with the approving decision.

| ID | Case | Original expectation | Final expectation | Approval / reason | Evidence |
|---|---|---|---|---|---|
| Δ1 | R01-14, canonical TC-RES-01-06 | reserve on a DRAFT event → 409 | **404** (hidden resource); 409 stays for lifecycle conflicts on a visible event (CANCELLED, ended, closed window) | D-09 | `CanonicalReservationApiIT#TC_RES_01_06…`, `ReserveTicketApplicationServiceTest#aDraftEventIsHidden…`, `Batch04ApiMatrixIT#R01_36/R01_37` |
| Δ2 | R03-09 | `REFUND_REQUIRED` + `RESERVED` tickets → hold protected | not protected: the hold is releasable, the payment row (amount, provider, ids) is preserved as a durable obligation | D-15′ (F04-26) | `Batch04ApiMatrixIT#R03_09` |
| Δ3 | R05-11 | buyer cancel of a `REFUND_REQUIRED` hold → 409 | 204 and the obligation remains on the payment row | D-15′ | `Batch04ApiMatrixIT#R05_11` |
| Δ4 | DET-08 | detail has no discount/gross fields but has `couponApplied` | no `couponApplied` field exists in the contract (and no gross/discount) | D-12 (no persisted discount field) | `Batch04ApiMatrixIT#DET_08…` |
| Δ5 | PRC-10, PRC-16 | `unit × units` overflow / gross above 2^53−1 → 400 | `ArithmeticException` (500): API inputs are bounded (price ≤ floor((2^53−1)/10), quantity ≤ 10) so only corrupt stored data can reach it | design simplification, F04-09 | `PriceCalculatorTest#overflowIsAnError…`, `PriceCalculatorQaTest#PRC_16` |
| Δ6 | R01-38 | quantity 0/11/−1/1.5/"a" → 400 | unchanged expectation, but **1.5 was accepted before** (defect SF-03, fixed) | defect fix | `Batch04ApiMatrixIT#R01_38` |
| Δ7 | R04 error text | cap message says "unpaid reservations" | the cap counts physical `RESERVED` tickets (incl. waitlist offers, holds with PENDING payment); the Web distinguishes cap-429 (no `Retry-After`) from rate-limit-429 (`Retry-After`) | F04-22 | `Batch04RateLimitIT#R04_10_anAccountCapRefusal…`, `buyer-flow#W-07` |
| Δ8 | EXPIRED fixture | V16 test used an `EXPIRED` ticket status | `EXPIRED` is not a supported status; the fixture became `CANCELLED` + expired deadline (equivalent assertion). The explicit V16 rejection test of unsupported statuses is retained | TL-approved | `MigrationV16GuardIT#anUnsupportedTicketStatusStopsTheMigration` |
| Δ9 | Guest invite | not limited by waitlist priority | refused (409) when the remainder after the waitlist share is too small (AC-GST-01-05) | F04-13 | `InviteGuestsApplicationServiceTest#tcGst0105…` |
| Δ10 | Captured funds vs released inventory | earlier design wording: "captured funds can never coexist with released inventory" | **withdrawn**: with RB-1/D-15′ they can coexist; the obligation is the `REFUND_REQUIRED` payment row (execution = BATCH-05, XB-19) | correction | `04-Transaction-and-Lock-Graph.md` |
| Δ11 | W-14 / W-15 mocked countdown | mock computed `expiresAt` from the device clock | mock computes it from the server clock so ±10 min device skew is meaningful | test-double fix (F04-27 class) | `buyer-flow#W-15` |
