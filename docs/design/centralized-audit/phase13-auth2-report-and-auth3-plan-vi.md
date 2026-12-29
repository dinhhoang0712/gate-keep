# AUTH-2 — Báo cáo sao lưu / khôi phục và kế hoạch AUTH-3 (2026-12-16)

Căn cứ: "PROJECT OWNER AUTHORIZATION — AUTH-2". Bằng chứng: `docs/qa/centralized-audit/phase13/auth2-dev/` (manifest, md5 từng bảng, role/ownership, volume, Kafka). Artifact backup nằm **ngoài git**: `D:/Dev/project-backups/audit-auth2` (ACL chỉ user hiện tại + SYSTEM; nội dung không đưa vào báo cáo).

## 1. Kết luận
**AUTH-2 đạt: cả hai database sao lưu được và khôi phục được nguyên vẹn.** Không thay đổi dữ liệu/dịch vụ Development. Chưa chạy AUTH-3..6.

## 2. Backup và khôi phục
| DB | Artifact | SHA-256 | Bảng | Kết quả |
|---|---|---|---|---|
| identity_service | `identity_service-20261216T165912Z.dump` (236 KB) | `7716406643f0a38c6f5cedd66ecac0e002b71f3e7d96cd46b646cdb51963ca71` | 8 | VERIFIED |
| ticketing_platform | `ticketing_platform-20261216T165921Z.dump` (1.34 MB) | `8f886f9ef6e9859a985a9efbcfc63993af5ce07b53dc362a83c0e411b598aec3` | 17 | VERIFIED |

Nguồn đang tĩnh (container ứng dụng đã EXITED), dump dạng `-Fc` nhất quán snapshot. Khôi phục vào container cô lập, **có owner** (role tạo trước, không password); `pg_restore` 0 lỗi. Kiểm chứng:
- Số bản ghi từng bảng: giống hệt (8 + 17 bảng).
- **Nội dung từng bảng (md5 toàn bộ hàng)**: giống hệt 25/25 bảng — bao gồm dữ liệu tài chính (`payment_requests`, `payment_financial_cases`, `payment_dispositions`, `voided_tickets`, `tickets`) và legacy audit (`admin_user_audit`, `security_event`, `checkin_records`, `checkin_devices`). Đây là fingerprint tài chính/legacy.
- Flyway history (version, checksum, success): identity V1–V5, ticketing V1–V19 giống hệt.
- Constraint (14 / 87, hash tên+loại+validated): giống hệt; index 18 / 68; trigger 0 / 3 (`trg_payment_dispositions_append_only`, `trg_payment_requests_guard`, `trg_tickets_lineage_guard`): giống hệt.
- Schema: giống hệt, trừ (a) token `\restrict` ngẫu nhiên của pg_dump, (b) cách deparse biểu thức `CHECK ... = ANY(ARRAY[...])` trong ticketing (khác cách viết cast, cùng ngữ nghĩa; dẫn tới hash định nghĩa index/check khác nhau về chữ). Ghi nhận như khác biệt hình thức; **nên đối chiếu lại bằng `pg_dump --schema-only` sau chuyển đổi**.
- Container khôi phục đã xóa theo tên; không còn tài nguyên `qa-b12-auth2*`.

## 3. Role, ownership, quyền
- Mỗi instance chỉ có `postgres` (superuser) và role ứng dụng (`identity_app`, `ticketing_app`: không superuser/createdb/createrole), là owner DB và owner mọi bảng, có đủ 7 quyền DML/DDL trên mọi bảng (owner = runtime, chưa tách).
- Extension: chỉ `plpgsql`. Dump globals (role + hash mật khẩu) lưu trong thư mục backup được bảo vệ; **cần phục hồi**: tạo lại role và owner trước `pg_restore`, mật khẩu đặt mới theo credential rotation (không dùng hash cũ).
- **Phát hiện**: ngoài hai DB nghiệp vụ còn các database thử nghiệm cũ cùng instance: identity có `wp01_identity_20261210`; ticketing có `wp01_ticketing_20261210`, `b06_restore_check`. **Chưa sao lưu** (ngoài phạm vi); đề xuất Owner quyết định giữ/loại bỏ — không xóa khi chưa được phép.

