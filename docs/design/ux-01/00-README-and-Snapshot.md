# UX-01 - Nghiên cứu sản phẩm, UI/UX và kiến trúc frontend (Product Experience 2.0)

Trạng thái: **NGHIÊN CỨU - dừng tại cổng UX design review**. Không có mã production, dependency, migration, mobile/Expo hay Git thay đổi nào. Các file trong thư mục này là tài liệu mới, chưa stage, chưa commit.

## 1. Ảnh chụp nguồn (source snapshot)

| Mục | Giá trị |
|---|---|
| Nhánh | `main` |
| HEAD cục bộ | `01ad01fff18f9706ccfa13cce5d891aa7fbad530` (2026-12-13, "docs(batch-06): design, QA evidence, anomaly manifest, incident report and handoff") |
| Working tree | **Bẩn**: 24 file backend đã sửa + 7 file mới (đường dẫn `checkin/**`, `SecurityConfig`, `GlobalExceptionHandler`, `RateLimitFilter`, migration `V19__checkin_idempotency_scoping.sql`, `CheckinHistoryController`...) = công việc BATCH-07 đang chạy, chưa được chấp nhận. Cùng với `docs/design/batch-07/` và `docs/qa/batch-07/` chưa theo dõi. |
| Frontend | Tại đầu phiên, phần hiển thị của `git status` chỉ liệt kê file backend (danh sách bị cắt ở 20 dòng nên **không khẳng định** frontend sạch). **Cuối phiên** quan sát được 12 file frontend đã sửa và một số file mới do BATCH-07 viết song song (`AppRoutes.jsx` thêm `/scanner`, `/manage/events/:eventId/admissions`, mở `/admin/devices` cho ORGANIZER; `Checkin.jsx`, `CameraScanner.jsx`, `checkinService.js`, `AdminDevices.jsx` đổi; thêm `AdmissionHistoryPage/`, `scannerRules.js`, `admissionHistoryService.js`; `package.json` thêm `tests/checkinScanner.test.mjs`). **UX-01 không tạo ra bất kỳ thay đổi nào ở đó.** Các phát hiện về scanner, thiết bị và bảng route được đọc ở đầu phiên và có thể đã lỗi thời so với cây hiện tại; phải đọc lại khi UX-02 bắt đầu. |
| So với GitHub | **Không so sánh** (không truy cập mạng tới repo). Mọi kết luận dựa trên cây cục bộ ở trên, không giả định GitHub = cục bộ. |
| Runtime | Vite dev server trả HTTP 200 tại `localhost:5173`; backend (`8080`) không chạy. Playwright chưa có trình duyệt tải về, **không cài** vì cấm cài dependency/binary ở UX-01. Vì vậy **không có ảnh chụp mới**; bằng chứng hình ảnh lấy từ ảnh đã commit của batch-05/06 (đánh dấu `VISUAL-PRIOR`). |

> Quy ước: BA baseline v2.1.1 ghi `Implementation = UNKNOWN`, `Verification = NOT_RUN` cho 70 yêu cầu. Tài liệu này không nâng bất kỳ mục nào lên "đã triển khai" chỉ dựa vào BA; trạng thái "đã có trong frontend" lấy từ mã nguồn.

## 2. Cấp độ bằng chứng

| Nhãn | Ý nghĩa |
|---|---|
| `STATIC` | Đọc từ mã nguồn, tài liệu hoặc token trong lần chạy này |
| `VISUAL-PRIOR` | Thấy trong ảnh Playwright đã commit (batch-05/06), chưa chạy lại |
| `UNVERIFIED` | Cần kiểm tra runtime |
| `MOCKED` / `LIVE` | Dùng ở kế hoạch QA: Playwright API giả vs. backend thật (không được lẫn) |
| Giả thuyết | Persona, hành trình và xếp hạng ưu tiên chưa kiểm chứng bằng nghiên cứu người dùng |

## 3. Phạm vi đã đọc

BA: `09-Data-Screens`, `12-Role-Permission`, `19-Scope-Gaps`, `features.json` (70 FR; 53 Must, 17 Should), `permissions.json` (đọc qua `12`). Tài liệu: `docs/business-flows.md`, thiết kế BATCH-07 (`04`, `15` và danh sách tệp). Backend: toàn bộ ánh xạ `@*Mapping` của `ticketing-platform` và `identity-service`; enum `TicketStatus`, `PaymentStatus`, `WaitlistStatus`, `DeviceStatus`, `CheckinOutcome`, `EventStatus`; thông báo email waitlist. Frontend: `App`, `main`, `AppRoutes`, `PrivateRoute`, `Header`, `AdminLayout`, `Checkout`, `PaymentResult`, `Checkin`, `EventCard`, số liệu cho từng trang; toàn bộ danh sách service và test. Chưa đọc từng dòng của mọi trang (xem mục "Giới hạn").

## 4. Giới hạn của nghiên cứu này

1. Không có ảnh chụp mới; phần lớn trong 19 trang chưa có bằng chứng viewport (chỉ có ảnh batch-05/06 cho khoảng 6 trang) (`UX-F37`).
2. Không đọc từng DTO backend; ánh xạ API dựa trên controller + service FE + BA. Trường phản hồi cụ thể cần đối chiếu lại khi UX-02 bắt đầu (đặc biệt `GET /api/my/tickets`, xem `MAP-16`).
3. Cuộc tìm kiếm đối thủ dùng kết quả web công khai; không xem nội bộ sản phẩm (xem `03`).
4. Persona là giả thuyết.
5. BATCH-07 chưa được chấp nhận: mọi thứ liên quan thiết bị/soát vé đánh dấu `BATCH07_PENDING`.

## 5. Danh mục tài liệu

| File | Nội dung |
|---|---|
| `01-Product-Vision.md` | Tầm nhìn, nguyên tắc, mục tiêu đo được |
| `02-Current-UX-Audit.md` | Kiến trúc frontend hiện tại, kiểm kê, phát hiện (+ `ux-findings.csv`) |
| `03-Competitive-Research.md` | Ticketbox, Eventbrite, pretix, Stripe, Linear |
| `04-Personas-and-Journeys.md` | 6 persona, 24 hành trình |
| `05-Information-Architecture.md` | Sơ đồ site, điều hướng, đổi tên route (+ `route-mapping.csv`, `role-screen-matrix.csv`, `screen-inventory.csv`) |
| `06-Design-System.md` | Thương hiệu, token, trợ năng, responsive (+ `design-tokens.json`) |
| `07-Component-Specifications.md` | Mẫu tương tác và quy tắc tái sử dụng (+ `component-inventory.csv`) |
| `08-Portal-Specifications.md` | 5 portal + wireframe |
| `09-Domain-State-UX.md` | UX theo trạng thái nghiệp vụ (+ `ui-state-matrix.csv`) |
| `10-API-to-UI-Mapping.md` | Ánh xạ API và API còn thiếu (+ `api-screen-mapping.csv`) |
| `11-Frontend-Architecture-and-Migration.md` | Kiến trúc module và lộ trình chuyển đổi |
| `12-QA-and-Acceptance.md` | Kế hoạch QA (+ `ux-acceptance-criteria.json`) |
| `13-Scope-Estimate-and-Decisions.md` | Ước lượng và quyết định cho Technical Lead |
| `final-report-vi.md` | Báo cáo tổng hợp 23 mục |

Ghi chú: tôi đã xóa tệp nháp `docs/design/web-redesign/00-Research-and-Direction.md` do chính tôi tạo trước đó (chưa theo dõi bởi Git) vì thư mục `ux-01` thay thế nó.
