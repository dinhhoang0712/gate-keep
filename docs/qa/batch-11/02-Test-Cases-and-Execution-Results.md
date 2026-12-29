# 02 — Test Cases and Execution Results

Môi trường: máy local, PostgreSQL 16 qua Testcontainers cô lập (không Kafka, không Development, không email). Chạy **mục tiêu**, không chạy full regression (cổng tích hợp chung B09+B10+B11 còn lại, xem final report).
Thời điểm: 2026-12-17. Lệnh: `.\mvnw.cmd -B -ntp -pl ticketing-platform -am test -Dtest=<lớp>` từ `backend`. Kết quả thô: `evidence/focused-run-2026-12-17.txt`.

| Lớp / test | Số test | Kết quả |
|---|---|---|
| `Batch11ReportingIT` | 13 | PASS |
| `Batch11QueryPlanIT` | 1 | PASS (sinh `evidence/query-performance.md`) |
| `CsvWriterTest` | 6 (1 mới) | PASS |
| `EventExtrasSecurityTest` | 5 (1 mới, 1 sửa chữ ký) | PASS |
| `ManagementEndpointsSecurityTest` | 7 (assert `/analytics` thêm) | PASS |
| `LifecycleIT#theOrganizerReportAddsUp…` (Kafka + PG Testcontainers) | 1 | PASS (hồi quy báo cáo sau khi đổi record) |

Chưa chạy (và không tuyên bố PASS): toàn bộ regression backend, `Wp1205AuditIT` (REPORT_EXPORTED không đổi), frontend/mobile (không đụng), `docker compose config` (không đổi cấu hình), identity-service (không đổi). Lệnh `verify` đầy đủ của AGENTS.md **chưa chạy**: khi thử `verify -Pintegration-tests`, bước `spring-boot:repackage` lỗi *Unable to rename target\ticketing-platform-0.0.1-SNAPSHOT.jar* (không đổi tên được file jar — nhiều khả năng đang bị tiến trình khác giữ; chưa điều tra, không phải lỗi biên dịch hay test); các test ở trên chạy bằng goal `test`.

## Test case → kết quả

| ID | Kịch bản | Kỳ vọng | Test | KQ |
|---|---|---|---|---|
| TC-B11-01 | Bảng tài chính: paid, FREE+coupon, bundle lẻ, hoàn xác nhận, REFUND_REQUIRED, FAILED, PENDING | collected 410001, refunded 100000, net 310001, discount 100000, gross 510001, bất biến cộng; đối soát SQL độc lập | `financialTotalsMatch…` | PASS |
| TC-B11-02 | Tách thật/mô phỏng | real 0, simulated 310001; tổng = net | cùng | PASS |
| TC-B11-03 | Không tính trùng payment | tổng `payments[].count` = 7 | cùng | PASS |
| TC-B11-04 | Phân biệt vé | eligibleNow 6, guest 1, refunded 1, voided 1; = đếm SQL độc lập | `ticketCountsKeep…` | PASS |
| TC-B11-05 | No-show | checkedIn 4, attendedEligible 3, noShow 3 | `noShowUsesOnly…` | PASS |
| TC-B11-06 | Dữ liệu rỗng | toàn 0/null, không lỗi | `reportOfAnEventWithNoData…` | PASS |
| TC-B11-07 | CSV | `'=SUM`, dấu phẩy trong tên, không QR/key/token, 7 dòng payment | `csvExportDefuses…`; `CsvWriterTest` | PASS |
| TC-B11-08 | Check-in: attempts, unique, online/offline, duplicate, rejected, tỷ lệ | 8/4/3+1/1/3/0,5 | `checkinAnalyticsSeparates…` | PASS |
| TC-B11-09 | Thiết bị | tổng thiết bị = tổng sự kiện | `deviceStatistics…` | PASS |
| TC-B11-10 | Offline sync | conflict 1, latency avg/p50/p95/max, skew 1; observation chưa xác nhận không thành check-in | `offlineSyncReports…` | PASS |
| TC-B11-11 | Timeline | 0 và 1441 → 400; tăng dần; tổng bucket khớp | `timelineBuckets…` | PASS |
| TC-B11-12 | Series ngày + múi giờ | 17:30Z ↔ +07 khác ngày; tổng = Σ ngày = report | `dailySeriesIs…` | PASS |
| TC-B11-13 | So sánh kỳ | previous có khi `compare=true`, null khi không | `periodComparison…` | PASS |
| TC-B11-14 | Tham số sai | days 8 / timezone sai → 400 | `analyticsRejects…` | PASS |
| TC-B11-15 | Lượt xem | X,X,Y,null → 3 (series 2); DRAFT / không tồn tại → 404, không tăng | `viewsAreDeduplicated…` | PASS |
| TC-B11-16 | HTTP: viewId trong body, UUID sai → 400 | | `EventExtrasSecurityTest` | PASS |
| TC-B11-17 | Phân quyền `/analytics` check-in: USER 403, organizer khác 404, không gọi use case | | `ManagementEndpointsSecurityTest` | PASS |
| TC-B11-18 | Hiệu năng | < 3 s ở 40× workload; plan lưu | `Batch11QueryPlanIT` | PASS |

Không kiểm thử được trong batch: refund thật qua VNPay (giữ tắt; dữ liệu hoàn tiền là dòng giả lập), tải đồng thời lên báo cáo (chỉ đọc), replay Kafka (module sở hữu đã có test riêng).
