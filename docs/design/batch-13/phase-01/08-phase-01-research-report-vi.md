# BATCH-13 / Phase 01 — Báo cáo nghiên cứu UX và phân tích sản phẩm

**Trạng thái: `UX_RESEARCH_REVIEW` — dừng chờ đánh giá.** Chưa chuyển sang Information Architecture / User Flow.

Phạm vi thực hiện: chỉ đọc mã nguồn và tài liệu, sinh tài liệu mới trong `docs/design/batch-13/phase-01/`. **Không** sửa React, CSS, backend, database, Docker; **không** build ảnh; **không** chạy ứng dụng; **không** chạy test; **không** commit.

## 1. Tóm tắt điều hành

1. **Frontend hiện tại có logic an toàn nghiệp vụ tốt nhưng trải nghiệm thiếu nhất quán.** Báo giá do server quyết định, đồng hồ giữ chỗ theo giờ server, không coi redirect là thanh toán thành công, hai lớp kết quả check-in (server vs tạm thời), khóa thiết bị hiện một lần — đây là tài sản cần bảo toàn (K-01..K-10).
2. **Điểm yếu lớn nhất là tính trung thực của nội dung và cấu trúc điều hướng**: trang giới thiệu có số liệu bịa; điều khoản hoàn tiền cứng có thể sai; một thanh điều hướng cho cả năm không gian; hai nút/tính năng không hoạt động (nút chính ở Landing, tìm kiếm ở Header).
3. **Backend đã đi trước giao diện** ở bốn vùng — Audit tập trung (B12), chỉ định authority offline (B08), trạng thái email (B10), analytics check-in (B11) — nhưng các vùng này **chưa nghiệm thu** hoặc **hợp đồng chưa chốt**, nên thiết kế phải ghi rõ độ ổn định.
4. **Có những nhu cầu không có API** (đơn đang giữ, tổng quan Admin liên sự kiện, thông báo trong ứng dụng, người mua yêu cầu hoàn tiền, vị trí hàng chờ). Thiết kế **không được** vẽ như thể chúng tồn tại.
5. **Không có "Backend Finalization" / "Frontend Handoff"** trong repo; trạng thái backend phải suy ra từ README từng batch. Đây là rủi ro cho BATCH-13 (xem mục 7).

## 2. Cách làm và giới hạn

| Mục | Thực tế |
|---|---|
| Đã đọc | AGENTS.md; BA: README, BRD, Stakeholders, 12-Role-Permission, 17-Product-Scope, 19-Scope-Gaps, 20-Policy-Decisions (rút gọn), BRule/04 (một phần), `requirements.json` (70 FR); `docs/api/*`; `docs/ROLE-PERMISSION-MATRIX-v2.1.1.md`; README B08–B11, `centralized-audit/17`, `32`; B11 `05`, `07`; UX-01 (final report); toàn bộ danh sách `@*Mapping` của backend; `AppRoutes`, `Header`, `AdminLayout`, `PrivateRoute`, `Landing`, `Home`, `EventCard`, `EventDetail`, `Checkout`, `PaymentGateway` (đầu), `PaymentResult` (grep), `MyTickets` (phần dữ liệu), `ManageEvents`/`EventManagement` (cấu trúc), `Checkin` (grep), `AdmissionHistory`, `AdminDevices/Users/Payments` (grep), `axiosClient`, các service, `index.html`, `package.json` |
| Chưa đọc kỹ | Từng DTO Java; `Register`, `ForgotPassword`, `ResetPassword`, `VerifyEmail`, `Profile`, `ManagementTabs` (chi tiết), `src/offline/*` (logic), Flyway migrations, các QA report |
| Không làm | Chạy app, chụp ảnh, đo tương phản/độ trễ, test với người dùng thật, đọc BA phần FSD/AC/RTM/UAT chi tiết |
| Điều này nghĩa là | Mọi nhận định về giao diện là **suy từ mã**. Mọi persona/JTBD là **giả thuyết**. Không có số đo hiệu năng hay khả dụng nào được báo cáo. |

**Nhãn bằng chứng:** `[BA] [CODE-FE] [CODE-BE] [DOC] [GIẢ THUYẾT] [CHƯA XÁC MINH]` (định nghĩa ở `01` §0).

