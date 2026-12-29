# BATCH-05 — Durable reconciliation, financial cases, refund safety and issued-ticket obligations (design)

Implements D-01, D-03, D-05, D-06, D-07, D-10. Design only.

## 1. Durable reconciliation (D-07)
### 1.1 Persisted fields on `payment_requests` (V17)
`reconciliation_state`, `next_query_at`, `query_attempts`, `last_query_at`, `last_query_outcome` (classification), `unresolved_since`, `claimed_by`, `claim_expires_at`, `anchor_expires_at` (copy of `pay_expires_at`, immutable for scheduling).

### 1.2 Schedule (canonical timing; anchors are design proposals)
Let `T0 = created_at` and `E = pay_expires_at` (the hosted-page deadline, never later than the reservation hold).
| Phase | Rule |
|---|---|
| First recovery | `T0 + 60 s` (AC-PAY-06-01 uses 91 s; 60 s starts earlier and is a superset) |
| Until `E` | every 60 s with 0-20 % jitter; provider answer 91 or status 01 is `IN_PROGRESS` (normal) |
| `E` .. `E + 30 min` | exponential backoff 60 s -> 300 s cap, jitter; ambiguous answers count as uncertainty |
| `E + 30 min` .. `E + 24 h` | about every 60 min (AC-PAY-06-05), jitter +-10 %, bounded 1 query per payment per slot |
| after `E + 24 h` | stays in the ADMIN follow-up queue (AC-PAY-06-06); automatic polling every 6 h while unresolved (OI-04, canonical is silent) |
| any time | a verified late callback is always processed (PD-17, AC-PAY-10-04) |
Alert rule (OI-02): `unresolved_since` is set at the first moment the payment is *uncertain* (a verified-ambiguous, possible-capture or amount-anomaly answer, or `E` passed with no definitive evidence). A durable case `UNRESOLVED_COLLECTION` opens when `now - unresolved_since >= 5 min`. Normal in-progress payments inside their pay window do not raise alerts. Possible-capture (04/07) opens a HIGH case immediately.

### 1.3 Claiming, bounded scanning, isolation, starvation
```
claim:  UPDATE payment_requests SET claimed_by=:me, claim_expires_at=now()+interval '2 min',
              reconciliation_state='CLAIMED'
        WHERE id IN (SELECT id FROM payment_requests
                     WHERE provider='VNPAY' AND status IN ('PENDING','FAILED','REFUND_REQUIRED','COMPLETED')
                       AND reconciliation_state IN ('SCHEDULED','UNRESOLVED')
                       AND next_query_at <= now()
                       AND (claim_expires_at IS NULL OR claim_expires_at < now())
                     ORDER BY next_query_at, id
                     FOR UPDATE SKIP LOCKED LIMIT :quota)
        RETURNING ...
```
- **Concurrent instances:** `SKIP LOCKED` makes claims disjoint; provider-call deduplication no longer depends on the JVM `synchronized` of today (F-11). `claimed_by` is `hostname:pid:uuid`.
- **Crash recovery:** a claim whose `claim_expires_at` passed is eligible again; applying a result requires the claim token and the expected payment state.
- **Bounded scan:** per cycle quota per class (pending, late/unresolved, refund lookups, case maintenance); classes are served round-robin with oldest-due first, so a large backlog in one class cannot starve another (SUP-RC-05).
- **Per-item isolation:** each item has its own provider call and its own apply transaction; an exception only reschedules that item with backoff.
- **No business lock during the provider call**; apply re-reads current payment state under L2 -> L5 and discards a result for a payment already settled by IPN/sync (SUP-RC-07).
- **Restart:** all state is in the database; nothing in memory is authoritative.

## 2. Financial cases and dispositions (D-03, revised)
### 2.1 Case types and deduplication
| `case_type` | Opened when | `dedup_key` | Severity |
|---|---|---|---|
| UNRESOLVED_COLLECTION | uncertainty >= 5 min (section 1.2) | `'-'` | MEDIUM |
| POSSIBLE_CAPTURE_AMBIGUOUS | codes 04/07 | provider status code | HIGH |
| AMOUNT_MISMATCH_CAPTURED | verified success with different amount | `observed_amount:provider_txn_no` | HIGH |
| REFUND_REQUIRED_OBLIGATION | T06 / T08 / T09 | provider_txn_no or `'-'` | HIGH |
| CAPTURE_ON_CANCELLED_EVENT_ISSUED | event cancelled after issuance, payment captured | event_id | HIGH |
| REFUND_REJECTED | definitive refund rejection | `refund_request_id` | HIGH |
| REFUND_UNCONFIRMED | claim UNCONFIRMED beyond threshold (default 30 min) | `refund_request_id` | HIGH |
| PROVIDER_EVENT_ANOMALY | different provider txn no / unexpected type | fingerprint | MEDIUM |
**Rule:** one *open* case per `(payment_request_id, case_type, dedup_key)` (partial unique index where `state <> 'CLOSED'`). Repeating the same obligation never creates a second case; distinct anomalies (different amount, different refund request, different case type) are kept separate. Closed cases remain as history, so a recurrence after closure is a new case.

