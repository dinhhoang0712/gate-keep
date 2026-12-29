# Hướng dẫn thử soát vé (check-in) trên điện thoại thật

Dành cho thành viên nhóm vừa chạy `docker compose up -d --build` và muốn tự tay soát vé bằng điện thoại: quét QR bằng camera, soát khi mất mạng, đồng bộ lại và xem kết quả. Làm theo thứ tự, không cần biết trước hệ thống.

> Dữ liệu và tài khoản trong tài liệu này là dữ liệu **demo công khai**, chỉ dùng trên máy cá nhân hoặc mạng nhóm tin cậy. Không dùng ở môi trường thật.

## 0. Vì sao cần bước HTTPS

Trình duyệt điện thoại **chỉ cho dùng camera và Service Worker (chạy offline) trên trang HTTPS** hoặc `localhost`. Địa chỉ `http://<IP-máy-tính>:5173` mở được trang nhưng **không bật được camera**. Repo có sẵn script mở thêm một cổng HTTPS (443) cho điện thoại, dùng chứng chỉ riêng của máy bạn; điện thoại cài chứng chỉ gốc (CA) một lần.

```
Máy tính  ── http://localhost:5173 ──────────────┐  (không đổi)
Điện thoại ── https://<IP-máy-tính>/checkin (443) ─┴─► container frontend ─► ticketing-platform
```

Cổng 443 chỉ cho phép đúng các đường dẫn soát vé; mọi API quản trị trả 404 ở cổng này.

## 1. Chuẩn bị

| Cần | Ghi chú |
|---|---|
| Máy tính Windows 10/11 + Docker Desktop + Git (Git Bash) | script mở HTTPS viết bằng PowerShell |
| Điện thoại iPhone (Safari) hoặc Android (Chrome) | cùng **một Wi-Fi** với máy tính |
| Wi-Fi ở chế độ **Private** trên Windows | script từ chối nếu mạng là Public |
| Router **không** bật "AP/Client isolation" | nếu bật, điện thoại không thấy máy tính |

Điện thoại cần: iPhone dùng **Safari** (Chrome iOS cài được chứng chỉ nhưng phải bật quyền camera riêng, mục 8). Không dùng trình duyệt trong ứng dụng (Zalo, Facebook): không có Service Worker nên không soát offline được.

## 2. Chạy hệ thống

```bash
git clone https://github.com/SE2026-30-2/reliable-event-ticketing.git
cd reliable-event-ticketing
bash scripts/init-env.sh            # PowerShell: .\scripts\init-env.ps1
docker compose up -d --build
```

Đợi `docker compose ps -a` báo các dịch vụ `healthy`. Job `demo-seed` nạp dữ liệu demo khoảng **15 phút** sau khi web đã lên (giới hạn đăng nhập 5 lần/phút); theo dõi bằng `docker compose logs -f demo-seed`, xong khi thấy `"result": "PASS"`.

Khi xong bạn có (mở bằng máy tính):

| Địa chỉ | Là gì |
|---|---|
| <http://localhost:5173> | ứng dụng web |
| <http://localhost:8025> | **hộp thư demo (Mailpit)**: mọi email hệ thống gửi (xác minh, vé) nằm ở đây, không ra ngoài |

Tài khoản demo:

| Vai trò | Tài khoản | Mật khẩu |
|---|---|---|
| ADMIN | `admin@ticketing.local` | `Admin@12345` |
| ORGANIZER | `nam.vo@reliableticket.local` (chủ sự kiện thử bên dưới) và 14 tài khoản khác | giá trị `SEED_ORGANIZER_PASSWORD` trong `.env` |
| USER | `khach.hang01@example.test` … `khach.hang12@example.test` | giá trị `SEED_USER_PASSWORD` trong `.env` |

Sự kiện dành riêng cho buổi thử: **"Demo - Soát vé thử trên điện thoại (hôm nay)"**. Nó có sẵn **12 vé đã phát hành**: `khach.hang01` đến `khach.hang06`, mỗi người 2 vé. Mã QR của vé chỉ chủ vé xem được.

