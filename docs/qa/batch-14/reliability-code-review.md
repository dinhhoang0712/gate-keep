# WP14-05: Rà soát độ tin cậy event-driven (đọc tĩnh)

Phạm vi: branch `feat/batch-14-hardening`, HEAD `2dcaea9`. Chỉ đọc mã: **không chạy** Docker, Maven, npm hay test nào. Mọi khẳng định về hành vi khi có lỗi là suy luận từ mã và cấu hình, cần xác nhận bằng fault injection (mục 6). Không đọc file `.env`.

Đường dẫn viết tắt: `TP` = `backend/ticketing-platform/src/main/java/com/ticketing`, `ID` = `backend/identity-service/src/main/java/com/ticketing/identity`, `AS` = `backend/audit-service/src/main/java/com/ticketing/audit`.

## 1. Kết luận chính

| Câu hỏi | Trả lời | Bằng chứng |
|---|---|---|
| Business outbox relay có giữ DB connection/row lock khi publish? | **Có**, cả hai service. Một transaction bao toàn batch 100 dòng `FOR UPDATE SKIP LOCKED` và các lệnh `send().get()`. | `TP/shared/infrastructure/messaging/OutboxRelayPublisher.java:39-58`, `ID/infrastructure/messaging/OutboxRelayPublisher.java:37-46`, `SpringDataOutboxEventJpaRepository.java` (TP:20, ID:16) |
| Audit relay có giữ không? | **Không**. Claim ngắn rồi commit, gửi ngoài transaction, ack/fail bằng `claim_token`; có `assertNoTransaction()`. | `TP/shared/infrastructure/audit/relay/AuditRelay.java:45-129,144-148`; bản identity cùng cấu trúc |
| Ingestion / notification worker? | Không giữ khi gọi mạng (Kafka DLT, SMTP). | `AS/ingest/IngestionProcessor.java:98-145`, `TP/notification/application/service/NotificationDeliveryWorker.java:74-126`, `NotificationDeliveryJdbcAdapter.java:71-91` |
| Delivery guarantee | **At-least-once**, không exactly-once. Hiệu ứng được khử trùng ở consumer: `dedup_key` (notification), trạng thái vé/reservation (catalog), upsert (checkin), `event_id` + fingerprint (audit). Email SMTP vẫn có thể gửi hai lần. | xem mục 3 |

Ngoại lệ của at-least-once (có thể mất hoặc kẹt): consumer group mới của ticketing (REL-04), record vào `*.DLT` không có replay (REL-03).

Không có finding P0.

## Cập nhật sau remediation (2026-12-18)
- **REL-01: giảm nhẹ, chưa sửa triệt để.** Relay dừng batch khi Kafka không phản hồi, `max.block.ms=5s`, ticketing gửi pipeline. Vẫn giữ transaction khi publish; sửa hẳn cần claim/lease (migration mới, chờ duyệt).
- **REL-02: đã sửa.** `spring.task.scheduling.pool.size=4`.
- **Fault injection đã chạy** (`scripts/perf/fault-injection.mjs`, stack cô lập): Kafka dừng trong lúc mua → 40/40 đơn mua được, API chậm nhất 68 ms, 80 sự kiện chờ, phát đủ sau 11 giây khi bật lại; `SIGKILL` ticketing khi 104/120 vé chưa phát → phát đủ 120/120 sau 35 giây. Cả hai không phát trùng; audit nguồn = trung tâm (81.077).

## 2. Findings

Trạng thái chung: **OPEN**, chưa tái hiện.

### REL-01 (P1): Business relay giữ transaction và row lock trong lúc publish
- **Bằng chứng:** như bảng mục 1. `SEND_TIMEOUT_SECONDS = 5` (TP:33) chỉ giới hạn `get()`; `send()` còn có thể block tới `max.block.ms` (mặc định 60s, không được cấu hình) khi chưa có metadata. Vòng lặp không dừng sau lỗi đầu tiên (TP:48-50, 60-62).
- **Hệ quả (suy luận):** Kafka down thì một pass giữ 1 connection + tối đa 100 row lock khoảng 500s (timeout ở `get()`) đến 100 phút (block ở `send()`). Crash hoặc commit lỗi giữa chừng làm **cả batch** được gửi lại. Record đã timeout vẫn có thể được producer gửi sau đó (`delivery.timeout.ms`), tạo bản trùng. Dòng lỗi bị bỏ qua và dòng sau vẫn gửi, nên thứ tự theo aggregate không được bảo đảm.
- **Root cause:** network I/O nằm trong `@Transactional`; không có claim/lease, backoff, attempts.
- **Đề xuất:** áp dụng lại mẫu claim/lease/fence của `AuditRelay` (cần migration mới thêm cột claim/attempts/next_attempt_at; đây là thay đổi shared contract, phải duyệt trước). Giảm thiểu ngay không đổi schema: `break` khi gặp lỗi Kafka, đặt `max.block.ms`/`delivery.timeout.ms` thấp, giảm batch size.
- **Kiểm chứng:** dừng broker, tạo >100 dòng outbox; đo `pg_stat_activity.xact_start`, `pg_locks`, thời lượng một pass. Sau khi sửa: không có transaction mở trong lúc gửi.

