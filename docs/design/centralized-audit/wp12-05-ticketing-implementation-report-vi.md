# WP12-05 — Báo cáo triển khai tích hợp Ticketing Platform với Centralized Audit

Trạng thái: **chờ integration checkpoint** (không tự nghiệm thu BATCH-07/BATCH-12; không commit).
Phạm vi: `backend/ticketing-platform/` + tài liệu/QA riêng của WP12-05. Không chạm `identity-service/`, `audit-service/`, Docker Compose, NGINX, frontend.

## 1. Kiến trúc đã triển khai

- **Migration V22** (`V22__audit_source_ledger.sql`): chỉ thêm `audit_source_event` (append-only, trigger chặn UPDATE/DELETE/TRUNCATE) và `audit_delivery_state` (PENDING/CLAIMED/PUBLISHED). Không sửa bảng cũ; `checkin_records`, `payment_dispositions`, `payment_provider_events`, `voided_tickets`, `payment_financial_cases`, outbox giữ nguyên.
- **Ghi cùng transaction nghiệp vụ**: `AuditPort.record/recordOnce` là `@Transactional(MANDATORY)`, chèn ledger + delivery state là câu lệnh cuối của transaction (giữ lock-order D-15). Không có `REQUIRES_NEW` cho sự kiện thành công; rollback nghiệp vụ ⇒ không có sự kiện.
- **Sự kiện DENIED/FAILURE/conflict** ghi bằng `recordDurably` (PROPAGATION_REQUIRED, bắt buộc không nằm trong transaction đang mở) ở ngoài transaction nghiệp vụ, qua `AuditRefusals` (controller) hoặc `auditConflict` (check-in).
- **Idempotency**: id xác định `UUID.nameUUIDFromBytes("ticketing-platform|TYPE|id|transition")` + `ON CONFLICT (event_id) DO NOTHING` ⇒ replay/no-op không tạo trùng.
- **Envelope**: dùng đúng hợp đồng 20 trường, canonical JSON, SHA-256; `EnvelopeVerifier` (schema + allowlist + kích thước + fingerprint) chạy trước khi insert.
- **Actor**: lấy từ `CurrentAuthority.userId` (projection Identity) → claim `uid` đã ký → USER với id null (không đoán). Không đăng nhập: UNAUTHENTICATED (request) / SYSTEM (job). Thiết bị check-in: DEVICE. Không tin actor từ body/header.
- **Relay** (`audit.relay.enabled=false` mặc định): claim ngắn (`FOR UPDATE SKIP LOCKED`, lease, `claim_token`) → gửi Kafka ngoài transaction → ack/fail có fencing + backoff. Topic `audit.events.ticketing.v1`, key `<resourceType>|<resourceId>`.
- **Kill switch**: `audit.recording.enabled` (mặc định true, tắt sẽ log WARN).
- Không phát triển framework audit cạnh tranh: các lớp `contract/` và `relay/` là bản sao đổi package từ Identity/audit-service; chỉ khác 4 điểm đã báo Identity (xem §7).

## 2. Phạm vi tích hợp (A–F)

| Nhóm | Thành phần | Sự kiện |
|---|---|---|
| A hạ tầng | V22, AuditPort/Recorder/Relay/contract | — |
| B catalog | Event, TicketType, Coupon, EventImage | EVENT_CREATED/UPDATED/PUBLISHED/CANCELLED, TICKET_TYPE_CREATED, COUPON_CREATED/UPDATED (không chứa mã coupon), EVENT_IMAGE_UPLOADED |
| C đặt chỗ/tài chính | Reserve, Confirm, Cancel, CreatePaymentRequest (MOCK/FREE), FinancialCaseJdbcAdapter, PaymentRefund (claim) | RESERVATION_*, PAYMENT_CAPTURED_OR_CONFIRMED (SUCCESS/FAILURE), FINANCIAL_CASE_OPENED/ACKNOWLEDGED/DISPOSITION, PAYMENT_REFUND_REQUESTED |
| D vé | Invite, Transfer, Void, Refund, Resend | GUESTS_INVITED, TICKET_ISSUED, TICKET_TRANSFERRED, TICKET_VOIDED, TICKET_REFUNDED, TICKET_RESENT |
| E waitlist/báo cáo | Waitlist, Promotion, export CSV | WAITLIST_ENTRY_CHANGED, REPORT_EXPORTED (ghi trước khi stream; fail-closed) |
| F check-in/thiết bị | Register/Revoke device, `CheckinRecordRepositoryAdapter.insert` | DEVICE_REGISTERED, DEVICE_REVOKED (chỉ khi chuyển trạng thái), ADMISSION_ACCEPTED/DUPLICATE/REJECTED/REJECTED_UNAUTHENTICATED/IDEMPOTENCY_CONFLICT |

Ràng buộc giữ nguyên: VNPay initiation/recovery/refund vẫn tắt; không ghi credential/payload thô; V19/V20/V21, D-15, Admission Engine, `checkin_records` không đổi ngữ nghĩa. Một sự kiện admission cho mỗi dòng `checkin_records` MỚI (RETURNING id), cùng transaction với quyết định.

