# BA-05 — Đặc tả use case

**BA Baseline v2.2.0 — DECIDED_FOR_COURSE_SCOPE** · 18/12/2026. Quyết định BA được ủy quyền, không phải xác nhận của khách hàng/giảng viên.

## Sơ đồ tổng quan
```mermaid
flowchart LR
 Buyer((Buyer)) --> UC1[UC-01 Buy ticket]
 Buyer --> UC5[UC-05 Transfer]
 Buyer --> UC7[UC-07 Waitlist]
 Buyer --> UC10[UC-10 Identity]
 Organizer((Organizer)) --> UC2[UC-02 Event management]
 Organizer --> UC8[UC-08 Coupon / guest]
 Organizer --> UC9[UC-09 Reporting]
 Organizer --> UC11[UC-11 Devices]
 Organizer --> UC12[UC-12 Cancel event]
 Staff((Staff device)) --> UC3[UC-03 Online scan]
 Staff --> UC4[UC-04 Offline sync]
 Admin((Admin)) --> UC6[UC-06 Refund]
 Admin --> UC10
 Admin --> UC12
 Provider((Payment provider)) --> UC6
 Provider --> UC1
 Admin --> UC13[UC-13 Central audit]
```

Mũi tên thể hiện tham gia, không phải quyền. Quyền: [12-Role-Permission](12-Role-Permission.md). Oracle chi tiết: [06-Acceptance](06-Acceptance.md).

## UC-01 — Mua và nhận vé

| Mục | Nội dung |
| --- | --- |
| Tác nhân chính | Người mua |
| Mục tiêu | Có vé hợp lệ cho sự kiện |
| Tiền điều kiện | Tài khoản ACTIVE, email đã xác minh; event đang mở bán |
| Kích hoạt | Người mua chọn loại vé |
| Hậu điều kiện thành công | Vé ISSUED đúng số lượng; một payment |
| Đảm bảo khi thất bại | Không trừ quota vĩnh viễn, không cấp vé, không mất dấu tiền đã thu |
| Truy vết | RES-01..05, PAY-01..06/08/10, TKT-01..03/08 |

**Luồng chính**

1. Người mua tìm sự kiện và xem loại vé.
2. Hệ thống báo giá theo số lượng và coupon.
3. Người mua gửi số lượng và thông tin người dùng vé.
4. Hệ thống giữ chỗ 10 phút và chốt giá.
5. Người mua thanh toán.
6. Hệ thống xác nhận kết quả từ nguồn tin cậy.
7. Hệ thống phát hành vé và xếp hàng gửi email.
8. Người mua xem QR.

**Luồng thay thế và ngoại lệ** (số đầu là bước của luồng chính)

- **3a.** Chưa xác minh email: từ chối 403, không giữ chỗ.
- **4a.** Hết quota: từ chối 409, đề nghị vào danh sách chờ (UC-07).
- **4b.** Vượt 10 vé đang giữ: 429.
- **5a.** Người mua hủy giữ chỗ khi chưa có payment: nhả quota và coupon.
- **5b.** Hết hạn giữ: hệ thống hủy hold đủ điều kiện.
- **6a.** Kết quả chưa rõ: giữ PENDING, đối soát, không thu lại.
- **6b.** Thất bại đã xác minh: nhả hold.
- **6c.** Thu được tiền nhưng không cấp vé được: ghi REFUND_REQUIRED.
- **7a.** Phát hành gián đoạn: tiến trình phục hồi cấp một lần.

## UC-02 — Thiết lập và quản lý sự kiện

| Mục | Nội dung |
| --- | --- |
| Tác nhân chính | Organizer hoặc ADMIN |
| Mục tiêu | Đưa sự kiện lên bán đúng cấu hình |
| Tiền điều kiện | Có quyền quản lý |
| Kích hoạt | Tạo sự kiện mới |
| Hậu điều kiện thành công | Event PUBLISHED hiển thị đúng |
| Đảm bảo khi thất bại | Cấu hình cũ giữ nguyên |
| Truy vết | EVT-01..09, TYP-01 |

**Luồng chính**

1. Tạo sự kiện DRAFT.
2. Thêm loại vé, quota, giá, khung hiệu lực.
3. Đặt lịch bán, danh mục, ảnh bìa.
4. Xuất bản.
5. Theo dõi và chỉnh sửa trường được phép.

**Luồng thay thế và ngoại lệ** (số đầu là bước của luồng chính)

- **1a.** Dữ liệu sai: 400, không tạo.
- **3a.** Ảnh sai định dạng hoặc quá cỡ: không gắn banner, giữ dữ liệu form.
- **4a.** Sự kiện đã hủy hoặc đã kết thúc: 409.
- **5a.** Sửa giờ khi đã có giữ chỗ: 409.
- **5b.** Thao tác trên sự kiện của người khác: 404.