### REL-02 (P1): Một scheduler thread dùng chung, Kafka down làm đứng các job nghiệp vụ
- **Bằng chứng:** `TP/shared/config/SchedulingConfig.java:12-15` tạo `taskScheduler` từ builder; không có `spring.task.scheduling.pool.size` trong properties hay compose, nên pool = 1. Dùng chung: outbox relay (`OutboxRelayPublisher.java:39`), expiry (`ExpireReservationsJob.java:48`), waitlist, image cleanup, outbox cleanup, notification worker (`NotificationDeliveryWorker.java:68`), audit relay (`AuditRelayConfiguration.java:71`, bật trong `docker-compose.yml:41`). Chỉ catalog recovery và VNPay có scheduler riêng. Identity cũng không cấu hình pool (outbox relay, audit relay, `AnonymousDenialBudget`).
- **Hệ quả (suy luận):** Kafka down thì relay chiếm thread (REL-01; audit relay thêm tối đa khoảng 100 x 10s `max.block`, `AuditRelayConfiguration.java:39,48`), vé giữ chỗ hết hạn không được nhả, email dừng dù SMTP bình thường.
- **Root cause:** job có I/O dài và job nghiệp vụ dùng chung một thread.
- **Đề xuất:** scheduler riêng cho các relay (theo mẫu `catalogRecoveryScheduler`) hoặc tăng `spring.task.scheduling.pool.size`; kết hợp giới hạn thời gian mỗi pass.
- **Kiểm chứng:** dừng broker, tạo reservation quá hạn và một delivery PENDING; đo độ trễ `expireStaleReservations` và worker.

### REL-03 (P2): Business DLT không có consumer, replay hay cảnh báo
- **Bằng chứng:** `TP/shared/config/KafkaConsumerConfig.java:35-56` (backoff tổng 30s rồi `<topic>.DLT`); `docker/kafka/provision.sh` tạo DLT với retention 7 ngày; không có mã nào đọc các DLT này.
- **Hệ quả:** DB lỗi quá khoảng 30s đẩy record hợp lệ vào DLT. `payment-completed`/`refunded` được `reconcileTicketState` cứu (`ExpireReservationsJob.java:84-110`), còn email ticket/waitlist/account và `VoidedTicketCache` không có đường tự phục hồi và mất sau 7 ngày.
- **Root cause:** không phân biệt lỗi tạm thời và poison; thiếu quy trình vận hành.
- **Đề xuất:** metric/alert cho DLT, công cụ redrive; backoff dài hơn hoặc không giới hạn cho `DataAccessException`.
- **Kiểm chứng:** dừng PostgreSQL 60s khi có record đang consume; kiểm tra DLT và `notification_deliveries`.

### REL-04 (P2): Consumer ticketing dùng `auto.offset.reset` mặc định (`latest`)
- **Bằng chứng:** `backend/ticketing-platform/src/main/resources/application.properties:44-70` không đặt `spring.kafka.consumer.auto-offset-reset`; compose không override. Audit consumer đặt `earliest` (`AS/ingest/IngestionConsumer.java:62`).
- **Hệ quả:** group mới, group đổi tên qua env, hoặc offset đã hết hạn thì record phát trong thời gian đó bị bỏ qua im lặng.
- **Đề xuất:** `earliest` (notification đã dedup; kiểm tra tác động replay trước). Đây là thay đổi cấu hình cần duyệt.
- **Kiểm chứng:** publish trước khi khởi động consumer với group mới.

