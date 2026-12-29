# 04 — Đồ thị giao dịch và giao thức khóa (BATCH-03)

Baseline: `e9d5445` (BATCH-02). Phạm vi đọc: các service catalog/payment liệt kê ở mục 1. Đây là kết quả **đọc tĩnh**; chưa có kiểm chứng runtime trên PostgreSQL (xem TC-CONC-07, TC-CONC-12). Mã nguồn catalog và payment (ngoại trừ `CreatePaymentRequestApplicationService`, thêm cổng email đã xác minh) không đổi giữa `05222bc` và `e9d5445`.

Ký hiệu khóa: **L0** `waitlist_entries` · **L1** `events` · **L2** neo reservation (dòng `tickets` đầu tiên của reservation, `lockReservation`) · **L5** `payment_requests` · **L3** `ticket_types` · **L4** `coupons`.

## 1. Đường giao dịch thực tế

| Luồng | Ranh giới giao dịch | Thứ tự khóa | Gọi ngoài |
|---|---|---|---|
| `CreatePaymentRequest` | `@Transactional` cả service | L2 → (đọc quote, ownership) → insert payment/outbox | `buildPaymentUrl` chỉ ký URL, không gọi mạng |
| `OnlinePayment.handleIpn` / `settle` | giao dịch cả service | L2 → `UPDATE` có điều kiện trên payment (L5) → outbox | `verifyCallback` cục bộ |
| `OnlinePayment.sync` | `NOT_SUPPORTED`; hai `transactions.execute` rời nhau | đọc/ownership → **ngoài giao dịch** `provider.query` → `resolveByQuery`→`settle` (L2→L5) | `provider.query` nằm ngoài khóa |
| `OnlinePayment.reconcile` | `NOT_SUPPORTED`, `synchronized` | mỗi payment: `provider.query` ngoài giao dịch rồi giao dịch riêng `settle` | ngoài khóa |
| `PaymentRefund.claim` | giao dịch ngắn | L2 → L5 `FOR UPDATE` | không |
| `PaymentRefund` gọi provider | **ngoài** giao dịch | — | `provider.refund/lookupRefund` ngoài khóa |
| `PaymentRefund.applyOutcome` | giao dịch | L2 → L5 `FOR UPDATE` → `catalog.refundReservation` (L2 tái nhập → hủy lồng: L3 → L4) | không |
| `Confirm` (Kafka, job phục hồi) | `@Transactional` | L2 → đọc guard (không khóa) → L3 | không |
| `Cancel` (payment-failed, hết hạn, lồng trong refund) | `@Transactional` | L2 → guard → L3 → L4 | không |
| `RefundReservation` | `@Transactional` | L2 → (hủy lồng L3 → L4) → ticket đổi REFUNDED | không |
| `VoidTicket` | `@Transactional` | L2 (theo `reservationId`) → dòng ticket `FOR UPDATE`; **không** khóa L3 | không |
| `Transfer` | `@Transactional` | L2 → ticket `FOR UPDATE` → đọc event không khóa → insert vé mới | không |
| `TicketQuery` | `readOnly` | không khóa | không |
| `GetReservationPayment.lockReservation` | `@Transactional`, tham gia giao dịch ngoài | chỉ L2 | không |
| Reserve | `@Transactional` | đọc ticket type không khóa → L3 → đọc event không khóa → L4 | không |
| Guest | `@Transactional` | đọc event không khóa → L3 | không |
| Waitlist promotion | giao dịch mỗi entry | L0 (`SKIP LOCKED`) → reserve (L3 → L4) | không |
| Event mutator hiện tại | không khóa, không `@Version` | — | — |

`ExpireReservationsJob.expireStaleReservations` không có giao dịch bao ngoài: mỗi reservation chạy giao dịch `Cancel` riêng. `reconcileTicketState` gọi `Confirm`/`RefundReservation` mỗi reservation một giao dịch.

## 2. Kết luận về thứ tự (đính chính giả định cũ)

- **Payment không luôn nằm cuối.** `applyOutcome` lấy L5 trước rồi mới vào L3/L4 (qua `refundReservation`). `Confirm`/`Cancel` không khóa L5, chỉ đọc không khóa. Giả định "L5 ở cuối" trong bản thiết kế trước bị bác bỏ.
- Mọi đường tài chính đều lấy **L2 trước**, nên L5 và L3 luôn nằm dưới L2 theo từng reservation. Vì L2 loại trừ lẫn nhau cho cùng một reservation, vị trí tương đối L5/L3 không tạo chu trình trong mã hiện tại (không tìm thấy luồng giữ L3 rồi chờ L5, hay giữ L5 trước L2).
- **Thứ tự toàn cục tương thích: L0 → L1 → L2 → L5 → L3 → L4.**
- Trong mã hiện tại chưa luồng nào khóa `events`, nên chưa có chu trình liên quan đến L1. Chu trình chỉ xuất hiện khi thêm L1 sai chỗ (mục 4).
- `SKIP LOCKED` ở L0 chỉ tránh tranh chấp trên đúng dòng waitlist. Giao dịch promotion vẫn có thể chờ L1/L3/L4 phía sau; không được coi là bảo đảm tránh deadlock.
- Chưa phát hiện luồng nào lấy L3 rồi xin L0 (cần xác nhận lại bằng TC-CONC-07).
- Ranh giới nhà cung cấp: mọi gọi `provider.*` nằm **ngoài** giao dịch/khóa. Giao thức mới phải giữ điều này.
- Idempotency tài chính hiện có (conditional `saveIfPending`/`saveIfFailed`, `claim` với `refundRequestId`) **không đổi**.

