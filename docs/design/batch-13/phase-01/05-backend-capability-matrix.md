# 05 — Ma trận năng lực backend ↔ nhu cầu giao diện

**Nguyên tắc.** Ma trận này *mô tả* backend hiện có để thiết kế không vượt quá nó. Nó **không** đề xuất sửa backend. Chỗ thiếu được ghi là **Gap** để Technical Lead quyết định; thiết kế UI phải chọn một trong ba hướng: *(a)* ẩn tính năng, *(b)* ghi rõ "chưa hỗ trợ", *(c)* dùng cách thay thế đã có — **không** dùng dữ liệu giả.

## 0. Nguồn và độ tin cậy

| Nguồn | Dùng cho | Độ tin cậy |
|---|---|---|
| `@*Mapping` trong controller (đọc trong phiên này) | **Sự tồn tại** của route/HTTP method | Cao |
| `docs/api/ticketing-platform.md`, `identily-service.md` | Request/response, mã lỗi, ràng buộc | Trung bình — tài liệu có thể lệch code; `docs/api/README.md` **đã lỗi thời** (liệt kê `/api/auth/*`, `/api/events`… không tồn tại) và không dùng được |
| BA (`04-Business-Rules`, `PD-*`, `26-Validation-Errors`) | Ràng buộc nghiệp vụ, vai trò | Trung bình — BA là mục tiêu TO-BE, "implementation UNKNOWN" |
| Thiết kế B09–B12 | Trường mới B09–B12 | Thấp — chưa nghiệm thu |
| **Chưa đọc** từng DTO Java | Tên trường chính xác | Đây là **việc bắt buộc** đầu Phase 02 (đối chiếu DTO trước khi vẽ) |

**Cột "Độ ổn định":** `S` = có trong tài liệu API + FE đã gọi; `U` = tồn tại nhưng thuộc batch **chưa nghiệm thu** (B09–B12) hoặc chưa có FE; `X` = **không có** backend.

Ký hiệu quyền: 🔓 công khai · 👤 JWT bất kỳ · ✉ cần email đã xác minh · 🧑‍💼 ORGANIZER của sự kiện / ADMIN · 🛡 ADMIN · 📟 `X-Device-Key`.

---

## A. Public Website

| ID | Nhu cầu giao diện | Endpoint | Quyền | Request chính | Response chính | Trạng thái dữ liệu | Lỗi | Ràng buộc | Độ ổn định | Gap |
|---|---|---|---|---|---|---|---|---|---|---|
| A1 | Danh sách sự kiện, tìm, lọc, phân trang | `GET /api/event` | 🔓 | `q`, `category`, `page`(0), `size`(≤100, mặc định 20) | `{content[], page, size, totalElements, totalPages, first, last}`; sự kiện: `eventId,name,venue,description,bannerUrl,startsAt,endsAt,status,category,salesStartAt,salesEndAt,…` | Chỉ `PUBLISHED` và `endsAt > now`; sắp `startsAt ASC, id ASC` | `page<0`/`size` sai → 400 | Không có page/size → mảng cũ ≤100 (FE phải luôn gửi `page`) | S | **Không có giá thấp nhất, tình trạng còn vé, tên người tổ chức** trong response → thẻ không thể hiện giá/còn vé |
| A2 | Chi tiết sự kiện | `GET /api/event/{id}` | 🔓 (chỉ `PUBLISHED` chưa kết thúc) | — | event; **không có** `organizerId`, `programDetails` | Nháp/hủy/đã kết thúc → 404 với người ngoài | 404 | Banner không an toàn → `bannerUrl=null` | S | Không có nội dung chương trình, điều khoản, chính sách hoàn tiền (F-04/F-05) |
| A3 | Loại vé + còn lại | `GET /api/event/{id}/ticket-types` | 🔓 | — | `ticketTypeId,name,priceCents,quota,issuedCount,remaining,validFrom,validUntil,maxEntries,bundleSize` | `remaining` = quota − bán − đang giữ | 404 | `priceCents` là **1/100 VND** (BRule-005) → hiển thị `÷100` | S | — |
| A4 | Báo giá + coupon | `GET /api/ticket-types/{id}/quote` | 🔓 | `quantity` 1..10, `coupon?` | `unitPriceCents,ticketCount,grossCents,discountCents,totalCents,couponCode` | Chỉ đọc, không giữ chỗ | 400 (lý do coupon), 404 (sự kiện không mở) | `ticketCount = quantity × bundleSize` ≤ 10 | S | Thông điệp lỗi coupon là chuỗi tiếng Anh → FE ánh xạ theo văn bản (**giòn**) |
| A5 | Ghi lượt xem | `POST /api/event/{id}/views` | 🔓 | `{viewId?}` | 204 | Dedup theo `viewId` | 404 nếu sự kiện không mở (B11-D08) | FE chưa gửi `viewId` | U | Client chưa tuân B11-D07 |
| A6 | Tải ảnh bìa | `GET /api/event-images/{id}?variant=` | 🔓 | — | ảnh | — | — | — | S | — |
| A7 | Đăng ký / đăng nhập / quên / đặt lại / xác minh | `POST /api/user/{register,login,password/forgot,password/reset,email/verify}` | 🔓 | email, password 8..128 code point, fullName 1..120 | `UserResponse` / `LoginResponse(accessToken, expiresIn=900s, refreshToken, refreshExpiresIn=7d)` | `emailVerified`, `status` | 400, 401, 409 (email trùng), **423 (khóa)**, **429 (+`Retry-After`)** | Rate-limit 5/60s/IP/đường dẫn; `forgot` luôn 204 (không lộ email); **admin cuối cùng không khóa vĩnh viễn mà bị throttle 15 phút** (PD-08) | S | Không có đăng nhập xã hội, không sửa hồ sơ (ngoài phạm vi) |
| A8 | Trang giới thiệu/marketing | — | — | — | — | — | — | — | X | **Không có API số liệu nền tảng** → không được hiển thị số liệu chung (F-01) |