### REL-05 (P2): Không có đường resolve ingestion failure, event `IN_DLT` không replay được
- **Bằng chứng:** không mã nào ghi `audit_ingestion_failures.resolved_at` (chỉ đọc: `ReconciliationRepository.java:117`, `AuditQueryRepository.java:157`). `AS/reconcile/Reconciler.java:167-172` phân loại `IN_DLT` khi còn failure mở; `ReplayService` chỉ nhận `MISSING_IN_CENTRAL` (`ReconciliationRepository.java:90`).
- **Hệ quả:** event bị quarantine do lỗi tạm (ví dụ consumer thiếu allowlist mới) kẹt ở `IN_DLT` dù ledger nguồn còn nguyên. Gauge `audit_ingestion_unresolved_failures` chỉ tăng.
- **Đề xuất:** API resolve có self-audit, hoặc cho replay item `IN_DLT` và đóng failure khi INSERTED (cần TL duyệt).
- **Kiểm chứng:** quarantine rồi sửa nguyên nhân, gọi `/api/admin/audit/replay`, mong đợi hiện tại là `NOT_ELIGIBLE`.

### REL-06 (P2): Lease notification ngắn hơn thời gian xử lý batch xấu nhất
- **Bằng chứng:** batch 10, lease 120s (`application.properties:217-218`), gửi tuần tự (`NotificationDeliveryWorker.java:81-87`); timeout SMTP 5/10/10s là cho từng thao tác mạng (`application.properties:120-122`), một email có thể vượt 12s.
- **Hệ quả:** từ 2 instance trở lên, dòng cuối batch bị claim lại khi worker đầu vẫn sẽ gửi, gây email trùng. `markSent` được fence theo `attempts` nhưng không ngăn được việc gửi. Một instance một thread thì không chồng lấn.
- **Đề xuất:** kiểm tra/gia hạn lease ngay trước mỗi lần gửi, hoặc claim ít dòng hơn.
- **Kiểm chứng:** SMTP capture trễ, hai worker, đếm email theo idempotency key.

### REL-07 (P2): Audit relay, lease 60s nhỏ hơn thời gian gửi cả batch
- **Bằng chứng:** batch 100, lease 60s, send timeout 30s (+5s ở `get`) (`AuditRelayConfiguration.java:33-49`), gửi tuần tự, không gia hạn (`AuditRelay.java:49-63`).
- **Hệ quả:** Kafka chậm/down thì nhiều instance claim lại cùng event: publish trùng (ingest hấp thụ), `attempts` và `audit_ledger_ack_lost_total` tăng giả. Không mất dữ liệu.
- **Đề xuất:** dừng pass sau lỗi broker đầu tiên, hoặc giảm batch / gia hạn lease.
- **Kiểm chứng:** làm chậm broker, chạy hai relay, đếm bản trùng trên topic.

### REL-08 (P2): OSIV bật (mặc định) và connection bị giữ qua network call trên request thread
- **Bằng chứng:** không nơi nào đặt `spring.jpa.open-in-view` (identity, ticketing), nên là `true`; mã cũng ghi nhận "open-in-view pins one" (`CheckinDeviceRepositoryAdapter.java:46`). Đọc ảnh công khai: `metadata.find` rồi `storage.get` (`TP/catalog/application/service/EventImageService.java:120-133`, read timeout 10s). VNPay: `OnlinePaymentApplicationService.java:138-163` (sync), `PaymentRefundApplicationService.java:102-121` dùng `NOT_SUPPORTED` nhưng EntityManager của request vẫn có thể giữ connection. Pool Hikari không cấu hình (mặc định 10).
- **Hệ quả (suy luận):** storage/VNPay chậm làm cạn pool. Cần đo để xác nhận connection thực sự bị giữ ở từng đường.
- **Đề xuất:** tắt OSIV sau khi rà lazy loading, chạy test focused; thay đổi rộng, cần duyệt.
- **Kiểm chứng:** object storage trễ 8s, 20 GET ảnh đồng thời, đo `hikaricp.connections.pending`.

### REL-09 (P2): Tăng trưởng không giới hạn
| Bảng | Tình trạng |
|---|---|
| identity `outbox_events` | Không có cleanup job (ticketing có, 7 ngày). Dòng published giữ PII và token đã seal. |
| `notification_deliveries` | Không retention; giữ `recipient_email`. Đồng thời là bảng dedup nên chỉ được xóa sau cửa sổ replay. |
| `audit_source_event`, `audit_delivery_state`, `audit_events`, `audit_ingestion_failures`, `audit_reconciliation_*` | Giữ vĩnh viễn (ledger là chủ ý, D-A08). Chưa có partition/archival. |
| Reconciliation | Mỗi 5 phút duyệt **toàn bộ** ledger nguồn và central (`Reconciler.java:101-131`, `centralCount`), chi phí tăng tuyến tính. |

