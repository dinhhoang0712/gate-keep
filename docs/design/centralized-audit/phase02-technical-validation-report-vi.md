# BATCH-12 Phase 02 - Báo cáo kiểm chứng kỹ thuật (tiếng Việt)

Trạng thái: **bằng chứng gửi Technical Lead, dừng tại cổng triển khai production.** Không tự chấp nhận B07/B12. Không sửa code production, migration, DB/Kafka dùng chung; không stage/commit. Chi tiết: doc 36, `docs/qa/centralized-audit/experiments/`, `experiment-results-phase02.csv`.

## 1. Đóng Phase 01 (tài liệu)
Đã cập nhật: catalog +11 sự kiện (AE-IDN-009/010, AE-CAT-001..007, AE-PAY-005, AE-RPT-001), AC-51..62 và 12 test case mới (`audit-test-cases-phase02.json`, NOT_EXECUTED), ma trận bao phủ, doc 23/26/31/35, E-13/E-14, schema thêm domain REPORTING (cộng thêm, không đổi nghĩa). Giữ bằng chứng cũ (`validation-report-round2.json`, `manifest-round2.json`). Bộ kiểm tra gốc chạy lại nguyên trạng trên dữ liệu cũ: 88/88; sau cập nhật: 89/89 (5 check lỗi thời được sửa có chủ đích); kiểm tra Phase 02: 31/31. Đính chính: B07 và V19 đã commit (`e686de8`); E-12 dùng UUID name-based của JDK (v3), không phải v5.

## 2. F-ID-01: XÁC NHẬN LỖI
Flyway 10.10.0, mặc định separator `__`, `validateMigrationNaming=false`. Trên DB sạch: "2 SQL migrations were detected but not run because they did not follow the filename convention"; chỉ áp dụng `V1__init.sql` (`flyway_schema_history` 1 dòng). Thiếu bảng `admin_user_audit`, `security_event` và cột `users.password_throttle_until`; các câu SQL của ứng dụng báo "does not exist". Ảnh hưởng BATCH-02: đổi trạng thái/vai trò admin và khóa tài khoản hỏng trên DB mới (module identity không có test DB nên chưa từng bị phát hiện). Chưa biết DB dev dùng chung có bị vá tay không (không đọc). Không rename/repair/đổi checksum. **Đề xuất (chờ TL):** thêm `V6__identity_integrity_and_security_events.sql` idempotent (`IF NOT EXISTS`), test Flyway Testcontainers, bật `validateMigrationNaming`; làm trước WP12-04.

## 3. Sáu quyết định chưa giải quyết
Nguyên văn, phương án, khuyến nghị, hệ quả và việc bị chặn: doc 36 §4. Tóm tắt: D-A07 giữ mục tiêu p95<30 s, chưa cam kết SLA. D-A10 một role runtime. D-A14 cảnh báo khi có bất kỳ DLT, pause >5 phút, tuổi sự kiện cũ nhất >10 phút (đề xuất). D-A15 topic theo nguồn + tạo topic tường minh; SASL/ACL nếu E-08 khả thi, nếu không ghi rủi ro chấp nhận. D-A16 serializer tự viết (E-09 đạt). D-A18 không import.

## 4. Kết quả từng thí nghiệm
- **E-01**: đo trên đường admission B07 thật (commit `e686de8`), Testcontainers PostgreSQL, 600 lần quét/chế độ: p50 12,25→14,11 ms (**+1,86 ms, +15,2%**), p95 24,01→31,46 ms (**+7,45 ms, +31,0%**). Hạn chế: ledger mô phỏng bằng 2 INSERT trong cùng giao dịch (code test, không đụng production), 1 lần chạy, máy cá nhân. TL cần chấp nhận hoặc yêu cầu thiết kế rẻ hơn.
- **E-02 PASS**: 4 worker xả 2000 sự kiện ~2,5 s. Broker bị pause giữa chừng: 0 giao dịch mở, 0 idle-in-transaction, `FOR UPDATE NOWAIT` trên 69 dòng CLAIMED thành công (không giữ khóa), 0 lock của relay; ack với token cũ = 0 dòng; không mất dòng; 2301 bản ghi/2300 id duy nhất (1 trùng do at-least-once).
- **E-05 PASS (ghi nhận giá trị)**: broker theo compose: auto-create=true, num.partitions=1, RF=1, min.isr=1, retention 168 giờ; producer: acks=-1, idempotence=true, retries=2147483647, delivery.timeout=120 s (kafka-clients 3.7.2).
- **E-06 PASS**: DLT tự tạo chỉ 1 partition; gửi vào partition 2 thất bại (timeout metadata), 0 bản ghi vào DLT; tạo tường minh DLT 3 partition thì bản ghi tới partition 2.
- **E-07 quan sát, chưa nghiệm thu chính thức (chờ D-A14)**: mất PostgreSQL 25 s (2,5 lần max.poll.interval=10 s): container pause trong back-off, 0 DLT, 1 lần assign/0 revoke, 5–6 lỗi tạm, sau khi DB lên: đủ 200 dòng trong ~6,4 s. Cách nối chạy được: `DefaultErrorHandler(recoverer, ExponentialBackOff, new ContainerPausingBackOffHandler(new ListenerContainerPauseService(registry, scheduler)))` (constructor 3 tham số, không có setter).
- **E-09 PASS**: Java 21 (không dependency) khớp Python/Node **34/34** vector (23 canon, 6 timestamp, 5 envelope), gồm mã lý do từ chối.
- **E-13 PASS (7/7 + đối chứng âm)**: commit tạo cả dòng nghiệp vụ lẫn sự kiện SUCCESS; rollback không để lại sự kiện; lỗi ghi ledger làm rollback nghiệp vụ; DENIED ghi bằng kết nối thứ hai tồn tại sau rollback và không có SUCCESS; trigger chặn UPDATE/DELETE; 400 giao dịch ledger đồng thời không lỗi. **Phát hiện:** `REQUIRES_NEW` lồng khi giao dịch ngoài đang giữ kết nối làm cạn pool 4 (4/4 caller timeout); ghi DENIED sau khi trả kết nối thì 8/8 thành công. Đối chứng: SUCCESS ghi bằng REQUIRES_NEW rồi rollback ngoài ⇒ sự kiện SUCCESS giả ⇒ SUCCESS chỉ được ghi trong giao dịch nghiệp vụ.
- **E-14 PASS sau một sửa thiết kế**: 16 writer × 200 sự kiện giống nhau ⇒ đúng 200 dòng, 3000 trùng được hấp thụ; cùng event_id khác fingerprint ⇒ 1 dòng gốc (người ghi trước thắng), xung đột được ghi, bản gốc không đổi (md5 giống nhau); UPDATE/DELETE/TRUNCATE bị chặn; crash trước commit ⇒ replay chèn lại được; consumer crash trước khi commit offset ⇒ 300 dòng cho 300 id. **Lần chạy 1 thất bại** (ghi lỗi xung đột theo từng lần giao: 14 dòng thay vì 10); sửa bằng khóa duy nhất `(event_id, kind, incoming_fingerprint)` + `ON CONFLICT DO UPDATE occurrences+1`; lần 2 đạt. Doc 05 cần theo khóa này.