## 3. Mở cổng HTTPS cho điện thoại (PowerShell, thư mục gốc repo)

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File scripts\mobile\mobile-up.ps1 -Lan
```

Script tự: tìm IP LAN, tạo (hoặc dùng lại) CA và chứng chỉ máy chủ trong `%USERPROFILE%\.eventhub-dev-tls` (ngoài repo, hạn 14 ngày), tạo lại **chỉ** container `frontend` kèm cổng 443, rồi chạy 26 kiểm tra tự động. Cuối cùng in ra địa chỉ cho điện thoại, ví dụ `https://192.168.1.20/checkin`.

- Windows có thể hiện hộp thoại tường lửa cho Docker: chọn **chỉ mạng Private**.
- Báo `Port 443 is already in use`: tắt chương trình đang dùng 443 hoặc thêm `-Port 8443` (khi đó địa chỉ có `:8443`).
- Báo `.env sets VITE_... to an absolute URL`: đặt `VITE_USER_SERVICE_URL=/` và `VITE_TICKETING_SERVICE_URL=/` trong `.env` rồi `docker compose up -d --build frontend`.
- Máy tính khác đang cắm dây thì IP đổi; chạy lại script, nên đặt DHCP reservation cho máy tính.

## 4. Cài chứng chỉ gốc (CA) lên điện thoại (một lần)

File: `%USERPROFILE%\.eventhub-dev-tls\eventhub-dev-ca.crt`. **Chỉ gửi file `.crt`** (không gửi file `.key`). Gửi bằng cáp USB, AirDrop hoặc Nearby Share, không qua dịch vụ công cộng. So vân tay SHA-256 mà `mobile-cert.ps1` in ra với vân tay trong thông tin chứng chỉ trên điện thoại.

**iPhone**
1. Mở file `.crt` bằng Safari/Files → **Cho phép** tải hồ sơ.
2. Cài đặt → **Đã tải về hồ sơ** → **Cài đặt** (nhập mật mã).
3. Cài đặt → Cài đặt chung → Giới thiệu → **Cài đặt tin cậy chứng chỉ** → bật tin cậy hoàn toàn cho "EventHub local development CA". Bỏ qua bước này thì Safari vẫn báo chứng chỉ không an toàn.
4. Safari mở `https://<IP>/checkin`: phải thấy ổ khóa, không cảnh báo.

**Android (Chrome)**
1. Cài đặt → Bảo mật và quyền riêng tư → Thêm cài đặt bảo mật (tên khác nhau theo hãng) → Mã hóa & thông tin xác thực → **Cài đặt chứng chỉ → Chứng chỉ CA**, chọn file `.crt`.
2. Chrome mở `https://<IP>/checkin`: có ổ khóa, không cảnh báo. Cho phép **Camera** khi trình duyệt hỏi.

Trước khi quét, mở `https://<IP>/mv-probe/` trên điện thoại và bấm nút 1 đến 4: trang tự kiểm tra HTTPS, camera, Service Worker và bộ nhớ bền. Có mục đỏ thì xem mục 8.

## 5. Soát vé trực tuyến (online)

Chuẩn bị trên **máy tính**:

1. Đăng nhập `nam.vo@reliableticket.local` ở <http://localhost:5173/login>.
2. Vào trang **Thiết bị cổng** (`/admin/devices`) → thêm thiết bị, chọn sự kiện **Demo - Soát vé thử trên điện thoại (hôm nay)**, đặt tên (ví dụ `iPhone-Hoang`). **Khóa thiết bị chỉ hiện một lần**: sao chép ngay.
3. Chuyển khóa sang điện thoại bằng kênh riêng tư (ghi chú tự gửi, AirDrop văn bản, app chat với chính mình), rồi xóa sau buổi thử. Không đăng khóa lên nhóm chat.
4. Mở **cửa sổ ẩn danh** (hoặc trình duyệt khác), đăng nhập `khach.hang01@example.test`, vào `/me/tickets`, mở một vé để thấy mã QR cỡ lớn. Để màn hình máy tính sáng.

Trên **điện thoại**:

