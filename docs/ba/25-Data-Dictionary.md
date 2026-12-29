# BA-25 — Business data dictionary

**BA Baseline v2.2.0 — DECIDED_FOR_COURSE_SCOPE** · 18/12/2026. Quyết định BA được ủy quyền, không phải xác nhận của khách hàng/giảng viên. Trạng thái triển khai theo dõi ở sổ BA-29.

Logical fields describe meaning and target validation, not physical DB/table naming. Existing schema may represent reservation by related ticket rows; do not add a reservation table simply because this dictionary uses a business entity. Candidate new fields may be represented by audit/obligation records. Amount integer units 1/100 VND; no floating point. Field length limits not directly sourced are delegated BA targets (PD-18), not claims of current DTO validation.

| Entity | Field | Logical type | Constraint / rule | Sensitivity | Trace |
| --- | --- | --- | --- | --- | --- |
| User | id | UUID | required stable | Internal/public safe ID | IDN-01,09 |
| User | email | email string <=254 | unique normalized lowercase; immutable in release | PII; ownership key | IDN-01,02,09 |
| User | fullName | string 1..120 | trim, nonblank | PII | IDN-01 |
| User | password | input string 8..128 Unicode code points | no trim/case conversion/normalization; Argon2id for new/reset credentials; legacy BCrypt verified and upgraded after successful login; scheme marker explicit; plaintext never stored | secret | IDN-01,02,08 |
| User | roles | nonempty enum list | USER/ADMIN/ORGANIZER; protect last active admin | authorization | IDN-11 |
| User | status | enum | ACTIVE/LOCKED; lock/reset transitions | authorization | IDN-12 |
| User | emailVerified | boolean | false on register, true only verified token | authorization | IDN-05 |
| User | failedLoginAttempts | integer>=0 | serialized consecutive failure window; threshold five; last ACTIVE ADMIN uses throttle instead of automatic lock; reset/expiry clears window | security | IDN-02,08 |
| User | createdAt | instant UTC | server assigned | internal | IDN-09 |
| Session | accessToken / refreshToken | opaque credential | 15min/7d default; rotate refresh, revoke/reset/lock | secret; no logs | IDN-02..04 |
| Verification | token hash / purpose / expiresAt / usedAt | opaque hash/enum/instant | one-time, purpose-specific; no raw token in DB/logs | secret | IDN-05..08 |
| Event | eventId / organizerId | UUID / identity reference | owner immutable; server assigns | scope | EVT-01,05 |
| Event | name / venue / description | string | name1..160; venue<=200; description<=4000 | public after publish | EVT-01,06 |
| Event | startsAt / endsAt | instant UTC | end>start; create start future; committed date freeze | public | EVT-01,06 |
| Event | status | enum | DRAFT,PUBLISHED,CANCELLED,COMPLETED logical; no reopen | public/management | EVT-02,03 |
| Event | category | enum | MUSIC,SPORTS,SEMINAR,ARTS,COMMUNITY,OTHER default OTHER | public | EVT-08 |
| Event | salesStartAt / salesEndAt | nullable instant | both null or both present; start<end<=event end; [start,end) | public | EVT-07 |
| Event | bannerUrl | nullable HTTPS URL hoặc relative URL do server upload trả | validated; localhost http dev only; upload JPEG/PNG limits | public | EVT-09 |
| Event | cancelReason / cancelledAt | string / instant | required when canceled; reason1..500; immutable audit | management + safe buyer message | EVT-03,10 |
| TicketType | ticketTypeId,eventId | UUIDs | type belongs to event | public subject to event | TYP-01 |
| TicketType | name,priceCents,quota | string / integer | name1..120; price>=0; quota>=1; no edit after creation release | public | TYP-01 |
| TicketType | issuedCount,reservedCount,remaining | nonnegative integers | issued+reserved<=quota; remaining derived; historical consumption | public/management | RES-02 |
| TicketType | validFrom,validUntil | instant | inside event window; half-open | signed/public | TYP-01,CHK-04 |
| TicketType | maxEntries,bundleSize | integer | 1..50 default1; 1..20 default1 <=quota | signed/public | TYP-01 |
| Reservation | reservationId,ownerEmail,ticketCount | UUID/email/integer | logical aggregate; owner JWT; physical count after bundle | PII/scope | RES-01 |
| Reservation | expiresAt,totalCents,discountCents | instant/nonnegative int | TTL10min; snapshot; exclusive expiry; total=sum original price | protected | RES-01,PAY-01 |
| Ticket | ticketId,ticketTypeId,eventId,reservationId | UUID references | reservation absent for guest; transfer retains original reservation if present | scope | TKT-01,05,GST-01 |
| Ticket | ownerEmail,holderName,holderEmail | email/string/email | owner controls, holder receives; holderName1..120 | PII | RES-01,TKT-03,05 |
| Ticket | status,reason,issuedAt | enum/string/instant | RESERVED,ISSUED,CANCELLED,VOID,REFUNDED,TRANSFERRED; reason required void | protected | TKT-01..06 |
| Ticket | qrPayload,validFrom,validUntil,maxEntries | signed token/instant/int | QR only eligible issued; public verification key not private | secret bearer entitlement | TKT-03,CHK-04 |
| Ticket | source,transferCount,priceCents | enum/int/int | PURCHASE/GUEST/TRANSFER; transferCount lineage<=2; price snapshot not revenue | protected | TKT-05,GST-01 |
| Payment | paymentRequestId,reservationId | UUID | unique reservation internal payment | protected | PAY-01,02 |
| Payment | provider,txnRef,providerTxnNo | enum/string | FREE/MOCK/VNPAY; txnRef stable; provider reference verified | protected | PAY-01,04 |
| Payment | amountCents,status | nonnegative int/enum | server snapshot; PENDING/COMPLETED/FAILED/REFUND_REQUIRED/REFUNDED | financial | PAY-01..10 |
| Payment | createdAt,completedAt,providerPaidAt,refundedAt,failureReason | instant/string | server/provider observed; never invent confirmation | financial | PAY-03,07 |
| Refund obligation | payment reference,request reference,reason,requestedAt,confirmation state | logical record | full only; durable before provider; pending no second send; cancellation obligation separate | financial/audit | PAY-07,10,EVT-10 |
| Coupon | couponId,eventId,code,type,value | UUIDs/string/enum/int | unique event/code; regex3..40; percent1..100/fixed>=1 | management | CPN-01 |
| Coupon | ticketTypeId,maxRedemptions,redeemedCount,validFrom,validUntil,active | nullable UUID/int/int/instant/bool | scope event; count<=max; time half-open; toggle affects new only | management | CPN-02,03 |
| Waitlist | entryId,ticketTypeId,ownerEmail,quantity,status | UUID/email/int/enum | one live/type/owner; cap5 live; quantity1..10 | PII | WLT-01..03 |
| Waitlist | holderName,holderEmail,reservationId,createdAt,offeredAt | string/email/UUID/instant | offer actual reservation, stable FIFO by timestamp/ID; no QR | PII | WLT-03 |
| Device | deviceId,eventId,label,status | UUID/nullable UUID/string/enum | global only admin; label1..120; ACTIVE→REVOKED | management | CHK-01..03 |
| Device | apiKeyHash,lastSeenAt,createdAt,revokedAt | hash/instant | raw key returned once only; hash not API output | secret/security | CHK-01..03 |
| Checkin | idempotencyKey,deviceId,canonical request fingerprint | UUID/references/hash | same active device/payload exact replay; different conflict; invalid attempts independent | audit | CHK-09 |
| Checkin | ticketId,eventId,outcome,entryNo | nullable UUIDs/enum/nullable int | derive from verified claims; accepted unique entryNo; max N; outcome catalog | audit | CHK-04,05,08 |
| Checkin | clientCheckinAt,serverReceivedAt | instant | server authority; timeline min; immutable record | audit | CHK-07,RPT-03 |
| LocalQueue | scan UUID,device context,payload,clientTime,ackState | logical client record | durable, protect sensitive payload, no drop before ACK; remove payload after terminal according to retention | sensitive | CHK-06,07 |
| Delivery | eventId,recipient,type,attempt,status,nextRetryAt | logical record | dedup event/recipient/type; explicit retry; no secrets in logs | PII/audit | NTF-01,02 |
| Outbox | messageId,aggregateId,eventType,payload,publishedAt | logical event | durable with transition; cleanup only published, retention PD-15 | sensitive internal | TKT-08,NTF-01 |
| EventView | eventId,viewId,observedAt | UUID/instant | dedup event+viewId; anonymous allowed; no unique user claim | analytics | RPT-04 |
| Analytics | eventId,day,timezone,views,soldTickets,collectedCents,refundedCents | derived metrics | 7/30/90 local days incl today; zero-fill; money confirmed only | management | RPT-05 |

