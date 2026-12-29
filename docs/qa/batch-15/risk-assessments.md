# BATCH-15: đánh giá rủi ro các mục chuyển từ BATCH-14

Ngày 2026-12-18. Mỗi mục có kết luận, bằng chứng và tiêu chí chấp nhận. Mã nguồn Java chỉ đổi ở NOTIF-01 (một dòng `ORDER BY`).

## REL-01: relay outbox với nhiều bản sao

**Kết luận: không cần migration claim/lease. Đóng với ràng buộc vận hành: chạy một bản sao `ticketing-platform`, hoặc chấp nhận thứ tự gửi không bảo đảm giữa các bản sao.**

Mã (`OutboxRelayPublisher`, `SpringDataOutboxEventJpaRepository.findPendingForRelay`):

```sql
SELECT * FROM outbox_events WHERE published_at IS NULL ORDER BY id LIMIT :limit FOR UPDATE SKIP LOCKED
```

chạy trong một `@Transactional`, gửi Kafka, đánh dấu `published_at`, commit. Hệ quả:

| Yêu cầu | Với 2 bản sao | Lý do |
|---|---|---|
| Không mất sự kiện | đạt | dòng chỉ được đánh dấu sau khi gửi thành công; lỗi thì rollback và thử lại |
| Không gửi trùng do hai relay đua nhau | đạt | `SKIP LOCKED`: hai transaction nhận hai tập dòng rời nhau |
| Gửi trùng khi bản sao chết giữa gửi và commit | có thể (at-least-once) | consumer đã idempotent theo `event_id` |
| Thứ tự theo aggregate giữa các bản sao | **không bảo đảm** | bản sao B có thể gửi lô 401–800 trước khi A gửi lô 1–400 |
| Dòng đang gửi bị khóa | tối đa vài giây (`max.block.ms=5s`) | giữ một kết nối Hikari trong lúc gửi |

Bằng chứng mức cơ sở dữ liệu ([evidence/rel01/skip-locked-two-relays.txt](evidence/rel01/skip-locked-two-relays.txt)): hai phiên chạy đồng thời đúng truy vấn của relay trên PostgreSQL 16, 1000 dòng, lô 400: lô A = 1–400, lô B = 401–800, trùng 0, còn 200 dòng chờ lượt sau.

Dừng broker lúc 60 người mua đồng thời (BATCH-14): 360/360 thành công, relay giữ đúng 1 kết nối, outbox cạn sau 11 giây.

Tiêu chí chấp nhận khi muốn chạy nhiều bản sao: consumer chịu được sự kiện đến sai thứ tự giữa các aggregate khác nhau (đã đúng với `payment-completed`, `ticket-*`); với cùng một aggregate cần khóa partition theo `aggregate_id` và một relay duy nhất, hoặc bổ sung cột thứ tự. Chưa cần ở quy mô NFR-11 (60 người dùng đồng thời).

Chưa chạy: hai container `ticketing-platform` thật cùng lúc. Kết luận dựa trên đọc mã và kiểm chứng ngữ nghĩa `SKIP LOCKED` ở mức cơ sở dữ liệu.

## httpcore5 (CVE-2026-54399, CVE-2026-54428)

**Kết luận: không sửa trong B15; theo dõi. Mức: High theo CVSS, khả năng khai thác thấp.**

- `httpcore5`/`httpcore5-h2` 5.3.6 do AWS SDK (`apache5-client` → `httpclient5 5.5.2`) kéo vào `ticketing-platform`.
- Dùng làm **client** gọi object storage RustFS trong mạng Compose. Khai thác cần máy chủ độc hại phía bên kia (header không giới hạn; HPACK của HTTP/2). Kết nối tới RustFS là HTTP/1.1 nội bộ, không có đường đến từ người dùng.
- Bản sửa 5.4.3 / 5.5-beta2 chưa phải phiên bản AWS SDK đang dùng kéo vào. Ghim thủ công `httpcore5` khác với phiên bản SDK đã kiểm thử làm tăng rủi ro tương thích hơn là giảm rủi ro.
- Tiêu chí chấp nhận: khi bản AWS SDK kế tiếp kéo `httpcore5 ≥ 5.4.3`, nâng SDK, chạy `EventImage*` IT và kiểm tra tải ảnh; ghi `NOT_AFFECTED`/`FIXED` vào `docs/qa/batch-14/cve-inventory.md`. Điều kiện làm lại ngay: object storage chuyển sang dịch vụ bên ngoài không tin cậy.

## Ranh giới transaction (`EventImageService`, `AdminPaymentController`)

**Kết luận: không thêm `@Transactional`. Xác nhận bằng đọc mã.**

- `EventImageService`: I/O object storage cố ý nằm ngoài transaction (giữ kết nối DB trong lúc chờ mạng là lỗi). Mọi phương thức của `EventImageMetadataAdapter` là một câu lệnh đơn (autocommit), nên không có trạng thái nửa chừng cần transaction bao quanh. Thứ tự ghi: tải lên storage rồi mới ghi metadata; lỗi giữa chừng để lại object mồ côi, không để lại metadata trỏ vào object không tồn tại.
- `AdminPaymentController`: các lệnh đọc là câu lệnh đơn; mọi thay đổi trạng thái đi qua `AdminFinancialCaseApplicationService` có `@Transactional` ở cấp lớp.
- Rủi ro đã biết khác cùng loại: adapter JDBC không có transaction trong request có OSIV cần kết nối thứ hai và có thể làm cạn Hikari (đã sửa cho `OfflineSyncJdbcAdapter` và `OfflineAuthorityJdbcAdapter` ở BATCH-14). Quy tắc rà soát: adapter JDBC được gọi từ request thì hoặc có `@Transactional`, hoặc chỉ thực hiện một câu lệnh.

## NOTIF-01: thư bảo mật bị hạn mức mail chặn sau thư vé

**Kết luận: đã sửa bằng một thay đổi thứ tự claim, không đổi hợp đồng nào.**

`NotificationDeliveryJdbcAdapter.claimDue` chọn lô theo `ORDER BY next_attempt_at`; khi hạn mức (90/ngày, 2900/tháng) chỉ còn chỗ cho vài thư, thư xác minh email và đặt lại mật khẩu xếp sau thư vé cũ. Nay: `ORDER BY (notification_type IN ('EMAIL_VERIFICATION','PASSWORD_RESET')) DESC, next_attempt_at`. Hạn mức vẫn là một con số chung, tức là thư bảo mật vẫn không vượt hạn mức; chúng chỉ được ưu tiên cho các chỗ còn lại. Kiểm thử: `Batch10NotificationIT#N14b_securityMailsAreClaimedBeforeOlderTicketMailWhenTheQuotaLeavesRoomForOne` (kết quả ghi ở báo cáo cuối).

Còn lại (giữ nguyên, ghi nhận): ở môi trường demo mặc định `MAIL_HOST` là sandbox bên ngoài chưa có tài khoản, nên thư không giao đi được; `MAIL_MODE=CAPTURE` không gửi ra ngoài.

## CVE-2026-47884 / CVE-2026-47890 cho Identity và Audit

Xem [../batch-14/cve-inventory.md](../batch-14/cve-inventory.md). Mã bảo vệ: `ViewRenderingSurfaceIT` cho ba service (ticketing đã PASS ở B14; identity và audit: kết quả ở báo cáo cuối B15).
