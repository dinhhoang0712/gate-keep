# 03 — Database/Transaction, Audit, API, Work Packages

## Database & transaction (kết luận từ code thật)
- Schema V9/V10 đủ cho BA hiện hành: `coupons` (UNIQUE(event_id,code), CHECK redeemed ≤ max, discount range), `ticket_types.bundle_size` CHECK 1..20, `tickets.price_cents/coupon_id`, `waitlist_entries` (partial UNIQUE 1 entry sống/owner/type, CHECK quantity 1..10). **Không cần migration BATCH-09 ở thời điểm này** (V27 chưa cấp).
- Lock hierarchy (không đổi): L0 waitlist entry → A account → G/L1 event (SHARE) → L2 reservation anchor → L3 ticket type → L4 coupon. Reserve, Cancel, Expiry cùng thứ tự; bundle luôn 1 ticket type/giao dịch ⇒ không có deadlock liên-type.
- Coupon: `SELECT … FOR UPDATE` theo (event, code); redeemed_count +1 trong cùng giao dịch hold; restore trong CancelReservation (chỉ vé RESERVED ⇒ idempotent).
- Waitlist: `FOR UPDATE SKIP LOCKED` khi promote; offer + reservation + outbox + audit cùng 1 giao dịch.
- Rủi ro ghi nhận (không sửa): `settleOffers()` là 1 giao dịch quét mọi OFFERED, giữ nhiều khóa L0 và một lỗi rollback cả lượt (RISK-B09-01, thấp, đề xuất tách per-entry ở WP sau).

## Audit (tận dụng sẵn; delta allowlist `coupon_id` đã được TL duyệt, catalog không đổi)
COUPON_CREATED / COUPON_UPDATED (AE-CAT-002/003, MANDATORY, không chứa code), RESERVATION_CREATED(coupon_applied), RESERVATION_EXPIRED_OR_CANCELLED, WAITLIST_ENTRY_CHANGED (AE-CAT-007). Hai thay đổi BATCH-09 **không** thêm/đổi event nào; lỗi 400 ở join không ghi audit (SUPPLEMENTARY, SUCCESS-only theo catalog).

## API
Không đổi route/DTO. Thay đổi hành vi: (1) `POST /api/ticket-types/{id}/waitlist` trả **400** khi quantity×bundleSize > `ticketing.reservation.max-active-per-email` (mặc định 10) — trước đây 201 rồi entry kẹt vĩnh viễn; (2) coupon tại đúng `validUntil` bị 400 "expired". Cả hai theo BA; cần cập nhật docs/api khi nghiệm thu.

## Work packages
| WP | Nội dung | Phụ thuộc | Trạng thái |
|---|---|---|---|
| WP-09-01 | Baseline + traceability | — | DONE |
| WP-09-02 | DEF-CPN-01, DEF-WLT-01 + unit test | 01 | DONE (unit PASS) |
| WP-09-03 | Test thiếu: refund-after-issuance không restore; join chưa verify email 403; kill-restart promote; Kafka redelivery | 02 | NOT_STARTED |
| WP-09-04 | Frontend: hiển thị 400 "tối đa 10 vé" khi join waitlist; lint/unit/build | 02 | NOT_STARTED |
| WP-09-05 | Dataset v8 + validate script | DEC-B09-06 | BLOCKED (chờ quyết định) |
| WP-09-06 | Bundle đa thành phần | DEC-B09-01 | BLOCKED (chờ Owner/BA) |
| WP-09-07 | Cổng hồi quy tích hợp đầy đủ (1 lần) | 03–05 | NOT_EXECUTED |
