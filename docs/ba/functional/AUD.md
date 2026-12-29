# FSD — Central Audit

**BA Baseline v2.2.0 — DECIDED_FOR_COURSE_SCOPE** · 18/12/2026. Quyết định BA được ủy quyền, không phải xác nhận của khách hàng/giảng viên.

Đặc tả được dựng lại từ mã nguồn đã có (CR-BA-001).

## FEAT-AUD-01 — Tra cứu nhật ký kiểm toán tập trung

| Thuộc tính | Đặc tả |
| --- | --- |
| Requirement / Story | FR-AUD-01 / US-AUD-01 |
| Actor / outcome | ADMIN / BO-06 |
| Priority / origin | Must / RECONSTRUCTED_FROM_AS_BUILT_CODE |
| Precondition | ADMIN đang ACTIVE theo authority hiện hành |
| Input | from,to,domain,action,outcome,actorId,resourceType,resourceId,scopeEventId,correlationId,sourceService,limit,cursor |
| Target behavior | Chỉ ADMIN được tra cứu. Truy vấn không có mỏ neo (resourceId, actorId hoặc correlationId) bắt buộc có from và to cách nhau tối đa 31 ngày. limit 1..200, mặc định 50; phân trang bằng cursor. Kết quả ghi rõ thời điểm truy vấn và không khẳng định dữ liệu đã đầy đủ. Lần truy cập bị từ chối vì thiếu quyền ADMIN được ghi lại. |
| Success postcondition | 200; danh sách bản ghi theo bộ lọc, con trỏ trang tiếp và thời điểm dữ liệu. |
| Failure guarantee | 400/403; không trả bản ghi. |
| Interface audit lead | GET /api/admin/audit/events |
| Policy IDs | PD-13, PD-15 |
| Applicable layers | DB, BE, API, WEB, QA |
| Source candidate | [AuditQueryController.java](../../../backend/audit-service/src/main/java/com/ticketing/audit/query/AuditQueryController.java)<br>[EventFilter.java](../../../backend/audit-service/src/main/java/com/ticketing/audit/query/EventFilter.java) |
| Implementation / verification | Xem [sổ trạng thái](../29-Implementation-Status.md) |

### Acceptance scenarios
| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-AUD-01-01 / TC-AUD-01-01 | ADMIN ACTIVE; khoảng from-to 7 ngày có bản ghi | GET events | 200; items, nextCursor và asOf với completeness=NOT_ASSERTED. |
| AC-AUD-01-02 / TC-AUD-01-02 | Người gọi là USER hoặc ORGANIZER | GET events | 403; không trả bản ghi; lần từ chối được ghi lại. |
| AC-AUD-01-03 / TC-AUD-01-03 | Không có mỏ neo và khoảng thời gian thiếu hoặc dài hơn 31 ngày | GET events | 400 RANGE_REQUIRED. |
| AC-AUD-01-04 / TC-AUD-01-04 | limit=201 | GET events | 400 INVALID_LIMIT. |

## FEAT-AUD-02 — Xem chi tiết và dòng thời gian kiểm toán

| Thuộc tính | Đặc tả |
| --- | --- |
| Requirement / Story | FR-AUD-02 / US-AUD-02 |
| Actor / outcome | ADMIN / BO-06 |
| Priority / origin | Must / RECONSTRUCTED_FROM_AS_BUILT_CODE |
| Precondition | ADMIN đang ACTIVE; có bản ghi cần xem |
| Input | eventId, resource type/id, actorId, correlationId |
| Target behavior | ADMIN xem dòng thời gian theo tài nguyên, người thực hiện hoặc correlation. Xem chi tiết (gồm before/after đã che) và xem theo correlation là thao tác đọc nhạy cảm: hệ thống ghi nhận lượt đọc trước khi trả dữ liệu; nếu không ghi được thì từ chối. |
| Success postcondition | 200; chi tiết đã che dữ liệu nhạy cảm và được ghi nhận là một lần đọc. |
| Failure guarantee | 404/503; không trả chi tiết. |
| Interface audit lead | GET /api/admin/audit/events/{eventId}; /resources/{type}/{id}/timeline; /actors/{id}/timeline; /correlations/{correlationId} |
| Policy IDs | PD-13, PD-15 |
| Applicable layers | DB, BE, API, WEB, QA |
| Source candidate | [AuditQueryController.java](../../../backend/audit-service/src/main/java/com/ticketing/audit/query/AuditQueryController.java)<br>[SelfAuditRecorder.java](../../../backend/audit-service/src/main/java/com/ticketing/audit/security/SelfAuditRecorder.java) |
| Implementation / verification | Xem [sổ trạng thái](../29-Implementation-Status.md) |