## Entity relationships (logical)
```mermaid
erDiagram
 USER ||--o{ EVENT : organizes
 USER ||--o{ RESERVATION : owns
 EVENT ||--o{ TICKET_TYPE : offers
 TICKET_TYPE ||--o{ TICKET : defines
 RESERVATION o|--|{ TICKET : groups
 RESERVATION ||--o| PAYMENT : settles
 PAYMENT ||--o| REFUND_OBLIGATION : may_have
 EVENT ||--o{ COUPON : provides
 TICKET_TYPE ||--o{ WAITLIST_ENTRY : queues
 USER ||--o{ WAITLIST_ENTRY : owns
 EVENT o|--o{ DEVICE : scopes
 DEVICE ||--o{ CHECKIN_RECORD : submits
 TICKET o|--o{ CHECKIN_RECORD : identifies
 EVENT ||--o{ EVENT_VIEW : records
```
ERD is business model (not physical joins or DB constraints across services); global devices have no event; invalid scans may have no verified ticket or device; guest/transfer may have optional reservation. Ownership by normalized account email with appropriate identity boundary.

## Reporting definitions
- `quota`: original allocated physical inventory; `issued`: historical consumed entitlement (transfer replacement not additional); `reserved`: unissued protected holds; `remaining`: quota−issued−reserved.
- `totalIssued` live check-in: current eligible ISSUED tickets, excluding cancelled event/refund-in-progress/voided/refunded/transferred. `acceptedCount` = entries, not distinct persons; `checkedIn` = distinct valid/current ticket entitlement with accepted entry for current-attendee metric. Keep separate historical audit count when revoked later. `noShow` = max(0, eligible unique tickets−eligible unique checked-in tickets).
- `collectedCents` includes only verified capture (MOCK clearly simulated); `refundedCents` includes provider-confirmed full refunds (no fake refund on VOID); `netRevenueCents=collectedCents−refundedCents`. FREE/GUEST zero; never recalculate paid price from current catalog. Analytics sold tickets counts paid original entitlements at issuance date, not transfer duplicates; collected/refunded buckets use provider-confirmed observation date, document actual provider timestamp used; if provider timestamp is verified use it, otherwise server confirmation timestamp, never client time.
- `views` = view events deduplicated by event+viewId, not unique individuals or guaranteed genuine visits; no claims of conversion without baseline.

