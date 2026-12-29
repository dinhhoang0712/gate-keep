# WP12-04 — Báo cáo đóng cuối (Final Closure)

Dành cho: Technical Lead. Trạng thái: **chờ review closure**; không tự nghiệm thu BATCH-12. Chỉ sửa Identity Service và tài liệu/evidence WP12-04. Không sửa Ticketing Platform, Audit Service, hạ tầng dùng chung; không áp dụng migration lên Dev dùng chung; không xoá dữ liệu legacy; không stage/commit/tag/push. BATCH-12B (nhập lịch sử, kiểm tra tuân thủ kiến trúc) vẫn là phạm vi nghiệm thu bắt buộc.

## 1. Kết quả theo mục của TL
| # | Mục | Kết quả |
|---|---|---|
| 1 | Khôi phục tên migration V4/V5 | **Xong.** Đổi lại `V4__batch02_identity_integrity.sql`, `V5__batch02_security_events.sql` (byte giữ nguyên, checksum -1956759068 / 632350992 khớp lịch sử Dev, description khớp). Bật `spring.flyway.validate-migration-naming=true`; test dùng `validateMigrationNaming(true)`. |
| 2 | LOGIN SUCCESS nguyên tử | **Xong.** |
| 3 | Phủ DENIED đăng nhập | **Xong** (xem §3, kèm hai điểm cần TL xác nhận). |
| 4 | Bảo vệ append-only + ma trận quyền | **Đã tài liệu hoá**, chưa thay đổi triển khai (`wp12-04-source-privilege-matrix-and-shared-contract-library-vi.md`). |
| 5 | Thư viện hợp đồng dùng chung | **Đã tài liệu hoá, hoãn trích xuất** (cùng tài liệu). |
| 6 | Kiểm chứng | 80 unit + 47 IT = **127 test, 0 lỗi** (`mvnw -o verify -Pintegration-tests`). |

## 2. Migration (mục 1)
- Kiểm chứng đã chạy: cài sạch (V1, V4, V5, V6, V7 = 5 migration); nâng cấp từ V1 (4 migration: V4–V7); lịch sử tương đương Dev (V1, V2, V3 từ `db/dev-seed`, V4, V5) tái tạo bằng **chính tệp repo**, sau đó V6 no-op (so sánh ảnh chụp schema của `users`/`admin_user_audit`/`security_event` trước và sau V6: giống nhau; dữ liệu giữ nguyên) và V7 tạo sổ cái; `validate` chạy lặp 3 lần sạch; `migrate` lần hai thực thi 0 migration; V6 vẫn thất bại rõ ràng nếu bảng có hình dạng lệch; tên sai (`V4_…`) bị Flyway từ chối khi bật kiểm tra tên.
- Hệ quả đã biết: DB chỉ có đối tượng tạo tay mà không có lịch sử Flyway (không phải trạng thái được hỗ trợ) nay thất bại rõ ràng ở V4 thay vì được V6 "hoàn thiện" âm thầm; test `aDatabaseWhoseObjectsWereCreatedByHand…` ghi nhận hành vi này.
- Chưa chạy migration trên DB Dev dùng chung (chỉ truy vấn SELECT chỉ-đọc trước đó). Khi Owner cho phép: preflight + sao lưu rồi mới áp dụng V6/V7; vì Dev đã có V1–V5 nên chỉ V6 (no-op) và V7 sẽ chạy.

## 3. LOGIN: nguyên tử và DENIED
**Nguyên tử (mục 2).** Đuôi đăng nhập thành công là MỘT giao dịch ngắn trên MỘT kết nối: reset bộ đếm/nâng cấp hash, hàng refresh token (phiên) và sự kiện LOGIN SUCCESS bắt buộc commit cùng nhau; token chỉ được trả về sau commit. Không xin kết nối thứ hai (không REQUIRES_NEW lồng). Bước kiểm tra mật khẩu (argon2) và kiểm tra khoá/throttle vẫn nằm ngoài giao dịch để không giữ kết nối khi hash. Payload không chứa token, mật khẩu, hash, email (test kiểm tra từng chuỗi).
- Tiêm lỗi: trigger DB làm INSERT sự kiện LOGIN SUCCESS thất bại ⇒ yêu cầu lỗi máy chủ, **không có hàng refresh_tokens**, không có sự kiện, `failed_login_attempts` giữ nguyên (rollback toàn bộ); gỡ trigger ⇒ đăng nhập lại thành công, 1 phiên.
- Độc lập Kafka: context IT chạy với Kafka không tới được (127.0.0.1:1) và relay tắt; đăng nhập vẫn hoàn tất. Relay lỗi/broker sập đã được chứng minh riêng ở `AuditLedgerIT` và `AuditRelayKafkaIT` (sự kiện ở lại PENDING).

