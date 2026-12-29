# Readiness Register (BATCH-13)

Cập nhật: 2026-12-17 · CM-01. Rà soát **chỉ đọc mã** (không chạy backend, không gọi API có token). Mọi mục là mức mã: **CODE_REVIEWED**, chưa **VERIFIED** runtime.

## R2 — Ma trận quyền ticketing-platform (CODE_REVIEWED)

Nguồn: `shared/config/SecurityConfig.java` (cuối chuỗi: `anyRequest().permitAll()`) + kiểm tra theo sự kiện qua `ManagementAccess`/`EventAccessPort`.

| Nhóm route | Quy tắc cấu hình | Kiểm tra thêm trong mã | Nhận xét |
|---|---|---|---|
| `/api/admin/payments/**`, `POST /api/payment/requests/*/refund`, `/api/checkin/offline/designations/**` | ADMIN | — | Khớp DEC (audit/payments ADMIN) |
| `POST/PATCH /api/event`, `…/ticket-types`, `GET …/tickets`, `PATCH /api/ticket/*/status`, `/api/manage/**`, `/api/checkin/devices*`, `/api/checkin/events/*/{stats,timeline,records,analytics}` | ADMIN hoặc ORGANIZER | Coupon, Event, Guest, Ticket, TicketType, Dashboard, Device, History, Notification, Analytics, Report gọi `ManagementAccess`/`EventAccessPort` | Organizer bị giới hạn theo sự kiện của mình (cần test runtime, R4) |
| `/api/my/**`, reservations, ticket GET/resend/transfer, waitlist, `payment/requests` POST/GET, `capabilities`, `vnpay/sync` | authenticated | Sở hữu kiểm trong use case ("không phải của bạn" = not-found) | OK mức mã |
| `GET /api/event`, `/api/event/{id}`, `…/ticket-types` GET, `…/quote`, `/api/event-images/{id}`, `/.well-known/jwks.json`, `vnpay/ipn` | công khai (permitAll mặc định) | — | Hợp lý cho Public Website |
| `POST /api/checkin`, `/batch`, `/checkin/offline/{sync,authority,lease,bundle}`, `/checkin/device/{session,records}` | công khai ở lớp HTTP | Xác thực bằng `X-Device-Key` | Cần xác nhận mỗi endpoint thật sự từ chối khi thiếu/sai key (test hiện có? — xem R4/T-03) |
| `POST /api/event/{id}/views` | công khai | chỉ đếm sự kiện PUBLISHED & chưa kết thúc; `viewId` tùy chọn | Xem OBS-02 |
| `/internal/audit-source/**` | permitAll ở lớp HTTP | Header `X-Audit-Reconciliation-Credential` so sánh thời gian hằng, ≥32 ký tự, mặc định tắt (401); `frontend/nginx.conf` chặn `^~ /internal/` | OK (phòng thủ nhiều lớp) |

**Rủi ro cấu trúc (OBS-01):** `anyRequest().permitAll()` là mặc định mở — route mới không có matcher sẽ công khai. Hiện chưa thấy route nhạy cảm bị bỏ sót (đã đối chiếu 20 controller). Khuyến nghị (OPTIONAL_ENHANCEMENT, Stage D): thêm test kiểm "mọi route ngoài danh sách công khai đã biết đều yêu cầu xác thực". Không đổi hành vi hiện tại.

## R5 — Inventory Development Upgrade V27–V29 (CODE_REVIEWED)

| Migration | Nội dung | Rủi ro dữ liệu | Ghi chú |
|---|---|---|---|
| V27 `notification_deliveries` | CREATE TABLE + 3 index | Không (bảng mới, additive) | Có `recipient_email` (PII) và `payload` chứa token một lần cho email identity đến khi trạng thái cuối (payload bị xóa). **Chưa thấy chính sách lưu giữ/xóa dòng** → OBS-03 |
| V28 `guest_invite_requests` | CREATE TABLE, PK (event_id, idempotency_key) | Không | FK → events |
| V29 `event_view_log` | CREATE TABLE + index | Không | FK → events; không PII |