1. Mở `https://<IP>/checkin`. Dán **khóa thiết bị** vào ô "Dán khóa thiết bị" → **Kết nối**. Thấy "Đã kết nối thiết bị".
2. Chọn nguồn **Camera / Ảnh**, cho phép camera, hướng vào QR trên màn hình máy tính.
3. Kết quả mong đợi:

| Hành động | Kết quả hiện trên điện thoại |
|---|---|
| Quét QR vé hợp lệ lần đầu | chấp nhận (`ACCEPTED`), có tên người giữ vé |
| Quét lại đúng vé đó | **trùng** (`DUPLICATE`) |
| Quét vé của sự kiện khác | từ chối (`WRONG_EVENT`) |
| Quét vé đã bị hủy | từ chối (`TICKET_VOIDED`) |
| Dán nội dung QR đã sửa một ký tự | máy chủ từ chối ngay (HTTP 400, chữ ký không hợp lệ), không ghi nhận cho vào |
| Dùng khóa thiết bị đã thu hồi | "Thiết bị đã bị thu hồi" |

4. Chuyển sang tab **Lịch sử** để xem các lượt gần đây do máy chủ xác nhận. Trên máy tính, ADMIN xem dòng thời gian audit tại `/admin/audit` (nhật ký tập trung, mỗi lượt quét là một sự kiện `ADMISSION_ACCEPTED` hoặc `ADMISSION_DUPLICATE`).

Nhiều điện thoại: mỗi điện thoại một thiết bị và một khóa riêng, mỗi người dùng cặp vé khác nhau. Tất cả đi qua cùng một giới hạn tốc độ (10 yêu cầu/giây, burst 30): quét liên tục từ nhiều máy có thể gặp 429.

## 6. Soát vé khi mất mạng (offline) và đồng bộ

Hệ thống đã tự tạo khóa ký gói offline (job `offline-key-init`, `.env.example` đã bật `TICKETING_CHECKIN_OFFLINE_BUNDLE_SIGNING_KEY_PATH`). Nếu `.env` của bạn bỏ trống hai biến `TICKETING_CHECKIN_OFFLINE_BUNDLE_*` thì offline tắt: điền theo `.env.example` rồi `docker compose up -d ticketing-platform`.

Trên **máy tính** (đăng nhập ADMIN):

1. Vào `/admin/offline-authority` → **Chỉ định thiết bị**: chọn sự kiện thử và thiết bị `iPhone-Hoang` → **Chỉ định**, rồi **kích hoạt** designation vừa tạo. Một thiết bị chỉ được quét offline cho đúng một sự kiện, và chỉ sau khi kích hoạt.
2. Trong mục **Khóa xác minh gói offline** sao chép **JWK** và ghi lại **vân tay SHA-256**. Gửi hai thứ sang điện thoại **bằng hai kênh khác nhau** (vân tay là để chống bị đánh tráo khóa; thiết bị không tin khóa nằm trong chính gói tải về).

Trên **điện thoại** (còn mạng):

3. Mở `/checkin`, kết nối thiết bị, chọn chế độ **Ngoại tuyến**. Dán JWK và vân tay → **Chuẩn bị ngoại tuyến**. Chờ báo chuẩn bị xong. Từ lúc này điện thoại lưu danh sách vé hợp lệ của sự kiện cùng thời hạn (mặc định gói sống 6 giờ, gia hạn mỗi 15 phút khi có mạng).
4. **Tắt cả Wi-Fi lẫn dữ liệu di động** (chế độ máy bay là cách chắc nhất; ở iPhone, bật lại Wi-Fi sẽ có mạng trở lại). Giữ nguyên tab trình duyệt, đừng tải lại trang.
5. Quét 3 QR vé khác nhau (từ `khach.hang02…06` trên màn hình máy tính): mỗi lượt cho kết quả **tạm thời** (viền và nhãn "Tạm thời · trên thiết bị"), vì chưa có máy chủ xác nhận. Quét lại một vé đã quét: điện thoại báo trùng cục bộ. Quét một QR giả hoặc của sự kiện khác: **không cho vào / chưa quyết định được**.
6. Bật mạng lại → bấm **Đồng bộ ngay**. Hàng đợi gửi lên máy chủ trong một lô; trạng thái thành "Đã đồng bộ. Không còn lượt chờ gửi.". Máy chủ ghi: lượt hợp lệ `ACCEPTED`, lượt trùng `DUPLICATE`, chữ ký sai `INVALID_SIGNATURE`.
7. Kiểm tra: tab **Lịch sử**, hoặc ADMIN xem audit. Cổng offline luôn là *tạm thời*: **hai điện thoại cùng offline có thể cho cùng một vé vào**, máy chủ chỉ phát hiện trùng khi đồng bộ.

