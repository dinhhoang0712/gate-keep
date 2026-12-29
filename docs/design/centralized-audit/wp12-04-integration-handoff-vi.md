# WP12-04 — Handoff tích hợp (sau quyết định đóng của TL)

Trạng thái WP12-04: **ACCEPTED_WITH_DEFERRED_INTEGRATION_ITEMS.** Bằng chứng checkpoint được chấp nhận: 80 unit + 47 integration test của Identity (`identity-verify-closure-summary.txt`). Tài liệu này chỉ là handoff: **không có thay đổi mã/hợp đồng nào được thực hiện** sau quyết định. Không sửa Ticketing Platform, Audit Service, file hợp đồng dùng chung; không áp dụng migration Dev; không stage/commit/tag/push. BATCH-12B (nhập lịch sử) và kiểm tra tuân thủ kiến trúc đầy đủ vẫn là phạm vi nghiệm thu bắt buộc.

## 1. Quyết định đã duyệt và cách ghi nhận
| # | Quyết định TL | Ghi nhận / hệ quả cho tích hợp |
|---|---|---|
| 1 | Gộp denial ẩn danh: duyệt có điều kiện, **chỉ cho lưu lượng ẩn danh được phân loại rõ là SUPPLEMENTARY** | §2 |
| 2 | Duyệt delta hợp đồng DENIED cho register, forgot-password, verification-resend, refresh-token | §3 (đề xuất tích hợp, chưa sửa tệp dùng chung) |
| 3 | Chính sách ghi audit bền thống nhất: SUCCESS bắt buộc trong giao dịch nghiệp vụ; DENIED/FAILURE ngoài giao dịch đã hoàn tất, có guard "không có giao dịch", ưu tiên REQUIRED sau guard, không dựa vào REQUIRES_NEW lồng | §4 |
| 4 | Khoá phân vùng Kafka theo `resourceType` + `resourceId` với mã hoá chuẩn an toàn; dự phòng `eventId`; không tuyên bố thứ tự toàn cục/thứ tự commit nghiệp vụ | §5 |
| 5 | `actor_id_source`: chỉ là provenance tuỳ chọn nếu hợp đồng chuẩn cho phép | §6 |
| 6 | Trích xuất thư viện hợp đồng chung: vẫn hoãn tới checkpoint tích hợp phối hợp | §7 |

## 2. Gộp denial ẩn danh — phạm vi và giới hạn (quyết định 1)
**Phạm vi được duyệt.** Chỉ lưu lượng ẩn danh được phân loại SUPPLEMENTARY trong catalog mới được đưa qua `AnonymousDenialBudget`. Hiện chỉ `LOGIN` (AE-IDN-002, class SUPPLEMENTARY) đi qua nó, với các lý do `UNKNOWN_ACCOUNT`, `ACCOUNT_LOCKED`, `ACCOUNT_THROTTLED` của yêu cầu chưa xác thực. **Không bao giờ** đi qua ngân sách: ACCOUNT_LOCKED, ADMIN_PASSWORD_THROTTLED (MANDATORY, ghi nguyên tử cùng giao dịch khoá), sự kiện quản trị (ROLE_CHANGED, ACCOUNT_STATUS_CHANGED), PASSWORD_RESET_COMPLETED, và LOGIN DENIED sai mật khẩu của tài khoản đã biết (ghi cùng bộ đếm, bị chặn bởi chính sách khoá). Mọi sự kiện xác thực/bảo mật bắt buộc không được bị loại âm thầm.

**Giới hạn đã biết của gộp trong bộ nhớ (phải ghi nhận):**
1. Ngân sách là **theo tiến trình**: N instance ⇒ N ngân sách riêng, tổng có thể gấp N lần.
2. Bộ đếm phần bị gộp nằm trong bộ nhớ: **mất khi tiến trình sập/khởi động lại** trước khi sự kiện tổng hợp được ghi (tối đa một cửa sổ, mặc định 60 s, cộng chu kỳ quét 15 s). Sự kiện đầy đủ đã ghi trước đó không bị ảnh hưởng.
3. Cửa sổ cố định: tấn công canh biên cửa sổ có thể tạo tới 2× ngân sách quanh ranh giới.
4. Sự kiện tổng hợp chỉ chứa số lượng, không chứa danh tính hay phân bố (cố ý, để tải trọng bị chặn).
5. Nếu ghi sự kiện tổng hợp thất bại, số đếm được giữ cho cửa sổ sau; nếu tiến trình sập trước đó thì mất.
6. Không có giới hạn tốc độ ở lớp vào (IP/gateway); dựa vào throttle theo tài khoản và ngân sách.

