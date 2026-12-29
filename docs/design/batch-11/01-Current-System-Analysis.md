# 01 — Current System Analysis (PHASE 01)

Nguồn đã đọc: `AGENTS.md`; BA v2.1.1 (`docs/ba/03-SRS.md` FR-RPT-01..05, `04-Business-Rules.md` BRule-020/029, `06-Acceptance.md` AC-RPT-*, `20-Policy-Decisions.md` PD-12/14/15/16, `requirements-traceability.csv`);
`docs/design/consolidation-b01-b06/04,11,12` (D-05, F-04, XB-B11-01); `docs/design/batch-08/20-Cross-Batch-Obligations.md` (XB-B08-08);
module `reporting` (EventReportService, EventAnalyticsService, ReportController, ReportExportAudit, CsvWriter), `checkin` (stats/timeline, OfflineSyncService), migrations V1–V28, `docs/design|qa/batch-09|10`.

Trạng thái repository khi bắt đầu: nhánh `main`, 83 mục chưa commit (công việc B09/B10/B12 của các session khác — **không đụng tới**). Migration cao nhất V28 (B10). BATCH-11 dùng **V29**.

## Phạm vi BATCH-11 theo BA thực tế
FR-RPT-01 báo cáo sự kiện, FR-RPT-02 CSV, FR-RPT-03 theo dõi check-in, FR-RPT-04 ghi nhận lượt xem, FR-RPT-05 analytics theo ngày; BRule-020, BRule-029; D-05 (ngữ nghĩa doanh thu MOCK); XB-B08-08 (offline: NULL = unknown, timeline min(client, server)). Phần Technical Lead bổ sung (3 dashboard, drill-down, period comparison, check-in analytics sâu) đối chiếu ở `07-Decision-Register.md`.

## Bảng đối chiếu

| # | Hạng mục | Trạng thái trước batch | Bằng chứng / ghi chú |
|---|---|---|---|
| 1 | Quota/issued/reserved/remaining theo loại vé (FR-RPT-01) | IMPLEMENTED_VERIFIED | `LifecycleIT#theOrganizerReport…`; nay thêm kiểm chứng `Batch11ReportingIT` |
| 2 | Collected/refunded/net theo payment | PARTIAL | `REFUND_REQUIRED` (tiền đã thu, chờ hoàn) không có trong collected và không hiển thị nghĩa vụ riêng → trái AC-RPT-01-03/04 |
| 3 | `couponDiscountCents` | **DEFECT** | công thức `ticket_types.price − tickets.price` sai cho bundle (giá chia đều: 10001/2 vé → 5001+5000 bị tính "giảm giá" âm/dương). Sửa bằng gross theo reservation |
| 4 | Tách tiền thật / mô phỏng (D-05) | MISSING | MOCK được cộng vào một số duy nhất. Triển khai phương án (b) |
| 5 | `noShow` | **DEFECT** | `valid(ISSUED) − checkedIn(mọi trạng thái)`: vé đã vào rồi bị void/hoàn làm noShow thấp sai |
| 6 | "current eligible" trong report | MISSING | tính nội bộ nhưng không trả ra |
| 7 | Số lượng PENDING/FAILED payment | MISSING | WP11-03 yêu cầu; thêm `payments[]` |
| 8 | CSV: header ổn định, BOM, RFC4180, chống formula | IMPLEMENTED_VERIFIED | `CsvWriterTest` |
| 9 | CSV: formula sau khoảng trắng đầu (AC: "sau whitespace đầu") | **DEFECT** | `" =1+1"` không được prefix. Sửa |
| 10 | CSV audit `REPORT_EXPORTED` trước khi stream, refusal audit | IMPLEMENTED_VERIFIED | `Wp1205AuditIT` |
| 11 | CSV giới hạn dung lượng | OPTIONAL | số dòng bị chặn bởi quota sự kiện (≤ vài chục nghìn); stream, không giữ trong bộ nhớ; không thêm trần cứng |
| 12 | Authz `/report`, CSV, `/analytics`, `/stats`, `/timeline` | IMPLEMENTED_VERIFIED | `ManagementEndpointsSecurityTest` (USER 403, organizer khác 404, ADMIN qua `ManagementAccess`) |
| 13 | Check-in stats: acceptedCount là *lượt*, duplicate/deviceRejected/invalid | PARTIAL | `EVENT_CANCELLED`, `EVENT_NOT_ACTIVE` không vào nhóm nào → tổng các nhóm ≠ tổng lượt quét. `/stats` giữ nguyên (tương thích); nhóm đầy đủ ở `/analytics` |
| 14 | Unique attendees, online/offline xác nhận, thiết bị, conflict & latency offline | MISSING | thêm `/api/checkin/events/{id}/analytics` |
| 15 | Timeline `min(client, server)`, UTC, tăng dần | IMPLEMENTED_VERIFIED | code đọc; nay có test |
| 16 | Timeline `bucketMinutes` ngoài 1..1440 | **DEFECT** | bị kẹp im lặng, AC-RPT-03-02 yêu cầu 400. Sửa |
| 17 | Lượt xem khử trùng theo `viewId` (AC-RPT-04-01/03, BRule-029) | MISSING | `event_views` chỉ là bộ đếm; retry bị đếm lại. V29 |
| 18 | Lượt xem sự kiện nháp/không tồn tại (AC-RPT-04-02) | **DEFECT** | trả 204 im lặng; sự kiện đã kết thúc vẫn tăng. Sửa: 404 |
| 19 | Analytics: views theo ngày, refunded theo ngày, net | MISSING | FR-RPT-05 yêu cầu series views + collected/refunded; chỉ có sold+revenue |
| 20 | Analytics: "sold paid tickets" | **DEFECT** | đếm cả vé FREE; thêm `freeTickets` riêng |
| 21 | Analytics: refunded/REFUND_REQUIRED bị loại khỏi collected | **DEFECT** | chỉ lấy `COMPLETED` → hoàn tiền làm "biến mất" doanh thu lịch sử |
| 22 | Analytics: timezone/ranh giới ngày/zero-fill | IMPLEMENTED_UNVERIFIED → VERIFIED | AC-RPT-05-03 nay có test (17:30Z) |
| 23 | As-of timestamp | PARTIAL | report có `generatedAt`; analytics/check-in chưa → thêm `asOf` |
| 24 | Period comparison | MISSING (ngoài BA) | OPTIONAL; làm rẻ, opt-in `compare=true` |
| 25 | Drill-down JSON phân trang | OUT_OF_SCOPE / OPTIONAL | BA chỉ yêu cầu CSV; xem Decision Register |
| 26 | Dashboard Admin liên sự kiện | OPTIONAL | BA chỉ có báo cáo theo sự kiện, ADMIN xem được mọi sự kiện |
| 27 | Coupon / Bundle / Waitlist / Guest / Notification reports | OPTIONAL | BA không có FR báo cáo riêng. Dữ liệu đã có: coupon list (`redeemedCount`), waitlist list, `GET …/notifications` (B10). Gross/discount báo cáo tài chính đã tính coupon + bundle đúng |
| 28 | Audit Log không là nguồn số liệu | IMPLEMENTED_VERIFIED | mọi truy vấn đọc `tickets`, `payment_requests`, `checkin_records`, `offline_observations`, `event_view_log` |
| 29 | VNPay thật | OUT_OF_SCOPE | giữ tắt; mọi dữ liệu hoàn tiền trong test là dòng giả lập trong DB cô lập |
| 30 | Index mới | Không cần | bằng chứng query plan ở `06` |