**DENIED (mục 3).** Quy ước: từ chối do chính sách/thông tin xác thực = `DENIED`; lỗi hệ thống = `FAILURE`. Người gọi chưa xác thực luôn là `actor.type=UNAUTHENTICATED`, `actor.id=null`; id tài khoản đích chỉ xuất hiện ở `resource.id` và chỉ khi máy chủ tự tra cứu ra tài khoản.
| Tình huống | Sự kiện | Ghi chú |
|---|---|---|
| Sai mật khẩu | LOGIN DENIED `INVALID_CREDENTIALS`, resource = tài khoản, ghi cùng giao dịch với bộ đếm (đổi từ FAILURE ở phiên bản trước) | giới hạn bởi chính sách khoá (5 lần) |
| Khoá lần thứ N | thêm ACCOUNT_LOCKED (bắt buộc, SYSTEM); không ghi trùng LOGIN | test "đúng một lần" |
| Tài khoản đã khoá | LOGIN DENIED `ACCOUNT_LOCKED`, resource = tài khoản | qua ngân sách ẩn danh |
| Bị throttle | LOGIN DENIED `ACCOUNT_THROTTLED` (429 + Retry-After) | qua ngân sách ẩn danh |
| Email không tồn tại | LOGIN DENIED `UNKNOWN_ACCOUNT`, resource null, không lưu email | phản hồi HTTP **giống hệt** sai mật khẩu (cùng mã 401, cùng nội dung; test so sánh) ⇒ không lộ tồn tại tài khoản |
| "Vô hiệu hoá" | `UserStatus` chỉ có ACTIVE/LOCKED nên trùng với khoá | không có trạng thái disabled riêng |
| Rate-limit | xem điểm cần xác nhận (2) | |

**Chặn lưu lượng ẩn danh (XA-22).** `AnonymousDenialBudget`: mỗi cửa sổ (mặc định 60 s) lưu tối đa 200 sự kiện từ chối ẩn danh đầy đủ; phần vượt được **đếm** (`audit_anonymous_denials_suppressed_total`) và khi cửa sổ đóng ghi **một sự kiện tổng hợp** LOGIN DENIED `ANONYMOUS_DENIAL_OVERFLOW` với `suppressed_count`, `window_seconds` (có cả lịch quét định kỳ cho trường hợp im lặng sau đợt tấn công; giữ lại số đếm nếu ghi tổng hợp thất bại). Không lấy mẫu im lặng. Payload giới hạn theo thiết kế (chỉ giá trị liệt kê/số; không chuỗi do người gọi cung cấp). Cấu hình: `audit.anonymous-denial.max-per-window`, `window-seconds`, `flush-ms`. Test: `AnonymousDenialBudgetTest` (2).

**Cần TL xác nhận:**
1. Việc gộp phần vượt ngân sách thành sự kiện tổng hợp có thoả "không lấy mẫu im lặng sự kiện bắt buộc" hay TL muốn lưu mọi sự kiện (khi đó cần giới hạn tốc độ ở lớp gateway/IP trước).
2. **Rate-limit của `RateLimitFilter`** (register/forgot/resend, theo IP) hiện **không** tạo sự kiện: catalog chỉ cho USER_REGISTERED / PASSWORD_RESET_REQUESTED kết quả SUCCESS và không có hành động cho resend; đăng nhập không có giới hạn theo IP (sau gateway mọi yêu cầu có cùng IP nguồn, nên thêm giới hạn IP cho login sẽ chặn toàn hệ thống). Cần quyết định bổ sung kết quả DENIED/hành động vào catalog (thay đổi hợp đồng dùng chung) trước khi ghi các từ chối này. Chặn throttle theo tài khoản (429) **đã** được ghi.

