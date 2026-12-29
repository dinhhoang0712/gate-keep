# Feature Coverage Matrix — backend capability vs. rebuilt frontend (2026-12-17)

Mục đích: bảo đảm bản FE dựng lại phơi bày **mọi** khả năng backend đã có. Nguồn sự thật = mã (`backend/**`); tài liệu chỉ để đối chiếu. Bảng này **chỉ đọc mã**, không chạy dịch vụ.

## 0. Cách đọc

- **Role**: `ANON` = chưa đăng nhập; `USER` = JWT hợp lệ (chủ sở hữu được kiểm trong use case, "không phải của bạn" = 404); `ORG` = ORGANIZER chỉ trên sự kiện của mình (`ManagementAccess`/`EventAccessPort`), `ADMIN` = mọi sự kiện; `ADM` = chỉ ADMIN; `DEV` = thiết bị, header `X-Device-Key`; `SVC` = dịch vụ nội bộ.
- **Nguồn quyền**: identity `identity-service/.../config/SecurityConfig.java` (`/api/user/admin/**` = ADMIN, `/api/user/**` = authenticated, register/login/refresh/verify/forgot/reset/JWKS/authority-check = permitAll); ticketing `ticketing-platform/.../shared/config/SecurityConfig.java` (dòng 104–141; mặc định `anyRequest().permitAll()` nên GET công khai là mặc định); audit `audit-service/.../security/AuditSecurityConfiguration.java` + `AdminAuthorityFilter` (chỉ `/api/admin/audit/**`, chỉ ADMIN đang active, xác minh lại với Identity mỗi request; còn lại bị từ chối). nginx: `frontend/nginx.conf` định tuyến `/api/admin/audit/` sang audit-service (:8092) và chặn `/internal/`.
- **Status FE** (grep `frontend/src/services`, `pages`, `offline`, `routes/waves`): `EXISTS` = có service + màn gọi nó; `SERVICE_ONLY` = có hàm service nhưng không màn nào dùng; `MISSING` = chưa có gì; `N/A` = cố ý không có UI (xem mục B).
- **Wave**: `pub, auth, buy, tickets, orgA, orgB, admin, checkin`. `wave-brief.md` chưa gán màn cho wave; gán dưới đây là **đề xuất theo route hiện có** (`src/routes/waves/*.jsx`): pub = PUB-*/SYS; auth = AUTH-* + CUS-06; buy = PUB-03 (khung chọn vé/giữ chỗ) + CUS-07..09; tickets = CUS-01..05; orgA = ORG-01..08 (`/manage`, `/manage/events/:id` + tab tạo/thiết lập/loại vé/coupon/khách mời/vé); orgB = ORG-09..14 (email, thiết bị, live, soát vé, báo cáo, offline info); admin = ADM-*; checkin = GATE-*.
- Mã màn **mới** (không có trong wireframe phase-03) có dấu `NEW-`; xem mục A.

---

## 1. identity-service (17 endpoint)

| # | Method + path | Quyền | Request / response (khóa chính) | Người dùng | Màn | Wave | FE |
|---|---|---|---|---|---|---|---|
| I1 | POST `/api/user/register` | ANON | `{email, password, fullName}` -> UserResponse `{id,email,fullName,roles,status,emailVerified}` | Khách | AUTH-02 | auth | EXISTS |
| I2 | POST `/api/user/login` | ANON | `{email,password}` -> `{accessToken,tokenType,expiresIn,refreshToken,refreshExpiresIn}` | Khách | AUTH-01 | auth | EXISTS |
| I3 | POST `/api/user/refresh` | ANON | `{refreshToken}` -> như login (xoay token) | Hệ thống | AUTH-07 (hết phiên) | auth | EXISTS (interceptor `userService.refresh`) |
| I4 | POST `/api/user/logout` | USER | `{refreshToken}` | USER | Menu tài khoản | auth | EXISTS |
| I5 | GET `/api/user/me` | USER | UserResponse | USER | CUS-01/06 | auth | EXISTS |
| I6 | POST `/api/user/email/verify` | ANON (token) | `{token}` | USER | AUTH-05 `/verify-email` | auth | EXISTS |
| I7 | POST `/api/user/email/verify/resend` | USER | — | USER chưa xác minh | AUTH-06 (cổng) + CUS-06 | auth | EXISTS |
| I8 | POST `/api/user/password/forgot` | ANON | `{email}` | Khách | AUTH-03 | auth | EXISTS |
| I9 | POST `/api/user/password/reset` | ANON | `{token,newPassword}` | Khách | AUTH-04 | auth | EXISTS |
| I10 | GET `/api/user/admin/users` | ADM | `page,size` (size<=100, **sắp theo email, không có q/role/status**) -> Page<AdminUserResponse `{id,email,fullName,roles,status,emailVerified,createdAt}`> | ADMIN | ADM-02 | admin | EXISTS |
| I11 | GET `/api/user/admin/users/{id}` | ADM | AdminUserResponse | ADMIN | ADM-03 | admin | EXISTS |
| I12 | PATCH `/api/user/admin/users/{id}/status` | ADM | `{status}` (UserStatus) | ADMIN | ADM-03 | admin | EXISTS |
| I13 | PATCH `/api/user/admin/users/{id}/roles` | ADM | `{roles[]}` USER/ADMIN/ORGANIZER | ADMIN | ADM-03 | admin | EXISTS |
| I14 | GET `/.well-known/jwks.json` | public | JWKS | máy | — | — | N/A |
| I15 | POST `/internal/v1/authority/check` | SVC (permitAll ở app; nginx chặn) | -> `{status,roles,emailVerified,userId}` | audit/ticketing | — | — | N/A |
| I16 | GET `/internal/audit-source/manifest` | SVC | manifest nguồn audit | audit-service | — | — | N/A |
| I17 | GET `/internal/audit-source/events/{eventId}` | SVC | bản ghi nguồn | audit-service | — | — | N/A |