### Acceptance scenarios
| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-AUD-02-01 / TC-AUD-02-01 | ADMIN xem chi tiết một bản ghi tồn tại | GET event detail | 200; before/after đã che; có một bản ghi đọc kiểm toán. |
| AC-AUD-02-02 / TC-AUD-02-02 | eventId hợp lệ nhưng không tồn tại | GET event detail | 404 EVENT_NOT_FOUND. |
| AC-AUD-02-03 / TC-AUD-02-03 | Không lưu được bản ghi đọc kiểm toán | GET event detail | 503 SELF_AUDIT_UNAVAILABLE; không trả dữ liệu. |

## FEAT-AUD-03 — Xuất nhật ký kiểm toán

| Thuộc tính | Đặc tả |
| --- | --- |
| Requirement / Story | FR-AUD-03 / US-AUD-03 |
| Actor / outcome | ADMIN / BO-06 |
| Priority / origin | Should / RECONSTRUCTED_FROM_AS_BUILT_CODE |
| Precondition | ADMIN đang ACTIVE; bộ lọc có khoảng thời gian hoặc mỏ neo |
| Input | format=csv\|ndjson cùng bộ lọc tra cứu |
| Target behavior | Xuất toàn bộ kết quả của bộ lọc, tối đa 10.000 dòng; vượt trần thì từ chối, không cắt bớt. Mỗi ADMIN chạy một lượt xuất tại một thời điểm. Tệp không chứa before/after/metadata; ô CSV được vô hiệu hóa công thức. Lượt xuất được ghi kiểm toán trước khi trả byte đầu tiên. |
| Success postcondition | 200; tệp CSV hoặc NDJSON trọn vẹn kèm số dòng và SHA-256. |
| Failure guarantee | 400/409/422/503; không có tệp một phần. |
| Interface audit lead | GET /api/admin/audit/export |
| Policy IDs | PD-13, PD-15 |
| Applicable layers | DB, BE, API, WEB, QA |
| Source candidate | [AuditExportController.java](../../../backend/audit-service/src/main/java/com/ticketing/audit/query/AuditExportController.java)<br>[CsvSafety.java](../../../backend/audit-service/src/main/java/com/ticketing/audit/query/CsvSafety.java) |
| Implementation / verification | Xem [sổ trạng thái](../29-Implementation-Status.md) |

### Acceptance scenarios
| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-AUD-03-01 / TC-AUD-03-01 | Bộ lọc trả dưới 10.000 dòng | export csv | 200; tệp đính kèm, header số dòng và SHA-256; có bản ghi AUDIT_EXPORT_CREATED. |
| AC-AUD-03-02 / TC-AUD-03-02 | Bộ lọc trả hơn 10.000 dòng | export | 422 EXPORT_TOO_LARGE; không có tệp. |
| AC-AUD-03-03 / TC-AUD-03-03 | Cùng ADMIN đang có một lượt xuất chạy | export lần hai | 409 EXPORT_ALREADY_RUNNING. |
| AC-AUD-03-04 / TC-AUD-03-04 | format không phải csv hoặc ndjson | export | 400 INVALID_FORMAT. |

## FEAT-AUD-04 — Theo dõi đối soát và ghi nhận xem xét sai lệch