Cả ba chỉ `CREATE`, không `ALTER/DROP/UPDATE` dữ liệu hiện có → rollback ứng dụng về b08 an toàn về schema (bảng thừa không ảnh hưởng b08); backup trước nâng cấp vẫn bắt buộc theo deployment control. Điều kiện còn thiếu cho Dev Upgrade: build image mới, kiểm thử mục tiêu B09–B11, đồng bộ identity (emit token cho email) và audit-contract allowlist (đã sửa trong working tree). V30 vẫn chưa cấp.

## Quan sát (chưa là gap chính thức — cần xác nhận trước khi cấp GAP-ID)

| ID | Phân loại đề xuất | Nội dung | Hành động |
|---|---|---|---|
| OBS-01 | OPTIONAL_ENHANCEMENT | Mặc định `permitAll` | Test bảo vệ route (Stage D) |
| OBS-02 | DATA_INTEGRITY (thấp) | `views` không có `viewId` (client cũ) hoặc `viewId` ngẫu nhiên mới mỗi lần vẫn tăng bộ đếm, không giới hạn tốc độ → số lượt xem có thể bị thổi phồng | Xác nhận FE luôn gửi `viewId`; cân nhắc rate-limit ở NGINX (Stage D); không đổi BA |
| OBS-03 | BUSINESS_DECISION_REQUIRED (nhẹ) | Chưa có retention cho `notification_deliveries` (PII email) | Hỏi Owner: thời hạn lưu; việc dọn là migration/job mới (V30+) |

## Chưa thực hiện
R1 (DTO↔docs field-level, GAP-12/13), R3 (Kafka/outbox/consumer trùng), R4 (runtime có token — BLOCKED tài khoản thử), R6 (WP-BE).


## R1 — DTO/docs (CODE_REVIEWED, WP-R1R3, 2026-12-17)

Phạm vi: so `*Controller` + record DTO (`catalog|checkin|payment|notification|reporting/web`, `identity/web`) với `docs/api/README.md`, `ticketing-platform.md`, `identily-service.md`. Chỉ đọc; không sửa docs/mã. Đã quét tự động mọi tên trường record DTO trong `web/`/`dto/` với văn bản tài liệu, đối chiếu thủ công các controller offline/check-in/identity.

**Kết luận GAP-12:** `docs/api/README.md` hiện đã khớp mọi `@*Mapping` (không còn `/api/auth`, `/api/events`), trừ 2 route offline ghi ở OBS-04. Không có lệch tên trường ở DTO catalog/payment/notification/reporting/identity ngoài các mục dưới (notification status, analytics, report, guests, views, device, stats khớp). **GAP-13:** phần DTO offline/designation chưa hề có trong tài liệu (OBS-04); analytics/notification đã có và khớp.

