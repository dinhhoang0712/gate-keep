# 04 - Persona (giả thuyết) và hành trình người dùng

> **Tất cả persona dưới đây là giả thuyết thiết kế**, suy ra từ BA (`02-Stakeholders`, `12-Role-Permission`), `docs/business-flows.md` và mã nguồn. Chưa được kiểm chứng bằng nghiên cứu người dùng thật (xem `UX-AC-USAB-01`).

## 1. Persona

### P1. Khách xem sự kiện (ẩn danh)
- **Mục tiêu:** tìm sự kiện phù hợp, biết giá/lịch/địa điểm, quyết định có mua không.
- **Tác vụ:** tìm, lọc theo danh mục, mở chi tiết, xem báo giá (`GET quote`).
- **Nỗi đau:** không biết còn vé không; bị ép đăng nhập quá sớm; link chia sẻ chết.
- **Thiết bị:** phần lớn điện thoại, mạng di động.
- **Cần biết:** tên, thời gian, địa điểm, giá cuối, còn bán không, chính sách hoàn/chuyển.
- **Ranh giới quyền:** chỉ sự kiện PUBLISHED; không đặt chỗ.
- **Thất bại nghiêm trọng:** thấy nút mua nhưng bị từ chối mà không rõ lý do (hết vé, chưa mở bán, hủy).
- **Yêu cầu:** nhanh, đọc được ngoài trời, trạng thái bán rõ.

### P2. Khách hàng đã đăng ký (người mua)
- **Mục tiêu:** mua vé nhanh và chắc chắn.
- **Tác vụ:** đăng ký, xác minh email, đăng nhập, quên mật khẩu, chọn loại vé/số lượng/mã giảm giá, giữ chỗ, thanh toán.
- **Nỗi đau:** email chưa xác minh bị chặn đặt chỗ (403) mà không hiểu; hết giờ giữ chỗ; thanh toán chờ lâu không biết kết quả.
- **Thiết bị:** điện thoại và máy tính.
- **Cần biết:** thời hạn giữ, tổng tiền chính xác, kết quả thanh toán là thật hay thử nghiệm.
- **Quyền:** chỉ thao tác trên đơn của mình; 404 cho đơn người khác.
- **Thất bại nghiêm trọng:** bị trừ tiền nhưng không thấy vé; thanh toán hai lần; hiểu nhầm đơn thử nghiệm là thật.
- **Yêu cầu:** trạng thái rõ qua mọi bước; không thanh toán lặp; lỗi có hướng dẫn.

### P3. Người giữ vé
- **Mục tiêu:** xuất trình QR ở cổng, chuyển nhượng hoặc đổi người dùng khi cần, vào lại hàng đợi.
- **Tác vụ:** xem vé, hiển thị QR, gửi lại email, chuyển nhượng (tối đa 2 lần, đóng trước 60 phút), vào/rời hàng đợi, nhận offer.
- **Nỗi đau:** không tìm thấy QR lúc xếp hàng; không biết vì sao không chuyển nhượng được; lỡ offer hết hạn.
- **Thiết bị:** điện thoại, đôi khi ngoại tuyến tại cổng (chưa có mạng).
- **Cần biết:** vé của sự kiện nào, giờ vào, trạng thái hợp lệ, lý do không chuyển được.
- **Quyền:** chủ vé.
- **Thất bại nghiêm trọng:** chuyển nhượng nhầm email; QR chụp màn hình bị dùng bởi người khác (đã chặn bằng vé mới); vé void mà vẫn tưởng hợp lệ.
- **Yêu cầu:** QR lớn, sáng, mở nhanh; xác nhận trước khi chuyển nhượng.

### P4. Nhà tổ chức
- **Mục tiêu:** tạo sự kiện đúng, bán vé, theo dõi và vận hành ngày diễn ra.
- **Tác vụ:** tạo/sửa/xuất bản/hủy sự kiện, loại vé và bundle, coupon, khách mời (<=200), đăng ký thiết bị, theo dõi dashboard, báo cáo/CSV.
- **Nỗi đau:** không biết còn thiếu gì trước khi xuất bản; quên ghi lại API key thiết bị (chỉ hiện một lần); nhầm khung giờ hiệu lực của vé.
- **Thiết bị:** chủ yếu máy tính; kiểm tra nhanh trên điện thoại.
- **Cần biết:** doanh thu thuần, số vé phát hành/đã vào, nhãn giao dịch mô phỏng.
- **Quyền:** chỉ sự kiện của mình (404 với sự kiện của người khác).
- **Thất bại nghiêm trọng:** hủy sự kiện nhầm (không hoàn tác); cấp thiết bị cho nhầm sự kiện; số liệu mô phỏng bị đọc như thật.
- **Yêu cầu:** checklist sẵn sàng, xác nhận phá hủy, dữ liệu có nhãn nguồn.

