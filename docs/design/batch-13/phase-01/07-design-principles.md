# 07 — Nguyên tắc và tiêu chí thiết kế

Đây là *tiêu chí* để đánh giá thiết kế ở các phase sau; chưa phải thiết kế. Mỗi nguyên tắc có: **vì sao** (bằng chứng), **quy tắc**, **kiểm tra được bằng cách nào**. Không chọn màu/phông/layout cụ thể ở Phase 01.

## Nhóm 1 — Trung thực về nghiệp vụ (ưu tiên cao nhất)

### N1. Giao diện chỉ nói điều server đã xác nhận
- **Vì sao:** PD-17 (callback trình duyệt không phải thành công), PD-04 (offline là tạm thời), K-04/K-05; F-01/F-05 là phản ví dụ.
- **Quy tắc:** (1) Không hiển thị "thành công/đã vào/đã thanh toán/đã hoàn tiền" khi chưa có trạng thái tương ứng từ server. (2) "Chưa rõ" là một trạng thái hợp lệ có ngôn ngữ riêng (đang xác minh, chờ phát hành), không bị gộp vào "thất bại". (3) Quyết định tạm thời trên thiết bị phải có nhãn và hình thức khác với xác nhận của server.
- **Kiểm tra:** bảng ánh xạ *trạng thái backend → hiển thị* (một nguồn duy nhất) có "Cấm hiển thị" cho từng trạng thái; test mock từng giá trị `statusDetail`, `outcome`, `unavailableReasonCode`.

### N2. Không dữ liệu giả để che thiếu sót backend
- **Vì sao:** yêu cầu BATCH-13; BA "no invented metric"; F-01, F-04, F-06, F-07.
- **Quy tắc:** thiếu API → *ẩn*, *ghi "chưa hỗ trợ"*, hoặc *dùng cách thay thế có thật*. Cấm: số liệu bịa, ảnh hotlink giả làm nội dung, KPI không có nguồn, biểu đồ mẫu, "Đang có N người xem". Dữ liệu minh họa chỉ ở công cụ thiết kế/preview, có nhãn rõ, và **không nằm trong bundle người dùng cuối**.
- **Kiểm tra:** rà soát tĩnh không còn literal số liệu/ảnh ngoài; mỗi số trên màn hình truy ra được endpoint.

### N3. Không bao giờ để UI quyết định quyền nghiệp vụ
- **Vì sao:** BA 12 "No UI-only security"; vé có `canDisplayQr/canTransfer/…` do server tính.
- **Quy tắc:** ẩn/vô hiệu hóa hành động theo cờ server và role để *hướng dẫn*, không để *bảo vệ*. Khi bị chặn (403/404/409), giải thích bằng `unavailableReasonCode`/`code`/`message` thay vì làm nút biến mất không lý do. 404 có thể là "không thuộc quyền" — thông điệp phải trung tính, không lộ tồn tại.
- **Kiểm tra:** test với mỗi role: truy cập trực tiếp URL không có quyền → trạng thái "không có quyền/không tìm thấy" nhất quán, không flash nội dung.

### N4. Tiền rõ ràng và có môi trường
- **Vì sao:** PD-12, B11-D01, BRule-005 (1/100 VND), release chỉ MOCK/FREE.
- **Quy tắc:** mọi số tiền dùng một hàm định dạng; số tiền do server tính (không tự cộng ở client); đơn MOCK/sandbox có nhãn *mô phỏng* ở mọi nơi hiện tiền (checkout, kết quả, báo cáo). `FREE` không hiện như thanh toán. Không dùng cụm từ gợi ý tiền thật khi môi trường là mô phỏng.
- **Kiểm tra:** thử từng provider/environment trong `capabilities`.

## Nhóm 2 — Thiết kế theo không gian và thiết bị

