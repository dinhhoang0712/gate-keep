# BATCH-12 — Báo cáo triển khai WP12-04 (Identity Audit Integration)

Dành cho: Technical Lead. Trạng thái: **chờ review checkpoint**. Không stage/commit/push. Chưa áp dụng migration lên DB dùng chung. Không bật VNPay, không đụng dữ liệu tài chính, không tiếp tục BATCH-08, không thiết kế lại UI.

## 1. Tóm tắt
| Hạng mục | Kết quả |
|---|---|
| Dọn migration legacy V4/V5 | **DỪNG theo quy tắc TL**: V4/V5 đã được áp dụng ở Dev (checksum khớp). Xem `wp12-04-identity-migration-history-compatibility-vi.md`. Không lưu trữ tệp, không bật `validateMigrationNaming`, không sửa lịch sử. |
| Sổ cái nguồn (V7) | Xong: `audit_source_event` bất biến (trigger chặn UPDATE/DELETE/TRUNCATE), `audit_delivery_state` có thể sửa. |
| Recorder giao dịch | Xong: `recordInTransaction` (MANDATORY) + `recordDurably` (từ chối chạy khi đang có giao dịch). |
| Allowlist theo sự kiện | Xong cho cả 10 hành động Identity trong catalog (không dùng allowlist rỗng). |
| Chuẩn hoá + fingerprint + xác minh tại nguồn | Xong (EnvelopeVerifier chạy trước khi ghi). |
| Actor ổn định từ uid | Xong; `AuditActorResolver` theo thứ tự authority → uid claim → tra cứu DB theo subject đã xác minh → UNAUTHENTICATED; không bao giờ lấy id từ chuỗi email. |
| Correlation ID | Xong: `CorrelationIdFilter` (X-Correlation-Id an toàn hoặc UUID mới, MDC, header phản hồi) và đi vào envelope. |
| Audit Relay | Xong: claim ngắn `FOR UPDATE SKIP LOCKED`, lease, `claim_token` chặn token cũ, gửi Kafka ngoài giao dịch, ack/fail có fence, backoff 1 s nhân đôi tối đa 300 s. **Mặc định TẮT** (`audit.relay.enabled=false`). |
| Kiểm chứng | 78 unit + 42 IT = **120 test, 0 lỗi** (`mvnw -o verify -Pintegration-tests`, đã chạy thật). |

## 2. Quyết định kiến trúc đã thực hiện
- Nguồn sự kiện bắt buộc thành công được ghi **cùng giao dịch nghiệp vụ**; rollback nghiệp vụ không để lại sự kiện SUCCESS giả (test: `successEventCommitsWithTheBusinessTransactionAndRollsBackWithIt`, đăng ký trùng).
- DENIED/FAILURE được ghi bởi hai decorator **không transactional** (`AuditedAdminUserUseCases`, `AuditedUserUseCases`) sau khi giao dịch ngoài đã rollback và nhả kết nối. Không dùng REQUIRES_NEW lồng nhau, không dựa vào tăng pool: test pool=3 với 12 request đồng thời hoàn tất và đủ 12 sự kiện DENIED (`concurrentDeniedAdminRequestsOnASmallPoolAllCompleteAndAreAllAudited`); test pool=2 với 12 luồng (`connectionPoolOfTwoDoesNotStarve…`). `recordDurably` trong giao dịch bị từ chối có chủ đích.
- Mất khả năng ghi DENIED/FAILURE không che kết quả nghiệp vụ: chỉ log + counter `audit_source_write_failures_total`. (Sự kiện SUCCESS thì ngược lại: lỗi hợp đồng làm rollback giao dịch nghiệp vụ.)

