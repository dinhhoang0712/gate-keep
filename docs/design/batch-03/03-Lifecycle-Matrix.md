# 03 — Ma trận vòng đời event (time-aware)

`timeEligible := endsAt > now` (một `Clock` cho mỗi request). Trạng thái lưu và điều kiện thời gian là hai trục độc lập. Cửa sổ bán là nửa mở `[salesStartAt, salesEndAt)`. Một event PUBLISHED có `endsAt <= now` được coi là đã kết thúc (không cần job COMPLETED).

| Thao tác | DRAFT còn hạn | DRAFT hết hạn (U-05) | PUBLISHED còn hạn | PUBLISHED hết hạn | COMPLETED | CANCELLED |
|---|---|---|---|---|---|---|
| Sửa trường khác ngày | 200 | 409 | 200 | 409 | 409 | 409 |
| Sửa ngày | 200 nếu chưa có `tickets` | 409 | 200 nếu chưa có `tickets`; có → 409 | 409 | 409 | 409 |
| Publish | 200 | 409 | no-op 200 | 409 | 409 | 409 |
| Hủy (cần `reason`) | 200 | 409 | 200 | 409 | 409 | 200 idempotent, giữ metadata gốc |
| Tạo loại vé | 200 | 409 | 200 | 409 | 409 | 409 |
| Phát vé mời | theo BATCH Guest | 409 | cho phép | 409 | 409 | 409 |
| Reserve (BATCH-04) | 409 | 409 | theo cửa sổ bán | 409 | 409 | 409 |
| List công khai | ẩn | ẩn | hiện | ẩn | ẩn | ẩn |
| Detail công khai | 404 | 404 | 200 | 404 | 404 | 404 |
| Detail người quản lý | 200 | 200 | 200 | 200 | 200 | 200 |

Quy tắc chung: quyền (404 nếu ngoài phạm vi) và validate đầu vào luôn chạy trước ma trận. Không thêm giới hạn `startsAt` riêng cho PATCH (U-04). `@Future` chỉ ở POST. Ngày "không đổi" (so sánh sau chuẩn hóa `truncatedTo(MICROS)`, so theo instant) không phải là thay đổi. Cam kết lịch sử = `EXISTS(tickets WHERE event_id=?)` ở **mọi trạng thái, kể cả CANCELLED** (U-07; không có `DELETE` trên `tickets` trong `src/main`; không thêm marker; ADR bắt buộc khi thêm retention/archive).
