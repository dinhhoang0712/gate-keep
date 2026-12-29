# 02 — Metric Dictionary

Quy ước chung
- Tiền: số nguyên VND (`BIGINT`, `payment_requests.amount_cents`); không float. Mọi API trả `currency: "VND"` (hằng số, không có đa tiền tệ).
- Phạm vi dữ liệu mọi chỉ số: **một sự kiện**. Truy cập: ADMIN, hoặc ORGANIZER sở hữu sự kiện (kiểm tra bằng `ManagementAccess` với authority hiện hành; khác → 404, USER → 403). `eventId` từ client luôn được kiểm tra ownership.
- Nguồn sự thật: bảng nghiệp vụ. **Không dùng Audit Log** để tính tiền hay số vé.
- "Captured" = payment ở trạng thái `COMPLETED`, `REFUND_REQUIRED` hoặc `REFUNDED` (đã thu tiền; `REFUNDED` là lịch sử, không bị viết lại).
- Thời gian lưu `TIMESTAMPTZ` (UTC). Bucket theo ngày dùng múi giờ do client chọn (mặc định `Asia/Ho_Chi_Minh`), ngày `[00:00, 24:00)` giờ địa phương.
- Mọi response có as-of: `generatedAt` (report) / `asOf` (analytics, check-in).
- Một payment ↔ một reservation (`payment_requests.reservation_id UNIQUE`); một reservation ↔ một loại vé. Join vé luôn được gộp theo `reservation_id` trước, nên không có nhân bản dòng payment.

## A. Phân biệt thực thể

| Khái niệm | Định nghĩa | Nguồn |
|---|---|---|
| Reservation (giữ chỗ) | vé `RESERVED`, chiếm quota, chưa là tiền hay vé | `tickets.status='RESERVED'`, `ticket_types.reserved_count` |
| Ticket issued | vé đã phát hành: `ticket_types.issued_count` (lịch sử quota) ≠ số vé `ISSUED` hiện tại | `issued_count`; `tickets.status` |
| Eligible now | số vé hiện `ISSUED` (duy nhất được vào cổng) | `tickets` |
| Ticket voided / refunded | `VOID` / `REFUNDED` | `tickets.status` |
| Order | một reservation = một payment | `payment_requests` |
| Bundle | một đơn vị mua = `bundle_size` vé vật lý; số vé = units × bundle_size | `ticket_types.bundle_size` |
| Payment completed | `status='COMPLETED'` | `payment_requests` |
| Refund | `REFUNDED` = provider đã xác nhận hoàn; `REFUND_REQUIRED` = đã thu, nghĩa vụ hoàn chưa xác nhận | `payment_requests` |
| Check-in accepted | một dòng `checkin_records.outcome='ACCEPTED'` do server quyết định | `checkin_records` |

## B. Báo cáo sự kiện (FR-RPT-01) — `GET /api/manage/events/{id}/report`

| Metric | Công thức | Gồm | Loại trừ | Ví dụ (dataset QA) |
|---|---|---|---|---|
| `ticketTypes[].quota/issued/reserved` | cột của `ticket_types` | — | — | quota 100 |
| `ticketTypes[].remaining` | `max(0, quota − issued − reserved)` | | | |
| `totals.ticketsIssued` | Σ `issued_count` (lịch sử) | | khác `eligibleNow` | |
| `totals.eligibleNow` | `count(tickets.status='ISSUED')` | cả GUEST | RESERVED/CANCELLED/VOID/REFUNDED/TRANSFERRED | 6 |
| `totals.guestTickets` | ISSUED có `source='GUEST'` | | | 1 |
| `totals.refunded` / `voided` | vé `REFUNDED` / `VOID` | | | 1 / 1 |
| `totals.checkedIn` | `count(DISTINCT ticket_id)` ACCEPTED | vé từng vào, mọi trạng thái hiện tại | | 4 |
| `totals.attendedEligible` | vé **hiện ISSUED** có ≥1 ACCEPTED | | vé đã void/hoàn sau khi vào | 3 |
| `totals.noShow` | `eligibleNow − attendedEligible` | | | 3 |
| `totals.grossSalesCents` | Σ over captured payments (`vé PURCHASE của reservation / bundle_size × unit price`) | giá niêm yết × số đơn vị | GUEST, TRANSFER, payment PENDING/FAILED | 510001 |
| `totals.couponDiscountCents` | Σ captured (gross − amount) | | chia lẻ bundle không phải giảm giá | 100000 |
| `totals.collectedCents` | Σ `amount_cents` captured | COMPLETED+REFUND_REQUIRED+REFUNDED | PENDING, FAILED | 410001 |
| `totals.refundedCents` | Σ `amount_cents` `REFUNDED` | | REFUND_REQUIRED | 100000 |
| `totals.refundRequiredCents/Count` | Σ/count `REFUND_REQUIRED` | nghĩa vụ chưa xác nhận | | 100000 / 1 |
| `totals.netRevenueCents` | collected − refunded (= COMPLETED + REFUND_REQUIRED) | | | 310001 |
| `revenue.real/simulated/unknownNetCents` | net theo `provider_environment`: `VNPAY_PRODUCTION`→real; `MOCK_SIMULATED`,`VNPAY_SANDBOX`→simulated; `FREE`→0; còn lại unknown | | | 0 / 310001 / 0 |
| `payments[]` | nhóm provider × environment × status: count, amount, gross, discount | mọi trạng thái | | 7 payment |
| `ticketTypes[].revenueCents` | Σ `tickets.price_cents` PURCHASE của payment COMPLETED/REFUND_REQUIRED | | GUEST | |

