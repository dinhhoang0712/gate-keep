# BATCH-03 → BATCH-04 locking delta (cross-batch safety update)

Responds to BATCH-04 preliminary findings F04-01, F04-03, F04-06. Status: implemented in source, unit-tested; PostgreSQL concurrency verification was completed in BATCH-03 close-out (see `docs/qa/batch-03/concurrency-matrix.md`; risk-based matrix, no universal deadlock-freedom claim).

| Finding | BATCH-03 handling | Left for BATCH-04 |
|---|---|---|
| F04-03 stale TicketType before lock | `ReserveTicketApplicationService` no longer loads a `TicketType` entity before locking. New `TicketTypeRepositoryPort.findPreviewByTicketTypeId` returns only `(eventId, bundleSize)` (interface projection, creates no managed entity). Order: preview → Event `FOR SHARE` (refreshed) → TicketType `FOR UPDATE` → re-verify eventId matches the locked row. | Other callers that read a TicketType before locking (e.g. waitlist `join`, which locks L3 first and reads the event unlocked) were not changed. |
| F04-06 waitlist leave vs promote | `WaitlistApplicationService.leave` now takes the entry row lock first (`findByEntryIdForUpdate`, blocking) before `cancelReservation` takes reservation/ticket-type locks, matching `promote` (entry first, SKIP LOCKED). | `giveUp` and `settleOffers` still read entries unlocked and update at flush; review with the full waitlist redesign. SKIP LOCKED does not remove every cycle. |
| F04-01 account-level cap | Not implemented (BATCH-04). Reserve keeps its unlocked `countActiveReservationsByOwner` pre-check. | Add the account advisory lock **between waitlist entry and Event**: `Waitlist → Account advisory → Event → Reservation/Tickets → Payment → TicketType → Coupon`. Any new code must take it before `eventRepositoryPort.lockShared` in `reserveTickets`/guest paths and must not take it after Event or Reservation locks. |

Event-first rules BATCH-04 must keep (Event is first only among the row locks L1→L2→L5→L3→L4; the full hierarchy is L0 Waitlist Entry → A Account Advisory → G Event Admission Gate → L1 Event → L2 Reservation/Tickets → L5 Payment → L3 TicketType → L4 Coupon; no universal deadlock-freedom claim): mutators take Event `FOR NO KEY UPDATE` only; reserve/guest/ticket-type create/confirm/new payment take Event `FOR SHARE` first; cancel/refund/void/transfer/settle take no Event lock; never take an Event lock after a reservation lock. Payment initiation now uses `lockReservationForNewPayment` (Event SHARE → reservation).
Reserve and Confirm/Payment now inject `Clock`; BATCH-04 tests should use a fixed clock.

## Cập nhật: Event Admission Gate (G)
Account Advisory Lock (A) của BATCH-04 phải được lấy TRƯỚC gate G (tức trước mọi `lockShared`/`lockForLifecycle`), sau Waitlist Entry (L0). Luồng mới của BATCH-04 chạm Event phải đi qua `lockShared`/`lockForLifecycle` trước khóa Reservation/Ticket/TicketType; không lấy gate sau khóa con. Thao tác nhiều event dùng thứ tự xác định hoặc transaction riêng.

## Cập nhật cuối BATCH-03: handoff thực tế (2026-12-11)
- **V14/V15 đã áp dụng trên DB chính**; V15 thêm `event_images.status/bucket/object_key/...` (hàng cũ = `LEGACY`, nội dung BYTEA giữ nguyên). BATCH-04 không được sửa V14/V15.
- **ObjectStoragePort:** mọi nhu cầu lưu file mới (avatar, logo ban tổ chức, PDF vé, tệp đính kèm email, báo cáo) tái sử dụng `shared.storage.ObjectStoragePort`; không gọi AWS SDK trực tiếp ngoài `shared.storage.s3`; bucket riêng tư (`ticketing-private-documents`, `ticketing-reports`) chỉ được provision khi có nhu cầu thật (script `scripts/object-storage/provision.ps1`). Quy trình ghi: metadata PENDING → PUT → HEAD verify → READY; không giữ khóa DB qua lời gọi S3.
- **Dataset v2.0** đã seed (60 sự kiện / 180 loại vé); các test BATCH-04 phải dùng dữ liệu cô lập và dọn sau khi chạy (mẫu: `ZZ-E2E` + cleanup trong `frontend/tests/helpers/batch03Live.mjs`).
- **Phụ thuộc tồn kho/tài chính:** quy tắc Event-first và Event Admission Gate ở trên giữ nguyên; nghĩa vụ hoàn tiền RB-1 cho khoản đã thu khi hủy sự kiện vẫn thuộc BATCH-05.
- **Giới hạn đã biết:** bộ lọc catalog chưa nằm trên URL; bộ Playwright cũ đã chạy lại và đạt khi đóng BATCH-03 (114/114 regression, screen13 10/10); hai bucket riêng tư chưa được tạo.
