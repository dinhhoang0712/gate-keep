# Reliable Event Ticketing - Cơ sở dữ liệu

Ba database PostgreSQL 16 trong cùng một container (host port 5436), schema do Flyway quản lý; Hibernate không tạo hay sửa schema.

| Database | Service | Role chạy migration | Role chạy ứng dụng | Migration mới nhất |
|---|---|---|---|---|
| `ticketing_platform` | `ticketing-platform` | `ticketing_app` | `ticketing_runtime` | V29 |
| `identity_service` | `identity-service` | `identity_app` | `identity_runtime` | V8 |
| `audit_service` | `audit-service` | `audit_migrator` | `audit_app` | V4 |

Role chạy ứng dụng không sở hữu bảng. Role và database `audit_service` do `docker/postgres/provision-service-roles.sh` tạo (chạy lại được). Chuyển dữ liệu từ hai PostgreSQL cũ: [postgres-migration.md](../postgres-migration.md).

Quy ước: khóa nội bộ `id BIGSERIAL` + khóa nghiệp vụ `UUID` (`*_id`). **Không sửa migration đã chạy**; mọi thay đổi là một file mới.

## Sơ đồ quan hệ

`ticketing_platform` (các bảng nghiệp vụ chính):

```mermaid
erDiagram
    events ||--o{ ticket_types : "có"
    events ||--o{ tickets : "có"
    events ||--o{ coupons : "có"
    ticket_types ||--o{ tickets : "phát"
    ticket_types ||--o{ waitlist_entries : "xếp hàng"
    tickets |o--o{ tickets : "chuyển nhượng thành"
    payment_requests ||--o{ payment_provider_events : "trao đổi"
    payment_requests ||--o{ payment_financial_cases : "bất thường"
    payment_financial_cases ||--o{ payment_dispositions : "xử lý"
    checkin_devices ||--o{ offline_designations : "được cấp"
    offline_designations ||--o{ offline_snapshots : "phiên bản"
    offline_snapshots ||--o{ offline_snapshot_denied : "vé bị từ chối"
    offline_designations ||--o{ offline_sync_batches : "đồng bộ"
    offline_sync_batches ||--o{ offline_observations : "gồm"
    checkin_records |o--o{ offline_observations : "kết quả"
```

Vé cùng một đơn có chung `reservation_id`; `payment_requests.reservation_id` trỏ tới đơn đó (không có bảng đơn hàng riêng và không có khóa ngoại). `checkin_records` cố ý không khóa ngoại tới vé, để ghi được cả lần quét mã giả.

`identity_service`: `users` 1—n `user_roles`, `refresh_tokens`, `user_tokens` (xóa user thì xóa theo).

`audit_service`: `audit_reconciliation_runs` 1—n `audit_reconciliation_items` 1—n `audit_discrepancy_reviews`; `audit_events` đứng độc lập.

## Ràng buộc bảo vệ dữ liệu

| Loại | Ví dụ |
|---|---|
| `CHECK` | quota không âm và không vượt; `ends_at > starts_at`; mỗi trạng thái thanh toán đi kèm đúng trường bắt buộc |
| Unique có điều kiện | một lượt vào `ACCEPTED` cho mỗi `(ticket_id, entry_no)`; một vé `ISSUED` cho mỗi dòng chuyển nhượng; một quyền offline chưa đóng cho mỗi sự kiện và mỗi thiết bị; một chỗ chờ đang hoạt động cho mỗi tài khoản và loại vé |
| Trigger | bảo vệ chuyển trạng thái thanh toán và dòng dõi vé; `payment_dispositions`, `audit_source_event`, `audit_events` chỉ ghi thêm |

## Toàn bộ bảng

### identity_service

`users`, `user_roles`, `refresh_tokens`, `user_tokens` (chỉ lưu hash), `outbox_events`, `audit_source_event`, `audit_delivery_state`, và hai bảng audit cũ chỉ giữ dữ liệu (`admin_user_audit`, `security_event`).

### ticketing_platform