## UC-03 — Soát vé online

| Mục | Nội dung |
| --- | --- |
| Tác nhân chính | Nhân viên cổng (thiết bị) |
| Mục tiêu | Cho đúng người vào đúng số lượt |
| Tiền điều kiện | Thiết bị ACTIVE, đúng phạm vi event |
| Kích hoạt | Quét QR |
| Hậu điều kiện thành công | Đúng một lượt được ghi |
| Đảm bảo khi thất bại | Không ACCEPTED, có mã lý do |
| Truy vết | CHK-01..05, CHK-08, CHK-09 |

**Luồng chính**

1. Thiết bị gửi khóa, nội dung QR và mã lượt quét.
2. Hệ thống kiểm tra thiết bị.
3. Hệ thống xác minh chữ ký, event, khung giờ, quyền của vé.
4. Hệ thống cấp số lượt vào.
5. Ghi bản ghi kiểm toán và trả ACCEPTED.

**Luồng thay thế và ngoại lệ** (số đầu là bước của luồng chính)

- **2a.** Khóa sai hoặc thu hồi: từ chối.
- **3a.** QR sai chữ ký, sai event, vé vô hiệu, ngoài khung giờ, event đã hủy: trả mã tương ứng.
- **4a.** Đã dùng hết lượt: DUPLICATE.
- **1a.** Gửi lại cùng mã cùng nội dung: trả kết quả cũ, không đếm thêm.
- **1b.** Cùng mã khác thiết bị hoặc nội dung: 409, không lộ kết quả cũ.

## UC-04 — Soát vé khi mất mạng và đồng bộ

| Mục | Nội dung |
| --- | --- |
| Tác nhân chính | Nhân viên cổng |
| Mục tiêu | Tiếp tục cho vào có kiểm soát |
| Tiền điều kiện | Thiết bị được chỉ định offline khi còn online và đã tải dữ liệu |
| Kích hoạt | Mất kết nối |
| Hậu điều kiện thành công | Mọi lượt trong hàng đợi có kết quả server |
| Đảm bảo khi thất bại | Không mất lượt quét; không coi kết quả tạm là chính thức |
| Truy vết | CHK-06..09 |

**Luồng chính**

1. Thiết bị xác minh QR bằng dữ liệu cục bộ.
2. Lưu lượt quét vào hàng đợi bền.
3. Hiển thị PROVISIONAL.
4. Khi có mạng, gửi hàng đợi theo lô với mã cũ.
5. Server phân xử và trả kết quả từng lượt.
6. Thiết bị đánh dấu đã đồng bộ.

**Luồng thay thế và ngoại lệ** (số đầu là bước của luồng chính)

- **1a.** Thiết bị không được chỉ định, thiếu dữ liệu, hoặc biết event đã hủy: không cho vào tạm.
- **4a.** Đứt mạng khi gửi: giữ hàng đợi, gửi lại cùng mã.
- **5a.** Server nhận sau validUntil: EXPIRED_WINDOW.
- **5b.** Trùng lượt: server từ chối theo thứ tự ghi nhận.

## UC-05 — Chuyển nhượng vé

| Mục | Nội dung |
| --- | --- |
| Tác nhân chính | Người mua |
| Mục tiêu | Giao quyền vào cổng cho người khác |
| Tiền điều kiện | Vé ISSUED của mình, chưa dùng, còn trước hạn, dưới 2 lần chuyển |
| Kích hoạt | Chọn chuyển nhượng |
| Hậu điều kiện thành công | Vé cũ TRANSFERRED, vé mới ISSUED, quota không đổi |
| Đảm bảo khi thất bại | Vé cũ giữ nguyên |
| Truy vết | TKT-05, CHK-05, NTF-01 |

**Luồng chính**

1. Chọn vé và nhập người nhận.
2. Xác nhận.
3. Hệ thống vô hiệu vé cũ và tạo vé, QR mới trong một thao tác.
4. Gửi thông báo người nhận.

**Luồng thay thế và ngoại lệ** (số đầu là bước của luồng chính)

- **1a.** Người nhận trùng chủ hiện tại, quá hạn hoặc quá số lần: 409.
- **3a.** Vé đang được quét đồng thời: chỉ một trong hai thao tác thành công.

## UC-06 — Đối soát và hoàn tiền

