# 11 - Đề xuất kiến trúc frontend và lộ trình chuyển đổi

Nguyên tắc: **giữ React 19, Vite, Tailwind 4, react-router 7, axios, kiến trúc dịch vụ hiện có** (chúng không phải nguyên nhân của vấn đề). Chuyển dần theo kiểu "strangler", không viết lại phá hủy. Không giả định thư viện mới; mọi dependency cần được duyệt riêng.

## 1. Chẩn đoán kiến trúc hiện tại

| Vấn đề | Bằng chứng |
|---|---|
| Không có shell dùng chung; mỗi trang tự render Header/Footer | 11 trang gọi `<Header/>` |
| Phụ thuộc chéo giữa các trang | `AdminDevices/Payments/Users` import `Dialog`, `Field`, `Icon` từ `EventManagementPage/managementUi`; `AdminPayments` nạp CSS của ba trang khác (event-management, admin-users, admin-devices); `AdminLayout` (trong `components/`) nạp CSS và `Icon` từ `pages/` |
| Component lớn trộn dữ liệu, trạng thái và markup | `MyTickets` 740, `EventDetail` 648, `Profile` 406 dòng |
| Ba hệ style | Tailwind inline / CSS theo trang / CSS nén một dòng |
| Quyền UI phân tán | `hasRole` gọi ở Header, PrivateRoute, từng trang |
| Bảng route phẳng, route preview DEV lẫn route thật | `AppRoutes.jsx` 96 dòng, 29 thẻ `Route` |

Điểm mạnh giữ lại: tầng `services/` tách rõ, `utils/*Presentation`, kiểm tra an toàn đã có test, lazy cho các trang nặng, test Playwright nhiều lớp.

## 2. Cấu trúc đề xuất (feature-based, theo portal)

```text
frontend/src/
  app/                    Provider (Auth, Router), khung lỗi, bảng route tổng, khởi tạo
  portals/
    marketplace/          routes.jsx, layout/PublicShell, features/{catalog, event-detail, checkout, payment-result}
    account/              routes.jsx, layout/AccountShell, features/{tickets, ticket-detail, waitlist, profile}
    studio/               routes.jsx, layout/StudioShell, features/{events, event-form, ticket-types, coupons, guests, devices, tickets, live, reports}
    admin/                routes.jsx, layout/AdminShell, features/{overview, users, devices, payments, financial-cases}
    scanner/              routes.jsx, layout/ScannerShell, features/{device-setup, scan, history}
    auth/                 routes.jsx, layout/AuthShell, features/{login, register, forgot, reset, verify}
  shared/
    ui/                   Button, Field, Dialog, Table, Badge, Alert, Toast, Icon, Skeleton...
    domain/               StatusBadge + dictionaries, MoneyText, TicketCard, PaymentTimeline
    format/               formatMoney, formatDate, relativeTime
    api/                  axiosClient + services hiện có (giữ nguyên, chuyển dần)
    auth/                 AuthContext, PrivateRoute -> RequireRole, workspace helpers
    hooks/                useResource, usePolling, useServerClock, useDocumentTitle
  styles/
    tokens.css            @theme (design-tokens.json)
    base.css              reset, :focus-visible, reduced motion
```

Quy tắc phụ thuộc (kiểm bằng ESLint `no-restricted-imports`, **không cần dependency mới**): `shared` không import `portals`; `portals/x` không import `portals/y` (trừ `shared`); `features/a` không import `features/b`; chỉ `app/` biết toàn bộ portal; component trong `shared/ui` không gọi API.

## 3. Composition và phân quyền

- `app/router`: nhận `routes` từ từng portal, nạp lười theo portal (`React.lazy` ở cấp portal) để Marketplace không tải Studio/Admin/Scanner.
- `RequireRole` (thay `PrivateRoute`): kiểm đăng nhập và vai trò bằng hàm `permissions` chung; **cùng một nguồn** cho Header/WorkspaceSwitcher và route guard để không lệch.
- Scanner có `deviceAuth` riêng, **không** dùng `AuthContext`; không chia sẻ trạng thái với phiên người dùng.
- Dev preview: đăng ký trong `app/devRoutes.jsx` chỉ nạp khi `import.meta.env.DEV`.

