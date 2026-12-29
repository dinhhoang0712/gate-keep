# BA-23 — Business state transition specification

**BA Baseline v2.2.0 — DECIDED_FOR_COURSE_SCOPE** · 18/12/2026. Quyết định BA được ủy quyền, không phải xác nhận của khách hàng/giảng viên. Trạng thái triển khai theo dõi ở sổ BA-29.

## Event
```mermaid
stateDiagram-v2
 [*] --> DRAFT
 [*] --> PUBLISHED: explicit or legacy default
 DRAFT --> PUBLISHED
 DRAFT --> CANCELLED
 PUBLISHED --> CANCELLED
 PUBLISHED --> COMPLETED: endsAt reached logically
```
| From | Trigger/guard | To | Effects |
|---|---|---|---|
| none | Create valid; authorized | DRAFT or PUBLISHED | Owner set; UI default DRAFT |
| DRAFT | Publish, endsAt future | PUBLISHED | Public visibility; sale only schedule |
| DRAFT/PUBLISHED | Authorized cancel before end, reason | CANCELLED | Stop new rights; process obligations EVT-10, notify |
| PUBLISHED | endsAt reached | COMPLETED (logical closed) | No public sale/check-in; physical enum update not required if computed consistently |
| CANCELLED/COMPLETED | Publish/reopen | rejected 409 | No transition |

DRAFT past end is closed for editing/publish/sale without requiring an automatic state migration; API/UX distinguish not-published and ended. Event cancellation after end outside standard workflow; admin exception refund policy handles payment, no reopen.

## Reservation/ticket (reservation state derived from related ticket rows where needed)
```mermaid
stateDiagram-v2
 [*] --> RESERVED: hold
 RESERVED --> ISSUED: verified completion and eligible event
 RESERVED --> CANCELLED: release eligible
 [*] --> ISSUED: guest or transfer replacement
 ISSUED --> VOID
 ISSUED --> REFUNDED: confirmed financial refund
 ISSUED --> TRANSFERRED: replacement created
 VOID --> REFUNDED: confirmed full refund when applicable
```
| From | Guard | To / side effects |
|---|---|---|
| none | quota, cap, verified account, price valid | RESERVED; reserve +N; one coupon redemption |
| RESERVED | verified success + event eligible (not canceled; hold protected) | ISSUED; reserved−N, issued+N, QR |
| RESERVED | expiry/voluntary cancel/verified failure/cancellation and no protected payment | CANCELLED; release hold/coupon once |
| RESERVED | verified full refund before issuance | CANCELLED; release hold once |
| ISSUED | manager void with reason | VOID; access denied, historical quota unchanged |
| ISSUED/VOID | provider confirms full refund | REFUNDED for current live affected entitlement; preserve old history |
| ISSUED | transfer eligible | TRANSFERRED + new ISSUED ID/QR, same reservation and quota |
| TRANSFERRED | refund original reservation | old remains TRANSFERRED; current replacement becomes REFUNDED |
| Any | illegal transition | 409; no mutation |

Check-in is a separate audit record, NOT ticket status CHECKED_IN. Refund-in-progress is an additional eligibility block, not a premature REFUNDED status. Existing issued event-canceled ticket is blocked online regardless of ticket status; client must show canceled/refund handling and no usable QR.