## 5. Lệnh đã chạy và thống kê
`mvnw.cmd -o dependency:build-classpath` (identity, ticketing); `mvnw.cmd -o -q test-compile` (ticketing); `docker network/run/pause/unpause/stop/start/rm` chỉ trên tài nguyên nhãn `qa-audit-r2`; `java` chạy harness: FlywayProbe, JavaCanon, E0506, E02, E07, E13, E14, và E-01 qua JUnit Launcher (1 test thành công, 0 lỗi). Bộ kiểm tra tài liệu 89/89 và 31/31. Không chạy bộ test Maven có sẵn và không chạy hồi quy đầy đủ.

## 6. Lỗi và hạn chế thực tế
Lần chạy E-02 đầu hỏng do harness gọi docker không có `.exe` (không có dữ liệu); E-14 lần 1 thất bại như trên; mọi harness mô phỏng Spring bằng JDBC thuần (E-13); E-07 dùng DB dừng thật nhưng 1 broker, 1 partition; E-01 chỉ 1 lần chạy.

## 7. Hành vi Kafka và PostgreSQL quan sát được
Gửi tới partition không tồn tại thì chờ `max.block.ms` rồi lỗi, không tự tạo partition; producer 3.7.2 mặc định acks=all + idempotence; PostgreSQL dừng ⇒ listener lỗi SQL trong ~1,5 s và handler chuyển thành pause theo back-off, không rebalance; pool phải lớn hơn nhu cầu `REQUIRES_NEW` đồng thời.

## 8. Canonicalization Java
Xem E-09: 34/34; 21 fixture vẫn do Python/ajv kiểm (chưa chạy lại bằng Java).

## 9. Kế hoạch đóng B07 (V20)
`V20__checkin_device_revocation_actor.sql`: cột `revoked_by VARCHAR(255)` nullable, hàng cũ NULL (không bịa); revoke vốn đã là `UPDATE ... WHERE status='ACTIVE'` nên giữ nguyên actor/thời điểm gốc; actor lấy từ JWT đã xác thực (`AuthenticatedUser.email(jwt)`), không từ request; chỉ phát sự kiện khi `transitioned()`, id = UUID name-based; không FK liên DB; V19 giữ nguyên; thêm test A7-0056 CLAIMED/UNCONFIRMED; A7-0090/A7-0094 vẫn hoãn do phần cứng. Không coi `e686de8` là chấp nhận B07.

## 10. Mức sẵn sàng theo work package
WP12-01 một phần; WP12-02 và WP12-03 sẵn sàng sau khi TL duyệt (D-A10, D-A16); WP12-04 bị chặn bởi F-ID-01 và D-A15; WP12-05 bị chặn một phần bởi B07/V20 (module catalog/payment có thể đi trước); WP12-06 sẵn sàng sau WP12-02/03; WP12-07 cần E-03/E-04; WP12-08..10 và WP13-01 chờ phụ thuộc (`work-package-readiness-phase02.csv`).

## 11. Blocker còn lại
TL duyệt V6 (F-ID-01), 6 quyết định, chấp nhận chi phí E-01, khóa duy nhất của `audit_ingestion_failures`, quy tắc REQUIRES_NEW/pool; B07 + V20 + A7-0056; E-03/E-04 (E-08 nếu muốn SASL/ACL); cơ chế credential dịch vụ (R2-07) và XA-22; chấp nhận UUID v3 cho id chuyển trạng thái.

## 12. Work package production đầu tiên đề xuất
**WP12-02** (khởi tạo `backend/audit-service`, 5 bảng trung tâm + trigger append-only, role theo D-A10, khóa duy nhất của failures, compose/nginx sau cờ), tiếp theo WP12-03. Song song nhưng tách riêng B12: sửa F-ID-01 (V6) và đóng B07 V20.

Dừng tại cổng triển khai production.