| ID | Phân loại | Phát hiện (bằng chứng) | Đề xuất |
|---|---|---|---|
| OBS-04 | DOC_GAP (cốt lõi GAP-13) | `docs/api/ticketing-platform.md` có **0** lần nhắc `offline/`, `device/session`, `device/records`. Thiếu: `POST /api/checkin/offline/{sync,authority,lease,bundle}` (`OfflineSyncController.java:36-68`: `SyncRequest{batchId,designationId,authorityEpoch,closing,items[{idempotencyKey,seq,kind,localDecision,localReason,qrPayload,clientCheckinAt}]}` ≤500, `AuthorityRef`, `BundleResponse{bundle,snapshotVersion,notAfter}`; response `OfflineSyncService.java:64-70` `Result{batchId,serverReceivedAt,items[{idempotencyKey,seq,status,outcome,error}],watermark,gaps,authority{state,epoch,leaseNotAfter},closeCandidate}`, `Lease{state,epoch,leaseNotAfter,serverTime,leaseGranted,reason}`); `…/designations` (`OfflineAuthorityController.java:36-105`: `DesignateRequest{eventId,deviceId}`→201 `Designation`, `activate`→`{snapshot{snapshotId,version,deniedCount,denyDigest},pinnedBundleKeys}`, `close{evidenceKind,evidenceRef≤200}`, `recovery-import` ≤500, `GET /bundle-keys`, `GET /{id}/review`); `GET /api/checkin/device/session`, `/device/records?limit`, `/events/{id}/records?outcome&deviceId&from&to&page&size` (`CheckinHistoryController.java:39-63`). README thiếu 2 route: `…/designations/bundle-keys`, `…/{id}/review`. Mã lỗi/HTTP chưa có tài liệu: `OFFLINE_GATE_DISABLED` 503, `OFFLINE_DESIGNATION_NOT_FOUND` 404, `OFFLINE_EVIDENCE_REQUIRED` 400, `OFFLINE_EVENT/DEVICE_NOT_ELIGIBLE` 422, authority khác 409; sync: `DEVICE_NOT_FOUND` 401, `DEVICE_REVOKED`/`AUTHORITY_NOT_ACTIVE` 403, `BATCH_CONFLICT` 409, `OFFLINE_BUNDLE_NOT_CONFIGURED` 503, còn lại `OFFLINE_BAD_REQUEST` 400 (`GlobalExceptionHandler.java:74-101`). `device/session`/`device/records` trả **401 `DEVICE_NOT_AUTHORIZED`** (`CheckinHistoryController.java:77`) — khác quy ước "200+outcome" của `/api/checkin`. | Viết mục "Offline check-in" trong `ticketing-platform.md` (tham chiếu `docs/qa/batch-08/sync-contract-v2-frozen.json` làm nguồn); thêm 2 route vào README. Chặn FE/mobile ORGANIZER/CHECKIN dùng DTO offline cho tới khi có. |
| OBS-05 | DOC_GAP | `CheckinResultResponse` (`checkin/web/dto/CheckinResultResponse.java:8-9`) có 11 trường; tài liệu chỉ nêu 5 (`ticketId,outcome,detail,serverReceivedAt,entryNo`). Thiếu: `idempotencyKey, eventName, holderName, ticketTypeName, firstCheckinAt, error` (`error` = lỗi từng phần tử trong `/batch`). | Bổ sung vào mục `POST /api/checkin` và `/batch`; ghi rõ trường nullable. |
| OBS-06 | DOC_GAP + cần xác nhận (có thể API_GAP) | (a) Bảng Outcome thiếu `EVENT_CANCELLED`, `EVENT_NOT_ACTIVE` (`CheckinOutcome.java`, B07 D-B07-02); client scanner phải xử lý. (b) Tài liệu nói check-in "không dùng 401/409", nhưng cùng `idempotencyKey` khác nội dung → **409 `CHECKIN_REQUEST_CONFLICT`** (`GlobalExceptionHandler.java:67-72`). (c) `stats.invalidCount` chỉ cộng 4 outcome (`GetCheckinStatsApplicationService.java:37-40`) → hai outcome mới không vào nhóm nào của `stats`; không biết có chủ ý (analytics có nhóm `rejectedAttempts` riêng). | (a)(b) sửa docs. (c) hỏi BE/BA: tổng stats có phải phủ mọi outcome không; nếu có → API_GAP nhỏ. |
| OBS-07 | DOC_GAP (cao với người đọc mới) | `docs/architecture.md:75-93` liệt kê sự kiện không tồn tại (`UserRegistered`, `TicketPurchased`, `PaymentCompleted`, `TicketCheckedIn`) và `POST /api/tickets/purchase`; `ticketing-platform.md:301` liên kết `architecture.md#giao-tiếp-giữa-các-module-kafka--outbox` — **mục này không tồn tại**. Tên topic thật: `ticket-reserved, ticket-issued, ticket-voided, ticket-resend-requested, payment-completed, payment-failed, payment-refunded, waitlist-offered, email-verification-requested, password-reset-requested` (`docker/kafka/provision.sh:39-41`; bảng ở `ticketing-platform.md:303-313` khớp). | Sửa `architecture.md` (ngoài quyền WP này); nguồn sự thật tạm: `ticketing-platform.md` §Kafka. |
| OBS-08 | DOC_GAP | `identily-service.md` §Kafka ghi payload `{eventId,email,fullName,token}` + "token thô"; mã thật phát `tokenCiphertext` (AES-GCM), `token=null` (`EmailVerificationRequestedEvent.java`, `ticketing-platform.md:313` đúng). Javadoc DTO cũng còn mô tả cũ. README §Xác thực nói lỗi `{timestamp,status,error,message,code?}` nhưng identity trả `{message, details[]}` (`identity/web/error/ErrorResponse.java`); `AdminUserController.java:49-50`: size bị chặn ≤100, sắp xếp cố định theo `email` — tài liệu không nêu. | Sửa 3 điểm trong identily-service.md/README. FE: nhánh lỗi identity theo `message/details`, ticketing theo `code`. |
| OBS-09 | DOC_GAP (thấp) | Trường DTO không có trong tài liệu: `CouponResponse.redeemedCount`; `PaymentCapabilitiesResponse.freeOrdersSupported` (FE cần cho luồng FREE/MOCK); `AdminPaymentResponse`: `providerEnvironment, providerTxnNo, nextQueryAt, lastQueryAt, unresolvedSince, queryAttempts, lastQueryOutcome, refundKind, refundReason, refundRequestedBy, refundRequestedAt, refundedAt`; `CaseDetail.financialCase`. 429 từ `RateLimitFilter` có `code: "RATE_LIMITED"` + `Retry-After` (`RateLimitFilter.java:110`) chưa ghi. Các mã `ACTIVE_RESERVATION_LIMIT/SOLD_OUT/EMAIL_NOT_VERIFIED/ALREADY_EXISTS` chỉ là lý do audit (`AuditRefusals.java`), **không** phải `code` HTTP — đừng để FE phân nhánh theo chúng. | Bổ sung bảng trường; ghi rõ danh sách `code` HTTP ổn định. |