## B. Customer Experience

| ID | Nhu cầu | Endpoint | Quyền | Request | Response | Trạng thái | Lỗi | Ràng buộc | Ổn định | Gap |
|---|---|---|---|---|---|---|---|---|---|---|
| B1 | Giữ vé | `POST /api/ticket-types/{id}/reservations` | ✉ | `quantity` 1..10, `holderName`, `holderEmail`, `couponCode?` | `{reservationId,totalCents,discountCents,tickets[]}` (201) | Ticket `RESERVED` + `reservationExpiresAt` | 401·403·404·409·429·400 (thứ tự cố định) | TTL 10 phút (server); trần 10 vé vật lý/tài khoản; rate 10/60s/IP | S | — |
| B2 | Chi tiết đơn + đồng hồ | `GET /api/reservations/{id}` | 👤 chủ đơn | — | `reservationId,eventId,ticketTypeId,status,physicalTicketCount,quantity,totalCents,expiresAt,serverTime,paymentStatus,canCancel…` | `expiresAt` **exclusive** | 404 (không phải chủ — kể cả ADMIN) | Người chưa xác minh vẫn đọc được | S | Tên trường đầy đủ cần đối chiếu DTO |
| B3 | Hủy giữ chỗ | `POST /api/reservations/{id}/cancel` | 👤 chủ đơn | — | 204 (idempotent) | — | 404, **409 nếu payment PENDING/COMPLETED bảo vệ** | Chỉ khi chưa có payment hoặc FAILED | S | — |
| B4 | Danh sách **đơn đang giữ** của tôi | — | — | — | — | — | — | — | **X** | **Không có endpoint** (GAP-01) — không thể dựng "Đơn của tôi/Đang giữ" |
| B5 | Phương thức thanh toán | `GET /api/payment/capabilities` | 👤 | — | `{methods[{code,environment,purpose}]}` | VNPAY trước MOCK; MOCK theo cấu hình/quyền | 401 | Rỗng ⇒ không thanh toán được (kể cả đơn có tiền) | S | — |
| B6 | Tạo thanh toán | `POST /api/payment/requests` | ✉ chủ đơn | `{reservationId, method?, forceOutcome?}` | `{paymentRequestId,amountCents,status,provider,txnRef,paymentUrl,failureReason,…}` | `PENDING|COMPLETED|FAILED|REFUND_REQUIRED|REFUNDED`; provider `MOCK|VNPAY|FREE` | 400, 403 (MOCK không cho), 409 (hết hạn/đã xử lý) | **Idempotent theo reservationId**; không gửi số tiền; `forceOutcome` chỉ bật ở demo; rate 20/phút/IP | S | `forceOutcome` — TL còn mở D-02/D-03 (CR-SCOPE-002) |
| B7 | Tra trạng thái thanh toán | `GET /api/payment/requests/by-reservation/{id}`, `POST /api/payment/vnpay/sync/{txnRef}` | 👤 chủ | — | payment + **`statusDetail`** | `AWAITING_PAYMENT|UNDER_REVIEW|PAID|FAILED|REFUND_PENDING|REFUND_PROCESSING|REFUNDED` | 404 | `by-reservation` chỉ khi bật VNPay (tài liệu) | S/U | MOCK/FREE tra lại sau này `[CHƯA XÁC MINH]` |
| B8 | Vé của tôi | `GET /api/my/tickets?page&size` | 👤 | — | `Page<Ticket>`: `ticketId,ticketTypeId,eventId,ownerEmail,holderName,holderEmail,status,statusReason,reservationId,reservationExpiresAt,issuedAt,validFrom,validUntil,qrPayload,source,maxEntries,transferCount,priceCents` + `canDisplayQr,canTransfer,canResend,canVoid,unavailableReasonCode` | `RESERVED→ISSUED|CANCELLED`; `ISSUED→VOID|REFUNDED|TRANSFERRED` | 401 | `qrPayload` chỉ khi `ISSUED` **và** `canDisplayQr` | S | **Không có `eventName/venue/banner`** ⇒ FE gọi N+1 (GAP-03) |
| B9 | Chi tiết vé | `GET /api/ticket/{id}` | 👤 chủ / ADMIN | — | `Ticket` | — | 404 | — | S | — |
| B10 | Gửi lại vé | `POST /api/ticket/{id}/resend` | 👤 chủ / ADMIN | — | 202 (email bất đồng bộ) | — | 404, 409 (+`code`) | ≤5 request | S | Không có trạng thái giao email cho người mua |
| B11 | Chuyển nhượng | `POST /api/ticket/{id}/transfer` | 👤 chủ | `{toEmail, holderName?}` | `{oldTicketId,newTicketId,toEmail}` | Vé cũ `TRANSFERRED`; vé mới ID/QR mới | 409 (+lý do) | Tối đa 2 lần/chuỗi, `now < startsAt − 60 phút`, chưa có lượt ACCEPTED | S | Không trả QR mới |
| B12 | Waitlist | `POST /api/ticket-types/{id}/waitlist`, `GET /api/my/waitlist`, `DELETE /api/waitlist/{entryId}` | ✉ (rời/từ chối: 👤) | `{quantity,holderName,holderEmail}` | `{entryId,ticketTypeId,quantity,status,reservationId,failureReason,offeredAt,createdAt,eventName,offerExpiresAt}` | `WAITING|OFFERED|CONVERTED|EXPIRED|CANCELLED` | 400, 403, 409 | ≤5 entry sống; 1/loại vé; `OFFERED` có `reservationId` | **U** (B09) | Không có vị trí hàng chờ; `eventName`/`offerExpiresAt` mới thêm, chưa nghiệm thu |
| B13 | Hồ sơ | `GET /api/user/me`; `POST /api/user/email/verify/resend` | 👤 | — | `{id,email,fullName,roles[],status,emailVerified}` | — | 401, 429 | Thông tin đổi role/xác minh chỉ có ở **token mới** (cần `refresh`) | S | Không sửa hồ sơ |
| B14 | **Yêu cầu hoàn tiền (người mua)** | — | — | — | — | — | — | BRule-024 nói "24h voluntary" nhưng `POST …/refund` là **ADMIN-only** | **X** | Không có luồng người mua tự yêu cầu — UI **không được** có nút "Hoàn tiền" cho người mua; chính sách hiển thị cần BA/TL làm rõ |
| B15 | Thông báo trong ứng dụng | — | — | — | — | — | — | — | **X** | Không có |

