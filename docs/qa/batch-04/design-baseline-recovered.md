# BATCH-04 — Recovered design-baseline test-case catalog (provenance copy)

Source: the Implementation Agent's BATCH-04 detailed-design report (sections 20–21, "Danh mục test case chi tiết" and
"Số lượng test case chính xác"), recovered verbatim from the session transcript. It lists **235** designed cases with ids.
The design report later quoted **251** (235 + 16 added after the TL's BATCH-03 update); those 16 were described only by
group (TC-EVT-07-03 split ×6, TC-MON-06 ×3 more, lock-order A→G ×4, REFUND_REQUIRED/leave/cancel ×3) and their ids were
**not preserved anywhere** — see `qa-baseline-reconciliation.md`. Nothing below was edited; all rows were `NOT_RUN` at design time.
This file is the machine-parsed input of `tools/build_batch04_qa.py`.

## 20. Danh mục test case chi tiết

**Quy ước chung (áp cho mọi TC):**
- **Trạng thái thực thi:** `NOT_RUN`.
- **Mức:** U = unit, C = controller (MockMvc), I = PostgreSQL IT (Testcontainers), K = đồng thời (PostgreSQL thật, rào chắn `CountDownLatch`/`CyclicBarrier`, chờ có giới hạn, mỗi tác vụ một transaction độc lập, xác nhận bằng **trạng thái đã commit** đọc từ kết nối riêng), W = Playwright mock, L = Playwright live.
- **Fixture:** `FX-A` event PUBLISHED mở bán, loại vé quota 5, bundle 1, giá 100 000 VND×100; `FX-B` như A nhưng bundle 2; `FX-C` quota 1; `FX-D` hết vé; `FX-E` giá 0; `FX-F` hai loại vé cùng chủ. Người dùng: `U1`/`U2` ACTIVE đã xác minh; `U3` ACTIVE chưa xác minh; `U4` LOCKED với JWT còn hạn; `ADM` quản trị viên; `ORG` tổ chức. Đồng hồ: `Clock` cố định.
- **Dọn dẹp:** mỗi TC chạy trên DB Testcontainers riêng hoặc event do test tự tạo rồi hủy hold; **không** dùng loại vé của dataset chuẩn.
- **Mục tiêu tự động hóa:** `ReserveTicket*IT`, `ReservationConcurrencyIT`, `CancelReservationIT`, `ReservationQuoteIT`, `PriceCalculatorTest`, `ExpireReservationsJobIT`, `ReservationRoutePolicyTest`, `reservation-*.spec.mjs`.
- **Cấm tác dụng phụ (mặc định):** không tạo vé, không đổi counter, không đổi `coupon.redeemed_count`, không phát outbox khi từ chối.

### 20.1 FR-RES-01 (41 TC)

| ID | AC / F | Lvl | Kịch bản → kỳ vọng |
|---|---|---|---|
| R01-01 | 01-01 | I | `FX-B` quota5 bundle2, `U1` qty2 → 201; 4 vé `RESERVED`; `reserved=4`, còn 1; `expiresAt = now+10 phút`; 4 outbox `ticket-reserved` |
| R01-02 | 01-01 | C | Lược đồ phản hồi: `reservationId`, `tickets[4]`, `totalCents`, `discountCents`; không `qrPayload` |
| R01-03 | 01-01 | I | Đổi giá loại vé sau khi đặt → giá vé đã chốt không đổi |
| R01-04 | 01-02 | I | `U3` + event ngoài cửa sổ bán → 403; không mutation |
| R01-05 | 01-02 | I | `U3` + `FX-D` → 403 |
| R01-06 | 01-03 | I | Còn 3, yêu cầu 4 → 409; counter nguyên |
| R01-07 | 01-03 | I | Còn 3, qty2 bundle2 (4 vé) → 409 (đếm vật lý) |
| R01-08 | 01-03 | I | Còn 4, yêu cầu 4 → 201, còn 0 |
| R01-09 | 01-04 | C | Không token → 401; service không bị gọi |
| R01-10 | 01-04 | C | JWT hết hạn/sai chữ ký + body sai → 401 |
| R01-11 | 01-05 | I | `U4` JWT cũ, event đóng + chưa xác minh → 403 (trước email/event); không mutation |
| R01-12 | 01-05 | C | Identity ngừng → 503; không mutation |
| R01-13 | 01-06 | I | Loại vé không tồn tại → 404 |
| R01-14 | 01-06 | I | Event DRAFT → 409 (D-09); không mutation |
| R01-15 | 01-06 | C | UUID path sai → 400 |
| R01-16 | 01-07 | I | Chủ có 10 vé `RESERVED` → 429; không mutation |
| R01-17 | 01-07 | I | Cap đạt + quota thiếu → 429 (cap trước quota) |
| R01-18 | 01-07 | I | Cap đạt + ngoài cửa sổ bán → 409 (cửa sổ trước cap) |
| R01-19 | 01-07 | I | Cap đạt + loại vé không tồn tại → 404 |
| R01-20 | 01-08 | I | Quota 0 → 409, thông báo còn lại |
| R01-21 | 01-08 | I | Quota thiếu + entry waitlist → 409; entry waitlist nguyên |
| R01-22 | 01-09 | I | Entry WAITING vừa → reserve công khai 409; entry vẫn WAITING; counter nguyên |
| R01-23 | 01-09 | I | Entry không vừa → reserve công khai 201 |
| R01-24 | 01-09 | C | Trường `fromWaitlist` trong body bị bỏ qua |
| R01-25 | 01-10 | I | Mã không tồn tại → 400; redemption nguyên |
| R01-26 | 01-10 | I | Mã hết lượt → 400 |
| R01-27 | 01-10 | I | Mã sai loại vé → 400 |
| R01-28 | 01-10 | I | Mã vô hiệu/hết hạn → 400 |
| R01-29 | 01-10 | I | Mã sai + quota thiếu → 409 (quota trước coupon) |
| R01-30 | 01-11 | I | Body `ownerEmail` khác → 201; chủ = JWT |
| R01-31 | 01-11 | C | Body `priceCents`/`totalCents` bị bỏ qua; giá do server |
| R01-32 | 01-11 | I | `holderEmail` ≠ chủ → 201; sở hữu theo JWT |
| R01-33 | 01-12 | I | Trước `salesStartAt` → 409 |
| R01-34 | 01-12 | I | `now == salesEndAt` → 409 (loại trừ) |
| R01-35 | 01-12 | I | `now == salesStartAt` → 201 |
| R01-36 | 01-12 | I | Event đã kết thúc → 409 |
| R01-37 | 01-12 | I | Event CANCELLED → 409 |
| R01-38 | VAL | C | `quantity` 0, 11, −1, 1.5, "a" → 400 |
| R01-39 | VAL | C | `holderName` trống / `holderEmail` sai → 400 |
| R01-40 | VAL | C | `couponCode` 41 ký tự → 400 |
| R01-41 | VAL | C | Body sai + không auth → 401; body sai + chưa xác minh → 400 |

### 20.2 FR-RES-02 (11 TC)

| ID | AC / F | Lvl | Kịch bản → kỳ vọng |
|---|---|---|---|
| R02-01 | 02-01 | K | `FX-C`, hai người mua, rào chắn → đúng một 201, một 409; còn 0 |
| R02-02 | 02-01 / F04-03 | K | 20 vòng reserve+cancel xen kẽ cùng loại; counter đã commit = số vé `RESERVED`; không mất cập nhật |
| R02-03 | 02-02 | I | Quota 0 → 409; không vé |
| R02-04 | 02-02 | I | `issued+reserved = quota` → 409 |
| R02-05 | 02-03 | K | 60 tác vụ tranh 10 vé (chủ khác nhau) → đúng 10×201, 50×409; không 5xx; `reserved=10` |
| R02-06 | 02-03 | K | 60 tác vụ, bundle2, quota10 → 5 thành công; counter ≤ quota |
| R02-07 | 02-03 | K | 60 tác vụ đặt rồi hủy ngay → `reserved=0`; không 5xx |
| R02-08 | 02-03 | I | Chèn lỗi ở vé thứ 3 → rollback; counter, vé, outbox nguyên |
| R02-09 | 02-03 | I | Outbox lỗi → rollback toàn bộ |
| R02-10 | 02-03 | I | SQL trực tiếp vi phạm CHECK (reserved > quota, reserved < 0, issued < 0) bị từ chối |
| R02-11 | 02-03 / F04-24 | U | Số đếm gần `Integer.MAX` không làm kiểm tra quota qua nhầm |

### 20.3 FR-RES-03 (22 TC)

| ID | AC / F | Lvl | Kịch bản → kỳ vọng |
|---|---|---|---|
| R03-01 | 03-01 | I | `Clock = expiresAt` → `CANCELLED`; `reserved −1` |
| R03-02 | 03-01 | I | `expiresAt − 1µs` → không bị hủy |
| R03-03 | 03-01 | I | `expiresAt + 1µs` → hủy |
| R03-04 | 03-01 | I | Hold có coupon → hoàn đúng một lần |
| R03-05 | 03-01 | I | Sau giải phóng, promotion xét entry vừa |
| R03-06 | 03-02 | I | Payment `PENDING` → giữ hold |
| R03-07 | 03-02 | I | Payment `COMPLETED` chờ phát hành → giữ |
| R03-08 | 03-02 | I | Payment `FAILED` → giải phóng |
| R03-09 | 03-02 / F04-26 | I | `REFUND_REQUIRED` + vé `RESERVED` → được bảo vệ |
| R03-10 | 03-02 | I | `PENDING` quá `payExpiresAt` vẫn được bảo vệ cho đến kết luận có xác minh |
| R03-11 | 03-03 | I | Job chạy hai lần → giải phóng một lần; không số âm |
| R03-12 | 03-03 | K | Hai worker cùng hold → một lần |
| R03-13 | 03-03 | K | Hết hạn đua với Confirm → kết quả nhất quán (hoặc phát hành, hoặc hủy) |
| R03-14 | 03-04 | I | Truy vấn provider timeout → payment `PENDING`, hold giữ |
| R03-15 | 03-04 | I | Kết quả `FAILED` đã xác minh → giải phóng |
| R03-16 | 03-04 | I | "Không có bản ghi" sau hạn → ghi lại hành vi hiện tại (`FAILED` rồi giải phóng); đánh dấu phụ thuộc BATCH-05 |
| R03-17 | F04-08 | I | Hold gây lỗi không chặn các hold khác |
| R03-18 | F04-08 | I | Lô giới hạn; phần còn lại xử lý ở lượt sau |
| R03-19 | F04-08 | I | 100 hold được bảo vệ đã hết hạn không làm đói 5 hold đủ điều kiện |
| R03-20 | 03-02 | K | Hết hạn đua với tạo payment → nhất quán; không mất tiền/quota |
| R03-21 | F04-07 | I | Tạo payment tại `now == expiresAt` → 409 |
| R03-22 | F04-08 | I | Truy vấn chọn dùng index một phần (EXPLAIN) |

### 20.4 FR-RES-04 (18 TC)

| ID | AC / F | Lvl | Kịch bản → kỳ vọng |
|---|---|---|---|
| R04-01 | 04-01 | I | Chủ có 9, đặt 1 → 201, tổng 10 |
| R04-02 | 04-01 | I | Chủ có 8, bundle2 qty1 → 201 |
| R04-03 | 04-02 | I | Chủ có 10 → 429 |
| R04-04 | 04-02 | I | Chủ có 9, bundle2 → 429; không mutation |
| R04-05 | 04-02 | I | Hold payment `PENDING` được tính vào cap |
| R04-06 | 04-02 | I | Offer waitlist `OFFERED` được tính |
| R04-07 | 04-02 | I | 12 vé `ISSUED` không tính → 201 (không có giới hạn tích lũy) |
| R04-08 | 04-02 | I | Cap tính xuyên event và loại vé |
| R04-09 | 04-02 | I | Hold đã hủy/hết hạn mở lại cap |
| R04-10 | 04-02 | C | Request thứ 11 trong 60 s cùng IP → 429; IP khác vẫn được |
| R04-11 | 04-03 | K | Chủ có 9, hai request đồng thời khác loại → đúng một 201 |
| R04-12 | 04-03 | K | Như trên cùng loại vé |
| R04-13 | 04-03 | K | Chủ có 8, 5 request song song (nhiều tab) → đúng 2 thành công |
| R04-14 | 04-03 | K | Promote đua reserve trực tiếp cùng chủ → tổng ≤ 10 |
| R04-15 | 04-03 | K | Rollback nhả A; request kế tiếp chạy trong thời hạn chờ |
| R04-16 | 04-03 | U | Chuẩn hóa chủ (hoa/thường, khoảng trắng) cho cùng khóa; chủ khác → khóa khác |
| R04-17 | 04-03 | K | Va chạm khóa giả lập → tuần tự hóa, không deadlock, cả hai đúng |
| R04-18 | 04-03 | K | A của chủ này không chặn chủ khác (giới hạn thời gian) |

### 20.5 FR-RES-05 (25 TC)

| ID | AC / F | Lvl | Kịch bản → kỳ vọng |
|---|---|---|---|
| R05-01 | 05-01 | I | Chủ hủy hold chưa trả tiền → 204; vé `CANCELLED`; `reserved −n` |
| R05-02 | 05-01 | I | Coupon hoàn đúng một lần |
| R05-03 | 05-01 | C | 204 không body |
| R05-04 | 05-02 | I | Payment `PENDING` → 409; không giải phóng |
| R05-05 | 05-02 | I | Payment `COMPLETED` → 409 |
| R05-06 | 05-02 | I | Đã phát hành (`ISSUED`) → 409 |
| R05-07 | 05-02 | I | Người khác → 404, body giống id không tồn tại |
| R05-08 | 05-02 | I | Id không tồn tại → 404 |
| R05-09 | 05-02 | I | ADMIN không phải chủ → 404 |
| R05-10 | 05-02 | I | Payment `FAILED` → 204 giải phóng |
| R05-11 | 05-02 | I | Payment `REFUND_REQUIRED` → 409 |
| R05-12 | 05-02 | I | Đã `CANCELLED` → 204; counter nguyên |
| R05-13 | 05-03 | K | Hủy đua tạo payment (rào chắn): nếu payment thắng hold giữ; nếu hủy thắng không có payment |
| R05-14 | 05-03 | K | Như trên lặp 200 vòng, không flaky, không 5xx |
| R05-15 | 05-03 | K | Hủy đua job hết hạn → một lần giải phóng |
| R05-16 | 05-03 | K | Hủy đua Confirm → nhất quán |
| R05-17 | 05-03 | K | Hai yêu cầu hủy đồng thời → cả hai 204, giải phóng một lần |
| R05-18 | 05-04 | I | `U3` ACTIVE chưa xác minh hủy hold → 204 |
| R05-19 | 05-04 | I | `U3` vẫn bị 403 khi đặt mới |
| R05-20 | 05-04 | C | Identity ngừng → 503; không mutation |
| R05-21 | 05-01 | C | Không token → 401 |
| R05-22 | 05-01 | I | Hủy lặp 3 lần tuần tự → counter và coupon một lần |
| R05-23 | 05-01 | I | Hủy sau khi hệ thống đã hủy (hết hạn) → 204 no-op (D-10) |
| R05-24 | 05-01 | I | Hủy hold là offer waitlist → giải phóng; entry được `settleOffers` đóng |
| R05-25 | 05-01 | I | Lỗi chèn sau khi cập nhật vé → rollback toàn bộ |

### 20.6 API chi tiết reservation (11 TC)

| ID | Lvl | Kịch bản → kỳ vọng |
|---|---|---|
| DET-01 | C | 200 đúng lược đồ mục 9 |
| DET-02 | I | Ma trận trạng thái tham số hóa (7 trạng thái) |
| DET-03 | I | `totalCents` = tổng giá mọi vé kể cả đã hủy |
| DET-04 | C | `serverTime` hợp lệ; `Cache-Control: no-store` |
| DET-05 | K | `canCancel=true` nhưng payment tạo ngay sau → cancel 409 |
| DET-06 | I | `expiresAt` vẫn có sau khi hủy/phát hành |
| DET-07 | I | Vé chuyển nhượng/void/refund lẫn trong reservation → trạng thái suy ra đúng |
| DET-08 | C | Không có `discountCents`/`grossCents`; có `couponApplied` |
| DET-09 | C | UUID sai → 400 |
| DET-10 | K | Chi tiết đọc nhất quán một snapshot khi đang hủy đồng thời |
| DET-11 | I | Id không tồn tại → 404 cùng body với của người khác |

### 20.7 FR-TYP-02, quote (20 TC)

| ID | AC | Lvl | Kịch bản → kỳ vọng |
|---|---|---|---|
| QTE-01 | 02-01 | I | Bundle 2, giá 10001, qty 2 → 200: `ticketCount 4`, `grossCents 20002`, `discountCents 0`, `totalCents 20002`, `unitPriceCents 10001` |
| QTE-02 | 02-01 | I | Counter loại vé và coupon không đổi |
| QTE-03 | 02-01 | I | Coupon PERCENT và FIXED cho số đúng theo D-03 |
| QTE-04 | 02-01 | U | Quote = reserve (tổng, giảm giá, tổng phân bổ) trên 1000 đầu vào ngẫu nhiên |
| QTE-05 | 02-01 | I | Không vé/outbox được ghi; phản hồi không có QR |
| QTE-06 | 02-02 | C | `quantity=0` → 400 |
| QTE-07 | 02-02 | C | `quantity=11` → 400 |
| QTE-08 | 02-02 | C | Thiếu hoặc không phải số nguyên → 400 |
| QTE-09 | 02-02 | I | Coupon hết hạn → 400 |
| QTE-10 | 02-02 | I | Coupon không tồn tại → 400 |
| QTE-11 | 02-02 | I | Coupon sai loại vé → 400 |
| QTE-12 | 02-03 | I | Giá đổi giữa quote và reserve → reserve dùng giá mới |
| QTE-13 | 02-03 | I | Coupon đổi → dùng chính sách mới |
| QTE-14 | 02-03 | I | Coupon bị vô hiệu → reserve 400 |
| QTE-15 | 02-03 | I | Phản hồi reserve có `totalCents` khác quote được coi là nguồn chuẩn |
| QTE-16 | F04-11 | I | Event DRAFT, ẩn danh → 404 |
| QTE-17 | F04-11 | I | Event CANCELLED → 404 |
| QTE-18 | F04-11 | I | Event PUBLISHED đã kết thúc → 404 |
| QTE-19 | F04-11 | C | Event PUBLISHED; ẩn danh; Identity ngừng → 200 |
| QTE-20 | F04-11 | I | Loại vé không tồn tại → 404 |

### 20.8 Định giá (16 TC)

| ID | Lvl | Kịch bản → kỳ vọng |
|---|---|---|
| PRC-01 | U | 10001, bundle 2, qty 2 → `[5001,5001,5000,5000]`, tổng 20002 |
| PRC-02 | U | 10001, bundle 3, qty 1 → `[3334,3334,3333]` (AC-CPN-03-06) |
| PRC-03 | U | 1000, bundle 3, qty 2 → `[334,334,333,333,333,333]` |
| PRC-04 | U | Bundle 1, không dư |
| PRC-05 | U | Giá 0 → mọi vé 0 |
| PRC-06 | U | Coupon % làm tròn xuống mỗi unit, rồi phân bổ toàn reservation |
| PRC-07 | U | FIXED lớn hơn giá → net 0 |
| PRC-08 | U | Coupon 100% → luồng miễn phí |
| PRC-09 | U | Giá gần `Long.MAX/100`, % không tràn trung gian |
| PRC-10 | U | `unit × units` tràn → 400 (đầu vào) |
| PRC-11 | U | Giá lưu âm → lỗi toàn vẹn 500, khác 400 |
| PRC-12 | U | Thuộc tính: 10 000 đầu vào ngẫu nhiên, tổng đúng, hiệu giữa các vé ≤ 1 |
| PRC-13 | U | Thứ tự ordinal ổn định và xác định |
| PRC-14 | I | Dữ liệu vé lịch sử không đổi (không có UPDATE) |
| PRC-15 | U | Test đặc trưng cũ `aBundleSplits…` được sửa; chạy trên mã cũ thì **fail** |
| PRC-16 | U | `gross > 2^53−1` → 400 |

### 20.9 Tích hợp payment/coupon/waitlist/event (18 TC)

| ID | Lvl | Kịch bản → kỳ vọng |
|---|---|---|
| INT-01 | K | Coupon `maxRedemptions=1`, hai người đặt cùng lúc → một thành công; `redeemed ≤ 1` |
| INT-02 | I | Coupon hoàn đúng một lần qua hủy, hết hạn, sự kiện lặp |
| INT-03 | K | `leave` đua `promote` → không deadlock, chờ có giới hạn, kết quả nhất quán |
| INT-04 | I | `leave` offer có payment `PENDING` → 409; entry giữ `OFFERED` (AC-WLT-02-03) |
| INT-05 | I | `leave` offer chưa trả → entry `CANCELLED`; giải phóng một lần |
| INT-06 | I | Entry vượt cap được bỏ qua và giữ `WAITING` (phụ thuộc BATCH-09) |
| INT-07 | K | Reserve công khai đua promote cùng quota → không bán quá |
| INT-08 | K | Hủy event đua reserve → nhất quán, không tạo hold sau cam kết hủy |
| INT-09 | K | Đổi ngày event đua reserve → ràng buộc PD-11 nhất quán |
| INT-10 | I | Quét sau hủy event giải phóng hold chưa bảo vệ |
| INT-11 | I | Event hủy + payment `COMPLETED` → hold giữ; Confirm không ném lỗi |
| INT-12 | I | Confirm trên event đã hủy: payment/vé/counter nguyên (tương thích BATCH-03) |
| INT-13 | I | `payment-completed` giao hai lần → phát hành một lần |
| INT-14 | I | `payment-failed` giao hai lần → giải phóng một lần |
| INT-15 | I | `payment-failed` mất vào DLT → hết TTL giải phóng hold (payment `FAILED`) |
| INT-16 | K | Hủy event đua tạo payment → nhất quán (phụ thuộc BATCH-03) |
| INT-17 | K | Guest đua reserve cho vé cuối → không bán quá |
| INT-18 | K | Stress 60 giây trộn mọi điểm vào; không deadlock; `log_lock_waits` được ghi |

### 20.10 Cơ sở dữ liệu (13 TC)

| ID | Lvl | Kịch bản → kỳ vọng |
|---|---|---|
| DB-01 | I | Migration chạy sạch trên DB hợp lệ |
| DB-02 | I | Preflight thất bại (ví dụ `issued < 0`) → lỗi rõ ràng; schema không đổi |
| DB-03 | I | CHECK `issued_count ≥ 0` hiệu lực |
| DB-04 | I | CHECK `tickets.status` từ chối giá trị lạ |
| DB-05 | I | CHECK `price_cents ≥ 0` hiệu lực |
| DB-06 | I | Index hết hạn tồn tại và được dùng |
| DB-07 | I | Index cap tồn tại và được dùng |
| DB-08 | I | CHECK bigint: không tràn khi `quota ≈ Integer.MAX` |
| DB-09 | M | Checksum V1..V13 không đổi |
| DB-10 | M | Không có `NOT VALID` trong migration |
| DB-11 | I | Dữ liệu tài chính (payment/vé) trước và sau migration giống hệt |
| DB-12 | M | Nâng cấp volume Docker hiện có theo quy trình đã duyệt (chưa chạy) |
| DB-13 | I | `issued_count` lịch sử (> số vé `ISSUED`) không bị migration sửa |

### 20.11 Ủy quyền (11 TC)

| ID | Lvl | Kịch bản → kỳ vọng |
|---|---|---|
| AUT-01 | C | Ẩn danh `GET` chi tiết → 401 |
| AUT-02 | C | JWT sai/hết hạn, chi tiết → 401 |
| AUT-03 | C | JWT sai/hết hạn, hủy → 401 |
| AUT-04 | I | `U4` JWT cũ, chi tiết → 403 |
| AUT-05 | I | `U4` JWT cũ, hủy → 403 |
| AUT-06 | I | `U3` chưa xác minh, chi tiết → 200 |
| AUT-07 | I | Người dùng khác, chi tiết → 404 |
| AUT-08 | I | ADMIN không phải chủ, chi tiết → 404 |
| AUT-09 | C | Identity ngừng, chi tiết → 503 |
| AUT-10 | C | Bảo vệ lệch chính sách: mọi route mới có mặt trong **cả ba** danh sách |
| AUT-11 | I | `U3` có payment hiện có: vẫn đọc và đồng bộ được; payment **mới** → 403 (hồi quy BATCH-02) |

### 20.12 Web (29 TC)

| ID | Lvl | Kịch bản → kỳ vọng |
|---|---|---|
| W-01 | W | Quote đang tải → nút đặt vô hiệu |
| W-02 | W | Quote 400/429 hiển thị lý do |
| W-03 | W | Giá đổi sau reserve → Checkout hiện tổng mới của máy chủ (AC-TYP-02-03) |
| W-04 | W | Coupon sai chặn mua; không tự bịa giảm giá |
| W-05 | W | Số vé vật lý hiển thị; vượt 10 → vô hiệu kèm giải thích |
| W-06 | W | Hết vé → chế độ waitlist; 409 → làm mới danh sách, báo |
| W-07 | W | 429 hiển thị giải thích cap |
| W-08 | W | 403 → dẫn đến xác minh email; không lặp |
| W-09 | W | 401 → đăng nhập, quay về đường dẫn cũ |
| W-10 | W | 503 → thông báo thử lại, không giả thành công |
| W-11 | W | Nhấp đôi chỉ gửi một request |
| W-12 | W | Checkout chỉ gọi `GET /api/reservations/{id}` (không quét `/api/my/tickets`) |
| W-13 | W | Tải lại và truy cập URL trực tiếp |
| W-14 | W | Đồng hồ dùng offset máy chủ |
| W-15 | W | Lệch giờ máy khách ±10 phút vẫn đếm đúng |
| W-16 | W | Về 0: không tự đổi trạng thái; nạp lại đúng một lần |
| W-17 | W | `PENDING` tại 0 hiển thị đang chờ, không phải thất bại |
| W-18 | W | Nút hủy theo `canCancel`; có hộp xác nhận |
| W-19 | W | Hủy thành công → điều hướng, thông báo |
| W-20 | W | Hủy 409 (đã bảo vệ) → nạp lại, giải thích |
| W-21 | W | Nhấp đôi nút hủy chỉ gửi một |
| W-22 | W | Hai tab: tab A hủy, tab B thanh toán → B nhận 409 và cập nhật |
| W-23 | W | Hai tab đặt cùng lúc → cap 429 |
| W-24 | W | Bố cục 375/768/1280 px |
| W-25 | W | Trợ năng: nhãn, `role="alert"`, tiêu điểm hộp thoại, đồng hồ không đọc từng giây |
| W-26 | W | Đồng bộ lại giờ khi tab trở lại, mỗi 60 s, sau 409 |
| L-01 | L | Trực tiếp: đặt → hủy |
| L-02 | L | Trực tiếp: đặt → thanh toán MOCK → phát hành |
| L-03 | L | Trực tiếp: đặt → hết hạn tự nhiên (cấu hình TTL 1 phút ở môi trường thử, không kéo dài) |

---

## 21. Số lượng test case chính xác

| Nhóm | Số TC |
|---|---|
| FR-RES-01 | 41 |
| FR-RES-02 | 11 |
| FR-RES-03 | 22 |
| FR-RES-04 | 18 |
| FR-RES-05 | 25 |
| Chi tiết reservation | 11 |
| FR-TYP-02 (quote) | 20 |
| Định giá | 16 |
| Tích hợp | 18 |
| Cơ sở dữ liệu | 13 |
| Ủy quyền | 11 |
| Web | 29 |
| **Tổng** | **235** |

Con số 235 là tổng các dòng đã liệt kê, không phải mục tiêu cho trước. 29 TC BA gốc được mở rộng thành các TC này; mọi AC có ít nhất một TC (mục 19). Cả 235 đều `NOT_RUN`.

**Khung kiểm thử đồng thời (K):** `CyclicBarrier` cho mọi tác vụ tham gia, mỗi tác vụ một transaction và kết nối riêng, chờ có giới hạn (không `sleep` cố định), không dùng `@Transactional` bao bài test, xác nhận từ kết nối riêng đọc trạng thái **đã commit**, bộ đếm `RESERVED` so với counter, và bật `log_lock_waits` cùng bắt `deadlock detected`. Mỗi TC đua lặp N vòng để phát hiện thiếu ổn định.
