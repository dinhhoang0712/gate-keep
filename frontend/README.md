# GateKeep - Frontend

React 18 + TypeScript + Vite. Gọi trực tiếp hai backend (không có API Gateway): `user-service` cho đăng nhập/đăng ký, `ticketing-platform` cho mọi thứ còn lại. Tổng quan hệ thống: [`../README.md`](../README.md), API: [`../docs/api/`](../docs/api/README.md).

## Chạy

```bash
npm install
cp .env.example .env   # tùy chọn, mặc định đã trỏ localhost
npm run dev            # http://localhost:5173
npm run build          # tsc -b && vite build
npm test               # vitest
```

Backend cần chạy trước (xem [`../docs/setup.md`](../docs/setup.md)). Cả hai backend chỉ cho phép CORS từ `http://localhost:5173` (đổi bằng `CORS_ALLOWED_ORIGINS` ở backend nếu dùng origin khác).

| Biến | Mặc định | Ý nghĩa |
|---|---|---|
| `VITE_USER_SERVICE_URL` | `http://localhost:8087` | base URL của `user-service` |
| `VITE_TICKETING_SERVICE_URL` | `http://localhost:8091` | base URL của `ticketing-platform` |

## Trang và route

| Route | Trang | Ai dùng | Làm gì |
|---|---|---|---|
| `/` | `EventListPage` | công khai | sự kiện sắp diễn ra, **tìm theo tên/địa điểm** |
| `/events/:eventId` | `EventDetailPage` | xem: công khai; mua: cần đăng nhập | mô tả/banner, chọn loại vé (gói, số lượt vào), **mã giảm giá có báo giá tức thì từ server**, người dùng vé; hết vé → **vào danh sách chờ**. Sự kiện nháp chỉ chủ/ADMIN mở được |
| `/checkout/:reservationId` | `CheckoutPage` | người mua | tổng tiền do server tính (sau coupon); chuyển sang VNPay hoặc mock; đơn 0đ xác nhận luôn |
| `/payment/result` | `PaymentResultPage` | người mua | quay về từ VNPay: hỏi server (đã hỏi lại VNPay), poll đến khi có QR |
| `/my-tickets` | `MyTicketsPage` | người mua | vé của tài khoản, QR, gửi lại email, **chuyển nhượng**; danh sách chờ (nhận lời mời → link thanh toán, từ chối) |
| `/verify-email`, `/forgot-password`, `/reset-password` | `VerifyEmailPage`, `ForgotPasswordPage`, `ResetPasswordPage` | công khai | đích của các link trong email; xác minh xong tự làm mới phiên để mua được ngay |
| `/checkin` | `CheckinScannerPage` | nhân viên (device key) | quét camera / **máy quét phần cứng** / dán, hàng đợi offline, vé nhiều lượt vào, kết quả cổng cỡ lớn |
| `/login`, `/register` | `LoginPage`, `RegisterPage` | công khai | đăng nhập/đăng ký (user-service) |
| `/manage` | `ManageEventsPage` | ORGANIZER / ADMIN | sự kiện của mình (ADMIN: tất cả) + tạo mới (nháp hoặc công khai) |
| `/manage/events/:eventId` | `ManageEventPage` | ORGANIZER / ADMIN | tab: **Details** (sửa, xuất bản, hủy), **Ticket types**, **Coupons**, **Guest list**, **Devices** (đăng ký/liệt kê/thu hồi), **Check-in live** (số liệu + biểu đồ theo giờ), **Reports** (doanh thu, CSV) |
| `/admin/users` | `AdminUsersPage` | ADMIN | cấp/thu role ORGANIZER |

`ProtectedRoute`/`ManagerRoute` chỉ tránh ngõ cụt cho người dùng; **backend mới là nơi quyết định** (403/404). Header hiện *Manage events* khi `roles` chứa `ADMIN` hoặc `ORGANIZER`. Sau khi account đổi (xác minh email, được cấp role), `useAuth().refresh()` đổi refresh token lấy access token mới vì token cũ vẫn mang claim cũ.

## Cấu trúc

```text
src/
├── api/         # client.ts (fetch + lỗi + 2 base URL, tải file CSV có token) và một module cho mỗi miền: auth, events, tickets, payment, checkin, devices, manage (coupon/khách mời/báo cáo)
├── components/  # Header, ProtectedRoute, ManagerRoute, EmailVerificationBanner, Pagination, QrImage; manage/ = các tab của console (Overview, TicketTypes, Coupons, Guests, Devices, Live, Report)
├── context/     # AuthContext (JWT trong sessionStorage)
├── pages/
└── utils/       # offlineQueue (IndexedDB), myTickets (localStorage), format
```

`api/client.ts`: mặc định gọi `ticketing-platform`; `auth.ts` truyền `baseUrl: USER_SERVICE_URL`. Tùy chọn `auth: true` gắn `Authorization: Bearer …` (và báo lỗi 401 ngay nếu chưa đăng nhập), `auth: 'optional'` chỉ gắn khi đã có token (trang sự kiện công khai nhưng người quản lý mở được bản nháp của mình); `deviceKey` gắn `X-Device-Key` (thông tin xác thực của thiết bị, tách biệt với JWT người dùng).

## Check-in offline-first (`CheckinScannerPage`)

Mục tiêu: không mất lần quét nào dù mạng chập chờn, và không đếm trùng khi gửi lại.

