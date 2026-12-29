# WP12-08 — Báo cáo triển khai Audit Query, Export, Replay và Self-audit

Ngày: 2026-12-16 · Trạng thái: **CHỜ TECHNICAL LEAD NGHIỆM THU** (chưa stage, commit, tag hay push) · Phạm vi: `backend/audit-service`, tài liệu, bằng chứng QA.

## 1. Đã triển khai

| Nhóm | Nội dung |
|---|---|
| Xác thực/phân quyền | JWT xác minh chữ ký qua JWKS của Identity; quyết định ADMIN lấy từ `POST /internal/v1/authority/check` của Identity **mỗi request** (không cache, fail closed: 401/403 → 403, lỗi khác → 503). Claim `roles` cũ trong JWT không bao giờ cấp quyền; claim `uid` không dùng làm actor (actor lấy từ câu trả lời của Identity). |
| Query | `GET /api/admin/audit/events` (lọc theo domain/action/outcome/actorId/resourceType+resourceId/correlationId/sourceService/from/to), timeline theo resource/actor, chi tiết event, correlation, ingestion-failures. Keyset cursor `(occurred_at, event_id)`, limit mặc định 50, tối đa 200, timeout truy vấn 5 giây, tham số lạ bị từ chối, lỗi problem+json với `code` đóng và không echo giá trị. |
| Freshness / reconciliation | `reconciliation/status`, `runs`, `items` (chỉ đọc, keyset). `asOf.completeness` luôn `NOT_ASSERTED` — thời điểm truy vấn không phải bằng chứng đối soát đầy đủ. |
| Export | csv/ndjson, trần `audit.query.export-max-rows` (vượt → 422, không cắt âm thầm), mỗi admin một export tại một thời điểm (409), header `X-Audit-Export-Id/Count/Sha256`, `nosniff`, `no-store`, không có cột payload; ô CSV bắt đầu bằng `= + - @ \t \r \n | %` được thêm tiền tố `'`. |
| Replay | `POST /api/admin/audit/replay` `{eventIds:[≤1000]}`; chỉ event có item `MISSING_IN_CENTRAL` đang mở mới đủ điều kiện, còn lại `NOT_ELIGIBLE`; kết quả từng event; 409 khi đang chạy, 503 khi reconcile tắt. |
| Self-audit (D-A12) | `AUDIT_SENSITIVE_READ`, `AUDIT_REPLAY_REQUESTED`, `AUDIT_EXPORT_CREATED` (SUCCESS/DENIED) ghi **trước** khi trả dữ liệu/thực hiện hành động, envelope hợp lệ theo contract (fingerprint + verifier), fail closed 503 nếu không ghi được; không đệ quy; list search và xem trạng thái vận hành chỉ có metric. Non-ADMIN trên route có self-audit được ghi DENIED trước khi trả 403. |
| Dữ liệu | Migration `V3__audit_query_support.sql` (sequence `audit_self_event_seq` + 6 index). **Chưa áp dụng vào Development dùng chung.** |
| Che dữ liệu nhạy cảm | Chi tiết event che các khóa password/secret/token/credential/authorization/api key/cookie; danh sách và export không trả before/after/metadata. |

Quản lý discrepancy: chỉ **điều tra** (đọc item, đọc event, replay có kiểm soát). Không có API đóng/xóa/ghi đè; bản ghi CONFLICT/ORPHAN giữ nguyên. **Workflow review/acknowledge có ghi justification CHƯA triển khai** — cần quyết định của TL nếu muốn làm.

## 2. Bằng chứng thực tế (đã chạy)