## Payment
```mermaid
stateDiagram-v2
 [*] --> PENDING: VNPay
 [*] --> COMPLETED: FREE or mock success
 [*] --> FAILED: mock failure
 PENDING --> COMPLETED: verified collection and fulfillment eligible
 PENDING --> FAILED: verified terminal failure
 PENDING --> REFUND_REQUIRED: collection and no fulfillment
 FAILED --> REFUND_REQUIRED: verified late collection
 COMPLETED --> REFUND_REQUIRED: fulfillment cannot occur
 COMPLETED --> REFUNDED: confirmed full refund
 REFUND_REQUIRED --> REFUNDED: confirmed full refund
 PENDING --> PENDING: ambiguous timeout
```
| From | Observation | To / effects |
|---|---|---|
| PENDING | verified success, correct amount/signature, eligible hold/event | COMPLETED and durable issuance trigger |
| PENDING | verified terminal failure/no collection | FAILED and eligible release |
| PENDING | timeout or unknown | PENDING; do not release protected hold |
| FAILED or canceled/unfulfillable hold | verified money collected | REFUND_REQUIRED; no issuance, durable obligation |
| COMPLETED | eligible issued event later canceled | COMPLETED plus cancellation refund obligation; not already REFUNDED |
| COMPLETED | cannot fulfill | REFUND_REQUIRED |
| COMPLETED/REFUND_REQUIRED | ADMIN requests eligible full refund, unclear provider | retain status + pending refund record/access block |
| COMPLETED/REFUND_REQUIRED | provider confirms full amount | REFUNDED + relevant ticket invalidation/release; no duplicate refund |
| Any | exact duplicate verified notification | idempotent result, no extra logical transition |

For mock/FREE, no real external refund; simulation labels explicit. Refund confirmed update payment/ticket/eligibility atomically from a business perspective, no window accepting revoked rights after commit.

## Waitlist
```mermaid
stateDiagram-v2
 [*] --> WAITING
 WAITING --> OFFERED: first fitting real hold
 WAITING --> CANCELLED: user leaves or event cancels
 OFFERED --> CONVERTED: confirmed and issued
 OFFERED --> EXPIRED: eligible expiry
 OFFERED --> CANCELLED: decline / event cancel if unprotected
```
Pending/paid protected offer not released blindly; when paid but canceled, mark refund obligation and close entry once resolution allows. WAITING doesn't consume quota. Reentry only after prior live entry ended and eligible event.

## Device and scan
Device ACTIVE→REVOKED permanently. No reactivation with same key. Local pending queue: `LOCAL_REJECTED` or `PROVISIONAL_QUEUED` → `SYNCING` → `SERVER_ACCEPTED`/`SERVER_REJECTED`/`PROTOCOL_CONFLICT`; network failure returns to QUEUED with same UUID. Terminal local display doesn't alter immutable server record. Same active authenticated device/payload/key returns old result; wrong device or payload conflict no disclosure. Invalid/revoked device attempts have independent audit identity.

Offline admission authority is a separate event/device designation lifecycle: `UNASSIGNED` → `DESIGNATED_ACTIVE` only through an authorized online action and successful pre-provisioning; after safe end or a documented controlled cessation procedure, the prior designation becomes `ENDED`. A replacement may enter `DESIGNATED_ACTIVE` only after that prior end is established. If cessation is unknown, replacement remains online-only. At most one designation is ACTIVE per event.

## Payment operational alert and disposition
An unresolved payment may create a durable `OPEN` alert at 5 minutes → `ACKNOWLEDGED` by authorized ADMIN → `DISPOSITION_RECORDED` with actor, time and evidence. These operational states do not transition payment to FAILED or REFUNDED. Payment status changes only on verified provider facts; only provider-confirmed full refund permits REFUNDED. Unresolved records remain in the ADMIN queue after 24 hours.


## Identity login failure/throttle (BA v2.1.1)
`ACTIVE` account failure state is serialized per account. Wrong password increments the consecutive count. USER/ORGANIZER and ADMIN with another ACTIVE ADMIN transition to `LOCKED` at five failures. For the final ACTIVE ADMIN, the fifth failure preserves `ACTIVE` and starts `throttledUntil = serverNow + 15 minutes`. Repeated attempts before `throttledUntil` return 429 and compute Retry-After from the original expiry; they never extend it and issue no token. At expiry, before evaluating credentials, atomically clear the throttle and prior window, then start a fresh counter window. Authorized successful password reset clears both. Only threshold-triggered automatic lockout of an ADMIN and other ADMIN-count-reducing transitions take the shared serialization guard; security-failure events are separate from successful admin audit rows.
