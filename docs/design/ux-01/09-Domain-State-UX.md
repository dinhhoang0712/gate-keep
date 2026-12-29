# 09 - UX theo trạng thái nghiệp vụ

Ma trận đầy đủ 36 trạng thái (nhãn tiếng Việt, tông, icon, hành động chính, **những gì không được hiển thị**, hành vi làm mới, tham chiếu FR): [`ui-state-matrix.csv`](ui-state-matrix.csv). Trạng thái nguồn lấy từ enum backend (đã đọc): `TicketStatus` {RESERVED, ISSUED, CANCELLED, VOID, REFUNDED, TRANSFERRED}; `PaymentStatus` {PENDING, COMPLETED, FAILED, REFUND_REQUIRED, REFUNDED}; `WaitlistStatus` {WAITING, OFFERED, CONVERTED, EXPIRED, CANCELLED}; `DeviceStatus` {ACTIVE, REVOKED}; `EventStatus` {DRAFT, PUBLISHED, CANCELLED, COMPLETED}; `CheckinOutcome` {ACCEPTED, DUPLICATE, INVALID_SIGNATURE, WRONG_EVENT, EXPIRED_WINDOW, TICKET_VOIDED, DEVICE_NOT_FOUND, DEVICE_REVOKED, EVENT_CANCELLED, EVENT_NOT_ACTIVE (hai giá trị sau có trong working tree BATCH-07)}.

Lưu ý: **không có trạng thái vé "đã dùng"**. Việc vào cổng nằm trong bản ghi check-in (`entryNo`), nên UI không được hiển thị chip "Đã sử dụng" cho vé nếu API không cung cấp dữ liệu đó.

## 1. Nguyên tắc chung

1. **Máy chủ là nguồn sự thật**; trạng thái cục bộ chỉ là hiển thị chờ. Không cập nhật lạc quan cho tiền, vé, thiết bị, lượt vào.
2. **Fail closed**: giá trị không nhận ra không bao giờ hiện thành công. Đã có ở `buyerDetailKey` (mặc định `UNDER_REVIEW`); mở rộng cho outcome quét (mặc định "TỪ CHỐI" + mã thô).
3. **Mỗi trạng thái có đủ**: nhãn, màu, biểu tượng, một hành động chính, danh sách điều **cấm hiển thị**.
4. **Trạng thái chính duy nhất trên thẻ**: suy ra từ `status` + trường khả năng của máy chủ; ghi chú phụ để sau (xử lý `UX-F23`).
5. **MOCK không phải doanh thu thật**: banner bền ở Checkout/Result; báo cáo và thẻ doanh thu có nhãn "mô phỏng"; xuất CSV giữ nhãn nguồn nếu API cung cấp.

## 2. Giữ chỗ -> thanh toán -> vé (người mua)

```text
RESERVED (đang giữ) --Thanh toán--> PENDING --> COMPLETED --(bất đồng bộ)--> ISSUED
   |                                   |            |
   | hết hạn / hủy                     v            +--> (reservation đã hủy) REFUND_REQUIRED --> REFUNDED
   v                                 FAILED -> vé CANCELLED
CANCELLED
```

| Trạng thái | Người mua thấy | Hành động | Cấm |
|---|---|---|---|
| Giữ chỗ còn hiệu lực | Đồng hồ (giờ máy chủ), tóm tắt, nút Thanh toán và Hủy giữ chỗ | Thanh toán; Hủy (xác nhận) | QR, "đã mua" |
| Hết hạn | "Đã hết hạn giữ chỗ" | Chọn vé lại | Nút thanh toán mới; chỉ hiện sau khi máy chủ xác nhận không có payment PENDING/COMPLETED |
| Đã hủy | "Đã hủy giữ chỗ" | Về sự kiện | Nút thanh toán |
| PENDING | "Đang chờ thanh toán" + hướng dẫn hoàn tất tại cổng | Làm mới | "Thất bại"; thanh toán lần hai |
| UNDER_REVIEW | "Giao dịch đang được xác minh. Chỗ vẫn được giữ trong hạn" | Làm mới | Thành công/thất bại |
| COMPLETED chờ phát hành | "Đã nhận thanh toán, đang phát hành vé" (+ email sẽ gửi) | Làm mới tự động tối đa 10 lần x 1,5 s rồi thủ công | QR giả; ngôn ngữ lỗi |
| FAILED | "Thanh toán không thành công" | Thử lại nếu còn giữ chỗ | Khẳng định "đã trừ tiền" |
| Cần hoàn tiền (REFUND_REQUIRED) | "Khoản thanh toán cần hoàn tiền. Vé chưa được phát hành" | Liên hệ hỗ trợ | Cho phép mua lại bằng đơn này |
| REFUNDED | "Đã hoàn tiền" | Xem vé | QR hiệu lực |
| Đơn 0 đồng (FREE) | Hoàn tất ngay, nhãn "miễn phí" | Xem vé | Cổng thanh toán |

Sau 30 giây ở trạng thái chưa kết luận hiện "Làm mới trạng thái"; sau 5 phút hiện "Nếu vẫn chưa có kết quả, liên hệ hỗ trợ kèm mã giao dịch" (BA SCR-09). Trang kết quả **không** tin tham số truy vấn của trình duyệt (chỉ gọi đồng bộ qua máy chủ).

## 3. Vé