## 2. ticketing-platform (74 endpoint)

### 2.1 Catalog — sự kiện, ảnh, loại vé, coupon, khách mời

| # | Method + path | Quyền | Request / response (khóa chính) | Người dùng | Màn | Wave | FE |
|---|---|---|---|---|---|---|---|
| T1 | GET `/api/event` | ANON | `q,category,page,size` -> Page<EventResponse `{eventId,name,venue,startsAt,endsAt,status,description,bannerUrl,category,salesStartAt,salesEndAt,createdAt,cancelledAt,cancelReason}`> | Mọi người | PUB-01/02 | pub | EXISTS |
| T2 | GET `/api/event/{eventId}` | ANON | EventResponse | Mọi người | PUB-03 | pub | EXISTS |
| T3 | POST `/api/event/{eventId}/views` | ANON | `{viewId?}` -> 204 (idempotent theo viewId) | Hệ thống | PUB-03 | pub | EXISTS |
| T4 | GET `/api/event/{eventId}/ticket-types` | ANON | `[TicketTypeResponse {ticketTypeId,name,priceCents,quota,issuedCount,remaining,validFrom,validUntil,maxEntries,bundleSize}]` | Mọi người | PUB-03 | buy | EXISTS |
| T5 | GET `/api/ticket-types/{id}/quote` | ANON | `quantity 1..10, coupon?` -> báo giá server (tổng, giảm) | Khách mua | PUB-03 | buy | EXISTS |
| T6 | GET `/api/event-images/{id}` | ANON | `variant=thumbnail?` -> bytes | Mọi người | PUB-*, ORG | pub | EXISTS (`imageUrl`) |
| T7 | POST `/api/event` | ORG/ADMIN | `{name,venue,startsAt,endsAt,description,bannerUrl,status,category,salesStartAt,salesEndAt}` | ORG | ORG-02 | orgA | EXISTS |
| T8 | GET `/api/manage/events` | ORG/ADMIN | `q,category,status,page,size` (mọi trạng thái; ORG = của mình) | ORG, ADMIN | ORG-01, ADM-13 | orgA / admin | EXISTS (ADM-13 chưa có route) |
| T9 | PATCH `/api/event/{eventId}` | ORG/ADMIN | `{name,venue,description,bannerUrl,startsAt,endsAt,status,category,salesStartAt,salesEndAt,clearSalesSchedule,cancelReason}` (hủy = status+cancelReason) | ORG | ORG-04 | orgA | EXISTS |
| T10 | POST `/api/manage/event-images` | ORG/ADMIN | multipart `file` (<=5MB JPG/PNG) -> `{url,thumbnailUrl}` | ORG | ORG-02/04 | orgA | EXISTS |
| T11 | POST `/api/event/{eventId}/ticket-types` | ORG/ADMIN | `{name,priceCents,quota,validFrom,validUntil,maxEntries,bundleSize}` (bundle = `bundleSize`) | ORG | ORG-05 | orgA | EXISTS |
| T12 | GET `/api/manage/events/{eventId}/coupons` | ORG/ADMIN | `[CouponResponse {couponId,eventId,code,type,value,ticketTypeId,maxRedemptions,redeemedCount,validFrom,validUntil,active}]` | ORG | ORG-06 | orgA | EXISTS |
| T13 | POST `/api/manage/events/{eventId}/coupons` | ORG/ADMIN | CreateCouponRequest (code/type/value/ticketTypeId/max/valid*) | ORG | ORG-06 | orgA | EXISTS |
| T14 | PATCH `/api/manage/events/{eventId}/coupons/{couponId}` | ORG/ADMIN | `{active}` | ORG | ORG-06 | orgA | EXISTS |
| T15 | POST `/api/manage/events/{eventId}/guests` | ORG/ADMIN | header `Idempotency-Key?`; `{ticketTypeId, guests[1..200]{name,email}}` -> 201 vé (không QR) | ORG | ORG-07 | orgA | EXISTS |
| T16 | GET `/.well-known/jwks.json` | public | JWKS ticketing | máy | — | — | N/A |