**Việc đăng ký cho WP12-09/BATCH-14:** (a) tổng hợp bền (bảng/bộ đếm trong DB, dùng chung giữa instance), (b) xác minh giới hạn tốc độ tại ingress/gateway (lưu ý mọi yêu cầu cùng IP nguồn sau gateway nên cần khoá theo header tin cậy đã cấu hình), (c) thử tải cho ngân sách và độ trễ ghi, (d) rà soát phân loại SUPPLEMENTARY/MANDATORY của từng hành động trước khi cho qua ngân sách.

**Thay đổi Identity dự kiến (tích hợp):** thêm guard trong `AnonymousDenialBudget.recordDenied` chỉ chấp nhận hành động có class SUPPLEMENTARY (danh sách cố định, fail-closed) để không ai vô tình đưa sự kiện bắt buộc qua ngân sách.

## 3. Đề xuất delta hợp đồng DENIED (quyết định 2) — chưa sửa tệp dùng chung
Đề xuất cho người điều phối hợp đồng. Mỗi dòng: hành động (action), kết quả (outcome), lý do (reasonCode), trường payload được phép. Tất cả: actor = `UNAUTHENTICATED` với `actor.id = null`, trừ khi nêu khác; không có email, IP, token, chuỗi do người gọi cung cấp; giá trị chỉ là số/liệt kê.

| Hành động | Trạng thái catalog | Kết quả mới | reasonCode | resource | Trường payload (metadata) |
|---|---|---|---|---|---|
| `USER_REGISTERED` (AE-IDN-001) | có; hiện chỉ SUCCESS | `DENIED` | `RATE_LIMITED` | USER, id null | `window_seconds` |
| | | `DENIED` | `EMAIL_ALREADY_REGISTERED` | USER, id null (không lộ id tài khoản đã có) | — |
| | | `DENIED` | `PASSWORD_POLICY` | USER, id null | — |
| `PASSWORD_RESET_REQUESTED` (AE-IDN-010) | có; hiện chỉ SUCCESS | `DENIED` | `RATE_LIMITED` | USER, id null | `window_seconds` |
| `EMAIL_VERIFICATION_REQUESTED` (**hành động mới**, resend) | chưa có | `SUCCESS` (phát hành lại), `DENIED` | `RATE_LIMITED` | USER (id tài khoản khi SUCCESS; null khi DENIED chưa xác thực) | `window_seconds`; SUCCESS: `token_ttl_seconds`... (xem lưu ý) |
| `TOKEN_REFRESHED` (**hành động mới**, refresh token) | chưa có | `SUCCESS`, `DENIED` | `INVALID_REFRESH_TOKEN`, `ACCOUNT_LOCKED` | USER (id tài khoản khi đã xác định bởi token; null nếu token không hợp lệ) | `auth_method` = `REFRESH_TOKEN` |
| `LOGIN` (AE-IDN-002) | có | `DENIED` (đã triển khai) + lý do mới `ANONYMOUS_DENIAL_OVERFLOW` | `INVALID_CREDENTIALS`, `UNKNOWN_ACCOUNT`, `ACCOUNT_LOCKED`, `ACCOUNT_THROTTLED`, `ANONYMOUS_DENIAL_OVERFLOW` | USER, id tài khoản đích khi do server tra ra, ngược lại null | `auth_method`, `failed_attempts`, `suppressed_count`, `window_seconds` |

Lưu ý/điểm cần người điều phối chốt:
- Tên hai hành động mới (`EMAIL_VERIFICATION_REQUESTED`, `TOKEN_REFRESHED`) là đề xuất; nếu catalog muốn dùng hành động hiện có thì phải nêu rõ. Với hai hành động mới cần thêm vào catalog (57 → 59), allowlist trung tâm (audit-service) và `payload-allowlist.json` của Identity.
- Với `EMAIL_VERIFICATION_REQUESTED` SUCCESS không đề xuất trường metadata ngoài `token_ttl_seconds` nếu chưa có hợp đồng; nên bắt đầu với DENIED + SUCCESS không payload.
- Phân loại lớp (MANDATORY/SUPPLEMENTARY) cho từng dòng cần TL ghi trong catalog; các từ chối ẩn danh theo IP (`RATE_LIMITED`) là ứng viên SUPPLEMENTARY và được phép qua ngân sách chỉ khi catalog ghi rõ như vậy.
- Từ chối do `RateLimitFilter` xảy ra trước controller, nên điểm bắt nằm ở filter (không có giao dịch hoạt động ⇒ `recordDurably` hợp lệ) hoặc qua một hook chung; không tính IP vào payload.
- Chưa thay đổi `audit-event-schema.json` (kết quả DENIED/FAILURE/SUCCESS đã hợp lệ ở mức schema); thay đổi chỉ ở catalog + allowlist.