## 3. Sản phẩm và người dùng (A, C)

- **Mục tiêu:** phân phối và kiểm soát quyền tham dự *chính xác* khi quota hữu hạn, giao dịch bất định, mạng gián đoạn (BRD).
- **Khác biệt:** không oversell; thanh toán bất định là trạng thái hợp lệ; vé có vòng đời do server tính; check-in nhiều lượt vào, chống trùng, offline có kiểm soát; tiền mô phỏng ≠ tiền thật; audit tập trung; quyền được kiểm tra lại mỗi request.
- **Năm không gian:** Public · Customer · Organizer · Check-in (thiết bị) · Admin.
- **Phân biệt bắt buộc:** role JWT (`USER`, `ORGANIZER`, `ADMIN`; tập hợp, không phân cấp) ≠ business actor (Buyer, Ticket holder, Guest recipient, Staff) ≠ device credential (`X-Device-Key`). **Không có role STAFF**; không có tài khoản nhân viên.
- **Persona (giả thuyết):** Linh (người mua), Minh (organizer CLB), Hà (nhân viên cổng), Quân (admin), Vy (người nhận vé mời). **22 JTBD** (J-01..J-22) kèm API hỗ trợ; **6 giả định cần kiểm chứng** (A-01..A-06).

## 4. Kiểm toán frontend (B)

- **Quy mô:** ≈ 8.800 dòng `src`, 20 page, 30 `<Route>` (25 hoạt động + 5 DEV preview); 54 file test, 21 cấu hình Playwright.
- **Kiến trúc:** không có shell dùng chung (mỗi trang tự render Header/Footer); ba hệ style; không có design token; thư viện UI "thực tế" đang nằm trong `pages/EventManagementPage/` và bị nhập chéo.
- **Phân loại:** KEEP/IMPROVE: Home, EventCard, Checkout, PaymentResult, Profile, AdminUsers, AdminDevices, AdminPayments, AdmissionHistory. **REDESIGN:** Landing, EventDetail (luồng chọn vé), MyTickets, EventManagement (cấu trúc 8 tab), Checkin (trình bày + thiết lập offline), Header/AdminLayout. **MISSING:** Audit Center, trạng thái email, chỉ định authority offline, chi tiết vé, đơn đang giữ (cần API). **REMOVE (nội dung):** số liệu bịa, mô phỏng quét giả, ảnh hotlink, `window.confirm`.
- **33 phát hiện (F-01..F-33) và 10 mẫu cần giữ (K-01..K-10)** — chi tiết ở `03`.

### 5 phát hiện đáng chú ý nhất

| # | Phát hiện | Mức |
|---|---|---|
| 1 | Landing hiển thị số liệu không có thật (10,000+ / 500+ / 99.9% / <0.3s) | Cao |
| 2 | Điều khoản trên trang sự kiện: "Vé đã mua không hỗ trợ hoàn tiền hoặc hủy" — có thể trái BRule-024 (hoàn tiền tự nguyện 24h) và PD-03 | Cao |
| 3 | Một thanh điều hướng cho mọi không gian; "Soát vé" luôn hiện; Organizer thấy khung "Quản trị hệ thống" ở `/admin/devices`; `/my-tickets` không được bảo vệ | Cao |
| 4 | Backend có Audit (B12) và chỉ định authority offline (B08) nhưng không có giao diện | Cao |
| 5 | `index.html` có `lang="en"`; 49 chỗ chữ 9–11px; 18 chỗ `outline-none`; ARIA không đồng đều | Trung bình–Cao |

## 5. Hành trình và Backend capability (D, F)