### 2.2 Catalog — đặt chỗ, vé, chờ

| # | Method + path | Quyền | Request / response | Người dùng | Màn | Wave | FE |
|---|---|---|---|---|---|---|---|
| T17 | POST `/api/ticket-types/{id}/reservations` | USER (email đã xác minh) | `{quantity,holderName,holderEmail,couponCode?}` -> 201 `{reservationId,tickets[],totalCents,discountCents}` | Khách mua | PUB-03 -> CUS-07 | buy | EXISTS |
| T18 | GET `/api/reservations/{id}` | USER (chủ) | trạng thái, hết hạn, server time, canCancel/canPay | Khách mua | CUS-07 | buy | EXISTS |
| T19 | POST `/api/reservations/{id}/cancel` | USER (chủ) | 204; 409 nếu đã có thanh toán bảo vệ | Khách mua | CUS-07 | buy | EXISTS |
| T20 | GET `/api/my/tickets` | USER | `page,size` (mới nhất trước) -> Page<TicketResponse {ticketId,status,holderName,qrPayload,maxEntries,transferCount,priceCents,canDisplayQr,canTransfer,canResend,unavailableReasonCode,transferDeadline,remainingTransfers,event?...}> | USER | CUS-02 | tickets | EXISTS |
| T21 | GET `/api/ticket/{ticketId}` | USER (chủ) / ADMIN (không thấy QR của người khác) | TicketResponse + `event` | USER | CUS-03 `/me/tickets/:id` | tickets | SERVICE_ONLY (`getTicketById`) |
| T22 | POST `/api/ticket/{id}/resend` | USER (chủ/ADMIN) | 202 | USER | CUS-02/03 | tickets | EXISTS |
| T23 | POST `/api/ticket/{id}/transfer` | USER (chủ) | `{toEmail,holderName}` -> TransferTicketResponse | USER | CUS-04 | tickets | EXISTS |
| T24 | PATCH `/api/ticket/{id}/status` | ORG/ADMIN | `{status, reason<=500}` (VOID) | ORG | ORG-08 | orgA | EXISTS |
| T25 | GET `/api/event/{eventId}/tickets` | ORG/ADMIN | `page,size` (không lọc server) -> Page<TicketResponse> không QR | ORG | ORG-08 | orgA | EXISTS |
| T26 | POST `/api/ticket-types/{id}/waitlist` | USER (email xác minh) | `{quantity 1..10,holderName,holderEmail}` -> 201 WaitlistEntry | USER | PUB-03 | buy | EXISTS |
| T27 | GET `/api/my/waitlist` | USER | `[{entryId,ticketTypeId,quantity,status,reservationId,failureReason,offeredAt,createdAt,eventName,offerExpiresAt}]` | USER | CUS-05 | tickets | EXISTS (nằm trong MyTickets, chưa có trang `/me/waitlist`) |
| T28 | DELETE `/api/waitlist/{entryId}` | USER (chủ) | — | USER | CUS-05 | tickets | EXISTS |

### 2.3 Payment

