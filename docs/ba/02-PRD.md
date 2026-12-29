# BA-02 — Product Requirements Document

**BA Baseline v2.2.0 — DECIDED_FOR_COURSE_SCOPE** · 18/12/2026. Quyết định BA được ủy quyền, không phải xác nhận của khách hàng/giảng viên. Trạng thái triển khai theo dõi ở sổ BA-29.

## 1. Tầm nhìn
Một hệ thống giúp người mua sở hữu vé đúng quyền, nhà tổ chức kiểm soát được nguồn cung và doanh thu, nhân viên cổng xác thực được vé ngay cả khi mạng gián đoạn, và không che giấu trạng thái chưa chắc chắn.

## 2. Nguyên tắc sản phẩm
| Nguyên tắc | Thể hiện |
| --- | --- |
| Không nói điều chưa biết | Thanh toán chưa rõ hiển thị đang chờ; quét offline luôn là PROVISIONAL |
| Server quyết định | Giá, quota, quyền và kết quả quét do server chốt |
| Rủi ro trước, đẹp sau | Tồn kho, tiền, QR và phân quyền được làm trước phần trau chuốt |
| Lặp lại an toàn | Bấm lại, gửi lại hay đồng bộ lại không tạo thêm vé hay tiền |

## 3. Persona và việc cần làm
Persona là vai mẫu do BA dựng, không phải kết quả phỏng vấn.

| Persona | Việc cần làm | Khó khăn giả định | Giá trị sản phẩm |
| --- | --- | --- | --- |
| Người mua | Tìm sự kiện, giữ vé, trả tiền, nhận vé | Không biết tiền đã trừ mà vé đâu | Biết mình đã mua gì và cần làm gì tiếp |
| Nhà tổ chức | Mở bán, đặt quota và ưu đãi, vận hành cổng, xem báo cáo | Bán vượt, khó đối chiếu | Không vượt sức chứa, kiểm soát quyền |
| Nhân viên cổng | Quét và phân loại nhanh khi đông người | Mạng yếu, vé sao chép | Quyết định nhanh, phân biệt rõ tạm và chính thức |
| Quản trị | Quản lý quyền, xử lý thanh toán và sự cố | Không truy được ai làm gì | Có bằng chứng, không mất tiền hay quyền lợi |

## 4. Hành trình người mua
| Giai đoạn | Hành động | Hệ thống cam kết | Khi có lỗi | Yêu cầu |
| --- | --- | --- | --- | --- |
| Khám phá | Tìm, lọc, xem chi tiết | Chỉ hiện sự kiện được phép; giá và số còn rõ | Trạng thái trống, lỗi, thử lại | EVT-04, EVT-08 |
| Giữ chỗ | Chọn số lượng, người dùng vé, coupon | Chốt giá, giữ 10 phút, quota nguyên tử | Báo lý do; mời vào danh sách chờ | RES-01..05 |
| Thanh toán | Chọn phương thức theo cấu hình | Không tin giá hay tham số từ trình duyệt | Đối soát, không thu lần hai | PAY-01..10 |
| Nhận vé | Xem QR, nhận email | Chỉ cấp vé đủ điều kiện | Phục hồi phát hành, gửi lại | TKT-01, 03, 04, 08 |
| Tham dự | Xuất trình QR | Kết quả server là chính thức | Quét tạm khi mất mạng, phân xử khi đồng bộ | CHK-04..09 |
| Ngoại lệ | Chuyển nhượng, hoàn, hủy | Quyền và tiền không mâu thuẫn | Ghi nghĩa vụ, thông báo | TKT-05, EVT-10, PAY-07, PAY-10 |

## 5. Nhóm năng lực và ưu tiên
| Đợt ưu tiên | Năng lực | Lý do |
| --- | --- | --- |
| 1 | Tài khoản, sự kiện, giữ chỗ, thanh toán, cấp vé | Chuỗi tối thiểu để có vé đúng quyền |
| 2 | Soát vé online, offline có kiểm soát, chuyển nhượng, hủy và hoàn | Rủi ro gian lận và mất quyền lợi |
| 3 | Coupon, danh sách chờ, khách mời, thông báo, báo cáo | Hiệu quả vận hành |
| 4 | Kiểm toán tập trung, lịch sử quét, trạng thái thông báo | Truy vết và hỗ trợ |

Nhãn Must/Should của từng FR ở [07-Backlog](07-Backlog.md); Should vẫn trong phạm vi phát hành.

## 6. Đo thành công
Chỉ số và ngưỡng ở [BRD mục 4](01-BRD.md). Không đặt tỷ lệ chuyển đổi hay doanh thu vì chưa có số nền.

## 7. Không làm
Sơ đồ ghế, chợ bán lại, đăng nhập mạng xã hội, tiền thật. Danh sách đầy đủ ở [17](17-Product-Scope.md).

## 8. Kế hoạch khám phá và thử nghiệm (chưa thực hiện)
| Thử nghiệm | Câu hỏi cần trả lời |
| --- | --- |
| Nguyên mẫu thanh toán | Người dùng có phân biệt được đang giữ, đang chờ và đã trả nhưng chưa có vé không? |
| Lát cắt mỏng tranh vé cuối | Cơ sở dữ liệu thật có giữ đúng số lượng không? |
| Diễn tập mất mạng | Hai máy, một QR, nối lại trước và sau hạn: xung đột được xử lý ra sao? |
| UAT nhà tổ chức và quản trị | Hủy sự kiện, nghĩa vụ hoàn, CSV, hoàn tiền treo, gỡ quyền |

Ghi câu trả lời thực tế, không giả kết quả.

## 9. Câu hỏi còn mở
- TL có duyệt phạm vi chỉ MOCK/FREE (CR-SCOPE-002) không?
- Chỉ số cho "quản lý sự kiện hiệu quả" (BRD, BO-05) có được chấp nhận không?
- Mốc nghiệm thu và nộp bài là khi nào?
