# Reliable Event Ticketing - Ticketing Platform API Reference

Base URL `http://localhost:8091`. Swagger UI: `/swagger-ui.html`, OpenAPI: `/api-docs`. Định dạng JSON, thời gian ISO-8601 UTC.

**Xác thực**: 🔓 công khai · 👤 `Authorization: Bearer <JWT>` của **bất kỳ tài khoản** `identity-service` (người mua) · 🔑 JWT có `ROLE_ADMIN` **hoặc** `ROLE_ORGANIZER` (ký hiệu 🔑 trong tài liệu này; ORGANIZER chỉ với **sự kiện của mình**, sự kiện khác trả `404`) · 🛡 chỉ `ROLE_ADMIN` (dùng ở hoàn tiền) · 📟 header `X-Device-Key`. Với 👤, JWT chỉ cho biết *ai* gọi; việc *có sở hữu* đặt chỗ/vé đó hay không do server kiểm tra, và "không phải của bạn" luôn trả `404` (không phải `403`) để không dò được id.

**Lỗi** (mọi endpoint): `{ "timestamp", "status", "error", "message", "code"? }` (`shared/web/error/ErrorResponse.java:11-17`); `code` là mã ổn định khi có (null nếu không), client phân nhánh theo `code`, không theo `message`. Các `code` HTTP ổn định gồm `COUPON_INVALID`, `RATE_LIMITED`, `CHECKIN_REQUEST_CONFLICT`, các mã `OFFLINE_*`/sync (mục Check-in offline) và mã chuyển nhượng/void ở mục vé. Các chuỗi như `ACTIVE_RESERVATION_LIMIT`, `SOLD_OUT`, `EMAIL_NOT_VERIFIED`, `ALREADY_EXISTS` chỉ là lý do trong audit (`AuditRefusals.java`), **không** phải `code` HTTP — đừng phân nhánh theo chúng.

| Status | Khi nào |
|---|---|
| 400 | validation thất bại (`message` nối các lỗi); mã giảm giá không dùng được (`message` nêu lý do); `forceOutcome` khi chưa bật |
| 401 | thiếu/sai/hết hạn JWT |
| 403 | không đủ role; email chưa xác minh khi đặt chỗ; organizer đòi thiết bị toàn cục |
| 404 | không tồn tại **hoặc không thuộc quyền của bạn** (sự kiện của organizer khác, vé của người khác, sự kiện nháp) |
| 409 | hết vé, sự kiện chưa/không mở bán, chuyển trạng thái vé không hợp lệ, vé không chuyển nhượng được, đã ở danh sách chờ, coupon trùng mã, reservation không còn thanh toán được (đã xử lý/hết hạn) |
| 429 | vượt rate limit theo IP (có header `Retry-After`; body `code: "RATE_LIMITED"`, `RateLimitFilter.java:105-110`) hoặc tài khoản đang giữ quá nhiều vé `RESERVED` (không có `code`) |

Mọi response có header `X-Correlation-Id` (gửi header này lên để dùng id của bạn; ≤64 ký tự `A-Za-z0-9._-`). Header cũng được expose cho CORS cùng `Retry-After`.

## Events (module catalog)

| | Endpoint | Auth |
|---|---|---|
| Tạo event | `POST /api/event` | 🔑 |
| Liệt kê công khai | `GET /api/event?q=&category=&page=&size=` | 🔓 |
| Sự kiện tôi quản lý | `GET /api/manage/events?q=&status=&category=&sort=&page=&size=` | 🔑 (ADMIN: tất cả; ORGANIZER: của mình) |
| Chi tiết | `GET /api/event/{eventId}` | 🔓 (chỉ khi `PUBLISHED` và chưa kết thúc; nháp/đã hủy/đã kết thúc: chỉ người quản lý với quyền hiện hành, còn lại `404`) |
| Sửa / xuất bản / hủy | `PATCH /api/event/{eventId}` | 🔑 (đúng chủ) |

`POST /api/event` body: `{ "name": string (≤160 code point), "venue"? (≤200), "description"? (≤4000), "bannerUrl"?, "startsAt": instant (tương lai), "endsAt": instant (> startsAt), "status"?: "DRAFT" | "PUBLISHED" (mặc định PUBLISHED), "category"?: MUSIC | SPORTS | SEMINAR | ARTS | COMMUNITY | OTHER (mặc định OTHER), "salesStartAt"?, "salesEndAt"? (cùng có hoặc cùng không; `salesStartAt < salesEndAt ≤ endsAt`) }` → `201`. `bannerUrl`: HTTPS hợp lệ hoặc `/api/event-images/{uuid}` (≤500); `data:`, `file:`, `ftp:`, `javascript:`, `//host`, HTTP khác bị `400` (`http://localhost` chỉ khi `ticketing.catalog.banner.allow-local-http=true`, mặc định tắt). Server không tải URL. Người tạo là chủ sự kiện (lấy từ JWT, không từ body); **email chủ không lộ trong response**:

```json
{ "eventId": "uuid", "name": "Rock Night", "venue": "Hanoi Arena", "description": "…", "bannerUrl": null,
  "startsAt": "2030-12-01T18:00:00Z", "endsAt": "2030-12-01T23:00:00Z", "status": "PUBLISHED",
  "category": "MUSIC", "salesStartAt": null, "salesEndAt": null, "createdAt": "…", "cancelledAt": null, "cancelReason": null }
```

Response không có `organizerId`/email chủ và không có người hủy. Banner cũ không an toàn (http:, javascript:…) được trả `bannerUrl = null`; giá trị trong DB không bị sửa.

