# BATCH-12 — Báo cáo sẵn sàng AUTH-1 (chưa thực thi trên Development dùng chung)

Trạng thái: **AUTH-1 READY — đang chờ Project Owner ủy quyền rõ ràng**. Chưa kết nối, đọc hay thay đổi bất cứ thứ gì trên Development dùng chung. Không stage/commit/tag/push. Không chạy lại full regression (không có thay đổi backend nào làm mất hiệu lực snapshot nghiệm thu).

## 1. Snapshot nghiệm thu được giữ nguyên
- Kiểm tra lại bằng SHA-256: 796/796 file backend/docker/scripts của cây `…-acceptance-b12` khớp `phase12/acceptance-snapshot-manifest.txt`. Không có thay đổi BATCH-08 nào lọt vào.
- Ngoại lệ có chủ ý duy nhất: lớp phủ frontend F8-21 (bên dưới), ghi riêng trong `phase13/f8-21-overlay-manifest.txt`; `frontend/package.json` trong bản sao nay khác manifest gốc đúng ở dòng `test:unit`.

## 2. F8-21 (Service Worker) — đã tích hợp vào bản sao nghiệm thu frontend
`checkinPwa.js` + `tests/checkinPwa.test.mjs` + dòng `test:unit` (độc lập với mã offline của B08, theo xác nhận của SESSION-B08). Đã chạy: `npm ci`, `npm run test:unit` **41/41 pass** (gồm 2 test F8-21 build thật), `npm run lint` sạch, `npm run build` thành công (chỉ có cảnh báo kích thước chunk có sẵn). Bằng chứng băm: `f8-21-overlay-manifest.txt`. Chưa áp vào cây dùng chung (việc của B08, sẽ không stage).

## 3. Hợp đồng AE-OFF (cho baseline tích hợp BATCH-08, **không** chạm snapshot BATCH-12)
Đã áp dụng vào cây dùng chung sau xác nhận của B08: catalog (58 action: đổi tên TERMINATING→STATE_CHANGED, CERTIFICATE_ISSUED→OFFLINE_SNAPSHOT_CREATED, resource OFFLINE_OBSERVATION cho AE-OFF-007, bỏ CERTIFICATE_SUPERSEDED và AUTHORITATIVE_ADMISSION_RESULT, thêm AE-OFF-012), allowlist đúng map của B08, 3 bản catalog (main, golden, docs/qa) giống nhau; schema không phải đổi (DEVICE/OBSERVED/OFFLINE đã có). Sửa lỗi domain: `JdbcAuditRecorder.domainOf` gán `CATALOG` cho mọi action offline → nay `OFFLINE` (+ `DomainOfCatalogTest` đối chiếu mọi action ticketing với catalog). Giữ AE-OFF-001 `SUCCESS|DENIED` và AE-OFF-008 `SUCCESS|FAILURE` để không giảm phủ MANDATORY.
Test chạy: `OfflineContractDeltaTest` 2/2 (verifier thật chấp nhận 9 dạng sự kiện, từ chối action đã loại, `evidence_ref` tự do và sai outcome), AllowlistCoverageTest, GoldenSyncTest, `IngestionProcessorIT` 6/6, `AuditSchemaIT` 9/9. Fixture golden không đổi (vẫn hợp lệ). **Chưa chứng minh**: B08 phát đúng các dạng đó qua ledger thật (IT của họ dùng AuditPort giả) — việc của B08.

## 4. AUTH-1 — script chỉ-đọc đã xác minh trên PostgreSQL 16 cô lập
(schema trước cutover: identity V1/V4/V5, ticketing V1..V21; container tạm đã gỡ)
- `preflight.sh` + `preflight-identity.sql` + `preflight-ticketing.sql`: chạy rc=0; đầu ra kỳ vọng lưu ở `phase13/auth1-isolated-verification/expected-preflight-*.txt` (số liệu hạt giống: 3 dòng admin_user_audit → 2 đủ điều kiện, 2 security_event → 1 đủ điều kiện, chưa có đối tượng audit).
- Chỉ-đọc: giao dịch `BEGIN READ ONLY … ROLLBACK`; chứng minh ghi bị từ chối (`readonly-proof.txt`, số user không đổi). Giới hạn: `statement_timeout` 20 s, `lock_timeout` 2 s, idle 60 s, `LIMIT` mọi danh sách, 90 s tổng.
- Không lộ credential: không có tham số mật khẩu, không đọc `pg_authid`, lọc che chuỗi kết nối; `preflight-env.sh` chỉ in **tên** biến môi trường (giá trị chỉ cho danh sách không bí mật) — container giả chứa `DB_PASSWORD`/`*_API_KEY` không bị lộ (0 lần xuất hiện).
- Thu thập khi được ủy quyền: danh mục DB/schema/owner/role/trigger, lịch sử Flyway + checksum, số lượng legacy, kiểu timestamp + bằng chứng múi giờ (múi giờ PostgreSQL, giờ trong container, ghi chú hồ sơ), tồn kho ledger (nếu có), điều kiện đủ điều kiện migrate, baseline tài chính (payment_requests, provider_events, voided_tickets, tickets), cấu hình triển khai (container, volume, ENV an toàn).
- **Chưa kiểm chứng**: phần Kafka (liệt kê topic/ACL cần thông tin xác thực SCRAM; script chỉ đọc metadata container). Cần chủ sở hữu quyết định có cấp credential chỉ-đọc cho AUTH-1 hay không. Script chưa chạy trên schema thật của Development (khác biệt dự kiến nêu trong runbook §9).

## 5. AUTH-2…AUTH-6 (đã chuẩn bị, không tự chạy)
Runbook §11: bảng điều kiện/bằng chứng từng cổng. `backup-and-verify.sh` (AUTH-2) đã chạy trên DB cô lập: dump + SHA-256 + khôi phục vào container tạm + so sánh đúng số dòng từng bảng → identity 8 bảng, ticketing 17 bảng khớp. Không migration trước khi khôi phục được xác minh; giữ volume PostgreSQL; MOCK/FREE giữ nguyên, VNPay tắt; không drop bảng legacy. Dòng chưa giải quyết (`TIMEZONE_UNRESOLVED`, `CONFLICT`) được báo riêng và cutover **không** được tuyên bố hoàn tất khi còn tồn tại (§10). Xoay vòng credential Development đã lộ: quy trình trong §11, thực hiện ở AUTH-3.

## 6. Việc cần Project Owner
1. **Ủy quyền AUTH-1** (chạy preflight chỉ-đọc 2 DB + `preflight-env.sh` cho các container Development hiện có). Tôi sẽ chạy đúng như trên, không sửa gì.
2. Quyết định có cấp credential Kafka chỉ-đọc cho AUTH-1 không (nếu không, phần Kafka ghi "không đánh giá").
3. Xác nhận múi giờ nguồn của hai bảng identity (nếu bằng chứng AUTH-1 không đủ) và các reader ngoài repo của `admin_user_audit` / `security_event`.

Ghi chú vận hành: một lệnh dọn dẹp quá rộng của tôi (`docker volume prune`) đã bị bộ phân loại tự động chặn và không chạy; tôi chỉ gỡ đúng các container/volume `qa-b12-auth1-*` do mình tạo (kiểm tra còn 0).
