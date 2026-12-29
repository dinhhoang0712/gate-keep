# BATCH-10 — Phân tích hiện trạng (Phase 01)

Nguồn BA: `docs/ba/03-SRS.md` (FR-GST-01, FR-NTF-01, FR-NTF-02, NFR-07), `04-Business-Rules.md` (BRule-007/018/027),
`06-Acceptance.md` (US-GST-01, US-NTF-01, US-NTF-02), `20-Policy-Decisions.md` (PD-03, PD-15, PD-17).

## 1. Phạm vi BA thực tế của Guest Ticket
BA chỉ định nghĩa **một** chức năng: phát hành vé khách mời 1..200, all-or-none, giá 0, response không QR (FR-GST-01).
BA **không** định nghĩa danh sách khách mời riêng, tài khoản/xác thực khách, hay API void riêng cho khách. Resend/void là
chức năng vé chung (BATCH-06) áp dụng cho `source=GUEST`. ⇒ không bổ sung nghiệp vụ ngoài BA (xem DR-01).

## 2. Phân loại hiện trạng

| Hạng mục | Trạng thái | Căn cứ (code) | Ghi chú |
|---|---|---|---|
| AC-GST-01-01..06 (invite, quota, >200, cancelled, waitlist priority, field invalid) | IMPLEMENTED_UNVERIFIED (chưa chạy lại trong B10) | `GuestController`, `InviteGuestsApplicationService` (lock event FOR SHARE → ticket type FOR UPDATE, all-or-none, audit cùng tx) | Có test: `InviteGuestsApplicationServiceTest`, `Batch04ClosureIT`, `Batch04ConcurrencyMatrixIT`, `Canonical*IT`. Cần chạy mục tiêu để chuyển thành VERIFIED |
| Guest idempotency khi client retry | PARTIALLY_IMPLEMENTED | Không có idempotency key; retry cùng danh sách tạo vé trùng email | Cần DR-02 (hợp đồng API) |
| Guest + Resend/Void/Transfer | IMPLEMENTED_UNVERIFIED | `ResendTicketApplicationService`, `VoidTicketApplicationService` (audit TICKET_RESENT/…) | Kiểm tra bằng test mục tiêu `source=GUEST` |
| Guest + admission (QR RS256, online/offline) | IMPLEMENTED_UNVERIFIED | Dùng chung `TicketQrClaims`/signer; ticket `ISSUED` | Cần test chéo B07/B08 với vé GUEST |
| Audit GUESTS_INVITED, TICKET_ISSUED, DENIED qua `AuditRefusals` | IMPLEMENTED_UNVERIFIED | Không có PII trong audit (đã ghi chú trong code) | Không thêm action mới |
| FE phát vé mời (`Guests` tab) | IMPLEMENTED_UNVERIFIED | `ManagementTabs.jsx:52`, `manageEventService.inviteGuests` | Không có xem trạng thái email |
| FR-NTF-01 email ticket issued/resend | PARTIALLY_IMPLEMENTED | `TicketNotificationApplicationService.handleTicketIssued`, bảng `ticket_email_deliveries(event_id)` | Dedup có; **không** có trạng thái durable (PENDING/SENT/FAILED), **không** có retry 1/5/15 phút |
| FR-NTF-01 email void / waitlist offer | **DEFECTIVE** | `handleTicketVoided`, `handleWaitlistOffered` nuốt exception | SMTP lỗi ⇒ mất thông báo vĩnh viễn, không retry, không DLT (vi phạm BRule-027, NFR-07 "no silent loss") |
| FR-NTF-01 verify/reset (identity) | IMPLEMENTED_UNVERIFIED | `UserEventListener` | Ownership giữ nguyên, không đổi |
| Kafka retry/DLT | PARTIALLY_IMPLEMENTED | `KafkaConsumerConfig`: backoff 1s→10s, tổng 30s rồi `.DLT` | Khác BA (1/5/15 phút); sau DLT không có consumer ⇒ không tự phục hồi |
| FR-NTF-02 thông báo hủy sự kiện | **MISSING** | `EventApplicationService` chỉ gọi `cancellationObligations.openObligationsForCancelledEvent`; không phát event thông báo | Cần topic/event mới hoặc cơ chế khác (DR-04) |
| Hiển thị trạng thái delivery cho UI | **MISSING** | Không có bảng trạng thái, không API | AC-NTF-02-02 "UI thấy status" (DR-03) |
| Dedup recipient+event+type (NTF-02) | MISSING | — | Phụ thuộc DR-03 |
| Log hygiene | DEFECTIVE (nhỏ) | `TicketEventListener` và service log `email=` plaintext | PD-15: tối thiểu hóa PII trong log; sửa được trong module notification, không đổi contract |
| Giới hạn crash giữa "SMTP accept" và commit claim | IMPLEMENTED (giới hạn chưa tài liệu hóa) | claim INSERT trong tx → send → commit | Crash sau SMTP accept ⇒ redelivery gửi lần 2 (at-least-once). Phải ghi rõ, không tuyên bố exactly-once |
| Bundle / Waitlist notification | PENDING_INTEGRATION | `WaitlistOfferedEvent` có; bundle email nhiều vé chưa có | Phụ thuộc baseline B09 (Phase 07) |

## 3. Notification Event Inventory (từ source)
| Topic (property) | Producer | Consumer (group `ticketing-platform-notification`) | Hành vi lỗi hiện tại |
|---|---|---|---|
| ticket-issued | outbox: Invite/Issue services | `onTicketIssued` → `handleTicketIssued` (claim + QR inline) | throw ⇒ Kafka retry 30s ⇒ DLT |
| ticket-resend-requested | `ResendTicketApplicationService` (outbox) | `onTicketResendRequested` → `handleTicketIssued` | như trên; eventId riêng ⇒ resend hợp lệ |
| ticket-voided | Void/Refund/Transfer services | `onTicketVoided` | **nuốt lỗi** |
| waitlist-offered | Waitlist (B09) | `onWaitlistOffered` | **nuốt lỗi** |
| email-verification-requested / password-reset-requested | identity-service | `UserEventListener` | theo `UserNotificationApplicationService` (chưa rà chi tiết, ngoài phạm vi sửa) |
| (không có) event-cancelled | — | — | FR-NTF-02 chưa có đường thông báo |

## 4. Traceability tóm tắt
FR-GST-01 → AC-GST-01-01..06 → `GuestController`/`InviteGuestsApplicationService` → test liệt kê ở §2 (chưa chạy trong B10).
FR-NTF-01 → AC-NTF-01-01..03 → `TicketNotificationApplicationService`, `TicketEmailDeliveryAdapter`, V12 → `TicketEmailDeliveryIntegrationTest`, `TicketEmailKafkaIT` (chỉ phủ ticket-issued; 01-02/01-03 chỉ phủ một phần vì không có trạng thái/retry theo BA).
FR-NTF-02 → AC-NTF-02-01..03 → **chưa có code**, chưa có test.