## 4. Loại bỏ phụ thuộc chéo CSS/component

1. Tạo `shared/ui` bằng cách **trích** `Dialog`, `Field`, `Icon`, `Panel`, `Table`, `Message` từ `managementUi.jsx` (giữ API tương thích), đổi import ở 4 nơi.
2. Chuyển style của chúng sang token; xóa nạp CSS chéo (`AdminPayments` nạp 3 file ngoài).
3. Với mỗi trang chuyển xong: xóa CSS riêng khi không còn nơi nào nhập (kiểm bằng `grep`, không bằng phỏng đoán).
4. `checkin.css`: viết lại thành module của `scanner/` dùng token; bỏ phông Arial riêng.
5. Quy tắc cuối: mọi style mới dùng token và utility Tailwind; không thêm file CSS theo trang.

## 5. Lộ trình chuyển đổi (không phá hủy)

| Bước | Nội dung | Độ rủi ro | Điều kiện hoàn thành |
|---|---|---|---|
| M0 Việc nhỏ ngay | `lang="vi"`, title theo route, bảo vệ `/my-tickets`, sửa nút tìm kiếm chết, bỏ `outline-none` thiếu thay thế | Thấp | Test hiện có vẫn xanh; thêm test cho guard |
| M1 Nền tảng | `tokens.css`, `shared/ui` (Button, Field, Dialog, Alert, Toast, Icon, Skeleton, StatusBadge), `format`, từ điển trạng thái; **chưa dùng ở trang nào** hoặc dùng ở một trang thử | Thấp | Story/test cho từng component; contrast token pass |
| M2 Shell và route | 5 shell, bảng route gom theo portal, alias (route-mapping.csv), workspace switcher, 404/403 | Trung bình (đụng URL) | Bảng route test: mọi alias và URL hợp đồng hoạt động |
| M3 Marketplace | Catalog, Event detail (tách), Checkout, Result | Trung bình (luồng tiền) | UX-AC-SAFE-01..03 xanh (mocked) + live buyer journey |
| M4 Personal | Tách MyTickets -> danh sách/chi tiết/hàng đợi, Profile | Trung bình | UX-AC-SAFE-07..08 |
| M5 Studio | Sidebar nhóm, checklist, chuyển tab -> route, dùng kit | Trung bình | Test screen13-16 cập nhật |
| M6 Admin | Overview, Users, Devices, Payments + cases deep link | Trung bình | Test screen17-18 cập nhật |
| M7 Scanner | Layout riêng, ba lớp kết quả, trạng thái camera | **Cao** (an toàn) | **Chỉ sau khi BATCH-07 được chấp nhận** |
| M8 Auth + dọn dẹp | Login/Register/Reset/Verify dùng kit; xóa CSS và icon trùng | Thấp | `grep` không còn nơi import file CSS cũ |

Mỗi bước là một PR nhỏ có thể hoàn tác độc lập; không bước nào đổi API, DTO, schema hoặc Docker Compose.

## 6. Chiến lược kiểm thử trong quá trình chuyển đổi

- Giữ `data-testid` hiện có và thêm role/label chuẩn; cập nhật selector theo từng trang chuyển, không viết lại cả bộ cùng lúc.
- Mỗi bước chạy: `npm run lint`, `npm run test:unit`, `npm run build` và **chỉ các spec Playwright liên quan** (không chạy toàn bộ hồi quy trừ khi người dùng yêu cầu).
- Ảnh chụp cơ sở (baseline) trước khi đổi để so sánh hình ảnh (UX-AC-VIS-01).

## 7. Quyết định kỹ thuật cần phê duyệt (xem `13`)

Nhúng font tự lưu trữ (tài sản mới, ảnh hưởng PWA scanner); công cụ axe/Lighthouse cho QA (dependency mới); có đưa `no-restricted-imports` vào ESLint (cấu hình, không phải dependency).