### N5. Năm không gian, mỗi không gian một "cảm giác" và một shell
- **Vì sao:** F-11/F-13/F-14: một thanh điều hướng cho mọi người gây nhầm.
- **Quy tắc:**
  - *Public/Customer:* thân thiện, tập trung hành động mua; điều hướng tối thiểu.
  - *Organizer:* công cụ làm việc theo vòng đời sự kiện; mật độ vừa; ưu tiên desktop.
  - *Admin:* mật độ cao, bảng/bộ lọc, bằng chứng và lý do; ưu tiên desktop.
  - *Check-in:* toàn màn hình, tối giản, vùng chạm lớn, không điều hướng tài khoản.
  - Cùng thương hiệu và cùng thư viện thành phần, khác shell và mật độ.
- **Kiểm tra:** mỗi route thuộc đúng một không gian (bảng route → không gian); người dùng nhiều role có công tắc không gian rõ.

### N6. Mobile-first cho mua vé, vé và check-in; desktop-optimized cho Organizer/Admin
- **Vì sao:** yêu cầu BATCH-13; ngữ cảnh sử dụng (xếp hàng ở cổng, mua vé trên điện thoại) — `[GIẢ THUYẾT]` cần xác nhận (A-01).
- **Quy tắc:** thiết kế khởi đầu ở 360–390px cho Customer & Check-in; dải tối thiểu 320px không cuộn ngang; vùng chạm ≥ 44×44 CSS px cho hành động chính (tối thiểu WCAG 2.2 là 24×24); hành động chính nằm trong tầm ngón cái. Organizer/Admin khởi đầu ở ≥1024px nhưng không hỏng ở tablet; bảng có chế độ thẻ hoặc cuộn có chủ đích, không cắt cột quan trọng.
- **Kiểm tra:** ảnh chụp/test ở 320/390/768/1024/1440; không cuộn ngang ngoài bảng được dự định.
- **Lưu ý phạm vi:** "mobile" ở đây là *web responsive* (CR-SCOPE-001); app native bị hoãn.

### N7. Check-in tối ưu cho tốc độ và độ chắc chắn dưới áp lực
- **Quy tắc:** một kết quả lớn chiếm màn hình; trạng thái kết nối/offline/hàng đợi luôn thấy; không yêu cầu điều hướng giữa hai lần quét; mọi kết quả có *hành động tiếp theo* (P-27); không dùng chỉ màu; không có chữ nhỏ hơn 16px ở khu vực kết quả; có chế độ ngang cho máy tính bảng.
- **Kiểm tra:** thử nghiệm với người dùng/role-play: thời gian hiểu kết quả; chạy từng `outcome` ở chế độ tối/sáng, ánh sáng mạnh.

## Nhóm 3 — Khả dụng và giảm thao tác

### N8. Hạn chế thao tác dư thừa, nhưng không bỏ bước an toàn
- **Quy tắc:** điền sẵn từ hồ sơ; nhớ lựa chọn qua đăng nhập; một CTA chính/màn; không bắt nhập lại khi lỗi. **Nhưng** giữ xác nhận cho hành động không đảo ngược (hủy sự kiện, thu hồi thiết bị, hoàn tiền, đổi role) với nội dung nêu *hệ quả*; không bỏ bước xác minh email; không rút ngắn luồng thanh toán bằng cách bỏ kiểm tra server.
- **Kiểm tra:** đếm số bước/ lượt chạm của các tác vụ chính trước-sau (J1, J7); không giảm số bước an toàn đã liệt kê.

### N9. Trạng thái luôn có đủ bộ
- **Quy tắc:** mỗi màn dữ liệu xử lý *tải · trống · lỗi (có Thử lại) · không có quyền · hết phiên · offline (nếu liên quan) · xung đột (nếu liên quan)*; thông điệp nói *điều gì xảy ra và làm gì tiếp*, không hiển thị mã nội bộ trần. Khi mạng chập, giữ dữ liệu đã nhập.
- **Kiểm tra:** bảng 8 trạng thái ở `04` được dùng làm danh sách nghiệm thu từng màn.