## 4. Volume (chỉ đọc)
- Đang dùng: `…_postgres-identity-data` (≈72 MB, PG16), `…_postgres-ticketing-platform-data` (≈90 MB, PG16). **Giữ nguyên, không đụng.**
- `reliable-event-ticketing_postgres-data` (tạo 2026-11-03, không container nào gắn): **KHÔNG rỗng**. Kiểm tra bằng bản sao tạm (nguồn mount `:ro`; bản sao đã xóa): cluster PG16 cũ có `identity_service` (Flyway tối đa V3, 6 bảng, không có `admin_user_audit`) và `ticketing_platform` (Flyway tối đa V11, 13 bảng, `payment_requests`/`checkin_records` = 0). Là snapshot cũ của kiến trúc đơn-instance, **lạc hậu so với Dev**. **Không được dùng làm đích**; giữ nguyên làm bằng chứng.
- Đích đề xuất: **volume mới đặt tên riêng** (ví dụ `reliable-event-ticketing_postgres-audit-target-data`), tạo ở AUTH-3.
- Volume khác chỉ liệt kê: `…_object-storage-data`, `…identity-service-keys`, `…ticketing-platform-keys` (khóa ký — phải giữ nguyên khi thay container); `qa-b08-live_*`, `techradar-*`, `test_postgres_data`, `b02-wp01-…` không thuộc phạm vi.
- Ghi chú: để kiểm tra tôi kéo image `alpine:latest` về máy (ảnh mới trên host, không ảnh hưởng dữ liệu).

## 5. Kafka (inventory chỉ đọc, không đổi gì)
- Broker `broker` (cp-kafka 7.5.0), PLAINTEXT, không SASL/authorizer, RF=1 (cấu hình auto-create topic không xác định được từ env).
- 10 topic nghiệp vụ, mỗi topic 1 partition, end offset: email-verification-requested 895, password-reset-requested 67, payment-completed 423, payment-failed 44, payment-refunded 0, ticket-issued 2297, ticket-resend-requested 0, ticket-reserved 11642, ticket-voided 350, waitlist-offered 125. Chưa có topic audit/DLT.
- 3 consumer group, không thành viên, lag 0: `ticketing-platform-catalog` (payment-*), `-checkin` (ticket-voided), `-notification` (6 topic).
- **Rủi ro cần xử lý ở AUTH-3**: dữ liệu broker nằm trên **volume ẩn danh** (`a0294a8d…`) và `/etc/kafka/secrets` cũng ẩn danh; tạo lại container bằng compose mới có thể sinh volume trống ⇒ mất topic/offset. Phải gắn lại đúng volume (hoặc sao lưu dữ liệu trước) khi nâng cấp SASL/SCRAM.
- **Sự cố xử lý thông tin (đã khắc phục)**: lệnh đầu tiên của tôi nhắm nhầm broker `qa-b08-live-broker-1` của SESSION-B08 (QA, không phải Dev) và in ra màn hình biến JAAS có mật khẩu broker-admin của stack QA đó. Tôi chỉ chạy lệnh chỉ-đọc, đã xóa file kết quả đó khỏi repo, xác minh repo không chứa chuỗi đó. Mật khẩu này thuộc stack QA tạm, nhưng đã hiện trong transcript phiên làm việc: khuyến nghị B08 xoay/hủy stack QA khi xong. Tôi không thay đổi gì trên broker B08.

## 6. Kiến trúc đích (theo quyết định Owner)
Một PostgreSQL instance, ba database độc lập `identity_service`, `ticketing_platform`, `audit_service`; volume đích riêng; hai volume cũ giữ nguyên; Kafka hiện tại giữ dữ liệu, nâng cấp SASL/SCRAM + ACL + audit topics + DLT. Múi giờ 49 dòng legacy identity **không mặc định UTC** — chờ quyết định riêng (xác nhận bằng chứng hoặc loại khỏi import).