### 2.2 Case fields
`case_id`, `payment_request_id`, `reservation_id`, `case_type`, `dedup_key`, `severity`, `state`, `opened_at`, `opened_by` (`SYSTEM`), `ack_due_at = opened_at + 24 h`, `action_due_at = opened_at + 48 h`, `acknowledged_at/by`, `closed_at`, `close_reason`, `summary` (sanitized), `provider_environment`.

### 2.3 Dispositions (append-only)
`payment_dispositions(disposition_id, case_id, action, actor, actor_role, occurred_at, reason, evidence_type, evidence_reference, previous_state, new_state)`. UPDATE/DELETE are rejected by trigger. Actions: ACKNOWLEDGE, RECORD_ACTION, REQUEST_REFUND, RECHECK_PROVIDER, AUTHORIZE_REFUND_RESUBMISSION, NON_FINANCIAL_CLOSE (MOCK/FREE only), CLOSE_NOTE (never closes a real obligation).
- The actor and time come from the authenticated principal and the server clock, never from the request body.
- A disposition is **an administrative record, not provider confirmation of a refund**. It never changes `payment_requests.status`.
- A real VNPay case can be closed only by the system with provider evidence: refund confirmed (PROVIDER_CONFIRMED) or provider evidence that nothing was captured (PROVIDER_RESOLVED_NO_CAPTURE). An ADMIN note cannot close it (409).
- SLA: acknowledge within 24 h, action within 48 h from the moment the obligation was identified; overdue is a queue filter, not a state change, and **never changes payment state** (PD-12). SLA is not proof of bank settlement.
- Open question OI-07: an external manual refund executed outside the system; proposal: record `RECORD_ACTION` with evidence and keep the case open in `PENDING_PROVIDER_VERIFICATION`-like handling by scheduling querydr; if the provider cannot prove it, the case stays open for the Technical Lead's policy decision.

### 2.4 MOCK, FREE, GUEST (D-05)
MOCK `REFUND_REQUIRED` creates a REFUND_REQUIRED_OBLIGATION case with `provider_environment=MOCK_SIMULATED`. ADMIN may close it with NON_FINANCIAL_CLOSE (reason + audit). The payment row stays `REFUND_REQUIRED`; it is never set REFUNDED, no provider identifier or amount is invented, and reports exclude it from revenue. FREE never produces an obligation (amount 0).

## 3. Refund eligibility and safe execution (D-06)
### 3.1 Scenarios
| Kind | Trigger | Eligibility (all must hold before any provider command) |
|---|---|---|
| VOLUNTARY | ADMIN request (AC-PAY-07-01) | payment COMPLETED, provider VNPAY, verified capture (`provider_txn_no` and `provider_paid_at` present), actor ADMIN with current authority, reason present, `event.startsAt - now >= 24 h`, every reservation ticket ISSUED or in a TRANSFERRED lineage whose current ticket is ISSUED, **no check-in record** on any ticket in the lineage, no active refund claim |
| EVENT_CANCELLATION | open CAPTURE_ON_CANCELLED_EVENT_ISSUED case | event CANCELLED, payment COMPLETED VNPAY with verified capture, reason, ADMIN; 24 h rule and unused rule do not apply but a scanned ticket is recorded in the case |
| CAPTURED_UNFULFILLED | payment REFUND_REQUIRED (T06/T08/T09) | provider VNPAY, verified capture; submission is ADMIN-triggered by default, automatic only if `ticketing.payment.refund.auto-submit-unfulfilled=true` (default false, OI-03/F-19) |
MOCK, FREE and GUEST are never eligible (409 for ADMIN; 403 for non-admin).

### 3.2 Durable claim before external execution
tx1 (L2 -> L5 -> L6 per ticket): validate eligibility; write `refund_request_id` (UUID), `refund_kind`, `refund_reason`, `refund_requested_by`, `refund_requested_at`, `refund_state=CLAIMED`; mark the claim visible to transfer and check-in (section 3.4). Commit. Then a small tx sets `refund_submit_started_at` and `refund_state=SUBMITTING`. Only then the provider call runs, with no lock and no open transaction. tx2 applies the outcome.

