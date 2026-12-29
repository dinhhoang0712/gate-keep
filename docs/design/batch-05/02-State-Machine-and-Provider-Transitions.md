# BATCH-05 — Payment state model and provider transition matrix (design)

Implements D-01, D-02. **No new payment status.** Four separate dimensions:

| Dimension | Where | Values |
|---|---|---|
| Payment status (money truth) | `payment_requests.status` | PENDING, COMPLETED, FAILED, REFUND_REQUIRED, REFUNDED (unchanged, validated by CHECK in V17) |
| Reconciliation state | `payment_requests.reconciliation_state` (+ schedule columns) | NOT_REQUIRED, SCHEDULED, CLAIMED, UNRESOLVED, RESOLVED |
| Refund-processing state | `payment_requests.refund_state` (+ existing refund columns) | NONE, CLAIMED, SUBMITTING, UNCONFIRMED, REJECTED, CONFIRMED |
| Financial-case state | `payment_financial_cases.state` | OPEN, ACKNOWLEDGED, ACTION_RECORDED, CLOSED |

"Provider result unknown" is **not** a payment status: it is `reconciliation_state=UNRESOLVED` while status stays PENDING (or the settled status stays as is).

## 1. Payment status transitions (implemented today and target)
Legend for locks: G = Event Admission Gate (shared, via `lockShared`), L1 event row, L2 reservation anchor, L5 payment row, L3 ticket type, L4 coupon, L6 per-ticket advisory lock. Provider HTTP calls happen **outside** every lock/transaction.

