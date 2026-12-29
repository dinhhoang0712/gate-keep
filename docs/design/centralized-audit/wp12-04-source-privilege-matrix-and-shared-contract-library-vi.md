# WP12-04 — Ma trận quyền DB nguồn (cho WP12-09) và đề xuất thư viện hợp đồng dùng chung

Tài liệu này không đổi mã hay cấu hình; nó chốt đầu vào cho WP12-09 và cho điểm tích hợp chung.

## A. Giới hạn của bảo vệ append-only hiện tại (phải ghi nhận)
`audit_source_event` được bảo vệ bằng trigger (`BEFORE UPDATE OR DELETE` theo hàng và `BEFORE TRUNCATE`). Hiện tại tài khoản ứng dụng Identity (`identity_app`) **sở hữu** bảng. Chủ sở hữu bảng có thể: `ALTER TABLE … DISABLE TRIGGER`, `DROP TRIGGER`, `DROP/ALTER FUNCTION audit_source_event_reject_mutation`, `DROP TABLE`, hoặc `ALTER TABLE … OWNER`. Vì vậy trigger **chỉ chống được lỗi lập trình và câu lệnh DML nhầm**, KHÔNG chống được kẻ có quyền chạy DDL bằng chính tài khoản runtime (ví dụ khi ứng dụng bị chiếm quyền thực thi SQL). Test của WP12-04 chủ động dùng quyền DDL này (vô hiệu hoá trigger để dọn dữ liệu test) — đó là minh chứng tính khả thi, không phải lỗ hổng bổ sung.

Kết luận: **trigger là lớp phòng thủ thứ hai, không phải ranh giới bảo mật.** Ranh giới bảo mật phải là phân tách vai trò DB ở triển khai cuối.

## B. Mô hình vai trò cho triển khai cuối (đề xuất)
| Vai trò | Dùng bởi | Sở hữu | Mục đích |
|---|---|---|---|
| `identity_owner` (NOLOGIN hoặc chỉ dùng cho migration) | Flyway / pipeline migration | tất cả bảng, hàm, trigger của schema | chạy DDL; **không** dùng khi ứng dụng chạy |
| `identity_runtime` | ứng dụng Identity | không sở hữu bảng nào trong nhóm audit | DML tối thiểu |
| `identity_audit_relay` (tuỳ chọn, tách khỏi runtime nếu relay chạy tiến trình riêng) | Audit Relay | không | claim/ack trạng thái giao |
| `audit_reader` (tuỳ chọn) | công cụ đối soát/BATCH-12B importer | không | chỉ SELECT |

Ma trận quyền (theo bảng):

| Đối tượng | identity_owner | identity_runtime | identity_audit_relay | audit_reader |
|---|---|---|---|---|
| `audit_source_event` | OWNER (DDL) | **INSERT, SELECT**; không UPDATE/DELETE/TRUNCATE/TRIGGER/REFERENCES | SELECT | SELECT |
| `audit_source_event_source_seq_seq` | OWNER | USAGE (nextval) | — | — |
| `audit_delivery_state` | OWNER | INSERT (hàng PENDING khi ghi sự kiện), SELECT | SELECT, **UPDATE (status, claim_*, lease_*, attempts, next_attempt_at, last_error, published_at, updated_at)** | SELECT |
| hàm `audit_source_event_reject_mutation` | OWNER | EXECUTE không cần (trigger chạy theo chủ bảng) | — | — |
| `users`, `user_roles`, `refresh_tokens`, `user_tokens`, `admin_user_audit`, `security_event`, outbox | OWNER | quyền DML hiện có (giữ nguyên) | — | — |
| `flyway_schema_history` | OWNER | — | — | — |

Nguyên tắc:
1. Vai trò runtime **không sở hữu** bảng sổ cái bất biến; `ALTER DEFAULT PRIVILEGES` của owner chỉ cấp INSERT/SELECT cho bảng sự kiện.
2. **Quyền trạng thái giao (mutable) tách khỏi quyền sự kiện (immutable)**: UPDATE chỉ tồn tại trên `audit_delivery_state` và chỉ cho vai trò relay (hoặc runtime nếu relay chạy trong cùng tiến trình ở giai đoạn đầu — khi đó phải ghi rõ là quyền rộng hơn tối thiểu).
3. Giữ trigger như lớp bảo vệ thứ hai; cân nhắc `ALTER TABLE … ENABLE ALWAYS TRIGGER` để trigger vẫn chạy trong phiên `session_replication_role = replica`.
4. Flyway chạy bằng `identity_owner` (hoặc `spring.flyway.user/password` riêng), ứng dụng chạy bằng `identity_runtime`. Yêu cầu thay đổi cấu hình deploy/Docker Compose → là hợp đồng dùng chung, cần phối hợp.
5. Trong Dev hiện nay một tài khoản vừa sở hữu vừa chạy ứng dụng; đó là **hiện trạng được chấp nhận chỉ cho Development**, không được sao chép sang môi trường có yêu cầu bất biến.

