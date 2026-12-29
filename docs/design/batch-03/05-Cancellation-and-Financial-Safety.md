# 05 — Hủy event và an toàn tài chính (F03-27)

## 1. Hợp đồng hủy
- `PATCH /api/event/{id}` với `status=CANCELLED` và `reason` (sau `trim`, 1..500 **code point**, đếm bằng `codePointCount`).
- Ghi `cancelled_at` (Clock), `cancel_reason`, `cancelled_by` (không đưa vào response).
- Hủy lại event đã CANCELLED: 200, **giữ nguyên metadata gốc**; quyền và validate `reason` vẫn chạy trước.
- DRAFT hết giờ: 409 (U-05). Hủy không cascade: không đổi `tickets`, `payment_requests`, hold hiện có; không đánh dấu REFUNDED.

## 2. Khả năng biểu diễn khoản đã thu nhưng chưa thực hiện (kết quả đọc mã)
| Cơ chế hiện có | Hành vi | Đánh giá |
|---|---|---|
| `PaymentStatus.REFUND_REQUIRED` | chỉ đặt khi `settle` thấy thanh toán thành công nhưng reservation không còn được giữ (`isStillHeld=false`), hoặc thu muộn sau FAILED | **Bền vững** (cột trạng thái trên `payment_requests`) |
| Vòng hoàn tiền (`PaymentRefund.reconcile`) | tự lấy payment VNPAY `REFUND_REQUIRED`, gửi hoàn tiền, `applyOutcome` gọi `refundReservation` | Có, chỉ cho provider **VNPAY** |
| Hoàn tiền thủ công | `refund(...)` chỉ cho payment `COMPLETED` VNPAY | Có |
| Provider MOCK | `processNewPaymentRequest` ghi `COMPLETED` đồng bộ; không có đường hoàn tiền | Chỉ dùng demo |
| `reconcileTicketState` | thử `Confirm` lại mỗi phút cho payment `COMPLETED` còn vé `RESERVED` | Giữ nghĩa vụ không mất nhưng **thử lại vô hạn** nếu `Confirm` bị từ chối vĩnh viễn |
| `protectsFromCancellation` | payment PENDING/COMPLETED ngăn hủy reservation | Vé kẹt `RESERVED`, quota bị giữ |

Kết luận: cơ chế sẵn có đủ để biểu diễn khoản thu cho **trường hợp trước khi payment thành COMPLETED** (qua `settle` → `REFUND_REQUIRED`). **Thiếu** một chuyển trạng thái bền cho payment **đã COMPLETED** rồi mới bị hủy event (RB-1).

## 3. Bảo vệ tối thiểu thuộc WP03-03 (không thêm trạng thái, không đổi payment)
| Tình huống | Hành vi |
|---|---|
| Hủy trước khi tạo reservation | Reserve bị từ chối (409) dưới L1 SHARE |
| Hủy trước khi tạo loại vé | Tạo bị từ chối (409) dưới L1 SHARE |
| Hủy trước khi phát vé mời | Phát bị từ chối dưới L1 SHARE |
| Tạo payment cho reservation của event đã hủy | `getPayableReservation` từ chối; không tạo `payment_requests`, không gọi provider |
| IPN/sync thành công, payment còn PENDING, event đã hủy | `isPayable=false` → `settle` đặt `REFUND_REQUIRED` (nhánh sẵn có), không phát `payment-completed`, ghi đủ `providerTxnNo`/`paidAt` |
| `Confirm` thấy event CANCELLED (payment đã COMPLETED) | Không phát hành vé, **không ném lỗi** (tránh retry Kafka), payment/vé/quota không đổi, ghi cảnh báo |
| Vé đã ISSUED, lịch sử tài chính | Giữ nguyên |
| Callback thành công của nhà cung cấp | Không mất (`saveIfPending`/`saveIfFailed` hiện có) |
| Giải phóng quota | Không đổi (đường Cancel/Refund giữ nguyên) |

## 4. Khe hở còn lại: RB-1 (cross-batch release blocker)
**Điều kiện:** payment đã `COMPLETED` (đã commit) → event bị hủy → `Confirm` chạy sau. `Confirm` từ chối phát hành; payment vẫn `COMPLETED`, vé vẫn `RESERVED`, job phục hồi thử lại mãi; chỉ hoàn tiền thủ công của quản trị viên (VNPAY) giải quyết được; MOCK không có đường nào.

**Lý do không đóng trong BATCH-03:** cần chuyển `COMPLETED → REFUND_REQUIRED` (hoặc cơ chế tương đương) — thay đổi máy trạng thái payment, thuộc BATCH-05; không được phát minh trạng thái.

**Phương án phối hợp tối thiểu (cần TL duyệt):** (a) BATCH-05 thêm chuyển trạng thái có điều kiện cho payment `COMPLETED` có vé chưa phát hành thuộc event đã hủy; (b) catalog cung cấp tín hiệu "event đã hủy + reservation chưa phát hành" qua port; (c) AC-EVT-10-03 hiện chuẩn ghi "khoản thu phải được track REFUND_REQUIRED/obligation, không tự hoàn", phù hợp với (a). Phương án thay thế **bị loại**: cho phép `Confirm` phát hành vé cho event đã hủy, vì check-in chưa kiểm tra trạng thái event (F03-28, grep một phần).

Cho đến khi RB-1 được giải quyết: BATCH-03 không tuyên bố FR-EVT-10 hay an toàn tài chính khi hủy là hoàn tất; TC-FIN-04 ghi nhận khe hở và chặn phát hành chéo batch.

## Ngữ nghĩa RB-1 đã triển khai (Checkpoint #2)
Điều kiện chuyển `COMPLETED → REFUND_REQUIRED` (một lần, UPDATE có điều kiện trong `ConfirmReservationApplicationService`, dưới khóa Event `SHARE` rồi khóa reservation):
1. Event ở trạng thái `CANCELLED`; và
2. payment của reservation đang `COMPLETED`, provider ≠ `FREE`, `amountCents > 0` (kể cả MOCK); và
3. reservation còn vé `RESERVED` và **không có vé nào `ISSUED`**.
Không thỏa → không đổi gì (đã phát hành thì giữ nguyên; `PENDING` vẫn bảo vệ hold; FREE bị giải phóng, không tạo hoàn tiền giả).
Giữ nguyên `paymentRequestId`, `id`, provider, `completedAt`, số tiền; chỉ đổi `status` và `failureReason = "event cancelled before fulfilment"`; không đặt `refundedAt` (không bao giờ tự đánh dấu REFUNDED). Gọi lại Confirm là idempotent.
Giải phóng tồn kho: sau khi payment không còn `PENDING/COMPLETED`, `protectsFromCancellation` = false nên đường hủy-reservation thông thường (job hết hạn) giải phóng đúng một lần (lần gọi thứ hai không giảm `reservedCount` thêm). Payment rời vòng recovery phát hành (`findPaidReservationsAwaitingIssuance` chỉ lấy `COMPLETED`), nên không lặp vô hạn.
`REFUND_REQUIRED` bền vững và truy vấn được (cột `status`). **Còn lại cho BATCH-05:** hoàn tiền tự động/đối soát MOCK và VNPay cho trạng thái này, báo cáo vận hành, trạng thái REFUNDED thực.