## 3. Giao thức Event-first (ứng viên, TL đã duyệt có điều kiện U-06)

| Vai trò | Khóa trên `events` | Thao tác |
|---|---|---|
| Mutator vòng đời (sửa, publish, hủy) | `FOR NO KEY UPDATE` | chỉ giữ L1, kiểm tra điều kiện, ghi |
| Tạo cam kết mới: reserve, guest, tạo loại vé | `FOR SHARE` | đọc `eventId` không khóa (từ ticket type) → lấy L1 → L3 → **kiểm tra lại** `eventId` và trạng thái |
| Phát hành vé từ payment đã thu (`Confirm`) | `FOR SHARE`, **lấy trước L2** | đọc `eventId` của reservation không khóa → L1 → L2 → L3 |
| Giải phóng/đảo ngược (Cancel, Refund, Void, Transfer, `settle`) | **không lấy L1** | luôn chạy được, kể cả khi event đã hủy |

Quy tắc:
1. **Thứ bậc khóa phụ thuộc vào tài nguyên tham gia; Event không phải khóa đầu tiên một cách tuyệt đối.** Thứ bậc đã duyệt: L0 Waitlist Entry → A Account Advisory Lock (BATCH-04) → G Event Admission Gate (advisory chia sẻ/độc quyền của PostgreSQL) → L1 Event → L2 Reservation/Tickets → L5 Payment → L3 TicketType → L4 Coupon. Trong phạm vi các khóa hàng của giao dịch catalog/thanh toán, L1 được lấy trước L2/L3/L5 và không bao giờ lấy L1 sau khi đã giữ L2. Không tuyên bố tránh deadlock tổng quát.
2. Không nâng cấp khóa (SHARE → NKU).
3. Truy vấn khóa phải là lần truy cập `Event` đầu tiên trong giao dịch (tránh persistence context Hibernate trả bản cũ).
4. Không gọi mạng khi đang giữ khóa.
5. NKU được chọn vì lệnh insert có FK (`tickets`, `ticket_types`) lấy `KEY SHARE`, chỉ xung đột với `FOR UPDATE`; NKU không chặn FK insert.

## 4. Chu trình tiềm năng nếu vi phạm quy tắc 1

Một giao dịch T1 giữ L2(R) rồi xin L1 `SHARE`; mutator M đang xếp hàng xin L1 `NKU` sau T0 (T0 giữ `SHARE`); T0 là `Confirm` đang chờ L2(R). Nếu `SHARE` đến sau xếp hàng sau `NKU` đang chờ: T1 chờ M, M chờ T0, T0 chờ T1 — chu trình. **Giả định hàng đợi này chưa kiểm chứng trên PostgreSQL thật** → TC-CONC-12 (điều kiện của U-06). Biện pháp tối thiểu: tuân thủ quy tắc 1.

## 5. Thay đổi liên module tối thiểu (thiết kế, chưa thực hiện)

| Thay đổi | Module | Ghi chú |
|---|---|---|
| API khóa event (`lockForLifecycle`, `lockShared`) | catalog (`EventRepositoryPort/Adapter`) | thêm mới |
| Reserve/guest/tạo loại vé: đọc `eventId` → L1 SHARE → L3 | catalog | chỉ đổi thứ tự khóa; BATCH-04 phải đồng ý |
| `Confirm`: L1 SHARE trước L2; từ chối phát hành khi `CANCELLED` | catalog | không ném lỗi |
| `getPayableReservation`, `isPayable`: false khi event `CANCELLED` | catalog (`GetReservationPaymentApplicationService`) | payment dùng qua `ReservationPricingPort`; không đổi payment |

Không đổi: `OnlinePaymentApplicationService`, `PaymentRefundApplicationService`, repository payment, trạng thái `PaymentStatus`.

## 6. Cập nhật sau kiểm chứng PostgreSQL 16 (TC-CONC-12) — Checkpoint #2

**Quan sát thực tế (EventLifecyclePostgresIT):** trong lịch khóa đã thử — T0 giữ `FOR SHARE` trên event, mutator M xin `FOR NO KEY UPDATE` và đang chờ, sau đó T2 xin `FOR SHARE` — T2 **được cấp ngay** (gia nhập nhóm đang giữ khóa chung), không xếp hàng sau M. M chỉ hoàn tất khi mọi bên giữ `SHARE` kết thúc.