Thử thêm: khóa màn hình 30 giây rồi mở lại, đóng tab rồi mở lại (hàng đợi chưa gửi vẫn còn), ADMIN thu hồi thiết bị giữa chừng (lượt đồng bộ bị từ chối).

## 7. Bộ dữ liệu thử tự động (tùy chọn, đầy đủ nhất)

Cần Node 22 và phụ thuộc frontend (thư viện sinh QR): `cd frontend && npm ci` một lần (script dừng sớm, chưa tạo gì, nếu thiếu). Muốn có bảng khóa + QR sẵn cho nhiều điện thoại và nhiều môi trường (Safari tab, Safari Home Screen, Chrome iOS, máy tính), dùng script chuẩn bị. Nó tạo thêm sự kiện `MV-<ngày>`, 60 vé (kèm vé hủy, vé giả chữ ký, vé sự kiện khác), 5 thiết bị và quyền offline, rồi xuất bảng HTML riêng tư.

```powershell
scripts\mobile\mobile-prepare.ps1                              # chạy khô, chỉ in kế hoạch
scripts\mobile\mobile-prepare.ps1 apply --owner-authorized     # hỏi email và mật khẩu ADMIN bằng ô ẩn
scripts\mobile\mobile-prepare.ps1 validate                      # phải toàn PASS
```

> Script tạo 302 vé khách mời, mỗi vé kèm một email thông báo. Hạn mức gửi mặc định là 90 thư/ngày (`NOTIFICATION_DAILY_LIMIT`), nên phần lớn thư nằm ở trạng thái `PENDING` (vô hại; thư xác minh email và đặt lại mật khẩu luôn được gửi trước). Muốn Mailpit nhận hết, đặt `NOTIFICATION_DAILY_LIMIT=1000` trong `.env` rồi `docker compose up -d ticketing-platform` trước khi chạy `apply`.

Mở `.local\runtime\mobile\mobile-sheet.private.html` **trên màn hình máy tính** (có khóa và QR; không chụp, không chia sẻ; thư mục này đã được git bỏ qua). Làm theo các bài MV-00 đến MV-20 trong [docs/qa/mobile-verification/hardware-acceptance-plan.md](qa/mobile-verification/hardware-acceptance-plan.md) và ghi kết quả vào bản sao của `evidence/results-template.md`. Hướng dẫn chi tiết từng thiết bị: [iPhone](design/mobile-verification/07-iphone-quick-steps-vi.md), [Android](design/mobile-verification/08-android-quick-steps-vi.md), [chứng chỉ và dọn dẹp](design/mobile-verification/09-certificate-and-cleanup-vi.md). Điều khiển quản trị trong lúc thử (hết hạn authority, thu hồi thiết bị...): `node scripts\mobile\mobile-prepare.mjs admin <expire|revoke-authority|revoke-device|snapshot> <tên-thiết-bị>`.

## 8. Xử lý sự cố

