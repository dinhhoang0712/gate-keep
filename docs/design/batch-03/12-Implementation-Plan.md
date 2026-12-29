# 12 — Kế hoạch triển khai (work package)

Chi tiết task, phụ thuộc, tệp nguồn, kiểm thử và tiêu chí hoàn thành: `implementation-tasks.json` (36 task; kiểm tra tính nhất quán bằng validator). Chỉ **WP03-00** được ủy quyền; WP03-01 trở đi cần phê duyệt tiếp theo của TL.

| WP | Mục tiêu | Phụ thuộc |
|---|---|---|
| WP03-00 | Baseline, đóng băng thiết kế, readiness (hoàn thành, chờ TL duyệt) | — |
| WP03-01 | Hợp đồng API và validate (400/409/413/503) | WP03-00 |
| WP03-02 | Toàn vẹn DB: V14, guard-and-fail, preflight lặp lại | WP03-00 |
| WP03-03 | Vòng đời và toàn vẹn giao dịch: Clock, khóa Event-first, hủy, khóa ngày, bảo vệ tài chính tối thiểu | WP03-01, 02 |
| WP03-04 | Catalog công khai: phân trang, tìm kiếm, detail | WP03-01, 02 |
| WP03-05 | Quản trị event: danh sách quản lý, owner, xác minh authority | WP03-01, 02 |
| WP03-06 | Loại vé: guard vòng đời, checked arithmetic | WP03-01, 03 |
| WP03-07 | Banner và ảnh | WP03-01 |
| WP03-08 | Web hoàn thiện | WP03-04..07 |
| WP03-09 | Hồi quy và nghiệm thu; Dataset v2.0 seed và xác minh | WP03-03..08 |

Hồi quy bắt buộc sau triển khai (baseline BATCH-02, không tính là kết quả BATCH-03): Ticketing `mvnw verify` (224 test), Identity `verify` (38), Frontend `test:unit` (13) + `lint` + `build`, Playwright screen13–18/permissions và live-backend, `docker compose --env-file .env.example config --quiet`, `CatalogWriteStaleAuthorityTest`, `LifecycleIT`, `ReservationPaymentFlowIT`, `PaymentRecoveryIT`, `VnpayPaymentFlowIT`, BA validator.

Nhiệm vụ đầu tiên đề xuất khi được ủy quyền: **B03-WP01-T01** (ngoại lệ 400 + bản đồ ngoại lệ) và **B03-WP02-T01** (V14, song song, sau khi baseline xác nhận), rồi **B03-WP03-T01/T02** (Clock + API khóa) làm nền cho các thay đổi khóa.