## 3. Ma trận phủ và các điểm CHƯA tích hợp

Xem `docs/qa/centralized-audit/wp12-05-coverage-matrix.csv`. Cố ý chưa làm: RESERVATION_CREATED DENIED; DEVICE_AUTHENTICATED; ADMISSION_IDEMPOTENT_REPLAY (không có bằng chứng mới); toàn bộ OFFLINE (BATCH-08); luồng khởi tạo từ VNPay (chỉ có hook adapter tài chính + refund claim); báo cáo JSON `/report`; 403 do Spring Security (cần `AccessDeniedHandler` tập trung — đề xuất coordinator); SYSTEM actor trên job thread chỉ ở các nơi có hook; upload ảnh không atomic với `markReady` (sự kiện bổ sung, lỗi bị nuốt và đếm).

## 4. Allowlist delta

Allowlist trung tâm đang rỗng cho hầu hết hành động Ticketing và không được sửa. Delta nằm ở `src/main/resources/contract/ticketing-payload-allowlist-delta.json` (31 hành động, chỉ gồm hành động đã tích hợp); `PayloadAllowlist.withDelta` hợp nhất với bản trung tâm. Khóa payload: chỉ scalar, ≤512 ký tự, regex `^[a-z][a-z0-9_]{0,63}$`, cấm các chuỗi `password|token|secret|apikey|private|authorization|credential|qr|signature|cookie`. Admission và FINANCIAL_CASE_* có thêm `legacy_source`/`legacy_id`.

## 5. Ánh xạ audit cũ cho BATCH-12B

| Nguồn legacy | Sự kiện | legacy_source / legacy_id |
|---|---|---|
| `checkin_records` | ADMISSION_ACCEPTED/DUPLICATE/REJECTED/REJECTED_UNAUTHENTICATED | `checkin_records` / `id` |
| `payment_dispositions` | FINANCIAL_CASE_ACKNOWLEDGED/DISPOSITION | `payment_dispositions` / `disposition_id` |
| `voided_tickets` | TICKET_VOIDED | (đề xuất) `voided_tickets` / ticket_id |
| `checkin_devices.revoked_*` | DEVICE_REVOKED (V20 giữ actor/thời điểm gốc) | (đề xuất) `checkin_devices` / device_id |
| `payment_provider_events` | không import payload thô | ngoài phạm vi |
| `outbox_events` | trùng lặp với domain event; chỉ đối soát | ngoài phạm vi |

Import cuối cùng, cutover và dọn dẹp là việc của BATCH-12B; WP12-05 không thực hiện.

## 6. Kiểm thử

Chi tiết và số liệu đã làm sạch: `docs/qa/centralized-audit/wp12-05-execution-evidence.md`.
Test mới: `Wp1205AuditIT` (11 test: catalog, rollback/guard, MOCK payment/reservation/ticket, financial case once-only, thu hồi thiết bị replay, admission replay/conflict/unauthenticated, quét đồng thời 12 luồng, ghi đồng thời 40 luồng, refusals, relay lease/fencing/backoff, bất biến ledger) và `MigrationV22AuditSourceLedgerIT` (V21→V22 additive, immutability, CHECK/FK). Các test dịch vụ hiện có chỉ được cập nhật mechanical constructor (thêm `RecordingAuditPort`).

## 7. Thay đổi hợp đồng dùng chung cần coordinator xem xét (chưa sửa file dùng chung)

1. Allowlist delta riêng của Ticketing (đề xuất gộp vào `payload-allowlist.json` trung tâm).
2. `PayloadAllowlist`/`EnvelopeVerifier` mở rộng (`withDelta`, `keysMissingFrom`) — cần chốt khi trích thư viện dùng chung.
3. Kafka key `<resourceType>|<resourceId>` (doc 29) so với event id.
4. `recordDurably` dùng REQUIRED thay vì REQUIRES_NEW (tránh cạn pool do open-in-view, bài học BATCH-07).
5. Cờ `audit.recording.enabled`.
6. Rủi ro: `FinancialCaseJdbcAdapter` được gắn hook nên ảnh hưởng cả case sinh từ VNPay; `PaymentRefundApplicationService` ghi PAYMENT_REFUND_REQUESTED/DENIED nhưng refund submission vẫn tắt.
7. 403 từ Spring Security chưa được audit (cần AccessDeniedHandler tập trung).

## 8. Danh sách file thay đổi

Xem `docs/qa/centralized-audit/wp12-05-files-changed.md`.

## 9. Rủi ro còn lại

- Relay chưa được kiểm thử với Kafka thật (chỉ fake sender); mặc định tắt.
- Chưa có bằng chứng tải/độ trễ cho overhead ghi ledger trong luồng check-in.
- Phụ thuộc hợp nhất với audit-service ở integration checkpoint.
