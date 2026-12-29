# Decision Register (BATCH-13)

Cập nhật: 2026-12-17 · CP-01 (đã ghi quyết định của TL). Quyết định thuộc **Technical Lead** (qua Project Owner) hay **Coordinator** theo mục VI/VII của prompt điều phối. Coordinator không tự quyết các mục đánh dấu TL.


## A0. Quyết định của Technical Lead (CP-00 → CP-01)

| ID | Quyết định | Hệ quả |
|---|---|---|
| DEC-C06 | **APPROVED** — mở SESSION-DESIGN | Phase 02 IA & User Flow → Wireframe → Design System, qua cổng chất lượng. **Chưa sửa hàng loạt shell/React component trước khi IA + Wireframe được duyệt** |
| DEC-C01 | Ưu tiên hoàn thành Development Upgrade V27–V29 theo deployment control; không triển khai từ working tree chưa nghiệm thu; Hybrid Local chỉ với DB/Kafka cô lập khi thật cần; không dựng thêm full Docker QA stack mặc định | GAP-14 và GAP-15 vẫn OPEN |
| DEC-C02 | **APPROVED** — tách rõ doanh thu thật và mô phỏng; dùng đúng metric dictionary + trạng thái giao dịch | ORGANIZER dashboard; phụ thuộc B11 triển khai |
| DEC-C03 | **APPROVED** — Audit Center thuộc Admin Center; chỉ dùng API/quyền B12 thực sự hỗ trợ; **không** cấp quyền xem audit cho Organizer | Audit UI chỉ ADMIN; thiết kế theo API thực tế |
| DEC-C04 | Checkout chỉ hiện phương thức do `capabilities` + runtime cho phép; giữ MOCK/FREE; không bật VNPay thật, không xóa tích hợp VNPay, không tự duyệt CR-SCOPE-002 | Không hardcode phương thức |
| DEC-C05 | Xác minh BRule-024/policy; nếu BA yêu cầu buyer tự gửi yêu cầu mà backend thiếu → BACKEND_GAP; không thiết kế nút như API đang chạy | **Kết quả xác minh: BA không yêu cầu** (xem `backend-gap-register.md` GAP-08) → không đăng ký BACKEND_GAP; chờ TL xác nhận cách đọc |
| DEC-C07 | Ưu tiên luồng resume hiện có nếu đúng BA; chỉ thêm endpoint danh sách khi có yêu cầu hợp lệ đã xác minh | **Kết quả:** luồng resume qua Vé của tôi tồn tại (mức mã), không tạo endpoint (GAP-01) |
| — | Migration kế tiếp dự kiến V30, phải xác nhận lại Migration Register trước khi cấp | `migration-register.md` |
| — | Không mở đồng thời session implementation khi chưa chốt quyền sở hữu file, shared component, API contract | Chỉ DESIGN mở; xem `session-work-register.md` |
| — | Thống nhất tên thương hiệu **Gate-Keep** | Xem §B (DEC-K07) |

## A. Câu hỏi đã gửi TL ở CP-00 (trạng thái xem §A0)

| ID | Câu hỏi | Vì sao cần TL | Khuyến nghị của Coordinator | Chặn |
|---|---|---|---|---|
| DEC-C01 | **Triển khai baseline B09–B11 lên Dev bằng cách nào và khi nào?** (Dev = b08, thiếu V27–V29, thiếu nhiều endpoint) | Migration + deployment control; liên quan DB dùng chung | (1) Cho phép FE chạy ticketing-platform **local** (Hybrid) trỏ DB **riêng** để tích hợp B09–B11 ngay; (2) triển khai Dev theo cổng hiện hành khi B09–B11 được nghiệm thu. Không rebuild toàn bộ stack | Màn B09–B11 |
| DEC-C02 | B11-D01: tách doanh thu thật/mô phỏng/không rõ | Business Rule báo cáo | Chấp nhận mô hình `real/simulated/unknown` đã có trong code | Dashboard organizer |
| DEC-C03 | Hợp đồng B12 + AUTH-1..6: có thiết kế Audit Center trên hợp đồng hiện tại không? | Audit lớn, quyền ADMIN | Cho thiết kế (chỉ đọc) và đánh dấu "chưa nghiệm thu"; triển khai chờ cổng | Audit Center |
| DEC-C04 | CR-SCOPE-002 (MOCK/FREE-only) D-01..D-14 | Phạm vi thanh toán | Giữ UI theo `capabilities` động; không hardcode VNPay | Checkout |
| DEC-C05 | Chính sách hoàn tiền người mua (BRule-024 "24h voluntary" vs refund = ADMIN-only) | Business Rule | Chọn: (a) giữ ADMIN-only và sửa BA/nội dung; (b) thêm luồng yêu cầu của người mua (NEW_BUSINESS_REQUIREMENT) | Điều khoản trang sự kiện |
| DEC-C06 | Xác nhận cổng `UX_RESEARCH_REVIEW` của Phase 01 (các câu hỏi §9 Phase 01) và cho phép DESIGN bắt đầu Phase 02 | Quy trình | Cho phép | DESIGN |
| DEC-C07 | GAP-01 `GET /api/my/reservations`: nếu BA không yêu cầu, có chấp nhận là yêu cầu mới không? | Mở rộng nghiệp vụ | Chỉ làm nếu BA có; nếu không, giữ liên kết email/checkout | Đơn đang giữ |

## B. Coordinator đã quyết (theo thẩm quyền)

| ID | Quyết định | Căn cứ |
|---|---|---|
| DEC-K01 | Giữ stack hiện tại (React 19, Vite 8, react-router 7, Tailwind 4, axios). Không thêm framework/UI kit | AGENTS.md; prompt §V; chưa có bằng chứng cần đổi |
| DEC-K02 | Không tạo bản sao ma trận backend; `phase-01/05` là ma trận chi tiết, `coordination/backend-capability-matrix.md` là lớp xác minh | Prompt §IX "tránh sao chép" |
| DEC-K03 | Không sửa backend trong checkpoint này (cây bẩn 105 mục; chưa có gap VERIFIED_REPRODUCED cần sửa) | Prompt §VII; AGENTS.md |
| DEC-K04 | Không chạy test hồi quy đầy đủ; chỉ kiểm thử mục tiêu khi có thay đổi | Quy tắc đã lưu của dự án; prompt §X |
| DEC-K05 | FE không dùng dữ liệu giả để lấp gap; gap không có API → ẩn hoặc ghi "chưa hỗ trợ" | Prompt §XII |
| DEC-K06 | `AppRoutes.jsx` có một chủ (DESIGN); session khác gửi yêu cầu thêm route | Tránh xung đột sửa cùng file |
| DEC-K07 | Thương hiệu **Gate-Keep** (TL chỉ đạo). Hiện trạng (VERIFIED, grep): `EventPass` xuất hiện trong Login, Register, ForgotPassword/Reset/Verify, Landing; `Gate-Keep` chỉ ở Profile; `<title>` là `gate-keep-fe`. **Không đổi** định danh lưu trữ `gate-keep-checkin` (IndexedDB) và `eventhub-device-key`: đổi sẽ làm mất hàng đợi offline/khóa cũ. DESIGN quyết định logo/tên hiển thị; thay chữ ở PUBLIC/ORGANIZER/ADMIN/CHECKIN sau khi IA duyệt | TL chỉ đạo |
| DEC-K08 | Không tạo endpoint `my/reservations` (GAP-01) và không có nút hoàn tiền cho người mua (GAP-08) — dựa trên BA đã đọc | Đọc BA: SCR-08/10, FR-PAY-07, AC-PAY-07-02 |
