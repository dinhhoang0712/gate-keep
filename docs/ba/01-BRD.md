# BA-01 — Business Requirements Document

**BA Baseline v2.2.0 — DECIDED_FOR_COURSE_SCOPE** · 18/12/2026. Quyết định BA được ủy quyền, không phải xác nhận của khách hàng/giảng viên.

## 1. Tóm tắt
Gate-Keep phân phối vé sự kiện không gán ghế và kiểm soát quyền vào cổng khi số lượng có hạn, thanh toán có thể chưa rõ kết quả và mạng ở cổng có thể mất. Đây là đồ án môn học: thanh toán mô phỏng/sandbox, dữ liệu giả lập, không vận hành thương mại.

## 2. Phát biểu vấn đề
Người mua, nhà tổ chức và nhân viên cổng cần một quy trình cấp và kiểm soát quyền tham dự chính xác. Sai sót làm mất quyền lợi người mua, vượt sức chứa hoặc gây tranh chấp tại cổng.

**Đối tượng:** workshop, hội thảo, chương trình âm nhạc, triển lãm, sự kiện cộng đồng và sinh viên.

**Mức tin cậy của bằng chứng:** vấn đề được suy ra từ luồng nghiệp vụ và mã nguồn. Chưa phỏng vấn người dùng, chưa có số liệu thị trường. Mọi mô tả hiện trạng dưới đây là **giả thuyết cần kiểm chứng**.

## 3. Hiện trạng giả định và trạng thái mong muốn
| Bước | Cách làm thủ công (giả thuyết) | Rủi ro | Trạng thái mong muốn |
| --- | --- | --- | --- |
| Đăng ký mua | Biểu mẫu, bảng tính | Bán vượt số chỗ | Giữ chỗ có hạn, quota nguyên tử |
| Thu tiền | Chuyển khoản, đối chiếu tay | Thu tiền mà không cấp vé, cấp trùng | Một yêu cầu thanh toán cho mỗi lần giữ chỗ, đối soát khi chưa rõ |
| Cấp vé | Gửi ảnh, danh sách tên | Sao chép, dùng lại | QR có chữ ký, giới hạn số lượt vào |
| Vào cổng | Dò danh sách | Chậm, tắc khi mất mạng | Quét online; offline tạm thời trên một thiết bị chỉ định |
| Sau sự kiện | Gộp số liệu tay | Không truy được ai làm gì | Báo cáo, xuất CSV, kiểm toán tập trung |

## 4. Mục tiêu nghiệp vụ và chỉ số đo
Các ngưỡng là **mục tiêu nghiệm thu của đồ án**, không phải số đo nền.

| Vấn đề | Mục tiêu | Chỉ số | Ngưỡng | Cách đo |
| --- | --- | --- | --- | --- |
| BP-01 quota cạnh tranh | BO-01 chính xác tồn vé | Số vé bán vượt quota | 0 | CT-01, CT-02 |
| BP-02 thanh toán chậm, lặp | BO-02 bảo vệ quyền lợi | Payment logic trên một reservation; vé cấp khi chưa xác nhận | đúng 1; 0 | CT-03, CT-07, CT-09 |
| BP-03 QR sao chép, vô hiệu | BO-03 hạn chế gian lận | Lượt vào chấp nhận so với maxEntries; QR giả được nhận | không vượt; 0 | CT-04, CT-10, CT-11 |
| BP-04 mất mạng ở cổng | BO-04 tiếp tục có kiểm soát | Lượt quét offline bị mất khi đồng bộ; số thiết bị offline được quyền mỗi event | 0; tối đa 1 | CT-05 |
| BP-05 quản lý thủ công | BO-05 quản lý sự kiện hiệu quả | Organizer mới tự tạo, xuất bản và xuất báo cáo không cần trợ giúp | ít nhất 4/5 người; không quá 10 phút cho tạo và xuất bản | UAT-04, UAT-14, đóng vai |
| BP-06 thiếu truy vết | BO-06 truy vết rõ | Lượt quét mới có bản ghi; thao tác nhạy cảm của ADMIN có bản ghi | 100% | CT-12, UAT-28 |
| BP-07 truy cập sai quyền | BO-07 bảo vệ dữ liệu | Truy cập hoặc thay đổi trái quyền thành công | 0 | CT-06 |
| BP-08 phân phối quota và ưu đãi | BO-08 phân phối đúng | Lượt coupon vượt giới hạn; chênh lệch tiền phân bổ bundle; offer vượt cap | 0; 0 đồng; 0 | CT-17, UAT-09, UAT-10 |

