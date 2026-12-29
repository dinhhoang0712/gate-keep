# Hướng dẫn demo máy quét trên điện thoại qua mạng LAN (HTTPS cục bộ)

> Tính năng **tùy chọn**, mặc định tắt. Chỉ mở **frontend** ra mạng LAN; backend (8091/8087), cơ sở dữ liệu, Kafka… **không** được mở. Không dùng tunnel/Cloudflare, không tắt kiểm tra TLS, không tự sửa tường lửa Windows. Chưa được kiểm chứng trên điện thoại thật nếu báo cáo cuối không nói rõ là đã kiểm chứng.

## Vì sao cần HTTPS
Trình duyệt chỉ cho phép camera trên **HTTPS** (hoặc `localhost`). Điện thoại truy cập `http://192.168.x.x:5173` sẽ **không** mở được camera. Trang soát vé tự phát hiện và báo lỗi; khi đó vẫn dùng được "Tải ảnh" hoặc "Nhập tay".

## Điều kiện
* PC và điện thoại cùng mạng Wi-Fi/LAN, mạng tin cậy (không dùng Wi-Fi công cộng).
* Backend đã chạy: `powershell -NoProfile -ExecutionPolicy Bypass -File scripts\start-local.ps1` (ticketing ở `localhost:8091`).
* `openssl` (đi kèm Git for Windows).
* Đã có thiết bị check-in và khóa (ví dụ tạo ở `/admin/devices`, hoặc dùng khóa demo trong `output\local-runtime\dataset-v6-demo-devices.private.json` — file này bị git bỏ qua, **không** commit).

## Bước 1 — Lấy IP LAN của PC
```powershell
ipconfig | findstr /i "IPv4"
```
Chọn địa chỉ của adapter Wi-Fi/Ethernet đang dùng (ví dụ `192.168.0.105`).

## Bước 2 — Tạo CA cục bộ và chứng chỉ có SAN là IP LAN
```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File scripts\scanner-lan-cert.ps1 -LanIp 192.168.0.105
```
Tệp được ghi **ngoài repository**, tại `%USERPROFILE%\.gate-keep-dev-tls\` (hiệu lực 14 ngày):
`gate-keep-dev-ca.crt` (chứng chỉ CA — công khai, cài lên điện thoại), `gate-keep-dev-ca.key` và `scanner-server.key` (**khóa riêng — không chia sẻ, không commit**), `scanner-server.crt`.

## Bước 3 — Cài CA lên điện thoại và tin cậy
* Chuyển **chỉ** `gate-keep-dev-ca.crt` sang điện thoại (cáp USB/AirDrop/chia sẻ cục bộ — không đưa lên dịch vụ công cộng).
* Android: Cài đặt → Bảo mật → Mã hóa & thông tin xác thực → Cài đặt chứng chỉ → Chứng chỉ CA. iOS: mở tệp → cài hồ sơ → Cài đặt → Cài đặt chung → Giới thiệu → Cài đặt tin cậy chứng chỉ → bật tin cậy.
* Sau buổi demo: gỡ chứng chỉ khỏi điện thoại và xóa thư mục `%USERPROFILE%\.gate-keep-dev-tls`.

## Bước 4 — Chạy frontend ở chế độ LAN
```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File scripts\scanner-lan-start.ps1 -Port 5174
```
Script đặt `SCANNER_LAN=1`, trỏ Vite tới chứng chỉ ở bước 2 và đặt `VITE_TICKETING_SERVICE_URL=/` để trình duyệt chỉ nói chuyện với chính máy chủ dev (cùng origin). Proxy chỉ chuyển tiếp đúng 3 đường dẫn tới `http://localhost:8091`:
`POST /api/checkin`, `GET /api/checkin/device/session`, `GET /api/checkin/device/records`. Mọi đường dẫn khác (actuator, quản trị, thanh toán…) **không** được proxy (trả về trang frontend).
Lần đầu Windows có thể hỏi cho phép Node.js trên mạng riêng tư — đó là quyết định của bạn; script không tự mở tường lửa.

## Bước 5 — Dùng trên điện thoại
Mở `https://192.168.0.105:5174/checkin` → dán khóa thiết bị → *Kết nối* → *Bật camera* → quét QR vé. Khi xong, nhấn Ctrl+C trong cửa sổ script để tắt.

## Kiểm tra nhanh trên chính PC (đã làm trong BATCH-07)
Với `curl --ssl-no-revoke --cacert %USERPROFILE%\.gate-keep-dev-tls\gate-keep-dev-ca.crt --resolve 192.168.0.105:5174:127.0.0.1 https://192.168.0.105:5174/checkin` → 200 và chứng chỉ được xác thực theo SAN IP; `/api/checkin/device/session` với khóa sai → 401 JSON; `/actuator/health`, `/api/checkin/devices`, `/api/payment/requests` → trả HTML của frontend (không tới backend).

## Gỡ rối
| Hiện tượng | Nguyên nhân thường gặp |
|---|---|
| Điện thoại không vào được | Windows chưa cho Node.js qua tường lửa mạng riêng tư; PC/điện thoại khác mạng; AP isolation trên router |
| Cảnh báo chứng chỉ | CA chưa được cài/tin cậy; IP LAN đổi → chạy lại bước 2 với IP mới |
| Camera không bật | Không phải HTTPS; chưa cấp quyền camera trong trình duyệt |
| Lỗi 401 khi kết nối | Khóa sai/đã thu hồi |

## Dọn dẹp sau buổi demo (bắt buộc)

1. Dừng máy chủ LAN (`scripts\scanner-lan-start.ps1` chạy ở cửa sổ riêng — đóng cửa sổ đó); kiểm tra `netstat -ano | findstr :5174` không còn dòng LISTENING.
2. Điện thoại: gỡ chứng chỉ CA đã cài (Android: Cài đặt → Bảo mật → Thông tin xác thực → Gỡ; iOS: Cài đặt → Cài đặt chung → VPN & Quản lý thiết bị / Tin cậy chứng chỉ → tắt/gỡ hồ sơ).
3. Máy tính: **không** có chứng chỉ nào được thêm vào kho tin cậy của hệ điều hành bởi các script này (đã kiểm tra `Cert:\CurrentUser\Root` — không có mục `gate-keep`). Nếu bạn tự thêm, gỡ bằng `certmgr.msc`.
4. Xóa thư mục chứa khóa riêng: `Remove-Item -Recurse "$env:USERPROFILE\.gate-keep-dev-tls"` (chứa `gate-keep-dev-ca.key` và `scanner-server.key`; các file này nằm ngoài repository và không bao giờ được commit).
5. Thu hồi các thiết bị demo (`/admin/devices`) và không dán khóa thiết bị vào chat, ảnh chụp màn hình hay báo cáo.
