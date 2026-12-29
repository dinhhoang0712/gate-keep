# BATCH-12 — Phase 03, checkpoint 2: quyết định TL (Option A), danh tính ổn định, review mã, thí nghiệm

Trạng thái: **dừng tại checkpoint triển khai tăng dần, trước tích hợp WP12-04**. Chưa stage/commit/push; không áp migration lên Development dùng chung; VNPay không bật; dữ liệu tài chính không đổi; BATCH-08 không tiếp tục. Mọi test chạy trên Testcontainers/Docker scratch có nhãn `qa-audit-r3` (đã gỡ sạch, xem `phase03/scratch-cleanup-verification-phase03.txt`). Báo cáo tiếng Việt, kết quả là kết quả chạy thật.

## 1. Danh tính tài khoản ổn định (`uid`)
**Identity**
- `JwtAccessTokenIssuer`: thêm claim cộng thêm `uid` = UUID tài khoản. `sub` giữ nguyên nghĩa (email); `iss/iat/exp/roles/email_verified` không đổi.
- `/internal/v1/authority/check`: phản hồi thêm `userId`. Nếu token có `uid` mà không khớp tài khoản của `sub` thì **403** (không âm thầm chấp nhận). Token cũ không có `uid` vẫn được xử lý bằng tra cứu quyền hiện hành đã xác minh.
- Test: `JwtAccessTokenIssuerUidTest` (giải mã token thật bằng khóa công khai: có `uid`, `sub` vẫn là email, các claim cũ nguyên vẹn), `CurrentAuthorityControllerTest` (+2: trả `userId`, token cũ không `uid` OK, `uid` sai bị từ chối), `CurrentAuthorityEndpointSecurityTest`. Kết quả cả module: **41 unit + 8 IT PASS**.

**Ticketing-platform**
- `CurrentAuthority` có thêm `userId` (constructor 3 tham số cũ giữ lại; Identity cũ không trả `userId` vẫn đọc được; trường lạ bị bỏ qua — có test).
- `AuthenticatedUser.userId(jwt, authentication)`: ưu tiên `userId` từ authority đã xác minh, sau đó claim `uid` đã ký; token cũ/uid sai định dạng/trống → **rỗng**, tuyệt đối không suy ra ID từ email. Test `AuthenticatedUserIdTest` 3/3.
- Revoke thiết bị (`PATCH /api/checkin/devices/*/revoke` nằm trong nhóm route có tra cứu authority) truyền cả email lẫn `actorUserId`.

**Chiến lược migration cho V20 (dựa trên lịch sử triển khai thực tế)**
- `V20__checkin_device_revocation_actor.sql` chưa từng được commit (untracked) và chỉ được áp lên DB Testcontainers dùng một lần; chưa có môi trường nào áp dụng. Dù vậy tôi **không sửa V20** mà thêm `V21__checkin_device_revoker_user_id.sql` (cột `revoked_by_user_id UUID` nullable + CHECK `status='REVOKED' OR revoked_by_user_id IS NULL`). Cách này đúng bất kể môi trường nào đã áp V20 hay chưa. Dòng cũ và revoke không có ID đã xác minh giữ NULL, không back-fill từ email.
- Giữ nguyên hành vi: lần revoke đầu ghi email + user id + thời điểm; revoke lặp (kể cả bởi người khác) không đổi gì.
- Test V21 (3, cùng `Batch07AdmissionIT` = **24/24 PASS**): lưu user id của người revoke đầu và giữ khi lặp; revoke không có ID → NULL; CHECK chặn user id trên thiết bị ACTIVE. `Batch07HttpIT` 9/9, `Batch04RoutePolicyIT` 5/5, 34 unit liên quan (authority client/filter, route, stale authority, device) PASS.
- Chưa có việc đổi hợp đồng API/DTO.