Đếm R1: DOC_GAP 6 (OBS-04..09), trong đó 1 cần xác nhận có thể là API_GAP (OBS-06c); BACKEND_DEFECT 0; mismatch tên trường giữa DTO↔docs ở phần đã tài liệu hóa: 0.

## R3 — Kafka/outbox (CODE_REVIEWED, WP-R1R3, 2026-12-17)

### Bảng producer / consumer

| Service | Vai trò | Topic | Group-id | Nguồn |
|---|---|---|---|---|
| identity-service | Producer (outbox → relay `@Scheduled(fixedDelay=2000)`, `FOR UPDATE SKIP LOCKED`, batch 100) | `email-verification-requested`, `password-reset-requested` | — (không consume) | `OutboxRelayPublisher.java:37`, `SpringDataOutboxEventJpaRepository.java:16` |
| identity-service | Producer audit (tắt mặc định `audit.relay.enabled=false`; Compose bật) | `audit.events.identity.v1` | — | `AuditRelayConfiguration.java:71` (poll 1500 ms, lease 60 s) |
| ticketing-platform | Producer (outbox dùng chung, cùng cơ chế SKIP LOCKED) | `ticket-reserved`, `ticket-issued`, `ticket-voided`, `ticket-resend-requested`, `payment-completed`, `payment-failed`, `payment-refunded`, `waitlist-offered` | — | `shared/.../OutboxRelayPublisher.java:36`; dọn outbox: `OutboxCleanupJob.java:29` (1 giờ, giữ 7 ngày) |
| ticketing-platform | Producer audit (mặc định tắt; Compose bật) | `audit.events.ticketing.v1` | — | `shared/.../audit/relay/AuditRelayConfiguration.java:71` |
| ticketing-platform / catalog | Consumer | `payment-completed`, `payment-failed`, `payment-refunded` | `ticketing-platform-catalog` | `PaymentEventListener.java:32,37,43` |
| ticketing-platform / checkin | Consumer | `ticket-voided` | `ticketing-platform-checkin` | `VoidedTicketCacheListener.java:20` |
| ticketing-platform / notification | Consumer | `ticket-issued`, `ticket-voided`, `waitlist-offered`, `ticket-resend-requested`, `email-verification-requested`, `password-reset-requested` | `ticketing-platform-notification` | `TicketEventListener.java:22-42`, `UserEventListener.java:24,31` |
| ticketing-platform | Lỗi consumer → DLT `<topic>.DLT` (cùng partition) | `*.DLT` | — | `KafkaConsumerConfig.java:48` |
| audit-service | Consumer (tắt mặc định `AUDIT_INGEST_ENABLED=false`; Compose bật) | `audit.events.identity.v1`, `audit.events.ticketing.v1`; DLT ghi `audit.events.dlt.v1` | `audit-service-ingest` (cấu hình được: `AUDIT_INGEST_GROUP_ID`) | `IngestionConsumer.java:60`, `IngestionProperties.java:16` |

