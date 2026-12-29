# 13 - API Contract Delta (proposal; shared contracts - approval required)

| Route | Today | Proposed | Compatible? |
|---|---|---|---|
| GET `/api/ticket/{id}`, GET `/api/my/tickets` | `TicketResponse` always includes `qrPayload`, `statusReason` | `qrPayload` null unless usable; add `usable`(bool), `unusableReason`(enum), `transfersRemaining`, `transferDeadline`; neutral `statusReason` | additive + behavioural narrowing (clients already hide QR by status) |
| POST `/api/ticket/{id}/transfer` | 200 `{oldTicketId,newTicketId,newOwnerEmail}`; 404/409 | unchanged; 409 body keeps text but add stable `code` (e.g. TRANSFER_CLOSED, TRANSFER_LIMIT, EVENT_CANCELLED, REFUND_IN_PROGRESS, ALREADY_USED) | additive |
| PATCH `/api/ticket/{id}/status` | status VOID or REFUNDED + reason | REFUNDED only when payment REFUNDED (else 409) or removed (DEC-B06-04); reason mandatory 1..500 | **narrowing** |
| POST `/api/ticket/{id}/resend` | 202 | add 409 when refund claim/event cancelled | narrowing |
| Admin routes | - | none new unless approved | - |

Event names `ticket-issued`, `ticket-voided`, `ticket-resend-requested` unchanged. No DB-visible contract change other than V18.

## Implemented delta (BATCH-06, recorded after implementation)

- `TicketResponse` additive fields: `canDisplayQr, canTransfer, canResend, canVoid, unavailableReasonCode, transferDeadline, remainingTransfers, financialProtection, nonFinancial, rootTicketId, transferredFrom` (names differ from the original proposal `usable/unusableReason/transfersRemaining`; the implemented names are authoritative). `qrPayload` is null unless `canDisplayQr`; `statusReason` is neutral for TRANSFERRED/VOID/REFUNDED and for non-owner views.
- `ErrorResponse` gained nullable `code`; set for ticket transfer/void/resend conflicts and `ILLEGAL_STATUS_TRANSITION`.
- `PATCH /api/ticket/{id}/status`: `REFUNDED` rejected deterministically (`409 MANUAL_REFUNDED_NOT_ALLOWED`, DEC-B06-04); `reason` `@NotBlank @Size(max=500)`; used/uncertain/refund-claimed tickets rejected (DEC-B06-06).
- Transfer: strict deadline, cancelled-event block, D-15 usage-uncertainty block, neutral `statusReason`, coupon id no longer copied to the successor.
- Voluntary refund of an order containing a TRANSFERRED ticket: `409` from the payment refund endpoint (DEC-B06-05).
- DB: V18 (lineage integrity). No new routes, no event-name changes.