## C. Kiểm chứng đề xuất cho WP12-09
- Test với `identity_runtime`: INSERT vào sổ cái thành công; UPDATE/DELETE/TRUNCATE/DROP TRIGGER/ALTER TABLE bị từ chối vì thiếu quyền (không phải do trigger).
- Test với `identity_audit_relay`: UPDATE `audit_delivery_state` thành công; mọi ghi vào `audit_source_event` bị từ chối.
- Test migration chạy bằng owner trên DB sạch và nâng cấp.
- Kiểm tra Spring không mở kết nối nghiệp vụ bằng owner.

---

# Thư viện hợp đồng audit dùng chung (đồng ý về nguyên tắc; HOÃN trích xuất)

Trạng thái: **chưa trích xuất.** Không thực hiện trích xuất liên dịch vụ khi WP12-05 đang sửa Ticketing Platform. Trích xuất phối hợp tại checkpoint tích hợp.

## 1. Lớp ứng viên (hiện nhân bản y hệt, chỉ khác package)
| Lớp | Nơi hiện có | Ghi chú |
|---|---|---|
| `CanonicalJson` | audit-service, identity-service | canonical hoá kiểu RFC 8785 + SHA-256 |
| `CanonicalTimestamp` | cả hai | chuẩn hoá thời gian vi giây UTC |
| `StrictJsonParser` | cả hai | từ chối khoá trùng, số không an toàn |
| `JsonNull` | cả hai | phân biệt null JSON và vắng mặt |
| `JsonSchemaSubset` | cả hai | tập con JSON Schema dùng cho envelope |
| `PayloadAllowlist` | cả hai | đọc allowlist theo hành động, fail-closed |
| `EnvelopeVerifier` | cả hai | schema + allowlist + kích thước + fingerprint |
| `ContractException` | cả hai | mã lỗi hợp đồng |

Ticketing hiện có hoặc sắp có bản sao thứ ba (`ticketing-platform/.../shared/infrastructure/audit`, `resources/contract`) — cần phối hợp với phiên WP12-05 để không phân kỳ.

## 2. Tài nguyên dùng chung
- `audit-event-schema.json`: bản của audit-service, identity-service và QA phải **byte-identical** (hiện được kiểm bằng test so sánh). Nguồn chân lý: `docs/qa/centralized-audit/audit-event-schema.json` cho tới khi thư viện sở hữu nó.
- `payload-allowlist.json`: **KHÔNG dùng chung** — mỗi service sở hữu allowlist hành động của mình; audit-service giữ bản hợp nhất 57/57. Cần một test đối soát (allowlist của service ⊆ allowlist trung tâm, cùng khoá).
- Vectors: `docs/qa/centralized-audit/canonicalization-vectors.json` (34 vector, đối chiếu tham chiếu Python/Node) — thư viện nên mang theo bản sao hoặc tham chiếu có kiểm tra checksum.

## 3. Ranh giới phụ thuộc
- Thư viện thuần Java, **chỉ phụ thuộc Jackson** (đã có ở cả ba service) — không Spring, không JDBC, không Kafka, không Micrometer.
- Không chứa: recorder, relay, actor resolver, cấu hình Spring, SQL/migration (mỗi service giữ riêng vì gắn với giao dịch/schema của service).
- Phiên bản hoá: `contract-version` = `schemaVersion` của envelope (1.0). Thay đổi tương thích ngược → minor; mọi thay đổi canonical hoá hoặc fingerprint là phá vỡ → major và cần vector mới.
- Hình thức đóng gói (cần TL duyệt, vì là module/phụ thuộc mới theo AGENTS.md): module Maven dưới `backend/audit-contract` được cài vào `.m2` hoặc reactor; các service tham chiếu bằng phiên bản cố định. Cần tính tới việc từng service hiện build độc lập bằng `mvnw` riêng và Docker build context.

## 4. Kế hoạch trích xuất tại checkpoint tích hợp
1. Đóng băng: WP12-05 merge/nghiệm thu, không có sửa đổi chồng lấn.
2. Tạo module, chuyển `CanonicalizationVectorsTest` + test schema/allowlist sang module (chạy ở đó).
3. Đổi import ở audit-service, identity-service, ticketing-platform trong cùng một thay đổi phối hợp; xoá bản sao.
4. Chạy lại các bộ test hợp đồng ở cả ba service + IT của relay/ingest; so sánh fingerprint các sự kiện mẫu trước/sau (phải trùng bit).
5. Rủi ro cần kiểm: Docker build context, thứ tự build, phiên bản Jackson.

## 5. Đã làm ở WP12-04 để giảm rủi ro phân kỳ
Bản của Identity là sao chép nguyên văn (đổi package duy nhất) và được kiểm bằng cùng 34 vector (`CanonicalizationVectorsTest`, 35 test) và test lược đồ giống hệt.