### P5. Quản trị hệ thống
- **Mục tiêu:** giữ hệ thống an toàn, xử lý ngoại lệ tài chính, quản lý người dùng.
- **Tác vụ:** đổi role, khóa/mở khóa, tra cứu thanh toán, hoàn tiền, xử lý hồ sơ nghĩa vụ tài chính, quản lý thiết bị toàn cục.
- **Nỗi đau:** không có trang tổng hợp tình trạng; phải biết ID để tra cứu; thao tác nhạy cảm không đủ ngữ cảnh.
- **Thiết bị:** máy tính, màn hình rộng.
- **Cần biết:** số tiền chính xác (từ máy chủ), bằng chứng nhà cung cấp, lịch sử xử lý.
- **Quyền:** toàn cục, nhưng bảo vệ "last ADMIN".
- **Thất bại nghiêm trọng:** hoàn tiền sai; khóa nhầm admin cuối; đóng hồ sơ tài chính khi chưa có bằng chứng.
- **Yêu cầu:** mật độ cao, lọc, dòng thời gian, xác nhận có tên đối tượng và hậu quả.

### P6. Nhân viên soát vé (không dùng tài khoản; dùng khóa thiết bị)
- **Mục tiêu:** cho người đúng vào và chặn người sai, trong vài giây mỗi lượt.
- **Tác vụ:** thiết lập khóa thiết bị, quét camera/máy quét phần cứng/nhập tay, xem lịch sử, xử lý quét trùng.
- **Nỗi đau:** nắng chói, đông người, mạng yếu; không rõ kết quả "đã ghi nhận" hay "chưa xác nhận".
- **Thiết bị:** điện thoại cầm tay, máy tính bảng, máy quét USB/Bluetooth.
- **Cần biết:** CHO VÀO / TỪ CHỐI / CHƯA XÁC NHẬN và vì sao.
- **Quyền:** chỉ thiết bị ACTIVE trong phạm vi sự kiện (hoặc toàn cục do admin cấp).
- **Thất bại nghiêm trọng:** cho vào khi chưa xác nhận (F7-07); khóa thiết bị lưu lộ (F7-08); quét sai sự kiện.
- **Yêu cầu:** chữ rất lớn, màu + biểu tượng + chữ, mục chạm 56 px, không điều hướng nhầm ra ngoài.

## 2. Hành trình (24)

Mỗi hành trình ghi: persona, các bước, trạng thái nghiệp vụ, điểm rủi ro UX, màn hình. Mã màn hình ở `screen-inventory.csv`; trạng thái ở `ui-state-matrix.csv`.

