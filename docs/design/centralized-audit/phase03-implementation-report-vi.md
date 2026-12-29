# BATCH-12 — Phase 03: Báo cáo checkpoint triển khai tăng dần (WP12-02, WP12-03, F-ID-01, BATCH-07)

Trạng thái: **dừng tại checkpoint review triển khai tăng dần**. Chưa stage/commit/push; không tự nghiệm thu BATCH-07 hay BATCH-12. Mọi test chạy trên Testcontainers cô lập (PostgreSQL 16); không chạm DB/Kafka dùng chung, MOCK payment giữ nguyên, không bật VNPay.

## 1. WP12-02 — `backend/audit-service` (đã triển khai, đã kiểm chứng)
- Module Spring Boot 3.3.10/Java 21 độc lập; Flyway V1 (5 bảng: `audit_events`, `audit_ingestion_failures`, `audit_source_checkpoints`, `audit_reconciliation_runs`, `audit_reconciliation_items`) và V2 (quyền); script tạo role `audit_migrator`/`audit_app`/`audit_maint`(NOLOGIN)/`audit_readonly`.
- Append-only: trigger (chặn cả owner, mã 23001) + thu hồi quyền (runtime role nhận 42501 khi UPDATE/DELETE/TRUNCATE/DDL). **Kiểm chứng bằng đúng role `audit_app`**, không chỉ owner.
- Ghi nhận lỗi ingest idempotent theo khóa `(event_id, kind, incoming_fingerprint)`, `occurrences+1`; chỉ cột `occurrences/last_seen_at/resolution*` được cập nhật.
- Actuator: health/liveness/readiness UP; env/heapdump 404.
- Lỗi thật phát hiện nhờ IT: chèn đồng thời cùng event gây `DuplicateKeyException` ở ràng buộc `(source_service, source_seq)` → repository dùng `ON CONFLICT DO NOTHING` + kết quả `SEQ_COLLISION`.
- Kết quả: `./mvnw.cmd -o -B -ntp verify` → 62 unit + 13 IT (AuditSchemaIT 9, TransactionRulesIT 4) PASS, BUILD SUCCESS. (`phase03/audit-service-verify.txt`)

## 2. WP12-03 — hợp đồng sự kiện + canonicalizer Java
- Parser JSON nghiêm ngặt (độ sâu 8, giới hạn byte 32 KiB, UTF-8 nghiêm ngặt, số nguyên |n|≤2^53−1), canonicalizer (thứ tự khóa UTF-16), chuẩn hóa timestamp, bộ kiểm schema draft-07 tối thiểu (fail-closed với từ khóa lạ), allowlist payload fail-closed, loại trừ tên trường bí mật, tính fingerprint SHA-256.
- **34/34 test vector, 6/6 fixture hợp lệ (fingerprint khớp), 15/15 fixture không hợp lệ đúng mã lỗi**; bản sao schema trong module trùng byte với bản QA (có test).
- Chưa tuyên bố sẵn sàng production; allowlist mới chỉ chứa các action của fixture, nguồn thật bổ sung ở WP12-04/05.

## 3. F-ID-01 (báo cáo riêng)
- `V6__identity_integrity_and_security_events.sql` (idempotent, có precondition; `V4_`/`V5_` giữ nguyên, **không** bật `validateMigrationNaming`, không rename/repair/đổi checksum).
- `IdentityFlywayMigrationIT` 7/7: cài mới; nâng cấp từ V1 có dữ liệu (checksum V1 giữ nguyên); DB đã vá tay V4/V5 → V6 no-op; vá dở dang được hoàn tất; bảng khác hình dạng → fail rõ ràng, không áp dụng nửa chừng; migrate lặp + validate sạch.
- `IdentityPersistenceIT` 1/1 (mới): `@DataJpaTest` + Hibernate `ddl-auto=validate` trên schema do Flyway dựng + `AdminUserApplicationService` thật ghi `admin_user_audit` (STATUS, ROLES, actor) và cột `password_throttle_until` round-trip.
- Kết quả: `verify -Pintegration-tests` → 38 unit + 8 IT PASS. Chưa áp dụng V6 lên DB Development dùng chung (cần ủy quyền; không rõ DB đó đã vá tay hay chưa).
- Lưu ý TL: thêm 3 dependency test-scope (spring-boot-testcontainers, testcontainers junit-jupiter, postgresql) vào identity pom — cùng artifact đã dùng ở ticketing-platform, cần xác nhận.