1. **Nhận mã**: camera qua `BarcodeDetector` (chỉ hiện nút khi trình duyệt hỗ trợ), **máy quét phần cứng** (USB/Bluetooth giả lập bàn phím: bật *Hardware scanner mode*, ô nhập luôn giữ focus, máy quét gõ mã + Enter), hoặc dán payload. Cùng một mã trong 3 giây được bỏ qua (camera báo lặp nhiều lần mỗi giây). Kết quả server mới nhất hiện cỡ lớn (ENTRY OK / DUPLICATE / …) cho nhân viên ở cổng.
2. **Xác minh ngay trên thiết bị** (`utils/qrVerify.ts`, WebCrypto, không cần mạng): kiểm tra chữ ký RS256 bằng public key đã cache và khung `validFrom..validUntil` trong chữ ký. Hiện kết quả **tạm thời**: hợp lệ / giả / chưa tới giờ / hết hạn / đã quét trên máy này / chưa thể xác minh (chưa từng tải khóa). Vé nhiều lượt vào mang claim `me` (số lượt tối đa, mặc định 1): máy chỉ báo "đã quét" khi số lần quét tại máy đạt `me`.
3. **Ghi trước, gửi sau**: mỗi lần quét tạo `{ qrPayload, idempotencyKey: crypto.randomUUID(), clientCheckinAt }` và được **lưu vào IndexedDB trước** (`utils/offlineQueue.ts`), rồi mới thử gửi — nên đóng tab/crash ngay sau khi quét cũng không mất.
4. **Flush**: `POST /api/checkin/batch`, tối đa 50 mục/lần, theo thứ tự `clientCheckinAt`. Chạy khi mở trang, khi sự kiện `online` bắn ra, và sau mỗi lần quét.
5. **Kết quả cuối cùng**: mọi outcome server trả về (kể cả `DUPLICATE`, `INVALID_SIGNATURE`…) là kết quả cuối cùng → mục được xóa khỏi hàng đợi. Chỉ lỗi mạng hoặc 5xx mới giữ lại và **retry lùi dần** (1s, 2s, 4s… tối đa 30s). Gửi lại là an toàn vì server trả bản ghi cũ cho cùng `idempotencyKey`.
6. **Device key** do ADMIN hoặc nhà tổ chức tạo ở tab **Devices** của sự kiện (hiện một lần), lưu trong `localStorage` của thiết bị. Chưa nhập key thì hàng đợi chỉ tích lũy, không gửi.

**Khóa công khai**: tải từ `GET /.well-known/jwks.json` mỗi lần mở trang khi có mạng và cache trong `localStorage`; gặp `kid` lạ (server đổi khóa) thì tự tải lại, giới hạn 30 giây/lần. Trang hiện "Offline verification: ready" khi đã có khóa — **cần mở trang online ít nhất một lần** trên mỗi thiết bị.

**Hạn chế**: kết quả trên thiết bị chỉ là tạm thời — nó không biết vé đã được quét ở thiết bị khác hay bị void sau khi phát hành (chỉ phát hiện trùng trong chính máy này); server luôn xác minh lại và phán quyết khi đồng bộ. Khung hợp lệ được so với đồng hồ của thiết bị. Trên trình duyệt không có `BarcodeDetector` phải dùng ô dán payload.

## PWA (mở được khi không có mạng)

`public/sw.js` cache app shell (`index.html` + asset đã tải) nên **tải lại hoặc mở lại app khi mất mạng vẫn chạy**; chỉ lưu request cùng origin, không bao giờ cache lời gọi API. Chỉ đăng ký ở bản production (`npm run build`), không ở `npm run dev`. `manifest.webmanifest` cho phép "Cài đặt" lên màn hình chính (mở thẳng `/checkin`). Mỗi thiết bị cần mở app online một lần để nạp shell và khóa công khai.

## Dữ liệu lưu phía trình duyệt

| Nơi | Khóa | Nội dung |
|---|---|---|
| `sessionStorage` | `ticketing.auth` | access/refresh token (mất khi đóng tab) |
| `localStorage` | `ticketing.deviceKey` | API key của thiết bị check-in |
| `localStorage` | `ticketing.jwks` | JWK Set công khai để xác minh QR offline |
| `localStorage` | `ticketing.scannedHere` | số lần mỗi vé đã quét hợp lệ trên máy này (phát hiện trùng tức thì, tính cả vé nhiều lượt vào) |
| `localStorage` | `ticketing.wedgeMode` | bật/tắt chế độ máy quét phần cứng |
| IndexedDB `ticketing-checkin` / `queue` | `idempotencyKey` | hàng đợi quét chờ gửi |

## Ghi chú

- Thanh toán: với `TICKETING_PAYMENT_PROVIDER=mock` có nút "Simulate failed payment" (`forceOutcome: FAILED`, cần `TICKETING_PAYMENT_ALLOW_FORCE_OUTCOME=true`) để demo nhánh hủy đặt chỗ; với `vnpay`, "Pay now" chuyển hướng sang VNPay và trang `/payment/result` xác nhận qua server.
- Tiền hiển thị bằng `formatVnd` (chia 100 từ `priceCents`, đơn vị ₫); form tạo loại vé/coupon nhập bằng VND và đổi sang `priceCents` khi gửi.
- Sau khi tài khoản đổi trên server (xác minh email, được cấp role), `useAuth().refresh()` lấy access token mới; token cũ vẫn mang claim cũ.
- Test: `npm test` (vitest) kiểm tra xác minh QR — gồm cả test tương thích với QR/JWKS của backend thật, chỉ chạy khi đặt `LIVE_QR` và `LIVE_JWKS`. Chưa có test cho các trang.