- **11 hành trình** (J1–J11) với bảng 8 trạng thái + "cấm hiển thị": mua vé, thanh toán, coupon/bundle/waitlist, vé của tôi/chuyển nhượng, vé mời, quản lý sự kiện, check-in online/offline, báo cáo, thông báo, audit, quản trị. (`04`)
- **Ma trận năng lực** gồm 54 dòng (A–E) với endpoint, quyền, request/response, trạng thái dữ liệu, mã lỗi, ràng buộc, độ ổn định (`S/U/X`). (`05`)
- **13 Backend Gap** đăng ký (GAP-01..13), trong đó 8 là *thiếu API/trường* (đơn đang giữ; tổng quan Admin; tên sự kiện trong vé; tách doanh thu thật/mô phỏng; số liệu hậu hủy; giá/còn vé ở danh sách; vị trí hàng chờ; thông báo trong app), 1 là *mâu thuẫn BA ↔ API* (hoàn tiền người mua), 1 là *chờ quyết định TL* (GAP-04), 2 là *hợp đồng lỏng/tài liệu sai* (chuỗi lỗi tiếng Anh; `docs/api/README.md` lỗi thời), 1 là *việc nghiên cứu còn thiếu* (DTO offline/designation). **Không có gap nào được "sửa" trong Phase 01.**

## 6. Tiêu chí thiết kế (E)

16 nguyên tắc N1–N16 và 10 tiêu chí DC-01..DC-10 (`07`). Trục chính: **trung thực với server**, **không dữ liệu giả**, **một shell cho mỗi không gian**, **mobile-first cho mua vé/check-in**, **desktop-optimized cho Organizer/Admin**, **trợ năng WCAG 2.2 AA**, **bền với mạng/phiên**, **một thương hiệu một hệ token**.

## 7. Phụ thuộc, hạn chế và API chưa ổn định

| Hạng mục | Tình trạng | Ảnh hưởng |
|---|---|---|
| Backend Finalization / Frontend Handoff | **Không tồn tại** | Hợp đồng phải tự tổng hợp; rủi ro lệch |
| B09 (coupon/bundle/waitlist) | READY_FOR_INTEGRATED_BACKEND_VERIFICATION, chưa commit | Trường `eventName`, `offerExpiresAt` có thể đổi |
| B10 (guest/notification) | README: Phase 01 checkpoint, chờ quyết định | Trạng thái email, nội dung email |
| B11 (reporting) | READY_FOR_INTEGRATED_BACKEND_ACCEPTANCE_REVIEW; migration V29 chưa triển khai; **TL chưa xác nhận B11-D01** | Dashboard doanh thu |
| B12 (audit) | "closed pending TL review"; cổng AUTH-1..6 | Màn Audit |
| CR-SCOPE-002 (MOCK-only) | **PROPOSED**, TL D-01..D-14 còn mở | Có giữ VNPay trong checkout hay không |
| B07 | Không thấy bản ghi nghiệm thu trong phiên này | Scanner/thiết bị |
| Mobile native | **DEFERRED** (CR-SCOPE-001) | "Mobile-first" = web responsive |
| `docs/api/README.md` | Sai lệch route | Không dùng làm nguồn |
| Working tree | Backend sửa chưa commit; FE chỉ `MyTickets.jsx` sửa nhẹ | Đọc lại HEAD khi bắt đầu Phase 02 |

## 8. Đối chiếu với UX-01

`docs/design/ux-01/` là nghiên cứu trước (HEAD `01ad01f`, trước B07–B12). Nhiều phát hiện của nó đã **lỗi thời** (khóa thiết bị `localStorage`; kết quả offline) hoặc **thiếu** (audit, notification, designation, B09–B11). Tôi khuyến nghị **không** chạy lại toàn bộ UX-01 mà *tham khảo có chọn lọc* ở các phase sau (ví dụ phần đối thủ, design-tokens) sau khi đối chiếu với HEAD hiện tại. `03` §9 có bảng đối chiếu.

## 9. Câu hỏi cần quyết định tại cổng UX_RESEARCH_REVIEW