## 3. Phạm vi sự kiện Identity (10/10 trong catalog) và cách bắt
| Hành động | Điểm bắt | Giao dịch |
|---|---|---|
| USER_REGISTERED | `UserApplicationService.register` | cùng giao dịch nghiệp vụ |
| LOGIN SUCCESS | login | `recordDurably` sau giao dịch (xem hạn chế §8) |
| LOGIN FAILURE | `AccountLockoutRecorder` mỗi lần sai mật khẩu | giao dịch REQUIRES_NEW sẵn có của recorder khoá tài khoản |
| ACCOUNT_LOCKED / ADMIN_PASSWORD_THROTTLED | `AccountLockoutRecorder` | cùng giao dịch của recorder, kèm `legacy_id` của `security_event` |
| ROLE_CHANGED / ACCOUNT_STATUS_CHANGED SUCCESS | `AdminUserApplicationService` | cùng giao dịch, kèm `legacy_id` của `admin_user_audit` |
| ROLE_CHANGED / ACCOUNT_STATUS_CHANGED DENIED (LAST_ADMIN_PROTECTION) / FAILURE (TARGET_NOT_FOUND, UNEXPECTED_ERROR) | `AuditedAdminUserUseCases` | sau rollback |
| REFRESH_TOKEN_REVOKED | logout | cùng giao dịch |
| EMAIL_VERIFIED, PASSWORD_RESET_REQUESTED, PASSWORD_RESET_COMPLETED | `UserApplicationService`; lỗi token → FAILURE INVALID_TOKEN/PASSWORD_POLICY qua `AuditedUserUseCases` | |

Mỗi hành động có hợp đồng payload thật (`contract/payload-allowlist.json`); `IdentityAllowlistCoverageTest` kiểm tra đúng 10 hành động, mỗi hành động có khoá thật, không khoá giống bí mật. Test `nonAllowlistedAndSecretLookingKeysAreRejected…` chứng minh khoá ngoài allowlist/khoá bí mật bị từ chối trước khi ghi.

## 4. Biên giới legacy
- `admin_user_audit` và `security_event` **giữ nguyên dữ liệu và các phụ thuộc đang chạy**; không xoá bảng legacy ở WP12-04.
- Chồng lấn: một thao tác quản trị/khoá tài khoản hiện ghi **hai** bản (bảng legacy + sự kiện mới). Sự kiện mới mang `metadata.legacy_source` (`admin_user_audit` | `security_event`) và `metadata.legacy_id` (id từ `INSERT … RETURNING id` trong cùng giao dịch). Importer lịch sử/cutover (BATCH-12B) dùng cặp này để nhận diện và khử trùng lặp; hàng legacy không có sự kiện mới tương ứng là dữ liệu lịch sử cần nhập. Test: `adminRoleChangeIsAudited…` và `wrongPasswordsRecordFailuresThenLock…` kiểm tra id khớp.
- Các luồng chỉ có ở sổ cái mới (LOGIN, USER_REGISTERED, EMAIL_VERIFIED…) không có hàng legacy; không cần khử trùng.
- BATCH-12B và D-A18 (đã sửa) vẫn bắt buộc.

## 5. Bảo mật Kafka (ghi nhận cho WP12-09)
- `User:ANONYMOUS` superuser của harness thí nghiệm **không** đi vào cấu hình ứng dụng. Test `AuditRelayKafkaIT` dùng broker riêng, không xác thực, tạm thời (Testcontainers) — chỉ để thử; không sao chép.
- Cần cho WP12-09: listener nội bộ được bảo vệ, client xác thực với quyền tối thiểu (ghi `audit.events.identity.v1` cho Identity), relay bật theo từng môi trường sau khi có topic/consumer.
- Không khẳng định exactly-once hay DLT từ kết quả thí nghiệm: relay là **at-least-once** (lease hết hạn hoặc mất ack sẽ phát lại cùng `eventId`, ingest trung tâm hấp thụ trùng lặp).

## 6. Bằng chứng kiểm chứng (đã chạy thật)
Lệnh: `./mvnw.cmd -o -B -ntp verify -Pintegration-tests` trong `backend/identity-service` (PostgreSQL 16 và Kafka 3.7.0 KRaft là container Testcontainers riêng biệt, tự dọn; không dùng DB/Kafka dùng chung). Tóm tắt: `docs/qa/centralized-audit/phase03/wp12-04/identity-verify-summary.txt`.