## C. Organizer Workspace

| ID | Nhu cầu | Endpoint | Quyền | Request | Response | Trạng thái | Lỗi | Ràng buộc | Ổn định | Gap |
|---|---|---|---|---|---|---|---|---|---|---|
| C1 | Danh sách sự kiện của tôi | `GET /api/manage/events?q&status&category&page&size` | 🧑‍💼 | — | Page hoặc mảng cũ (không tham số) | ORGANIZER: của mình; ADMIN: tất cả; `startsAt DESC` | 401, 403 (USER) | Lọc trước phân trang | S | — |
| C2 | Tạo sự kiện | `POST /api/event` | 🧑‍💼 | `name≤160, venue≤200, description≤4000, bannerUrl, startsAt(tương lai), endsAt, status?(DRAFT|PUBLISHED, mặc định PUBLISHED), category?, salesStartAt?, salesEndAt?` | event | — | 400 | Mặc định **PUBLISHED** (UI nên mặc định DRAFT để an toàn — quyết định thiết kế, **không** đổi API) | S | — |
| C3 | Sửa / xuất bản / hủy | `PATCH /api/event/{id}` | 🧑‍💼 đúng chủ | Chỉ trường gửi lên; `status=CANCELLED` + `cancelReason` 1..500; `clearSalesSchedule` | event | `DRAFT→PUBLISHED|CANCELLED`, `PUBLISHED→CANCELLED` | 400, 404, 409 | Không đổi `startsAt/endsAt` sau khi có reservation/ticket (PD-11); hủy lần hai là no-op | S | Không có "xem trước hệ quả hủy" (số hold/payment bị ảnh hưởng) |
| C4 | Ảnh bìa | `POST /api/manage/event-images` (multipart) | 🧑‍💼 | `file` | `{url, thumbnailUrl}` | — | 413, 400 | JPG/PNG ≤5 MiB ≤20 triệu px | S | — |
| C5 | Loại vé | `POST /api/event/{id}/ticket-types` | 🧑‍💼 | `name≤120, priceCents, quota, validFrom, validUntil, maxEntries?1..50, bundleSize?1..20` | ticket type | — | 400 | **Không sửa loại vé sau tạo** (ngoài phạm vi) | S | Không có API sửa/xóa — UI phải nói rõ trước khi tạo |
| C6 | Coupon | `POST|GET /api/manage/events/{id}/coupons`, `PATCH …/{couponId}` | 🧑‍💼 | `code 3..40 [A-Z0-9_-], type PERCENT|FIXED, value, ticketTypeId?, maxRedemptions?, validFrom?, validUntil?` | coupon + `redeemedCount` | bật/tắt `active` | 409 (trùng mã) | PERCENT 1..100; FIXED = đơn vị 1/100 VND | S | — |
| C7 | Khách mời | `POST /api/manage/events/{id}/guests` | 🧑‍💼 | Header `Idempotency-Key?` (1..64) + danh sách | vé đã phát | `source=GUEST` | 400, 409 | Cùng key+cùng nội dung ⇒ trả lại, không tốn quota | S (B10: U) | FE chưa dùng key |
| C8 | Danh sách vé sự kiện | `GET /api/event/{id}/tickets` | 🧑‍💼 | `page,size` | `Page<Ticket>` **không QR** | — | 404 | — | S | — |
| C9 | Vô hiệu hóa vé | `PATCH /api/ticket/{id}/status` | 🧑‍💼 | `{status:"VOID", reason 1..500}` | ticket | `ISSUED→VOID` | 409 (`MANUAL_REFUNDED_NOT_ALLOWED`) | `REFUNDED` không đặt thủ công; VOID **không** ngụ ý hoàn tiền | S | — |
| C10 | Thiết bị check-in | `POST|GET /api/checkin/devices`, `PATCH …/{id}/revoke` | 🧑‍💼 | `{label, eventId?}` | `{deviceId,label,eventId,apiKey(MỘT LẦN)}` / list / device | `ACTIVE|REVOKED` | 403 (organizer thiếu `eventId`), 404 | Organizer: bắt buộc `eventId` của mình; thiết bị toàn cục chỉ ADMIN; thu hồi **vĩnh viễn** | S | — |
| C11 | **Chỉ định authority offline** | `POST /api/checkin/offline/designations` + `{id}/{activate,snapshot,revoke,expire,close,recovery-import}` | 🧑‍💼 (chỉ định phải **online**) | (chưa đọc DTO) | (chưa đọc) | một authority ACTIVE/sự kiện | (chưa đọc) | PD-04: không tự chỉ định offline; thay thế sau khi authority cũ kết thúc an toàn | **U** (B08) | **Không có UI**; DTO/hành vi từng bước cần đọc trước thiết kế |
| C12 | Báo cáo sự kiện | `GET /api/manage/events/{id}/report` | 🧑‍💼 | — | `{eventId,name,generatedAt,currency:"VND",ticketTypes[],totals,…,revenue{real,simulated,unknown},…}` | `asOf` | 403/404 | Trường B11 cộng thêm | U (B11) | Tách thật/mô phỏng chờ TL (B11-D01) |
| C13 | Analytics theo ngày | `GET …/analytics?days=7|30|90&timezone&compare` | 🧑‍💼 | — | `{views,timezone,currency,asOf,from,until,daily[]…}` | `ticketsSold` = vé trả tiền; FREE tách riêng | 400 | `days` ngoài 7/30/90 → 400 | U (B11) | Không có khoảng ngày tùy ý (OPTIONAL chưa làm) |
| C14 | Check-in trực tiếp | `GET /api/checkin/events/{id}/{stats,timeline?bucketMinutes=1..1440,analytics,records}` | 🧑‍💼 | `bucketMinutes`, bộ lọc `records` | stats; timeline; analytics (`attemptsByOutcome,acceptedOnline/Offline,attendanceRate,devices[],offlineSync{…},deviceBacklogObservable:false`) | — | 400, 403/404 | **Tồn đọng thiết bị không quan sát được** | S (stats,timeline) / U (analytics,records) | FE chưa dùng `analytics` |
| C15 | CSV | `GET …/attendees.csv`, `…/payments.csv` | 🧑‍💼 | — | CSV (UTF-8) | — | 403/404 | Không chứa QR/token (PD-15) | S | — |
| C16 | **Trạng thái email của sự kiện** | `GET …/notifications?status&type&page&size` | 🧑‍💼 | `status∈{PENDING,SENT,FAILED,UNKNOWN,SKIPPED}`, `type∈{TICKET_ISSUED,TICKET_RESEND,TICKET_VOIDED,WAITLIST_OFFERED,EVENT_CANCELLED}` | page | — | 400, 401, 403/404 | — | **U** (B10) | **Không có UI**; không có API "gửi lại hàng loạt" |
| C17 | Hậu hủy sự kiện | (qua C3 + payment + `…/financial-cases`) | — | — | — | hold hủy; payment đối soát; hồ sơ hoàn tiền | — | PD-03: **ADMIN** xử lý hoàn tiền; không tự động hàng loạt | S/U | Organizer không có API xem "bao nhiêu người bị ảnh hưởng/đã hoàn" (GAP-05 cần xác minh) |

