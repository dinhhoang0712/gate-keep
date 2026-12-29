# 08 — Android Chrome: thao tác ngắn (**DEFERRED_HARDWARE** cho tới khi có thiết bị)

Chưa có máy Android → mọi dòng Android trong `platform-test-matrix.md` giữ `DEFERRED_HARDWARE`; **không** ghi PASS dựa trên mô phỏng.

1. PC: `scripts\mobile\mobile-up.ps1 -Lan`; khóa thiết bị `android-chrome` (cần `node scripts\mobile\mobile-prepare.mjs admin designate android-chrome` rồi `activate android-chrome` để có authority).
2. Cài CA: gửi `gate-keep-dev-ca.crt` → Cài đặt → Bảo mật và quyền riêng tư → Thêm cài đặt bảo mật → Mã hóa & thông tin xác thực → **Cài đặt chứng chỉ → Chứng chỉ CA** (tên menu theo hãng). Chrome tin CA người dùng; một số app khác thì không (không ảnh hưởng).
3. Chrome: `https://<IP-PC>/mv-probe/` → chạy 1–4 → gửi JSON; sau đó `/checkin`.
4. Cài PWA: menu ⋮ → **Cài đặt ứng dụng / Thêm vào màn hình chính** (có thể cần icon PNG — xem G-06; ghi lại nếu không hiện).
5. MV-00…MV-20 như iPhone. Android có thêm: nút đèn pin (kiểm tra `torch`), Chrome có thể giữ camera tốt hơn ở nền — ghi lại thực tế.
6. Dự phòng không cần chứng chỉ (một máy, có cáp): bật USB debugging; PC cài `adb`; chạy frontend ở cổng HTTP loopback rồi `adb reverse tcp:<cổng> tcp:<cổng>` và mở `http://localhost:<cổng>/checkin` (localhost là secure context). Chỉ dùng để chẩn đoán — không thay thế bài test Wi-Fi/dữ liệu di động thật.
7. Cuối buổi: gỡ CA (Bảo mật → Thông tin xác thực người dùng), gỡ PWA; PC: `mobile-down.ps1`.