| Kiểm tra | Kết quả |
|---|---|
| `AuditQueryApiIT` (mới) | **12/12 PASS**: authz (USER/ORGANIZER/locked/denied/unavailable/roles cũ), DENIED self-event, keyset có trùng timestamp + insert đồng thời, từng filter + loại payload, request sai/không echo, detail/correlation với JWT legacy và uid giả, fail closed khi sequence self-audit cạn, export (trần, hash, CSV injection, ndjson, 422), discrepancy chỉ đọc, replay (eligibility, idempotent, giới hạn, nguồn down), quyền DB + index, scrub/CsvSafety |
| `AuditSchemaIT` | 9/9 PASS (sau khi cập nhật 2 assertion cũ: lịch sử Flyway 1,2,**3**; `/actuator/env`,`heapdump` nay trả 401/403/404 thay vì 404) |
| Toàn bộ audit-service (lần chạy trước khi sửa 2 test trên) | `IngestionKafkaIT` 7, `IngestionProcessorIT` 5, `TransactionRulesIT` 4, `ReconciliationIT` 11, `HttpSourceClientTest` 5, `audit-contract` 70 — đều PASS; hai IT lỗi được sửa rồi chạy lại riêng: PASS |
| E2E với Identity thật (`docs/qa/centralized-audit/phase08/e2e/query-run-final.log`) | **27 ASSERT PASS, `FAILED: []`**: no token 401, USER/ORGANIZER 403, ADMIN list 200, keyset duyệt 22 event không trùng, detail ghi self event trước khi trả, USER detail ghi DENIED, export header đầy đủ + ghi `AUDIT_EXPORT_CREATED`, replay NOT_ELIGIBLE + ghi `AUDIT_REPLAY_REQUESTED`, **đổi role qua API admin của Identity → cùng token vẫn mang ADMIN nhưng bị 403**, Identity dừng → 503, Identity lên lại → hồi phục. Không còn container `qa-b12-e2e-*`. |

Chưa thực hiện: **full reactor regression** (hoãn theo quyết định; bắt buộc ở WP12-10/cutover). Identity/Ticketing không đổi trong WP này nên không chạy lại test của hai service.

## 3. Giới hạn và khác biệt cần TL biết

1. **Cấu trúc thư mục audit-service không hexagonal** như identity/ticketing (`ingest/persistence/reconcile/query/security`). Đây là lựa chọn của tôi, không do yêu cầu; đề xuất đăng ký “architecture conformance” vào BATCH-12B, không refactor giữa WP.
2. **Thêm dependency** `spring-boot-starter-oauth2-resource-server` (+ test `spring-security-test`) vào audit-service — cùng mẫu đang dùng ở các service anh em; cần TL xác nhận.
3. Self event **không lưu số dòng/bộ lọc** vì allowlist đã duyệt không có trường payload; muốn lưu phải đổi contract.
4. DENIED self-audit chưa có ngân sách chống flood.
5. 409 (export/replay đồng thời) chưa được kiểm thử đồng thời; trần export 10000 là placeholder cần số liệu workload.
6. Chưa nối compose/.env/nginx cho các biến `AUDIT_JWT_JWK_SET_URI`, `AUDIT_AUTHORITY_BASE_URL`, `AUDIT_INTERNAL_AUTHORITY_SHARED_SECRET` (chỉ có trong `application.properties` và harness E2E).
7. E2E dùng Identity thật nhưng DB/Kafka là container thử nghiệm riêng; lần đổi role dùng API admin thật của Identity.

## 4. Nghĩa vụ còn mở (đã đăng ký)

- **Bắt buộc khi triển khai:** điều phối reconcile đa instance (ưu tiên PostgreSQL run lease + bảo vệ stale owner, không giữ transaction qua network call, không thêm Redis/hạ tầng chỉ để khoá).
- BATCH-14: benchmark hiệu năng/độ trễ phục hồi reconcile.
- WP12-10: xác minh 70 outcome record còn lại (chỉ 5 là `VERIFIED_TEST_ASSERTED`; không nâng cấp từ tên action/outcome trong file test).
- Giải thích R6 (Kafka session timeout) vẫn **chưa được xác minh**.
- `SOURCE_UNAVAILABLE` chỉ đóng khi run COMPLETED sau đó xác minh được nguồn và phạm vi đối soát.
- BATCH-12B giữ nguyên là phạm vi nghiệm thu bắt buộc; BATCH-13 sở hữu UI; V3 phải được áp dụng có phê duyệt.

## 5. Truy vết nhanh

Doc 17 (ghi chú trạng thái triển khai ở cuối file) · mã: `backend/audit-service/src/main/java/com/ticketing/audit/{query,security,reconcile}` · test: `AuditQueryApiIT`, `AuditSchemaIT` · bằng chứng: `docs/qa/centralized-audit/phase08/e2e/`.

**Dừng tại checkpoint WP12-08, chờ quyết định của Technical Lead.**
