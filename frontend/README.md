# Gate-Keep Web

React 19, Vite 8, React Router 7, Tailwind CSS 4.

## Chạy

```powershell
npm ci
npm run dev
```

Backend cần chạy sẵn (xem [docs/setup.md](../docs/setup.md)). Khi chạy `npm run dev`, chép `.env.example` thành `.env` và đặt `VITE_USER_SERVICE_URL`, `VITE_TICKETING_SERVICE_URL`; backend chỉ cho phép CORS từ cổng 5173 và 5174. Trong Docker, NGINX phục vụ bản build và proxy `/api` nên dùng chung một origin. Giá trị `VITE_*` được nhúng lúc build: đổi thì phải build lại.

Kiểm tra trước khi đẩy code: `npm run lint`, `npm run test:unit`, `npm run build`.

## Cấu trúc `src/`

| Thư mục | Nội dung |
|---|---|
| `routes/waves/` | route chia theo nhóm màn: `pub`, `auth`, `buy`, `tickets`, `orgA`, `orgB`, `admin`, `checkin`, `audit` |
| `pages/` | màn hình |
| `components/ui`, `components/layout` | thành phần dùng chung và khung trang theo vai trò |
| `services/` | gọi API |
| `offline/` | phiên soát vé offline |

## Màn hình theo vai trò

| Vai trò | Đường dẫn chính |
|---|---|
| Khách | `/`, `/events`, `/events/:eventId`, `/policies/tickets` |
| Tài khoản | `/login`, `/register`, `/forgot-password`, `/me/profile` |
| Mua vé | `/checkout/:id`, `/payment/result` |
| Khách hàng | `/me/tickets`, `/me/waitlist` |
| Ban tổ chức | `/manage`, `/manage/events/:eventId/*` |
| Soát vé | `/checkin` |
| Quản trị | `/admin`, `/admin/users`, `/admin/payments`, `/admin/devices`, `/admin/offline-authority`, `/admin/audit` |

Ở bản dev, `/__design` hiển thị thư viện thành phần.

## Phong cách

"Giấy & Mực": nền giấy ấm, màu chính teal, điểm nhấn vàng nghệ, chữ Be Vietnam Pro và Fraunces. Dùng token và thành phần trong `components/ui`, không tự đặt màu rời.

## Soát vé offline

Kết quả khi mất mạng luôn là tạm thời. **Không đổi tên** hai IndexedDB `gate-keep-checkin` và `eventhub-device-key`: thiết bị đang chạy có dữ liệu chưa đồng bộ trong đó. Xem [docs/system/business-flows.md](../docs/system/business-flows.md).

## NGINX

`nginx.conf` chuyển `/api/user` tới identity, `/api/admin/audit/` tới audit, `/api/` còn lại tới ticketing; `/internal/` trả `404`. Giới hạn 10 yêu cầu/giây mỗi IP, burst 30. Sau thêm một lớp proxy nữa thì phải cấu hình trusted proxy để giới hạn theo IP còn đúng.
