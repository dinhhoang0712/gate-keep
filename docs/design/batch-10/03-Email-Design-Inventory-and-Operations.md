# BATCH-10 — Email: kiến trúc, inventory, Resend, an toàn, API

Trạng thái: **triển khai backend xong ở mức local/Testcontainers; live Resend CHƯA chạy** (cần Owner xác nhận recipient/phạm vi).
Mục tiêu: `BACKEND_ACCEPTED_UI_DEFERRED_TO_BATCH_13` (chưa tự nghiệm thu).

## 1. Kiến trúc đã triển khai
```
Business tx ─► outbox ─► Kafka (topic hiện có) ─► Listener ─► INSERT notification_deliveries (idempotent, dedup_key) ─► ack
                                                                  │
                         Worker (@Scheduled, SKIP LOCKED + lease) ◄┘ ─► render tại thời điểm gửi ─► SMTP (JavaMailSender) ─► SENT/PENDING/FAILED/UNKNOWN/SKIPPED
```
- Không gọi SMTP trong transaction nghiệp vụ hay trong transaction của listener; không giữ lock DB khi gọi SMTP (claim = 1 tx ngắn, ghi kết quả = 1 UPDATE riêng).
- Fencing: mọi UPDATE kết quả có điều kiện `attempts = <số lần claim của worker>`; worker "zombie" không ghi đè được.
- Lease 120s; worker chết ⇒ lease hết hạn ⇒ claim lại (attempts+1). Quá `MAX_ATTEMPTS=4` ⇒ `UNKNOWN` (không lặp vô hạn).
- Retry: lần đầu + 3 retry sau 1/5/15 phút (FR-NTF-01). Lỗi vĩnh viễn (auth, sender/domain, địa chỉ) ⇒ FAILED ngay. Timeout/reset ⇒ AMBIGUOUS; hết retry ⇒ `UNKNOWN` (không kết luận "failed").
- Quota guard: dừng claim khi SENT hôm nay ≥ 90 hoặc 30 ngày ≥ 2900 (Resend Free 100/ngày, 3000/tháng cho cả account); không tiêu thụ attempt khi dừng.
- Kafka: `DefaultErrorHandler` hiện có (30s rồi `.DLT`) giữ nguyên, nay chỉ áp cho bản ghi **không hợp lệ** (poison) hoặc DB lỗi. SMTP lỗi không còn đi qua Kafka.
- **Giới hạn trung thực**: `SENT` = provider chấp nhận, không phải vào inbox. Nếu process chết sau khi SMTP nhận và trước khi ghi SENT, lần thử sau sẽ gửi lại ⇒ có thể trùng (at-least-once). Header `Resend-Idempotency-Key = delivery_id` (ổn định qua mọi retry) chỉ thu hẹp cửa sổ trùng trong 24h provider nhớ; không phải exactly-once.
- Render tại thời điểm gửi: vé không còn `ISSUED`, event `CANCELLED`, token quá hạn (24h/1h), recipient không được phép ⇒ `SKIPPED` (lý do ghi `last_error_code`). QR **không** lưu trong bảng; đọc từ `tickets` khi gửi.
- `payload` (biến template, có raw token cho email identity) bị xoá khi hàng đạt trạng thái cuối.
- Dedup cũ: `ticket_email_deliveries` được giữ; `enqueue` bỏ qua TICKET_ISSUED/RESEND có event id đã nằm trong bảng cũ.
- Hủy sự kiện (FR-NTF-02): trong cùng transaction hủy, `EventCancellationNotificationPort` chèn 1 dòng/địa chỉ phân biệt (owner + holder của vé ISSUED/RESERVED), dedup `EVENT_CANCELLED:<event>:<email>`. Nội dung không khẳng định đã hoàn tiền.

