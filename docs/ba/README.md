# Reliable Event Ticketing — Business Analysis v2.2.0

**BA Baseline v2.2.0 — DECIDED_FOR_COURSE_SCOPE** · 18/12/2026. Quyết định BA được ủy quyền, không phải xác nhận của khách hàng/giảng viên. Trạng thái triển khai theo dõi ở sổ BA-29.

Đây là bộ yêu cầu nghiệp vụ của đồ án EventHub. Nó mô tả hệ thống **phải** làm gì; việc đã xây và đã kiểm đến đâu nằm ở [sổ trạng thái](29-Implementation-Status.md). Người dùng ủy quyền cho vai BA quyết định chính sách; 18 quyết định đã chốt cho phạm vi môn học. Không có phê duyệt của khách hàng hay giảng viên, không có kết quả test được tuyên bố, không dùng thanh toán thật.

**Quy mô:** 77 yêu cầu chức năng (FR), 333 tiêu chí chấp nhận (AC), 17 miền, 12 yêu cầu phi chức năng, 33 quy tắc nghiệp vụ, 13 use case. Chưa phỏng vấn người dùng; chưa AC nào được nghiệm thu cho bản này.

## Bắt đầu đọc từ đâu

| Bạn là | Đọc theo thứ tự |
| --- | --- |
| Giảng viên, người đánh giá | [BRD](01-BRD.md) → [PRD](02-PRD.md) → [phạm vi](17-Product-Scope.md) → [use case](05-Use-Cases.md) |
| Lập trình viên | [SRS](03-SRS.md) → [quy tắc](04-Business-Rules.md) → [trạng thái](23-State-Transitions.md) → [phân quyền](12-Role-Permission.md) |
| Người kiểm thử | [acceptance](06-Acceptance.md) → [chất lượng](24-Quality-Acceptance.md) → [UAT](15-UAT-Execution.md) |
| Team Leader | [sổ trạng thái](29-Implementation-Status.md) → [quản lý thay đổi](11-Change-Review.md) |

## Toàn bộ tài liệu

| Nhóm | Tài liệu |
| --- | --- |
| Nền tảng | [00 kiểm soát baseline](00-Baseline-Control.md), [01 BRD](01-BRD.md), [02 PRD](02-PRD.md), [16 stakeholder](16-Stakeholders.md), [17 phạm vi](17-Product-Scope.md) |
| Yêu cầu | [03 SRS](03-SRS.md), [18 danh mục tính năng](18-Feature-Catalog.md), [22 đặc tả chức năng](22-FSD-Index.md), [20 quyết định chính sách](20-Policy-Decisions.md) |
| Hành vi | [04 quy tắc](04-Business-Rules.md), [05 use case](05-Use-Cases.md), [13 bảng quyết định](13-Decision-Tables.md), [14 quy trình](14-Business-Processes.md), [23 chuyển trạng thái](23-State-Transitions.md), [12 phân quyền](12-Role-Permission.md) |
| Giao diện và dữ liệu | [09 màn hình](09-Data-Screens.md), [25 từ điển dữ liệu](25-Data-Dictionary.md), [26 lỗi và kiểm tra dữ liệu](26-Validation-Errors.md), [27 thay đổi hợp đồng API](27-Contract-Delta.md) |
| Kiểm chứng | [06 acceptance](06-Acceptance.md), [07 backlog](07-Backlog.md), [08 truy vết](08-RTM.md), [24 chất lượng](24-Quality-Acceptance.md), [15 UAT](15-UAT-Execution.md), [29 trạng thái triển khai](29-Implementation-Status.md) |
| Quản trị | [11 thay đổi và rủi ro](11-Change-Review.md), [19 khoảng trống phạm vi](19-Scope-Gaps.md), [10 bằng chứng dùng AI](10-AI-Evidence.md), [21 bản rà soát v2.0](21-v20-Review.md), [28 lịch sử](28-v21-Change-History.md) |
| Bàn giao kiểm toán mã | [đặc tả](ai-handoff/01-AUDIT-SPECIFICATION.md), [prompt chỉ đọc](ai-handoff/02-AUDIT-PROMPT.md) |

## Đối chiếu đầu ra môn học (Lecture 03, Lab 1)

