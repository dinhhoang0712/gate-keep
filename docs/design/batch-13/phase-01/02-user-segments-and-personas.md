# 02 — Nhóm người dùng, persona và Jobs To Be Done

> **Cảnh báo phương pháp.** Không có phỏng vấn, khảo sát, analytics hay quan sát người dùng thật trong repo. `[BA 02-Stakeholders]` ghi rõ kế hoạch phỏng vấn là *planned*, "no invented participation". Mọi persona và JTBD dưới đây là **giả thuyết thiết kế** suy ra từ BA, mã nguồn và quy tắc nghiệp vụ. Chúng dùng để định hướng thiết kế và để lập kế hoạch kiểm chứng, **không** phải kết quả nghiên cứu.

## 1. Bản đồ role / actor / thiết bị

| Không gian | Business actor | Danh tính kỹ thuật | Role JWT | Nguồn |
|---|---|---|---|---|
| Public | Khách (visitor) | Không | — | BA 12 |
| Customer | Buyer, Ticket holder, Waitlist member, Guest recipient (nhận vé mời / vé chuyển nhượng *theo email*) | JWT, ACTIVE; mua/đặt cần `email_verified` | `USER` (hoặc bất kỳ role nào) | BA 12, PD-06, PD-08 |
| Organizer | Event organizer | JWT, chỉ **sự kiện của mình** (khác → 404) | `ORGANIZER` | BA 12 |
| Check-in | Gate staff | `X-Device-Key` — thiết bị theo sự kiện hoặc toàn cục | **không có** | BA 12, `[CODE-BE]` `CheckinController` |
| Admin | Platform admin | JWT, quyền toàn cục có chọn lọc; "last ADMIN" được bảo vệ | `ADMIN` | PD-08 |

Điểm dễ nhầm cần thể hiện trong thiết kế:

1. **Buyer không phải role**. Một ORGANIZER đã xác minh email cũng mua được vé; ADMIN thì chuyển nhượng được *vé của chính mình* (BA 12: "Own eligible only").
2. **ADMIN không tự có mọi quyền**: không đọc được reservation của người khác (`GET /api/reservations/{id}` chỉ chủ đơn); hủy hold chỉ "where explicitly granted".
3. **Không tồn tại tài khoản STAFF.** Nhân viên cổng không đăng nhập; họ nhận khóa thiết bị từ organizer. Không thiết kế "đăng nhập nhân viên".
4. **Hai dạng "người nhận" không có tài khoản**: người nhận vé mời (Guest) và người nhận vé chuyển nhượng được xác định bằng **email**; họ không cần tài khoản để nhận vé (BA 17: guest không yêu cầu xác minh email trước khi phát hành). Thông điệp và email phải đủ sức đưa họ tới được vé.
5. Role là **tập hợp**; ADMIN+USER là hợp lệ. Điều hướng không được giả định một người chỉ thuộc một không gian.

## 2. Phân khúc người dùng và nhu cầu

### 2.1 Khách truy cập (Public)

| Mục | Nội dung | Mức bằng chứng |
|---|---|---|
| Họ là ai | Người tìm sự kiện workshop, hội thảo, âm nhạc, triển lãm, sự kiện cộng đồng/sinh viên, vé không gán ghế | `[BA BRD]` |
| Nhu cầu | Tìm nhanh theo tên/địa điểm/danh mục, hiểu: khi nào, ở đâu, giá, còn vé không, bán từ/đến khi nào | `[GIẢ THUYẾT]` |
| Khó khăn tiềm ẩn | Thẻ sự kiện hiện **không có giá/tình trạng còn vé** (API danh sách không trả) `[CODE-FE]` `EventCard`; không biết tới trang chi tiết mới thấy giá | `[CODE-FE]` |

### 2.2 Người mua / người giữ vé (Customer)