## 2. System-wide Email Inventory
| Loại | Trigger | Service sở hữu | Nguồn Kafka | Người nhận | Template (property) | Cơ chế | Retry | Trạng thái | Test |
|---|---|---|---|---|---|---|---|---|---|
| EMAIL_VERIFICATION (đăng ký + resend) | identity register / resend | identity (token); gửi: ticketing notification | `email-verification-requested` | email tài khoản | `notification.mail.verification.*` | outbox→Kafka→deliveries | 1/5/15 | Đã chuyển sang durable; trước đây nuốt lỗi | N11 |
| PASSWORD_RESET | identity forgot | như trên | `password-reset-requested` | email tài khoản | `...password-reset.*` | như trên | 1/5/15 | như trên | N11 (cùng cơ chế) |
| TICKET_ISSUED (mua + khách mời) | confirm reservation / invite | catalog | `ticket-issued` | holder | `...ticket-issued.*` (HTML, QR inline, tên sự kiện/địa điểm/giờ, escape HTML) | như trên | 1/5/15 | Hoàn thiện | N01, N02, N08, N13 |
| TICKET_RESEND | resend | catalog | `ticket-resend-requested` | holder | cùng template | dedup theo event id riêng ⇒ resend hợp lệ gửi mới | 1/5/15 | Hoàn thiện | N02 |
| TICKET_VOIDED (void/refund/transfer) | void/refund/transfer | catalog | `ticket-voided` | holder | `...ticket-voided.*` | durable (trước đây nuốt lỗi) | 1/5/15 | Đã sửa | N09 |
| WAITLIST_OFFERED | promotion | catalog (B09) | `waitlist-offered` | holder | `...waitlist-offered.*` | dedup `entryId:reservationId` theo thoả thuận B09 | 1/5/15 | Đã sửa; **PENDING_INTEGRATION** với baseline B09 cuối | N12 (cơ chế chung) |
| EVENT_CANCELLED | hủy sự kiện | catalog→notification port | (không qua Kafka; cùng tx hủy) | owner+holder vé ISSUED/RESERVED | `...event-cancelled.*` | deliveries trực tiếp | 1/5/15 | Mới | N10 |
| Xác nhận thanh toán riêng | — | — | — | — | — | BA không có email riêng ngoài vé (vé là xác nhận) | — | Không bổ sung | — |
| Waitlist hết hạn / event dời lịch / security notice | — | — | — | — | — | BA không yêu cầu ⇒ không tạo | — | N/A | — |

## 3. SMTP Configuration Matrix
| Biến | CAPTURE (mặc định) | SMTP (Resend, chỉ khi Owner cho phép) |
|---|---|---|
| MAIL_MODE | CAPTURE | SMTP |
| MAIL_HOST | host capture (localhost, 127.0.0.1, mailpit, mailhog, host.docker.internal, sandbox.smtp.mailtrap.io) — nếu khác thì **app từ chối khởi động** | smtp.resend.com |
| MAIL_PORT | 2525 (capture) | 587 |
| MAIL_USERNAME / MAIL_PASSWORD | trống | `resend` / API key (chỉ từ env/secret file ngoài repo; không in, không log) |
| MAIL_SMTP_AUTH / MAIL_STARTTLS | tuỳ capture | true / true |
| MAIL_STARTTLS_REQUIRED | false | **true bắt buộc** (khởi động thất bại nếu thiếu) |
| MAIL_FROM | tuỳ | sender thuộc domain đã xác minh |
| MAIL_RECIPIENT_ALLOWLIST | — | **bắt buộc** (hoặc MAIL_ALLOW_ANY_RECIPIENT=true có chủ đích) |
Tên miền dành riêng (example.com/.org/.net, .test, .invalid, .local, .localhost, .example) không bao giờ được gửi ở chế độ SMTP.
Provider đổi bằng cấu hình; không có Resend SDK; header `Resend-Idempotency-Key` vô hại với provider khác.
**identity-service không tự gửi email** (chỉ phát event) ⇒ chỉ cần MỘT credential SMTP, thuộc ticketing-platform. Không có hai quota riêng.