| # | Method + path | Quyền | Request / response | Người dùng | Màn | Wave | FE |
|---|---|---|---|---|---|---|---|
| T29 | GET `/api/payment/capabilities` | USER | `{methods[{code,environment,purpose}],freeOrdersSupported}` | Khách mua | CUS-07 | buy | EXISTS |
| T30 | POST `/api/payment/requests` | USER | `{reservationId,method,forceOutcome?}` -> 201 PaymentRequest `{paymentRequestId,status,amountCents,provider,txnRef,paymentUrl,failureReason,statusDetail}` | Khách mua | CUS-07/08 | buy | EXISTS |
| T31 | GET `/api/payment/requests/by-reservation/{rid}` | USER | PaymentRequest | Khách mua | CUS-09 | buy | EXISTS |
| T32 | POST `/api/payment/vnpay/sync/{txnRef}` | USER | đồng bộ trạng thái từ nhà cung cấp | Khách mua | CUS-09 | buy | EXISTS (`syncPaymentStatus`; 404 "not enabled" khi VNPay tắt) |
| T33 | GET `/api/payment/vnpay/ipn` | permitAll (HMAC) | tham số VNPay | VNPay | — | — | N/A |
| T34 | POST `/api/payment/requests/{id}/refund` | ADM | `{reason 1..500}` | ADMIN | ADM-05 | admin | EXISTS |
| T35 | GET `/api/admin/payments` | ADM | `status,provider,environment,reconciliationState,refundState,q,page,size<=100` -> Page<AdminPaymentResponse {status,statusDetail,provider,providerEnvironment,txnRef,providerTxnNo,reconciliationState,queryAttempts,refundState,refundKind,refundReason,...}> | ADMIN | ADM-04 | admin | EXISTS |
| T36 | GET `/api/admin/payments/{id}` | ADM | AdminPaymentResponse | ADMIN | ADM-05 | admin | EXISTS |
| T37 | GET `/api/admin/payments/by-reservation/{rid}` | ADM | AdminPaymentResponse | ADMIN | ADM-04 | admin | EXISTS |
| T38 | GET `/api/admin/payments/{id}/provider-events` | ADM | sự kiện nhà cung cấp (IPN/query) | ADMIN | ADM-05 tab "Sự kiện nhà cung cấp" | admin | SERVICE_ONLY |
| T39 | GET `/api/admin/payments/{id}/financial-cases` | ADM | hồ sơ tài chính của 1 thanh toán | ADMIN | ADM-05 tab "Hồ sơ" | admin | MISSING |
| T40 | GET `/api/admin/payments/financial-cases` | ADM | `state,type,severity,overdue,page,size` | ADMIN | ADM-06 | admin | EXISTS |
| T41 | GET `/api/admin/payments/financial-cases/{caseId}` | ADM | `{financialCase,dispositions[],payment}` | ADMIN | ADM-06 | admin | EXISTS |
| T42 | POST `/api/admin/payments/financial-cases/{caseId}/acknowledge` | ADM | `{reason<=1000?}` | ADMIN | ADM-06 | admin | EXISTS |
| T43 | POST `/api/admin/payments/financial-cases/{caseId}/dispositions` | ADM | `{action,reason<=1000,evidenceType<=40?,evidenceReference<=500?}` | ADMIN | ADM-06 | admin | EXISTS |

### 2.4 Check-in (thiết bị, bảng điều khiển, offline)