`ticket-reserved` được phát nhưng **không có consumer** trong mã (chỉ tồn tại như sự kiện công bố). Provision/ACL: `docker/kafka/provision.sh` (mọi topic nghiệp vụ 1 partition, `*.DLT` kèm theo; ACL ticketing-platform cho nhóm prefix `ticketing-platform-`, audit-service chỉ nhóm `audit-service-ingest`; auto-create topic TẮT).

### @Scheduled / worker

| Job | Chu kỳ | Bật/tắt bằng property? | Khóa phân tán |
|---|---|---|---|
| Outbox relay (identity, ticketing) | 2 s | **không** | `SKIP LOCKED` (an toàn khi dùng chung DB) |
| `ExpireReservationsJob` (2 job, 60 s) | 60 s | **không** | khóa hàng DB (`ReservationExpiryService`) |
| `WaitlistPromotionJob` | 30 s | **không** | khóa hàng (SpringDataWaitlist `FOR UPDATE`) |
| `OutboxCleanupJob`, `EventImageService` cleanup | 1 h / 10 min | **không** | xóa idempotent |
| `PaymentReconciliationJob` | 60 s | chỉ khi VNPay bật (`ConditionalOnExpression`); MOCK-only → không chạy | — |
| `NotificationDeliveryWorker` | 5 s | `NOTIFICATION_WORKER_ENABLED` (mặc định true) | lease 120 s theo hàng |
| Audit relay (2 service) | 1,5 s | `AUDIT_RELAY_ENABLED` (mặc định false) | `SKIP LOCKED` + lease 60 s |
| Audit `Reconciler` | PT5M | `AUDIT_RECONCILE_ENABLED` (mặc định false) | lease DB `reconcile:<source>` |
| `AnonymousDenialBudget` flush (identity) | 15 s | **không** | — |

### Phát hiện

