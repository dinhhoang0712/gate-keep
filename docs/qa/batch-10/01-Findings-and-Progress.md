# BATCH-10 — Findings & Progress

Phase 01: HOÀN TẤT (đọc BA/code/test; chưa chạy test nào, chưa sửa code).
Chưa có kết quả test; không có mục nào được đánh PASS.

| ID | Mức | Phát hiện |
|---|---|---|
| F-10-01 | Cao | `handleTicketVoided`/`handleWaitlistOffered` nuốt exception ⇒ thông báo mất vĩnh viễn khi SMTP lỗi (BRule-027, NFR-07) |
| F-10-02 | Cao | Không có durable delivery state, retry 1/5/15 phút; sau DLT không có consumer ⇒ mất thông báo |
| F-10-03 | Cao | FR-NTF-02 (thông báo hủy sự kiện) chưa triển khai |
| F-10-04 | Trung bình | Không có trạng thái delivery cho UI |
| F-10-05 | Trung bình | Invite không có idempotency khi client retry |
| F-10-06 | Thấp | Log chứa email plaintext (PD-15) |
| F-10-07 | Ghi nhận | Crash sau SMTP accept trước commit ⇒ có thể gửi trùng (at-least-once), cần tài liệu hóa |