| Mục | Nội dung |
|---|---|
| Nhu cầu | Giữ vé trước khi hết; hiểu thời hạn giữ; trả tiền chắc chắn một lần; nhận vé đáng tin; chuyển/gửi lại vé; biết điều gì xảy ra khi thanh toán chưa rõ kết quả hoặc sự kiện bị hủy |
| Khó khăn | Đồng hồ giữ chỗ 10 phút; trần 10 vé; email phải xác minh mới đặt được; thanh toán qua redirect; mở vé tại cổng (QR) phải nhanh và hoạt động trên điện thoại; tìm lại đơn đang giữ (hiện **không có API "đơn của tôi"**) |
| Biến thể | Người nhận **vé mời/vé chuyển nhượng** (có thể chưa có tài khoản); người trong **waitlist** (nhận email offer, có hạn giữ chỗ) |

### 2.3 Nhà tổ chức (Organizer)

| Mục | Nội dung |
|---|---|
| Nhu cầu | Tạo/xuất bản/hủy sự kiện; loại vé; lịch bán; coupon; khách mời; thiết bị cổng; xem tiến độ bán, tỷ lệ tham dự, xuất CSV; xử lý hủy sự kiện có nghĩa vụ hoàn tiền |
| Khó khăn | Quy tắc bất biến (không sửa loại vé sau tạo, không đổi mốc giờ sau khi có reservation/ticket — PD-11, BA 17) cần được **giải thích trước khi bấm**; hủy sự kiện không đảo ngược; chuẩn bị thiết bị offline phải làm *khi còn online* (PD-04) |
| Chức năng backend có nhưng chưa có giao diện | Chỉ định authority offline (`/api/checkin/offline/designations/**`), xem trạng thái email (`…/notifications`), phân tích check-in (`/api/checkin/events/{id}/analytics`) — xem `03` và `05` |

### 2.4 Nhân viên cổng (Check-in Staff — thiết bị)

| Mục | Nội dung |
|---|---|
| Nhu cầu | Quét nhanh, kết quả rõ ngay cả khi ánh sáng kém/ồn; biết chắc *đã vào hay chưa*; xử lý vé trùng/hết hạn/sai sự kiện; tiếp tục khi mất mạng |
| Khó khăn | Phân biệt **kết quả của server** và **quyết định tạm thời offline** (PD-04/05); xung đột phát hiện sau khi đồng bộ; thiết bị phải được chuẩn bị trước (khóa + gói tin cậy + vân tay) — hiện nhập tay một JWK và vân tay SHA-256 `[CODE-FE]` `Checkin.jsx` OfflinePanel |
| Ngữ cảnh | Đứng, một tay, màn hình nhỏ, có thể dùng máy quét HID; nhiều lượt quét/phút |

### 2.5 Quản trị viên (Admin)

| Mục | Nội dung |
|---|---|
| Nhu cầu | Quản lý người dùng/role/khóa; thiết bị toàn cục; tra cứu thanh toán; xử lý hồ sơ tài chính (acknowledge ≤24h, xử lý ≤48h — mục tiêu vận hành PD-12); xem nhật ký audit tập trung |
| Khó khăn | Quyết định tài chính cần bằng chứng + lý do (1..500 ký tự); bảo vệ "last ADMIN"; không có tổng hợp liên sự kiện (B11-D14 chưa làm); audit API có nhưng không có giao diện |

## 3. Persona (giả thuyết)

Mỗi persona là một "người hư cấu có tên" chỉ để giúp thảo luận; đặc điểm lấy từ mục 2.