| ID | Phân loại | Phát hiện | Đề xuất |
|---|---|---|---|
| OBS-10 | BACKEND_DEFECT (rủi ro vận hành Hybrid; mức cao) | Group-id **cố định trong annotation** (`@KafkaListener(groupId = "ticketing-platform-catalog|checkin|notification")`) — không cấu hình được, ngược với audit-service. Khi ticketing-platform chạy local trỏ cùng broker với bản Docker, hai instance **cùng nhóm**; topic nghiệp vụ chỉ **1 partition** nên chỉ một instance nhận tin, theo rebalance ngẫu nhiên. Nếu DB local khác Docker: `payment-completed` bị local nuốt (không có đặt chỗ) → đặt chỗ Docker không bao giờ xác nhận; `ticket-issued/voided` thất lạc → mất email và cache void; tin lỗi đẩy sang `*.DLT`. Nếu dùng chung DB: xử lý trùng/đua nhau (an toàn một phần nhờ idempotency, chưa kiểm chứng). | Quy tắc Hybrid cho Dev: local **không** trỏ vào Kafka của Docker; dùng broker cô lập (đúng DEC-C01/GAP-14) hoặc dừng container ticketing-platform khi chạy local. Đề xuất cho TL: cho phép đặt `group-id` qua property (đổi mã, cần phê duyệt vì nằm trong hợp đồng consumer/ACL prefix `ticketing-platform-`). |
| OBS-11 | BACKEND_DEFECT (thấp–trung) | Scheduler lõi (outbox relay, hết hạn đặt chỗ, waitlist, cleanup, identity relay) **không có cờ tắt**. Local + Docker cùng DB: relay an toàn (SKIP LOCKED), nhưng hai bộ hết hạn/waitlist chạy song song (chỉ dựa khóa hàng). Local khác DB mà cùng broker: outbox local phát lên topic chung và consumer Docker đọc tin của dữ liệu không thuộc DB Docker (xem OBS-10). | Đề xuất cờ `scheduling.enabled`/profile `local-no-jobs` (cần phê duyệt; không làm trong WP này). Tạm thời: Hybrid chỉ với DB + Kafka cô lập. |
| OBS-12 | BACKEND_DEFECT (trung) | Token email xác minh/đặt lại mật khẩu được niêm bằng `NOTIFICATION_TOKEN_KEY`. Identity local với khóa khác khóa của ticketing-platform Docker (và ngược lại) → consumer không giải mã được → thông báo hỏng/`DLT`/`FAILED`. Giá trị mặc định rỗng khiến service từ chối khởi động (đã ghi trong `.env.example`). | Hybrid phải dùng **cùng** `NOTIFICATION_TOKEN_KEY(_ID)` với Docker hoặc broker cô lập; ghi vào runbook. |
| OBS-13 | OPERATIONAL_RISK (thông tin) | Local mặc định `spring.kafka.bootstrap-servers=localhost:9092` **không SASL**, trong khi broker Docker bắt buộc SCRAM + ACL, auto-create tắt (`provision.sh`, `docker-compose.yml:244-256`). Chạy local không chỉnh sẽ bị từ chối kết nối (an toàn, nhưng log lỗi liên tục từ relay/consumer). Audit local: `AUDIT_RELAY_ENABLED`/`AUDIT_INGEST_ENABLED` mặc định false → không tranh nhóm `audit-service-ingest`; **nếu bật audit-service local song song bản Docker thì hai consumer cùng nhóm `audit-service-ingest`** (3 partition → chia partition; lease reconcile DB bảo vệ reconcile nhưng ingest bị chia đôi). | Không bật `AUDIT_*` local khi Docker đang chạy; đặt `AUDIT_INGEST_GROUP_ID` riêng nếu buộc phải. |
| OBS-14 | DOC_GAP | Drift tên sự kiện: `docs/architecture.md` (xem OBS-07) và `identily-service.md` payload (OBS-08). Tên topic trong mã = provision.sh = bảng `ticketing-platform.md` → **không lệch**. Không thấy topic trong mã mà thiếu trong `provision.sh` (đã đối chiếu `kafka.topic.*` + `waitlist-offered`/`payment-refunded`, được khai báo cuối `application.properties`). | Chỉ sửa tài liệu. |

Đếm R3: BACKEND_DEFECT 3 (OBS-10..12), OPERATIONAL_RISK 1 (OBS-13), DOC_GAP 1 (OBS-14, trùng OBS-07/08). Cần quyết định Owner/TL: (1) cho phép đổi mã để `groupId` cấu hình được và thêm cờ tắt scheduler (đụng hợp đồng consumer/ACL); (2) chốt quy tắc Hybrid: broker + DB cô lập hay dừng container tương ứng.