`GET /api/event` chỉ trả sự kiện `PUBLISHED` có `endsAt > now`, sớm nhất trước (`startsAt ASC, id ASC`). Không có `page`/`size`: mảng cũ (tối đa 100). Có `page` (từ 0) và/hoặc `size` (mặc định 20, kẹp tối đa 100): `{ content, page, size, totalElements, totalPages, first, last }`; `page < 0`, `size < 1` hoặc không phải số → `400`; trang vượt cuối → `content=[]` với `totalElements` đúng. `q` (cắt khoảng trắng, không phân biệt hoa thường, khớp tên hoặc địa điểm; `%` `_` `\` là ký tự thường), `category` (đúng tên enum viết hoa, sai → `400`). Điều kiện lọc dùng chung cho dữ liệu và tổng số.

**`minPriceCents` (BATCH-13 WP-BE-08, thêm, nullable `long`):** có trong mỗi phần tử của `GET /api/event` (cả dạng mảng và dạng trang) và trong `GET /api/event/{id}`: giá thấp nhất (`price_cents`) trong các loại vé **còn chỗ** (`issued + reserved < quota`) của sự kiện; `null` khi sự kiện chưa có loại vé hoặc mọi loại đã hết chỗ. Tính bằng **một truy vấn nhóm** cho cả trang (không N+1), chỉ cho các sự kiện đã được phép hiển thị. Các response khác dùng `EventResponse` (tạo/sửa/`/api/manage/events`) trả `null`. Client cũ bỏ qua trường này.

`GET /api/manage/events`: ORGANIZER chỉ thấy sự kiện của mình (so khớp email không phân biệt hoa thường), ADMIN thấy tất cả, mọi trạng thái; sắp xếp theo tham số tùy chọn `sort` (danh sách cho phép: `newest` = vừa tạo trước, **mặc định**; `start` = ngày diễn ra xa nhất trước, là thứ tự cố định cũ; `start_asc` = ngày diễn ra gần nhất trước; giá trị khác → `400`), `id` luôn là khóa phụ; `status` và `q` lọc trước khi phân trang. Không tham số: mảng cũ (không đổi thứ tự). USER `403`, chưa đăng nhập `401`; Identity lỗi → `503` (đóng an toàn).

`PATCH /api/event/{eventId}`: mọi trường tùy chọn, chỉ phần gửi lên đổi. Đổi trạng thái hợp lệ: `DRAFT → PUBLISHED | CANCELLED`, `PUBLISHED → CANCELLED`, còn lại `409`; `status=CANCELLED` bắt buộc `cancelReason` (1..500 code point, sai → `400`); hủy lần hai là no-op (giữ nguyên `cancelledAt`/`cancelReason`/người hủy). Khi đã có bất kỳ vé nào (mọi trạng thái) `startsAt`/`endsAt` bị khóa (`409`; gửi lại đúng thời điểm cũ ở bất kỳ định dạng nào không phải thay đổi). Sự kiện đã `CANCELLED`, `COMPLETED` hoặc đã kết thúc (kể cả nháp) không sửa/xuất bản/hủy/thêm loại vé được (`409`). Lịch bán: `salesStartAt` và `salesEndAt` phải gửi cùng nhau (thiếu một mốc → `400`); `clearSalesSchedule=true` xóa lịch (không kèm mốc mới). Thời điểm làm tròn xuống micro giây. Lỗi dữ liệu → `400`, vi phạm quy tắc trạng thái → `409`, sự kiện không thuộc về bạn → `404`.

### Ảnh bìa

`POST /api/manage/event-images` (multipart `file`, ADMIN/ORGANIZER) → `201 Created` (header `Location` = url) `{ "url": "/api/event-images/{uuid}", "thumbnailUrl": "…?variant=thumbnail" }`; chỉ PNG/JPEG giải mã được, ≤5 MiB (vượt → `413` `ErrorResponse`), ≤20.000.000 pixel; ảnh được chuẩn hóa JPEG (banner ≤1600×900, thumbnail ≤480×270) và lưu trong object storage riêng tư. `GET /api/event-images/{uuid}[?variant=thumbnail|banner]` công khai, `X-Content-Type-Options: nosniff`, cache bất biến; id lạ → `404`; storage lỗi → `503`.

## Ticket types

| | Endpoint | Auth |
|---|---|---|
| Tạo | `POST /api/event/{eventId}/ticket-types` | 🔑 |
| Liệt kê | `GET /api/event/{eventId}/ticket-types` | 🔓 |
| Điều chỉnh quota (thêm slot) | `PATCH /api/event/{eventId}/ticket-types/{ticketTypeId}/quota` `{quota, expectedQuota, reason?≤250}` → `200` TicketTypeResponse | 🔑 (ADMIN/ORGANIZER quản lý sự kiện). `400` số không nguyên/<1/ngắn hơn gói; `409` `QUOTA_CHANGED` (expectedQuota đã cũ), `QUOTA_BELOW_COMMITTED` (thấp hơn đã phát hành + đang giữ), hoặc sự kiện đã hủy/kết thúc; không đổi gì thì không ghi audit. Audit `TICKET_TYPE_QUOTA_CHANGED` (before/after quota, reason). Người trong danh sách chờ được job 30 giây mời theo thứ tự. |

Body: `{ "name" (≤120 code point), "priceCents": **bắt buộc**, số nguyên 0..floor((2^53−1)/10), thiếu/âm/thập phân/chuỗi → `400`, "quota": ≥1, "validFrom", "validUntil", "maxEntries"?: 1..50, "bundleSize"?: 1..20 }` — `validUntil > validFrom` (nếu không `400`), `bundleSize ≤ quota`, giá trị ngoài miền bị `400` (không clamp); `validFrom/validUntil` là khung check-in, được ký cố định vào QR của mọi vé thuộc loại này; `maxEntries` = số lượt vào mỗi vé (ký vào QR, claim `me`); `bundleSize` = số vé bán chung một đơn vị giá. **`priceCents` đếm theo 1/100 đồng** (VNPay): vé 50.000 ₫ = `5000000`. Chỉ chủ sự kiện/ADMIN tạo được (`404` nếu không; USER `403`; chưa đăng nhập `401`); sự kiện đã hủy/hoàn tất/đã kết thúc → `409`. `201`:

```json
{ "ticketTypeId": "uuid", "eventId": "uuid", "name": "GA", "priceCents": 100000,
  "quota": 5, "issuedCount": 0, "remaining": 5, "validFrom": "…", "validUntil": "…",
  "maxEntries": 1, "bundleSize": 1 }
```

`remaining` = quota − đã bán − **đang giữ chỗ** (số thực sự đặt được ngay). Loại vé của sự kiện nháp chỉ người quản lý xem được.

### `GET /api/ticket-types/{ticketTypeId}/quote?quantity=1..10&coupon=CODE` 🔓

Báo giá chỉ đọc (không giữ chỗ): `{ unitPriceCents, ticketCount, grossCents, discountCents, totalCents, couponCode }`. Mã sai/hết hạn/hết lượt/không áp dụng → `400` kèm lý do **và `code: "COUPON_INVALID"`** (BATCH-13: client phân nhánh theo `code`, không theo `message`; `message` vẫn là `Coupon cannot be used: <lý do>`; cùng mã cho `POST …/reservations`). Sự kiện không `PUBLISHED` hoặc đã kết thúc → `404` (không lộ giá/mã của nháp, sự kiện đã hủy hay đã diễn ra). Dùng cùng `PriceCalculator` với đặt chỗ nên số hiển thị đúng bằng số bị tính.

## Đặt chỗ và vé

### `POST /api/ticket-types/{ticketTypeId}/reservations` 👤

Body: `{ "quantity": 1..10, "holderName": string, "holderEmail": email, "couponCode"?: string }` → `201`. `quantity` là số **đơn vị** (loại vé bundle cho `quantity × bundleSize` vé). Cần **email đã xác minh** (`403` nếu chưa). Chỉ đặt được cho sự kiện `PUBLISHED` chưa kết thúc (`409`). Khi đang có người trong danh sách chờ vừa với số vé trống, người mua thường nhận `409` (quota thuộc về hàng đợi). Vé được **gắn với tài khoản đang đăng nhập** (`ownerEmail` = `sub` của JWT, chữ thường); mọi `ownerEmail` trong body bị bỏ qua. `holderName`/`holderEmail` chỉ là người dùng vé/nơi nhận email và có thể khác chủ tài khoản (tặng vé). Giới hạn: 10 request/phút/IP và tối đa 10 vé `RESERVED` cùng lúc cho mỗi **tài khoản** — vượt thì `429`:

```json
{ "reservationId": "uuid", "totalCents": 2500000, "discountCents": 2500000,
  "tickets": [ { "ticketId": "uuid", "status": "RESERVED", "reservationId": "uuid",
                 "reservationExpiresAt": "…", "issuedAt": null, "qrPayload": null, "…": "…" } ] }
```

Giữ quota đến `reservationExpiresAt`. `409` nếu vượt phần còn lại.

Thứ tự kiểm tra: `401` → `403` → `404` (không có loại vé/sự kiện) → `409` (sự kiện chưa/không mở bán, đã kết thúc, nháp, đã hủy) → `429` (vượt trần tài khoản) → `409` (hết vé) → `409` (ưu tiên danh sách chờ) → `400` (mã giảm giá). Trần là **10 vé vật lý `RESERVED`** của tài khoản (không phải 10 đơn hay 10 bundle; `quantity × bundleSize`), tính cả vé giữ của sự kiện đã hủy cho tới khi thật sự được nhả. Chờ khoá quá `ticketing.reservation.lock-timeout-ms` (mặc định 5000 ms) → `503` + `Retry-After`, giao dịch rollback hoàn toàn. Giá phân bổ theo **toàn bộ vé của đơn** (PD-16): đơn giá 10001, bundle 2, 2 đơn vị → `[5001, 5001, 5000, 5000]`.

### `GET /api/reservations/{reservationId}` 👤

Chỉ **chủ đơn** (không có ngoại lệ cho ADMIN); đơn không tồn tại hoặc của người khác → `404`. Chủ chưa xác minh email vẫn đọc được đơn của mình. Trả `{ reservationId, eventId, ticketTypeId, status, physicalTicketCount, quantity, totalCents, expiresAt, serverTime, paymentStatus, canCancel, canPay }`; `status` ∈ `HELD | PAYMENT_PENDING | AWAITING_ISSUANCE | REFUND_REQUIRED_UNRELEASED | EXPIRED_UNRELEASED | CANCELLED | FULFILLED`. `totalCents` = tổng giá các vé đã lưu; `quantity` là `null` khi không suy ra chắc chắn; giá gốc/giảm giá không được lưu nên không trả. `canCancel`/`canPay` chỉ mang tính gợi ý. Client đếm ngược theo `serverTime`/`expiresAt`, không theo đồng hồ máy.

### `POST /api/reservations/{reservationId}/cancel` 👤

Chủ đơn huỷ giữ chỗ chưa thanh toán → `204` (cũng `204` khi lặp lại sau khi đơn đã được nhả mà chưa từng phát hành). `404` nếu không phải đơn của bạn (kiểm tra sở hữu trước mọi thành công idempotent); `409` nếu có thanh toán `PENDING`/`COMPLETED` bảo vệ đơn hoặc đơn đã phát hành; `503` khi chờ khoá quá hạn. Hết hạn giữ chỗ: `now >= reservationExpiresAt`.

### `GET /api/ticket/{ticketId}` 👤

Chỉ chủ vé hoặc ADMIN; người khác nhận `404` như vé không tồn tại. Vé tạo trước khi có tài khoản (không có `ownerEmail`) chỉ ADMIN đọc được.

Trả `Ticket`: `ticketId, ticketTypeId, eventId, ownerEmail, holderName, holderEmail, status, statusReason, reservationId, reservationExpiresAt, issuedAt, validFrom, validUntil, qrPayload, source (PURCHASE|GUEST|TRANSFER), maxEntries, transferCount, priceCents`. `qrPayload` chỉ có khi `status = ISSUED` **và** `canDisplayQr = true` (không có khi sự kiện đã hủy hoặc vé đang được bảo vệ hoàn tiền); `statusReason` được trung hòa (không lộ email người nhận/người dùng khác).

Trường bổ sung (BATCH-06, chỉ thêm, do server tính — client không tự suy luận từ trạng thái): `canDisplayQr, canTransfer, canResend, canVoid, unavailableReasonCode (NOT_ISSUED | TRANSFERRED | CANCELLED | VOIDED | REFUNDED | EVENT_CANCELLED | REFUND_IN_PROGRESS | ALREADY_USED | USAGE_UNCERTAIN | TRANSFER_CLOSED | TRANSFER_LIMIT | TRANSFERS_DISABLED), transferDeadline, remainingTransfers, financialProtection, nonFinancial, rootTicketId, transferredFrom`. Các cờ chỉ mang tính tư vấn; mọi thao tác đều kiểm tra lại trong khóa. Lỗi `409` của chuyển nhượng/void/resend có thêm trường `code` ổn định (ngoài `message`), thêm `MANUAL_REFUNDED_NOT_ALLOWED`, `SELF_TRANSFER`; chuyển trạng thái sai trả `ILLEGAL_STATUS_TRANSITION`.

`status`: `RESERVED` → `ISSUED` | `CANCELLED`; `ISSUED` → `VOID` | `REFUNDED` | `TRANSFERRED`.

### `POST /api/ticket/{ticketId}/transfer` 👤

Body `{ "toEmail": email, "holderName"?: string }`. Chủ vé chuyển cho tài khoản khác: vé này → `TRANSFERRED` (QR chết ngay tại cổng), người nhận có **vé mới** (id mới, QR mới, email gửi cho họ). Trả `{ oldTicketId, newTicketId, toEmail }` — **không trả QR mới**. `409` nếu vé không `ISSUED`, đã chuyển đủ số lần, đã/đúng hạn chót chuyển nhượng (`startsAt − cutoff`, so sánh chặt), sự kiện đã hủy, đã quét vào (`ALREADY_USED`), chưa thể chứng minh chưa dùng (`USAGE_UNCERTAIN`), đang hoàn tiền, hoặc người nhận là chính bạn; người khác gọi → `404`. 5 request/phút/IP. Chi tiết cơ chế: [business-flows.md](../system/business-flows.md#4-thu-hồi-thiết-bị-void-vé-chuyển-nhượng).

### `GET /api/my/tickets` 👤

Vé của chính bạn, **mới nhất trước** (sắp xếp cố định phía server). Phân trang Spring: `?page=0&size=20`, trả `Page<Ticket>`.

**`event` (BATCH-13, thêm, nullable):** mỗi vé có thể kèm `event: { eventId, name, venue, startsAt, endsAt, status, bannerUrl, cancelledAt }` — có cho **mọi trạng thái sự kiện** (đang bán, đã kết thúc, đã hủy), khác `GET /api/event/{id}` (404 khi đã kết thúc/hủy). Chỉ gồm sự kiện của chính các vé của bạn, nạp bằng **một truy vấn cho cả trang**; không có email organizer hay lý do hủy. `bannerUrl` đã lọc URL không an toàn (có thể `null`). Trường `event` vắng/`null` nếu sự kiện không còn tồn tại. Cũng có ở `GET /api/ticket/{ticketId}` (chủ vé hoặc ADMIN). Client cũ bỏ qua trường này. Kích thước trang tối đa do Spring Data Web mặc định (2000) — chưa cấu hình riêng.

### `POST /api/ticket/{ticketId}/resend` 👤

Gửi lại email vé (kèm ảnh QR) tới `holderEmail`. Chỉ chủ vé hoặc ADMIN (người khác `404`); vé không ở `ISSUED`, sự kiện đã hủy hoặc đang hoàn tiền → `409` (kèm `code`). Trả `202` (email được gửi bất đồng bộ qua Kafka, topic `ticket-resend-requested`). Giới hạn 5 request/phút/IP.

### `PATCH /api/ticket/{ticketId}/status` 🔑

Body `{ "status": "VOID", "reason": string (1..500, bắt buộc) }`. **`REFUNDED` không còn đặt thủ công được** (→ `409 MANUAL_REFUNDED_NOT_ALLOWED`; nó chỉ là hệ quả của hoàn tiền đã được nhà cung cấp xác nhận); `TRANSFERRED` chỉ qua chuyển nhượng. Chỉ hợp lệ từ `ISSUED`, ngược lại `409`; vé đã có lượt vào `ACCEPTED` → `409 ALREADY_USED`, không chứng minh được chưa dùng (thiết bị offline) → `409 USAGE_UNCERTAIN`, đang có yêu cầu hoàn tiền → `409 REFUND_IN_PROGRESS`; người thực hiện được ghi vào `statusReason`; vé của sự kiện không thuộc quyền bạn → `404`. Phát `ticket-voided` (kèm người giữ vé → họ nhận email).

### `GET /api/event/{eventId}/tickets` 🔑

Phân trang Spring (`?page=0&size=20`), trả `Page<Ticket>` **với `qrPayload = null`** (QR là của người giữ vé).

## Danh sách chờ

| | Endpoint | Auth |
|---|---|---|
| Vào hàng đợi | `POST /api/ticket-types/{id}/waitlist` `{quantity 1..10, holderName, holderEmail}` | 👤 (email đã xác minh) — `403` nếu chưa xác minh; `400` nếu `quantity × bundleSize` > 10 vé vật lý (BATCH-09, AC-WLT-01-03); `409` nếu đã có entry sống cùng loại vé, đã đủ 5 entry sống, hoặc đang còn vé |
| Của tôi | `GET /api/my/waitlist` | 👤 — tối đa 50 entry mới nhất trước; mỗi phần tử có `entryId, ticketTypeId, quantity, status, reservationId, failureReason, offeredAt, createdAt` và (BATCH-09, additive) `eventName` (tên sự kiện của loại vé) cùng `offerExpiresAt` (hạn giữ chỗ thật của offer; chỉ có giá trị khi `status=OFFERED` và hold còn `RESERVED`, ngược lại `null`). Không có `position`. Phản hồi của `POST`/`DELETE` waitlist vẫn trả `eventName`/`offerExpiresAt` = `null`. Chỉ thấy entry của chính mình; chưa đăng nhập → `401`. Đọc bằng một câu truy vấn (không N+1). |
| Rời / từ chối lời mời | `DELETE /api/waitlist/{entryId}` | 👤 |

Từ chối lời mời mà đơn đang được thanh toán bảo vệ → `409` và mục vẫn `OFFERED` (không bị huỷ âm thầm). Một tài khoản đang chạm trần giữ chỗ **không bị loại khỏi hàng đợi**: lượt phát lời mời được thử lại ở chu kỳ sau.

Entry: `{ entryId, ticketTypeId, quantity, status: WAITING|OFFERED|CONVERTED|EXPIRED|CANCELLED, reservationId, failureReason, offeredAt, createdAt }`. `409` nếu vé đang còn (hãy đặt chỗ), đã ở trong hàng, hoặc quá 5 hàng đợi. `OFFERED` có `reservationId` — đưa người dùng tới `/checkout/{reservationId}`. 10 request/phút/IP.

## Quản lý (ORGANIZER / ADMIN, đúng chủ sự kiện) — `/api/manage/events/{eventId}/…`

| | Endpoint |
|---|---|
| Tạo / liệt kê coupon | `POST|GET …/coupons` |
| Bật/tắt coupon | `PATCH …/coupons/{couponId}` `{active}` |
| Khách mời | `POST …/guests` |
| Trạng thái gửi email | `GET …/notifications` |
| Báo cáo | `GET …/report`, `GET …/attendees.csv`, `GET …/payments.csv` |

- **Coupon** response `CouponResponse` (`CouponRequests.java:34-35`): `couponId, eventId, code, type, value, ticketTypeId, maxRedemptions, redeemedCount, validFrom, validUntil, active`. Body tạo: `{ code (3-40 ký tự A-Z0-9_-), type: PERCENT|FIXED, value (PERCENT 1..100; FIXED = cents/đơn vị vé), ticketTypeId?, maxRedemptions?, validFrom?, validUntil? }`. `409` nếu trùng mã trong sự kiện. Lượt dùng tính **mỗi reservation** và trả lại khi reservation bị hủy. Cửa sổ hiệu lực là nửa mở **`[validFrom, validUntil)`** (BATCH-09): đúng tại `validUntil` mã đã hết hạn (`400 "this coupon has expired"` ở báo giá/đặt chỗ). Lượt dùng không được trả lại khi vé đã `ISSUED` rồi mới hoàn tiền (AC-CPN-03-05). Sự kiện audit: `RESERVATION_CREATED` (`coupon_applied`, `discount_cents`) và `RESERVATION_EXPIRED_OR_CANCELLED`; mã coupon thô không bao giờ được ghi vào audit. Từ BATCH-09 cả hai sự kiện mang thêm `metadata.coupon_id` (UUID của coupon, không phải mã) khi reservation dùng coupon; reservation không coupon và các sự kiện đã lưu trước đó không có khóa này (tương thích ngược).
- **Khách mời** (header tuỳ chọn `Idempotency-Key`: 1–64 ký tự `A-Za-z0-9_.:-`, sai định dạng → `400`; cùng key + cùng nội dung → `201` trả lại đúng các vé đã phát, không tốn quota, không ghi audit lần hai; cùng key + nội dung khác → `409`; yêu cầu bị từ chối nhả key để thử lại được) body: `{ ticketTypeId, guests: [{ name, email }] (1..200) }` → `201` danh sách vé (**không kèm QR**). Tất cả hoặc không (quota không đủ → `409`). Cho cả sự kiện nháp, không cho sự kiện đã hủy/kết thúc.
- **Trạng thái gửi email** `GET …/notifications?status=PENDING|SENT|FAILED|UNKNOWN|SKIPPED&type=TICKET_ISSUED|TICKET_RESEND|TICKET_VOIDED|WAITLIST_OFFERED|EVENT_CANCELLED&page=0&size=20 (≤100)` — ADMIN hoặc ORGANIZER đúng chủ sự kiện (khác → `403/404`, chưa đăng nhập `401`, tham số sai `400`). `200 { items: [{ deliveryId, type, recipient (đã che: "n***@g***.com"), status, attempts, nextAttemptAt (chỉ khi PENDING), lastErrorCode, ticketId, createdAt, sentAt }], page, size, total }`. **`SENT` = nhà cung cấp mail đã nhận yêu cầu gửi, không đảm bảo đã vào hộp thư.** `UNKNOWN` = không xác định được kết quả sau khi hết lần thử. `SKIPPED` = không còn phù hợp lúc gửi (vé không còn `ISSUED`, sự kiện đã hủy, token hết hạn, người nhận không được phép). Không trả nội dung email, payload, QR hay lỗi chi tiết.
- **Báo cáo** `…/report` (BATCH-11, chỉ thêm trường — trường cũ giữ nguyên nghĩa; định nghĩa đầy đủ ở [docs/design/batch-11/02-Metric-Dictionary.md](../design/batch-11/02-Metric-Dictionary.md)): `{ eventId, name, generatedAt (as-of), currency: "VND", ticketTypes: [{ ticketTypeId, name, priceCents, quota, issued, reserved, remaining, refunded, voided, guests, checkedIn, revenueCents }], totals: { ticketsIssued, guestTickets, refunded, voided, checkedIn, noShow, collectedCents, refundedCents, netRevenueCents, couponDiscountCents, eligibleNow, attendedEligible, grossSalesCents, refundRequiredCents, refundRequiredCount }, payments: [{ provider, environment, revenueClass: REAL|SIMULATED|NO_MONEY|UNKNOWN, status, count, amountCents, grossCents, discountCents }], revenue: { realNetCents, simulatedNetCents, unknownNetCents } }`. `collectedCents` = payment COMPLETED + REFUND_REQUIRED + REFUNDED (lịch sử thu, không bị viết lại khi hoàn); `refundedCents` = chỉ REFUNDED (provider đã xác nhận); `refundRequiredCents` = nghĩa vụ hoàn chưa xác nhận (không tính là đã hoàn); `netRevenueCents` = collected − refunded; `grossSales − couponDiscount = collected`. `revenue` tách tiền thật/mô phỏng (D-05 b): MOCK và VNPAY_SANDBOX là `SIMULATED`, không bao giờ cộng vào `realNetCents`. `noShow` = `eligibleNow − attendedEligible` (chỉ vé hiện `ISSUED`); `checkedIn` đếm vé từng được vào dù sau đó bị void/hoàn. CSV: `text/csv; charset=UTF-8`, có BOM, ô bắt đầu (sau khoảng trắng đầu) bằng `= + - @` được thêm `'`.
- **Bảng điều khiển nhà tổ chức** `GET /api/manage/dashboard?days=7|30|90&timezone=Asia/Ho_Chi_Minh` — chỉ đọc, ADMIN hoặc ORGANIZER (khác → `401/403`, `days` ngoài 7/30/90 hoặc timezone sai → `400`). **Phạm vi**: ADMIN thấy mọi sự kiện (`scope: "ALL"`), ORGANIZER chỉ thấy sự kiện có `organizer_id` = email của mình (`scope: "OWN"`), lọc ngay trong SQL nên số liệu gộp không bao giờ chứa sự kiện người gọi không mở được. Trả về: `{ generatedAt, scope, timezone, currency, days, from, until, events: { total, draft, upcoming, live, ended, cancelled }, totals / previousTotals: { ticketsSold, freeTickets, collectedCents, refundedCents, netCents } (cửa sổ `days` và cửa sổ liền trước cùng độ dài), revenue: { realNetCents, simulatedNetCents, unknownNetCents } (ròng trong cửa sổ, tiền thật và mô phỏng không cộng chung), attendance: { endedEvents, eligible, attended } (chỉ các sự kiện đã kết thúc), daily: [{ date, ticketsSold, freeTickets, revenueCents, refundedCents, netCents }] (đủ `days` ngày, ngày trống = 0), topEvents: [{ eventId, name, ticketsSold, netCents }] (tối đa 5, doanh thu ròng trong cửa sổ), attention: [{ kind, severity: HIGH|MEDIUM|INFO, eventId, eventName, startsAt, count, ticketType, quota, remaining }] (tối đa 20, gấp trước rồi theo ngày diễn ra), eventRows: [{ eventId, name, status, phase: LIVE|UPCOMING|DRAFT|ENDED|CANCELLED, startsAt, endsAt, ticketTypes, quota, issued, reserved, activeDevices, netRevenueCents }] (tối đa `eventRowsLimit` = 50; LIVE trước, rồi UPCOMING gần nhất, DRAFT, rồi ENDED/CANCELLED mới nhất; `netRevenueCents` là tổng từ trước đến nay, cùng định nghĩa với `report`) }`. `attention.kind`: `NO_TICKET_TYPES` (chưa có loại vé), `DRAFT_STARTING_SOON` (nháp, bắt đầu trong 7 ngày), `NO_ACTIVE_DEVICE` (đang diễn ra, hoặc có loại vé và bắt đầu trong 7 ngày, mà không có thiết bị ACTIVE của sự kiện hay thiết bị dùng chung), `REFUND_REQUIRED` (`count` khoản đang nợ hoàn), `EMAIL_FAILED` (`count` thông báo FAILED/UNKNOWN, chỉ sự kiện chưa kết thúc), `LOW_STOCK` (loại vé còn ≤10% hạn mức), `SOLD_OUT`, `LIVE_NOW`. Cách tính tiền theo ngày giống `analytics` ở dòng trên (thu theo ngày xác nhận thanh toán, hoàn theo ngày hoàn xác nhận, theo múi giờ người xem).
- **Analytics theo ngày** `GET /api/manage/events/{eventId}/analytics?days=7|30|90&timezone=Asia/Ho_Chi_Minh&compare=false` — ADMIN hoặc ORGANIZER đúng chủ sự kiện (khác → `403/404`, `days` ngoài 7/30/90 hoặc timezone sai → `400`): `{ views (tổng), timezone, currency, asOf, from, until, daily: [{ date, views, ticketsSold (vé trả tiền), freeTickets, revenueCents (thu theo ngày xác nhận), refundedCents (theo ngày hoàn xác nhận), netCents }], totals: { views, ticketsSold, freeTickets, collectedCents, refundedCents, netCents }, previousTotals (chỉ khi compare=true: cửa sổ liền trước cùng độ dài) }`. Ngày theo múi giờ người xem, đủ `days` ngày, ngày trống = 0, tăng dần. `views` theo ngày chỉ gồm lượt có `viewId` (từ V29).
- **Ghi lượt xem** `POST /api/event/{eventId}/views` (công khai, `204`) body tuỳ chọn `{ "viewId": "uuid" }`: cùng `viewId` gọi lại không tính thêm; reload dùng viewId mới. Thiếu body/viewId (client cũ) vẫn tính 1 lượt vào tổng nhưng không khử trùng được. Sự kiện không tồn tại / chưa công bố / đã kết thúc → `404` (trước BATCH-11 là `204` im lặng, không tăng); `eventId` hoặc `viewId` không phải UUID → `400`.
- `GET /api/manage/events` liệt kê sự kiện bạn quản lý (ở mục Events).

## Thanh toán (module payment: mock hoặc VNPay)

### `POST /api/payment/requests` 👤

Body: `{ "reservationId": uuid, "forceOutcome"?: "COMPLETED" | "FAILED" }`. **Không có số tiền**: server tính = tổng giá (đã chốt lúc đặt chỗ, sau coupon) của các vé còn `RESERVED`, và trả lại trong `amountCents`; trường lạ như `amountCents` trong body bị bỏ qua. Chỉ **chủ reservation** gọi được — cả khi gọi lại để lấy kết quả cũ; người khác nhận `404`. Reservation không tồn tại → `404`; đã `ISSUED`/`CANCELLED` hoặc đã hết hạn (kể cả khi job quét chưa chạy) → `409`. `201`:

```json
{ "paymentRequestId": "uuid", "reservationId": "uuid", "amountCents": 2500000, "status": "COMPLETED",
  "createdAt": "…", "completedAt": "…", "provider": "MOCK", "txnRef": null, "paymentUrl": null, "failureReason": null }
```

- `status`: `PENDING`, `COMPLETED`, `FAILED`, `REFUND_REQUIRED`, `REFUNDED`. `provider`: `MOCK`, `VNPAY` hoặc `FREE` (đơn 0 đồng, hoàn tất ngay không qua cổng).
- **Idempotent theo `reservationId`**: gọi lại trả kết quả cũ, không tính tiền lần hai.
- Phản hồi chỉ để UI hiển thị; vé chuyển `ISSUED`/`CANCELLED` sau khi event `payment-completed/failed` được catalog xử lý (bất đồng bộ; bình thường vài giây, khi mở bán dồn dập đo được tới khoảng 10 giây — xem `docs/qa/batch-14/`) — hãy poll `GET /api/ticket/{id}`.
- **Chế độ `mock`**: kết quả có ngay trong response. `forceOutcome` chỉ dùng được khi `ticketing.payment.allow-force-outcome=true` (demo), ngược lại `400`; bỏ trống thì theo tỉ lệ `ticketing.payment.success-rate`.
- **Chế độ `vnpay`**: trả `status: "PENDING"`, `provider: "VNPAY"`, `txnRef` và `paymentUrl` (link trang thanh toán VNPay, đã ký, hết hạn cùng reservation) — frontend chuyển hướng người mua tới đó. Gọi lại khi payment còn mở trả **cùng một** link; `forceOutcome` bị `400`.
- Rate limit 20 request/phút/IP.

### `GET /api/payment/capabilities` 👤
Phương thức thanh toán **dành cho người gọi hiện tại**: `{ "methods": [{ "code": "VNPAY"|"MOCK", "environment": "VNPAY_SANDBOX"|"VNPAY_PRODUCTION"|"MOCK_SIMULATED", "purpose": "CUSTOMER"|"TEST" }] }`, VNPAY luôn đứng trước. MOCK chỉ xuất hiện khi MOCK bật và (checkout khách hàng mở hoặc email người gọi nằm trong `authorized-accounts`). FREE không bao giờ do client chọn. Response còn có `freeOrdersSupported` (boolean, `PaymentCapabilitiesResponse.java:7`) cho luồng đơn 0 đồng.

`POST /api/payment/requests` nhận thêm trường tùy chọn `method` (`VNPAY` | `MOCK`; giá trị khác → `400`). Mặc định VNPAY, nếu không khả dụng thì MOCK khi người gọi được phép. MOCK không được phép → `403`; VNPay chưa bật khởi tạo hoặc số tiền ngoài giới hạn giao thức VNPay → `409`; gọi lại với `method` khác payment đã tồn tại → `409` (payment cũ không bị đổi nhà cung cấp); tổng bằng 0 → tự động FREE với mọi `method`. `forceOutcome` bị `400` khi không được bật; môi trường production tắt MOCK và `forceOutcome`.

### Trạng thái buyer (`statusDetail`)
`status` giữ nguyên (`PENDING|COMPLETED|FAILED|REFUND_REQUIRED|REFUNDED`); `statusDetail` ∈ `AWAITING_PAYMENT | UNDER_REVIEW | PAID | FAILED | REFUND_PENDING | REFUND_PROCESSING | REFUNDED` là nguồn duy nhất để hiển thị. Hết hạn/callback thiếu/không tìm thấy/timeout **không bao giờ** thành `FAILED` (D-01); tham số return của trình duyệt không phải xác nhận thanh toán.

### Refund bắt buộc có lý do
`POST …/refund` nhận body `{ "reason": "…" }`, bắt buộc, sau trim 1..500 ký tự, nếu không `400`. Refund tự nguyện bị `409` khi không xác lập được việc sử dụng vé (D-15): có thiết bị được chỉ định cho sự kiện (BRule-012) khi cửa soát vé đã mở nên quét offline có thể chưa về server; thu hồi thiết bị, hết cửa sổ hay thời gian trôi qua không chứng minh đã đồng bộ. Không dùng ngưỡng thời gian im lặng. Refund còn bị `409` ("disabled") khi `ticketing.payment.vnpay.refund-enabled=false` (mặc định). Trạng thái refund: `NONE|CLAIMED|SUBMITTING|UNCONFIRMED|CONFIRMED|REJECTED`.

### API quản trị tài chính 🛡
`GET /api/admin/payments` (lọc `status, provider, environment, reconciliationState, refundState, q`; `page`, `size` ≤ 100), `GET /api/admin/payments/{id}/provider-events` (sự kiện đã làm sạch), `GET /api/admin/payments/{id}/financial-cases`, `GET /api/admin/payments/financial-cases` (lọc `state, type, severity, overdue`), `GET …/financial-cases/{caseId}` (case + lịch sử + payment), `POST …/financial-cases/{caseId}/acknowledge` (`{reason?}`), `POST …/financial-cases/{caseId}/dispositions` (`{action, reason, evidenceType?, evidenceReference?}`; `action` ∈ `RECORD_ACTION | RECHECK_PROVIDER | NON_FINANCIAL_CLOSE | EXTERNAL_REFUND_RECORDED`). `AdminPaymentResponse` (`AdminPaymentResponse.java:9-14`): `paymentRequestId, reservationId, amountCents, status, statusDetail, createdAt, completedAt, provider, providerEnvironment, txnRef, providerTxnNo, failureReason, reconciliationState, nextQueryAt, lastQueryAt, unresolvedSince, queryAttempts, lastQueryOutcome, refundState, refundKind, refundReason, refundRequestedBy, refundRequestedAt, refundedAt`. `GET …/financial-cases/{caseId}` trả `CaseDetail { financialCase, dispositions, payment }` (`AdminPaymentController.java:51-52`). Lịch sử xử lý chỉ ghi thêm; không có endpoint ép payment sang `FAILED`; `EXTERNAL_REFUND_RECORDED` cần bằng chứng và không ghi `REFUNDED`.

### `GET /api/payment/requests/by-reservation/{reservationId}` 👤
Trạng thái payment của một reservation (chỉ chủ reservation; người khác `404`). Chỉ khi bật VNPay, ngược lại `404`.

### `POST /api/payment/vnpay/sync/{txnRef}` 👤
Khi người mua quay về từ VNPay, server hỏi lại VNPay bằng `querydr` có chữ ký và trả trạng thái hiện tại. Nếu VNPay chưa phản hồi, trạng thái được giữ nguyên. Đơn đóng vì hết hạn vẫn được kiểm tra trong 30 phút đầu. Chỉ chủ payment.

### `GET /api/payment/vnpay/ipn` 🔓
Callback server→server của VNPay (**công khai vì VNPay không có JWT — xác thực bằng chữ ký HMAC-SHA512**). Với callback xử lý được, trả HTTP 200 với `{"RspCode","Message"}`: `00` thành công, `01` không có đơn, `02` đã xử lý (gửi lặp), `04` sai số tiền, `97` sai chữ ký. Thành công chỉ khi cả `vnp_ResponseCode` và `vnp_TransactionStatus` đều `00`. Nếu không lưu được settlement hoặc outbox, request trả non-2xx để VNPay gửi lại; hệ thống không báo thành công trước khi lưu hoàn tất. URL này phải là địa chỉ HTTPS công khai, đăng ký trong cổng merchant của VNPay.

### `POST /api/payment/requests/{paymentRequestId}/refund` 🛡
Chỉ ADMIN. Khi VNPay xác nhận hoàn tiền toàn phần cho payment VNPay `COMPLETED`, payment và vé đã phát hành chuyển `REFUNDED` trong cùng giao dịch, hoặc hệ thống hủy giữ chỗ cho vé chưa phát hành. Sau đó outbox phát `payment-refunded`. API trả `409` nếu payment không đủ điều kiện hoặc phản hồi VNPay chưa xác nhận hoàn tiền. Trong 20 giây đầu kể từ khi gửi yêu cầu, lần gọi lại báo đang chờ. Sau đó lần gọi lại tra cứu xác nhận của VNPay.

### `GET /api/admin/payments/by-reservation/{reservationId}` 🛡

Chỉ ADMIN: tra cứu payment của bất kỳ tài khoản nào bằng reservation UUID. Trả `PaymentRequestResponse` như API tạo payment, không gọi gateway hoặc thay đổi trạng thái. Không phụ thuộc bật online payment; hỗ trợ các payment VNPay/FREE/MOCK đã được lưu. API buyer ở trên vẫn chỉ cho chủ reservation.

### `GET /api/admin/payments/{paymentRequestId}` 🛡

Chỉ ADMIN: tra cứu toàn hệ thống bằng payment UUID, cùng response và phạm vi provider như endpoint trên. Với cả hai API quản trị: anonymous `401`, USER/ORGANIZER `403`, UUID sai `400`, không có payment `404`. Màn quản trị cần triển khai cùng backend có `AdminPaymentController`.

## Thiết bị check-in (module checkin)

### `POST /api/checkin/devices` 🔑

Body `{ "label": string, "eventId"?: uuid|null }` → `201`. ORGANIZER **bắt buộc** `eventId` của sự kiện mình (thiếu → `403`, sự kiện của người khác → `404`); chỉ ADMIN được tạo thiết bị dùng cho mọi sự kiện:

```json
{ "deviceId": "uuid", "label": "Gate A", "eventId": null, "apiKey": "…" }
```

`apiKey` chỉ xuất hiện **một lần**; server chỉ lưu SHA-256. Nếu có `eventId`, thiết bị chỉ được check-in vé của sự kiện đó (vé sự kiện khác trả `WRONG_EVENT`).

### `GET /api/checkin/devices?eventId=` 🔑

Thiết bị của một sự kiện (`[{ deviceId, label, eventId, status, createdAt, revokedAt, lastSeenAt }]`; không bao giờ có key). Bỏ `eventId` = tất cả thiết bị — chỉ ADMIN (`403` cho organizer).

### `PATCH /api/checkin/devices/{deviceId}/revoke` 🔑

Thu hồi vĩnh viễn. Trả `{ deviceId, label, eventId, status, createdAt, revokedAt, lastSeenAt }`; `404` nếu không tồn tại **hoặc không thuộc sự kiện bạn quản lý** (thiết bị toàn cục: chỉ ADMIN).

## Check-in

Xác thực bằng 📟 `X-Device-Key`. Endpoint trả **200 với outcome có cấu trúc** cho mọi kết quả nghiệp vụ (kể cả key sai/bị thu hồi) — không dùng 401 cho các trường hợp này. Ngoại lệ duy nhất: cùng `idempotencyKey` nhưng khác thiết bị hoặc khác nội dung → **`409` `code: "CHECKIN_REQUEST_CONFLICT"`** (`GlobalExceptionHandler.java:66-72`; thông báo không nêu vé/outcome của bản ghi trước). Trong `/batch` lỗi này không làm hỏng cả lô mà trả `error` theo từng phần tử (xem dưới). Các route `device/session`, `device/records` và nhóm offline có quy ước lỗi riêng (xem mục Check-in offline).

### `POST /api/checkin`

Body: `{ "qrPayload": string, "idempotencyKey": uuid, "clientCheckinAt": instant }` (cả ba bắt buộc). Phản hồi:

```json
{ "ticketId": "uuid|null", "outcome": "ACCEPTED", "detail": "First accepted scan", "serverReceivedAt": "…", "entryNo": 1,
  "idempotencyKey": "uuid", "eventName": "Rock Night", "holderName": "…", "ticketTypeName": "GA", "firstCheckinAt": "…", "error": null }
```

`CheckinResultResponse` có 11 trường (`CheckinResultResponse.java:8-9`). Ngoài 5 trường đầu: `idempotencyKey` (echo), `eventName`, `holderName`, `ticketTypeName`, `firstCheckinAt` (lần `ACCEPTED` đầu của vé) và `error`. Bốn trường mô tả vé chỉ được điền khi khóa thiết bị còn ACTIVE, vé có và đúng phạm vi sự kiện của thiết bị; với `DEVICE_NOT_FOUND`, `DEVICE_REVOKED`, `WRONG_EVENT`, `INVALID_SIGNATURE` hoặc không có `ticketId` chúng là `null` (`CheckinResponseMapper.java:20-24`, `26-38`). `firstCheckinAt` cũng `null` nếu vé chưa từng `ACCEPTED`. `error` luôn `null` ở `POST /api/checkin`; chỉ có giá trị ở phần tử lỗi của `/batch`.

- `idempotencyKey` do client sinh cho **mỗi lần quét**; gửi lại cùng key trả lại đúng bản ghi cũ.
- `ticketId` lấy từ claims đã xác minh chữ ký (không nhận ticketId do client gửi); `null` khi payload không hợp lệ.

### `POST /api/checkin/batch`

Body: mảng `SubmitCheckinRequest` (1..500 phần tử). Trả mảng kết quả **cùng thứ tự**, mỗi phần tử độc lập (một phần tử lỗi nghiệp vụ không ảnh hưởng phần tử khác). Phần tử lỗi giao thức có dạng `{ idempotencyKey, error }` với các trường còn lại `null`; `error` ∈ `CHECKIN_REQUEST_CONFLICT` (409 ở endpoint đơn) | `TEMPORARY_FAILURE` (lỗi DB tạm thời, gửi lại được) (`SubmitCheckinApplicationService.java:122-134`). Dùng để xả hàng đợi offline kiểu cũ; quy trình offline có chỉ định thiết bị dùng `/api/checkin/offline/sync` bên dưới.

### Outcome

| Outcome | Ý nghĩa |
|---|---|
| `ACCEPTED` | lần quét hợp lệ (lượt `entryNo` của vé; vé dùng một lần chỉ có lượt 1) |
| `DUPLICATE` | vé đã dùng hết số lượt vào (`maxEntries`) |
| `INVALID_SIGNATURE` | chữ ký sai / payload không giải mã được |
| `WRONG_EVENT` | thiết bị được đăng ký cho một sự kiện khác với sự kiện của vé |
| `EXPIRED_WINDOW` | thời điểm server nhận nằm ngoài `validFrom..validUntil` của vé |
| `TICKET_VOIDED` | vé bị void/refund/**chuyển nhượng** (kể cả bị void ngay giữa lúc kiểm tra và ghi) |
| `DEVICE_NOT_FOUND` | thiếu/không khớp `X-Device-Key` |
| `DEVICE_REVOKED` | thiết bị đã bị thu hồi |
| `EVENT_CANCELLED` | chữ ký hợp lệ nhưng sự kiện đã `CANCELLED` (`CheckinOutcome.java:19-20`) |
| `EVENT_NOT_ACTIVE` | sự kiện không `PUBLISHED` (nháp hoặc `COMPLETED`) nên chưa/không mở soát vé (`CheckinOutcome.java:21-22`) |

`detail` của `TICKET_VOIDED` cũng bao gồm vé chưa phát hành, đã hủy hoặc đang bị giữ hoàn tiền (`SubmitCheckinApplicationService.java:105`). Client scanner phải xử lý đủ 10 outcome; không coi outcome lạ là `ACCEPTED`.

Thứ tự ưu tiên kiểm tra: xem [architecture.md](../system/overview.md#check-in-chống-dùng-lại-vé-offline).

### Phiên thiết bị và lịch sử quét

Hai route cho cổng soát vé, xác thực bằng 📟 `X-Device-Key` (`CheckinHistoryController.java`). Khác quy ước 200+outcome ở trên: key thiếu/lạ/đã thu hồi trả **`401`** với body `{ "status": 401, "code": "DEVICE_NOT_AUTHORIZED", "message": "…" }` (không có `timestamp`/`error`).

- `GET /api/checkin/device/session` → `DeviceSession { deviceId, label, status, eventId, eventName, eventStatus, lastSeenAt }` (`ListCheckinRecordsUseCase.java:24`). Không bao giờ trả key.
- `GET /api/checkin/device/records?limit=20` → mảng `Row` các lần quét gần nhất **của chính thiết bị**, mới nhất trước.
- `GET /api/checkin/events/{eventId}/records?outcome=&deviceId=&from=&to=&page=0&size=20` 🔑 (ADMIN hoặc ORGANIZER đúng chủ sự kiện; khác → `404`) → `{ items: Row[], page, size, total }`.
- `Row { id, ticketId, eventId, deviceId, deviceLabel, outcome, entryNo, serverReceivedAt, detail }` (`ListCheckinRecordsUseCase.java:10-15`); không có QR, tên người giữ vé hay email.

### Check-in offline (BATCH-08)

Hợp đồng đóng băng: `docs/qa/batch-08/sync-contract-v2-frozen.json`. Thiết bị chỉ được quét offline khi ADMIN **chỉ định** (designation) thiết bị cho đúng một sự kiện và kích hoạt. Mỗi designation có `epoch` tăng dần theo sự kiện; trạng thái `GRANTED → ACTIVE → REVOKED | EXPIRED → CLOSED` (`OfflineAuthorityState.java:9-19`; `GRANTED` cũng có thể sang `REVOKED`/`EXPIRED`). Thu hồi/hết hạn/đóng **không** chứng minh vé chưa dùng.

**Route thiết bị** (📟 `X-Device-Key`; public ở tầng Spring Security, `SecurityConfig.java:120-122`; `OfflineSyncController.java:36-69`). `AuthorityRef { designationId, authorityEpoch (≥1) }`.

| Endpoint | Body | Response |
|---|---|---|
| `POST /api/checkin/offline/authority` | (không) | `{ "authority": { designationId, eventId, epoch, state } }` hoặc `{ "authority": null }` — designation chưa `CLOSED` của thiết bị |
| `POST /api/checkin/offline/lease` | `AuthorityRef` | `Lease { state, epoch, leaseNotAfter, serverTime, leaseGranted, reason }`. Chỉ gia hạn khi `ACTIVE` **và** sự kiện `PUBLISHED`; khác → `leaseGranted=false`, `leaseNotAfter=null`, `reason` = `AUTHORITY_<state>` hoặc `EVENT_<status>`. TTL lease: `ticketing.checkin.offline.lease-seconds` (mặc định 900) |
| `POST /api/checkin/offline/bundle` | `AuthorityRef` | `{ bundle, snapshotVersion, notAfter }`; `bundle` là JWS RS256 (claims: `designationId, eventId, deviceId, authorityEpoch, notBefore, notAfter, snapshotVersion, denyDigest, deniedTicketIds[], qrKeys[]`), ký bằng khóa **riêng** của bundle (không phải khóa QR); TTL `bundle-ttl-seconds` (mặc định 21600). Thiết bị ghim khóa xác minh lấy từ kênh ADMIN (`bundle-keys`), không tin khóa trong bundle (`TrustBundleService.java`) |
| `POST /api/checkin/offline/sync` | `SyncRequest { batchId, designationId, authorityEpoch, closing, items[1..500] }`; `SyncItem { idempotencyKey, seq (≥1), kind (ADMISSION\|OBSERVATION), localDecision (PROVISIONAL_ADMIT\|PROVISIONAL_DENY\|NO_DECISION), localReason? (≤40), qrPayload (1..4096), clientCheckinAt }` | `Result { batchId, serverReceivedAt, items[], watermark, gaps[], authority { state, epoch, leaseNotAfter }, closeCandidate }` (`OfflineSyncService.java:64-70`) |

`ItemResult { idempotencyKey, seq, status, outcome, error }` với `status` ∈ `ACKED` (đã ghi; `outcome` là outcome do server quyết định, hoặc `RECORDED` cho quan sát không đi qua engine, hoặc `NOT_AUTHORIZED` khi admit sau khi authority không còn `ACTIVE`) | `REJECTED` (`error` ∈ `INVALID_ITEM`, `NOT_ELIGIBLE`, `OFFLINE_SEQ_CONFLICT`, `CHECKIN_REQUEST_CONFLICT`) | `RETRY` (`error` ∈ `TEMPORARY_FAILURE`, `DEVICE_REVOKED_DURING_BATCH`; thiết bị phải giữ lại và gửi lại). `watermark` = `seq` liên tục lớn nhất đã nhận; `gaps` = các `seq` thiếu (≤500). Đồng bộ **không bao giờ** gia hạn lease hay đổi trạng thái authority. `closeCandidate=true` khi `closing`, mọi item `ACKED`, không có gap, authority không còn `ACTIVE` và không có `NOT_AUTHORIZED`. Gửi lại cùng `batchId` + cùng nội dung là no-op; cùng `batchId` khác nội dung → `409 BATCH_CONFLICT`.

**Route back-office** (🛡 ADMIN, `/api/checkin/offline/designations`; `OfflineAuthorityController.java`):

| Endpoint | Body | Response |
|---|---|---|
| `POST /` | `{ eventId, deviceId }` | `201` `Designation { designationId, eventId, deviceId, epoch, state, resolution, grantedAt, activatedAt, stateChangedAt }` |
| `GET /` | query `eventId?`, `status?` (`GRANTED\|ACTIVE\|REVOKED\|EXPIRED\|CLOSED`, không phân biệt hoa thường; sai → `400 OFFLINE_INVALID_REQUEST`), `page` (mặc định 0), `size` (mặc định 20, tối đa 100); `page<0` hoặc `size<1` → `400` | `{ content: Designation[], page, size, totalElements, totalPages, first, last }`, mới nhất trước (`grantedAt DESC, designationId DESC`); cùng hình `Designation` như trên, không có khóa/bí mật (BATCH-13 WP-BE-07a, thêm) |
| `POST /{id}/activate` | — | `{ snapshot { snapshotId, version, deniedCount, denyDigest }, pinnedBundleKeys }`; `pinnedBundleKeys` = `null` khi chưa cấu hình khóa bundle |
| `GET /bundle-keys` | — | `PinnedKey[] { kid, jwk, fingerprint (RFC 7638 SHA-256, hex), current }`; khóa hiện hành trước, khóa đang rút sau. Người vận hành đối chiếu `fingerprint` ngoài băng tần trước khi nhập vào thiết bị |
| `POST /{id}/snapshot` | — | `SnapshotResponse` (cắt lại danh sách từ chối, `version` tăng) |
| `POST /{id}/revoke`, `POST /{id}/expire` | — | `Designation` |
| `POST /{id}/close` | `{ evidenceKind (E1\|E2), evidenceRef (≤200) }` | `Designation` với `resolution` = `RECONCILED` (E1: cần đồng bộ `closing` đã ACK đủ, không dùng cho thiết bị đã thu hồi) hoặc `CESSATION` (E2: người vận hành chấm dứt) (`OfflineAuthorityService.java:87-104`) |
| `POST /{id}/recovery-import` | `{ items[1..500] }` (cùng dạng `SyncItem`) | `Result` như sync. Chỉ cho thiết bị `REVOKED`, authority chưa `CLOSED`; lưu để xem xét (`RECOVERED_FOR_REVIEW`), **không** là nhận vào |
| `GET /{id}/review` | — | `ReviewRow[] { idempotencyKey, seq, kind, localDecision, outcome, reconciliationStatus, clientCheckinAt }` — quan sát cần người quyết định |

**Mã lỗi offline** (body ticketing chuẩn, có `code`; `GlobalExceptionHandler.java:74-101`):

| HTTP | `code` | Ghi chú |
|---|---|---|
| 503 | `OFFLINE_GATE_DISABLED` | cổng khóa sự kiện tắt (mode `off`); không thao tác offline nào được phép |
| 503 | `OFFLINE_BUNDLE_NOT_CONFIGURED` | chưa cấu hình khóa ký bundle (fail-closed) |
| 404 | `OFFLINE_DESIGNATION_NOT_FOUND` | |
| 400 | `OFFLINE_EVIDENCE_REQUIRED` | `close` thiếu/sai bằng chứng |
| 400 | `OFFLINE_BAD_REQUEST` | batch sai kích thước/thiếu trường; mọi lỗi sync còn lại |
| 422 | `OFFLINE_EVENT_NOT_ELIGIBLE`, `OFFLINE_DEVICE_NOT_ELIGIBLE` | khi chỉ định |
| 409 | `OFFLINE_AUTHORITY_EXISTS`, `OFFLINE_FORBIDDEN_TRANSITION`, `BATCH_CONFLICT` | |
| 401 | `DEVICE_NOT_FOUND` | key thiếu/lạ ở route sync/lease/bundle/authority |
| 403 | `DEVICE_REVOKED`, `AUTHORITY_NOT_ACTIVE` | thiết bị phải giữ mọi quan sát chưa ACK |

Lưu ý: route offline dùng HTTP lỗi cho lỗi cấp batch/xác thực (khác `/api/checkin`, nơi mọi thứ là 200+outcome); lỗi từng phần tử nằm trong `items[].status/error` của `Result`.

### `GET /api/checkin/events/{eventId}/stats` 🔑

```json
{ "eventId": "uuid", "totalIssued": 1, "acceptedCount": 1, "duplicateCount": 1,
  "deviceRejectedCount": 0, "invalidCount": 0 }
```

`totalIssued` = số vé hiện còn hợp lệ (`ISSUED`); `acceptedCount` = số **lượt** vào được chấp nhận (vé nhiều lượt vào đóng góp nhiều lần). `deviceRejectedCount` = `DEVICE_NOT_FOUND + DEVICE_REVOKED`; `invalidCount` = `INVALID_SIGNATURE + WRONG_EVENT + EXPIRED_WINDOW + TICKET_VOIDED`. **Known deviation (OBS-06c, chưa quyết định):** `EVENT_CANCELLED` và `EVENT_NOT_ACTIVE` không được cộng vào bất kỳ trường nào của `stats` (`GetCheckinStatsApplicationService.java:33-40`), nên tổng các trường `stats` có thể nhỏ hơn số lần quét thực; dùng `…/analytics` (`rejectedAttempts` phủ mọi outcome) khi cần tổng đầy đủ. Chỉ tính các bản ghi có `event_id` (lần quét giải mã được QR). Chỉ đúng chủ sự kiện/ADMIN (`404` nếu không).

### `GET /api/checkin/events/{eventId}/analytics` 🔑

BATCH-11, Check-in Operations (ADMIN hoặc ORGANIZER đúng chủ sự kiện; khác → `403/404`). Chỉ phản ánh những gì server đã quyết định (`checkin_records`); quan sát offline chưa đồng bộ thì server không biết — `deviceBacklogObservable` luôn `false`, không có số ước lượng.

```json
{ "eventId": "uuid", "asOf": "…", "scanAttempts": 8, "attemptsByOutcome": { "ACCEPTED": 4, "DUPLICATE": 1 },
  "acceptedEntries": 4, "uniqueAcceptedTickets": 4, "acceptedOnline": 3, "acceptedOffline": 1,
  "duplicateAttempts": 1, "rejectedAttempts": 3,
  "eligibleTickets": 6, "attendedEligibleTickets": 3, "attendanceRate": 0.5000,
  "devices": [{ "deviceId": "uuid", "label": "…", "status": "ACTIVE", "lastSeenAt": "…", "scanAttempts": 5, "accepted": 3, "acceptedOffline": 0, "duplicate": 0, "rejected": 2 }],
  "offlineSync": { "observationsSynced": 3, "admissionsProvisionallyAdmitted": 2, "confirmedAccepted": 1, "conflicts": 1, "afterAuthority": 0, "recoveredForReview": 0,
                   "negativeLatencyCount": 1, "latencyAvgSeconds": 1400.0, "latencyP50Seconds": 600.0, "latencyP95Seconds": 3300.0, "latencyMaxSeconds": 3600.0 },
  "deviceBacklogObservable": false }
```

`acceptedEntries + duplicateAttempts + rejectedAttempts = scanAttempts` (mọi outcome vào đúng một nhóm). `acceptedOffline` = lượt ACCEPTED mà server quyết định khi đồng bộ một quan sát offline; "provisional admit" mà server trả outcome khác là `conflicts`, **không** phải check-in. `attendanceRate` = `attendedEligibleTickets / eligibleTickets` (vé hiện `ISSUED`), `null` khi không có vé hợp lệ. Lượt quét không xác minh được sự kiện (`event_id` NULL) không thuộc sự kiện nào.

### `GET /api/checkin/events/{eventId}/timeline?bucketMinutes=15` 🔑

`[{ bucketStart, accepted, duplicate, rejected }]` theo thời gian, cũ trước, bỏ qua khung không có lần quét; `bucketMinutes` 1..1440 (ngoài khoảng → `400`, trước BATCH-11 bị kẹp im lặng). Tính theo lúc quét tại cổng (giờ thiết bị, bị chặn không muộn hơn lúc server nhận) — xem [business-flows.md](../system/business-flows.md#5-dashboard-và-timeline).

## Khóa công khai

### `GET /.well-known/jwks.json` 🔓

JWK Set chứa public key RS256 dùng ký QR (`kid = ticket-service-key-1`). Check-in app tải và cache để tự xác minh chữ ký **offline** trên thiết bị (server luôn xác minh lại khi nhận). Dạng JWK Set chuẩn, `kid` khớp tiền tố của QR; app tải lại khi gặp `kid` lạ. Đây là khóa của `catalog`, độc lập với JWKS của `identity-service`.

## Kafka (nội bộ)

Xem bảng topic trong [architecture.md](../system/overview.md#giao-tiếp-giữa-các-module-kafka--outbox). Payload là JSON; các trường chính:

| Topic | Trường |
|---|---|
| `ticket-reserved` | `eventId, ticketId, reservationId, eventIdFk, ticketTypeId, reservationExpiresAt, reservedAt` |
| `ticket-issued` | `eventId, ticketId, eventIdFk, ticketTypeId, holderName, holderEmail, qrPayload, validFrom, validUntil, issuedAt` |
| `ticket-voided` | `eventId, ticketId, eventIdFk, status (VOID/REFUNDED/TRANSFERRED), reason, changedAt, holderName, holderEmail` |
| `ticket-resend-requested` | cùng trường với `ticket-issued` (consumer: notification, gửi lại email vé) |
| `payment-completed` | `eventId, paymentRequestId, reservationId` |
| `payment-failed` | `eventId, paymentRequestId, reservationId, reason` |
| `payment-refunded` | `eventId, paymentRequestId, reservationId` (consumer: catalog, vé `ISSUED → REFUNDED`) |
| `waitlist-offered` | `eventId, entryId, holderName, holderEmail, reservationId, eventName, ticketCount, expiresAt` (consumer: notification, email link thanh toán; giao at-least-once nên khử trùng theo `entryId` + `reservationId`) |
| `email-verification-requested`, `password-reset-requested` (identity) | `eventId, email, fullName, tokenCiphertext` — token được niêm bằng AES-256-GCM (`v1.<keyId>.<iv>.<ct>`, AAD = mục đích\|eventId\|email) trước khi vào outbox/Kafka; trường `token` (plaintext) chỉ còn để đọc sự kiện cũ còn trôi, producer mới luôn để `null`. Khoá `NOTIFICATION_TOKEN_KEY` bắt buộc ở cả hai service. |

(`eventId` ở đây là id của *message* outbox, còn `eventIdFk` là id của sự kiện (event) mà vé thuộc về.)

## Email thông báo (BATCH-10)

Mọi email đi theo một đường: Business tx → Outbox → Kafka (topic nghiệp vụ hiện có) → Notification consumer → bảng `notification_deliveries` (bền vững, khử trùng theo `dedup_key`) → Worker → SMTP. Hủy sự kiện ghi thẳng `notification_deliveries` trong cùng transaction hủy (không qua topic, nên không có đường gửi thứ hai). Retry: lần đầu + 3 lần sau 1/5/15 phút; lỗi vĩnh viễn dừng ngay; hết retry sau timeout → `UNKNOWN`. Không hứa exactly-once: crash giữa lúc SMTP nhận và lúc ghi `SENT` có thể gửi trùng (header `Resend-Idempotency-Key` chỉ thu hẹp cửa sổ trong 24 giờ của nhà cung cấp). Chế độ mail mặc định `CAPTURE`; xem `.env.example` (`MAIL_MODE`, `NOTIFICATION_TOKEN_KEY`).
