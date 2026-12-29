# 04 - Frontend System Audit

Paths under `frontend/src/`. Source reading only; no UI executed.

| Area | File | Observation |
|---|---|---|
| My Tickets | pages/MyTicketsPage/MyTickets.jsx (717 lines) | status badges for ISSUED/RESERVED/CANCELLED/VOID/REFUNDED/TRANSFERRED; resend/transfer buttons enabled only for `status==="ISSUED"` |
| QR | components/tickets/TicketQr.jsx | shows QR only for ISSUED + string payload; renders locally (no third-party QR service); status messages for terminal states. Masking is client-side only (F6-05) |
| Transfer | MyTickets.jsx:195-222 | requires both email and holder name (API: name optional); optimistic local `TRANSFERRED`; no display of remaining transfers, cutoff or refund-in-progress; maps 409 messages by regex on English server text (:24-27, brittle) |
| Ticket service | services/ticketService.js:73-74 | `updateTicketStatus` sends `{status}` without `reason` although the server requires a reason |
| Admin ticket mgmt | pages/EventManagementPage/managementUi.jsx | Badge labels; ticket list for organizers |
| Admin financial | pages/AdminPaymentsPage/AdminPayments.jsx, paymentUtils.js | 18 refund references; financial case UI from BATCH-05 |
| Tests | tests/*.spec.mjs | no spec for My Tickets, transfer or refund screens (grep by name) |

Gaps: F6-10 (transfer UX), F6-05 (rely on server projection), no "refund in progress" banner on tickets, no wording that separates MOCK/FREE disposition from monetary refund on the ticket screens, loading/error states for transfer are present but untested. Responsive layout and permission handling were not exercised.
