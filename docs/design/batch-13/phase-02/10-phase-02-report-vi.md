# 10 — Báo cáo Phase 02: Information Architecture & User Flow (BATCH-13)

**Trạng thái:** dừng tại `INFORMATION_ARCHITECTURE_REVIEW`. Chưa chuyển sang Wireframe.

## 1. Tóm tắt

Phase 02 xây dựng kiến trúc thông tin và luồng người dùng cho năm không gian: Public Website, Customer Space, Organizer Workspace, Admin Center, Check-in Application. Mỗi không gian có shell riêng; không có role STAFF (check-in dùng `X-Device-Key`). Toàn bộ là tài liệu; **không** sửa React/CSS/route, backend, DB hay Docker.

## 2. Sản phẩm bàn giao (`docs/design/batch-13/phase-02/`)

| Tệp | Nội dung |
|---|---|
| 01-information-architecture.md | Quyết định TL-1..7, hiệu chỉnh C-1..C-6 so với Phase 01, mô hình đối tượng, nguyên tắc IA, nội dung chính sách hoàn tiền, quan sát trình duyệt OB-1..OB-13 |
| 02-sitemap-and-route-map.md | Sitemap, bảng route, alias, ranh giới auth/authz, deep-link, route lỗi |
| 03-layout-and-navigation-strategy.md | Các shell, điều hướng mobile, đa vai trò, breadcrumb, phạm vi tìm kiếm, bảng hệ quả modal |
| 04-role-and-access-matrix.md | Ma trận danh tính × không gian × hành động (BA so với backend), GAP-14, 16..19 |
| 05..08 | Luồng Customer (C1–C8), Organizer (O1–O7), Check-in (K1–K7), Admin (A1–A6) |
| 09-screen-inventory-and-api-mapping.md | Danh mục màn hình/modal, ánh xạ API, màn có điều kiện, **phụ lục bàn giao GAP cho Coordinator** |
| evidence/ | 24 ảnh chụp (12 trang × mobile/desktop) + `observation-results.json` |

## 3. Quyết định của TL đã áp dụng

Gate-Keep thống nhất; mobile-first = Responsive Web/PWA; checkout theo khả năng thực của backend (MOCK/FREE là nền); chính sách hoàn tiền theo BRule-024, **không** có hoàn tiền tự phục vụ cho người mua; thiết kế cho Audit/Offline Authority/Notification Status/Analytics đã có backend; không số liệu bịa, không vị trí waitlist giả, không `programDetails` rỗng.

Quy tắc từ Coordinator (nhận trong phiên): chỉ tạo tài liệu trong phase-02; giữ IndexedDB `gate-keep-checkin`; không `my/reservations`; Audit Center chỉ ADMIN.

## 4. Hiệu chỉnh so với Phase 01

Quyền chỉ định offline authority hiện **chỉ ADMIN** ở backend (lệch BA → GAP-14); số lượng `CheckinOutcome` là 10 (docs/api chỉ liệt kê 8); audit không có tham số `reason`; một số số đếm đã sửa. Chi tiết ở `01` mục C-1..C-6.

## 5. Kiểm chứng trình duyệt

- **Đã làm:** quan sát ẩn danh, chỉ đọc, 12 trang × 2 viewport. Mọi request không phải GET tới backend bị chặn; không đăng nhập; không thanh toán/email thật.
- **Phát hiện chính:** `lang="en"` ở 24/24 trang; `/my-tickets` ẩn danh hiện lỗi JWT tiếng Anh cùng "Bạn chưa có vé nào"; tên "EventPass" ở các trang auth so với "Gate-Keep" ở Header; form đăng nhập bị đẩy xuống dưới trên 390px; 404 không có header; không tràn ngang ở 390px.
- **Chưa làm (pending):** mọi màn hình cần đăng nhập — cần tài khoản test USER/ORGANIZER/ADMIN trên Dev/Hybrid được phép dùng. Chưa chạy axe-core hay kiểm thử tự động nào.

## 6. Bàn giao Coordinator

Phụ lục `09` §5 phân loại GAP-01..13 và GAP-14..19 theo: Frontend defect / Documentation defect / Backend API gap / Business requirement unclear / Optional enhancement. Điều kiện: màn/luồng phụ thuộc gap chưa giải quyết được ghi "có điều kiện" (`09` §4), không mô tả API chưa tồn tại như đã triển khai. Thông tin mới từ Coordinator: WP-BE-02 (`event{…}` trong TicketResponse) và WP-BE-01 (`COUPON_INVALID`) **chưa kiểm chứng** nên thiết kế vẫn ghi "chưa có".

Cập nhật sau phản hồi Coordinator: gap của Design đánh số **D-GAP-n** (ánh xạ GAP-20..24 ở `09` §5.1); WP-BE-01/02 `FIX_IMPLEMENTED` nhưng chưa có trên Dev; GAP-20 phụ thuộc WP-BE-03 (Organizer chưa có designation); GAP-22/23 không được khẳng định trong thiết kế; kiểm chứng trình duyệt có đăng nhập vẫn `NOT_EXECUTED` chờ dataset test.

## 7. Câu hỏi mở cần quyết định ở review

1. **GAP-14** — chỉ định offline authority: giữ ADMIN-only (sửa BA) hay mở cho Organizer (đổi backend)?
2. **GAP-08** — mốc "24h" của hoàn tiền tự nguyện và nội dung `/policies/tickets` (BA).
3. **GAP-04 / B11-D01** — tách doanh thu thật/mô phỏng.
4. **GAP-19** — Organizer có cần hành động khắc phục email lỗi không.
5. **GAP-05** — Organizer có cần tóm tắt sau hủy sự kiện không.
6. **GAP-17** — gate email xác minh khi tạo payment cần xác minh ở backend.
7. Cấp tài khoản test để hoàn tất kiểm chứng trình duyệt có đăng nhập.
8. Phụ thuộc batch: B09/B11/B12 chưa nghiệm thu; CR-SCOPE-002 (MOCK-only) mới ở mức đề xuất.

## 8. Xác nhận ràng buộc

- Không sửa code frontend/backend, route, DTO, migration, DB, Docker; không cài dependency; không commit/stage/push.
- Các tệp mới nằm ở `docs/design/batch-13/phase-02/` (chưa theo dõi bởi git).
- Chưa chạy test hay lint; không có khẳng định "đã qua test".

**Dừng tại `INFORMATION_ARCHITECTURE_REVIEW`.**
