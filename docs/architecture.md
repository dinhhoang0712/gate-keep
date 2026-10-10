# GateKeep - Kiến trúc hệ thống

## Mục lục

1. [Tổng quan](#tổng-quan)
2. [Các thành phần](#các-thành-phần)
3. [Cấu trúc module trong ticketing-platform](#cấu-trúc-module-trong-ticketing-platform)
4. [Giao tiếp giữa các module (Kafka + outbox)](#giao-tiếp-giữa-các-module-kafka--outbox)
5. [Hai miền chữ ký độc lập](#hai-miền-chữ-ký-độc-lập)
6. [Vòng đời vé: đặt chỗ → thanh toán → phát hành](#vòng-đời-vé-đặt-chỗ--thanh-toán--phát-hành)
7. [Thanh toán](#thanh-toán)
8. [Check-in, chống dùng lại vé, offline](#check-in-chống-dùng-lại-vé-offline)
9. [Phân quyền và bảo mật](#phân-quyền-và-bảo-mật)
10. [Quyết định thiết kế](#quyết-định-thiết-kế)
11. [Hạn chế và hướng phát triển](#hạn-chế-và-hướng-phát-triển)

## Tổng quan

| Thành phần | Vai trò | Port | Lưu trữ |
|---|---|---|---|
| `ticketing-platform` | Modular monolith: sự kiện/vé, coupon, danh sách chờ, thanh toán (mock hoặc VNPay), check-in, báo cáo, email | 8091 | PostgreSQL `ticketing_platform` |
| `user-service` | Identity Provider: đăng ký/đăng nhập, xác minh email, đặt lại mật khẩu, quản lý role, phát JWT RS256, JWKS | 8087 | PostgreSQL `user_service` |
| Frontend | React/Vite: trang mua vé, ứng dụng check-in offline-first, console nhà tổ chức, trang quản trị người dùng | 5173 | IndexedDB / localStorage (phía trình duyệt) |
| Kafka (+ Zookeeper) | Bus sự kiện giữa các module và từ user-service | 9092 / 29092 | — |
| Kafka UI | Công cụ xem topic/DLT | 8086 | — |

Không có API Gateway: frontend gọi thẳng `user-service` và `ticketing-platform` (cả hai tự bật CORS cho origin của frontend, mặc định `http://localhost:5173`).

## Các thành phần

- **`user-service`** — tài khoản và định danh. Role: `USER` (mặc định), `ORGANIZER`, `ADMIN`. Phát JWT RS256 với `sub` = email, `roles` và `email_verified`; công bố khóa công khai ở `GET /.well-known/jwks.json`. Phát event `email-verification-requested` và `password-reset-requested` qua outbox. Chi tiết: [api/user-service.md](api/user-service.md).
- **`ticketing-platform`** — một `@SpringBootApplication`, một Postgres, một chuỗi migration Flyway (`V1`–`V10`). Gồm 5 module nghiệp vụ và `shared`.

## Cấu trúc module trong ticketing-platform

Package gốc `com.techie.microservices.ticketing`; mỗi module theo kiểu hexagonal (`domain` / `application.port` / `application.service` / `infrastructure` / `web`).

| Module | Trách nhiệm | Điểm chính |
|---|---|---|
| `catalog` | Event (có chủ `organizer_id`), TicketType, Ticket, Coupon, danh sách chờ; ký QR; JWKS; đặt chỗ; **chuyển nhượng**; khách mời | State machine `TicketStatus.canTransitionTo`; khóa dòng `ticket_types` (`SELECT … FOR UPDATE`) khi đặt chỗ; `PriceCalculator` là nơi duy nhất tính giá (dùng cho cả báo giá lẫn đặt chỗ); `ExpireReservationsJob` nhả quota; `WaitlistPromotionJob` cấp quota đã nhả cho hàng đợi; `EventAccessApplicationService` là quy tắc "ai quản lý sự kiện nào" |
| `payment` | Thanh toán: mock hoặc VNPay | Idempotent theo `reservation_id` (UNIQUE). `ticketing.payment.provider` chọn `MockPaymentGatewayAdapter` (đồng bộ) hoặc `VnpayGateway` (chuyển hướng, IPN có chữ ký, `querydr`, hoàn tiền) sau `OnlinePaymentPort`; `PaymentReconciliationJob` |
| `checkin` | Thiết bị, xác minh QR, check-in đơn/batch, audit, dashboard, timeline | `TicketQrVerifier` dùng lại public key của `catalog` **trong cùng JVM**; `tryAccept` = khóa advisory theo vé + đếm lượt + `INSERT … ON CONFLICT DO NOTHING` (hỗ trợ vé nhiều lượt vào) |
| `reporting` | Báo cáo cho nhà tổ chức: theo loại vé, doanh thu/hoàn tiền/giảm giá, CSV người tham dự và thanh toán | Chỉ đọc; một câu SQL join được `tickets`/`payment_requests`/`checkin_records` vì cùng một Postgres; `CsvWriter` chống formula injection |
| `notification` | Email xác minh/đặt lại mật khẩu (từ user-service), email vé kèm ảnh QR, email vé bị hủy/hoàn/chuyển, email mời từ danh sách chờ | ZXing render PNG nhúng inline (`cid:`); lỗi gửi chỉ ghi log, không làm hỏng listener |
| `shared` | `SecurityConfig`, `CorsConfig`, `GlobalExceptionHandler`, `KafkaConsumerConfig`, outbox, `RateLimitFilter`, `CorrelationIdFilter` | Một bộ cấu hình duy nhất cho toàn app |

Các module **giao tiếp nghiệp vụ bằng event**, không gọi use case của nhau. Các ngoại lệ có chủ đích:

- `checkin` dùng bean `RsaKeyProvider` của `catalog` để xác minh chữ ký, và `GetCheckinStatsApplicationService` đọc `TicketRepositoryPort` của `catalog` để đếm vé.
- `payment` hỏi `catalog` giá/hạn/quyền sở hữu của một reservation qua `ReservationPricingPort`; `catalog` hỏi `payment` "reservation nào đang có thanh toán chờ" qua `PendingPaymentGuardPort`.
- Hai port đặt trong `shared` để module sở hữu dữ liệu phục vụ module khác mà không phụ thuộc chéo: `EventAccessPort` (catalog trả lời "caller có quản lý sự kiện này không" cho checkin và reporting) và `TicketUsagePort` (checkin trả lời/khóa "vé này đã quét vào chưa" cho chuyển nhượng của catalog).

Mỗi module giữ **bản sao DTO riêng** cho event nó tiêu thụ (ví dụ `catalog.infrastructure.messaging.dto.PaymentCompletedEvent` khác lớp `payment.domain.event.PaymentCompletedEvent`) — chỉ hình dạng JSON là hợp đồng chung.

## Giao tiếp giữa các module (Kafka + outbox)

```text
use case ──(cùng transaction DB)──► outbox_events ──OutboxRelayPublisher(2s)──► Kafka ──► @KafkaListener
```

- Mỗi thay đổi domain ghi một dòng `outbox_events` **trong cùng transaction** với thay đổi dữ liệu. `OutboxRelayPublisher` (`@Scheduled`, `FOR UPDATE SKIP LOCKED`) gửi lên Kafka → giao hàng **at-least-once**.
- Wire format: JSON dạng chuỗi (`StringSerializer` hai phía, không type header); `StringJsonMessageConverter` suy ra kiểu từ tham số của từng `@KafkaListener` và bỏ qua trường lạ (thêm trường vào event không làm hỏng consumer cũ). Lỗi consumer: retry exponential backoff rồi đẩy sang `<topic>.DLT`.
- **Consumer phải idempotent.** Không dùng bảng dedup theo event id; mỗi consumer idempotent tự nhiên: confirm/cancel/refund reservation chỉ tác động lên vé đang ở đúng trạng thái; cache vé bị void là upsert.
- Mỗi module dùng **consumer group riêng** (`ticketing-platform-catalog`, `-checkin`, `-notification`) để `checkin` và `notification` đều nhận đủ `ticket-voided`.

| Topic | Producer | Consumer |
|---|---|---|
| `ticket-reserved` | catalog | — (audit/quan sát) |
| `ticket-issued` | catalog | notification (email + QR) |
| `ticket-voided` | catalog | checkin (cache vé void), notification (email cho người giữ vé: hủy / hoàn tiền / chuyển nhượng) |
| `ticket-resend-requested` | catalog | notification (gửi lại email vé) |
| `payment-completed`, `payment-failed` | payment | catalog (confirm / cancel reservation) |
| `payment-refunded` | payment | catalog (`ISSUED → REFUNDED`, phát `ticket-voided`) |
| `waitlist-offered` | catalog | notification (email link thanh toán cho người được mời) |
| `email-verification-requested`, `password-reset-requested` | user-service | notification |

## Hai miền chữ ký độc lập

| | JWT đăng nhập | QR vé |
|---|---|---|
| Ai ký | `user-service` (khóa riêng, `kid=user-service-key-1`) | `catalog` (khóa riêng, `kid=ticket-service-key-1`) |
| Ai xác minh | `ticketing-platform` qua JWKS của user-service: nhận diện người mua, phân quyền ADMIN/ORGANIZER, đọc `email_verified` | `checkin` trong server (mọi lần quét đều xác minh lại) **và** check-in app ngay trên thiết bị (WebCrypto, dùng JWKS của `catalog` đã cache) |
| Cấu hình | `security.jwt.jwk-set-uri` | `ticketing.qr.*` |

Hai khóa không dùng chung. QR payload: `"<kid>.<base64url(json)>.<base64url(RS256 signature)>"`, JSON key ngắn `tid, eid, tt, vf, vu, iat` và `me` (số lượt vào tối đa — **chỉ có khi > 1**, nên vé dùng một lần vẫn nhỏ như cũ). Không dùng JWT đầy đủ để giữ QR đủ thưa. `vf/vu` (khung hợp lệ) và `me` được ký cố định lúc phát hành → thiết bị tự quyết định được "vé thật hay giả, còn hạn không, được vào mấy lần" mà không cần mạng. Khung hợp lệ được so với **đồng hồ thiết bị** khi xác minh tại chỗ, còn server so theo thời điểm server nhận — phán quyết của server mới là chính thức.

## Vòng đời vé: đặt chỗ → thanh toán → phát hành

Vé sinh ra ở `RESERVED` (giữ quota), **chưa có QR**. QR chỉ được ký khi thanh toán thành công.

```text
POST /api/ticket-types/{id}/reservations
   → Ticket RESERVED × N (cùng reservation_id), price_cents từng vé đã chốt, reserved_count += N
POST /api/payment/requests
   → payment_requests (+ outbox payment-completed|failed; với VNPay: PENDING chờ kết quả có chữ ký)
   └─ Kafka → catalog:
        completed → RESERVED→ISSUED, ký QR, reserved_count--, issued_count++, outbox(ticket-issued)
        failed    → RESERVED→CANCELLED, reserved_count--, trả lại lượt dùng coupon
ExpireReservationsJob (60s)
   → RESERVED quá hạn VÀ không có thanh toán đang chờ → CANCELLED ("reservation expired")
```

- **Chống oversell**: `ReserveTicketApplicationService` khóa dòng `ticket_types`, rồi kiểm tra `issued_count + reserved_count + requested ≤ quota`; DB có thêm `CHECK (issued_count + reserved_count <= quota)`.
- **Điều kiện mở bán**: sự kiện phải `PUBLISHED` và chưa kết thúc (`Event.isOpenForSales`).
- **Giá**: `PriceCalculator` tính một lần lúc đặt chỗ — giá loại vé, coupon, và với gói (`bundle_size`) thì chia giá đơn vị cho các vé của gói sao cho tổng khớp từng đồng. Giá từng vé lưu ở `tickets.price_cents`; số tiền phải trả = tổng giá các vé còn `RESERVED`. Đổi giá hay coupon sau đó **không** ảnh hưởng đơn đang giữ.
- **Coupon**: khóa dòng coupon khi đặt chỗ để hai người không cùng lấy lượt cuối; mỗi reservation tiêu **một** lượt, trả lại khi reservation bị hủy/hết hạn.
- **Danh sách chờ**: khi có người đang chờ *vừa với* số vé trống, đặt chỗ thường bị từ chối — quota vừa nhả thuộc về hàng đợi. `WaitlistPromotionJob` (30s) cấp cho người xếp đầu một reservation thật và phát `waitlist-offered`.
- **Chuyển nhượng**: không đổi chủ trên vé cũ mà **phát vé mới** (xem [business-flows.md](business-flows.md#4-thu-hồi-thiết-bị-void-vé-chuyển-nhượng)).

State machine (`TicketStatus.canTransitionTo`):

```text
RESERVED → ISSUED | CANCELLED
ISSUED   → VOID | REFUNDED | TRANSFERRED
CANCELLED, VOID, REFUNDED, TRANSFERRED: terminal
```

`PATCH /api/ticket/{id}/status` chỉ nhận `VOID`/`REFUNDED`; `TRANSFERRED` chỉ đi qua use case chuyển nhượng.

## Thanh toán

`ticketing.payment.provider` chọn một trong hai chế độ (mặc định `mock`):

- **`mock`** — `MockPaymentGatewayAdapter` quyết định đồng bộ (tỉ lệ thành công cấu hình được, hoặc `forceOutcome` khi bật cho demo). Không có tiền thật.
- **`vnpay`** — chuyển hướng sang trang thanh toán VNPay (sandbox mặc định). Vé chỉ được phát hành khi có **kết quả có chữ ký**; trình duyệt không bao giờ là nguồn sự thật.

```text
POST /api/payment/requests → payment PENDING + paymentUrl (HMAC-SHA512, hết hạn cùng reservation)
Người mua trả tiền tại VNPay, rồi ba nguồn có thể báo kết quả — ai đến trước thắng, các nguồn sau là no-op:
  ├─ IPN  GET /api/payment/vnpay/ipn          (server→server, kiểm chữ ký + số tiền)
  ├─ Quay về /payment/result → POST /api/payment/vnpay/sync/{txnRef}   (server hỏi lại VNPay bằng querydr)
  └─ PaymentReconciliationJob (60s)           (hỏi VNPay cho payment PENDING quá 90s hoặc quá hạn)
```

- `settle()` chỉ chuyển payment đang `PENDING`, nên IPN bị gửi lặp là vô hại.
- Job hết hạn **không hủy** reservation đang có payment `PENDING` (`PendingPaymentGuardPort`) — tránh khách đã trả mà vé bị hủy. Payment tự được giải quyết (xác nhận, hoặc `FAILED` sau hạn + 2 phút) rồi quota mới được trả. Một thanh toán thành công đến muộn sau hạn vẫn được ghi nhận nếu vé còn `RESERVED`.
- Trả tiền nhưng reservation đã bị hủy → payment `REFUND_REQUIRED`, job đối soát gọi API hoàn tiền → `REFUNDED`.
- Hoàn tiền (ADMIN): `POST /api/payment/requests/{id}/refund` → `REFUNDED` + `payment-refunded` → vé `ISSUED → REFUNDED`.
- Đơn **0 đồng** (coupon 100%) hoàn tất ngay, `provider = FREE`, vẫn đi qua `payment-completed` để việc phát hành vé chỉ có một điểm kích hoạt.
- **Đơn vị tiền**: hệ thống lưu theo 1/100 đơn vị tiền tệ (`*_cents`), trùng `vnp_Amount` của VNPay cho VND — không quy đổi. Vé 50.000 ₫ = `5000000`.

Cài đặt VNPay được viết theo tài liệu công khai và kiểm thử bằng chữ ký tính độc lập + server giả; **chưa chạy với sandbox thật** (cần credential merchant). Xem [setup.md](setup.md#thanh-toán-vnpay-sandbox).

## Check-in, chống dùng lại vé, offline

Thứ tự quyết định của `SubmitCheckinApplicationService` cho một lần quét:

1. Idempotency key đã thấy → trả lại bản ghi cũ (client retry).
2. Tìm thiết bị theo hash API key (`X-Device-Key`), cập nhật `last_seen_at`.
3. Xác minh chữ ký QR (`TicketQrVerifier`).
4. Kết quả theo thứ tự ưu tiên: `DEVICE_NOT_FOUND` → `DEVICE_REVOKED` → `INVALID_SIGNATURE` → `WRONG_EVENT` (thiết bị gán cho sự kiện khác) → `EXPIRED_WINDOW` → `TICKET_VOIDED` (cache `voided_tickets`) → `tryAccept`: ghi `ACCEPTED` với `entry_no` kế tiếp; hết lượt thì ghi `DUPLICATE`; vé bị void *giữa lúc kiểm tra và ghi* thì ghi `TICKET_VOIDED`.

Điểm then chốt:

- **Hai khái niệm "trùng" tách biệt**: `idempotency_key` UNIQUE chống *client retry cùng một lần quét*; unique index `(ticket_id, entry_no) WHERE outcome='ACCEPTED'` chống *dùng quá số lượt của vé*.
- **Commit đầu tiên thắng**, không phải timestamp nhỏ nhất: `clientCheckinAt` do thiết bị tự khai nên chỉ ghi để làm timeline/forensics, **không** dùng phân xử.
- **Nguyên tử theo từng vé**: `tryAccept` lấy `pg_advisory_xact_lock` theo `ticket_id`, rồi kiểm tra `voided_tickets`, đếm số `ACCEPTED`, và `INSERT … ON CONFLICT (ticket_id, entry_no) WHERE outcome='ACCEPTED' DO NOTHING` với `entry_no = đếm + 1`. Cùng khóa này được `void` và chuyển nhượng dùng (`TicketUsagePort.voidIfUnused`), nên một lần quét và một lần chuyển nhượng xảy ra cùng lúc luôn được xếp thành thứ tự rõ ràng: quét trước → chuyển bị từ chối; chuyển trước → quét bị `TICKET_VOIDED`. Unique index là chốt chặn cuối nếu logic sai.
- **Insert dạng native**: cách `save()` + bắt `DataIntegrityViolationException` **không hoạt động** — Hibernate đánh dấu transaction rollback-only ngay khi flush lỗi dù đã bắt exception (`CheckinRecordConcurrencyIT` từng chứng minh điều này).
- **Thiết bị không phải "user"**: xác thực bằng API key đối xứng (chỉ lưu SHA-256, plaintext hiện đúng một lần lúc đăng ký), thu hồi là vĩnh viễn. Key sai/bị thu hồi **không** trả 401 mà là outcome được audit.
- **Offline**: app lưu mỗi lần quét vào IndexedDB trước, rồi flush `POST /api/checkin/batch` (≤500 mục, kết quả đúng thứ tự). Mọi outcome trả về (kể cả `DUPLICATE`/`INVALID_SIGNATURE`) là kết quả cuối → xóa khỏi hàng đợi; chỉ lỗi mạng/5xx mới giữ lại và retry lùi dần (tối đa 30s). Với vé nhiều lượt vào, thiết bị đếm số lần quét ngay trên máy theo claim `me`.

## Phân quyền và bảo mật

| Nhóm endpoint | Yêu cầu |
|---|---|
| Tạo/sửa event, loại vé, coupon, khách mời, danh sách vé theo event, void/refund vé, thiết bị, stats/timeline, báo cáo (`/api/manage/**`, …) | JWT với `ROLE_ADMIN` **hoặc** `ROLE_ORGANIZER`; sau đó `EventAccessPort` kiểm tra caller quản lý đúng sự kiện đó (ADMIN: mọi sự kiện; ORGANIZER: chỉ sự kiện có `organizer_id` = mình; còn lại **404**). Thiết bị không gắn sự kiện và danh sách mọi thiết bị: chỉ ADMIN (`403` cho organizer) |
| Hoàn tiền VNPay (`POST /api/payment/requests/{id}/refund`) | chỉ `ROLE_ADMIN` |
| Đặt chỗ, thanh toán, xem/gửi lại/chuyển vé, `GET /api/my/*`, danh sách chờ | JWT của **bất kỳ tài khoản** user-service; quyền sở hữu từng reservation/vé được kiểm tra trong use case. Đặt chỗ và vào danh sách chờ cần thêm `email_verified` |
| `GET /api/payment/vnpay/ipn` | công khai (VNPay không có JWT); xác thực bằng chữ ký HMAC |
| Xem event / loại vé / báo giá | công khai cho sự kiện `PUBLISHED`; nháp/đã hủy là 404 trừ người quản lý |
| `POST /api/checkin`, `/api/checkin/batch` | công khai ở Spring Security; xác thực bằng `X-Device-Key` trong service |
| `/.well-known/jwks.json` | công khai (check-in app cache public key để xác minh offline) |

Lỗi trả về chung dạng `{timestamp, status, error, message}` (`ErrorResponse`).

### Sở hữu, cô lập dữ liệu và chống lạm dụng

- **Vé thuộc về tài khoản**: `tickets.owner_email` = `sub` của JWT (chữ thường), lấy từ token chứ không từ body. Xem/gửi lại/chuyển vé và thanh toán chỉ dành cho chủ (ADMIN đọc được mọi vé); "không phải của bạn" trả **404 giống hệt "không tồn tại"** để không dò được id — kể cả ở đường thanh toán idempotent.
- **Cô lập giữa các organizer**: mọi endpoint quản lý đi qua `EventAccessPort`; sự kiện của người khác luôn là 404, nên không dò được id. Danh sách vé của người quản lý **không chứa QR** (`withoutQr`): QR chính là vé.
- **Email phải xác minh để mua**: claim `email_verified` trong JWT; chưa xác minh → `403` (`ticketing.require-verified-email`, mặc định bật). Token cấp trước khi xác minh vẫn mang `false` cho đến khi làm mới phiên — frontend tự refresh sau khi xác minh.
- **Rate limit theo IP** (`RateLimitFilter`, mỗi 60s): đặt chỗ 10, thanh toán 20, gửi lại vé 5, chuyển nhượng 5, vào danh sách chờ 10; vượt → `429` + `Retry-After`. Chỉ tin `X-Forwarded-For` khi `ticketing.rate-limit.trust-forwarded-for=true` (đặt sau reverse proxy ghi đè header), nếu không client tự bịa IP để né. Bộ đếm nằm sau interface `RateLimiter` (hiện `InMemoryRateLimiter`, theo từng instance).
- **Giới hạn vé đang giữ theo tài khoản** (mặc định 10, kiểm tra *trước* khi khóa dòng `ticket_types` để kẻ lạm dụng không chặn người mua thật) → `429`; tối đa 5 danh sách chờ mỗi tài khoản.
- **Giá tính ở server**: thanh toán chỉ nhận `reservationId`; số tiền = tổng giá các vé còn `RESERVED`. `forceOutcome` mặc định bị tắt (`400`).
- **Export an toàn**: CSV có BOM UTF-8 và thêm dấu `'` vào ô bắt đầu bằng `= + - @` (tên người mua do chính họ nhập).
- **Truy vết**: `CorrelationIdFilter` gắn `X-Correlation-Id` vào mọi response và dòng log (MDC); id do client gửi chỉ được dùng nếu ngắn và an toàn.
- **Vận hành an toàn**: Actuator chỉ mở `health,info`; mật khẩu DB bắt buộc từ `.env`; tài khoản ADMIN mật khẩu công khai chỉ tồn tại khi bật seed dev; job dọn outbox xóa dòng đã relay quá hạn lưu.

## Quyết định thiết kế

- **Modular monolith thay vì nhiều microservice**: ít hạ tầng (2 Postgres + 1 Kafka), tập trung vào phần khó (offline, chống dùng lại, audit, chữ ký); ranh giới module vẫn rõ nhờ event và port.
- **Giữ outbox + Kafka thật** trong một app: vẫn đúng "event-driven" (có broker, decoupling, DLT) và đảm bảo "ghi dữ liệu" và "phát event" là một transaction.
- **Không có API Gateway và Schema Registry**: không có gì để route; message là JSON string, không dùng Avro.
- **`checkin_records` vừa là dữ liệu check-in vừa là audit log** (append-only, không có đường UPDATE/DELETE) — không có bảng audit song song phải giữ đồng bộ.
- **Chuyển nhượng = phát vé mới**: QR không chứa chủ sở hữu, nên chỉ đổi chủ thì bản chụp màn hình của người cũ vẫn hợp lệ. Vé mới có id mới, chữ ký mới; vé cũ bị void để cổng từ chối.
- **Khóa Postgres thay vì Redis cho tính đúng đắn**: quota, hàng đợi, outbox và đếm lượt vào đều dựa vào khóa dòng/advisory lock — một nguồn sự thật, không thêm hệ thống phải giữ đồng bộ. Redis chỉ có lợi cho rate limit khi chạy từ 2 instance; vì vậy rate limit được tách sau interface `RateLimiter` để thay khi cần.
- **Một chủ sự kiện = một tài khoản**: đủ để cô lập dữ liệu giữa các nhà tổ chức; tổ chức nhiều thành viên là bước mở rộng sau.

## Hạn chế và hướng phát triển

- Khóa ký QR (`ticket_signing_key.pem`) là file local, `kid` cố định, không rotation; đổi khóa vô hiệu mọi QR đã phát — cần secret manager + nhiều `kid` nếu triển khai thật. Nên bật `ticketing.qr.require-existing-key=true` sau lần bootstrap đầu.
- VNPay đã tích hợp nhưng **chưa kiểm chứng với sandbox thật**; mặc định vẫn là mock.
- Xác minh offline trên thiết bị chỉ cho kết quả **tạm thời**: không biết vé đã quét ở thiết bị khác hay bị void/chuyển nhượng sau khi phát hành (chỉ phát hiện trùng trong chính thiết bị đó). Server từ chối khi đồng bộ.
- "Chủ sự kiện" là một tài khoản, chưa có tổ chức nhiều thành viên với vai trò riêng. Hủy sự kiện chỉ dừng bán — vé đã phát hành và hoàn tiền hàng loạt vẫn xử lý từng vé/thanh toán.
- Vé chuyển cho email chưa có tài khoản: người nhận thấy vé khi đăng ký bằng đúng email đó (và đã nhận email chứa QR).
- Danh sách chờ chạy theo job 30 giây (không tức thời); mọi email chỉ có hiệu lực khi đã cấu hình SMTP (lỗi gửi chỉ ghi log, không thử lại).
- Rate limit theo từng instance: nhiều instance cần cài đặt kho chung (Redis/Bucket4j) hoặc giới hạn ở reverse proxy. Metrics Prometheus mặc định tắt.
- Chưa có deploy production (TLS, backup, giám sát/cảnh báo, load test); Kafka dùng Zookeeper (có thể chuyển KRaft); outbox relay chưa đếm số lần thử lại.