| Đầu ra yêu cầu | Tài liệu |
| --- | --- |
| Problem brief | 01 BRD: vấn đề, người dùng, mức tin cậy bằng chứng, mục tiêu, giả định nguy hiểm nhất |
| Stakeholder map | 16: nhu cầu, xung đột, quyền lực/quan tâm, RACI, kế hoạch phỏng vấn |
| MVP backlog | 07 và 17: MoSCoW, rủi ro, ràng buộc |
| Acceptance pack | 03, 06, 08, 24: kiểm thử dự kiến và kịch bản đo được |
| Bằng chứng dùng AI | 10: chỉ dẫn thật, chỉnh sửa, quyết định, giới hạn |

Rà soát chất lượng theo slide 16 nằm ở 21. Truy vết theo slide 18: BO → FR → US → AC → TC → mã nguồn. Không có rubric chấm điểm chính thức, nên không hứa điểm.

## Tệp máy đọc và kiểm tra toàn vẹn

- [requirements.json](requirements.json) là nguồn chuẩn (77 FR, 333 AC, 12 NFR, 18 quyết định). Các tệp [features.json](features.json), [machine-readable-ac.json](machine-readable-ac.json), [business-rules.json](business-rules.json), [permissions.json](permissions.json), [requirements-traceability.csv](requirements-traceability.csv) là bản chiếu, không sửa riêng lẻ.
- [implementation-status.json](implementation-status.json): sổ trạng thái bản máy đọc.
- [mẫu gap](ai-handoff/gap-analysis-template.json) và [schema](ai-handoff/gap-analysis.schema.json): 462 dòng theo lớp, khởi tạo `UNKNOWN`; AC/NFR `NOT_RUN`. Đây không phải kết quả kiểm toán.
- Chạy `python validate_baseline.py` trong thư mục này để kiểm tra ID, tính nhất quán, link, manifest và trạng thái khởi tạo. Lệnh này không test ứng dụng. Sau khi sửa tài liệu phải cập nhật mã băm trong `manifest.json`.

## Nguồn tham chiếu lịch sử

Các link dưới đây trỏ cố định vào commit `cbb099e` (mã được phân tích cho BA v2.0), nên giữ tên tệp của thời điểm đó: [README](https://github.com/SE2026-30-2/reliable-event-ticketing/blob/cbb099ed650dd603fee5e03a798c63ebaff5377a/README.md), [business-flows](https://github.com/SE2026-30-2/reliable-event-ticketing/blob/cbb099ed650dd603fee5e03a798c63ebaff5377a/docs/business-flows.md), [database](https://github.com/SE2026-30-2/reliable-event-ticketing/blob/cbb099ed650dd603fee5e03a798c63ebaff5377a/docs/database.md), [API identity](https://github.com/SE2026-30-2/reliable-event-ticketing/blob/cbb099ed650dd603fee5e03a798c63ebaff5377a/docs/api/identily-service.md), [API ticketing](https://github.com/SE2026-30-2/reliable-event-ticketing/blob/cbb099ed650dd603fee5e03a798c63ebaff5377a/docs/api/ticketing-platform.md), [architecture](https://github.com/SE2026-30-2/reliable-event-ticketing/blob/cbb099ed650dd603fee5e03a798c63ebaff5377a/docs/architecture.md), [parity di động](https://github.com/SE2026-30-2/reliable-event-ticketing/blob/cbb099ed650dd603fee5e03a798c63ebaff5377a/mobile/FEATURE-PARITY.vi.md), [AGENTS](https://github.com/SE2026-30-2/reliable-event-ticketing/blob/cbb099ed650dd603fee5e03a798c63ebaff5377a/AGENTS.md), [CONTRIBUTING](https://github.com/SE2026-30-2/reliable-event-ticketing/blob/cbb099ed650dd603fee5e03a798c63ebaff5377a/CONTRIBUTING.md), [nhật ký dùng AI](https://github.com/SE2026-30-2/reliable-event-ticketing/blob/cbb099ed650dd603fee5e03a798c63ebaff5377a/output/evidence/vt-048/AI-Usage-Log.md), [verify](https://github.com/SE2026-30-2/reliable-event-ticketing/blob/cbb099ed650dd603fee5e03a798c63ebaff5377a/output/evidence/vt-048/verify-final.log), [load](https://github.com/SE2026-30-2/reliable-event-ticketing/blob/cbb099ed650dd603fee5e03a798c63ebaff5377a/output/evidence/vt-048/load-repeat-3.log).

Nguồn môn học: Lecture 03 slide 9–24, Lecture 04 slide 8–11, 16, 20–21, Lecture 07 slide 5–18. Không phát lại slide.