## 4. Chính sách ghi audit bền thống nhất (quyết định 3)
Quy tắc:
1. SUCCESS bắt buộc: `recordInTransaction` (MANDATORY) trong giao dịch nghiệp vụ hiện có.
2. DENIED/FAILURE bền: chạy **sau** khi giao dịch nghiệp vụ đã kết thúc và nhả kết nối.
3. Guard tường minh "không có giao dịch hoạt động": giữ `TransactionSynchronizationManager.isActualTransactionActive()` ⇒ ném lỗi.
4. Sau guard, dùng `PROPAGATION_REQUIRED` (tạo giao dịch mới vì không có giao dịch ngoài) thay cho `REQUIRES_NEW`. Do guard bảo đảm không có giao dịch ngoài, hành vi bằng REQUIRES_NEW nhưng không để lại đường dẫn lồng nhau nếu guard bị gỡ nhầm.
5. Không dựa vào REQUIRES_NEW lồng.

Hiện trạng Identity và thay đổi dự kiến:
- `IdentityAuditRecorder.recordDurably`: dòng `template.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW)` → đổi `PROPAGATION_REQUIRED` (giữ guard). Test `AuditLedgerIT.durableRecordingRefusesToRunInsideATransaction…` và `connectionPoolOfTwo…` phải tiếp tục pass; thêm test khẳng định không tạo giao dịch lồng.
- `AccountLockoutRecorder` (`@Transactional(propagation = REQUIRES_NEW)` ở hai phương thức): đây là **giao dịch nghiệp vụ** của bộ đếm đăng nhập sai (gọi từ `login`, vốn cố ý không transactional), không phải ghi audit lồng; sự kiện audit của nó dùng `recordInTransaction` trong chính giao dịch đó. Không phải REQUIRES_NEW lồng, nhưng phải được rà trong checkpoint tích hợp để xác nhận (và có thể đổi sang REQUIRED khi `login` đảm bảo không có giao dịch ngoài, đồng thời giữ khoá advisory). Chỉ thay nếu IT pool starvation hiện có vẫn pass.
- Ticketing hiện dùng REQUIRED + guard (open-in-view) — thống nhất với chính sách này.

## 5. Khoá phân vùng Kafka (quyết định 4)
Quy tắc đề xuất: `key = resourceType + "|" + encode(resourceId)`; nếu `resourceId` null/rỗng thì `key = eventId` (chuỗi UUID thường).
- `resourceType`: tập liệt kê chữ HOA/gạch dưới, không cần mã hoá.
- `encode`: UTF-8 percent-encoding theo RFC 3986 (giữ nguyên `A-Za-z0-9-._~`, mã hoá mọi ký tự khác, đặc biệt `|`, `%`, khoảng trắng, ký tự điều khiển, ký tự không ASCII), độ dài sau mã hoá bị chặn (≤ 128 ký tự; dài hơn ⇒ dùng `eventId`). UUID không bị ảnh hưởng nên khoá Identity (`USER|<uuid>`) và Ticketing (`resourceType|resourceId`) trùng định dạng.
- Tác dụng: các sự kiện cùng tài nguyên vào cùng phân vùng, giữ thứ tự **nhận tại broker theo phân vùng** cho từng khoá. **Không** tuyên bố thứ tự toàn cục, không tuyên bố thứ tự commit nghiệp vụ (relay at-least-once; claim đồng thời và retry có thể đảo thứ tự phát; `source_seq` chỉ là thứ tự phát hiện).
- Tính phân bố: khoá theo tài nguyên có thể tạo điểm nóng với tài nguyên rất sôi động; đo ở BATCH-14.

