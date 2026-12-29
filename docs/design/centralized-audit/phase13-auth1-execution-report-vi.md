# Báo cáo thực thi AUTH-1 — Preflight chỉ-đọc trên Development (2026-12-16)

Căn cứ: "PROJECT OWNER AUTHORIZATION — AUTH-1". Bằng chứng: `docs/qa/centralized-audit/phase13/auth1-dev/` (preflight-identity/ticketing/env, timezone-evidence-identity, README). Không có giá trị bí mật trong bằng chứng (đã quét đối chiếu qa.env: 0 rò rỉ; env chỉ ghi `<set>`).

## 1. Kết luận
AUTH-1 hoàn tất, **không thay đổi gì** trên Development (không ghi dữ liệu, không migration, không restart, không đổi role/credential, không xóa volume, không tạo credential Kafka, không stage/commit/tag/push). Mức sẵn sàng triển khai: **CHƯA SẴN SÀNG cắt chuyển; SẴN SÀNG cho AUTH-2 (backup + kiểm chứng restore)**. Có 9 blocker thực tế (mục 4).

## 2. Hiện trạng đo được
- PostgreSQL 16.14, **topology cũ** (hai container: identity 5436, ticketing 5437); owner = runtime role (`identity_app`, `ticketing_app`), chưa tách role; chưa có đối tượng audit, chưa có backup.
- Container ứng dụng Dev (identity, ticketing, frontend) đang EXITED; broker/zookeeper/kafka-ui/object-storage đang chạy.
- **Flyway identity**: V1..V5 thành công; checksum khớp repo (V1, V4, V5 và dev-seed V2, V3). V2/V3 chỉ resolve khi `SPRING_FLYWAY_LOCATIONS` gồm `classpath:db/dev-seed` → `.env` Dev phải đặt.
- **Flyway ticketing**: V1..V19 thành công, cả 19 checksum khớp; V20–V23 chờ áp dụng (acceptance); V24–V26 thuộc BATCH-08, loại khỏi acceptance.
- **Dữ liệu legacy identity**: admin_user_audit 527 (ROLES 441 + STATUS 86), security_event 12 (ACCOUNT_LOCKOUT); users 120 (ACTIVE 108, LOCKED 12). Cột thời gian đều `TIMESTAMP` không múi giờ.
- **Dữ liệu legacy ticketing**: checkin_records 543 (TIMESTAMPTZ), checkin_devices 200 (≈218 sự kiện thiết bị), payment_dispositions 12. Số sự kiện chính xác do dry-run AUTH-4 quyết định; trên đây là cận trên.
- **Baseline tài chính (cần bảo toàn)**: payment_requests COMPLETED 320 / FAILED 30 / PENDING 1; payment_provider_events 0; payment_financial_cases 10; voided_tickets 350; tickets: ISSUED 1112, CANCELLED 243, TRANSFERRED 22, VOID 2, RESERVED 1.
- **Kafka**: broker cp-kafka 7.5.0, chỉ PLAINTEXT, không SASL/authorizer, **chưa có topic audit**. Trạng thái SCRAM/ACL/topic audit = **UNVERIFIED** (đúng chỉ đạo; xác minh ở giai đoạn triển khai).

## 3. Bằng chứng múi giờ lịch sử (identity)
Neo tuyệt đối: `outbox_events.published_at` (giờ tường) so với Kafka `CreateTime` (epoch UTC). 768/768 khớp ≤91 ms khi đọc là UTC; 0 khớp với các offset −7, −5, +5, +7, +8 ⇒ writer chạy UTC trong 2026-12-10 11:34 → 2026-12-11 13:01:49.
- Trong cửa sổ neo: admin_user_audit 480 + security_event 10 = **490 hàng có bằng chứng UTC**.
- Sau cửa sổ: admin_user_audit 47 + security_event 2 = **49 hàng chưa có bằng chứng → UNRESOLVED** (không đoán múi giờ).
- Trước cửa sổ: 0 hàng.
- Ticketing dùng TIMESTAMPTZ nên không bị vấn đề này.