| # | Method + path | Quyền | Request / response | Người dùng | Màn | Wave | FE |
|---|---|---|---|---|---|---|---|
| T44 | POST `/api/checkin` | DEV | `{qrPayload,idempotencyKey,clientCheckinAt}` -> `{outcome,detail,entryNo,eventName,holderName,ticketTypeName,firstCheckinAt,error}` (200 cho mọi kết quả nghiệp vụ) | Nhân viên cổng | GATE-02 | checkin | EXISTS |
| T45 | POST `/api/checkin/batch` | DEV | mảng yêu cầu quét | thiết bị | — | — | N/A (cũ; FE đồng bộ qua `offline/sync`) |
| T46 | GET `/api/checkin/device/session` | DEV | `{deviceId,label,status,eventId,eventName,eventStatus,lastSeenAt}` (docs/api:274) | Nhân viên cổng | GATE-01 | checkin | EXISTS |
| T47 | GET `/api/checkin/device/records` | DEV | `limit` (mặc định 20) | Nhân viên cổng | GATE-05 | checkin | EXISTS |
| T48 | POST `/api/checkin/offline/authority` | DEV | trả `{authority}` hoặc null | thiết bị | GATE-04 | checkin | EXISTS (`offline/offlineApi.js`) |
| T49 | POST `/api/checkin/offline/lease` | DEV | `{designationId,authorityEpoch}` | thiết bị | GATE-04 | checkin | EXISTS |
| T50 | POST `/api/checkin/offline/bundle` | DEV | -> `{bundle(JWS),snapshotVersion,notAfter}` | thiết bị | GATE-04 | checkin | EXISTS |
| T51 | POST `/api/checkin/offline/sync` | DEV | `{batchId,designationId,authorityEpoch,closing,items[1..500]{idempotencyKey,seq,kind,localDecision,localReason,qrPayload,clientCheckinAt}}` | thiết bị | GATE-03/04 | checkin | EXISTS |
| T52 | GET `/api/checkin/events/{eventId}/stats` | ORG/ADMIN | `{totalIssued,acceptedCount,duplicateCount,deviceRejectedCount,invalidCount}` | ORG | ORG-11 | orgB | EXISTS |
| T53 | GET `/api/checkin/events/{eventId}/timeline` | ORG/ADMIN | `bucketMinutes` (mặc định 15) | ORG | ORG-11 | orgB | EXISTS |
| T54 | GET `/api/checkin/events/{eventId}/analytics` | ORG/ADMIN | phân tích soát vé (xem docs/api:332) | ORG | ORG-11 (khối "Phân tích cổng") | orgB | MISSING |
| T55 | GET `/api/checkin/events/{eventId}/records` | ORG/ADMIN | `outcome,deviceId,from,to,page,size` | ORG | ORG-12 | orgB | EXISTS |
| T56 | POST `/api/checkin/devices` | ORG/ADMIN | `{label<=255,eventId}` -> 201 + device key (hiện **một lần**; ADMIN được phát thiết bị không gắn sự kiện) | ORG, ADMIN | ORG-10, ADM-07 | orgB / admin | EXISTS |
| T57 | GET `/api/checkin/devices` | ORG/ADMIN | `eventId?` (bỏ trống = tất cả, chỉ ADMIN) -> `[{deviceId,label,eventId,status,createdAt,revokedAt,lastSeenAt}]` | ORG, ADMIN | ORG-10, ADM-07 | orgB / admin | EXISTS |
| T58 | PATCH `/api/checkin/devices/{id}/revoke` | ORG/ADMIN | — | ORG, ADMIN | ORG-10, ADM-07 | orgB / admin | EXISTS |
| T59 | POST `/api/checkin/offline/designations` | ADM | `{eventId,deviceId}` -> 201 Designation `{designationId,eventId,deviceId,epoch,state,resolution,grantedAt,activatedAt,stateChangedAt}` | ADMIN | ADM-08 | admin | MISSING |
| T60 | POST `…/designations/{id}/activate` | ADM | -> `{snapshot{snapshotId,version,deniedCount,denyDigest},pinnedBundleKeys}` | ADMIN | ADM-08 | admin | MISSING |
| T61 | GET `…/designations/bundle-keys` | ADM | `[{kid,jwk,fingerprint,current}]` | ADMIN | ADM-08 | admin | MISSING |
| T62 | POST `…/designations/{id}/snapshot` | ADM | -> SnapshotResponse (version tăng) | ADMIN | ADM-08 | admin | MISSING |
| T63 | POST `…/designations/{id}/revoke` | ADM | -> Designation | ADMIN | ADM-08 | admin | MISSING |
| T64 | POST `…/designations/{id}/expire` | ADM | -> Designation | ADMIN | ADM-08 | admin | MISSING |
| T65 | POST `…/designations/{id}/close` | ADM | `{evidenceKind E1/E2,evidenceRef<=200}` | ADMIN | ADM-08 | admin | MISSING |
| T66 | POST `…/designations/{id}/recovery-import` | ADM | `{items[1..500]}` (chỉ thiết bị REVOKED; chỉ để rà soát) | ADMIN | ADM-08 (MOD-14) | admin | MISSING |
| T67 | GET `…/designations/{id}/review` | ADM | `[{idempotencyKey,seq,kind,localDecision,outcome,reconciliationStatus,clientCheckinAt}]` | ADMIN | ADM-08 | admin | MISSING |

### 2.5 Notification, reporting, nội bộ