### 3.3 Ambiguity handling
- Timeout, 5xx, bad signature, codes 91/94/98/99/02/03 -> `UNCONFIRMED`: lookup-only through querydr after the existing 20 s grace, then on the reconciliation schedule. **A new refund command or a new `vnp_RequestId` is never sent automatically.**
- Crash before `SUBMITTING` is persisted: the same request id may be sent once. Crash after: lookup only.
- `REJECTED` (00+09 or 95): refund_state REJECTED, case REFUND_REJECTED, claim released for transfer/check-in; a new attempt needs `AUTHORIZE_REFUND_RESUBMISSION` by ADMIN with evidence, producing a new request id recorded in provider events.
- Success is confirmed only by a verified response/lookup with matching txnRef, amount, TmnCode and transaction type 02; only then `REFUNDED`, tickets REFUNDED (existing `refundReservation`), outbox `payment-refunded` where applicable.

### 3.4 Transfer and check-in boundaries (minimum, not the whole of BATCH-06/07)
New shared port `RefundClaimGuardPort.hasActiveRefundClaim(reservationId)` implemented by the payment module (same pattern as `ReservationPaymentGuardPort`). Active = refund_state in CLAIMED, SUBMITTING, UNCONFIRMED.
- **Transfer** (`TransferTicketApplicationService`): after it holds L2, it checks the guard and refuses (`TicketNotTransferableException`, "refund in progress"). Consistent because the claim commits under L2.
- **Check-in scan:** under the per-ticket lock (L6) it checks the claim flag and refuses with the existing `TICKET_VOIDED`-class outcome ("refund in progress"). The claim transaction takes L6 per ticket (ticket-id order) when it checks "unused", so scan and claim are serialised: either the refund is refused (ticket used) or the scan is refused (claim active).
- **Lineage:** a transfer committed before the claim is fine: refund voids the *currently valid* ticket (existing comment in `TransferTicketApplicationService`) and the old TRANSFERRED ticket stays TRANSFERRED.
- `refundReservation` keeps voiding unconditionally *after* confirmed money movement (money already returned); the usage check moves to eligibility time (F-08/F-20).
- Cross-batch: richer lineage/lifecycle rules -> BATCH-06 (`XB-B06-01`); scan outcome naming/UX -> BATCH-07 (`XB-B07-01`).

## 4. Event cancelled after ticket issuance (D-10, F-17)
- RB-1 stays exactly as is: only captured-but-**unfulfilled** payments become REFUND_REQUIRED (T09).
- For a COMPLETED payment whose tickets are already ISSUED when the event is cancelled: **no status change**. The event-cancel flow (or a post-commit hook consuming the existing event-cancelled signal) calls a payment-side `FinancialCaseService.openForCancelledEvent(eventId)` that, in bounded batches and idempotently, opens `CAPTURE_ON_CANCELLED_EVENT_ISSUED` cases for COMPLETED VNPAY/MOCK payments of that event (FREE excluded). Dedup key = event id.
- MOCK cases close by NON_FINANCIAL_CLOSE; VNPAY cases need an ADMIN-requested refund (kind EVENT_CANCELLATION) with the claim flow above. No bulk automatic refund commands (PD-03).
- Minimum cross-domain interaction before any such refund executes: the guard port (section 3.4) and the lineage rule. Everything about what happens to ISSUED tickets of a cancelled event (status, notices, check-in at the gate) remains BATCH-06/07.

## 5. Provider events (D-04)
`payment_provider_events(event_id, payment_request_id, direction [INBOUND_IPN|OUTBOUND_QUERY|OUTBOUND_REFUND|OUTBOUND_REFUND_QUERY], classification, provider_response_code, provider_transaction_status, provider_txn_no, provider_transaction_type, amount_cents, tmn_code_match boolean, signature_verified boolean, occurred_at, fingerprint)`.
- **Identity:** for IPN the identity is `(txn_ref, provider_txn_no, response_code, transaction_status, pay_date, amount)` hashed to `fingerprint` (SHA-256 hex, unique per payment). Two IPNs with the same fingerprint are duplicate deliveries (one row); different fingerprints for the same txnRef are distinct events and are both stored.
- **Not stored:** hash secret, signatures/hashes, JWTs, OTPs, card data, raw bodies/queries, IP addresses of buyers. Only listed codes, ids and amounts.
- Unverified inputs (bad signature) are not stored; they increment a counter only.