| Module | Bảng |
|---|---|
| catalog | `events`, `event_images`, `ticket_types`, `tickets`, `coupons`, `waitlist_entries`, `guest_invite_requests`, `event_views`, `event_view_log` |
| payment | `payment_requests`, `payment_provider_events`, `payment_financial_cases`, `payment_dispositions` |
| checkin | `checkin_devices`, `checkin_records`, `voided_tickets`, `offline_designations`, `offline_snapshots`, `offline_snapshot_denied`, `offline_sync_batches`, `offline_observations` |
| notification | `notification_deliveries`, `ticket_email_deliveries` (cũ) |
| dùng chung | `outbox_events`, `audit_source_event`, `audit_delivery_state` |

### audit_service

`audit_events`, `audit_ingestion_failures`, `audit_source_checkpoints`, `audit_reconciliation_runs`, `audit_reconciliation_items`, `audit_discrepancy_reviews`, `audit_leases`.

## Lịch sử migration của ticketing_platform

| Migration | Nội dung |
|---|---|
| V1–V4 | sự kiện/vé, outbox, thanh toán, soát vé |
| V5–V7 | chủ vé, provider thanh toán, organizer và chi tiết sự kiện |
| V8–V10 | vòng đời vé, giá/coupon/gói, danh sách chờ |
| V11–V14 | chi tiết quản lý sự kiện, email vé, theo dõi hoàn tiền VNPay, toàn vẹn vòng đời sự kiện |
| V15–V18 | ảnh bìa trong object storage, toàn vẹn quota, đối soát và hồ sơ tài chính, chuỗi chuyển nhượng |
| V19–V21 | phạm vi idempotency soát vé, người thu hồi thiết bị |
| V22–V23 | ledger kiểm toán và quyền chỉ ghi thêm |
| V24–V26 | quyền offline, quan sát offline, đối soát |
| V27–V29 | hàng đợi email, chống phát trùng vé mời, lượt xem theo ngày |

> `V27` từng là một file khác (`account_email_deliveries`). Database đã chạy bản đó cần xử lý theo [setup.md](../setup.md) mục "Nâng cấp từ bản cũ".

## Bảng nghiệp vụ chính

### events

| Cột | Kiểu | Ghi chú |
|---|---|---|
| `event_id` | UUID UNIQUE | khóa nghiệp vụ |
| `name`, `venue` | VARCHAR | |
| `organizer_id` | VARCHAR(255) | tài khoản chủ sự kiện (`sub` của JWT, chữ thường); `NULL` = dữ liệu trước khi có organizer, chỉ ADMIN quản lý |
| `description`, `banner_url` | TEXT / VARCHAR(500) | |
| `starts_at`, `ends_at` | TIMESTAMPTZ | |
| `status` | VARCHAR(20) | `DRAFT/PUBLISHED/CANCELLED/COMPLETED`. Công chúng chỉ thấy `PUBLISHED` chưa kết thúc; chỉ `PUBLISHED` mới bán được |

### ticket_types

| Cột | Ghi chú |
|---|---|
| `ticket_type_id` UUID UNIQUE, `event_id` → `events.event_id` | |
| `name`, `price_cents` | |
| `quota` | tổng số vé; `CHECK (quota >= 0)` |
| `issued_count` | số vé đã `ISSUED` |
| `reserved_count` | số vé đang `RESERVED`; `CHECK (reserved_count >= 0)` |
| `valid_from`, `valid_until` | khung check-in, **sao chép lên từng vé** và được ký cố định trong QR |
| `max_entries` | số lượt vào cho mỗi vé (1..50), sao chép lên vé, ký vào QR (claim `me`, bỏ khi = 1 để QR gọn) |
| `bundle_size` | số vé bán chung một đơn vị giá (1..20); quota đếm theo vé |

Ràng buộc: `CHECK (issued_count + reserved_count <= quota)`. Quota được bảo vệ bằng khóa dòng (`PESSIMISTIC_WRITE`) khi đặt chỗ/confirm/cancel.

### tickets

