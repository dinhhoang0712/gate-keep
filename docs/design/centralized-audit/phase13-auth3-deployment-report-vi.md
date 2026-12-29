# AUTH-3 — Báo cáo triển khai Development chính thức (2026-12-16)

Căn cứ: "PROJECT OWNER AUTHORIZATION — AUTH-3". Bằng chứng: `docs/qa/centralized-audit/phase13/auth3-dev/`. Backup, secret và rollback nằm **ngoài git** (`D:/Dev/project-backups/audit-auth3`, `D:/Dev/project-secrets/dev-auth3.env`, ACL chỉ user hiện tại + SYSTEM). Không full reactor regression (snapshot backend nguyên vẹn: 796/796 hash khớp manifest). Không stage/commit/tag/push. AUTH-4..6 chưa thực hiện.

## 1. Kết quả triển khai
**THÀNH CÔNG, không chạm điều kiện dừng nào.** Dev chạy trên kiến trúc đích: một PostgreSQL 16 / ba database, Kafka SASL/SCRAM + ACL, image build từ acceptance snapshot (không từ cây B08). Smoke test cuối: **74 PASS / 0 FAIL**.

Hai lần chạy smoke đầu thất bại do lỗi harness của tôi, giữ nguyên làm bằng chứng: `smoke-test-attempt1-harness-defects.log` (assert capabilities sai, không chờ vé phát hành bất đồng bộ, JAAS lỗi), `smoke-test-attempt2-kafka-client-defect.log` (ký tự CR trên Windows làm hỏng JAAS nên 4 kiểm tra ACL không thực sự chạy). Lần 3 (`smoke-test.log`) đã sửa harness; không có thay đổi mã sản phẩm.

## 2. Container đang chạy
identity-service, ticketing-platform, audit-service, frontend (nginx :5173), postgres (127.0.0.1:5436), zookeeper, broker (127.0.0.1:9092), kafka-ui (127.0.0.1:8086), object-storage — tất cả healthy; one-shot `postgres-provision`, `kafka-security-init`, `kafka-provision` exit 0. audit-service không publish cổng host. Image: identity e08b1627e017, ticketing b831c959f85f, audit c2ae6959a1b1, frontend cc7ee173fdd2 (đã xác nhận F8-21: `checkin-sw.js` có cache `gate-keep-gate-*`, 15/15 asset precache phân giải được). Hai container PostgreSQL cũ **dừng, không xóa**; hai volume cũ và `postgres-data` cũ giữ nguyên.

## 3. Trình tự đã thực hiện
1. Build 4 image từ acceptance snapshot; gắn tag `*:pre-auth3` và `*:rollback-container-pre-auth3` cho image cũ; lưu `docker inspect` các container cũ vào thư mục rollback được bảo vệ.
2. Sinh credential **mới** (DB, Kafka, secret nội bộ) vào file ngoài repo; bỏ toàn bộ VNPAY_* ; giữ MAIL/object-storage/SEED vì dữ liệu hiện hữu phụ thuộc.
3. Cửa sổ bảo trì: ứng dụng đã dừng sẵn, 0 session trên hai DB cũ, consumer group không thành viên. **Final backup** + SHA-256, so md5 từng bảng với AUTH-2: dữ liệu không đổi (25/25 bảng).
4. Dừng broker/ZooKeeper, sao lưu 5 volume Kafka/ZooKeeper (tgz + SHA-256, đã `tar t` kiểm tra), dừng hai PG cũ.
5. Dựng PG đích trên volume mới `reliable-event-ticketing_postgres-audit-target-data` (xác nhận rỗng), restore, **xác minh trước migration**: md5 25/25 bảng khớp, Flyway/constraint/trigger/owner khớp.
6. Provision role, nâng cấp Kafka giữ nguyên volume dữ liệu broker/ZooKeeper (gắn tường minh theo tên), chạy security-init/provision.
7. Khởi động ứng dụng (Flyway chạy bằng role owner).