## 4. Quyền DB và thư viện chung (mục 4, 5)
Xem `wp12-04-source-privilege-matrix-and-shared-contract-library-vi.md`: (a) trigger chỉ là lớp phòng thủ thứ hai vì chủ bảng (hiện là tài khoản runtime) có thể DDL vô hiệu hoá; (b) ma trận vai trò owner/runtime/relay/reader cho WP12-09, tách quyền trạng thái giao khỏi quyền sự kiện bất biến; (c) danh sách lớp/tài nguyên/vector/ranh giới phụ thuộc cho thư viện hợp đồng, kế hoạch trích xuất tại checkpoint tích hợp.

**Phối hợp với phiên WP12-05** (đã trao đổi qua tin nhắn, không sửa mã của họ): không có xung đột. Khác biệt cần gộp khi trích xuất: (i) Ticketing để khoá payload trong `ticketing-payload-allowlist-delta.json`, `PayloadAllowlist` có thêm `withDelta/keysMissingFrom/keys/actions` và `EnvelopeVerifier.defaultVerifier` hợp nhất delta; (ii) Ticketing không phát `actor_id_source`; (iii) migration sổ cái của họ là V22 (DDL như V7 của Identity); (iv) `recordDurably` của Ticketing dùng REQUIRED khi không có giao dịch (do open-in-view), của Identity dùng REQUIRES_NEW và từ chối khi đang có giao dịch; (v) khoá Kafka Ticketing `resourceType|resourceId`, Identity dùng `eventId`. Cần TL thống nhất (iv) và (v) trước khi trích xuất.

## 5. Bằng chứng thực chạy
Lệnh: `./mvnw.cmd -o -B -ntp verify -Pintegration-tests` (PostgreSQL 16 và Kafka 3.7.0 là Testcontainers riêng, tự dọn; không dùng tài nguyên dùng chung). Tóm tắt: `docs/qa/centralized-audit/phase03/wp12-04/identity-verify-closure-summary.txt` (bản trước giữ nguyên ở `identity-verify-summary.txt`).
| Nhóm TL yêu cầu | Test | Kết quả |
|---|---|---|
| Migration (sạch, từ V1, tương đương Dev, V6 no-op, V7, validate lặp) | `IdentityFlywayMigrationIT` (6), `IdentityDevHistoryCompatibilityIT` (4) | pass |
| 10 hành động catalog Identity + allowlist | `IdentityAllowlistCoverageTest`, `IdentityAuditIntegrationIT` (16) | pass |
| Giao dịch bắt buộc / rollback / DENIED sau rollback | `AuditLedgerIT` (19), `IdentityAuditIntegrationIT` | pass |
| Actor ổn định + token cũ không uid | `IdentityAuditIntegrationIT` (uid, không uid, uid lệch ⇒ 403, thứ tự resolver) | pass |
| Relay lỗi/lease/đồng thời/Kafka thật dừng-chạy lại | `AuditLedgerIT`, `AuditRelayKafkaIT` | pass |
| LOGIN nguyên tử, tiêm lỗi, DENIED, chống liệt kê | `IdentityAuditIntegrationIT` (5 test mới), `AnonymousDenialBudgetTest` | pass |
| Hồi quy Identity đầy đủ | 80 unit + 47 IT | **127/127** |

## 6. Hạn chế còn lại
- Chưa áp dụng V6/V7 lên Dev; relay chưa chạy trên môi trường thật; chưa có topic/consumer/ACL (WP12-09).
- Append-only còn dựa vào trigger khi runtime sở hữu bảng (Dev); ma trận quyền chỉ là đề xuất.
- Ngân sách ẩn danh là bộ nhớ trong từng tiến trình (như `RateLimitFilter`); nhiều instance sẽ mỗi instance có ngân sách riêng.
- Từ chối do `RateLimitFilter` và từ chối `refresh` (tài khoản khoá) chưa được ghi (xem §3).
- Mã hợp đồng vẫn sao chép giữa ba service cho tới khi trích xuất.

Dừng tại checkpoint review closure WP12-04.
