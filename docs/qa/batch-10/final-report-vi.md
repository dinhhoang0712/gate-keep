# BATCH-10 — Báo cáo cuối: Guest Ticket, Notification & Email toàn hệ thống

Ngày: 2026-12-17 · Phiên: SESSION-B10 · Baseline: `00d9bd7` + working tree chưa commit (gộp B09 + B10)

**Trạng thái đề xuất: `READY_FOR_INTEGRATED_ACCEPTANCE_REVIEW` — có điều kiện.**
Backend, test tự động và full regression đạt. Các mục dưới "NOT_EXECUTED / BLOCKED" chưa chạy và không được tính là PASS. Phiên này không tự nghiệm thu, không stage/commit/tag/push, không deploy Development.

## 1. Kết quả tóm tắt

| Hạng mục | Trạng thái |
|---|---|
| WP10-01 Khôi phục build baseline | PASS |
| WP10-02 Guest Ticket + `Idempotency-Key` (V28) | PASS |
| WP10-03 Thông báo tin cậy (outbox → Kafka → `notification_deliveries` → worker → SMTP) (V27) | PASS |
| WP10-04 Tích hợp Resend (mã nguồn, chế độ an toàn, cấu hình) | PASS ở mức mã; gửi thật NOT_EXECUTED |
| WP10-05 Email toàn hệ thống (identity + ticketing, mã hoá token ở producer) | PASS ở mức unit/IT; e2e identity NOT_EXECUTED |
| WP10-06 API trạng thái thông báo + audit | PASS |
| WP10-07 Kiểm thử có mục tiêu | PASS |
| WP10-08 Dataset v9 + bàn giao | Seeder viết xong, chỉ `node --check` + dry-run; apply/validate NOT_EXECUTED |
| Cổng cuối: full backend regression | **PASS** (BUILD SUCCESS) |

## 2. Full backend regression

Lệnh: `.\mvnw.cmd -B -ntp verify -Pintegration-tests` từ `backend`, một lần duy nhất, trên working tree đã gộp B09 + B10.

| Module | Kết quả | Thời gian |
|---|---|---|
| audit-contract | SUCCESS | 5,6 giây |
| audit-service | SUCCESS | 2 phút 17 giây |
| identity-service | SUCCESS | 1 phút 49 giây |
| ticketing-platform | SUCCESS | 27 phút 21 giây |

ticketing-platform: 384 unit test + 604 integration test, 0 lỗi, 0 lỗi hệ thống, 0 bỏ qua. Không có dòng `FAILURE`/`ERROR` trong log. Cảnh báo WARN của Kafka producer chỉ xuất hiện khi Testcontainer đóng, không làm hỏng test nào.

Kiểm thử có mục tiêu đã chạy trước đó (đều PASS): `Batch10NotificationIT` 24/24, `TicketEmailKafkaIT` 3/3, `MailFailureClassifierTest` 5/5, `MailSafetyPolicyTest` 4/4, `AesGcmTokenSealerTest` ticketing 3/3 và identity 3/3, identity `UserApplicationServiceTest` 20/20, `InviteGuestsApplicationServiceTest` 6/6, `EventApplicationServiceTest` 10/10, `Batch04ClosureIT` 14/14, `Batch06ClosureIT` 13/13, `Batch06LifecycleIT` 15/15, `Batch07HttpIT` 9/9, `Batch08OfflineAuthorityIT` 9/9, `Batch08OfflineSyncIT` 20/20. Các IT của B07/B08 dùng vé GUEST thật, nên check-in khách online/offline đã được phủ.

## 3. Đã làm được

**Guest Ticket.** `POST` mời khách nhận header tuỳ chọn `Idempotency-Key` (`[A-Za-z0-9_.:-]{1,64}`). Gửi lại cùng key và cùng nội dung trả về đúng các vé cũ. Cùng key khác nội dung trả 409. Bị từ chối thì nhả key. 8 request đồng thời chỉ phát hành một lần. Migration `V28__guest_invite_requests.sql`.