## 7. Kế hoạch AUTH-3 (đề xuất — CHƯA thực hiện; cần Owner ủy quyền)
Thứ tự (mỗi bước có cổng kiểm tra; dừng và rollback nếu một cổng thất bại):
0. **Điều kiện**: Owner chốt (a) xử lý 49 dòng, (b) kế hoạch credential, (c) reader ngoài của hai bảng legacy, (d) các DB thử nghiệm cũ. Image build từ acceptance snapshot (SHA-256 manifest), không từ cây chung có BATCH-08.
1. **Đóng băng ghi**: dừng ứng dụng Dev (đã EXITED) — xác nhận không writer nào; ghi nhận trạng thái.
2. **Backup cuối tại cutover**: chạy lại `backup-and-verify.sh` cho 2 DB + dump globals + sao lưu volume Kafka (copy `:ro` hoặc tar) + manifest SHA-256; so khớp md5 từng bảng với AUTH-2 (dữ liệu không đổi ⇒ phải trùng; nếu khác, giải thích trước khi tiếp tục).
3. **Dựng PostgreSQL đích** (volume mới, instance riêng tên mới, cổng khác): chạy provisioning tạo role tách biệt (owner migration / runtime / audit reader…), ba database; mật khẩu **mới** sinh vào `.env` ignored (không commit, không in).
4. **Khôi phục** hai dump vào đích (DB rỗng đã xác minh); kiểm chứng như AUTH-2 (số hàng, md5 bảng, Flyway, constraint, trigger, ownership) + fingerprint tài chính khớp baseline (COMPLETED 320 / FAILED 30 / PENDING 1, voided 350, tickets…).
5. **Áp migration** trên đích: ticketing V20–V23, identity V6–V8, audit-service schema; không V24–V26 (BATCH-08). Flyway dùng role owner; kiểm checksum.
6. **Kafka**: sao lưu volume dữ liệu; nâng cấp broker giữ **cùng volume dữ liệu** + bật SASL/SCRAM, ACL, tạo user per-service (credential mới), audit topics + DLT; xác nhận 10 topic cũ và offset consumer group còn nguyên (so với mục 5).
7. **Cấu hình MOCK/FREE**: `TICKETING_PAYMENT_PROVIDER=mock`, `TICKETING_PAYMENT_VNPAY_ENABLED=false`, `TICKETING_PAYMENT_ALLOW_FORCE_OUTCOME` theo chính sách Dev (đã từng true), xóa VNPAY_* secret khỏi `.env` Dev; kiểm tra bằng `preflight-env.sh`; Flyway locations identity có `db/dev-seed`.
8. **Credential rotation**: rotate credential DB từng bị lộ + credential Kafka/SCRAM + mật khẩu role mới; vô hiệu hóa cái cũ sau khi dịch vụ mới ổn định; ghi nhận chỉ tên khóa.
9. **Khởi động dịch vụ từ image acceptance** trên hạ tầng đích; healthcheck; E2E deploy harness (105 PASS làm chuẩn) ở chế độ chỉ ghi vào bản đích.
10. **Kiểm chứng dữ liệu**: baseline tài chính, số lượng legacy, đồng bộ Kafka/relay; chưa tắt legacy writer (đó là AUTH-4/5/6).
**Rollback** (mọi bước trước khi tắt legacy writer): dừng stack đích; dịch vụ cũ vẫn dùng hai volume gốc chưa bị sửa; khôi phục broker từ bản sao volume nếu bước 6 lỗi; xóa chỉ tài nguyên đích theo tên chính xác; quay lại credential cũ nếu rotation lỗi. Backup cuối (bước 2) là điểm khôi phục.
**Không nằm trong AUTH-3**: import lịch sử (AUTH-4), tắt legacy writer, cutover, drop bảng legacy.