Đề xuất: cleanup cho identity outbox; quyết định retention cho notification; checkpoint tăng dần hoặc giãn chu kỳ reconcile. Kiểm chứng: seed 1 triệu dòng, `EXPLAIN ANALYZE` và đo thời gian run.

### REL-10 (P2): Business outbox không có metric backlog, không giới hạn attempts
- **Bằng chứng:** không có gauge cho `outbox_events` (audit ledger và notification thì có). Dòng lỗi vĩnh viễn (quá lớn, topic chưa provision) được thử lại mãi; `ORDER BY id LIMIT 100` nghĩa là từ 100 dòng như vậy sẽ chặn hoàn toàn các dòng mới.
- **Đề xuất:** gauge count/oldest age; attempts + park sau ngưỡng (gộp với REL-01).
- **Kiểm chứng:** chèn 100 dòng trỏ topic không tồn tại, rồi 1 dòng hợp lệ.

### REL-11 (P3): Index và câu lệnh phụ
- `deletePublishedBefore` không có index theo `published_at` và xóa một lần không giới hạn batch.
- `NotificationBacklogMetrics` đếm theo `status` mỗi lần scrape; `SENT/PENDING` có partial index, `FAILED/UNKNOWN/SKIPPED` thì không.
- Replay lấy `ORDER BY event_id LIMIT 500`: item `UNRECOVERABLE` không đóng, đủ 500 item sẽ chặn item sau (`ReconciliationRepository.java:84`).
- Các index polling chính đã có: `idx_outbox_events_unpublished`, `idx_audit_delivery_open`, `idx_notification_due`.

## 3. Hành vi theo tình huống

| Tình huống | Business flow | Audit flow |
|---|---|---|
| Kafka down | Dòng ở lại outbox, thử lại mỗi 2s; REL-01, REL-02 | `PENDING`, backoff 1s đến 300s, không bao giờ terminal |
| Producer failure | Log, giữ `published_at` null, không backoff | `fail()` fenced, ghi tên exception |
| Crash giữa publish và mark | Gửi lại cả batch chưa commit | Gửi lại sau khi lease hết hạn (60s) |
| Consumer restart / redelivery | Đọc từ offset đã commit; dedup như mục 1; xem REL-04 | Commit sau khi xử lý bền; insert idempotent |
| Poison message | Lỗi convert vào DLT ngay, lỗi khác sau 30s; DLT đã provision đủ | Quarantine + DLT; DLT/DB lỗi thì pause partition |
| Lỗi không phân loại được | Vào DLT | Giữ partition vô hạn (chủ ý); cần alert lag |
| Backlog | Không metric (REL-10); batch 100 / 2s, gửi tuần tự | Gauge backlog, oldest age, expired lease, high attempts |
| Notification retry | Lần đầu + 1/5/15 phút; PERMANENT dừng ngay; mơ hồ thì `UNKNOWN` | Không áp dụng |
| Worker lease recovery | Claim lại khi `lease_until` hết hạn; quá 4 attempts thì `UNKNOWN`; REL-06 | Claim lại theo `lease_expires_at`, fence bằng `claim_token`; reconcile dùng `audit_leases` |

Batch và timeout: business relay 100 / 2s / 5s; audit relay 100 / 1.5s / 30s / lease 60s; ingestion `max.poll.records` 100, DLT 10s; notification 10 / 5s / lease 120s.

## 4. Test hiện có (chỉ đọc, không chạy)

Loại: **RB** = rollback transaction; **SIM** = mô phỏng trong cùng JVM (stop/close listener, sender giả, sửa lease); **BR** = dừng broker/DB thật bằng container. **Không có test nào kill tiến trình thật** (không thấy `halt`, `destroyForcibly`, kill container của ứng dụng).