**Thông báo tin cậy.** Giao dịch nghiệp vụ ghi outbox, Kafka chuyển, listener ghi hàng vào `notification_deliveries` (idempotent theo `dedup_key`) rồi mới ack. Worker nhận việc bằng `FOR UPDATE SKIP LOCKED` với lease 120 giây và cập nhật có rào chắn theo số lần thử. Nội dung email được dựng lúc gửi. Migration `V27__notification_deliveries.sql`; bảng cũ `ticket_email_deliveries` được giữ và vẫn được kiểm tra khi chống trùng.

- Retry: lần đầu cộng thêm 3 lần thử lại sau 1/5/15 phút (tối đa 4 lần).
- Lỗi vĩnh viễn → `FAILED` ngay. Lỗi quota/tạm thời → thử lại. Lỗi không rõ (timeout) hết lượt → `UNKNOWN`.
- `SKIPPED` khi lúc gửi không còn hợp lệ (vé không còn ISSUED, sự kiện đã huỷ, token hết hạn).
- `SENT` nghĩa là nhà cung cấp đã nhận thư, **không** đảm bảo thư vào hộp thư người nhận. Hệ thống không hứa exactly-once: nếu tiến trình chết sau khi SMTP nhận nhưng trước khi ghi `SENT` thì có thể gửi trùng. `Resend-Idempotency-Key` chỉ thu hẹp khoảng này (24 giờ).

**Quota.** Kiểm tra nguyên tử trong `claimDue` dưới `pg_advisory_xact_lock`, đếm số `SENT` trong ngày UTC, 30 ngày gần nhất và các hàng đang giữ lease. Mặc định 90/ngày và 2900/tháng (thấp hơn mức Free 100/3000). Test N14: 8 worker đồng thời với giới hạn 7 chỉ gửi đúng 7.

**An toàn người nhận.** `MAIL_MODE=CAPTURE` là mặc định và ứng dụng từ chối khởi động nếu host SMTP không phải host bắt thư. Chế độ `SMTP` bắt buộc có username, password, STARTTLS bắt buộc và danh sách người nhận được phép (hoặc `MAIL_ALLOW_ANY_RECIPIENT=true`). Không bao giờ gửi tới `example.com/.org/.net`, `.test`, `.invalid`, `.local`, `.localhost`, `.example`.

**Bảo vệ token (DR-10).** Identity mã hoá token xác minh email và đặt lại mật khẩu bằng AES-256-GCM (`v1.<keyId>.<iv>.<ct+tag>`, AAD = `purpose|eventId|email`) trước khi vào outbox/Kafka. Ticketing chỉ lưu dạng đã mã hoá và giải mã lúc dựng thư. Payload bị xoá khi hàng vào trạng thái cuối. Khoá lấy từ `NOTIFICATION_TOKEN_KEY` (base64 của 32 byte); thiếu hoặc sai khoá thì ứng dụng không khởi động. Token không nằm trong allowlist của audit.

**Thông báo huỷ sự kiện.** Một thư `EVENT_CANCELLED` cho mỗi địa chỉ chủ vé/người giữ chỗ (khử trùng theo `EVENT_CANCELLED:<eventId>:<email>`). Nội dung không khẳng định đã hoàn tiền. Huỷ sự kiện không phát `ticket-voided`, nên chỉ có một đường duy nhất, không trùng.

**API trạng thái.** `GET /api/manage/events/{eventId}/notifications?status=&type=&page=&size≤100`, địa chỉ nhận được che (`n***@g***.com`), giới hạn cho organizer/admin của sự kiện đó.

**Số liệu giám sát.** Bộ đếm `notification.delivery.{sent,retry,failed,quota_errors,smtp_errors,skipped,unknown}`, gauge `notification.deliveries{status}` và `notification.pending.oldest_age_seconds`.

## 4. Lỗi tìm thấy và đã sửa
- F-10-08 (cao): thông báo huỷ ban đầu đọc tên và lý do sự kiện trước khi JPA flush nên ghi "no reason given". Test N10 phát hiện; đã sửa bằng cách truyền `(eventId, eventName, reason)` từ service.
- F-B09-08: test-compile đỏ do các test email cũ — đã đóng, build sạch và regression đạt.
- Các lỗi test (độ chính xác thời gian µs/ns, thứ tự khách khi tính fingerprint, package-private support class) đã sửa; không phải lỗi sản phẩm.