### N10. Ngôn ngữ nhất quán và có dấu
- **Quy tắc:** tiếng Việt là ngôn ngữ chính; một bảng thuật ngữ (hold = *giữ chỗ*, payment obligation = *khoản phải thu/hoàn*, device authority = *thiết bị được chỉ định soát vé offline*…); `lang="vi"`; ngày giờ định dạng `vi-VN` theo múi giờ hiển thị đã chọn (`Asia/Ho_Chi_Minh` cho báo cáo, B11); hiển thị múi giờ khi quan trọng (giờ vào cổng, hạn giữ chỗ). Mã kỹ thuật chỉ ở khu vực chi tiết/hỗ trợ (copy được).
- **Kiểm tra:** rà soát chuỗi; kiểm tra render dấu ở cỡ nhỏ `[CHƯA XÁC MINH]`.

## Nhóm 4 — Nhận diện thương hiệu và hình ảnh

### N11. Một thương hiệu, một hệ thiết kế
- **Vì sao:** ba tên (Gate-Keep, EventPass, gate-keep-fe), ba hệ style, màu `#4353ff` viết cứng.
- **Quy tắc:** Owner chốt **một tên** sản phẩm; một hệ token (màu ngữ nghĩa: thông tin/thành công/cảnh báo/lỗi/tạm thời/mô phỏng; chữ; khoảng cách; bo góc; độ nổi; chuyển động) dùng cho cả 5 không gian; màu sắc *mang nghĩa nghiệp vụ* nhất quán (ví dụ "tạm thời" không dùng chung màu "thành công"). Hiện đại, chuyên nghiệp: ít trang trí (bỏ chữ viết tay, emoji làm icon, hiệu ứng ping không cần thiết), nhiều khoảng trắng, hình ảnh sự kiện là nhân vật chính.
- **Kiểm tra:** không còn màu viết cứng ngoài token; cùng trạng thái → cùng nhãn/màu ở mọi không gian.

### N12. Hình ảnh sự kiện là nội dung, không phải trang trí
- **Quy tắc:** tỉ lệ cố định (ảnh banner chuẩn hóa JPEG phía server, có `thumbnail`); có khung mặc định *trung tính, nội bộ*, ghi rõ khi thiếu ảnh; luôn có `alt` hợp lý; kích thước khai báo để tránh nhảy bố cục; không hotlink bên ngoài. Ảnh demo `docs/design/batch-03/standard-dataset-v2/assets/` chỉ dùng cho prototype/dataset demo.
- **Kiểm tra:** không có URL ngoài hệ thống trong mã nguồn; LCP/CLS đo ở Phase kiểm thử `[CHƯA XÁC MINH]`.

## Nhóm 5 — Trợ năng (mục tiêu WCAG 2.2 AA)

### N13. Trợ năng là yêu cầu thiết kế, không phải kiểm thử cuối
- **Vì sao:** F-18..F-23: `lang="en"`, chữ 9–11px, bỏ outline, ARIA không đều.
- **Quy tắc:** tương phản văn bản ≥ 4.5:1 (lớn ≥ 3:1), thành phần giao diện/biểu tượng có nghĩa ≥ 3:1; focus nhìn thấy và không bị che; thứ tự tab = thứ tự đọc; mọi form có `label` và lỗi gắn `aria-describedby`; thông báo động dùng `role=status/alert` (không "cướp" focus); không chỉ màu để truyền nghĩa; `prefers-reduced-motion`; đồng hồ đếm ngược không phát âm mỗi giây (chỉ mốc quan trọng); hộp thoại có bẫy focus và trả focus; hỗ trợ phóng to 200%/reflow 320px; không phụ thuộc hover.
- **Kiểm tra:** axe/Lighthouse + duyệt bàn phím + một lượt NVDA/VoiceOver. *Chưa chạy lần nào ở Phase 01*; dùng công cụ nào là việc cần phê duyệt (thêm dependency/binary — `AGENTS.md`).

## Nhóm 6 — Độ bền khi mạng và phiên

