# BATCH-10 — Decision Register

| ID | Vấn đề | Hiện hành / phát hiện | Phương án | Khuyến nghị | Rủi ro | AC ảnh hưởng |
|---|---|---|---|---|---|---|
| DR-01 | Phạm vi Guest Ticket | BA chỉ có invite (FR-GST-01); không có list guest/verify guest | A: giữ đúng BA, chỉ kiểm chứng + FE trạng thái. B: thêm API list guest | **A** (tự quyết, không cần chờ) | B vượt BA, đổi contract | AC-GST-01-* |
| DR-02 | Idempotency của invite khi client retry | Không có key; retry tạo vé trùng | A: `Idempotency-Key` header tùy chọn (thay đổi contract API). B: không đổi API, FE chặn double-submit + tài liệu hóa giới hạn | **B** trừ khi Owner muốn A | A đổi hợp đồng dùng chung | Quality gate "vé trùng do retry" |
| DR-03 | Durable delivery state + retry 1/5/15 phút (FR-NTF-01, NFR-07) | Chỉ có `ticket_email_deliveries(event_id)`; Kafka retry 30s rồi DLT | A: migration **V27** thêm bảng `notification_deliveries` (recipient, type, event_id, status PENDING/SENT/FAILED/UNKNOWN, attempts, next_attempt_at, last_error) + scheduler retry trong module notification, không đổi Kafka topology. B: chỉ chỉnh Kafka backoff (không đạt 1/5/15 phút, không có trạng thái hiển thị) | **A** | Cần số migration từ coordinator; schema mới là shared contract | AC-NTF-01-02/03, AC-NTF-02-02/03, NFR-07 |
| DR-04 | Thông báo hủy sự kiện (FR-NTF-02) | Không có event/đường gửi | A: tạo từ cùng transaction hủy: ghi dòng `notification_deliveries` PENDING cho từng recipient distinct (không cần topic mới ⇒ không đổi Kafka topology). B: topic outbox mới `event-cancelled` (đổi topology/event name — bị cấm) | **A** (phụ thuộc DR-03) | Danh sách recipient lớn trong 1 tx | AC-NTF-02-01..03 |
| DR-05 | API đọc trạng thái delivery cho Organizer/Admin/holder | Chưa có | Thêm endpoint GET read-only dưới `/api/manage/events/{id}/notifications` (+ FE bảng) | Thêm, đăng ký là delta hợp đồng API; Owner duyệt | Đổi route/DTO = shared contract | AC-NTF-02-02 |
| DR-06 | Void/waitlist email nuốt lỗi | Mất vĩnh viễn | Chuyển sang cùng cơ chế DR-03 | Sửa trong B10 sau DR-03 | — | BRule-027 |
| DR-07 | Giới hạn chống trùng khi crash sau SMTP accept | Không thể exactly-once với SMTP | Ghi trạng thái UNKNOWN/at-least-once; gửi lại có thể trùng; tài liệu hóa | Chấp nhận, ghi rõ | Email trùng hiếm | AC-NTF-01-03 |
| DR-08 | Dataset v9 | Số version chưa xác nhận | Coordinator xác nhận | — | — | Phase 11 |
| DR-09 | Cổng/ownership email verify/reset | Thuộc identity/UserEventListener | Không chuyển ownership | Giữ nguyên | — | — |

## Cần phản hồi để tiếp tục (blocking)
1. **DR-03/DR-04/DR-05**: Owner/TL duyệt thiết kế A (migration V27 `notification_deliveries`, scheduler retry trong module notification, endpoint GET trạng thái) và coordinator cấp số migration V27 (hoặc số khác).
2. **DR-02**: chọn A hay B.
Trong lúc chờ, các việc không cần quyết định có thể làm: chạy test mục tiêu xác minh guest invite + resend/void với `source=GUEST`, và giảm PII trong log notification.

## Cập nhật sau chỉ đạo TL (BATCH-10 implementation continuation)
- DR-02 → TL chọn phương án A (Idempotency-Key). Đã triển khai (V28).
- DR-03/04/05/06 → TL duyệt kiến trúc outbox→Kafka→notification_deliveries→worker, thông báo hủy qua deliveries, API trạng thái. Đã triển khai (V27).
- DR-10 (MỚI, mở): raw verification/reset token vẫn đi qua Kafka theo hợp đồng identity và nằm tạm trong `notification_deliveries.payload`. Đã giảm thiểu (xoá khi terminal, hết hạn thì bỏ qua, không log). Loại bỏ hoàn toàn cần đổi hợp đồng identity ⇒ chờ TL.
- DR-11 (MỚI, mở): mặc định CAPTURE làm app **từ chối khởi động** nếu MAIL_HOST của môi trường (ví dụ Development) không phải host capture. Trước khi triển khai Dev cần đặt MAIL_MODE tương ứng — việc của deployment, không do B10 tự làm.
- DR-12 (MỚI, mở): số migration V27, V28 cần coordinator xác nhận.