| # | Transition | Initiator | Preconditions | Provider evidence | Locks / transaction | Inventory | Tickets | Outbox | Idempotency | Error behavior |
|---|---|---|---|---|---|---|---|---|---|---|
| T01 | (none) -> PENDING | Buyer (VNPAY) | owner; reservation RESERVED, unexpired, event not cancelled; verified e-mail (new only); method available; amount within provider limits | none (URL built locally, no call) | one tx: G+L1(shared) -> L2 -> insert L5 | hold now protected (D-15') | RESERVED, no QR | none | UNIQUE(reservation_id) + replay returns the same row/URL | 404 not owner; 409 unpayable/ineligible; 403 unverified |
| T02 | (none) -> COMPLETED | Buyer (MOCK) | as T01, MOCK enabled | none (simulated) | same as T01 | protected | issued asynchronously | payment-completed | same | as T01 |
| T03 | (none) -> FAILED | Buyer (MOCK decline) | as T02 | none | same | released by cancel path | CANCELLED | payment-failed | same | as T01 |
| T04 | (none) -> COMPLETED | System (FREE) | authoritative total = 0 | none | same | protected | issued | payment-completed | UNIQUE + replay | client cannot choose FREE |
| T05 | PENDING -> COMPLETED | IPN / sync / scheduler | verified success; amount, merchant, txnRef match; reservation still held (RESERVED tickets, event not cancelled) | signed IPN 00/00, or signed querydr status 00 | tx: L2 -> conditional UPDATE `WHERE status='PENDING'` (L5) + provider event + outbox | stays protected | confirmed later by Confirm | one payment-completed (only if UPDATE won) | conditional UPDATE is the arbiter | persistence/outbox failure -> exception -> non-2xx / no success reported |
| T06 | PENDING -> REFUND_REQUIRED | IPN / sync / scheduler | verified capture but reservation no longer held or event cancelled | as T05 | as T05 (no completion outbox) | releasable (D-15') | not issued | none | conditional UPDATE | same |
| T07 | PENDING -> FAILED | IPN / sync / scheduler | **definitive failure evidence only** (allowlist, OI-01) | signed IPN failure code set, or signed querydr status 02 | tx: L2 -> conditional UPDATE | released via cancel path (protection re-checked under locks) | CANCELLED | one payment-failed | same | **never** from expiry, timeout, NOT_FOUND, PENDING, missing callback, bad signature |
| T08 | FAILED -> REFUND_REQUIRED | IPN / sync / scheduler | later verified capture | as T05 | tx: L2 -> `saveIfFailed` + case | already released; never reopened | not issued | none | conditional UPDATE + one open case | same |
| T09 | COMPLETED -> REFUND_REQUIRED | Confirm (RB-1) | event CANCELLED before any ticket ISSUED, payment captured (not FREE) | none (internal) | tx: G+L1(shared) -> L2 -> `markRefundRequiredIfCaptured` | releasable | not issued | none | UPDATE WHERE status='COMPLETED' | n/a |
| T10 | COMPLETED -> COMPLETED + case | Event-cancel hook (D-10) | event cancelled **after** tickets ISSUED | none | event lifecycle tx already holds G(excl)+L1; case insert in the same or a follow-up tx | n/a | stay ISSUED (BATCH-06 owns) | none | case dedup key | **not** a status change |
| T11 | COMPLETED -> REFUNDED | Refund executor | eligibility passed, claim durable, provider confirmation | refund response/lookup confirmed (00/00, type 02) | tx2: L2 -> L5 -> (L3, L4, L6 via refundReservation) | none restored (D-04) | REFUNDED + admission blocked | payment-refunded | `refund_request_id` + refund_state | never REFUNDED without confirmation |
| T12 | REFUND_REQUIRED -> REFUNDED | Refund executor | same | same | same | n/a | n/a | none (as today) | same | same |

**Illegal transitions (must be rejected by a DB trigger in V17 as defence in depth):** anything -> PENDING; REFUNDED -> anything; FAILED -> COMPLETED; COMPLETED -> FAILED; REFUND_REQUIRED -> COMPLETED/FAILED/PENDING; PENDING -> REFUNDED; FAILED -> REFUNDED. Allowed pairs: PENDING->{COMPLETED,FAILED,REFUND_REQUIRED}, FAILED->REFUND_REQUIRED, COMPLETED->{REFUND_REQUIRED,REFUNDED}, REFUND_REQUIRED->REFUNDED, plus same-state updates.

**Ambiguous outcomes in today's code (now resolved by design):** PENDING->FAILED on expiry/NOT_FOUND/PENDING (F-04); 04/07 -> FAILED (F-05); amount-mismatch success left PENDING silently (F-06).

## 2. Reconciliation state (new, per payment)
| From | To | Trigger |
|---|---|---|
| NOT_REQUIRED | SCHEDULED | VNPAY payment created PENDING (`next_query_at = created + 60 s`) |
| SCHEDULED | CLAIMED | scheduler claims row (`claimed_by`, `claim_expires_at`) |
| CLAIMED | SCHEDULED | provider answer `IN_PROGRESS` or transient error (backoff, `query_attempts+1`) |
| CLAIMED | UNRESOLVED | answer ambiguous / possible capture / anomaly; `unresolved_since` set; alert rule applies |
| CLAIMED | RESOLVED | authoritative outcome applied (T05..T08) |
| CLAIMED | SCHEDULED | claim expired (crash recovery) |
| UNRESOLVED | CLAIMED | next due recheck |
| RESOLVED | NOT_REQUIRED | cleanup, or stays RESOLVED for audit |
A late verified callback may move a payment from RESOLVED/FAILED to REFUND_REQUIRED (T08) at any time, regardless of window (PD-17).

## 3. Refund state (new column; existing `refund_request_id`, `refund_requested_at`, `refund_rejected` are kept)
| From | To | Trigger |
|---|---|---|
| NONE | CLAIMED | eligibility passed; claim row written (`refund_request_id`, kind, reason, actor) in tx1 under L2->L5 |
| CLAIMED | SUBMITTING | `refund_submit_started_at` persisted **before** the HTTP call (small tx) |
| SUBMITTING | CONFIRMED / REJECTED / UNCONFIRMED | provider response classification (section 5) |
| UNCONFIRMED | CONFIRMED / REJECTED | lookup via querydr (never a new refund command) |
| REJECTED | CLAIMED | only by an ADMIN-authorized resubmission with evidence (new request id; old id kept in provider events) |
| CLAIMED (never started) | SUBMITTING | same request id may be sent once (crash before send) |
Rule: once `refund_submit_started_at` is set, the claim is lookup-only until provider evidence exists.

## 4. Financial-case state
OPEN -> ACKNOWLEDGED -> ACTION_RECORDED -> CLOSED (close reasons: PROVIDER_CONFIRMED, PROVIDER_RESOLVED_NO_CAPTURE, NON_FINANCIAL_MOCK, SUPERSEDED_BY_SYSTEM). Acknowledge is optional for closure by the system; ADMIN actions only add history. Real VNPay obligations close only by provider evidence (see `04`).

## 5. Provider transition matrix (conservative; frozen only after provider contract limits are accepted, see OI-01/OI-05)

Classifications: `SUCCESS_CAPTURED`, `DEFINITIVE_FAILURE`, `IN_PROGRESS`, `UNRESOLVED_AMBIGUOUS`, `POSSIBLE_CAPTURE` (HIGH alert), `ANOMALY_AMOUNT`, `CONFIG_ERROR`, `UNVERIFIED`. Only `SUCCESS_CAPTURED` and `DEFINITIVE_FAILURE` change payment status.

### 5.1 IPN (GET, signed query)
| Input | Classification | HTTP RspCode | Effect |
|---|---|---|---|
| signature invalid / hash missing | UNVERIFIED | 97 | none; counter only (attacker-controlled data is not stored) |
| vnp_TmnCode differs from configured | UNVERIFIED | 97 | none; counter |
| malformed vnp_Amount (not 1..12 digits) | UNVERIFIED | 97 | none |
| unknown txnRef | UNRESOLVED_AMBIGUOUS (no payment) | 01 | none (VNPay retries up to 10 x 5 min per docs) |
| amount differs, success codes | ANOMALY_AMOUNT | 04 | provider event stored; case AMOUNT_MISMATCH_CAPTURED; payment unchanged |
| amount differs, failure codes | ANOMALY_AMOUNT | 04 | event stored; no state change |
| ResponseCode 00 and TransactionStatus 00, amount ok | SUCCESS_CAPTURED | 00 (02 if already settled) | T05/T06/T08 |
| TransactionStatus != 00 and ResponseCode in {09,10,11,12,13,24,51,65,75,79} | DEFINITIVE_FAILURE (OI-01) | 00 (02 if already settled) | T07 only if PENDING |
| ResponseCode 07, or TransactionStatus 04 or 07 | POSSIBLE_CAPTURE | 00 after durable record | stay protected; HIGH case; query scheduled now |
| exactly one of the two codes is "00" (the official samples disagree between `&&` and `||`) | UNRESOLVED_AMBIGUOUS | 00 after durable record | query scheduled now; no failure |
| any other code (99, unknown) | UNRESOLVED_AMBIGUOUS | 00 after durable record | same |
| duplicate of an already stored identical event | — | 02 | none |
| same txnRef, **different** provider transaction number after capture | ANOMALY | 02 | event stored; case PROVIDER_EVENT_ANOMALY; first number retained |
Persistence failure at any step -> non-2xx (VNPay retries; AC-PAY-04-03).

### 5.2 querydr (payment lookup)
| Input | Classification | Effect |
|---|---|---|
| transport error, timeout, HTTP 4xx/5xx after budget, malformed body, response signature invalid | UNVERIFIED (uncertain) | stay PENDING; backoff; never failure |
| API ResponseCode 97, 02, 03 (our request invalid / merchant) | CONFIG_ERROR | alert; no payment effect |
| ResponseCode 94 (duplicate request) | IN_PROGRESS | retry with a fresh `vnp_RequestId` next tick |
| ResponseCode 99 | UNRESOLVED_AMBIGUOUS | backoff + uncertainty counted |
| ResponseCode 91 (not found), before `payExpiresAt` | IN_PROGRESS | normal (buyer may not have reached the page) |
| ResponseCode 91, after `payExpiresAt` | UNRESOLVED_AMBIGUOUS | **not** FAILED (official docs do not state what an expired/never-started order returns) |
| 00 + TransactionStatus 00 + matching amount, txnRef, TmnCode | SUCCESS_CAPTURED | T05/T06/T08 |
| 00 + status 00 + amount differs | ANOMALY_AMOUNT | case; no status change |
| 00 + status 01 (not complete) before expiry | IN_PROGRESS | schedule |
| 00 + status 01 after expiry | UNRESOLVED_AMBIGUOUS | **not** FAILED |
| 00 + status 02 (error) | DEFINITIVE_FAILURE (OI-01) | T07 |
| 00 + status 04 or 07 | POSSIBLE_CAPTURE | HIGH case, protected |
| 00 + status 05, 06, 09 on a payment query | UNRESOLVED_AMBIGUOUS | anomaly event |
| response `vnp_TransactionType` != 01 | UNRESOLVED_AMBIGUOUS | anomaly event |

### 5.3 Refund command and lookup
| Input | Classification | Effect |
|---|---|---|
| ResponseCode 00 + TransactionStatus 00, type 02, matching txnRef/amount/TmnCode | CONFIRMED | T11/T12 |
| ResponseCode 00 + status 05 or 06 (processing / sent to bank) | UNCONFIRMED | lookup later |
| ResponseCode 00 + status 09 (refund rejected) | REJECTED (definitive) | refund_state REJECTED; case REFUND_REJECTED |
| ResponseCode 95 (original failed at VNPay) | REJECTED (definitive) | REJECTED + anomaly case (payment state disagrees with provider) |
| 94 (duplicate / already submitted), 91, 98 (timeout), 99, 02 (contradictory docs), 03, 93, 04, 13, transport error, bad signature | UNCONFIRMED | **claim preserved; lookup only; never a new request id** |
Only 00+09 and 95 are definitive rejections. Everything else waits for provider evidence; prolonged UNCONFIRMED opens a REFUND_UNCONFIRMED case.

## 6. Provider events versus payment state
Every classified verified provider input becomes a sanitized `payment_provider_events` row (D-04) in the same transaction as the state change or case. State changes remain conditional UPDATEs; events and cases are additive, so a lost race leaves at most a stored duplicate event, never a second transition.
