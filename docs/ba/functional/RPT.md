# FSD — Reporting & Analytics

**BA Baseline v2.2.0 — DECIDED_FOR_COURSE_SCOPE** · 18/12/2026. Quyết định BA được ủy quyền, không phải xác nhận của khách hàng/giảng viên. Trạng thái triển khai theo dõi ở sổ BA-29.

Đặc tả dưới đây là hành vi mục tiêu. Existing interface là điểm audit; route mới được đánh dấu proposed. Không phải yêu cầu phải tạo màn hình hoặc bảng DB mới cho mọi FR.

## FEAT-RPT-01 — Xem báo cáo sự kiện

| Thuộc tính | Đặc tả |
| --- | --- |
| Requirement / Story | FR-RPT-01 / US-RPT-01 |
| Actor / outcome | Organizer/Admin / BO-05 |
| Priority / origin | Must / RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| Precondition | Đúng quyền |
| Input | eventId,JWT |
| Target behavior | Owner/Admin report quota/issued/reserved/remaining, guest/refund/void/current eligible/checkedIn unique, verified captured/refunded money, và unresolved/refund-required obligation riêng. Unresolved obligation không được tính là refunded hoặc giảm collected history. Count lịch sử quota khác current ISSUED; no QR. |
| Success postcondition | collected5000000, refunded5000000, net0; guest không tăng tiền. |
| Failure guarantee | 404; không lộ dữ liệu. |
| Interface audit lead | GET /api/manage/events/{eventId}/report |
| Policy IDs | PD-12, PD-15, PD-16 |
| Applicable layers | BE, API, WEB, MOBILE, QA |
| Source candidate | [EventReportService.java](https://github.com/SE2026-30-2/reliable-event-ticketing/blob/cbb099ed650dd603fee5e03a798c63ebaff5377a/backend/ticketing-platform/src/main/java/com/ticketing/reporting/application/EventReportService.java) |
| Implementation / verification | UNKNOWN / NOT_RUN |

### Acceptance scenarios
| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-RPT-01-01 / TC-RPT-01-01 | Một paid 5000000, một FREE, một GUEST, paid refunded confirmed | report | collected5000000, refunded5000000, net0; guest không tăng tiền. |
| AC-RPT-01-02 / TC-RPT-01-02 | B đọc report A | GET | 404; không lộ dữ liệu. |
| AC-RPT-01-03 / TC-RPT-01-03 | Payment REFUND_REQUIRED/timeout chưa confirmed | report | không cộng refunded; không suy giá hiện tại thành doanh thu. |
| AC-RPT-01-04 / TC-RPT-01-04 | Payment unresolved hoặc REFUND_REQUIRED chưa có provider-confirmed refund | view report | hiển thị obligation/status riêng; refundedCents không tăng cho obligation chưa confirmed; captured history không bị viết lại. |

### Cross-layer acceptance obligations
- **BE**: Thực thi target behavior và policy ở server; xác minh identity/ownership/state, không tin dữ liệu tự khai.
- **API**: Kiểm tra request/response và error semantics trong AC; giữ contract cũ nếu tương thích, delta có version/impact.
- **WEB**: Hiển thị action đúng quyền/trạng thái, input validation, loading/empty/error, không lặp thao tác; AC quan sát được.
- **MOBILE**: Cùng behavior Web/API; native offline/storage/camera/payment/share phải kiểm tra thật nếu áp dụng.
- **QA**: Thực thi các TC liên kết, lưu build SHA, fixture, actual, oracle và bằng chứng; chưa chạy.
## FEAT-RPT-02 — Xuất CSV

| Thuộc tính | Đặc tả |
| --- | --- |
| Requirement / Story | FR-RPT-02 / US-RPT-02 |
| Actor / outcome | Organizer/Admin / BO-06 |
| Priority / origin | Should / RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| Precondition | Đúng quyền |
| Input | eventId, export attendees hoặc payments |
| Target behavior | Owner/Admin; 2 file UTF-8 BOM CSV RFC4180; header ổn định, quote/escape comma/newline/quote; prefix apostrophe nếu ô text sau whitespace đầu là =,+,-,@; không QR/token. |
| Success postcondition | CSV parse đúng; tên được prefix; payments theo confirmed values. |
| Failure guarantee | 404, không có file dữ liệu. |
| Interface audit lead | GET /api/manage/events/{eventId}/attendees.csv; GET /api/manage/events/{eventId}/payments.csv |
| Policy IDs | PD-15 |
| Applicable layers | BE, API, WEB, MOBILE, QA |
| Source candidate | [EventReportService.java](https://github.com/SE2026-30-2/reliable-event-ticketing/blob/cbb099ed650dd603fee5e03a798c63ebaff5377a/backend/ticketing-platform/src/main/java/com/ticketing/reporting/application/EventReportService.java) |
| Implementation / verification | UNKNOWN / NOT_RUN |

### Acceptance scenarios
| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-RPT-02-01 / TC-RPT-02-01 | Attendee tên =SUM(1,1), email hợp lệ | export attendees và payments | CSV parse đúng; tên được prefix; payments theo confirmed values. |
| AC-RPT-02-02 / TC-RPT-02-02 | Organizer B export A | GET | 404, không có file dữ liệu. |
| AC-RPT-02-03 / TC-RPT-02-03 | Tên tiếng Việt chứa dấu phẩy/quote/newline | export | parser đọc đúng field; không formula injection, không QR/device key. |

### Cross-layer acceptance obligations
- **BE**: Thực thi target behavior và policy ở server; xác minh identity/ownership/state, không tin dữ liệu tự khai.
- **API**: Kiểm tra request/response và error semantics trong AC; giữ contract cũ nếu tương thích, delta có version/impact.
- **WEB**: Hiển thị action đúng quyền/trạng thái, input validation, loading/empty/error, không lặp thao tác; AC quan sát được.
- **MOBILE**: Cùng behavior Web/API; native offline/storage/camera/payment/share phải kiểm tra thật nếu áp dụng.
- **QA**: Thực thi các TC liên kết, lưu build SHA, fixture, actual, oracle và bằng chứng; chưa chạy.

## FEAT-RPT-03 — Theo dõi check-in

| Thuộc tính | Đặc tả |
| --- | --- |
| Requirement / Story | FR-RPT-03 / US-RPT-03 |
| Actor / outcome | Organizer/Admin / BO-05 |
| Priority / origin | Should / RECONSTRUCTED_FROM_REPO_WITH_TARGET_RULES |
| Precondition | Đúng quyền |
| Input | eventId,bucketMinutes1..1440 default15 |
| Target behavior | Owner/Admin stats totalIssued hiện hợp lệ; acceptedCount là lượt, unique attendees khác metric; duplicate/deviceRejected/invalid distinct; timeline min(client,server), bucket UTC, sắp xếp tăng; UI localize; refresh 5s ở live view. |
| Success postcondition | acceptedCount2, duplicate1, totalIssued1. |
| Failure guarantee | 400 hoặc404, không dữ liệu. |
| Interface audit lead | GET /api/checkin/events/{eventId}/stats; GET /api/checkin/events/{eventId}/timeline |
| Policy IDs | PD-05, PD-15 |
| Applicable layers | BE, API, WEB, MOBILE, QA |
| Source candidate | [GetCheckinStatsApplicationService.java](https://github.com/SE2026-30-2/reliable-event-ticketing/blob/cbb099ed650dd603fee5e03a798c63ebaff5377a/backend/ticketing-platform/src/main/java/com/ticketing/checkin/application/service/GetCheckinStatsApplicationService.java) |
| Implementation / verification | UNKNOWN / NOT_RUN |

### Acceptance scenarios
| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-RPT-03-01 / TC-RPT-03-01 | Vé multi2 có2 ACCEPTED,1 DUPLICATE | stats/timeline | acceptedCount2, duplicate1, totalIssued1. |
| AC-RPT-03-02 / TC-RPT-03-02 | bucket=0 hoặc bucket=1441 | GET timeline | 400; không trả dữ liệu. |
| AC-RPT-03-03 / TC-RPT-03-03 | Client timestamp tương lai hoặc sớm hơn server | record | timeline dùng min; không ảnh hưởng accepted priority; eventId không xác minh không gán vào event dashboard. |
| AC-RPT-03-04 / TC-RPT-03-04 | Organizer B đọc dashboard event của Organizer A | GET stats hoặc timeline | 404; không trả dữ liệu. |

### Cross-layer acceptance obligations
- **BE**: Thực thi target behavior và policy ở server; xác minh identity/ownership/state, không tin dữ liệu tự khai.
- **API**: Kiểm tra request/response và error semantics trong AC; giữ contract cũ nếu tương thích, delta có version/impact.
- **WEB**: Hiển thị action đúng quyền/trạng thái, input validation, loading/empty/error, không lặp thao tác; AC quan sát được.
- **MOBILE**: Cùng behavior Web/API; native offline/storage/camera/payment/share phải kiểm tra thật nếu áp dụng.
- **QA**: Thực thi các TC liên kết, lưu build SHA, fixture, actual, oracle và bằng chứng; chưa chạy.

## FEAT-RPT-04 — Ghi nhận lượt xem

| Thuộc tính | Đặc tả |
| --- | --- |
| Requirement / Story | FR-RPT-04 / US-RPT-04 |
| Actor / outcome | Guest/Buyer / BO-05 |
| Priority / origin | Should / DOCUMENTED_SCOPE_GAP |
| Precondition | Mở chi tiết event công khai |
| Input | eventId,viewId UUID mỗi lần mở public detail |
| Target behavior | Chỉ published chưa kết thúc; viewId dedup per event; không cần PII, không tính admin preview; reload tạo viewId mới; analytics lỗi không chặn UI/checkout. |
| Success postcondition | views tăng1. |
| Failure guarantee | 404/400, không tăng. |
| Interface audit lead | POST /api/event/{eventId}/views (TO-BE body {viewId: UUID}) |
| Policy IDs | PD-14, PD-15 |
| Applicable layers | DB, BE, API, WEB, MOBILE, QA |
| Source candidate | [EventAnalyticsController.java](https://github.com/SE2026-30-2/reliable-event-ticketing/blob/cbb099ed650dd603fee5e03a798c63ebaff5377a/backend/ticketing-platform/src/main/java/com/ticketing/reporting/web/EventAnalyticsController.java) |
| Implementation / verification | UNKNOWN / NOT_RUN |

### Acceptance scenarios
| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-RPT-04-01 / TC-RPT-04-01 | Guest mở detail một lần viewId X | record | views tăng1. |
| AC-RPT-04-02 / TC-RPT-04-02 | Event đang DRAFT | ghi nhận lượt xem | 404; bộ đếm không tăng. |
| AC-RPT-04-03 / TC-RPT-04-03 | Retry X rồi reload Y | record | tăng tổng2 cho X,Y; analytics timeout vẫn xem/đặt vé được. |
| AC-RPT-04-04 / TC-RPT-04-04 | eventId không đúng định dạng UUID | ghi nhận lượt xem | 400; bộ đếm không tăng. |

### Cross-layer acceptance obligations
- **DB**: Bảo toàn postcondition và rollback/unique/invariant nêu ở AC; không bắt buộc tạo bảng mới.
- **BE**: Thực thi target behavior và policy ở server; xác minh identity/ownership/state, không tin dữ liệu tự khai.
- **API**: Kiểm tra request/response và error semantics trong AC; giữ contract cũ nếu tương thích, delta có version/impact.
- **WEB**: Hiển thị action đúng quyền/trạng thái, input validation, loading/empty/error, không lặp thao tác; AC quan sát được.
- **MOBILE**: Cùng behavior Web/API; native offline/storage/camera/payment/share phải kiểm tra thật nếu áp dụng.
- **QA**: Thực thi các TC liên kết, lưu build SHA, fixture, actual, oracle và bằng chứng; chưa chạy.

## FEAT-RPT-05 — Phân tích theo khoảng ngày

| Thuộc tính | Đặc tả |
| --- | --- |
| Requirement / Story | FR-RPT-05 / US-RPT-05 |
| Actor / outcome | Organizer/Admin / BO-05 |
| Priority / origin | Should / DOCUMENTED_SCOPE_GAP |
| Precondition | Đúng quyền; khoảng ngày và timezone hợp lệ |
| Input | eventId,days∈7/30/90,timezone IANA |
| Target behavior | Owner/Admin; ngày địa phương gồm today và days−1 ngày trước, zero-fill, chronological; series views, sold paid tickets, collected/refunded per confirmation date; distinguish net and currency; failure riêng. |
| Success postcondition | 7 buckets, đúng ngày local, ngày trống0, tiền đúng. |
| Failure guarantee | 404/400; không leak. |
| Interface audit lead | GET /api/manage/events/{eventId}/analytics |
| Policy IDs | PD-12, PD-14 |
| Applicable layers | BE, API, WEB, MOBILE, QA |
| Source candidate | [EventAnalyticsService.java](https://github.com/SE2026-30-2/reliable-event-ticketing/blob/cbb099ed650dd603fee5e03a798c63ebaff5377a/backend/ticketing-platform/src/main/java/com/ticketing/reporting/application/EventAnalyticsService.java) |
| Implementation / verification | UNKNOWN / NOT_RUN |

### Acceptance scenarios
| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-RPT-05-01 / TC-RPT-05-01 | Fixture views/payments 2 ngày, days7 Asia/Ho_Chi_Minh | analytics | 7 buckets, đúng ngày local, ngày trống0, tiền đúng. |
| AC-RPT-05-02 / TC-RPT-05-02 | Organizer B đọc analytics event của Organizer A | GET | 404; không lộ dữ liệu. |
| AC-RPT-05-03 / TC-RPT-05-03 | Payment at 17:30Z hôm trước tức 00:30+07 hôm sau | analytics với UTC và +07 zone | bucket đúng timezone; sum toàn khoảng theo fixture. |
| AC-RPT-05-04 / TC-RPT-05-04 | days=8 hoặc timezone không hợp lệ | GET | 400; không trả dữ liệu. |

### Cross-layer acceptance obligations
- **BE**: Thực thi target behavior và policy ở server; xác minh identity/ownership/state, không tin dữ liệu tự khai.
- **API**: Kiểm tra request/response và error semantics trong AC; giữ contract cũ nếu tương thích, delta có version/impact.
- **WEB**: Hiển thị action đúng quyền/trạng thái, input validation, loading/empty/error, không lặp thao tác; AC quan sát được.
- **MOBILE**: Cùng behavior Web/API; native offline/storage/camera/payment/share phải kiểm tra thật nếu áp dụng.
- **QA**: Thực thi các TC liên kết, lưu build SHA, fixture, actual, oracle và bằng chứng; chưa chạy.
