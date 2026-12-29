# 11 — Phụ thuộc chéo batch

Nguồn máy đọc được: `cross-batch-obligations.json` (15 mục, mỗi mục có chủ sở hữu). BATCH-03 **không** tuyên bố FR-EVT-10 hoàn tất.

| ID | Tham chiếu | Nội dung | Chủ sở hữu |
|---|---|---|---|
| XB-01 | FU-1 | Nhả hold chưa được bảo vệ ngay khi hủy (hiện chờ TTL) | BATCH-04 |
| XB-02 | FU-2 | Payment PENDING đối soát, đã thu thì REFUND_REQUIRED, nghĩa vụ bền | BATCH-05 |
| XB-03 | RB-1 | COMPLETED rồi hủy event: chuyển trạng thái/quy trình | BATCH-05 |
| XB-04 | FU-4 | Check-in từ chối event hủy (F03-28) | BATCH-07 |
| XB-05 | FU-5 | Thông báo người bị ảnh hưởng | Notification |
| XB-06 | FU-6 | Admin tra cứu nghĩa vụ | Admin/Reporting |
| XB-07 | FU-7 | Idempotency job hủy giữa chừng | BATCH-05/04 |
| XB-08 | F03-20 | Hold giữ TTL khi đổi lịch bán | BATCH-04 |
| XB-09 | F03-23 | PriceCalculator phân bổ theo toàn reservation | BATCH-04 |
| XB-10 | F03-24 | `InvalidEventChangeException` ở coupon/guest | BATCH-09 / Guest |
| XB-11 | U-03 | Giới hạn số tiền VNPay | BATCH-05 |
| XB-12 | FR-TYP-02 | Xem loại vé và báo giá | BATCH-04/09 |
| XB-13 | FR-EVT-10 | Nghĩa vụ hủy xuyên batch | BATCH-04/05/07 |
| XB-14 | F03-19 | Drift route-policy của `CurrentAuthorityFilter` | BATCH-03 và sau |
| XB-15 | U-07 | ADR khi thêm retention/archive vé | batch thêm retention |

Phụ thuộc BATCH-02 (đã chấp nhận `ACCEPTED_WITH_DEFERRED_DEPENDENCIES`, tag `batch-02-v1.0`): Current Authority (filter), cổng email đã xác minh cho payment mới (`PaymentEmailNotVerifiedException` → 403), `axiosClient` mới, dataset Identity 120 tài khoản. Phần BATCH-02 hoãn (WP-08B, FR-PAY-09 một phần) thuộc BATCH-05, không chặn BATCH-03.