## 2. Review mã WP12-02 / WP12-03
| Hạng mục | Kết quả |
|---|---|
| Quyền role runtime | Đã kiểm bằng `audit_app`: chỉ SELECT/INSERT (+UPDATE cột `occurrences`, `last_seen_at`, `resolved_*` ở failures); 42501 với UPDATE/DELETE/TRUNCATE/DDL/drop trigger; không đọc được `flyway_schema_history` |
| Append-only & ranh giới bảo trì | Trigger chặn cả owner (23001). **Hạn chế còn lại (nêu rõ):** `audit_migrator` là owner nên về kỹ thuật vẫn có thể `ALTER TABLE ... DISABLE TRIGGER`/`DROP TRIGGER`; biện pháp là chỉ dùng thông tin đăng nhập migrator lúc deploy, không đưa vào runtime, và (WP12-09) giám sát DDL. `audit_maint` hiện là NOLOGIN không quyền — chưa có thủ tục bảo trì đặc quyền |
| Duy nhất `event_id` / `(source_service, source_seq)` | PK + UNIQUE, có test 16 luồng đồng thời |
| Phân biệt DUPLICATE / CONFLICT / SEQ_COLLISION | Có. **Lỗ hổng tìm thấy qua review và đã sửa:** trước đây "không có hàng cùng event_id" đều bị coi là SEQ_COLLISION. Nay chỉ SEQ_COLLISION khi có hàng khác event_id giữ cùng `(source_service, source_seq)`; mọi trường hợp `ON CONFLICT DO NOTHING` khác không giải thích được trả `UNCLASSIFIED`. `Result.isSuccess()` chỉ đúng với `INSERTED` và `DUPLICATE` — kết quả khác phải ghi thành lỗi ingest, không được ack như thành công |
| Gộp lỗi ingest | Khóa `(event_id, kind, incoming_fingerprint)`, đã test |
| Schema validation / canonicalization | 34/34 vector; fixture 6 hợp lệ + 15 không hợp lệ đúng mã lỗi |
| Giới hạn kích thước | 32 KiB, độ sâu 8, UTF-8 nghiêm ngặt, test |
| Loại trừ bí mật | tên trường bí mật → `FORBIDDEN_FIELD`; allowlist fail-closed; test mới kiểm allowlist không chứa khóa giống bí mật |
| **Độ phủ allowlist theo loại sự kiện** | **Lỗ hổng tìm thấy và đã sửa:** allowlist chỉ có 6/57 action. Nay có đủ **57/57 action** của catalog (test `AllowlistCoverageTest` bảo đảm không thiếu/không thừa). **Hạn chế:** 51 action có danh sách khóa `before/after/metadata` rỗng = không nhận trường payload nào cho tới khi WP12-04/05 bổ sung khóa đã duyệt kèm test sanitization — an toàn (từ chối) nhưng chưa dùng được cho sự kiện có payload |
Kết quả mới: **64 unit + 13 IT PASS** (`phase03/audit-service-verify-2.txt`).

**Review V6 và V20** (không sửa lịch sử đã áp): V6 idempotent có precondition, đã kiểm 6 kịch bản; V20/V21 additive. **Hạn chế tên migration:** Identity còn `V4_identity_integrity.sql`, `V5_security_events.sql` (một gạch dưới) trong thư mục được quét; Flyway bỏ qua chúng nên không thể bật `validateMigrationNaming` cho Identity cho đến khi hai tệp này được xử lý bằng quyết định riêng (di chuyển/đổi tên các tệp chưa từng vào lịch sử Flyway, sau khi xác nhận môi trường nào đã áp tay). Ticketing-platform và audit-service không có tên sai (audit-service đã bật kiểm tra tên).

## 3. Thí nghiệm (scratch cô lập; PostgreSQL 16, cp-kafka/cp-zookeeper 7.5.0, spring-kafka 3.2.8)
| Mã | Kết quả | Bằng chứng |
|---|---|---|
| **E-03** late-commit | **PASS** — N=1 bị giữ, N+1..N+5 đã commit (max seq=6); hai lần chạy đầu 0 thiếu; sau khi commit N, lần chạy thứ 3 tìm thấy đúng 1 thiếu; không dùng MAX(seq)/thời gian | `E-03-E-04-reconciliation.txt` |
| **E-04** chi phí | **PASS** (đo trong cùng một DB scratch, một tiến trình, trang 1000): 10^4 → 76 ms; 10^5 → 645 ms; 10^6 → 9 101 ms (1 993 lượt lấy trang); phát hiện đúng 100%/100%/100% số thiếu, orphan, conflict gài sẵn. Tăng ~tuyến tính; mức khóa học chấp nhận được mà không cần xid8 incremental. **Giới hạn:** chưa đo tải lên DB nguồn thật khi có tải ghi đồng thời, chưa đo qua mạng | idem |
| **E-07 lặp 30 s** | **PASS** — pause + backoff, 0 DLT, 0 rebalance (assigned=1, revoked=0), 200/200 hàng sau khi DB hồi phục (1,6 s) | `E-07-outage-30s.txt` |
| **E-07 lặp 120 s** (=12× `max.poll.interval.ms`=10 s) | **PASS** — 20 lần thất bại tạm thời, 0 DLT, 0 rebalance, offset không bị ack sớm (persisted giữ 100 trong suốt outage), 200/200 hàng sau hồi phục (2,8 s) | `E-07-outage-120s.txt` |
| **E-07b** lỗi xuất bản DLT | **PASS** — record độc hại + DLT không tới được: 6 lần thử recover, 5 lần DLT publish thất bại, offset committed giữ 1 (không ack, `valid-after` không bị xử lý vượt qua); khi DLT hồi phục, record được xuất bản đúng 1 lần, stream tiến tới offset 3, cả 2 record hợp lệ được xử lý | `E-07b-dlt-failure.txt` |
| **E-08** SASL/SCRAM + ACL | **PASS (khả thi)** — nguồn A không ghi được topic của nguồn B (`TopicAuthorizationException` cả hai chiều); sai mật khẩu → `SaslAuthenticationException`; client không thông tin đăng nhập bị từ chối; `audit-consumer` đọc cả hai topic, không ghi được topic nguồn, ghi được DLT; nguồn không đọc được qua group lạ (`GroupAuthorizationException`) | `E-08-sasl-scram-acl.txt`, `E-08-broker-config-notes.txt` |