## 4. BATCH-07 closure (báo cáo riêng)
- **Xác minh định danh tài khoản ổn định:** JWT chỉ có `sub` = email (+ iss, iat, exp, roles, email_verified); `/internal/v1/authority/check` không trả id. → **hiện không có user ID ổn định** từ hạ tầng xác thực tin cậy; V20 lưu email đã xác thực từ JWT (cùng quy ước `created_by`), đánh dấu rõ. Đề xuất tách riêng: claim `uid` (cần duyệt, đổi hợp đồng token) + cột `revoked_by_user_id` sau này.
- `V20__checkin_device_revocation_actor.sql`: cột `revoked_by VARCHAR(255)` nullable + CHECK `status='REVOKED' OR revoked_by IS NULL`; V19 giữ nguyên; dòng cũ = NULL (không suy diễn). API/DTO không đổi.
- Code: `revoke(deviceId, at, actor)` — `UPDATE ... WHERE status='ACTIVE'` ghi actor+thời điểm chỉ ở lần chuyển trạng thái; lặp lại giữ nguyên cả hai.
- Test mới: V20 ×3 (actor đầu tiên được giữ khi người khác revoke lại; dòng legacy vẫn NULL, CHECK chặn actor trên thiết bị ACTIVE; organizer ghi nhận) và **A7-0056 ×2 (CLAIMED, UNCONFIRMED)**: guard claim báo active, hold chặn cổng (`TICKET_VOIDED`, 0 ACCEPTED), sau REJECTED+nhả hold thì ACCEPTED.
- Phát hiện: test cũ `idempotencyMatrix_…` (fixture legacy) **flaky sẵn có**: `Timestamp.from(at)` làm tròn nano→micro (JDBC) trong khi code so sánh bằng cắt (truncate); sửa fixture bằng `truncatedTo(MICROS)` (không đổi code production). 2 lần chạy liên tiếp sau sửa: PASS.
- Kết quả: DeviceApplicationServiceTest 4/4; Batch07AdmissionIT 21/21; Batch07ClosureConcurrencyIT 13/13. A7-0090/A7-0094 vẫn hoãn phần cứng. **Không tuyên bố BATCH-07 đã nghiệm thu.**

## 5. Thí nghiệm bổ sung
| Mã | Trạng thái | Ghi chú |
|---|---|---|
| E-13 (Spring-managed) | **PASS** (`TransactionRulesIT` 4/4) | SUCCESS commit/rollback nguyên tử cùng giao dịch nghiệp vụ; SUCCESS trong REQUIRES_NEW trước commit ngoài **sống sót sau rollback** (chứng minh vì sao bị cấm); DENIED ghi sau khi connection ngoài đã trả: 64 lần/16 luồng/pool 4 không lỗi; REQUIRES_NEW lồng khi giữ connection làm cạn pool 4 **và** pool 8 (tăng pool chỉ dời ngưỡng). |
| E-03, E-04, E-08 | **NOT_EXECUTED** | chưa thực hiện ở checkpoint này |
| E-07 lặp (30 s/120 s) | **NOT_EXECUTED** | chưa thực hiện; kết quả 25 s của Phase 02 vẫn là bằng chứng duy nhất |
| E-01 | chưa lặp với code production | cần khi relay/consumer thật tồn tại |

## 6. Blocker/rủi ro còn lại
1. Chưa có user ID ổn định (xem §4) — cần quyết định TL về claim `uid`.
2. Dependency test-scope mới ở identity (§3).
3. E-03/E-04/E-08/E-07-lặp chưa chạy; R2-07 (service credential) và XA-22 còn mở.
4. Chưa có Dockerfile/compose/nginx/topic Kafka cho audit-service (WP12-09, hợp đồng dùng chung — cố ý hoãn).
5. Chưa áp V6/V20 lên DB Development; cần ủy quyền rõ ràng.

## 7. Checkpoint tiếp theo đề xuất
Review mã WP12-02/03 + V6 + V20; sau đó WP12-04 (outbox/ledger nguồn Identity) hoặc chạy nhóm thí nghiệm còn thiếu trước, theo quyết định TL. Bằng chứng: `docs/qa/centralized-audit/phase03/*.txt`.
