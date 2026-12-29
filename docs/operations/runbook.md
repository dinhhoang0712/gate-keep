# Runbook vận hành và khôi phục

Dành cho người trực hệ thống Gate-Keep (Docker Compose). Mọi lệnh chạy ở thư mục gốc repo. Không lệnh nào dưới đây xóa volume, trừ khi ghi rõ. Không bao giờ dùng `docker compose down -v`, `docker volume prune` hay `docker system prune` trên stack có dữ liệu thật.

Cấu hình triển khai: [dev-deployment.md](dev-deployment.md). Cài mới và kiểm tra từ bản clone sạch: [fresh-clone-verification.md](fresh-clone-verification.md).

## 1. Sơ đồ phụ thuộc và thứ tự khởi động

`postgres` → `postgres-provision` (role, database) → `kafka-security-init` → `broker` → `kafka-provision` (topic, ACL) → `object-storage` → `object-storage-provision` (bucket, policy, tài khoản ứng dụng) → `identity-service`, `ticketing-platform` → `audit-service` → `frontend` → `demo-seed` (một lần, chỉ khi `DEMO_SEED_ENABLED=true`).

Ba job `*-provision` và `kafka-security-init` đều idempotent: chạy lại an toàn (`docker compose run --rm postgres-provision`...). Flyway chạy khi từng service khởi động.

## 2. Kiểm tra nhanh

```bash
docker compose ps -a                      # dịch vụ healthy; job provision Exited (0)
curl -s http://localhost:5173/healthz     # ok
docker compose run --rm demo-seed node /demo/seed-demo.mjs validate   # nếu có dữ liệu demo
```

Bất biến dữ liệu (đều phải bằng 0): `scripts/perf/verify.sql` chạy trên database `ticketing_platform`.

## 3. Sao lưu và khôi phục

### Sao lưu
`scripts/audit-cutover/backup-periodic.sh` (ba database và role, kiểm tra khôi phục thử, SHA-256). Bản sao nằm ngoài repo; không tự xóa. Khóa ký QR và khóa JWT là secret nằm ở volume `ticketing-platform-keys`, `identity-service-keys`: sao lưu riêng, mất khóa QR thì mọi QR đã phát thành `INVALID_SIGNATURE`.

### Diễn tập khôi phục (không đụng dữ liệu nguồn)
```bash
scripts/ops/restore-drill.sh <container-postgres> <thư-mục-ngoài-repo> [container-ứng-dụng...]
```
Script: dừng các container ghi (nếu truyền vào), `pg_dumpall --roles-only` và `pg_dump -Fc` ba database, khôi phục vào một container PostgreSQL tạm (role trước, dữ liệu sau), rồi so sánh:

- schema (chủ sở hữu và quyền giữ nguyên, so từng dòng; CHECK được chuẩn hóa vì PostgreSQL in lại biểu thức khác dạng);
- số constraint, index, sequence, trigger;
- lịch sử Flyway (phiên bản, checksum, success);
- số dòng chính xác của từng bảng;
- các bất biến nghiệp vụ trên bản đã khôi phục.

Container tạm luôn bị xóa; container ghi được bật lại. File dump chứa dữ liệu: để ngoài repo, chỉ giữ các file `*.report` làm bằng chứng. Kết quả BATCH-15: [docs/qa/batch-15/evidence/restore/](../qa/batch-15/evidence/restore/).

### Khôi phục thật
1. Dừng ba service ghi (`docker compose stop identity-service ticketing-platform audit-service`).
2. Khôi phục vào database **tạm** (`pg_restore --create` hoặc tạo tên khác), so sánh bằng `restore-drill.sh` hoặc truy vấn đếm dòng, rồi mới thay thế. Chi tiết topology và thay thế: [../postgres-migration.md](../postgres-migration.md).
3. Khởi động lại service; Flyway phải báo không có migration mới ngoài những gì bản sao lưu đã có.
4. Chạy `verify.sql` và kiểm tra `audit_source_event` (ledger) khớp `audit_events` (trung tâm). Chênh lệch sau khởi động tự đóng lại trong vài chục giây.
5. Khóa ký QR phải là cùng khóa với lúc sao lưu.

## 4. Sự cố thường gặp