**Credential**: `D:\Dev\project-secrets\resend.env` KHÔNG tồn tại (chỉ có `batch08`, `dev-auth3.env`). Biến còn thiếu: `MAIL_USERNAME` (=`resend`), `MAIL_PASSWORD` (API key), `MAIL_FROM` (sender), `MAIL_RECIPIENT_ALLOWLIST`. Không yêu cầu gửi key qua chat. Trạng thái Verified Domain: **chưa xác minh được** (cần Owner xác nhận trên Resend dashboard); chưa có domain ⇒ chỉ gửi thử tới địa chỉ chủ tài khoản Resend bằng sender thử nghiệm, không tuyên bố gửi được cho mọi khách.

## 4. Identity Email Security Review
- Identity chỉ lưu SHA-256 của token, vô hiệu token cũ khi resend, TTL 24h/1h, rate-limit 5 req/60s trên register/forgot/resend (có sẵn, không đổi).
- Audit: allowlist của audit-contract không có trường token; `AuditedUserUseCases` chỉ truyền token làm tham số, không ghi vào fact. ⇒ không lộ qua audit.
- **Khoảng trống (DR-10)**: raw token đi qua Kafka (`email-verification-requested`, `password-reset-requested`) theo thiết kế hiện hành của identity, nằm trong log retention của broker, và nay nằm tạm trong `notification_deliveries.payload` đến khi hàng đạt trạng thái cuối/hết hạn. Giảm thiểu đã làm: xoá payload khi terminal, không log token/email, bỏ qua token quá hạn. Loại bỏ hẳn cần đổi hợp đồng identity (ví dụ mã hoá payload hoặc Identity tự gửi mail) — **chưa làm, chờ TL quyết định**.
- Gửi lỗi không làm đổi trạng thái tài khoản/token (gửi bất đồng bộ sau commit của identity).
- Chống enumeration: endpoint forgot/resend phản hồi không tiết lộ tồn tại tài khoản (hành vi có sẵn của identity, không đổi trong B10).

## 5. Quota Management & Recipient Safety
- Guard 90/ngày, 2900/30 ngày (cấu hình). Hết quota ⇒ hàng ở PENDING, không tiêu attempt, metric `notification.delivery.quota_errors` tăng; lỗi 429/quota từ provider ⇒ retry theo lịch 1/5/15 rồi dừng (không vô hạn). Không chia account, không nâng gói.
- Test tự động chỉ chạy CAPTURE; không có đường nào gửi thật từ regression. Không seed dataset cùng lúc bật SMTP; hàng tồn/lịch sử không được gửi vì allowlist.

## 6. API (delta hợp đồng, chờ TL duyệt trước khi sửa docs/api)
1. `POST /api/manage/events/{eventId}/guests` nhận header tuỳ chọn `Idempotency-Key` (`[A-Za-z0-9_.:-]{1,64}`). Cùng key + cùng nội dung ⇒ `201` với cùng vé, không tiêu quota, không audit lần hai; cùng key + nội dung khác ⇒ `409`; key sai định dạng ⇒ `400`; request bị từ chối (quota...) nhả key. Không có header ⇒ hành vi cũ. Migration V28 `guest_invite_requests`.
2. `GET /api/manage/events/{eventId}/notifications?status=&type=&page=&size=` (ADMIN hoặc ORGANIZER sở hữu; size ≤ 100): `{items[{deliveryId,type,recipient(masked),status,attempts,nextAttemptAt,lastErrorCode,ticketId,createdAt,sentAt}],page,size,total}`. Không trả payload/lỗi chi tiết/địa chỉ đầy đủ.
(`docs/api/ticketing-platform.md` đang được B09 sửa dở ⇒ không đụng; cập nhật khi hợp nhất baseline.)

## 7. Metrics
`notification.deliveries{status}` (gauge từ DB), `notification.pending.oldest_age_seconds`, counters `notification.delivery.{sent,retry,failed,unknown,skipped,smtp_errors,quota_errors}`.

## 8. Migration
V27 `notification_deliveries`, V28 `guest_invite_requests`: forward-only, không sửa migration cũ, không xoá `ticket_email_deliveries`. **Số V27/V28 chưa được coordinator xác nhận**; chưa áp lên Development.
