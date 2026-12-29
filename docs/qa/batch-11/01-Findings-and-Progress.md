# 01 — Findings and Progress

| ID | Mức | Phát hiện | Xử lý | Trạng thái |
|---|---|---|---|---|
| F11-01 | P1 DEFECT | `couponDiscountCents` sai với bundle | sửa theo reservation | FIXED + test |
| F11-02 | P1 DEFECT | `noShow` trừ lẫn hai tập vé | sửa | FIXED + test |
| F11-03 | P1 | REFUND_REQUIRED không hiển thị / không nằm trong collected | thêm `refundRequired*`, collected gồm captured | FIXED + test |
| F11-04 | P1 | Analytics mất doanh thu lịch sử khi hoàn tiền; đếm vé FREE là "vé trả tiền" | series collected/refunded/net; `freeTickets` | FIXED + test |
| F11-05 | P1 MISSING | Lượt xem không khử trùng theo viewId; không có views theo ngày | V29 + `recordView` | FIXED + test |
| F11-06 | P2 DEFECT | `/views` 204 im lặng cho sự kiện nháp/đã kết thúc | 404 | FIXED + test (đổi hành vi, cần TL biết) |
| F11-07 | P2 DEFECT | CSV formula sau khoảng trắng đầu | `CsvWriter.startsLikeFormula` | FIXED + test |
| F11-08 | P2 DEFECT | timeline kẹp bucket thay vì 400 | 400 | FIXED + test |
| F11-09 | P2 MISSING | Check-in: unique, online/offline, thiết bị, conflict, latency; outcome EVENT_* không vào nhóm nào ở `/stats` | `/analytics` | DONE + test |
| F11-10 | P2 PERF | EXISTS theo từng dòng trên `offline_observations` = 3,1 s | viết lại, 5,5 ms | FIXED (đã đo trước/sau) |
| F11-11 | P3 | D-05 mở | triển khai phương án (b), chờ TL | OPEN (TL) |
| F11-12 | P3 | frontend/mobile chưa gửi `viewId` | ngoài phạm vi (không làm frontend) | OPEN → BATCH-13 |
| F11-13 | P3 | Dataset demo v10 (dry-run/apply/validate) chưa tạo | không cần cho kiểm chứng; OPTIONAL | OPEN (OPTIONAL) |
| F11-14 | Môi trường | `verify` đầy đủ lỗi do không đổi tên được `target\*.jar` khi repackage | chạy goal `test` mục tiêu; chạy lại `verify` ở cổng tích hợp khi jar không bị giữ | OPEN (môi trường) |

## Tiến độ Work Package
WP11-01 Metric Dictionary ✅ · WP11-02 Event & Ticket ✅ · WP11-03 Financial ✅ (VNPay thật vẫn tắt) · WP11-04 Check-in analytics ✅ · WP11-05 Advanced analytics: phân loại OPTIONAL/OUT_OF_SCOPE ✅ (không mở rộng) · WP11-06 API & authz ✅ · WP11-07 Query/data correctness ✅ · WP11-08 Test/dataset: test cục bộ ✅, Dataset v10 không tạo (D18).