| # | Method + path | Quyền | Request / response | Người dùng | Màn | Wave | FE |
|---|---|---|---|---|---|---|---|
| T68 | GET `/api/manage/events/{eventId}/notifications` | ORG/ADMIN | `status,type,page,size` -> `{items[{deliveryId,type,recipient,status,attempts,nextAttemptAt,lastErrorCode,ticketId,createdAt,sentAt}],page,size,total}` | ORG | ORG-09 | orgB | MISSING |
| T69 | GET `/api/manage/events/{eventId}/analytics` | ORG/ADMIN | `days 7/30/90,timezone,compare` -> `{views,timezone,currency,asOf,daily[{date,views,ticketsSold,freeTickets,revenueCents,refundedCents,netCents}],totals}` | ORG | ORG-03 | orgA | EXISTS (`SalesChart`) |
| T70 | GET `/api/manage/events/{eventId}/report` | ORG/ADMIN | `{ticketTypes[],totals{issued,guest,refunded,voided,checkedIn,noShow},payments[],revenueSplit{real,simulated,unknown}}` | ORG | ORG-13 | orgB | EXISTS |
| T71 | GET `/api/manage/events/{eventId}/attendees.csv` | ORG/ADMIN | CSV (ghi audit xuất) | ORG | ORG-13 | orgB | EXISTS |
| T72 | GET `/api/manage/events/{eventId}/payments.csv` | ORG/ADMIN | CSV | ORG | ORG-13 | orgB | EXISTS |
| T73 | GET `/internal/audit-source/manifest` | SVC | — | audit | — | — | N/A |
| T74 | GET `/internal/audit-source/events/{eventId}` | SVC | — | audit | — | — | N/A |

## 3. audit-service (13 endpoint, tất cả ADM, qua nginx `/api/admin/audit/`)

Bộ lọc dùng chung (đọc từ `params.get`): `actorId, resourceType, resourceId, action, outcome, from, to, sourceService, domain, scopeEventId, correlationId, cursor, limit`. Không có UI gọi cái nào (`navigation.js` ghi rõ "audit has no route yet").

| # | Method + path | Request / response | Màn | Wave | FE |
|---|---|---|---|---|---|
| A1 | GET `/api/admin/audit/events` | bộ lọc + `cursor,limit` -> trang sự kiện | ADM-09 | admin | MISSING |
| A2 | GET `/api/admin/audit/events/{eventId}` | chi tiết (ghi self-audit READ) | ADM-10 | admin | MISSING |
| A3 | GET `/api/admin/audit/resources/{type}/{id}/timeline` | dòng thời gian tài nguyên | ADM-10 | admin | MISSING |
| A4 | GET `/api/admin/audit/actors/{id}/timeline` | dòng thời gian người thực hiện | ADM-10 | admin | MISSING |
| A5 | GET `/api/admin/audit/correlations/{correlationId}` | chuỗi trace (self-audit READ) | ADM-10 | admin | MISSING |
| A6 | GET `/api/admin/audit/ingestion-failures` | `cursor,limit,sourceService,status,open,resolved` | ADM-11 | admin | MISSING |
| A7 | GET `/api/admin/audit/reconciliation/status` | trạng thái đối soát | ADM-11 | admin | MISSING |
| A8 | GET `/api/admin/audit/reconciliation/runs` | danh sách lần chạy | ADM-11 | admin | MISSING |
| A9 | GET `/api/admin/audit/reconciliation/items` | `runId,kind,status,sourceService,open` | ADM-11 | admin | MISSING |
| A10 | POST `/api/admin/audit/reconciliation/items/{itemId}/reviews` | `{status,justification}` | ADM-11 | admin | MISSING |
| A11 | GET `/api/admin/audit/reconciliation/items/{itemId}/reviews` | lịch sử rà soát | ADM-11 | admin | MISSING |
| A12 | GET `/api/admin/audit/export` | `format=csv|ndjson` + bộ lọc (cấm `limit/cursor`; chống formula injection, ghi AUDIT_EXPORT_CREATED trước byte đầu, trả SHA-256) | ADM-12 | admin | MISSING |
| A13 | POST `/api/admin/audit/replay` | `{eventIds[]}` chỉ cho mục MISSING_IN_CENTRAL | ADM-12 | admin | MISSING |

---

## 4. Tổng hợp số liệu

| | Tổng | EXISTS | SERVICE_ONLY | MISSING | N/A (cố ý) |
|---|---|---|---|---|---|
| identity-service | 17 | 13 | 0 | 0 | 4 |
| ticketing-platform | 74 | 55 | 2 | 12 | 5 |
| audit-service | 13 | 0 | 0 | 13 | 0 |
| **Tổng** | **104** | **68** | **2** | **25** | **9** |

Lưu ý: EXISTS nghĩa là "đã nối API", **không** có nghĩa màn đã đạt chuẩn thiết kế mới; mọi màn legacy vẫn phải dựng lại theo shell mới.

---

## A. Khả năng backend chưa có wireframe/màn (cần màn mới hoặc bổ sung)

Những mục dưới đây **đã có wireframe** nhưng chưa có FE (MISSING): ORG-09, ADM-08, ADM-09..12. Phần còn lại là khoảng trống thật sự của wireframe:

