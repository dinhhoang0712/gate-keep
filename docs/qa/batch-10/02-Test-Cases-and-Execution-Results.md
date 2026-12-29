# BATCH-10 — Test cases & kết quả thực thi (lượt mục tiêu, local-first)

Môi trường: Maven từ source, PostgreSQL 16 và Kafka cp-kafka 7.5.0 bằng Testcontainers (cô lập, tự huỷ); SMTP là `EmailSenderPort` mock (CAPTURE) — **không gửi email thật**; không chạm Development; scheduler/worker tắt hoặc delay 1h, test gọi `runOnce()` với đồng hồ giả.
Không chạy full regression (dành cho cổng tích hợp cuối).

| Lượt | Lệnh (từ `backend`) | Kết quả |
|---|---|---|
| 1 | `-Dtest=MailFailureClassifierTest,MailSafetyPolicyTest,Batch10NotificationIT` | 2 lỗi thật: N03 (độ chính xác timestamp trong test), N10 (**lỗi sản phẩm**: thông báo hủy đọc tên/lý do trước khi flush ⇒ "no reason given") |
| 2–3 | `-Dtest=Batch10NotificationIT,InviteGuestsApplicationServiceTest,EventApplicationServiceTest` | Sửa N10 (truyền tên/lý do qua port), N03; G01 sai test (đổi thứ tự khách làm đổi tên). Lượt cuối: **Batch10NotificationIT 19/19 PASS** |
| 4 | `-Dtest=TicketEmailKafkaIT,Batch04ClosureIT,Batch06ClosureIT,Batch06LifecycleIT` | **44/44 PASS** (Kafka thật: 2; Batch04: 14; Batch06 closure: 13; lifecycle: 15) |
Đơn vị: MailFailureClassifierTest 5/5, MailSafetyPolicyTest 4/4, InviteGuestsApplicationServiceTest 6/6, EventApplicationServiceTest 10/10.

| ID | Kiểm chứng | FR/AC/BR | Kết quả |
|---|---|---|---|
| N01 | Email vé khách mời: QR inline, escape HTML tên, Idempotency key = delivery_id, payload xoá sau SENT | AC-NTF-01-01 | PASS |
| N02 | Kafka trùng ⇒ 1 dòng, 1 email, kể cả sau SENT | AC-NTF-01-03 | PASS |
| N03 | SMTP lỗi ⇒ retry 1/5/15 phút, cùng key, FAILED sau 4 lần, không retry thêm | AC-NTF-01-02, NFR-07 | PASS |
| N04 | SMTP phục hồi ở retry 1 ⇒ SENT, attempts=2 | AC-NTF-01-03 | PASS |
| N05 | Lỗi auth ⇒ FAILED ngay; timeout hết retry ⇒ UNKNOWN | BRule-027 | PASS |
| N06 | Crash worker: lease hết hạn ⇒ claim lại; fencing chặn zombie | — | PASS |
| N07 | 6 worker song song, 40 hàng: mỗi hàng claim đúng 1 lần | — | PASS |
| N08 | Vé không còn ISSUED ⇒ SKIPPED, không gửi QR | tích hợp B06 | PASS |
| N09 | Email void bền vững + retry (trước đây nuốt lỗi) | BRule-027 | PASS |
| N10 | Hủy sự kiện: 1 thông báo/địa chỉ, không trùng khi PATCH lại, không hứa hoàn tiền | AC-NTF-02-01/03 | PASS (sau sửa lỗi) |
| N11 | Token verify bị xoá sau gửi; token quá hạn không được gửi | PD-17 | PASS |
| N12 | Quota guard dừng không tiêu attempt | quota Resend Free | PASS |
| N13 | Dedup cũ `ticket_email_deliveries` được tôn trọng | bảo toàn dữ liệu | PASS |
| G01–G05 | Idempotency-Key: replay, 409 khác body, nhả key khi bị từ chối (rollback), 8 request đồng thời ⇒ 1 lần phát, key sai ⇒ 400 | FR-GST-01 | PASS |
| S01 | API trạng thái: masked, giới hạn organizer/admin, lọc/phân trang, 400 tham số sai | WP10-06 | PASS |
| K01–K02 | Kafka thật: bản ghi ⇒ 1 dòng PENDING (không có QR trong payload), redelivery không thêm; bản ghi lỗi ⇒ retry rồi `.DLT` | WP10-03 | PASS |
| U01–U09 | Phân loại lỗi SMTP; chính sách CAPTURE/SMTP (từ chối host lạ, bắt buộc STARTTLS + allowlist, chặn domain dành riêng) | Recipient safety | PASS |

## Chưa chạy / BLOCKED (không đánh PASS)
- Live Resend smoke: BLOCKED — thiếu `D:\Dev\project-secrets\resend.env` (biến cần: MAIL_USERNAME, MAIL_PASSWORD, MAIL_FROM, MAIL_RECIPIENT_ALLOWLIST), chưa xác minh domain, chưa có recipient do Owner xác nhận.
- Guest check-in online/offline + resend/void chéo: một phần đã phủ bởi Batch06ClosureIT/Batch06LifecycleIT (PASS); test offline sync (B08) với vé GUEST chưa chạy trong B10.
- Kafka redelivery thật của `waitlist-offered`, bundle email: PENDING_INTEGRATION (cổng B09–B10).
- Test riêng cho Identity (register→verify, reset, single-use): chưa chạy trong B10 (identity không đổi); mới chỉ đánh giá thiết kế.
- Kafka outage/crash-recovery của worker ở mức process thật: mới mô phỏng bằng lease; chưa có test kill process.
- Dataset v9 (WP10-08): chưa làm. Full backend regression, deployment snapshot: chưa (chờ cổng tích hợp).

## Findings
| ID | Mức | Nội dung | Trạng thái |
|---|---|---|---|
| F-10-01..04, 06 | Cao/TB | xem 01-Findings-and-Progress.md | Đã sửa (durable state, retry, void/waitlist, FR-NTF-02, status API, giảm PII trong log) |
| F-10-05 | TB | Invite không idempotent | Đã sửa (Idempotency-Key, V28) |
| F-10-08 | Cao | Thông báo hủy ban đầu dùng dữ liệu chưa flush (phát hiện bởi N10) | Đã sửa |
| F-10-09 | Mở | Raw token còn đi qua Kafka theo hợp đồng identity (DR-10) | Chờ TL |
| F-10-10 | Mở | MAIL_MODE=CAPTURE mặc định làm Dev từ chối khởi động nếu MAIL_HOST không phải host capture (DR-11) | Chờ deployment |

## Cập nhật cuối (2026-12-17) — thay thế các mục "Chưa chạy" cũ ở trên
- **Full backend regression: PASS** — `mvnw verify -Pintegration-tests` từ `backend`, BUILD SUCCESS; ticketing-platform 384 unit + 604 IT, 0 lỗi. Chi tiết: `final-report-vi.md`.
- `Batch10NotificationIT` 24/24, `TicketEmailKafkaIT` 3/3 (waitlist-offered redelivery và token xác minh đã mã hoá), `AesGcmTokenSealerTest` 3/3 (ticketing) và 3/3 (identity), identity `UserApplicationServiceTest` 20/20.
- Check-in khách online/offline với vé GUEST: `Batch07HttpIT` 9/9, `Batch08OfflineAuthorityIT` 9/9, `Batch08OfflineSyncIT` 20/20 — PASS.
- Vẫn NOT_EXECUTED: smoke Resend thật, dataset v9 apply/validate, test kill-process của worker, identity e2e, migration trên bản sao dữ liệu Dev.