## 4. Migration
identity V1–V8 (V2/V3 từ `db/dev-seed`, `SPRING_FLYWAY_LOCATIONS=classpath:db/migration,classpath:db/dev-seed`), ticketing V1–V23 (V20–V23 mới; **không V24–V26 của BATCH-08**), audit V1–V4. Không checksum mismatch, không migration thất bại.

## 5. Toàn vẹn dữ liệu
- Pre-migration và sau restore: identical 8 + 17 bảng (md5 nội dung từng hàng).
- Baseline tài chính sau migration và sau smoke: payment_requests COMPLETED 320 / FAILED 30 / PENDING 1; payment_provider_events 0; financial_cases 10; dispositions 12; voided_tickets 350; tickets ISSUED 1112 / CANCELLED 243 / TRANSFERRED 22 / VOID 2 / RESERVED 1; md5 các bảng tài chính lịch sử trùng baseline; **payment PENDING không bị xử lý**.
- Legacy: admin_user_audit 527, security_event 12, checkin_records 543, checkin_devices 200 — nguyên vẹn; không backfill; 49 dòng chưa xác minh múi giờ giữ nguyên; 0 hàng `origin=IMPORTED`.
- **Legacy writer vẫn hoạt động**: đổi role qua API làm `admin_user_audit` 527→528.
- Dữ liệu smoke có nhãn (`auth3-smoke-*@example.com`, sự kiện/thiết bị "AUTH3 SMOKE …") được **giữ lại**, không dọn.

## 6. Database và quyền
Ba DB độc lập, owner/migrator ≠ runtime: identity_app/identity_runtime, ticketing_app/ticketing_runtime, audit_migrator/audit_app/audit_readonly. Ứng dụng kết nối bằng đúng role runtime; runtime role sở hữu 0 bảng; trên `audit_source_event` chỉ INSERT/SELECT (UPDATE/DELETE/TRUNCATE/DROP/CREATE bị từ chối); `audit_app` không UPDATE/DELETE/TRUNCATE/DROP `audit_events`; role dịch vụ không kết nối được DB của dịch vụ khác. Ghi chú: container PG dùng `trust` cho 127.0.0.1 trong container (mặc định image) nên kiểm tra xác thực mật khẩu từ trong container không có ý nghĩa; kiểm tra quyền thì hợp lệ.

## 7. Kafka
- **Giữ nguyên**: 10 topic nghiệp vụ, end offset trùng khớp 100%, offset 3 consumer group trùng khớp 100% (`kafka-pre-upgrade.txt` ↔ `kafka-post-upgrade.txt`). Broker khởi động bằng đúng volume dữ liệu cũ (`a0294a8d…`) và ZooKeeper cũ.
- Thêm: audit.events.identity.v1 (3 partition), audit.events.ticketing.v1 (3), audit.events.dlt.v1 (3) và DLT cho từng topic nghiệp vụ; principal riêng cho từng dịch vụ + kafka-ui (chỉ metadata); ACL: audit-service 7, identity-service 6, kafka-ui 3, ticketing-platform 53; không ACL ANONYMOUS/wildcard.
- Kiểm chứng: các principal bị từ chối khi ghi sai topic (4/4 TopicAuthorization/ClusterAuthorization); client không xác thực không list được topic; listener host chỉ 127.0.0.1; ZooKeeper không publish cổng. Publish/consume sau nâng cấp: relay identity/ticketing đẩy qua SASL và audit-service ingest đủ hai nguồn; consumer ticketing đọc qua SASL (checkout → vé phát hành).
- Lưu ý: broker bị `docker stop` quá timeout nên exit 137, nhưng khởi động lại thấy "clean shutdown file" (không phải recovery); đã có bản sao volume trước đó.