## BA v2.1 operational concepts
- `offlineAdmissionDesignation`: logical event/device authority record established while online; at most one ACTIVE device per event. This is a business concept, not a prescribed physical schema. Preserve designation history and evidence that prior authority ended before allowing replacement offline.
- `paymentOperationalAlert`: durable unresolved-payment alert with created/acknowledged timestamps, transaction reference, current owner/team and disposition evidence. Do not expire unresolved financial records because an SLA elapsed.
- `refundObligationDisposition`: authorized ADMIN actor, timestamp, evidence/reference and selected action. It records an operational decision; it does not itself prove provider settlement or set payment REFUNDED.
- Bundle ticket allocation uses integer `totalDiscountedAmount`, `physicalTicketCount`, stable allocation order and each ticket's assigned integer amount; allocated values must sum exactly to the total.

## Retention/privacy
PD-15 governs. Preserve unresolved obligations and audit required for correct entitlement, avoid irreversible deletes during audit. Backup and restore in disposable synthetic environment; key material handled securely, no raw secrets included in docs or evidence. Retention procedures may be scheduled ops rather than new UI; production compliance outside scope.


Identity credential extension (logical): `passwordEncodingScheme` identifies `ARGON2ID` or legacy `BCRYPT`; `passwordHash` stores the complete encoded verifier (column capacity must be inspected before migration). `loginThrottleUntil` is nullable server instant for final-ACTIVE-ADMIN password throttle. These are logical data concepts, not physical column instructions; use additive migration only. An Argon2id account cannot be rolled back to a binary that understands only BCrypt; rollback must retain a compatible reader or require a supported password-reset recovery deployment.

## Thực thể kiểm toán (BA 2.2)
| Entity | Field | Logical type | Constraint / rule | Sensitivity | Trace |
| --- | --- | --- | --- | --- | --- |
| AuditEvent | eventId, occurredAt, sourceService, domain, action, outcome, reasonCode | UUID/instant/enum/string | chỉ thêm; sinh ở dịch vụ nguồn | internal | AUD-01,02 |
| AuditEvent | actorType, actorId, actorRoles, resourceType, resourceId, scopeEventId, correlationId | string/UUID | định danh ổn định, không chứa bí mật | PII/audit | AUD-01,02 |
| AuditEvent | before, after, metadata | structured | đã che; không có trong tệp xuất | sensitive | AUD-02,03 |
| IngestionFailure | failureId, kind, resolved | integer/enum/boolean | giữ để điều tra | internal | AUD-04 |
| ReconciliationItem | itemId, sourceService, kind, closedAt | integer/enum/instant | chỉ đối soát hoặc replay đóng được | internal | AUD-04,05 |
| DiscrepancyReview | reviewId, itemId, status, justification, reviewer, reviewedAt | UUID/enum/string 10..1000 | chỉ thêm | audit | AUD-04 |