## D. Check-in Application (thiết bị)

| ID | Nhu cầu | Endpoint | Quyền | Request | Response | Lỗi/outcome | Ràng buộc | Ổn định | Gap |
|---|---|---|---|---|---|---|---|---|---|
| D1 | Quét online | `POST /api/checkin` | 📟 | `{qrPayload, idempotencyKey(UUID, mỗi lần quét), clientCheckinAt}` | `{ticketId|null, outcome, detail, serverReceivedAt, entryNo}` — **luôn HTTP 200** kể cả key sai | `ACCEPTED, DUPLICATE, INVALID_SIGNATURE, WRONG_EVENT, EXPIRED_WINDOW, TICKET_VOIDED, DEVICE_NOT_FOUND, DEVICE_REVOKED, EVENT_CANCELLED, EVENT_NOT_ACTIVE` | `ticketId` từ chữ ký đã xác minh; cùng key+cùng nội dung ⇒ bản ghi cũ; khác thiết bị/nội dung ⇒ 409; cửa sổ `[validFrom, validUntil)` UTC theo giờ server | S | — |
| D2 | Xả hàng đợi | `POST /api/checkin/batch` | 📟 | mảng 1..500 | mảng kết quả cùng thứ tự | độc lập từng phần tử | — | S | — |
| D3 | Phiên thiết bị + lịch sử | `GET /api/checkin/device/session`, `GET …/device/records` | 📟 | — | thiết bị + lượt gần đây | — | không lộ QR/PII | U (B07) | DTO chưa đọc |
| D4 | Đồng bộ offline | `POST /api/checkin/offline/{authority,lease,bundle,sync}` | 📟 | (chưa đọc DTO) | (chưa đọc) | — | Local luôn **PROVISIONAL**; server quyết định cuối; clock-skew/pinning (PD-05) | U (B08) | **Chuẩn bị offline** hiện đòi nhập JWK + vân tay thủ công |
| D5 | Khóa công khai QR | `GET /.well-known/jwks.json` (ticketing) | 🔓 | — | JWK Set (`kid=ticket-service-key-1`) | — | Xác minh chữ ký offline | S | — |
| D6 | Cấp khóa thiết bị | (C10) | Organizer/Admin | — | `apiKey` một lần | — | Nhân viên **không tự cấp** | S | Không có kênh trao khóa an toàn trong sản phẩm (ngoài hiện một lần + sao chép) |