Thay đổi Identity dự kiến: `AuditRelay.runOnce` hiện gọi `sender.send(topic, c.eventId().toString(), envelope)` ⇒ tính khoá từ envelope (đọc `resource.type`/`resource.id`) bằng một hàm tiện ích dùng chung `PartitionKeys.of(envelopeJson)`; sửa `AuditLedgerIT.publishedEnvelopeIsTheStoredOneAndVerifies` (đang khẳng định khoá = eventId) và `AuditRelayKafkaIT` (kiểm tra khoá). Audit-service phải chấp nhận cả hai kiểu khoá (idempotency vẫn theo `eventId` trong envelope, không theo khoá Kafka).

## 6. `actor_id_source` (quyết định 5)
Hiện Identity phát `metadata.actor_id_source` trong ROLE_CHANGED và ACCOUNT_STATUS_CHANGED (giá trị `AUTHORITY`, `UID_CLAIM`, `AUTHORITY_LOOKUP`, `SELF`, `SYSTEM`, `NONE`); Ticketing không phát. Chỉ giữ như **provenance tuỳ chọn** nếu hợp đồng chuẩn cho phép khoá này. Việc cần: người điều phối quyết định (a) đưa `actor_id_source` vào hợp đồng chuẩn như metadata tuỳ chọn có tập giá trị liệt kê, hoặc (b) bỏ khỏi Identity. Cho tới khi có quyết định, Identity giữ nguyên (không thay đổi), allowlist của Identity là nơi duy nhất khai báo.
Thay đổi Identity dự kiến nếu (b): `AdminUserApplicationService`, `AuditedAdminUserUseCases` (bỏ `actor_id_source`), `payload-allowlist.json`, các assert trong `IdentityAuditIntegrationIT`.

## 7. Trích xuất hợp đồng chung — vẫn hoãn (quyết định 6)
Không làm khi WP12-05 còn đang sửa Ticketing. Sau khi gộp các khác biệt đã biết (Ticketing có `PayloadAllowlist.withDelta/keysMissingFrom/keys/actions`, `EnvelopeVerifier.defaultVerifier` hợp nhất tệp delta `ticketing-payload-allowlist-delta.json`; Identity không dùng delta).

**Tệp Identity dự kiến thay đổi khi trích xuất:**
- Xoá/chuyển sang thư viện: `src/main/java/com/ticketing/identity/audit/contract/{CanonicalJson,CanonicalTimestamp,ContractException,EnvelopeVerifier,JsonNull,JsonSchemaSubset,PayloadAllowlist,StrictJsonParser}.java`.
- Đổi import: `audit/IdentityAuditRecorder.java`, các test `src/test/java/com/ticketing/identity/audit/contract/{CanonicalizationVectorsTest,ContractFixtures,IdentityAllowlistCoverageTest}.java`, `audit/relay/AuditLedgerIT.java`, `audit/relay/AuditRelayKafkaIT.java`.
- Tài nguyên: `src/main/resources/contract/audit-event-schema.json` (nguồn sang thư viện, có kiểm byte-identical), `payload-allowlist.json` (giữ ở Identity), tệp vector `docs/qa/centralized-audit/canonicalization-vectors.json` (tham chiếu).
- `pom.xml` (phụ thuộc mới vào thư viện, cần duyệt theo AGENTS.md) và Docker build context.

**Tệp Identity dự kiến thay đổi cho chuẩn hoá giao dịch + khoá phân vùng:** `IdentityAuditRecorder.java` (§4), `audit/relay/AuditRelay.java` + hàm khoá mới (§5), `AccountLockoutRecorder.java` (rà §4), `AnonymousDenialBudget.java` (guard SUPPLEMENTARY §2), `AuditedUserUseCases.java` và `RateLimitFilter.java` / cấu hình lọc (§3), `payload-allowlist.json` (§3), cùng các test đã nêu.

## 8. Điều kiện/rủi ro cần tránh khi tích hợp
- Không sửa chồng lấn giữa hai phiên: mọi thay đổi chạm `ticketing-platform`, `audit-service`, catalog và `audit-event-schema.json` do người điều phối thực hiện một lần.
- Sau khi gộp phải chạy lại: bộ vector (34), test lược đồ byte-identical, hồi quy Identity (80 + 47), hồi quy Ticketing và audit-service theo phạm vi, so sánh fingerprint sự kiện mẫu trước/sau (phải trùng bit).
- V6/V7 chưa chạy trên Dev dùng chung; cần preflight/sao lưu/ủy quyền Owner.

Dừng tại checkpoint tích hợp phối hợp.