## 8. Cấu hình hiệu lực (container đang chạy)
`TICKETING_PAYMENT_PROVIDER=mock`, `MOCK_ENABLED=true`, `MOCK_CUSTOMER_CHECKOUT_ENABLED=true`, `VNPAY_ENABLED/INITIATION/RECOVERY/REFUND=false`, `ALLOW_FORCE_OUTCOME=false`, VNPAY_TMN_CODE/HASH_SECRET/RETURN_URL rỗng. Log ứng dụng: `mock(enabled=true…), vnpay(enabled=false, initiation=false, recovery=false)`. `/api/payment/capabilities` chỉ trả MOCK; force outcome bị từ chối; endpoint VNPay sync/IPN 404. Bản override: `docker/dev/compose.dev-auth3.yml` (file mới; không sửa `docker-compose.yml`). Chi tiết: `runtime-config.txt`.

## 9. Smoke test (74/74)
Container health; nginx routing và `/internal/*` 404; login/authorization (USER 403, anonymous 401); MOCK checkout COMPLETED; FREE order; check-in online ACCEPTED, lần 2 DUPLICATE; thu hồi thiết bị → DEVICE_REVOKED; source ledger có hàng, relay drain (PUBLISHED), central ingest cả hai nguồn, 0 quarantine; ADMIN query + export (checksum header) + reconciliation COMPLETED cho cả hai nguồn, 0 mismatch mở; Service Worker: `/checkin`, `checkin-sw.js` (no-cache, cache version), manifest, 15 precache asset. **Hạn chế trung thực**: kiểm tra Service Worker ở mức HTTP/asset, chưa chạy trình duyệt thật (Playwright).

## 10. Rollback / recovery
- Điểm khôi phục: final backup (dump + SHA-256 + md5 từng bảng) và bản sao volume Kafka/ZooKeeper; hai volume PG cũ và `postgres-data` cũ không bị đụng; container/ảnh cũ còn tag.
- **Đã có giao dịch mới trên đích (dữ liệu smoke + legacy writer), nên không quay về DB cũ một cách đơn giản.** Rollback trước khi có dữ liệu thật: dừng stack mới, khởi động lại hai PG cũ + ứng dụng cũ bằng image `*:rollback-container-pre-auth3`, đổi credential cũ trước khi dùng. Sau khi có dữ liệu thật: dump đích, so khác biệt với final backup, đối soát/hợp nhất theo ranh giới dữ liệu rồi mới chuyển.
- Kafka: dừng broker, khôi phục volume từ `kafka-volumes/*.tgz` (SHA-256 trong `kafka-volume-backup-sha256.txt`).

## 11. Việc còn lại / blocker
1. **Credential Dev cũ chưa xoay trên hai PG cũ** (đang dừng, không publish cổng, nhưng mật khẩu bị lộ vẫn hợp lệ). Đã thay hoàn toàn credential ở hệ thống đích. Đề xuất xoay (ALTER ROLE) khi bật lại instance cũ để rollback hoặc khi gỡ bỏ instance; cần quyết định của Owner.
2. DB thử nghiệm cũ (`wp01_*`, `b06_restore_check`) vẫn nằm trong hai PG cũ, không di chuyển sang đích.
3. `kafka-security-init` truyền mật khẩu SCRAM qua tham số lệnh **bên trong** container one-shot (thiết kế có sẵn); credential không xuất hiện trong terminal/báo cáo/git, nhưng có thể thấy trong `docker inspect`/process list của container đó khi chạy. Đề xuất đổi sang cơ chế đọc từ file/stdin ở BATCH-14.
4. SASL_PLAINTEXT, chưa TLS (BATCH-14); Prometheus/Alertmanager chưa có.
5. Chờ AUTH-4: quyết định 49 dòng identity chưa có bằng chứng múi giờ; AUTH-5/6: xác nhận reader ngoài của `admin_user_audit`/`security_event`.
6. Tệp mới trong shared tree chưa commit: `docker/dev/compose.dev-auth3.yml` và các báo cáo/bằng chứng.
7. Cần backup định kỳ vì `postgres-data` target là nơi duy nhất giữ dữ liệu mới; chưa có lịch backup.
8. Đã thông báo SESSION-B08 (không kèm giá trị credential); B08 xác nhận stack `qa-b08-live` đã gỡ cùng volume nên không cần xoay.
