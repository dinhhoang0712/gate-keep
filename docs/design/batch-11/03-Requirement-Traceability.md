# 03 — Requirement Traceability

| FR / AC | Yêu cầu (tóm tắt) | Triển khai | Test | Trạng thái |
|---|---|---|---|---|
| FR-RPT-01 / AC-RPT-01-01 | paid + FREE + GUEST + paid refunded → collected 5.000.000, refunded 5.000.000, net 0; guest không tăng tiền | `EventReportService.report` (finance CTE) | `Batch11ReportingIT#financialTotals…` (R4 hoàn: collected giữ, refunded tăng, net giảm; FREE/GUEST không tạo tiền) | PASS |
| AC-RPT-01-02 | B đọc báo cáo A → 404 | `ManagementAccess.assertCanManage` | `ManagementEndpointsSecurityTest#anOrganizerManagingSomeoneElsesEvent…` | PASS (đã có) |
| AC-RPT-01-03/04 | REFUND_REQUIRED chưa xác nhận: không cộng refunded, nghĩa vụ hiển thị riêng, captured history không đổi | `refundRequiredCents/Count`, `payments[]` | `Batch11ReportingIT#financialTotals…` | PASS |
| D-05 (b) | tiền mô phỏng ≠ tiền thật | `revenue{real,simulated,unknown}` | cùng test | PASS (chờ TL xác nhận D-05) |
| FR-RPT-02 / AC-RPT-02-01/03 | CSV UTF-8 BOM, RFC4180, tên `=SUM(1,1)` được prefix, tiếng Việt có dấu phẩy/quote; không QR/key | `CsvWriter`, `EventReportService.write*Csv` | `CsvWriterTest` (6), `Batch11ReportingIT#csvExport…`, `LifecycleIT#theOrganizerReport…` | PASS |
| AC-RPT-02-02 | organizer khác export → 404, không dữ liệu | `ReportController.authorizeExport` | `ManagementEndpointsSecurityTest`, `Wp1205AuditIT` | PASS (đã có) |
| FR-RPT-03 / AC-RPT-03-01 | vé nhiều lượt: accepted 2, duplicate 1, totalIssued 1 | `/stats`, `/analytics` | `Batch11ReportingIT#checkinAnalytics…`; `LifecycleIT#aMultiEntryPass…` | PASS |
| AC-RPT-03-02 | bucket 0/1441 → 400; organizer B → 404 | `GetCheckinTimelineApplicationService` | `Batch11ReportingIT#timeline…`, `ManagementEndpointsSecurityTest` | PASS |
| AC-RPT-03-03 | timeline dùng min(client, server); event chưa xác minh không vào dashboard | timeline `LEAST`; `event_id NULL` bị loại | `Batch11ReportingIT#timeline…`, `#checkinAnalytics…` (dòng INVALID_SIGNATURE không event) | PASS |
| FR-RPT-04 / AC-RPT-04-01/03 | viewId X một lần; retry X không tăng; reload Y tăng | V29 `event_view_log`, `EventAnalyticsService.recordView` | `Batch11ReportingIT#viewsAreDeduplicated…`, `EventExtrasSecurityTest` | PASS |
| AC-RPT-04-02 | DRAFT / UUID sai → 404/400, không tăng | `recordView` | cùng test | PASS |
| FR-RPT-05 / AC-RPT-05-01 | 7 bucket, đúng ngày local, zero-fill, tiền đúng | `EventAnalyticsService.analytics` | `Batch11ReportingIT#dailySeries…` | PASS |
| AC-RPT-05-02 | B đọc A / days 8 / timezone sai → 404/400 | controller + service | `ManagementEndpointsSecurityTest`, `Batch11ReportingIT#analyticsRejects…` | PASS |
| AC-RPT-05-03 | 17:30Z = 00:30+07 hôm sau, UTC vs +07 | cùng | `Batch11ReportingIT#dailySeries…` | PASS |
| BRule-020 | doanh thu từ payment xác nhận (mô phỏng/sandbox), CSV an toàn | metric dictionary B | cùng | PASS |
| BRule-029 | analytics unique theo viewId, bucket theo timezone, không phụ thuộc luồng mua | cùng | cùng | PASS |
| XB-B08-08 | offline NULL = unknown; min(client, server) | check-in analytics | `Batch11ReportingIT#offlineSync…` | PASS |
| PD-15 | không password/token/QR/device key trong CSV/log | CSV chỉ cột nghiệp vụ; `/analytics` không trả key | `Batch11ReportingIT#csvExport…` | PASS |
| AE-RPT-001 | audit REPORT_EXPORTED trước stream | `ReportExportAudit` (không đổi) | `Wp1205AuditIT` | PASS (đã có, không chạy lại trong batch này) |
| NFR/WP11-07 | truy vấn hiệu quả | xem 06 | `Batch11QueryPlanIT` | PASS |