## E. Admin Center

| ID | Nhu cầu | Endpoint | Quyền | Request | Response | Lỗi | Ràng buộc | Ổn định | Gap |
|---|---|---|---|---|---|---|---|---|---|
| E1 | Danh sách/chi tiết người dùng | `GET /api/user/admin/users?page&size`, `…/{id}` | 🛡 | — | `AdminUserResponse` = `UserResponse` + `createdAt` | 403 | Không có `failedLoginAttempts`, không có tìm kiếm tên/email phía server (`Tra cứu người dùng` — Should) `[CHƯA XÁC MINH]` | S | Lọc/tìm có thể chỉ phía client |
| E2 | Khóa/mở khóa; đổi role | `PATCH …/{id}/status`, `PATCH …/{id}/roles` | 🛡 | `{status:ACTIVE|LOCKED}`; `{roles[]}` không rỗng, giá trị ∈ `USER|ADMIN|ORGANIZER` | user | 400, 409/403 (last admin) | Có hiệu lực từ lần cấp token kế tiếp | S | Không có thông báo "người bị đổi quyền cần đăng nhập lại" |
| E3 | Thanh toán toàn hệ thống | `GET /api/admin/payments?status&provider&environment&reconciliationState&refundState&q&page&size≤100`, `…/{id}`, `…/by-reservation/{rid}`, `…/{id}/provider-events` | 🛡 | — | payment; provider-events đã làm sạch | 400 (UUID sai), 404 | Không gọi cổng, không đổi trạng thái | S | — |
| E4 | Hồ sơ tài chính | `GET …/financial-cases`, `…/{caseId}`, `POST …/{caseId}/acknowledge`, `POST …/{caseId}/dispositions` | 🛡 | `disposition` + lý do | case | 409 | Bằng chứng + lý do; SLA 24h/48h là mục tiêu vận hành | S | — |
| E5 | Hoàn tiền | `POST /api/payment/requests/{id}/refund` | 🛡 | `{reason 1..500}` | payment | 409 (D-15, không đủ điều kiện) | Chỉ hoàn **toàn phần**, chỉ VNPay `COMPLETED`; REFUNDED chỉ khi nhà cung cấp xác nhận | S | CR-SCOPE-002 có thể loại VNPay khỏi nghiệm thu |
| E6 | Thiết bị toàn cục | C10 (không có `eventId`) | 🛡 | — | — | — | — | S | — |
| E7 | **Audit Center** | `/api/admin/audit/{events,events/{id},resources/{t}/{id}/timeline,actors/{id}/timeline,correlations/{cid},ingestion-failures,reconciliation/{status,runs,items},replay,export}` + `…/items/{id}/reviews` | 🛡 (kiểm tra lại authority mỗi request, fail-closed) | `from/to`, `domain, action, outcome, actorId, resourceType/Id, scopeEventId, correlationId, sourceService`, `limit≤200`, `cursor` | JSON có `asOf` theo nguồn | 400, 403, 404, 409, 422, **503 (không trả dữ liệu một phần)** | Keyset; ≤31 ngày khi không có bộ lọc đặc hiệu; không lộ token/QR/khóa (PD-15) | **U** (B12, TL chưa chốt) | **Không có UI**; dev cần `VITE_AUDIT_SERVICE_URL`; không có "resolve/close" cho mục đối soát (chỉ review) |
| E8 | Tổng quan Admin liên sự kiện | — | — | — | — | — | — | **X** | B11-D14 "OPTIONAL, chưa làm" → **không có** màn tổng quan số liệu thật |

