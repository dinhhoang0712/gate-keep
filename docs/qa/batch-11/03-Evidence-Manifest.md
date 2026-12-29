# 03 — Evidence Manifest

| Bằng chứng | Đường dẫn |
|---|---|
| Kết quả chạy mục tiêu (32 test) | `evidence/focused-run-2026-12-17.txt` |
| Query plan + thời gian (kèm phương án bị loại 3,1 s) | `evidence/query-performance.md` |
| Số liệu kỳ vọng độc lập | `expected-metrics.md` |
| Mã kiểm thử | `backend/ticketing-platform/src/test/java/com/ticketing/Batch11ReportingIT.java`, `Batch11QueryPlanIT.java`, `reporting/application/CsvWriterTest.java`, `catalog/web/EventExtrasSecurityTest.java`, `catalog/web/ManagementEndpointsSecurityTest.java` |
| Mã nguồn đổi | `reporting/application/{EventReportService,EventAnalyticsService,CsvWriter}.java`, `reporting/web/EventAnalyticsController.java`, `checkin/application/{port/CheckinAnalytics,port/GetCheckinAnalyticsUseCase,service/GetCheckinAnalyticsApplicationService,service/GetCheckinTimelineApplicationService}.java`, `checkin/web/CheckinDashboardController.java`, `shared/config/SecurityConfig.java`, migration `V29__event_view_log.sql` |
| Tài liệu API | `docs/api/ticketing-platform.md` |

Chưa commit / stage / push / deploy. Không đụng Development, Kafka, dữ liệu demo hay `.env`.
