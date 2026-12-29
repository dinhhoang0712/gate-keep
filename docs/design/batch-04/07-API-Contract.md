# BATCH-04 — Reservation API Contract

Routes follow the existing buyer conventions (`/api/...`, JWT subject = account; authority re-checked by `CurrentAuthorityFilter`). Both routes are registered in `SecurityConfig` (authenticated), `CurrentAuthorityFilter.protectedUserRoutes`; `RateLimitFilter` is intentionally not extended (cancel is owner-bound, idempotent and does not create holds; distributed limiting is BATCH-14).

## GET /api/reservations/{reservationId}
Owner only; a missing reservation and someone else's both return **404**; ADMIN has no bypass. Active owners with unverified e-mail keep read access.

Response: `reservationId, eventId, ticketTypeId, status, physicalTicketCount, quantity|null, totalCents, expiresAt, serverTime, paymentStatus|null, canCancel, canPay`.
`status`: `HELD`, `PAYMENT_PENDING`, `AWAITING_ISSUANCE`, `REFUND_REQUIRED_UNRELEASED`, `EXPIRED_UNRELEASED`, `CANCELLED`, `FULFILLED`.
`totalCents` = sum of persisted ticket prices. `quantity` is derived only when `tickets % bundleSize == 0`, otherwise `null`. Gross price and discount are not persisted and therefore not reported. `canCancel`/`canPay` are advisory; commands re-check state and authorization.

## POST /api/reservations/{reservationId}/cancel
| Outcome | Status |
|---|---|
| Held tickets released, or repeat of an already released (never fulfilled) reservation | 204 |
| No / invalid authentication | 401 |
| Current authority rejected | 403 |
| Missing or foreign reservation (ownership checked before any idempotent success) | 404 |
| Protected by a PENDING/COMPLETED payment, or already fulfilled | 409 |
| Lock wait exceeded (`lock_timeout`, D-11) | 503 + `Retry-After` |
| Current-authority service unavailable | 503 (existing filter behaviour) |

Internally `CancelReservationUseCase` returns `CancelOutcome {CANCELLED, NOTHING_TO_RELEASE, PROTECTED}` — no silent no-op.

## Reserve precedence (POST /api/ticket-types/{id}/reservations)
401 → 403 (authority / verified e-mail) → 404 (ticket type or event not found) → 409 lifecycle / sale window → 429 account cap → 409 quota → 409 waitlist priority → 400 coupon. A rejected request rolls back completely (no ticket, counter, coupon or outbox change).

## Quote (GET /api/ticket-types/{id}/quote)
Public, but a ticket type whose event is not PUBLISHED or has ended answers **404** (no price/coupon disclosure for drafts, cancelled or finished events).