| Triệu chứng | Nguyên nhân và cách xử lý |
|---|---|
| Điện thoại không mở được `https://<IP>` | khác Wi-Fi; router bật AP isolation; tường lửa Windows chặn (cho phép Docker trên mạng Private); IP đổi (chạy lại `mobile-up.ps1`); VPN hoặc "Private Wi-Fi Address" của iPhone đang bật |
| Cảnh báo chứng chỉ không an toàn | chưa cài CA, hoặc iPhone chưa bật **Cài đặt tin cậy chứng chỉ** (mục 4, bước 3) |
| Không thấy camera / "không có quyền" | iPhone Safari: Cài đặt → Safari → Camera → Hỏi/Cho phép. **Chrome iOS**: Cài đặt → Chrome → bật **Camera**. Android: quyền Camera của Chrome |
| Mở trong Zalo/Facebook không soát offline được | trình duyệt trong ứng dụng không có Service Worker; dùng Safari/Chrome |
| "Máy chủ từ chối khóa thiết bị" | khóa sai, thiết bị đã bị thu hồi hoặc khóa đã bị dán thiếu ký tự; tạo thiết bị mới |
| 429 khi quét nhiều | giới hạn chung 10 yêu cầu/giây; quét chậm lại |
| "Cần kết nối mạng để chuẩn bị ngoại tuyến" | phải chuẩn bị khi còn mạng, trước khi tắt Wi-Fi |
| Chuẩn bị offline báo vân tay không khớp | JWK và vân tay phải lấy từ cùng một lần mở trang `/admin/offline-authority`; khóa đã đổi thì lấy lại cả hai |
| Mail xác minh không thấy | mở Mailpit <http://localhost:8025> |
| Chứng chỉ hết hạn | `mobile-up.ps1` tự cấp lại chứng chỉ máy chủ khi CA còn hạn; hết hạn CA thì gỡ CA khỏi điện thoại, xóa thư mục TLS, chạy lại và cài CA mới |

Chắc chắn máy chủ hoạt động mà chưa xét điện thoại: chạy `node scripts\mobile\mobile-verify.mjs --url https://<IP> --ca %USERPROFILE%\.eventhub-dev-tls\eventhub-dev-ca.crt` trên máy tính (26 kiểm tra).

Android không có chứng chỉ (chỉ để chẩn đoán, một máy cắm cáp): bật USB debugging, chạy frontend ở cổng HTTP loopback rồi `adb reverse tcp:<cổng> tcp:<cổng>` và mở `http://localhost:<cổng>/checkin` (localhost là ngữ cảnh an toàn). Không thay thế được bài thử Wi-Fi và dữ liệu di động thật.

## 9. Dọn dẹp sau buổi thử

1. **Máy tính:** `scripts\mobile\mobile-down.ps1` (tạo lại `frontend` không có cổng 443; thêm `-RemoveCertificates` sau khi đã gỡ CA khỏi điện thoại).
2. **Điện thoại:** gỡ chứng chỉ CA (iPhone: Cài đặt → Cài đặt chung → VPN & Quản lý thiết bị → xóa hồ sơ; Android: Bảo mật → Thông tin xác thực người dùng → gỡ), xóa biểu tượng Home Screen và dữ liệu trang web, **xóa khóa thiết bị đã gửi sang**.
3. ADMIN thu hồi các thiết bị thử ở `/admin/devices` và hủy designation ở `/admin/offline-authority`; hoặc `mobile-prepare.ps1 cleanup --owner-authorized` nếu dùng bộ dữ liệu ở mục 7 (thu hồi, không xóa dữ liệu).
4. Xóa `.local\runtime\mobile\*.private.*` (khóa thiết bị và QR) khi không cần nữa.

## 10. Giới hạn đã biết

- Quét offline chỉ là quyết định **tạm thời**; hai thiết bị cùng offline có thể cho cùng một vé vào.
- Chứng chỉ gắn với địa chỉ IP và hạn 14 ngày; đổi IP thì cấp lại chứng chỉ máy chủ (CA giữ nguyên nên không cài lại CA).
- Mọi điện thoại dùng chung một giới hạn tốc độ.
- Mới có kiểm thử phần cứng thật trên **iPhone Safari (tab)**; Android, Safari Home Screen và Chrome iOS ở mức chẩn đoán probe, các bài MV còn lại chưa chạy: xem [platform-test-matrix.md](qa/mobile-verification/platform-test-matrix.md). Hướng dẫn Android chưa kiểm trên thiết bị thật.
- Khi cổng 8087/8091 bị mở ra LAN (đặt `API_BIND_ADDRESS=0.0.0.0` cho ứng dụng di động), `mobile-up.ps1 -Lan` từ chối trừ khi thêm `-AcknowledgeExposedBackend`. Bản clone mới mặc định chỉ lắng nghe `127.0.0.1`.