Lựa chọn cho 49 hàng (cần quyết định Owner/TL):
1. Owner xác nhận bằng văn bản UTC cho toàn kỳ ⇒ dùng zone tường minh `OPERATOR_CONFIRMED` (không đổi code).
2. Chỉ import 490 hàng; 49 hàng báo cáo riêng là chưa giải quyết ⇒ cần thêm tùy chọn cửa sổ thời gian vào công cụ (thay đổi backend nhỏ sau acceptance, phải kiểm chứng lại; **chưa thực hiện**).
Không tuyên bố "migration hoàn tất" khi còn 49 hàng này.

## 4. Blocker thực tế
| # | Blocker | Hướng xử lý |
|---|---|---|
| B1 | Dev còn topology 2 container PG; repo dùng 1 `postgres` + provisioning, volume mới `reliable-event-ticketing_postgres-data` (nội dung chưa rõ, không dùng) | Theo `docs/postgres-migration.md`; chỉ restore vào DB rỗng đã xác minh; giữ nguyên volume cũ |
| B2 | Kafka PLAINTEXT, không SASL; chưa có topic audit | Cấu hình lại broker (giữ data volume), kafka-security-init/provision ở AUTH-3 |
| B3 | Identity cần `FLYWAY_LOCATIONS` có dev-seed | Đặt trong `.env` Dev |
| B4 | Container Dev cũ: `PAYMENT_PROVIDER=vnpay`, `ALLOW_FORCE_OUTCOME=true`, có secret VNPay | Đích phải MOCK/FREE, VNPay tắt; kiểm tra `.env` Dev (`.env.example` đặt FORCE_OUTCOME=true) |
| B5 | 49 hàng identity chưa neo múi giờ | Quyết định ở mục 3 |
| B6 | Role DB chưa tách (owner = runtime) | Script provisioning ở AUTH-3 |
| B7 | Image phải build từ acceptance snapshot, không từ cây chung có WIP BATCH-08; chưa có backup | AUTH-2 + build từ snapshot đã đóng băng |
| B8 | Chưa xác nhận reader ngoài của `admin_user_audit`/`security_event` (repo không có reader) | Owner/TL xác nhận trước khi tắt legacy writer |
| B9 | Credential DB Dev từng bị lộ cần xoay vòng | Phối hợp ở AUTH-3 |

## 5. Công khai các thao tác chỉ-đọc ngoài script chuẩn
- Truy vấn read-only bổ sung trên Dev DB (mốc thời gian, `outbox_events.published_at`/event_type, pg_stat).
- `docker inspect` lấy tên khóa env; chỉ đọc giá trị của khóa không bí mật: `SPRING_FLYWAY_LOCATIONS`, `TICKETING_PAYMENT_PROVIDER`, `TICKETING_PAYMENT_ALLOW_FORCE_OUTCOME`.
- Kafka: `kafka-topics --list`, `GetOffsetShell`, `kafka-consumer-groups --list`; đọc **chỉ timestamp** của 2 topic (`email-verification-requested`, `password-reset-requested`), assign mode, không commit offset, không in key/value; không tạo consumer group (xác minh: chỉ còn 3 group `ticketing-platform-*` sẵn có).
- `docker volume inspect`, `docker system df -v` (chỉ đọc). Container thử nghiệm riêng của tôi (`qa-b12-auth1-*`) đã gỡ theo đúng tên.

## 6. Đề xuất AUTH-2 (chưa thực hiện — chờ Project Owner ủy quyền)
Phạm vi đề xuất: (a) chạy `scripts/audit-cutover/backup-and-verify.sh` cho cả hai DB: `pg_dump -Fc`, SHA-256, restore vào container tạm riêng, so sánh số hàng từng bảng; (b) kiểm tra chỉ-đọc volume `reliable-event-ticketing_postgres-data` có rỗng hay không; (c) lưu backup ngoài volume DB, ghi manifest. Không migration, không restart, không đổi role, không xóa gì. Cần Owner quyết định kèm: múi giờ 49 hàng, đường migrate topology, kế hoạch cấu hình lại Kafka, xác nhận reader ngoài, kế hoạch xoay credential.
