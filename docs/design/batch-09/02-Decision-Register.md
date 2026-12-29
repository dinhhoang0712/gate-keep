# 02 — Business / Technical Decision Register

| ID | Nội dung | Trạng thái | Ghi chú |
|---|---|---|---|
| DEC-B09-01 | Bundle đa thành phần (nhiều ticket type/bundle, lock-order liên-type) | **OPEN – cần Owner/BA** | BA chỉ có bundle đồng nhất `bundle_size`. Thêm bundle đa thành phần = đổi nghiệp vụ + schema + API (hợp đồng dùng chung). KHÔNG làm khi chưa duyệt. |
| DEC-B09-02 | Giới hạn coupon theo người dùng | OPEN – BA không có | Không triển khai. Cần thêm bảng redemption nếu duyệt (migration V27). |
| DEC-B09-03 | Cộng dồn coupon / hoàn lượt khi refund sau issuance | Đã chốt bởi BA | 1 coupon/reservation; hủy hold hợp lệ restore đúng 1 lần; refund sau issuance KHÔNG restore. Giữ nguyên. |
| DEC-B09-04 | Biên hiệu lực coupon `[from, until)` | RESOLVED (kỹ thuật) | Theo CPN-01 target behavior; sửa Coupon.assertUsableFor. Tác động: coupon dùng đúng tại `validUntil` nay bị từ chối. |
| DEC-B09-05 | Tạo coupon với ticketTypeId của event khác → 404 (không phải 400/409) | Giữ nguyên | AC cho phép "409 hoặc 400"; 404 "ẩn tồn tại" là hành vi đã chấp nhận ở BATCH-04; không đổi contract. Nếu BA muốn 400 → cần quyết định. |
| DEC-B09-06 | Dataset V8, Web functional QA, Playwright | DEFERRED trong checkpoint này | Cần xác nhận phạm vi (xem báo cáo cuối) trước khi chạy seed lên Dev. |
| DEC-B09-07 | `coupon_id` trong audit | RESOLVED (TL): thêm vào allowlist 2 action hiện có, không action mới |
| DEC-B09-08 | `join` dùng `Instant.now()` thay vì `Clock` | Ghi nhận, không sửa | Thấp; đổi cùng đợt khi cần test thời gian. |