| Tình huống | Nhận biết | Xử lý |
|---|---|---|
| Kafka (broker) ngừng | cảnh báo `OutboxBacklog`; `outbox_events` có `published_at IS NULL` tăng | Mua vé và đặt chỗ vẫn thành công (outbox). Bật lại broker (`docker compose start broker`); relay tự gửi bù, theo thứ tự `id`. Đã kiểm chứng: 60 người mua đồng thời khi broker tắt, 360/360 thành công, outbox xả hết sau 11 giây khi broker lên |
| Vé còn `RESERVED` dù đã thanh toán | thanh toán `COMPLETED` nhưng không có vé | Chờ 1 phút (job đối soát tự phát hành); xem `payment-completed.DLT` trong Kafka UI; sửa nguyên nhân rồi publish lại payload (consumer idempotent) |
| Một service không lên | `ServiceDown`; `docker compose logs --tail 100 <service>` | Lỗi `NOTIFICATION_TOKEN_KEY`: sinh khóa đủ 32 byte (`scripts/init-env.sh`). Lỗi Flyway checksum: không sửa migration đã áp dụng; xem [../postgres-migration.md](../postgres-migration.md) |
| Hikari hết kết nối | `DatabasePoolSaturated`; request treo | Tìm đường chạy JDBC không có transaction trong request (OSIV giữ một kết nối cho mỗi request). Khởi động lại service chỉ giảm nhẹ; tìm nguyên nhân trong log |
| Tải ảnh sự kiện trả 503 | bucket hoặc tài khoản object storage chưa có | `docker compose run --rm object-storage-provision` (idempotent) |
| Đặt vé trả 403 | email người mua chưa xác minh | xác minh qua email; môi trường thử đặt `TICKETING_REQUIRE_VERIFIED_EMAIL=false` trong `.env` máy mình |
| Auth trả 429 | giới hạn mặc định 5 request mỗi phút mỗi IP cho đăng ký/đăng nhập | chờ hết cửa sổ 60 giây; không nới giới hạn ở môi trường dùng chung |
| Mail không thấy | mặc định thư vào hộp thư demo Mailpit <http://localhost:8025> (không ra ngoài). Hạn mức 90 thư/ngày, 2900/tháng giữ phần còn lại ở `PENDING` (đúng thiết kế; thư xác minh/đặt lại mật khẩu được ưu tiên). Tăng `NOTIFICATION_DAILY_LIMIT` khi cần; hộp thư Mailpit mất khi tạo lại container |

## 5. Chạy nhiều bản sao `ticketing-platform`

Relay outbox lấy lô bằng `FOR UPDATE SKIP LOCKED` trong một transaction, nên nhiều bản sao nhận **các lô khác nhau**: không mất và không gửi trùng sự kiện. Không bảo đảm thứ tự gửi giữa các bản sao cho cùng một aggregate, và các dòng đang gửi bị khóa tối đa vài giây. Hiện tại chạy **một** bản sao; chỉ tăng khi đã chấp nhận hoặc kiểm chứng consumer chịu được đảo thứ tự. Đánh giá đầy đủ: [../qa/batch-15/risk-assessments.md](../qa/batch-15/risk-assessments.md).

## 6. Dữ liệu demo

- Bật/tắt: `DEMO_SEED_ENABLED` trong `.env` (`true` = nạp tự động lần đầu; `false` = chỉ schema và hạ tầng).
- Chạy lại hoặc kiểm tra: `scripts/demo/seed.sh` (nạp, idempotent) và `scripts/demo/seed.sh validate`. Trạng thái nằm ở volume `demo-seed-state` (manifest phiên bản `unified-demo-v1`).
- Job không nạp vào stack đã có dữ liệu mà nó không tạo ra, trừ khi `DEMO_SEED_ALLOW_EXISTING=true`.
- Lần nạp đầu mất vài chục phút vì giới hạn auth 5 request mỗi phút mỗi IP (job chờ chứ không nới giới hạn). Các lần sau chỉ kiểm tra và mất vài giây.
- Tài khoản demo dùng mật khẩu `SEED_*_PASSWORD` trong `.env`; **không dùng ở môi trường thật**. Email luôn là `CAPTURE`, thanh toán MOCK/FREE, VNPay tắt.

## 7. Thử soát vé bằng điện thoại thật

Xem [../mobile-checkin-testing.md](../mobile-checkin-testing.md): mở cổng HTTPS (`scripts/mobile/mobile-up.ps1 -Lan`), cài CA, soát online và offline, dọn dẹp (`mobile-down.ps1`).

## 8. Rollback ứng dụng

1. Giữ image phiên bản trước (`docker image ls`; build theo tag, không ghi đè `:local` trên môi trường dùng chung).
2. Migration Flyway chỉ đi tiến. Migration `V30` (index) tương thích ngược với bản trước; kiểm tra từng migration mới trước khi rollback code.
3. Đổi tag image trong file compose cục bộ rồi `up -d --no-deps <service>`.