### N14. Mạng và phiên không ổn định là điều bình thường
- **Quy tắc:** không mất lựa chọn/dữ liệu form khi 401/mạng chập; mọi thao tác ghi *idempotent* có thể thử lại (payment theo reservationId; check-in theo `idempotencyKey`; guest theo `Idempotency-Key`); phân biệt "chưa gửi", "đã gửi chưa rõ", "đã xác nhận"; đồng hồ giữ chỗ theo giờ server; không giả định đồng hồ máy khách; mất phiên → đăng nhập lại và quay về đúng bước.
- **Kiểm tra:** kịch bản mạng ngắt giữa chừng cho J1, J2, J5, J7.

## Nhóm 7 — Quy trình thiết kế

### N15. Một nguồn sự thật cho trạng thái, quyền, thuật ngữ
- **Quy tắc:** bảng *trạng thái → nhãn/tông/hành động/cấm hiển thị*; bảng *route → không gian → role*; bảng *API → màn → độ ổn định* (là `05`) sống cùng nhau và được cập nhật khi hợp đồng đổi. Không gấp ba bản sao ở FE.

### N16. Thiết kế theo hợp đồng hiện có
- **Quy tắc:** không đề xuất đổi API/DTO/schema/event name/Docker; giữ route hợp đồng; nhu cầu thiếu API vào sổ Gap, **không** vẽ màn như thể đã có. Màn phụ thuộc B09–B12 đánh dấu "hợp đồng chưa chốt" cho đến khi TL xác nhận.

## Danh sách "không làm" (anti-pattern) rút từ khảo sát

| Không | Vì sao |
|---|---|
| Số liệu thống kê uy tín bịa trên trang giới thiệu | BA + F-01 |
| Mô phỏng kết quả quét thành công làm CTA | F-02 |
| Nút/menu không điều hướng hoặc không hoạt động | F-03, F-08 |
| Màu xanh/"ĐƯỢC VÀO" cho quyết định offline tạm thời | PD-04 |
| Nút "Hoàn tiền" cho người mua | API ADMIN-only (GAP-08) |
| Chuông thông báo/đếm chưa đọc | Không có API (GAP-09) |
| "Bạn là người thứ N trong hàng chờ" | Không có dữ liệu (GAP-07) |
| Biểu đồ/KPI Admin tổng hợp khi chưa có API | GAP-02 |
| Tự suy luận quyền thao tác từ `status` vé | N3 |
| `window.confirm`/`alert` cho hành động có hệ quả | F-22 |
| Ảnh hotlink bên ngoài làm nội dung | F-06 |
| Tên sản phẩm khác nhau giữa các màn | `03` §1 (Gate-Keep / EventPass / gate-keep-fe) |

## Tiêu chí chấp nhận cấp thiết kế (dự thảo — để duyệt)

| ID | Tiêu chí | Loại bằng chứng |
|---|---|---|
| DC-01 | Mỗi màn có bộ 8 trạng thái (`04`) hoặc ghi lý do N/A | Rà soát tài liệu thiết kế |
| DC-02 | Mỗi trạng thái nghiệp vụ hiển thị có dòng "cấm hiển thị" | Bảng trạng thái |
| DC-03 | Không còn dữ liệu/ảnh/số liệu giả trong luồng sản phẩm | Rà soát tĩnh + duyệt |
| DC-04 | Mỗi màn truy ra được endpoint thật hoặc được đánh dấu Gap | Ma trận `05` |
| DC-05 | Mỗi route thuộc đúng một không gian; route hợp đồng được giữ | Bảng route |
| DC-06 | Tương phản, kích thước chữ tối thiểu, vùng chạm theo N13/N6 | Kiểm tra token |
| DC-07 | Luồng mua vé và check-in hoạt động ở 320px | Ảnh chụp/test (LIVE hoặc MOCKED — ghi rõ, không trộn) |
| DC-08 | Phân biệt rõ kết quả server và tạm thời ở check-in | Review + role-play |
| DC-09 | Tiền mô phỏng luôn có nhãn môi trường | Review |
| DC-10 | Các hành động không đảo ngược có xác nhận nêu hệ quả | Review |