| Mã mới | Khả năng backend | Đề xuất màn | Wave |
|---|---|---|---|
| NEW-ADM-05b | `GET /api/admin/payments/{id}/financial-cases` (T39) và `provider-events` (T38) chưa có chỗ hiển thị | Hai tab trong drawer ADM-05: "Sự kiện nhà cung cấp", "Hồ sơ liên quan" | admin |
| NEW-ORG-11b | `GET /api/checkin/events/{id}/analytics` (T54) không có trong ORG-11 | Khối "Phân tích cổng" (ORG-11) hoặc tab riêng; đọc `docs/api/ticketing-platform.md:332` | orgB |
| NEW-CUS-03 | `GET /api/ticket/{id}` (T21) đã được wireframe CUS-03 nhưng chỉ có `getTicketById` trong service | Trang `/me/tickets/:ticketId` (QR, nhượng, gửi lại) | tickets |
| NEW-CUS-05 | `/me/waitlist` hiện chỉ là khối trong MyTickets | Trang riêng CUS-05 (đã có wireframe) | tickets |
| NEW-ADM-13 | `/api/manage/events` cho ADMIN (mọi sự kiện) | Route `/admin/events` (wireframe ADM-13, chưa có route trong `admin.jsx`) | admin |
| NEW-ADM-08a | **Không có** `GET` liệt kê designation (xem mục D) nên bảng designation của ADM-08 không có nguồn dữ liệu | Cần quyết định backend hoặc UI chỉ nhớ id vừa tạo + nhập id thủ công | admin + BE |
| NEW-ORG-01b | Coupon có `redeemedCount/maxRedemptions` (T12) nhưng wireframe ORG-06 còn coi là "chưa chắc" (W-GAP-05) | Hiển thị cột "Đã dùng / tối đa" | orgA |
| NEW-ORG-05b | Loại vé: chỉ GET/POST, không sửa/xóa (W-GAP-04) | Ghi rõ "chưa hỗ trợ sửa"; không bịa nút Sửa | orgA |
| NEW-ADM-02b | Danh sách người dùng chỉ phân trang (không `q/role/status`) | Lọc "trong trang hiện tại" + nhãn hạn chế; không giả server-side search | admin |
| NEW-GATE-ADM | Mã thiết bị chỉ hiển thị một lần khi tạo (T56) | Modal "Sao chép khóa, sẽ không hiện lại" có xác nhận | orgB/admin |
| NEW-AUTH-GATE | Email chưa xác minh bị chặn đặt chỗ/chờ (T17, T26) | `VerifyEmailGate` (AUTH-06) đã có wireframe; cần dùng ở PUB-03/CUS-07 | auth/buy |

Không dựng (không có API): CUS-10 (đơn đang giữ, GAP-01), ADM-14 (KPI liên sự kiện, GAP-02).

## B. Endpoint cố ý không có UI

| Endpoint | Lý do |
|---|---|
| I14/T16 `/.well-known/jwks.json` | Máy-với-máy: khóa công khai để xác minh JWT/bundle; người dùng không cần |
| I15 `POST /internal/v1/authority/check` | Dịch vụ-với-dịch vụ (audit, ticketing); nginx chặn `/internal/` |
| I16, I17, T73, T74 `/internal/audit-source/*` | Nguồn đối soát cho audit-service; nội bộ |
| T33 `GET /api/payment/vnpay/ipn` | Webhook của VNPay (xác thực bằng HMAC); không được hiện ra UI, FE không bao giờ coi redirect là thanh toán thành công; MOCK/FREE-only theo DEC-M11 |
| T45 `POST /api/checkin/batch` | Đường thiết bị cũ (X-Device-Key); FE dùng `offline/sync`; giữ để tương thích |
| T48–T51 offline authority/lease/bundle/sync | Đã được dùng bởi trình quét (`frontend/src/offline/offlineApi.js`), nhưng không có màn người dùng riêng; hiển thị gián tiếp qua GATE-03/04 |

## C. Công việc theo wave, xếp theo giá trị người dùng

**pub** (PUB-01..04, SYS): 1) Danh sách/khám phá có lọc q+category+phân trang (T1); 2) Chi tiết sự kiện, trạng thái hủy/ngoài thời hạn bán (T2, `salesStartAt/EndAt`, `cancelReason`); 3) Ghi lượt xem idempotent (T3); 4) 404/SYS theo shell; 5) PUB-04 chính sách (chờ BA). Ảnh bìa với placeholder (T6).