Điểm cần biết khi đưa vào compose (WP12-09): cần `KAFKA_SASL_ENABLED_MECHANISMS`, JAAS theo listener (`..._SCRAM___SHA___512_SASL_JAAS_CONFIG`, ba gạch dưới → dấu gạch ngang), `AclAuthorizer`, `super.users` phải gồm `User:ANONYMOUS` nếu listener nội bộ vẫn PLAINTEXT (thiếu thì controller→broker lỗi và mọi client timeout), user SCRAM tạo qua `kafka-configs --zookeeper`; công cụ CLI trong container không dùng được listener EXTERNAL (advertised 127.0.0.1). Rủi ro còn lại đã chấp nhận: listener nội bộ PLAINTEXT trong mạng Docker.

Hạn chế E-07: harness dùng tiêu thụ Spring Kafka và INSERT đơn giản, **chưa phải code consumer production** (chưa tồn tại — WP12-04+); phải lặp lại với code thật.

## 4. Quyết định ghi nhận
- R2-07: thông tin đăng nhập service-to-service riêng, có phạm vi (E-08 cho thấy SCRAM+ACL là cơ chế khả thi cho Kafka).
- XA-22: lưu lượng ẩn danh có giới hạn, rate limit tường minh, không lấy mẫu im lặng sự kiện bắt buộc (cập nhật `cross-batch-obligations.csv`: đã quyết, triển khai còn mở).
- BATCH-12B (đồng bộ kiến trúc toàn hệ thống, di chuyển lịch sử, cutover, dọn legacy) giữ là phạm vi nghiệm thu bắt buộc; D-A18 giữ nguyên bản đã sửa.
- **BATCH-13 = Thiết kế và triển khai UI/UX toàn hệ thống** (không chỉ Admin Audit Center); thống nhất sau các batch nghiệp vụ còn lại và sau ổn định backend; không làm lại UI trong checkpoint này (cập nhật `22-Implementation-Roadmap.md`).
- Dependency test Testcontainers của Identity: đã được duyệt (phiên bản dùng cùng thuộc tính `testcontainers.version=1.21.4` như ticketing-platform; chưa gom về BOM chung vì hai service không có parent chung — ghi nhận để TL quyết nếu muốn).

## 5. Việc chưa làm / rủi ro còn lại
1. V6, V20, V21 **chưa áp lên Development**; cần schema preflight, kiểm lịch sử migration, kế hoạch sao lưu và ủy quyền Project Owner.
2. Hạn chế tên migration Identity (V4_/V5_) — cần quyết định riêng.
3. Payload allowlist: 51/57 action chưa có khóa payload — thuộc WP12-04/05.
4. `audit_migrator` (owner) vẫn có thể vô hiệu hóa trigger — cần kiểm soát vận hành (WP12-09); chưa có thủ tục `audit_maint`.
5. E-01 và E-07 phải lặp lại với code production; E-10, E-11, E-12 vẫn chưa chạy (ngoài danh sách được ủy quyền).
6. Token cũ không có `uid` ở route ticketing **không** qua tra cứu authority sẽ không có user id (revoke luôn qua tra cứu nên có); các nơi khác cần dùng `AuthenticatedUser.userId` và chấp nhận rỗng.
7. Chưa có Dockerfile/compose/nginx/topic cho audit-service (WP12-09).

## 6. Checkpoint kế tiếp
Review mã (audit-service, V6/V21, uid) → quyết định xử lý V4_/V5_ và lịch áp migration lên Development → khi được duyệt: WP12-04 (ledger nguồn + outbox của Identity) dùng `uid` làm `actor.id`.

Bằng chứng: `docs/qa/centralized-audit/phase03/` (kết quả test đã lọc, harness `.java.txt`, kết quả thí nghiệm, xác nhận dọn scratch).
