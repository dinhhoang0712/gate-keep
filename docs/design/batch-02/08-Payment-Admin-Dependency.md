# WP-08 — Payment ADMIN Lookup Dependency (split)

**Finding:** GAP-PAY-001  
**Requirement:** FR-PAY-09  
**Acceptance criteria:** AC-PAY-09-01..03  
**Priority:** P2

## Existing evidence and root cause

`GetAdminPaymentApplicationService` performs read-only repository lookups by
payment ID or reservation ID and does not call a provider or save payment
state. `PaymentRequestResponse` exposes identifiers, amount/status/provider,
timestamps, transaction reference/payment URL, and failure reason. The
inspected PaymentRequest model and reviewed BATCH-02 source contain no
unresolved alert, reconciliation risk, disposition, or evidence-history model.

Evidence:

- `backend/ticketing-platform/src/main/java/com/ticketing/payment/application/service/GetAdminPaymentApplicationService.java`
- `backend/ticketing-platform/src/main/java/com/ticketing/payment/web/AdminPaymentController.java`
- `backend/ticketing-platform/src/main/java/com/ticketing/payment/web/dto/PaymentRequestResponse.java`
- `backend/ticketing-platform/src/main/java/com/ticketing/payment/domain/model/PaymentRequest.java`
- `docs/api/ticketing-platform.md`
- BATCH-05 reconciliation and operational-alert design is an external
  sequencing dependency.

## Read projection design

Keep the two existing lookup paths and the ADMIN-only gate. Extend the response
through an explicit read projection assembled from:

1. The existing payment record.
2. Any unresolved operational alert/risk record that already exists for the
   payment/reservation.
3. Recorded ADMIN disposition and evidence references that already exist.

Return only persisted facts and timestamps. Do not infer an alert from payment
status, fabricate a disposition, call VNPay, or write a settlement result.
Resolution actions remain separately authorized, use their existing
application workflows, and persist actor/reason/evidence under PAY-07/PAY-10.

While no source record exists, the API should represent absence explicitly
(`alerts: []`, `dispositions: []`) only after the source contract confirms
there are no records; the UI must label this as “no recorded alert/disposition”
and must not claim that history functionality is complete. Do not add empty
placeholder fields solely to satisfy the response shape.

## Dependency-resolution plan

Before implementation:

1. BATCH-05 owner defines the durable source of unresolved payment alert/risk
   records, lifecycle states, unique payment/reservation association, and
   acknowledgment/resolution time semantics.
2. BATCH-05/PAY owner identifies the existing disposition/evidence source or
   approves a new domain-owned persistence model. Record actor, action, reason,
   evidence reference, timestamps, and immutable history semantics.
3. Payment module owner documents repository query shape and retention.
4. Identity/WP-01 current-authority enforcement is enabled for both lookups.
5. The read projection joins/queries those sources without crossing module
   ownership or introducing provider interactions.
6. Acceptance evidence seeds actual persisted alert/disposition fixtures,
   proves both lookup IDs return the same associated history, and proves all
   records/payment state are unchanged and provider mocks receive zero calls.

If BATCH-05 does not produce durable source data, FR-PAY-09 history acceptance
cannot be fully demonstrated. Keep GAP-PAY-001 open with the dependency and do
not mark the endpoint complete.

## Alternatives

- Put alerts/dispositions directly on `PaymentRequest`: rejected because these
  are histories with different lifecycle/retention and can grow independently.
- Query a provider during lookup: rejected by AC-PAY-09-03 and read-only
  semantics.
- Derive fake “alerts” from `REFUND_REQUIRED` or failure text: rejected because
  state is not an operational alert record and would invent evidence.
- Use a Payment-owned read projection over durable reconciliation/disposition
  sources: selected after BATCH-05 source contract exists.

## API, security, and failure behavior

No lookup path may mutate settlement/refund state. Current ADMIN authority is
required on each request; stale JWT returns 403. Missing identifiers preserve
400/404 semantics. If the alert source is unavailable, fail the lookup as a
service error rather than returning a deceptively empty history. Do not reveal
payment details to USER/ORGANIZER. Provider mutation endpoints retain separate
authorization and audit requirements.

## Migration, tests, and DoD

No migration can be responsibly prescribed until BATCH-05 identifies the
authoritative alert/disposition schema. Prefer additive migration(s) owned by
the appropriate Payment/reconciliation module; never retrofit V1. If a new
table is approved, index by payment ID and reservation ID plus created time;
use foreign keys only within an agreed ownership boundary.

Tests: existing admin lookup tests cover non-owner ADMIN read, anonymous/
non-admin denial, malformed/missing IDs, and no provider dependency
partially. Add projection integration tests with actual alert/disposition
records, no provider interaction, no writes, both identifiers, unavailable
source failure, and stale ADMIN rejection. Browser/native UI tests cover empty,
unresolved, and recorded history without exposing resolution controls to
unauthorized roles.

DoD: BATCH-05 durable source contract resolved; projection returns actual
history consistently; lookup remains read-only/provider-independent; current
ADMIN is checked; response and UI distinguish “no record” from “not implemented”;
no fabricated operational data.


## Approved split

### WP-08A — BATCH-02
Current ADMIN authority on each request; stale JWT rejected; existing payment/reservation lookup only; read-only; no provider invocation. Preserve current route and response compatibility and verify actual ownership/security behavior. Planned AC: AC-PAY-09-02, AC-PAY-09-03 and lookup/no-provider portions of AC-PAY-09-01.

### WP-08B — deferred to BATCH-05
Durable payment alert/risk history and ADMIN disposition/evidence history projection. Affected acceptance: history portions of AC-PAY-09-01; FR-PAY-09 is not fully verified while this dependency remains open. BATCH-05 owns source contracts and data lifecycle. Required source: authoritative durable records, lifecycle/status and timestamps, payment/reservation association, actor/action/reason/evidence references, module owner, retention and query contract. Verification must seed actual records, prove both lookup paths return identical associated history, zero provider calls, zero writes, and distinguish verified absence from unavailable/incomplete source. Closure requires every source-contract and verification item above plus passing current-authority checks. Fabricated alerts or dispositions are prohibited.