**auth** (AUTH-01..07, CUS-06): 1) Đăng nhập/đăng ký/quên/đặt lại (I1-I9); 2) Cổng xác minh email + gửi lại (I6, I7) — chặn mua/chờ; 3) Hết phiên/refresh (I3); 4) Hồ sơ, đăng xuất (I4, I5).

**buy** (PUB-03 khung chọn vé, CUS-07..09): 1) Chọn loại vé + báo giá server + coupon, hiển thị `bundleSize` (T4, T5); 2) Giữ chỗ (T17) có đếm ngược và hủy (T18, T19); 3) Thanh toán MOCK/FREE theo `capabilities` (T29, T30) nhãn "Thanh toán thử nghiệm"; 4) Kết quả + đồng bộ (T31, T32); 5) Vào danh sách chờ khi hết vé (T26).

**tickets** (CUS-01..05): 1) Vé của tôi + QR (T20); 2) Chi tiết vé NEW-CUS-03 (T21, `canDisplayQr/canTransfer/transferDeadline`); 3) Chuyển nhượng (T23); 4) Gửi lại email (T22); 5) Trang danh sách chờ riêng + hủy (T27, T28; hiển thị `offerExpiresAt`); 6) Tổng quan tài khoản CUS-01.

**orgA** (ORG-01..08): 1) Danh sách + tạo + thiết lập + hủy sự kiện (T7-T10); 2) Loại vé gồm `bundleSize/maxEntries` (T11); 3) Coupon gồm `redeemedCount` (T12-T14); 4) Danh sách vé + hủy/VOID (T24, T25); 5) Khách mời + `Idempotency-Key` (T15); 6) Biểu đồ analytics (T69).

**orgB** (ORG-09..14): 1) Theo dõi trực tiếp stats/timeline (T52, T53); 2) Báo cáo + CSV (T70-T72); 3) Lịch sử soát vé có lọc (T55); 4) Thiết bị check-in + khóa một lần (T56-T58); 5) **Trạng thái email — MISSING** (T68); 6) **Phân tích cổng — MISSING** (T54); 7) Khối thông tin offline (ORG-14, GAP-20).

**admin** (ADM-01..13): 1) Thanh toán + hoàn tiền + hồ sơ tài chính (T34-T43; bổ sung T38, T39); 2) Người dùng (I10-I13); 3) **Audit tìm kiếm/timeline/đối soát/export/replay — MISSING toàn bộ** (A1-A13); 4) **Authority offline — MISSING toàn bộ** (T59-T67); 5) Thiết bị toàn cục (T56-T58); 6) Tất cả sự kiện ADM-13 (T8).

**checkin** (GATE-01..06): 1) Quét online (T44); 2) Offline tạm thời + đồng bộ (T48-T51); 3) Phiên + lịch sử thiết bị (T46, T47); 4) Thiết bị bị thu hồi (GATE-06).

## D. Chỗ tài liệu mâu thuẫn với mã (đã kiểm chứng)

| Mục | Tài liệu nói | Mã cho thấy |
|---|---|---|
| W-GAP-05 (`phase-03/06`) | Coupon "chưa thấy" số lượt dùng | `CouponResponse` có `maxRedemptions` và `redeemedCount` (`catalog/web/CouponController.java`) |
| W-GAP-08 (`phase-03/05`, `06`) | DTO `device/session` chưa tài liệu hóa | `docs/api/ticketing-platform.md:274` đã có `DeviceSession {deviceId,label,status,eventId,eventName,eventStatus,lastSeenAt}` |
| ORG-09 / `06` §4 | "API chưa có, chờ B10 + V27" | `NotificationStatusController` đã có `GET /api/manage/events/{id}/notifications` trong mã (chỉ Dev chưa triển khai) |
| ADM-08 | Có "Bảng designation" liệt kê | `OfflineAuthorityController` **không có** `GET` danh sách/chi tiết designation (chỉ `bundle-keys` và `{id}/review`); docs/api cũng không có -> backend gap mới, nên ghi nhận |
| W-GAP-09 | Lọc người dùng "chưa xác minh" | `AdminUserController.list` chỉ nhận `Pageable`, sắp cố định theo `email`, size tối đa 100; **không có** `q/role/status` |
| W-GAP-06 | Vé sự kiện chưa lọc server | Đúng: `TicketController.listTicketsForEvent` chỉ `Pageable` |
| `navigation.js` | Audit "ADMIN-only và chưa có route" | Đúng; nginx đã định tuyến `/api/admin/audit/` -> audit-service |