## 5. Cấu hình và triển khai
- `.env.example` đã sắp lại và có khối "mail & notification (BATCH-10)". `.env` thật đã được cập nhật cục bộ (git-ignored, không in giá trị): khoá token, `MAIL_MODE=SMTP`, `smtp.resend.com:587`, `MAIL_FROM=onboarding@resend.dev`, giới hạn 90/2900, `MAIL_ALLOW_ANY_RECIPIENT=true`. `MAIL_PASSWORD` do Owner tự điền.
- `docker compose --env-file .env.example config --quiet` và với `.env` thật đều hợp lệ.
- Thứ tự triển khai: ticketing trước, identity sau (ticketing phải hiểu định dạng token đã mã hoá trước khi identity phát).
- Dev cần `NOTIFICATION_TOKEN_KEY` (bắt buộc) và quyết định `MAIL_MODE` (DR-11). Kế hoạch migration V27–V28 và ảnh chụp triển khai ở `docs/design/batch-10/04-Deployment-Snapshot-and-Migration-Plan.md`.

## 6. NOT_EXECUTED / BLOCKED / DEFERRED

| Mục | Trạng thái | Lý do |
|---|---|---|
| Gửi thật qua Resend (smoke live) | NOT_EXECUTED | Chưa có xác nhận của Owner về người nhận và số lượng; file `D:\Dev\project-secrets\resend.env` không tồn tại (cấu hình hiện nằm trong `.env`); domain chưa xác minh |
| Gửi tới người nhận bất kỳ | BLOCKED_EXTERNAL_CONFIGURATION | Sender `onboarding@resend.dev` chỉ gửi được tới email chủ tài khoản Resend; cần xác minh domain và đổi `MAIL_FROM` |
| Dataset v9 apply/validate | NOT_EXECUTED | Cần stack cô lập (cổng ≥ 58000); chỉ mới kiểm cú pháp, dry-run và việc từ chối cổng Dev |
| Test kill-process của worker | NOT_EXECUTED | Lease/fencing mới được chứng minh bằng test N06, chưa kill tiến trình thật |
| Identity end-to-end (đăng ký → xác minh, quên mật khẩu) | NOT_EXECUTED | Mới có test unit (20/20) |
| Kafka redelivery thật cho bundle và các loại email khác | NOT_EXECUTED | Đã phủ waitlist-offered, ticket-issued và email-verification |
| Chạy thử migration trên bản sao dữ liệu Dev | NOT_EXECUTED | Không đụng Development |
| Kiểm tra retention của broker Dev | NOT_EXECUTED | Không đụng Development |
| Giao diện quản lý thông báo | DEFERRED | BATCH-13 |
| Xoá token plaintext lịch sử trong `outbox_events` identity | DEFERRED | Cần TL duyệt; token cũ hết hạn trong ≤ 24 giờ và dùng một lần |

## 7. Quyết định và rủi ro cần TL
- **DR-10:** token mới được mã hoá; lịch sử Kafka/outbox/DLT không bị xoá. Chấp nhận rủi ro dư hay duyệt việc xoá dữ liệu cũ.
- **DR-11:** `CAPTURE` mặc định làm Dev từ chối khởi động nếu `MAIL_HOST` không phải host bắt thư.
- **DR-12:** điều phối viên xác nhận số migration V27/V28 (B09 đã xác nhận không dùng V27).
- Bật `MAIL_ALLOW_ANY_RECIPIENT=true` cùng tài khoản thật nghĩa là thao tác đăng ký/quên mật khẩu/đặt vé có thể gửi mail thật; nên cân nhắc trước khi dùng dữ liệu thật ở local.

## 8. Tài liệu liên quan
`docs/design/batch-10/README.md` (mục lục), `01`–`04` trong `docs/design/batch-10/`, `docs/qa/batch-10/01-Findings-and-Progress.md`, `docs/qa/batch-10/02-Test-Cases-and-Execution-Results.md`, `docs/api/ticketing-platform.md`.