| Persona | Không gian | Bối cảnh giả định | Thiết bị | Kỳ vọng then chốt | Độ tin cậy |
|---|---|---|---|---|---|
| **Linh — sinh viên mua vé hội thảo** | Customer | Thấy sự kiện qua bạn bè, mua vào giờ nghỉ trên điện thoại, chưa chắc đã xác minh email | Điện thoại, mạng di động | "Đừng để tôi mất vé / bị trừ tiền mà không có vé" | `[GIẢ THUYẾT]` |
| **Minh — nhà tổ chức CLB sinh viên** | Organizer | Tổ chức 1–3 sự kiện/học kỳ, không chuyên, lần đầu dùng hệ thống | Laptop | "Cho tôi biết bước tiếp theo, đừng bắt tôi đọc tài liệu" | `[GIẢ THUYẾT]` |
| **Hà — tình nguyện viên soát vé** | Check-in | Được giao điện thoại + khóa thiết bị 15 phút trước giờ mở cửa, hàng người đang xếp | Điện thoại/tablet | "Xanh là cho vào, đỏ là không; nếu mất mạng thì làm sao?" | `[GIẢ THUYẾT]` |
| **Quân — quản trị nền tảng** | Admin | Xử lý ngoại lệ: vé không tới tay khách, tiền treo, tài khoản bị khóa | Desktop | "Cho tôi thấy bằng chứng và lịch sử trước khi tôi quyết định" | `[GIẢ THUYẾT]` |
| **Vy — người nhận vé mời** | Customer (chưa tài khoản) | Nhận email vé do organizer phát hành | Điện thoại | "Mở email → thấy vé → đưa cho cổng" | `[GIẢ THUYẾT]` |

Chưa tạo persona "khách vãng lai" riêng: nhu cầu đã gộp ở 2.1; tách thêm khi có dữ liệu.

## 4. Jobs To Be Done (giả thuyết)

Định dạng: *Khi [tình huống], tôi muốn [động lực], để [kết quả].* Cột "API hỗ trợ" chỉ ra job có khả thi với backend hiện tại hay không.

| ID | Persona | Job | API hỗ trợ (tóm tắt) | Ghi chú |
|---|---|---|---|---|
| J-01 | Linh | Khi tôi tìm sự kiện, tôi muốn lọc theo danh mục/tên, để nhanh tìm đúng | `GET /api/event?q&category&page` | Có |
| J-02 | Linh | Khi chọn loại vé, tôi muốn biết giá cuối (sau mã giảm giá) và còn vé không, để quyết định | `GET …/quote`, `GET …/ticket-types` (`remaining`) | Có |
| J-03 | Linh | Khi vé đã hết, tôi muốn vào hàng chờ, để có cơ hội nhận lại | `POST …/waitlist` | Có; offer qua email, có hạn giữ chỗ |
| J-04 | Linh | Khi đang giữ vé, tôi muốn thấy còn bao lâu và hủy được, để không giữ nhầm | `GET /api/reservations/{id}` (`serverTime`, `expiresAt`, `canCancel`), `POST …/cancel` | Có |
| J-05 | Linh | Khi trả tiền xong, tôi muốn biết chắc đã có vé chưa, để yên tâm | `GET /api/payment/requests/by-reservation/{id}`, `statusDetail` | Có (chỉ khi bật VNPay cho GET này — xem `05` mục E) |
| J-06 | Linh | Khi tới cổng, tôi muốn mở vé nhanh, để vào không chậm | `GET /api/my/tickets` (`qrPayload`, `canDisplayQr`) | Có; cần ngoại tuyến? **chưa có** `[CHƯA XÁC MINH]` |
| J-07 | Linh | Khi không đi được, tôi muốn chuyển vé cho bạn, để không phí | `POST …/transfer` | Có; hạn T−60 phút, tối đa 2 lần |
| J-08 | Linh | Khi muốn xem lại đơn đang giữ chưa trả tiền, tôi muốn có danh sách, để không phải nhớ link | *(không có)* | **Gap** — không có "đơn của tôi" |
| J-09 | Minh | Khi chuẩn bị sự kiện, tôi muốn tạo + xuất bản có hướng dẫn, để không sai | `POST/PATCH /api/event`, ticket types, schedule | Có |
| J-10 | Minh | Khi muốn kéo khách, tôi muốn tạo coupon / phát vé mời, để tăng tham dự | `…/coupons`, `…/guests` | Có |
| J-11 | Minh | Khi sắp mở cổng, tôi muốn cấp thiết bị và (nếu cần offline) chỉ định authority, để nhân viên sẵn sàng | `POST /api/checkin/devices`, `…/offline/designations/**` | Thiết bị có UI; **chỉ định authority chưa có UI** |
| J-12 | Minh | Khi sự kiện đang diễn ra, tôi muốn xem số vào/tỷ lệ/xung đột, để điều phối | `…/stats`, `…/timeline`, `…/analytics`, `…/records` | `analytics` (B11) chưa dùng ở FE |
| J-13 | Minh | Khi sau sự kiện, tôi muốn xuất báo cáo/CSV, để báo cáo | `…/report`, `…/attendees.csv`, `…/payments.csv` | Có |
| J-14 | Minh | Khi phải hủy sự kiện, tôi muốn biết hệ quả với người mua, để giải thích | `PATCH /api/event` `CANCELLED` + `cancelReason` | Có; phản hồi hậu hủy hạn chế (GAP-05 của UX-01 chưa xác minh lại) |
| J-15 | Hà | Khi quét, tôi muốn kết quả rõ trong <1 giây, để hàng không dồn | `POST /api/checkin` | Có |
| J-16 | Hà | Khi mất mạng, tôi muốn tiếp tục an toàn, để không chặn cổng | Offline sync/authority/lease/bundle | Có (B08) nhưng cần chuẩn bị trước |
| J-17 | Hà | Khi vé bị từ chối, tôi muốn biết **vì sao** và làm gì tiếp, để xử lý với khách | `outcome` + `detail` | Có |
| J-18 | Quân | Khi khách báo mất vé, tôi muốn tra payment/vé/lịch sử, để giải quyết | `GET /api/admin/payments/**`, `GET /api/ticket/{id}` | Có một phần |
| J-19 | Quân | Khi có hồ sơ tài chính, tôi muốn xác nhận và xử lý có bằng chứng | `…/financial-cases/**` | Có |
| J-20 | Quân | Khi nghi ngờ, tôi muốn truy vết hành động | `/api/admin/audit/**` | **API có, UI chưa có** |
| J-21 | Quân | Khi cần, tôi muốn khóa/mở tài khoản, cấp/thu role ORGANIZER | `/api/user/admin/users/**` | Có |
| J-22 | Vy | Khi nhận vé mời, tôi muốn mở được vé mà không phải đăng ký, để dễ | Email chứa QR | **Phụ thuộc nội dung email** (B10); `[CHƯA XÁC MINH]` mức độ |