Bất biến: `gross − discount = collected`; `collected − refunded = net`; `real + simulated + unknown = net`; mỗi payment đúng một lần trong `payments[]`.
Ghi chú FREE/GUEST/MOCK: FREE (coupon 100%) có collected 0 nhưng gross và discount > 0; GUEST không có payment, không vào tiền; MOCK luôn là `SIMULATED` (BRule-020/D-05 b), không bao giờ là doanh thu thật. Giá loại vé và bundle_size bất biến sau khi tạo (không có API cập nhật) nên gross suy ra được chính xác.

## C. Analytics theo ngày (FR-RPT-04/05) — `GET …/analytics?days&timezone&compare`

| Metric | Công thức | Mốc thời gian |
|---|---|---|
| `daily[].views` | số dòng `event_view_log` | `viewed_at` (chỉ lượt có viewId) |
| `daily[].ticketsSold` | vé PURCHASE của payment captured có `amount>0` | `completed_at` |
| `daily[].freeTickets` | vé PURCHASE của payment captured `amount=0` | `completed_at` |
| `daily[].revenueCents` (= collected) | Σ amount captured | `completed_at` (ngày xác nhận) |
| `daily[].refundedCents` | Σ amount `REFUNDED` | `refunded_at` (ngày provider xác nhận hoàn) |
| `daily[].netCents` | revenue − refunded (có thể âm trong ngày hoàn) | |
| `views` (gốc) | `event_views.view_count` (tổng, gồm client cũ không có viewId) | trọn đời |
| `totals`, `previousTotals` | tổng các ngày; previous = cửa sổ liền trước cùng độ dài | |

Cửa sổ: hôm nay (giờ địa phương) và `days−1` ngày trước, 00:00 địa phương → 00:00 ngày sau hôm nay, nửa mở `[from, until)`. Ví dụ AC-RPT-05-03: payment lúc 17:30Z thuộc ngày hôm sau ở `+07`, ngày trước ở `UTC`; tổng toàn khoảng không đổi.
Lượt xem: chỉ sự kiện `PUBLISHED` và chưa kết thúc; (event, viewId) duy nhất; không PII; không phải unique visitor.

## D. Check-in Operations — `GET /api/checkin/events/{id}/analytics`

| Metric | Công thức | Ghi chú |
|---|---|---|
| `scanAttempts` | `count(checkin_records WHERE event_id=?)` | dòng không xác minh được sự kiện (`event_id NULL`) không thuộc sự kiện nào |
| `attemptsByOutcome` | group by outcome | |
| `acceptedEntries` | outcome ACCEPTED (lượt; vé nhiều lượt vào đóng góp nhiều lần) | |
| `uniqueAcceptedTickets` | `count(DISTINCT ticket_id)` ACCEPTED | |
| `acceptedOffline` | ACCEPTED mà một `offline_observations.checkin_record_id` trỏ tới (server quyết định lúc đồng bộ) | quan sát chưa đồng bộ **không** tính |
| `acceptedOnline` | `acceptedEntries − acceptedOffline` | |
| `duplicateAttempts` | DUPLICATE | |
| `rejectedAttempts` | `scanAttempts − accepted − duplicate` | gồm DEVICE_*, INVALID_SIGNATURE, WRONG_EVENT, EXPIRED_WINDOW, TICKET_VOIDED, EVENT_CANCELLED, EVENT_NOT_ACTIVE |
| `eligibleTickets` | = `eligibleNow` | **mẫu số** tỷ lệ |
| `attendedEligibleTickets` | vé ISSUED có ≥1 ACCEPTED | **tử số** |
| `attendanceRate` | attended / eligible, 4 chữ số; `null` nếu eligible = 0 | ∈ [0, 1] |
| `devices[]` | theo `device_id`: attempts, accepted, acceptedOffline, duplicate, rejected | không có API key/hash |
| `offlineSync.conflicts` | quan sát `ADMISSION`+`PROVISIONAL_ADMIT` có `authoritative_outcome ≠ ACCEPTED` | không phải check-in |
| `offlineSync.latency*` | `server_received_at − client_checkin_at` (giây), kẹp ≥ 0; avg/p50/p95/max; `negativeLatencyCount` = lệch đồng hồ | chỉ quan sát đã tới server |
| `deviceBacklogObservable` | luôn `false` | không ước lượng số quan sát còn trên thiết bị |

Timeline (`/timeline`): bucket UTC theo `LEAST(client, server)`, tăng dần, `bucketMinutes` 1..1440 nếu không → 400.
`GET /stats` (cũ) giữ nguyên.

## E. Acceptance & test
Xem [03-Requirement-Traceability.md](03-Requirement-Traceability.md) và `docs/qa/batch-11/expected-metrics.md` (số liệu kỳ vọng độc lập).
