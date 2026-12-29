# 10 - QR and Admission Boundaries

- **Format**: `kid.base64url(json).base64url(RS256 signature)`; claims = ticketId, eventId, ticketTypeId, validFrom, validUntil, issuedAt, optional maxEntries. No name/email -> no PII in payload.
- **Uniqueness/entropy**: ticketId is a random UUID (122 random bits); the credential is bound to it by signature, so it cannot be guessed or forged without the private key.
- **Reuse after transfer/void/refund**: old QR remains a *valid signature* forever; rejection is by state. `tryAccept` takes the per-ticket advisory lock, then rejects if `voided_tickets` has the id **or** `tickets.status IN (REFUNDED, VOID, TRANSFERRED)` **or** payment REFUNDED. Hence admin VOID is effective at commit even though the cache arrives via Kafka.
- **Cancelled tickets** never get a QR (RESERVED->CANCELLED).
- **Payment/refund**: an active claim writes the `refund pending` hold -> rejected.
- **Idempotent generation**: signing occurs only when RESERVED->ISSUED; redelivery is a no-op.
- **Recoverability**: signer failure aborts the transaction; sweep retries.
- **Exposure**: buyer detail/list and ADMIN detail return the credential; organizer/admin event lists strip it (`withoutQr`). The credential also lives in `tickets.qr_payload` (terminal rows too), in outbox `ticket-issued`/`ticket-resend-requested` payloads and email deliveries (OI-B06-07). Never copied into these artifacts.
- **Cancelled event**: gate check not found (F6-08, BATCH-07).

Minimum safety boundary for BATCH-06 (no protocol redesign): server-side usability projection (F6-05); manual VOID through the per-ticket lock (F6-04); gate event-status check owned by BATCH-07; offline remains D-15/BATCH-08.