Chỉ số BO-05 là đề xuất mới ở bản 2.2.0, cần TL xác nhận.

## 5. Phạm vi
70 yêu cầu gốc cộng 7 yêu cầu dựng từ tính năng đã xây (CR-BA-001): tổng 77 FR, 12 NFR, 18 quyết định chính sách. Bản phát hành hiện tại là Web. Di động native hoãn (CR-SCOPE-001). Phạm vi thanh toán MOCK/FREE (CR-SCOPE-002) **đang đề xuất, chưa duyệt**. Chi tiết và phần loại trừ: [17-Product-Scope](17-Product-Scope.md).

## 6. Stakeholder
Người mua, nhà tổ chức, nhân viên cổng, quản trị nền tảng, nhóm phát triển và QA, giảng viên, nhà cung cấp thanh toán và email. Phân tích quyền lực/quan tâm và RACI: [16-Stakeholders](16-Stakeholders.md).

## 7. Giả định, ràng buộc, phụ thuộc
| Loại | Nội dung | Nếu sai |
| --- | --- | --- |
| Giả định | Cổng chấp nhận chỉ một thiết bị offline cho mỗi event | Cần thiết kế lại BO-04 |
| Giả định | Sự kiện quy mô nhỏ, không gán ghế | Sơ đồ ghế nằm ngoài phạm vi |
| Ràng buộc | Học kỳ; dữ liệu giả lập; không thu tiền thật | — |
| Phụ thuộc | SMTP, VNPay sandbox, Docker | Mục liên quan ghi BLOCKED, không ghi PASS |

## 8. Lợi ích và chi phí
Đánh giá định tính; dự án không có dữ liệu doanh thu hay chi phí vận hành nên không tính ROI.

| Lợi ích kỳ vọng | Chi phí và đánh đổi |
| --- | --- |
| Không bán vượt, không mất quyền lợi khi thanh toán lỗi | Đối soát và quản lý trạng thái phức tạp |
| Cổng hoạt động khi mất mạng | Chỉ một thiết bị offline; kết quả chỉ tạm thời |
| Truy vết thao tác | Thêm dịch vụ kiểm toán, lưu trữ và quy trình retention |

## 9. Mốc thực tế của dự án
| Thời điểm | Mốc |
| --- | --- |
| 08/10/2026 | Khởi tạo mã nguồn |
| 30/11/2026 | Mốc mã được phân tích cho BA v2.0 (cbb099e) |
| 09/12/2026 | BA v2.0 và v2.1 |
| 10/12/2026 | CR-SCOPE-001 chuyển sang Web-first |
| 18/12/2026 | BA 2.2.0: bổ sung yêu cầu kiểm toán, lịch sử quét, trạng thái thông báo |

Mốc nghiệm thu và nộp bài: **chưa được cung cấp**.

## 10. Rủi ro lớn nhất
Hai thiết bị cùng cho vào khi offline: một người có thể qua cổng hai lần dù server chỉ ghi một lượt. Vì vậy chỉ một thiết bị được chỉ định khi online; thiết bị thay thế chỉ có quyền offline sau khi quyền cũ được xác nhận đã kết thúc. Kết quả tại cổng khi mất mạng luôn là PROVISIONAL. Sổ rủi ro đầy đủ: [11-Change-Review](11-Change-Review.md).

## 11. Tiêu chí thành công
Mọi AC trong phạm vi Web và các UAT rủi ro cao đạt có bằng chứng, không còn lỗi nghiêm trọng về tiền, tồn vé hoặc phân quyền. Trạng thái hiện tại: [29-Implementation-Status](29-Implementation-Status.md).