| Trạng thái | Nhãn | QR | Hành động | Ghi chú |
|---|---|---|---|---|
| ISSUED + `qrPayload` | Vé hợp lệ | Có | Xem QR, chuyển nhượng, gửi lại | Lý do không chuyển được lấy từ trường khả năng máy chủ |
| ISSUED không `qrPayload` | Vé đang được chuẩn bị | Không | Làm mới | Không hiện khung QR trống |
| TRANSFERRED | Đã chuyển nhượng | Không | - | Vé mới của người nhận có id/QR khác |
| CANCELLED | Đã hủy | Không | - | |
| VOID | Vé đã bị vô hiệu hóa | Không | Liên hệ nhà tổ chức | Email báo đã gửi |
| REFUNDED | Đã hoàn tiền | Không | - | "Nếu áp dụng" (BA: không phải mọi vé đều có hoàn tiền) |

**Thông điệp phụ:** vé của đơn MOCK/FREE bị void sẽ nói "không có khoản hoàn tiền" như một dòng phụ, không đặt cạnh chip "Vé hợp lệ" (khắc phục `UX-F23`).

## 4. Hàng đợi (waitlist)

| Trạng thái | Nhãn | Hành động |
|---|---|---|
| WAITING | Đang trong hàng đợi | Rời hàng đợi (xác nhận) |
| OFFERED | Bạn có suất giữ chỗ, hết hạn lúc ... (đếm theo giờ máy chủ) | Thanh toán ngay (-> `/checkout/{reservationId}`), Từ chối (xác nhận; nhả vé cho người kế) |
| CONVERTED | Đã mua từ hàng đợi | Xem vé |
| EXPIRED | Đã lỡ suất | Vào lại hàng đợi nếu còn |
| CANCELLED | Đã rời | - |

## 5. Thiết bị

| Trạng thái | Nhãn | Hành động | Cấm |
|---|---|---|---|
| ACTIVE | Đang hoạt động | Thu hồi (xác nhận nêu tên thiết bị và hậu quả: mọi lượt gửi từ khóa này bị `DEVICE_REVOKED`, kể cả hàng đợi tồn) | - |
| REVOKED | Đã thu hồi | - | Bất kỳ hành động "khôi phục" (không có API) |
| Khóa một lần | "Sao chép khóa ngay - sẽ không hiển thị lại" | Sao chép / Đã lưu | Lưu khóa vào URL, log, analytics, lịch sử, Toast; giữ lại sau khi đóng |

## 6. Soát vé

| Kết quả | Hiển thị | Màu | Hành động nhân viên |
|---|---|---|---|
| ACCEPTED (đã xác nhận từ máy chủ) | CHO VÀO · lượt n/N | Xanh | Quét tiếp |
| DUPLICATE | VÉ ĐÃ DÙNG | Cam | Từ chối |
| INVALID_SIGNATURE | TỪ CHỐI · QR không hợp lệ | Đỏ | Từ chối; nghi ngờ giả mạo |
| WRONG_EVENT | TỪ CHỐI · sai sự kiện | Đỏ | Chuyển sang cổng đúng |
| EXPIRED_WINDOW | TỪ CHỐI · ngoài khung giờ | Đỏ | Từ chối |
| TICKET_VOIDED | TỪ CHỐI · vé đã vô hiệu | Đỏ | Từ chối |
| EVENT_CANCELLED / EVENT_NOT_ACTIVE | TỪ CHỐI · sự kiện đã hủy / chưa hoạt động | Đỏ | Báo quản lý |
| DEVICE_NOT_FOUND / DEVICE_REVOKED / 401 | THIẾT BỊ KHÔNG ĐƯỢC PHÉP | Đỏ, chặn quét | Báo quản trị |
| Lỗi mạng, hết thời gian, không phản hồi | **CHƯA XÁC NHẬN - KHÔNG CHO VÀO** + "Thử lại" | Cam | Thử lại với cùng `idempotencyKey` |
| Giá trị lạ | TỪ CHỐI + mã thô nhỏ | Đỏ | Báo quản trị |
| (Tương lai) offline tạm thời | Tạm thời - chờ đồng bộ | Cam | Chỉ khi có cờ chỉ định BATCH-08; không như xác nhận cuối |

Bất biến UX: **không bao giờ** hiện màu xanh/"CHO VÀO" trước khi có phản hồi xác nhận của máy chủ (BATCH-07 F7-07); trạng thái chưa xác nhận không tự biến mất.

## 7. Sự kiện và tài chính

- **Sự kiện đã hủy:** nhãn đỏ ở chi tiết; không nút đặt chỗ; không hứa hoàn tiền tự động (BA: hủy chỉ dừng bán, vé/thanh toán xử lý riêng); người giữ vé thấy "Sự kiện đã hủy" trên vé (không phát minh luồng hoàn tiền).
- **Chưa mở bán / đã đóng bán:** theo `salesStartAt/salesEndAt` của máy chủ, ẩn nút đặt chỗ.
- **Hồ sơ nghĩa vụ tài chính (Admin):** dòng thời gian sự kiện (IPN, đổi trạng thái payment, xác nhận của nhà cung cấp); số tiền do máy chủ; ba disposition hiện có: `RECORD_ACTION`, `RECHECK_PROVIDER`, `NON_FINANCIAL_CLOSE` (chỉ cho giao dịch mô phỏng, gắn nhãn "không phải hoàn tiền").
- **Báo cáo:** mọi số tiền nguồn MOCK/sandbox có nhãn "mô phỏng"; không cộng vào "doanh thu thực" nếu API không phân tách (ghi nhận để Technical Lead rà soát, xem `10`).

## 8. Trạng thái chung

Bốn trạng thái bắt buộc cho **mỗi** màn dữ liệu: đang tải (skeleton), rỗng (kèm bước tiếp), lỗi (thử lại, không lộ nội bộ), không có quyền/không tìm thấy (404 giữ nguyên là 404). Chúng được kiểm tra theo bảng `UX-AC-STATE-02`.
