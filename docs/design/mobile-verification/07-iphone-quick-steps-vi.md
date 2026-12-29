# 07 — iPhone: thao tác ngắn (Safari trước, rồi Safari Home Screen, rồi Chrome iOS)

**Chuẩn bị trên PC** (một lần, trong terminal của chính bạn — **đừng gửi mật khẩu qua chat**):
1. `scripts\mobile\mobile-prepare.ps1` (dry-run, xem kế hoạch) → `scripts\mobile\mobile-prepare.ps1 apply --owner-authorized`: script hỏi e-mail ADMIN và **mật khẩu bằng ô ẩn**, chỉ giữ trong bộ nhớ tiến trình. Rồi `... validate` (phải toàn PASS).
2. Backend 8087/8091 phải hết bind `0.0.0.0` (xem `handoff-backend-ports.md`) — sau đó `scripts\mobile\mobile-up.ps1 -Lan`.
3. Mở `.local\runtime\mobile\mobile-sheet.private.html` trên **màn hình PC** (khóa + QR, không chụp/chia sẻ). Sheet chia theo môi trường (`iphone-safari`, `iphone-safari-pwa`, `iphone-chrome`, `desktop`) và theo từng bài MV; mỗi môi trường có block vé riêng để không gây DUPLICATE chéo; 2 vé SHARED dành cho MV-14. iPhone và PC cùng Wi-Fi *Private*, tắt "Private Wi-Fi Address"/VPN nếu không vào được.

## A. Cài chứng chỉ (một lần cho cả Safari và Chrome iOS)
1. Gửi file `gate-keep-dev-ca.crt` (thư mục `%USERPROFILE%\.gate-keep-dev-tls`) bằng AirDrop/cáp. Chạm file → **Cho phép** tải hồ sơ.
2. Cài đặt → **Đã tải về hồ sơ** → Cài đặt (nhập mã). Đối chiếu vân tay SHA-256 với dòng "CA SHA-256 fingerprint" do `mobile-cert.ps1` in ra.
3. Cài đặt → Cài đặt chung → Giới thiệu → **Cài đặt tin cậy chứng chỉ** → bật cho "Gate-Keep local development CA". (Không thấy mục này = lỗi đã biết ở một số bản iOS 18 → ghi số phiên bản iOS, dừng, báo lại.)

## B. Safari (tab) — môi trường E1
1. Mở `https://<IP-PC>/mv-probe/` → ổ khóa, không cảnh báo. Bấm **1** (tự động), **2** (camera sau → cho phép), **3** (ghi dấu), **4** (SW thử). Cuộn xuống, **Chọn tất cả → Sao chép → gửi lại JSON** (không chứa khóa/QR).
2. Giữ camera đang bật, **bấm nút nguồn khóa màn hình 30 giây**, mở lại: xem nhật ký (visibility/track) — gửi lại.
3. Mở `https://<IP-PC>/checkin`. Quét mã khóa thiết bị `iphone-safari` từ sheet bằng **app Camera của iPhone** → Sao chép → dán vào ô khóa → *Kết nối*.
4. Làm lần lượt MV-01…MV-20 theo `docs/qa/mobile-verification/hardware-acceptance-plan.md`. Ghi kết quả vào bản sao `evidence/results-<ngày>.md`. Điều khiển quản trị trong lúc test: `node scripts\mobile\mobile-prepare.mjs admin <expire|revoke-authority|revoke-device|snapshot> iphone-safari`.
5. Offline (MV-05): dán JWK + vân tay (quét QR từ sheet) → *Chuẩn bị*. Cắt cả Wi-Fi **và** dữ liệu di động (Chế độ máy bay rồi bật lại Wi-Fi sẽ khôi phục mạng — chỉ bật Wi-Fi khi test phục hồi).

## C. Safari — Home Screen (E2)
Chia sẻ → **Thêm vào Màn hình chính** từ trang `/checkin`. Mở từ biểu tượng, dùng khóa thiết bị **`iphone-safari-pwa`** (kho dữ liệu tách riêng với tab). Lặp MV-09, MV-10 (đóng hẳn app bằng vuốt, mở lại; để nền 5 phút; khóa màn hình).

## D. Chrome iOS (E3)
Dùng khóa `iphone-chrome`. Làm A (đã tin cậy ở mức hệ thống), mở `/mv-probe/` trước: ghi lại kết quả camera, Service Worker, IndexedDB **đúng như thấy** — nếu thiếu camera/SW thì ghi FAIL hoặc PASS_WITH_LIMITATION, **không** tìm cách vượt qua.

## E. Cuối buổi
Gỡ hồ sơ CA (Cài đặt → Cài đặt chung → VPN & Quản lý thiết bị → xóa), xóa biểu tượng Home Screen, xóa dữ liệu website; PC: `scripts\mobile\mobile-down.ps1`.

## Phụ lục — dùng sự kiện và vé có sẵn trên Dev (không tạo sự kiện/vé mới)
`scripts\mobile\mobile-prepare.ps1 apply --owner-authorized --event <eventId>` chỉ tạo **thiết bị + authority offline** gắn nhãn `MV-<ngày>` trên sự kiện đã có. Mã QR của vé chỉ người giữ vé xem được (API admin không trả QR), nên: đăng nhập web app trên PC **bằng tài khoản đang giữ vé**, mở trang vé và quét QR đó bằng iPhone (mỗi vé vào cửa một lần; quét vé thật tạo bản ghi check-in vĩnh viễn). Sự kiện có loại vé còn hiệu lực lúc 2026-12-18: ví dụ `c543a2f4-7e2b-46b9-aacb-e365156449f2` (Đêm nhạc Hà Nội Live 2027, hiệu lực đến 2027-01-11).