| Kịch bản | Test | Loại |
|---|---|---|
| Ghi audit cùng transaction nghiệp vụ | `AuditLedgerIT.successEventCommitsWithTheBusinessTransactionAndRollsBackWithIt` | RB |
| Audit relay không giữ connection; lease reclaim; fencing; backoff | `AuditLedgerIT` (identity), `Wp1205AuditIT.relayClaims...` (ticketing) | SIM |
| Broker outage cho audit relay | `AuditRelayKafkaIT.eventsReachTheBrokerThenSurviveABrokerOutage...` (chỉ identity) | BR |
| Ingest: DB outage, DLT outage, broker outage, fingerprint conflict | `IngestionKafkaIT`, `IngestionProcessorIT` | BR / SIM |
| Consumer "crash" (kể cả sau publish DLT) | `IngestionKafkaIT.consumerCrashAndRestart...`, `crashAfterDltPublication...` | SIM |
| Reconcile/replay/lease | `ReconciliationIT` | SIM |
| Notification dedup, retry 1/5/15, lease, quota, token | `Batch10NotificationIT` (N02-N07, N12, N14, R01-R03) | SIM |
| Kafka redelivery, malformed vào DLT | `TicketEmailKafkaIT` | BR (broker thật, không fault) |
| Catalog redelivery, consumer restart, DLT rồi recovery | `Batch06MessagingIT`, `PaymentRecoveryIT.reconciliationIssuesAPaidReservationAfterKafkaMovesTheEventToDlt` | SIM |
| Outbox cleanup, bật/tắt relay | `ReservationPaymentFlowIT`, `SchedulerFlagsAndConsumerGroupsTest` | SIM |

## 5. Khoảng trống test

1. Business outbox relay (cả hai service): publish thất bại, Kafka down, crash giữa send và commit, `SKIP LOCKED` hai instance, thứ tự. Đây là khoảng trống lớn nhất.
2. Ảnh hưởng của Kafka down lên scheduler và các job khác.
3. Crash tiến trình thật cho mọi relay, worker, consumer.
4. Business consumer khi DB outage (DLT), redrive DLT.
5. `auto.offset.reset` với group mới.
6. Audit relay ticketing với broker thật; lease hết hạn do gửi chậm.
7. Notification: lease hết hạn khi worker gốc còn đang gửi; chết sau SMTP accept trước `markSent`.
8. Pool starvation do OSIV + storage/VNPay chậm.
9. Hiệu năng ở quy mô lớn (backlog, reconcile, cleanup).
10. Identity `OutboxRelayPublisher` không có test trực tiếp; `UserApplicationServiceTest` chỉ mock port ghi outbox.

## 6. Ma trận fault injection (chạy sau, trên môi trường cô lập)

| ID | Tiêm lỗi | Tiêu chí đạt | REL |
|---|---|---|---|
| FI-01 | Dừng broker, 500 dòng outbox | Không transaction/lock dài; expiry và worker vẫn đúng chu kỳ (dự kiến hiện FAIL) | 01, 02 |
| FI-02 | Kill ticketing sau Kafka ack, trước commit | Gửi lại; một email, một lần phát vé | 01 |
| FI-03 | Như FI-02 cho identity | Một delivery cho mỗi `eventId` | 01 |
| FI-04 | Kill giữa audit send và ack | Reclaim sau 60s; central đúng 1 dòng | 07 |
| FI-05 | Broker trễ 10s, hai audit relay | Không mất; đếm bản trùng | 07 |
| FI-06 | Kill ticketing khi listener đang xử lý | Redelivery, không hiệu ứng kép | - |
| FI-07 | Dừng PostgreSQL 60s khi đang consume | Record không mất, redrive được | 03 |
| FI-08 | Payload rác vào từng business topic | Vào `.DLT`, record sau vẫn chạy | 03 |
| FI-09 | Group mới sau khi đã publish | Record được xử lý (dự kiến hiện FAIL) | 04 |
| FI-10 | Quarantine, sửa nguyên nhân, replay | Event vào central (dự kiến hiện FAIL) | 05 |
| FI-11 | Kill worker sau SMTP accept | Tối đa gửi lại theo at-least-once, ghi nhận số bản | 06 |
| FI-12 | SMTP chậm, hai worker | Không email trùng | 06 |
| FI-13 | 100 dòng outbox lỗi vĩnh viễn + 1 dòng tốt | Dòng tốt được gửi (dự kiến hiện FAIL) | 10 |
| FI-14 | Object storage trễ, 20 GET ảnh | API khác không chờ connection | 08 |

Mỗi ca dùng DB/topic riêng và chỉ dọn tài nguyên do chính ca đó tạo.