| Cột | Ghi chú |
|---|---|
| `ticket_id` UUID UNIQUE, `ticket_type_id`, `event_id` | |
| `owner_email` | tài khoản người mua (`sub` của JWT, chữ thường) — ai được xem/gửi lại/thanh toán; `NULL` = vé trước khi có tài khoản (chỉ ADMIN đọc) |
| `holder_name`, `holder_email` | người dùng vé và nơi gửi email; có thể khác chủ tài khoản |
| `status` | `RESERVED` (mặc định) / `ISSUED` / `CANCELLED` / `VOID` / `REFUNDED` / `TRANSFERRED` |
| `price_cents` | giá vé đã bán (sau coupon); tổng thanh toán = tổng các vé `RESERVED` của reservation |
| `coupon_id` | coupon của reservation (mỗi reservation tiêu 1 lượt) |
| `source` | `PURCHASE` / `GUEST` (khách mời) / `TRANSFER`; doanh thu chỉ tính `PURCHASE` |
| `transferred_from`, `transfer_count` | vé đã thay thế và số lần chuyển nhượng trong chuỗi |
| `max_entries` | số lượt vào của vé này |
| `status_reason` | lý do hủy/void ("payment failed: …", "reservation expired", …) |
| `reservation_id` | gom các vé tạo từ một lần đặt chỗ; index `idx_tickets_reservation` |
| `reservation_expires_at` | hạn giữ chỗ (cấu hình `ticketing.reservation.expiry-minutes`, mặc định 10) |
| `issued_at` | `NULL` đến khi `ISSUED` |
| `qr_payload` | `NULL` đến khi `ISSUED`; chuỗi đã ký, lưu nguyên văn để render lại |

### payment_requests

`payment_request_id` UUID UNIQUE · `reservation_id` UUID **UNIQUE** (một lần thanh toán cho mỗi reservation — chốt chặn DB cho tính idempotent) · `amount_cents` (`>= 0`; `0` = đơn miễn phí do coupon 100%) · `status` (`PENDING/COMPLETED/FAILED/REFUND_REQUIRED/REFUNDED`) · `created_at`, `completed_at`, `refunded_at`.

Từ V6: `provider` (`MOCK`/`VNPAY`) · `txn_ref` = mã đơn gửi VNPay (`vnp_TxnRef`, UNIQUE khi có) · `provider_created_at` giữ **nguyên văn** `yyyyMMddHHmmss` (GMT+7) vì API `querydr`/`refund` của VNPay đòi đúng giá trị gốc · `pay_expires_at` (= hạn giữ chỗ) · `failure_reason`. Partial index `idx_payment_requests_pending` phục vụ job đối soát và job hết hạn.

### outbox_events

`event_id` UUID UNIQUE · `aggregate_id` (luôn là id của vé/payment, để giữ thứ tự theo khóa Kafka) · `event_type` · `topic` · `payload` TEXT (JSON) · `created_at` · `published_at` (`NULL` = chưa relay). Partial index `idx_outbox_events_unpublished ON (id) WHERE published_at IS NULL`.

### checkin_devices

`device_id` UUID UNIQUE · `label` · `event_id` (NULL = dùng được cho mọi sự kiện, chỉ ADMIN tạo) · `created_by` · `status` (`ACTIVE/REVOKED`) · `api_key_hash` UNIQUE (SHA-256 base64url; plaintext không lưu) · `created_at`, `revoked_at`, `last_seen_at`.

### checkin_records (audit log, append-only)

| Cột | Ghi chú |
|---|---|
| `ticket_id`, `event_id` | `NULL` nếu payload không giải mã được; `event_id` denormalize từ claims để dashboard truy vấn trực tiếp |
| `device_id` | `NULL` nếu API key không khớp thiết bị nào |
| `idempotency_key` UUID **UNIQUE** | do client sinh; chống retry cùng một lần quét |
| `client_checkin_at` | đồng hồ thiết bị — chỉ để ghi nhận, không dùng phân xử |
| `server_received_at`, `created_at` | |
| `outcome` | `ACCEPTED, DUPLICATE, INVALID_SIGNATURE, WRONG_EVENT, EXPIRED_WINDOW, TICKET_VOIDED, DEVICE_NOT_FOUND, DEVICE_REVOKED` |
| `entry_no` | chỉ với `ACCEPTED`: lượt vào thứ mấy (1 với vé dùng một lần) |
| `detail` | mô tả ngắn |

Index quan trọng:

```sql
-- cơ chế chống dùng lại vé: mỗi (vé, số lượt) tối đa MỘT dòng ACCEPTED; vé dùng một lần chỉ có entry_no = 1
CREATE UNIQUE INDEX idx_checkin_records_accepted_entry ON checkin_records (ticket_id, entry_no) WHERE outcome = 'ACCEPTED';
CREATE INDEX idx_checkin_records_event_outcome ON checkin_records (event_id, outcome);  -- dashboard
```

Ứng dụng chỉ `INSERT` vào bảng này (không có đường `UPDATE/DELETE`). Ghi `ACCEPTED` (`CheckinRecordRepositoryAdapter.tryAccept`) chạy trong một transaction: `pg_advisory_xact_lock(hashtextextended(ticket_id))` → kiểm tra `voided_tickets` → đếm số `ACCEPTED` → `INSERT … ON CONFLICT (ticket_id, entry_no) … DO NOTHING` với `entry_no = đếm + 1`. Khóa theo từng vé làm "đếm rồi chèn" thành một bước nguyên tử và là điểm hẹn với `void`/chuyển nhượng (cùng khóa); unique index là chốt chặn cuối. Vẫn là **thứ tự commit** quyết định, không phải đồng hồ thiết bị.

### coupons

`coupon_id` UUID · `event_id` · `code` (chữ hoa, `UNIQUE(event_id, code)`) · `discount_type` `PERCENT` (1..100) / `FIXED` (cents trừ mỗi đơn vị vé, không vượt giá) · `discount_value` · `ticket_type_id` (NULL = mọi loại vé của sự kiện) · `max_redemptions` (NULL = không giới hạn), `redeemed_count` (`CHECK redeemed_count <= max_redemptions`; cập nhật dưới khóa dòng) · `valid_from/valid_until` · `active`.

### waitlist_entries

`entry_id` · `ticket_type_id` · `owner_email`, `holder_name`, `holder_email` · `quantity` (đơn vị, 1..10) · `status` `WAITING/OFFERED/CONVERTED/EXPIRED/CANCELLED` · `reservation_id` (khi `OFFERED`) · `failure_reason` · `offered_at`. Unique index một chỗ sống (`WAITING`/`OFFERED`) cho mỗi `(ticket_type_id, owner_email)`; partial index theo `status` phục vụ job.

### voided_tickets

`ticket_id` PK · `reason` · `voided_at` — read model cục bộ của event `ticket-voided` (upsert bởi `VoidedTicketCacheListener`), tra cứu khi check-in. Chuyển nhượng ghi thẳng vào bảng này, **cùng transaction và cùng khóa advisory** với lần kiểm tra "vé đã quét chưa", để cổng từ chối vé cũ ngay mà không chờ Kafka.

### Cột thêm sau V10

| Bảng | Cột |
|---|---|
| `events` | `category`, `sales_start_at`, `sales_end_at`, `cancelled_at`, `cancel_reason`, `cancelled_by` |
| `payment_requests` | `provider_environment`, `reconciliation_state` và lịch đối soát (`next_query_at`, `last_query_at`, `query_attempts`, `claimed_by`…), `refund_state`, `refund_kind`, `refund_reason`, `refund_requested_by` |
| `event_images` | lưu ở object storage: `bucket`, `object_key`, `thumbnail_object_key`, `size_bytes`, `sha256`, `uploaded_by`, `status` |
| `tickets` | `root_ticket_id` (chuỗi chuyển nhượng) |
| `checkin_records` | `request_fingerprint` |
| `checkin_devices` | `revoked_by`, `revoked_by_user_id` |

### Quan hệ logic

```text
events 1─* ticket_types 1─* tickets *─1 reservation(reservation_id) 1─1 payment_requests
tickets 1─* checkin_records (qua ticket_id, không có FK — audit phải sống sót dù vé bị thay đổi)
events 1─* coupons ;  tickets *─0..1 coupons (coupon_id)
ticket_types 1─* waitlist_entries ;  waitlist_entry 0..1─1 reservation (khi OFFERED)
tickets: chuỗi chuyển nhượng qua transferred_from (vé mới → vé cũ)
```