| Thuộc tính | Đặc tả |
| --- | --- |
| Requirement / Story | FR-AUD-04 / US-AUD-04 |
| Actor / outcome | ADMIN / BO-06 |
| Priority / origin | Must / RECONSTRUCTED_FROM_AS_BUILT_CODE |
| Precondition | ADMIN đang ACTIVE |
| Input | bộ lọc; itemId, status=INVESTIGATING\|ACKNOWLEDGED, justification |
| Target behavior | ADMIN xem lỗi nạp bản ghi, lượt đối soát và mục sai lệch. Xem xét một mục đang mở tạo bản ghi mới chỉ-thêm, nêu tên người xem xét và lý do 10..1000 ký tự; không sửa, đóng hay xóa mục, bản ghi kiểm toán hoặc bằng chứng nguồn. Chỉ đối soát hoặc replay mới đóng được mục. |
| Success postcondition | Xem được lỗi nạp, lượt đối soát, mục sai lệch; ghi thêm được một lần xem xét. |
| Failure guarantee | 400/404/409; bằng chứng không bị sửa. |
| Interface audit lead | GET /api/admin/audit/ingestion-failures; /reconciliation/status\|runs\|items; POST/GET /reconciliation/items/{itemId}/reviews |
| Policy IDs | PD-13, PD-15 |
| Applicable layers | DB, BE, API, WEB, QA |
| Source candidate | [AuditReviewController.java](../../../backend/audit-service/src/main/java/com/ticketing/audit/query/AuditReviewController.java)<br>[Reconciler.java](../../../backend/audit-service/src/main/java/com/ticketing/audit/reconcile/Reconciler.java) |
| Implementation / verification | Xem [sổ trạng thái](../29-Implementation-Status.md) |

### Acceptance scenarios
| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-AUD-04-01 / TC-AUD-04-01 | Mục sai lệch đang mở | ADMIN ghi INVESTIGATING với lý do hợp lệ | 201; thêm một bản ghi xem xét; mục không đổi. |
| AC-AUD-04-02 / TC-AUD-04-02 | Lý do ngắn hơn 10 ký tự | ghi xem xét | 400 INVALID_JUSTIFICATION. |
| AC-AUD-04-03 / TC-AUD-04-03 | Mục đã được đối soát đóng | ghi xem xét | 409 ITEM_ALREADY_CLOSED. |

## FEAT-AUD-05 — Phát lại bản ghi kiểm toán bị thiếu

| Thuộc tính | Đặc tả |
| --- | --- |
| Requirement / Story | FR-AUD-05 / US-AUD-05 |
| Actor / outcome | ADMIN / BO-06 |
| Priority / origin | Should / RECONSTRUCTED_FROM_AS_BUILT_CODE |
| Precondition | Đối soát đã chứng minh bản ghi thiếu ở kho tập trung |
| Input | eventIds (1..1000 UUID) |
| Target behavior | Sao chép bản ghi kiểm toán còn thiếu từ nguồn vào kho tập trung qua đúng luồng nạp chuẩn; không thực hiện lại thao tác nghiệp vụ, không đụng mục xung đột hoặc mồ côi. Yêu cầu được ghi kiểm toán trước khi chạy; mỗi thời điểm chỉ một lượt; tối đa 1000 ID. |
| Success postcondition | 200; kết quả theo từng eventId; không lặp lại nghiệp vụ. |
| Failure guarantee | 400/409/422/503; không phát lại. |
| Interface audit lead | POST /api/admin/audit/replay |
| Policy IDs | PD-13, PD-15 |
| Applicable layers | DB, BE, API, WEB, QA |
| Source candidate | [AuditReplayController.java](../../../backend/audit-service/src/main/java/com/ticketing/audit/query/AuditReplayController.java)<br>[ReplayService.java](../../../backend/audit-service/src/main/java/com/ticketing/audit/reconcile/ReplayService.java) |
| Implementation / verification | Xem [sổ trạng thái](../29-Implementation-Status.md) |

### Acceptance scenarios
| AC / TC | Given | When | Then |
| --- | --- | --- | --- |
| AC-AUD-05-01 / TC-AUD-05-01 | Bản ghi được đối soát đánh dấu thiếu | replay | 200; bản ghi vào kho tập trung; dữ liệu nghiệp vụ không đổi. |
| AC-AUD-05-02 / TC-AUD-05-02 | Danh sách hơn 1000 ID | replay | 422 REPLAY_TOO_LARGE. |
| AC-AUD-05-03 / TC-AUD-05-03 | Đang có một lượt replay | replay | 409 REPLAY_ALREADY_RUNNING. |
