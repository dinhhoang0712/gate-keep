# Dependency Register (BATCH-13)

Cập nhật: 2026-12-17 · CP-01. Trạng thái: `OPEN` · `SATISFIED` · `BLOCKED` · `ACCEPTED_RISK`.

| ID | Phụ thuộc | Chặn | Bằng chứng | Trạng thái | Cách giảm tác động |
|---|---|---|---|---|---|
| DEP-01 | Baseline B09–B11 chưa triển khai trên Dev (ticketing b08, Flyway V26; code V29). **TL: chờ Development Upgrade V27–V29 theo deployment control** | Màn waitlist mới trường, trạng thái email, analytics/report B11, check-in analytics | VERIFIED: image tag, `flyway_schema_history`, probe 404 `analytics` | **BLOCKED** | FE dựng phần ổn định (S) trước; phần B09–B11 chạy ticketing **local** trên DB riêng (Hybrid) sau khi Owner/TL cho phép; không dùng dữ liệu giả |
| DEP-02 | Cây backend chưa commit (105 mục: B09–B12 + identity + audit-contract) | Mọi sửa backend của Coordinator/BE-SUPPORT | VERIFIED: `git status` | **OPEN** | Chỉ sửa file ngoài tập đang bẩn hoặc chờ commit; không stash/revert |
| DEP-03 | Thư viện UI nằm trong `pages/EventManagementPage/` và bị nhập chéo | PUBLIC/ORGANIZER/ADMIN dùng chung | PHASE01 (chưa kiểm lại import) | OPEN | DESIGN trích ra `components/ui` trước Wave 2 |
| DEP-04 | Không có Backend Finalization/Frontend Handoff | Mọi session cần hợp đồng | GAP-15 | IN_PROGRESS | `api-contract-register.md` |
| DEP-05 | ~~TL: B11-D01~~ đã DECIDED (DEC-C02); còn phụ thuộc triển khai B11 | Dashboard doanh thu | DEC-C02 APPROVED | SATISFIED (quyết định); chờ DEP-01 | Hiển thị `real/simulated/unknown` có nhãn "chưa chốt" |
| DEP-06 | Hợp đồng B12 thực tế + AUTH-1..6 | Audit Center (ADMIN) | DEC-C03 APPROVED: chỉ dùng API/quyền B12 thực có | OPEN — cần đọc DTO audit trước khi thiết kế | ADMIN session làm Users/Payments/Devices trước |
| DEP-07 | CR-SCOPE-002 chưa được duyệt | Checkout | DEC-C04: hiển thị theo `capabilities`+runtime; giữ MOCK/FREE; không xóa VNPay | SATISFIED (hướng dẫn rõ) | Giữ chuỗi VNPay như hiện có; ẩn theo `GET /api/payment/capabilities` (đã là dữ liệu động) |
| DEP-08 | Chính sách hoàn tiền | Nội dung điều khoản | GAP-08: BA đã đọc — refund do ADMIN, VNPay COMPLETED, ≥24h, chưa dùng | SATISFIED (chờ TL xác nhận cách đọc) | Bỏ câu "không hoàn tiền"; hiển thị trung tính, không khẳng định |
| DEP-09 | Đọc DTO offline/designation/analytics/notification | Thiết kế CHECKIN/ORGANIZER | GAP-13 | OPEN | Đầu việc của DESIGN + Coordinator |
| DEP-10 | Môi trường Dev dùng chung, có container của phiên QA khác (`qa-b10-*`, `qa-b11-rehearsal-pg`) | Test phá hủy; tranh chấp cổng | VERIFIED: `docker ps` | ACCEPTED_RISK | Không dừng/đụng container không do mình khởi chạy; không test phá hủy trên Dev |
| DEP-11 | `VITE_AUDIT_SERVICE_URL` + routing audit | Dev Audit UI | PHASE01 | OPEN | Cấu hình khi ADMIN session mở; ghi `.env.example` chỉ tên biến |
| DEP-12 | Mobile native DEFERRED (CR-SCOPE-001) | "Mobile-first" = web responsive | PHASE01 | ACCEPTED_RISK | — |
| DEP-13 | WP-BE-02 (tên sự kiện trong vé) | PUBLIC session gỡ N+1 và dự phòng bịa trong `MyTickets` | `be-work-packages.md` | OPEN | PUBLIC dùng giải pháp tạm "thông tin không khả dụng" |
| DEP-14 | IA + Wireframe được duyệt | Mọi sửa hàng loạt shell/component | TL CP-01 | OPEN | DESIGN chỉ làm tài liệu đến cổng này |
