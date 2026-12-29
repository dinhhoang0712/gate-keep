# Expected metrics — dataset của `Batch11ReportingIT`

Dataset dựng bằng SQL trực tiếp trên PostgreSQL cô lập (không qua service dưới test), số liệu kỳ vọng tính tay dưới đây và đối soát độc lập bằng truy vấn không join.
Dữ liệu tiếng Việt tự nhiên (tên sự kiện, người giữ vé, tên có dấu phẩy, tên `=SUM(1,1)`).

| Reservation | Provider / environment | Trạng thái | Loại vé × số lượng | amount | gross | discount |
|---|---|---|---|---|---|---|
| R1 | MOCK / MOCK_SIMULATED | COMPLETED | A (100.000) × 2 | 200.000 | 200.000 | 0 |
| R2 | FREE / FREE | COMPLETED | A × 1, coupon 100 % | 0 | 100.000 | 100.000 |
| R3 | MOCK / MOCK_SIMULATED | COMPLETED | B (10.001, bundle 2) × 1 đơn vị = 2 vé (5.001 + 5.000) | 10.001 | 10.001 | 0 |
| R4 | VNPAY / VNPAY_SANDBOX | REFUNDED | A × 1 (vé REFUNDED) | 100.000 | 100.000 | 0 |
| R5 | VNPAY / VNPAY_SANDBOX | REFUND_REQUIRED | A × 1 (vé VOID) | 100.000 | 100.000 | 0 |
| R6 | MOCK | FAILED | A × 1 (CANCELLED) | 100.000 | — | — |
| R7 | MOCK | PENDING | A × 1 (RESERVED) | 100.000 | — | — |
| — | GUEST | — | 1 vé GUEST ISSUED, giá 0 | — | — | — |

| Chỉ số | Kỳ vọng | Cách tính |
|---|---|---|
| grossSales | 510.001 | 200.000+100.000+10.001+100.000+100.000 |
| couponDiscount | 100.000 | chỉ R2 (chia lẻ bundle không phải giảm giá) |
| collected | 410.001 | R1+R2+R3+R4+R5 |
| refunded | 100.000 | R4 |
| refundRequired | 100.000 (1) | R5 |
| net | 310.001 | collected − refunded |
| revenue real / simulated / unknown | 0 / 310.001 / 0 | không có VNPAY_PRODUCTION |
| payments[] tổng count | 7 | mỗi payment đúng một lần |
| eligibleNow | 6 | t1, t2, vé FREE, 2 vé bundle, vé GUEST |
| checkedIn (từng vào) / attendedEligible / noShow | 4 / 3 / 3 | vé hoàn đã vào nhưng không còn eligible |
| scanAttempts | 8 | dòng INVALID_SIGNATURE không có event_id bị loại |
| ACCEPTED / DUPLICATE / rejected | 4 / 1 / 3 | TICKET_VOIDED + DEVICE_REVOKED + EVENT_NOT_ACTIVE |
| acceptedOnline / acceptedOffline | 3 / 1 | quan sát #1 trỏ tới ACCEPTED; quan sát #2 trỏ tới DUPLICATE (không tính) |
| attendanceRate | 0,5000 | 3 / 6 |
| offline: synced / provisional / confirmed / conflict | 3 / 2 / 1 / 1 | |
| offline latency (s) | avg 1400, p50 600, p95 3300, max 3600, negative 1 | mẫu [0, 600, 3600] (mẫu âm kẹp 0) |
| Analytics 7 ngày | collected 410.001, refunded 100.000, net 310.001, sold 6, free 1 | R2 là vé FREE; guest không có payment |
| Ranh giới múi giờ | R1 (200.000, 2 vé) rơi vào ngày địa phương `+07` khác ngày `UTC` | payment lúc 00:30+07 = 17:30Z hôm trước |
| Lượt xem | viewId X, X, Y, (không viewId) → tổng 3, series 2 | |
