# 05 — Hướng dẫn thiết lập điện thoại thật (script `scripts/mobile/*`)

> Dùng cho buổi kiểm thử phần cứng. **Cấu hình hiện hành (as-built, 2026-12-18): một container `frontend` duy nhất** — điện thoại vào `https://<IP-PC>/checkin` (cổng 443), máy tính vẫn dùng `http://localhost:5173`. Không còn container gateway riêng. Không mở tunnel công khai. Mạng phải là Wi-Fi/hotspot tin cậy (không dùng Wi-Fi công cộng). Điều kiện: `.env` có `VITE_USER_SERVICE_URL=/` và `VITE_TICKETING_SERVICE_URL=/`.

## A. Trên máy tính Windows (làm một lần)

1. Một lệnh: `powershell -NoProfile -ExecutionPolicy Bypass -File scripts\mobile\mobile-up.ps1 -Lan` — tự phát hiện IP LAN, **tái sử dụng CA và chứng chỉ nếu còn hạn ≥3 ngày và SAN đúng IP** (nếu không thì cấp lại bằng `scanner-lan-cert.ps1` của B07), **recreate container `frontend` Dev** (backend, database, volume không bị đụng) kèm một khối TLS tùy chọn (`frontend/nginx.conf` nạp `docker/mobile/mobile-https.conf` từ thư mục mount) và `docker/mobile/compose.mobile.override.yml`, chỉ mở cổng 443 trên IP LAN và từ chối nếu mạng không phải *Private*. Không có `-Lan` = chỉ loopback. Nếu backend 8087/8091 còn mở ngoài loopback thì script từ chối trừ khi có `-AcknowledgeExposedBackend`.
2. Kiểm tra tự động: `node scripts\mobile\mobile-verify.mjs --url https://<IP> --ca %USERPROFILE%\.gate-keep-dev-tls\gate-keep-dev-ca.crt --resolve 127.0.0.1` (26 kiểm tra: tài nguyên, SW, manifest, JWKS, 401 khi sai khóa, 404 cho API quản trị/internal).
3. Dữ liệu test: đặt `MV_ADMIN_EMAIL`/`MV_ADMIN_PASSWORD` (tài khoản ADMIN của stack), `node scripts\mobile\mobile-prepare.mjs` (dry-run) rồi `... apply --owner-authorized`. Tạo sự kiện `MV-<ngày>`, 60 vé + vé hủy/giả chữ ký/sự kiện khác, 5 thiết bị (khóa riêng mỗi môi trường), authority + snapshot; ghi vào `.local\runtime\mobile\` (git bỏ qua).
4. Kiểm tra từ điện thoại: trang chẩn đoán `https://<IP>/mv-probe/`.
5. Chứng chỉ hiện có hết hạn **2026-12-27** (CA cũng vậy); hết hạn → xóa thư mục TLS (sau khi gỡ CA khỏi điện thoại) rồi chạy lại.

## B. Android (Chrome)
1. Gửi **chỉ** `gate-keep-dev-ca.crt` sang điện thoại (cáp USB/Nearby Share, không qua dịch vụ công cộng).
2. Cài đặt → Bảo mật và quyền riêng tư → Thêm cài đặt bảo mật → Mã hóa & thông tin xác thực → Cài đặt chứng chỉ → **Chứng chỉ CA** (tên menu khác nhau theo hãng).
3. Chrome: mở `https://<IP-PC>/checkin` → phải có ổ khóa, không cảnh báo.
4. Cho phép Camera khi được hỏi.

## C. iOS (Safari)
1. AirDrop `gate-keep-dev-ca.crt` → "Đã tải về hồ sơ" → Cài đặt → Đã tải về hồ sơ → Cài đặt.
2. **Bắt buộc thêm**: Cài đặt → Cài đặt chung → Giới thiệu → Cài đặt tin cậy chứng chỉ → bật tin cậy hoàn toàn cho CA Gate-Keep ([Apple](https://support.apple.com/102390)). Một số bản iOS 18 báo CA không hiện ở danh sách này — nếu gặp, ghi lại phiên bản iOS và chuyển phương án dự phòng.
3. Safari: mở URL như trên. Tùy chọn: Chia sẻ → Thêm vào Màn hình chính (kiểm thử PWA đã cài, nhóm test 9–10).

## D. Dự phòng Android: `adb reverse` (không cần chứng chỉ)
Cài Android platform-tools, bật USB debugging, cắm cáp: `adb reverse tcp:443 tcp:443` rồi mở `https://localhost/...` **không dùng được** (chứng chỉ SAN IP); thay vào đó chạy frontend PoC ở cổng HTTP `localhost:5174` (`docker run -p 127.0.0.1:5174:8080 ...`) và `adb reverse tcp:5174 tcp:5174`, mở `http://localhost:5174/checkin` (localhost là secure context). Chưa thực thi (BLOCKED_HARDWARE).

## E. Demo nhiều thiết bị
Mỗi điện thoại cài CA một lần, dùng cùng URL, mỗi máy một khóa thiết bị riêng (thu hồi sau buổi demo). Cổng giới hạn 20 req/s/IP; **mọi điện thoại cùng đi qua cổng 8080 nội bộ nên dùng chung một giới hạn 10 req/s (burst 30) của frontend** — nhiều máy quét liên tục có thể gặp 429; kiểm tra Wi-Fi không bật *AP/Client isolation*.

## F. Dọn dẹp (bắt buộc)
```powershell
scripts\mobile\mobile-down.ps1 -RemoveCertificates   # recreate frontend không kèm cổng HTTPS; xóa CA/khóa riêng (sau khi đã gỡ CA khỏi điện thoại)
```
Trên điện thoại: gỡ chứng chỉ CA (Android: Bảo mật → Thông tin xác thực người dùng → gỡ; iOS: Cài đặt → Cài đặt chung → VPN & Quản lý thiết bị → xóa hồ sơ). Thu hồi thiết bị demo ở `/admin/devices`.