| ID | Người quyết định | Câu hỏi | Ảnh hưởng nếu chưa quyết |
|---|---|---|---|
| Q-01 | Owner | "Mobile-first" = **web responsive** (đúng CR-SCOPE-001)? | Phạm vi thiết kế |
| Q-02 | Owner | **Một tên thương hiệu** là gì (Gate-Keep / khác)? | Header, email, favicon |
| Q-03 | Owner/BA | Nội dung chính sách hoàn tiền/hủy để hiển thị là gì; người mua có thể yêu cầu hoàn tiền không (BRule-024 vs API ADMIN-only)? | P-04, GAP-08 |
| Q-04 | TL | Một **nguồn hợp đồng API** nào cho UX/FE (README batch? OpenAPI `/api-docs`?) và có lập tài liệu Frontend Handoff không? | Độ chính xác thiết kế |
| Q-05 | TL | Xác nhận B11-D01 (tách doanh thu thật/mô phỏng) | Dashboard Organizer |
| Q-06 | TL | Thời điểm chốt hợp đồng B12 để thiết kế Audit Center | Phase thiết kế Admin |
| Q-07 | TL | D-01..D-14 (CR-SCOPE-002): giữ VNPay trong checkout hay chỉ MOCK/FREE | Luồng thanh toán |
| Q-08 | TL | Đọc/khóa DTO `offline/designations`, `device/session`, `offline/*` để thiết kế "Chuẩn bị cổng" | P-31, P-33 |
| Q-09 | TL | Cho phép thêm công cụ kiểm thử trợ năng/hình ảnh (axe, Lighthouse, trình duyệt Playwright)? (`AGENTS.md`: dependency cần duyệt) | Kiểm chứng DC-06/07 |
| Q-10 | TL | API có thể đăng ký bổ sung (đơn đang giữ; `eventName` trong vé; giá thấp nhất ở danh sách; mã lỗi coupon ổn định) — *làm ở batch backend riêng*, hay thiết kế quanh thiếu sót? | GAP-01/03/06/11 |
| Q-11 | Nhóm | Có nguồn người dùng thật để kiểm chứng A-01..A-06 hay dùng role-play UAT gắn nhãn? | Độ tin cậy persona |
| Q-12 | Owner | Có thiết kế offline QR cho vé (xem vé khi mất mạng) không? | P-23 |

## 10. Đề xuất bước tiếp theo (sau khi duyệt)

**Phase 02 — Information Architecture & User Flow** (không bắt đầu trước khi được duyệt):
1. Đọc các DTO còn thiếu (Q-08) và xác nhận hợp đồng B09–B12 (hoặc ghi "chưa chốt").
2. Chốt sơ đồ site 5 không gian, bảng route → không gian → role (giữ route hợp đồng), mô hình chuyển không gian.
3. Luồng chi tiết cho J1–J11 kèm bảng trạng thái, dùng DC-01..DC-10 làm tiêu chí.
4. Danh mục trạng thái nghiệp vụ → nhãn/tông/hành động/cấm hiển thị (N15).
5. Kế hoạch kiểm chứng giả định và (nếu được duyệt) kiểm tra nền: chụp màn hình, đo tương phản, quét axe.

## 11. Danh mục tài liệu giao nộp

| File | Nội dung |
|---|---|
| `01-product-vision-and-scope.md` | Mục tiêu, giá trị khác biệt, phạm vi, năm không gian, role/actor/thiết bị, mức sẵn sàng backend |
| `02-user-segments-and-personas.md` | Phân khúc, persona (giả thuyết), JTBD, giả định cần kiểm chứng |
| `03-existing-frontend-audit.md` | Kiểm kê route/component, phân loại KEEP/IMPROVE/REDESIGN/REMOVE/MISSING, phát hiện, đối chiếu UX-01 |
| `04-user-journey-mapping.md` | 11 hành trình × bảng trạng thái |
| `05-backend-capability-matrix.md` | Ma trận UI ↔ API, độ ổn định, danh sách Gap |
| `06-ux-problems-and-opportunities.md` | 50 vấn đề/cơ hội có ưu tiên và phụ thuộc, bảng thông điệp check-in |
| `07-design-principles.md` | Nguyên tắc, anti-pattern, tiêu chí chấp nhận cấp thiết kế |
| `08-phase-01-research-report-vi.md` | Báo cáo này |

## 12. Xác nhận ràng buộc Phase 01

- Không thay đổi mã React/CSS, backend, DB, Docker, migration, `.env`.
- Không build ảnh Docker; không cài dependency.
- Không chạy test hay ứng dụng — **không có kết quả test nào được tuyên bố**.
- Không commit/stage/push. Tất cả file trong `docs/design/batch-13/` là **file mới, chưa theo dõi**.
- Không tạo dữ liệu giả; mọi persona/JTBD gắn nhãn *giả thuyết*.

**Dừng tại `UX_RESEARCH_REVIEW`.**