---

## F. Backend Gaps đăng ký (không sửa backend ở Phase 01)

| Gap | Mô tả | Tác động UX | Phương án UI nếu không có API | Loại |
|---|---|---|---|---|
| GAP-01 | Không có `GET /api/my/reservations` | Không dựng "Đơn đang giữ", mất đơn nếu đóng tab | Chỉ liên kết từ email/checkout; hướng dẫn rõ | Thiếu API |
| GAP-02 | Không có tổng hợp liên sự kiện cho Admin | Admin Center không có "tổng quan" số liệu | Danh sách sự kiện + công cụ tra cứu; **không** vẽ KPI giả | Thiếu API (OPTIONAL B11-D14) |
| GAP-03 | `Ticket` không có tên/địa điểm/banner sự kiện | `MyTickets` N+1 theo từng `eventId` | Giữ, nhưng gom/cache; hoặc chờ API | Thiếu trường |
| GAP-04 | Tách doanh thu thật/mô phỏng (B11-D01) chưa được TL xác nhận | Nhãn doanh thu có thể đổi | Hiển thị `real/simulated/unknown` nhưng ghi "chưa chốt" ở bản thiết kế | Chờ quyết định |
| GAP-05 | Không có API tóm tắt hậu hủy (số hold bị hủy, số payment cần xử lý) | Organizer không thấy hệ quả | Chỉ nhắc quy tắc (PD-03), không số liệu | Thiếu API `[CHƯA XÁC MINH]` |
| GAP-06 | Danh sách công khai không có giá/còn vé | Thẻ sự kiện thiếu thông tin quyết định | Hiển thị trạng thái bán từ `salesStartAt/EndAt` đã có; giá ở trang chi tiết | Thiếu trường |
| GAP-07 | Không có vị trí hàng chờ | Không nói "thứ N" | Chỉ trạng thái entry | Thiếu trường |
| GAP-08 | Không có yêu cầu hoàn tiền của người mua (BRule-024 "24h voluntary") | Chính sách và khả năng thao tác không khớp | Không có nút; mô tả chính sách phải do BA xác nhận | Mâu thuẫn BA ↔ API |
| GAP-09 | Không có thông báo trong ứng dụng | Không có trung tâm thông báo | Không tạo; chỉ trạng thái email cho organizer | Ngoài phạm vi hiện tại |
| GAP-10 | `programDetails`/điều khoản không có trong event | Tab nội dung rỗng/giả | Bỏ tab hoặc dùng `description` (có) | Thiếu trường |
| GAP-11 | Thông điệp lỗi coupon/sale là chuỗi tiếng Anh, FE ánh xạ theo văn bản | Dễ vỡ khi đổi chuỗi | Thêm mã lỗi ổn định (**yêu cầu TL**, không làm ở BATCH-13) | Hợp đồng lỏng |
| GAP-12 | `docs/api/README.md` sai lệch (route không tồn tại) | Dev/QA/UX đọc nhầm | Dùng `ticketing-platform.md`; cần dọn tài liệu | Tài liệu |
| GAP-13 | DTO check-in offline, designations, device session chưa đọc | Không thể đặc tả hi-fi | **Bắt buộc đọc đầu Phase 02** | Việc nghiên cứu còn thiếu |

## G. Phụ thuộc chặn thiết kế chi tiết

1. **TL quyết định B11-D01** (tách doanh thu) trước khi cố định bố cục dashboard doanh thu.
2. **TL chốt hợp đồng B12** trước khi thiết kế màn Audit; AUTH-1..6 là cổng cutover Dev.
3. **TL quyết D-01..D-14 của CR-SCOPE-002** — ảnh hưởng chuỗi VNPay (nên giữ hoặc bỏ khỏi checkout).
4. **B09/B10 nghiệm thu** — trường mới ở waitlist và trạng thái email.
5. **BA làm rõ** chính sách hoàn tiền người mua (GAP-08) để viết đúng nội dung điều khoản.