| Mục | Nội dung |
| --- | --- |
| Tác nhân chính | ADMIN |
| Mục tiêu | Xử lý khoản tiền chưa rõ hoặc phải hoàn |
| Tiền điều kiện | Có payment và bằng chứng |
| Kích hoạt | Cảnh báo sau 5 phút hoặc yêu cầu hoàn |
| Hậu điều kiện thành công | Trạng thái tiền khớp xác nhận của nhà cung cấp |
| Đảm bảo khi thất bại | Không ghi REFUNDED khi chưa xác nhận |
| Truy vết | PAY-06/07/09/10 |

**Luồng chính**

1. ADMIN mở hàng đợi hồ sơ tài chính.
2. Xác nhận đã tiếp nhận.
3. Điều tra và ghi hướng xử lý kèm dẫn chứng.
4. Nếu đủ điều kiện hoàn: hệ thống ghi yêu cầu trước khi gọi nhà cung cấp.
5. Nhà cung cấp xác nhận hoàn toàn phần.
6. Hệ thống cập nhật REFUNDED, thu hồi quyền vé và báo cáo.

**Luồng thay thế và ngoại lệ** (số đầu là bước của luồng chính)

- **4a.** Ngoài điều kiện tự nguyện (vé đã dùng, quá hạn): 409.
- **4b.** Payment MOCK/FREE: không có lệnh tiền thật.
- **5a.** Nhà cung cấp chưa rõ: giữ trạng thái, khóa quyền, không gửi lại mù.

## UC-07 — Danh sách chờ

| Mục | Nội dung |
| --- | --- |
| Tác nhân chính | Người mua |
| Mục tiêu | Được mua khi có chỗ trống |
| Tiền điều kiện | Hết chỗ; tài khoản đã xác minh |
| Kích hoạt | Vào danh sách chờ |
| Hậu điều kiện thành công | Mục CONVERTED |
| Đảm bảo khi thất bại | Không chiếm quota khi chỉ đang chờ |
| Truy vết | WLT-01..03 |

**Luồng chính**

1. Người mua gửi số lượng.
2. Hệ thống ghi WAITING.
3. Khi có chỗ, hệ thống chọn mục đầu tiên vừa số lượng.
4. Tạo hold thật 10 phút và báo người mua.
5. Người mua thanh toán (UC-01 từ bước 5).

**Luồng thay thế và ngoại lệ** (số đầu là bước của luồng chính)

- **1a.** Đã có mục cùng loại hoặc quá 5 mục: 409.
- **5a.** Từ chối hoặc hết hạn: nhả chỗ, chuyển mục tiếp theo.

## UC-08 — Coupon và khách mời

| Mục | Nội dung |
| --- | --- |
| Tác nhân chính | Organizer |
| Mục tiêu | Ưu đãi và mời khách trong sức chứa |
| Tiền điều kiện | Sở hữu event |
| Kích hoạt | Tạo coupon hoặc mời khách |
| Hậu điều kiện thành công | Coupon hoặc vé GUEST được tạo |
| Đảm bảo khi thất bại | Không có kết quả một phần |
| Truy vết | CPN-01..03, GST-01 |

**Luồng chính**

1. Tạo coupon hoặc nhập danh sách khách.
2. Hệ thống kiểm tra quy tắc và quota.
3. Lưu coupon hoặc cấp vé khách mời toàn bộ một lần.

**Luồng thay thế và ngoại lệ** (số đầu là bước của luồng chính)

- **2a.** Mã trùng: 409; giá trị sai: 400.
- **2b.** Không đủ quota cho cả danh sách: không cấp vé nào.

## UC-09 — Báo cáo và theo dõi cổng

| Mục | Nội dung |
| --- | --- |
| Tác nhân chính | Organizer hoặc ADMIN |
| Mục tiêu | Biết tình hình bán vé, doanh thu, vào cổng |
| Tiền điều kiện | Có quyền với event |
| Kích hoạt | Mở báo cáo |
| Hậu điều kiện thành công | Số liệu đúng phạm vi và định nghĩa |
| Đảm bảo khi thất bại | Không lộ dữ liệu, QR hay khóa |
| Truy vết | RPT-01..05, CHK-10 |

**Luồng chính**

1. Xem tổng hợp và biểu đồ.
2. Lọc khoảng ngày.
3. Xem lịch sử lượt quét.
4. Xuất CSV.

**Luồng thay thế và ngoại lệ** (số đầu là bước của luồng chính)

- **1a.** Event của người khác: 404.
- **2a.** Khoảng ngày hoặc múi giờ sai: 400.

## UC-10 — Danh tính và tài khoản