## 5. Giả định cần kiểm chứng (đăng ký rủi ro nghiên cứu)

| ID | Giả định | Cách kiểm chứng đề xuất | Nếu sai thì |
|---|---|---|---|
| A-01 | Người mua chủ yếu dùng điện thoại | Phỏng vấn/khảo sát nhỏ nhóm sinh viên (có consent); hoặc role-play UAT gắn nhãn | Đổi trọng tâm responsive |
| A-02 | Organizer mới hiểu "DRAFT → PUBLISHED → CANCELLED" và ý nghĩa khóa cấu hình | Cognitive walkthrough với 3–5 người | Thêm hướng dẫn trong luồng tạo sự kiện |
| A-03 | Nhân viên cổng chấp nhận quy trình chuẩn bị offline (cấp JWK + vân tay) | Diễn tập 2 thiết bị (kế hoạch trong BA 02-Stakeholders) | Cần luồng "thiết lập một lần" đơn giản hơn — có thể cần API (xem `05`) |
| A-04 | 10 phút giữ chỗ đủ cho thanh toán qua VNPay sandbox | Quan sát checkout | Chính sách do BA/TL, UX chỉ hiển thị đúng |
| A-05 | Người nhận vé mời mở được email trên điện thoại và đưa QR tại cổng | Role-play | Cần trang xem vé công khai? (không có API → không đề xuất ngay) |
| A-06 | Admin sẽ dùng giao diện audit thay vì truy vấn trực tiếp | Hỏi TL/Owner | Có thể giảm ưu tiên màn audit |

Theo BA: nếu không có người dùng thật, dùng **role-play UAT gắn nhãn** với thành viên nhóm — không được trình bày như bằng chứng từ bên liên quan bên ngoài.