Hệ quả (chỉ trong phạm vi lịch khóa đã thử, không phải bằng chứng tổng quát):
- Giả định ở mục 4 ("`SHARE` đến sau xếp hàng sau `NKU` đang chờ") **không đúng** trên PG16 ở lịch này, nên chuỗi chờ T1→M→T0→T1 của mục 4 không hình thành qua cơ chế đó. Quy tắc "L1 trước L2" vẫn giữ làm biện pháp phòng thủ, không còn dựa vào giả định trên.
- **Không tuyên bố** hệ thống không bao giờ deadlock hay công bằng. Mặt trái đã biết: mutator có thể bị chờ lâu nếu các giao dịch `SHARE` mới liên tục nối nhau (writer starvation lý thuyết).
- [Đã được thay thế bởi §6a] Kiểm chứng giới hạn cũ: `cancellationCompletesWithinABoundedWindowUnderSustainedReservationLoad` (8 luồng đặt chỗ liên tục, hủy giữa chừng): hủy hoàn tất trong cửa sổ giới hạn, không có vé tạo sau `cancelled_at`, `reservedCount` bằng số vé RESERVED, mọi luồng kết thúc. Số liệu đo ghi trong checkpoint. Starvation SAU ĐÓ đã được tái hiện (§6a).
- Phân cấp ứng viên cho BATCH-04 vẫn: Waitlist → Account advisory → Event → Reservation/Tickets → Payment → TicketType → Coupon.

## 7. Waitlist `join` (Checkpoint #2)
`join` nay đi theo Event-first: projection vô hướng `(eventId, bundleSize)` → `lockShared(event)` → `FOR UPDATE ticket_types` (kiểm tra lại `eventId`) → kiểm tra `isOpenForSales` trên event đã khóa. Hồi quy: `joiningTheWaitlistRacingACancellationNeverCreatesAnEntryAfterTheCancellation`. `giveUp`, `settleOffers` giữ nguyên cho BATCH-04/09.


## 6a. Event Admission Gate (Stage A final remediation) — thay thế kết luận "chưa có giảm thiểu"

**Nguyên nhân gốc (đo được, PG16, 8 buyer liên tục, không dừng traffic):** hủy sự kiện cần `FOR NO KEY UPDATE` trên hàng Event; các giao dịch bán vé luôn nối tiếp nhau giữ `FOR SHARE` và `SHARE` mới được cấp ngay cả khi có NKU đang chờ → NKU không bao giờ được nhận (shared-lock admission starvation). Không phải cạn pool: Hikari `threadsAwaiting` = 0–1 với 8 worker; hủy không hoàn tất trong 30 s ở cả 3 vòng, chỉ xong sau khi dừng traffic.

**Giảm thiểu:** cổng per-event `pg_advisory_xact_lock[_shared](0x0B030001, hash32(eventId))`, lấy trước khóa hàng Event (`EventRepositoryAdapter.lockShared` = gate shared; `lockForLifecycle` = gate exclusive). Heavyweight lock của PG xếp hàng yêu cầu shared mới sau yêu cầu exclusive đang chờ → mutator được nhận sau khi các holder hiện tại xong. Phạm vi transaction (tự nhả khi commit/rollback, kể cả lỗi), không giữ qua gọi ngoài, không bảng/hạ tầng mới. Không tuyên bố FIFO. Công tắc quay lui: `ticketing.catalog.event-admission-gate=off|shared|exclusive` (mặc định `shared`). Băm 32-bit có thể va chạm giữa hai event: chỉ gây chờ thừa, không sai đúng đắn.

**Phân cấp khóa:** L0 Waitlist Entry → A Account Advisory (BATCH-04, tương lai) → **G Event Admission Gate** → L1 Event → L2 Reservation/Tickets → L5 Payment → L3 TicketType → L4 Coupon. Mọi tham gia viên mới phải gọi `lockShared`/`lockForLifecycle` trước mọi khóa con.

**Số liệu (EventAdmissionContentionIT, cùng workload):**
| Chế độ | Hủy hoàn tất | Bán/s (có hủy) | Bán/s trạng thái ổn định (4 s, không hủy) | p95 đặt chỗ |
|---|---|---|---|---|
| off (cũ) | KHÔNG xong trong 30 s (3/3) | 165–176 | 124–170 | 65–116 ms |
| exclusive | 99–239 ms | 63–68 | 82–106 | 124–178 ms |
| shared (chọn) 8 worker ×5 | 31–62 ms | 164–220 | 169–205 | 70–77 ms |
| shared 16 worker ×3 (pool bị ép, awaiting 7–8) | 72–75 ms | 194–211 | — | — |
Event khác độc lập: bán B tiếp tục khi hủy A. Bất biến (không vé sau hủy, bộ đếm khớp, không 5xx ngoài dự kiến, không deadlock) đạt ở mọi vòng. Dữ liệu thô: `output/system-audit/ba-v2.1/remediation/BATCH-03/evidence/contention/results.jsonl`.
