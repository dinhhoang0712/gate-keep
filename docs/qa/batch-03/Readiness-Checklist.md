# BATCH-03 — Readiness checklist (trước khi triển khai WP03-01+)

Ký hiệu: ✅ đã xác minh · ⏳ chờ · ❌ chưa.

| # | Điều kiện | Trạng thái |
|---|---|---|
| 1 | Baseline Git `e9d5445`, tag `batch-02-v1.0`, nhánh `main` | ✅ |
| 2 | Hash BA khớp | ✅ |
| 3 | Rà delta `05222bc..e9d5445` | ✅ |
| 4 | Đồ thị khóa và giao thức Event-first (đọc tĩnh) | ✅ |
| 5 | Kiểm chứng PostgreSQL thật cho hàng đợi khóa (TC-CONC-12) | ⏳ (triển khai WP03-03) |
| 6 | Preflight migration trên bản sao cô lập; V14 nháp áp thành công; guard-and-fail chứng minh | ✅ (lặp lại trước khi áp thật) |
| 7 | Validator artifact PASS | ✅ (xem báo cáo) |
| 8 | TL duyệt đóng băng thiết kế | ⏳ |
| 9 | RB-1: BATCH-05 hoặc quy trình vận hành | ⏳ |
| 10 | D-16 (category 2 event hiện có), D-17 (artifact backup), D-18 (tràn tổng reservation), U-14 | ⏳ |
| 11 | BATCH-04 đồng ý đổi thứ tự khóa ở reserve | ⏳ |
| 12 | Chưa đọc: check-in dùng trạng thái event (F03-28) | ⏳ (BATCH-07) |
| 13 | Ủy quyền triển khai WP03-01 | ⏳ |
| 14 | Dataset v2.0: roster chốt, script seed được ủy quyền | ⏳ (sau migration) |