| Nhóm theo yêu cầu TL | Test | Kết quả |
|---|---|---|
| Migration sổ cái | `IdentityFlywayMigrationIT` (7), `IdentityDevHistoryCompatibilityIT` (3), `AuditLedgerIT.ledgerIsAppendOnly…` | pass |
| Giao dịch nghiệp vụ Identity / nguyên tử SUCCESS | `AuditLedgerIT` (commit/rollback, MANDATORY, durable), `IdentityAuditIntegrationIT` (đăng ký, đổi role) | pass |
| DENIED / FAILURE | last-admin DENIED, target-not-found FAILURE, invalid reset/verify token | pass |
| Actor JWT ổn định và legacy | uid từ login thật; token không uid → tra cứu theo subject; uid≠tài khoản → 403 và không có SUCCESS; thứ tự resolver | pass |
| Relay đồng thời | 4 worker × 120 sự kiện, mỗi sự kiện gửi đúng 1 lần khi không hết lease | pass |
| Lease hết hạn / retry | lease bị chiếm lại, ack token cũ bị chặn (`audit_ledger_ack_lost_total`), backoff 1→2 s, trần backoff | pass |
| Lỗi publish Kafka | fake sender lỗi + broker thật dừng/khởi động lại: sự kiện ở lại PENDING, không mất, được bắt kịp sau khi broker trở lại | pass |
| Không giữ kết nối/khoá khi gửi | sender kiểm tra Hikari active=0 và không có "idle in transaction" | pass |
| Va chạm event id/sequence | unique `event_id`, PK `source_seq`, fingerprint sai định dạng; 200 ghi đồng thời không trùng | pass |
| Phủ allowlist | `IdentityAllowlistCoverageTest` | pass |
| Hồi quy Identity đầy đủ | 78 unit + 42 IT | **120/120 pass** |
| Wiring | recorder được tiêm vào ba service (không null) | pass |

Kiểm tra độc lập với vòng đời container: không còn container Testcontainers sau khi chạy; container Dev (`postgres-identity-service`, `postgres-ticketing-platform`) không bị chạm tới (chỉ một truy vấn SELECT chỉ-đọc lịch sử Flyway trước đó).

## 7. Tệp thay đổi chính (Identity, chưa commit)
Mới: `V7__audit_source_ledger.sql`, `audit/**` (recorder, actor, relay, hợp đồng), `contract/*.json`, `CorrelationIdFilter`, `AuditedAdminUserUseCases`, `AuditedUserUseCases`, các test `audit/**`, `migration/IdentityDevHistoryCompatibilityIT`. Sửa: `AdminUserApplicationService`, `UserApplicationService`, `AccountLockoutRecorder`, `application.properties` (thuộc tính `audit.*`, relay tắt mặc định), `IdentityFlywayMigrationIT`. Không đổi route, DTO, tên sự kiện Kafka hiện có, Docker Compose.

## 8. Hạn chế và việc còn mở
1. **V4/V5 đã áp dụng ở Dev**: nhánh này không validate được trên DB Dev hiện tại cho tới khi TL/Owner duyệt phương án A (khôi phục tên đã áp dụng). V7 chưa thể áp dụng ở Dev trước đó; cần preflight, sao lưu, ủy quyền của Owner.
2. **Mã hợp đồng bị nhân bản** giữa audit-service và identity-service (CanonicalJson, EnvelopeVerifier, …); đề xuất thư viện dùng chung ở WP12-09 (cần duyệt vì là phụ thuộc/module mới).
3. **DENIED đăng nhập cho tài khoản đã khoá/bị throttle và đăng nhập email không tồn tại không được ghi** (khối lượng và XA-22: lưu lượng ẩn danh có giới hạn, không lấy mẫu im lặng sự kiện bắt buộc). Cần TL xác nhận quy tắc XA-22 cho các trường hợp này.
4. LOGIN SUCCESS ghi bằng `recordDurably` sau giao dịch cấp refresh token: không nguyên tử với việc cấp token (một lỗi ghi sau khi cấp token chỉ được log/đếm).
5. Relay chưa chạy trên môi trường thật; chưa có topic/consumer/ACL (WP12-09). Chưa kiểm thử với consumer thật của audit-service qua Kafka (chỉ kiểm tra khoá + envelope hợp lệ).
6. Ứng dụng Identity dùng role sở hữu bảng nên bảo vệ append-only dựa vào trigger; thu hồi quyền ở mức DB chưa áp dụng.
7. Đường PII: email chủ thể không đưa vào envelope (chỉ id ổn định); kiểm tra bằng test.

## 9. Checkpoint tiếp theo
Dừng tại đây để review. Chuẩn bị WP12-05 (Ticketing) đã có ở `wp12-05-ticketing-integration-scope.md` (chỉ tài liệu, không đổi mã Ticketing). Cần TL quyết định: (a) phương án xử lý V4/V5, (b) thư viện hợp đồng dùng chung, (c) quy tắc XA-22 cho DENIED đăng nhập, (d) thứ tự hành động Ticketing trong WP12-05.
