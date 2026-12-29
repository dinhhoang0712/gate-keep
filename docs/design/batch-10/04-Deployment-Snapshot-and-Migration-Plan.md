# BATCH-10 — Deployment snapshot, kế hoạch migration V27–V28 và bảo vệ token Identity

Trạng thái: **kế hoạch, chưa triển khai Development** (không tự triển khai; chờ Technical Lead).

## 1. Thay đổi cần triển khai
| Thành phần | Thay đổi |
|---|---|
| ticketing-platform | Flyway **V27** `notification_deliveries`, **V28** `guest_invite_requests`; worker gửi mail; consumer ghi hàng đợi; API trạng thái; `Idempotency-Key` cho mời khách; chính sách `MAIL_MODE`; giải mã token |
| identity-service | Niêm (AES-256-GCM) token xác minh/reset trước khi vào outbox/Kafka; **không đổi DB, không đổi route** |
| Cấu hình | `.env`: **`NOTIFICATION_TOKEN_KEY`** (bắt buộc, cùng giá trị cho 2 service), `NOTIFICATION_TOKEN_KEY_ID`, `MAIL_MODE`, `MAIL_*`; `docker-compose.yml` truyền các biến này |
| Không đổi | topic Kafka, bảng audit, audit-contract (chỉ delta `coupon_id` của B09), route hiện có, VNPay/Force Outcome (vẫn tắt) |

## 2. Migration V27–V28 (forward-only, additive)
- V27: `CREATE TABLE notification_deliveries` + 3 index. V28: `CREATE TABLE guest_invite_requests` (FK `events`). Không `ALTER` bảng hiện có, không khoá dài, không xoá/đổi dữ liệu; `ticket_email_deliveries` giữ nguyên (vẫn là bản ghi khử trùng cũ, được `enqueue` tham chiếu).
- Điều kiện trước: Flyway `ticketing_platform` của Development ở **V26** (theo báo cáo B08/B09; **chưa kiểm tra trực tiếp**, không chạm Dev); không có migration khác chiếm V27/V28 trong cây (đã kiểm tra: B09 không có migration; số vẫn **chờ coordinator xác nhận**).
- Kiểm chứng: Testcontainers áp V1..V28 sạch (toàn bộ IT bên dưới chạy Flyway thật, `ddl-auto=validate`). Chưa chạy trên bản sao dữ liệu Development.
- Lùi: ứng dụng cũ bỏ qua hai bảng mới (an toàn), nhưng Flyway của ứng dụng cũ sẽ không xoá chúng. Lùi code = triển khai lại image cũ; không cần `DROP`. Không có bước phá huỷ.
- Hàng tồn: không có hàng nào được tạo từ dữ liệu lịch sử ⇒ **không có email nào tự động gửi lại cho dữ liệu cũ**.

## 3. Thứ tự triển khai bắt buộc (tương thích hợp đồng token)
1. Sinh khoá: `openssl rand -base64 32` (hoặc PowerShell trong `.env.example`), đặt vào `.env` **ignored** — không commit, không dán vào chat/báo cáo.
2. Triển khai **ticketing-platform trước**: consumer nhận cả `tokenCiphertext` (mới) lẫn `token` plaintext (sự kiện cũ còn trôi — được niêm ngay khi ghi hàng đợi).
3. Sau đó triển khai **identity-service**: từ lúc này producer chỉ phát `tokenCiphertext`.
   *Làm ngược thứ tự thì ticketing cũ không đọc được token niêm ⇒ email xác minh/reset hỏng.*
4. Đặt `MAIL_MODE` phù hợp: Development đang dùng `MAIL_HOST` nào chưa kiểm tra; ở CAPTURE mà host không phải host capture thì **ứng dụng không khởi động** (cố ý). Chỉ bật `SMTP` khi Owner cho phép và đã có allowlist.
5. Xoay khoá: đổi `NOTIFICATION_TOKEN_KEY(_ID)` làm các email xác minh/reset **chưa gửi** không giải mã được (đi vào `FAILED`/DLT) — người dùng chỉ cần yêu cầu link mới. Không có khoá cũ song song (chủ ý đơn giản; cần thì bổ sung sau).

## 4. Đánh giá token plaintext lịch sử (không xoá tuỳ tiện)
| Nơi | Có thể còn token plaintext? | Rủi ro còn lại | Hành động |
|---|---|---|---|
| Kafka topic `email-verification-requested`, `password-reset-requested` | Có, các bản ghi trước ngày chuyển đổi, đến hết retention của broker | Token chỉ dùng 1 lần và hết hạn sau **24h (xác minh) / 1h (reset)** ⇒ sau 24h kể từ cutover mọi token plaintext lịch sử đã vô hiệu | Không xoá topic/offset. Ghi nhận hạn chế. Retention thực tế của broker Dev **chưa kiểm tra** |
| Topic `.DLT` của hai topic trên | Có thể, nếu từng có bản ghi lỗi | Như trên | Không xoá; bản ghi hết hạn sau 24h |
| `outbox_events` của identity (hàng đã publish) | Có, payload JSON cũ | Như trên; cần quyền DB để đọc | **Không tự chỉnh.** Nếu TL muốn che: script `UPDATE` một lần sau cutover+24h, cần TL duyệt — **NOT_EXECUTED** |
| `notification_deliveries` | Không (chỉ chứa token đã niêm; plaintext cũ được niêm khi nạp) | — | — |
| Log/Audit | Không: audit-contract không có trường token; log không ghi token/URL chứa token | — | Kiểm tra bằng test (IT N11, unit identity) |
Kết luận: sau cutover, **không còn plaintext mới** ở outbox/Kafka/DLT/bảng hàng đợi; plaintext lịch sử tự vô hiệu sau ≤24h do hết hạn + dùng một lần.

## 5. Hạn chế còn lại (nói thẳng)
- Người vận hành có cả khoá và dữ liệu vẫn giải mã được token (đúng với mọi mã hoá ở tầng ứng dụng); khoá nằm trong biến môi trường của hai container.
- `SENT` ≠ đã vào hộp thư; có thể gửi trùng khi crash giữa lúc nhà cung cấp nhận và lúc ghi `SENT`.
- Live Resend **chưa chạy**: `BLOCKED_EXTERNAL_CONFIGURATION` (thiếu `D:\Dev\project-secrets\resend.env`; kiểm tra bằng `node backend/ticketing-platform/scripts/check-mail-env.mjs <file>`, chỉ in tên biến). Verified Domain chưa xác minh được.