| Mục | Nội dung |
| --- | --- |
| Tác nhân chính | Khách, người dùng, ADMIN |
| Mục tiêu | Truy cập an toàn đúng quyền |
| Tiền điều kiện | Email hợp lệ |
| Kích hoạt | Đăng ký hoặc đăng nhập |
| Hậu điều kiện thành công | Phiên đúng quyền hiện hành |
| Đảm bảo khi thất bại | Không cấp token |
| Truy vết | IDN-01..12 |

**Luồng chính**

1. Đăng ký.
2. Xác minh email.
3. Đăng nhập.
4. Làm mới phiên khi hết hạn.
5. Đăng xuất.

**Luồng thay thế và ngoại lệ** (số đầu là bước của luồng chính)

- **3a.** Sai mật khẩu 5 lần: khóa; ADMIN cuối cùng bị hãm 15 phút thay vì khóa.
- **3b.** Quên mật khẩu: đặt lại bằng liên kết một lần, thu hồi mọi phiên.
- **3c.** ADMIN đổi role hoặc khóa: có hiệu lực ngay, giữ ít nhất một ADMIN.

## UC-11 — Quản lý thiết bị soát vé

| Mục | Nội dung |
| --- | --- |
| Tác nhân chính | Organizer hoặc ADMIN |
| Mục tiêu | Cấp và thu hồi thiết bị |
| Tiền điều kiện | Có quyền với event; đang online |
| Kích hoạt | Đăng ký thiết bị |
| Hậu điều kiện thành công | Tối đa một thiết bị offline mỗi event |
| Đảm bảo khi thất bại | Quyền cũ không đổi |
| Truy vết | CHK-01..03, CHK-06 |

**Luồng chính**

1. Đăng ký thiết bị và nhận khóa một lần.
2. Cài khóa trên máy quét.
3. Chỉ định một thiết bị offline nếu cần.
4. Thu hồi khi không dùng.

**Luồng thay thế và ngoại lệ** (số đầu là bước của luồng chính)

- **3a.** Đã có thiết bị offline đang hoạt động: 409.
- **3b.** Không xác nhận được quyền cũ đã kết thúc: thiết bị thay thế chỉ online.

## UC-12 — Hủy sự kiện

| Mục | Nội dung |
| --- | --- |
| Tác nhân chính | Organizer hoặc ADMIN |
| Mục tiêu | Dừng bán, dừng vào cổng và xử lý nghĩa vụ |
| Tiền điều kiện | Event DRAFT hoặc PUBLISHED chưa kết thúc |
| Kích hoạt | Chọn hủy kèm lý do |
| Hậu điều kiện thành công | Event CANCELLED, nghĩa vụ được ghi |
| Đảm bảo khi thất bại | Không đánh dấu đã hoàn tiền khi chưa có xác nhận |
| Truy vết | EVT-03, EVT-10, NTF-02 |

**Luồng chính**

1. Xác nhận hủy.
2. Hệ thống dừng bán và vào cổng trước.
3. Nhả hold chưa thanh toán; giữ khoản chưa rõ để đối soát.
4. Ghi nghĩa vụ hoàn tiền.
5. Thông báo người bị ảnh hưởng.

**Luồng thay thế và ngoại lệ** (số đầu là bước của luồng chính)

- **1a.** Đã hủy: thao tác lặp không tạo nghĩa vụ trùng.
- **2a.** Thiết bị offline chưa biết: organizer phải dừng cho vào tạm.

## UC-13 — Điều tra bằng nhật ký kiểm toán

| Mục | Nội dung |
| --- | --- |
| Tác nhân chính | ADMIN |
| Mục tiêu | Trả lời ai đã làm gì, khi nào |
| Tiền điều kiện | ADMIN đang ACTIVE |
| Kích hoạt | Có khiếu nại hoặc sự cố |
| Hậu điều kiện thành công | Có bằng chứng truy vết; lượt truy cập được ghi |
| Đảm bảo khi thất bại | Dữ liệu kiểm toán không bị sửa |
| Truy vết | AUD-01..05 |

**Luồng chính**

1. Tra cứu theo khoảng thời gian, người thực hiện hoặc tài nguyên.
2. Mở dòng thời gian.
3. Xem chi tiết; hệ thống ghi nhận lượt đọc.
4. Xuất bằng chứng.
5. Kiểm tra đối soát; phát lại bản ghi thiếu hoặc ghi xem xét.

**Luồng thay thế và ngoại lệ** (số đầu là bước của luồng chính)

- **1a.** Thiếu khoảng thời gian khi không có mỏ neo: 400.
- **3a.** Không ghi được lượt đọc: từ chối trả dữ liệu.
- **4a.** Hơn 10.000 dòng: từ chối, yêu cầu thu hẹp.
- **5a.** Mục xung đột: chỉ ghi xem xét, không sửa dữ liệu.