| # | Hành trình | Persona | Các bước chính (trạng thái) | Rủi ro UX và xử lý | Màn |
|---|---|---|---|---|---|
| J01 | Khám phá sự kiện | P1 | Landing/Catalog -> lọc -> chi tiết -> xem báo giá | Tìm kiếm hoạt động, trạng thái bán rõ, link chia sẻ bền (`/events/:id`) | MKT-01..03 |
| J02 | Đăng ký và xác minh email | P2 | Register (201) -> email -> `/verify-email?token` (204) -> làm mới claim | Chưa xác minh vẫn duyệt được; hiển thị lý do chặn đặt chỗ; gửi lại có giới hạn (429) | SHR-02, SHR-05, PC-05 |
| J03 | Đăng nhập và khôi phục | P2 | Login (401/423) -> Forgot (204 chung) -> Reset | Không lộ email tồn tại; thông báo bị khóa (423); quay lại đúng trang (`state.from` chỉ đường dẫn nội bộ) | SHR-01, 03, 04 |
| J04 | Chọn vé | P2 | Chi tiết -> loại vé -> số lượng 1..10 | Bundle cho biết số vé vật lý; hết vé -> waitlist | MKT-03 |
| J05 | Áp mã giảm giá | P2 | Nhập mã -> quote | Lỗi mã (400) giải thích; báo giá không là bảo đảm | MKT-03 |
| J06 | Giữ chỗ | P2 | Reserve (RESERVED) -> `/checkout/:reservationId` | Cần đăng nhập + email đã xác minh (403); giới hạn 10 vé giữ, 10 lần/phút (429) | MKT-03, MKT-04 |
| J07 | Thanh toán | P2 | Chọn phương thức (capabilities) -> Pay | MOCK có nhãn; VNPay chuyển hướng; không trả tiền hai lần | MKT-04, MKT-06 |
| J08 | Thanh toán không chắc chắn | P2 | PENDING/UNDER_REVIEW -> poll sync -> kết quả | Không đọc là thất bại; 30 giây thì cho làm mới; 5 phút hiện hỗ trợ | MKT-05 |
| J09 | Nhận vé | P2/P3 | COMPLETED -> ISSUED (bất đồng bộ) -> email | Trạng thái "đang phát hành vé"; thử lại; không QR giả | MKT-05, PC-01 |
| J10 | Hiển thị QR | P3 | Vé -> chi tiết -> QR lớn | Chỉ ISSUED có QR; hướng dẫn tăng độ sáng; không chụp màn hình khuyến khích | PC-02 |
| J11 | Chuyển nhượng | P3 | Chi tiết -> Transfer (email người nhận) -> xác nhận (vé cũ TRANSFERRED) | Điều kiện/lý do không đủ; xác nhận không hoàn tác; người nhận có vé mới | PC-02, PC-03 |
| J12 | Vào và quản lý waitlist | P3 | Hết vé -> join -> WAITING -> OFFERED (email `/checkout/{reservationId}`) -> trả tiền hoặc từ chối | Hạn offer đếm theo giờ máy chủ; từ chối nhả ngay | MKT-03, PC-04, MKT-04 |
| J13 | Tạo sự kiện | P4 | Form (DRAFT) -> ảnh bìa -> lịch bán | Checklist; kiểm tra ngày; ảnh JPEG/PNG | ORG-01, ORG-02 |
| J14 | Cấu hình loại vé | P4 | Loại vé (quota, hiệu lực, maxEntries 1..50, bundle 1..20) | Khung hiệu lực nằm trong sự kiện; giải thích maxEntries/bundle | ORG-04 |
| J15 | Coupon và bundle | P4 | Tạo/bật/tắt coupon; giải thích bundle | Mã 3..40 ký tự hoa; lượt dùng | ORG-05, ORG-04 |
| J16 | Khách mời | P4 | Nhập danh sách (<=200) -> xem lại -> phát hành (tất cả hoặc không) | Không QR trong phản hồi; lỗi theo dòng | ORG-06 |
| J17 | Đăng ký thiết bị | P4/P5 | Tạo thiết bị (nhãn, sự kiện) -> khóa hiện một lần | Hộp thoại khóa một lần; sao chép; xóa khi đóng; gắn đúng sự kiện | ORG-07, ADM-03 |
| J18 | Soát vé online | P6 | Nhập khóa -> quét -> kết quả máy chủ | Khóa bận; ba trạng thái; không thành công trước khi có phản hồi | SCN-01, SCN-02 |
| J19 | Thu hồi thiết bị | P4/P5 | Thu hồi (xác nhận) -> thiết bị gặp DEVICE_REVOKED | Xác nhận nêu thiết bị; không hoàn tác | ORG-07, ADM-03 |
| J20 | Lịch sử vào cổng | P4/P6 | Lịch sử máy chủ theo sự kiện / thiết bị | Chờ BATCH-07 (MAP-31, MAP-39) | ORG-10, SCN-01 |
| J21 | Điều tra tài chính | P5 | Tra cứu payment/reservation -> provider events -> hồ sơ nghĩa vụ -> xử lý | Dòng thời gian; số tiền do máy chủ; bằng chứng | ADM-04, ADM-05 |
| J22 | Xử lý phi tài chính | P5 | Case của giao dịch mô phỏng -> disposition `NON_FINANCIAL_CLOSE` | Nhãn mô phỏng; không gọi là hoàn tiền | ADM-05 |
| J23 | Hủy sự kiện | P4/P2 | Hủy (không hoàn tác) -> dừng bán; vé và thanh toán xử lý riêng | Xác nhận gõ tên sự kiện; không hứa hoàn tiền tự động; người mua thấy "Sự kiện đã hủy" | ORG-02, MKT-03 |
| J24 | Báo cáo vận hành | P4 | Báo cáo, analytics 7/30/90 ngày, CSV | Nhãn mô phỏng/sandbox; CSV có BOM | ORG-11, ORG-09 |

Mọi hành trình tôn trọng trạng thái chuẩn của BA; không có luồng thương mại nào ngoài danh sách FR (không ghế ngồi, phí dịch vụ, hoàn tiền một phần).
