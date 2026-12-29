# BATCH-14 - Sổ finding bảo mật (WP14-02)

HEAD `2dcaea9`, đọc mã tĩnh; chưa tái hiện bằng request. Trạng thái: OPEN / PARTLY / FIXED / NOT_APPLICABLE (kiểm soát đúng, không có lỗi). P0 nghiêm trọng khai thác ngay; P1 sửa trước release; P2 nên sửa trong batch; P3 cải thiện.

Viết tắt: `TP` = `backend/ticketing-platform/src/main/java/com/ticketing`; `ID` = `backend/identity-service/src/main/java/com/ticketing/identity`; `AS` = `backend/audit-service/src/main/java/com/ticketing/audit`.

Số lượng ở bảng gốc (tại HEAD 2dcaea9): P0: 0, P1: 2, P2: 7, P3: 19; NOT_APPLICABLE: 5. Trạng thái hiện tại xem bảng "Cập nhật sau remediation" bên dưới.

## Cập nhật sau remediation (BATCH-14, 2026-12-18)
Các mục bên dưới giữ nguyên hiện trạng tại HEAD 2dcaea9. Thay đổi sau đó:

| ID | Trạng thái mới | Ghi chú và bằng chứng |
|---|---|---|
| SEC-01 | FIXED (compose) | Chỉ tin `X-Forwarded-For` từ container `frontend` (`TrustedProxy`, cả hai service). Đo trên stack cô lập: hai client sau NGINX có bucket riêng; gọi thẳng và giả header vẫn bị `429`. Triển khai không dùng compose phải tự cấu hình `*_TRUSTED_PROXY_HOST`. |
| SEC-02 | FIXED (code + kiểm tích hợp 28/28) — chưa deploy | Owner duyệt P0. Toàn bộ API vé khách (danh sách, chi tiết, QR, resend, transfer) đòi email đã xác minh theo authority hiện tại. Stack eh-b14: kẻ đăng ký trước nhận 403 ở cả 4 endpoint, không lộ QR, vé vẫn thuộc khách; sau khi chủ hộp thư xác minh cùng token cũ dùng được (authority đọc lại); đặt lại mật khẩu thu hồi refresh token và không tự xác minh; khách hợp lệ đủ quyền; người lạ đã xác minh 404; ADMIN 200 không có QR; khóa thiết bị quét QR (ACCEPTED rồi DUPLICATE) và tải offline-authority 200. Bằng chứng: `evidence/sec02/live-result.json`. Frontend hiển thị cổng xác minh email khi 403. **Rủi ro còn lại:** nếu chủ thật bấm link xác minh của tài khoản kẻ tấn công đã đăng ký trước (kẻ đó biết mật khẩu) thì kẻ đó có quyền; giảm thiểu bằng đặt lại mật khẩu. Triển khai Dev chờ deployment control. |
| SEC-04 | FIXED (một phần) | CSP, nosniff, frame-ancestors, Referrer-Policy, Permissions-Policy; 8 trang chính không lỗi CSP trên Edge. Chưa có HSTS (chưa có TLS). `connect-src` còn cho `localhost`. |
| SEC-22 | FIXED | JVM chạy user `app`; volume khóa cũ được chown khi khởi động (đã kiểm trên volume do root tạo). Chưa thêm `cap_drop`. |
| SEC-31 | PARTLY (đã giảm mạnh, còn UNRESOLVED có lý do) | Spring Boot 3.3.10 → 3.5.16, ghim Tomcat/Jackson/PostgreSQL/snappy/lz4, `apk upgrade` trong 4 image, nginx 1.30.9. Trivy HIGH/CRITICAL: Java trước 9 Critical/53–57 High, sau: identity 2/0, audit 2/0, ticketing 2/2; frontend trước 5/31, sau 0/0. Còn lại: `spring-webmvc` 6.2.19 (CVE-2026-47884 Medium, CVE-2026-47890 Low theo advisory Spring; Trivy báo Critical): NOT_AFFECTED — VULNERABLE_CODE_NOT_REACHABLE cho cấu hình đã xác minh (xem `cve-inventory.md`, `ViewRenderingSurfaceIT`); không phải FIXED, chỉ vá ở Spring 7.0.9 và `httpcore5`/`httpcore5-h2` (qua AWS SDK, áp dụng thấp, chuyển B15). Bảng đầy đủ: `cve-inventory.md`. |
| SEC-03 | FIXED (compose) — chưa deploy | 8087/8091 mặc định bind `127.0.0.1` (`API_BIND_ADDRESS`, LAN là opt-in). Đã kiểm cổng thật trên eh-b14. Dev cần `docker compose up -d` lại và Owner chọn `API_BIND_ADDRESS` nếu dùng điện thoại trong LAN. |

## P1

### SEC-01 - Rate-limit dùng chung bucket sau NGINX - P1 - PARTLY
- Component: ticketing, identity, Compose.
- Evidence: `TP/shared/web/ratelimit/RateLimitFilter.java` `clientIp()` chỉ tin `X-Forwarded-For` khi bật cờ; `docker-compose.yml:335` mặc định `false`. `ID/config/RateLimitFilter.java:87` luôn dùng `getRemoteAddr()`. `frontend/nginx.conf:1` nay có `limit_req` theo IP thật (10r/s), nhưng không thay được các quota theo phút.
- Root cause: backend không nhận diện trusted proxy.
- Impact: một client gửi 5 request/phút làm `register`/`forgot`/`resend` trả 429 cho mọi người; 10 reserve/phút và 20 payment/phút thành hạn mức toàn hệ thống khi bán vé.
- Fix: trusted-proxy theo địa chỉ/CIDR của NGINX cho cả hai service (không tin XFF từ mọi nguồn), làm cùng SEC-03. Đổi Compose/config cần duyệt.
- Verify: test "hai IP, hai bucket" và "XFF giả từ nguồn không tin bị bỏ qua".

### SEC-02 - Tài khoản chưa xác minh email đọc, gửi lại, chuyển nhượng được vé - P1 - FIXED (code)
- Component: ticketing/catalog.
- Evidence: `TP/catalog/web/TicketController.java:100-107` (`GET /api/ticket/{id}` trả QR qua `forOwner`), `:117-125` (`/api/my/tickets`), `:132` resend, `:139` transfer; `requireVerifiedEmail` chỉ gọi ở `:79`. `TP/catalog/application/service/TicketQueryApplicationService.java:39-45` sở hữu = trùng email.
- Root cause: chuỗi email được coi là danh tính dù chưa chứng minh sở hữu hộp thư.
- Impact: ai đăng ký trước địa chỉ của khách được mời/người nhận chuyển vé sẽ lấy được QR và chuyển vé đi (cần biết trước email; chủ thật sau đó bị 409).
- Fix: yêu cầu `emailVerified` từ authority hiện tại cho response có QR, resend, transfer; người chưa xác minh nhận vé không kèm QR. Kiểm tra ảnh hưởng web/mobile (hành vi API đổi, cần duyệt).
- Verify: controller test với token chưa xác minh cho 4 endpoint.
- **Đã sửa:** `TicketController.requireOwnershipProof` gọi `AuthenticatedUser.requireVerifiedEmail` (authority hiện tại từ Identity, không tin claim cũ; cùng cờ `ticketing.require-verified-email` với luồng mua) cho `GET /api/ticket/{id}`, `GET /api/my/tickets`, resend, transfer. ADMIN được miễn vì không bao giờ nhận QR của người khác. Chưa verify → 403, use case không được gọi. Vé đã phát hành không bị đổi; khách đã xác minh giữ nguyên quyền.
- **Test:** `GuestTicketOwnershipProofTest` (5, PASS) + `BuyerEndpointsSecurityTest` (20, PASS). Phủ: chưa xác minh, thiếu claim, khách đã xác minh (xem/QR/danh sách/resend/transfer), ADMIN.
- **Pre-hijacking/recovery (đọc mã Identity):** đăng ký tạo `emailVerified=false`; chỉ token gửi tới hộp thư mới xác minh (`UserApplicationService.verify`); đặt lại mật khẩu thu hồi mọi refresh token và KHÔNG tự xác minh. Kẻ đăng ký trước không xác minh được địa chỉ của khách.
- **Còn lại:** xác minh trên stack tích hợp (chưa chạy); luồng check-in thiết bị dùng token thiết bị, không đi qua các route này (đọc mã, chưa chạy E2E); frontend chưa có thông báo riêng cho 403 này (cần kiểm tra).

## P2

| ID | Status | Component / evidence | Root cause | Impact | Fix | Verify |
|---|---|---|---|---|---|---|
| SEC-03 | OPEN | `docker-compose.yml:235,281` publish `8087`, `8091` trên mọi interface (comment ghi chủ ý cho điện thoại LAN). `/api-docs`, Swagger vẫn `permitAll`. Actuator đã sang port quản trị không publish | Cấu hình demo dùng làm mặc định | Bỏ qua limit/body cap/chặn `/internal/` của NGINX; lộ API docs | Bind `127.0.0.1`, LAN là opt-in; tắt springdoc ngoài dev | `docker compose config`; request từ máy khác |
| SEC-04 | OPEN | `frontend/nginx.conf` không có CSP, `nosniff`, `frame-ancestors`, `Referrer-Policy`, `Permissions-Policy`, HSTS. Response API có header mặc định của Spring Security (suy ra: không bị tắt; chưa xác minh runtime) | Thiếu cấu hình | Clickjacking; không có lớp chặn XSS | Thêm header (lưu ý `add_header` trong `location` không kế thừa); HSTS tại TLS edge | `curl -I` `/`, `/checkin`, asset |
| SEC-05 | OPEN | `frontend/src/contexts/AuthContext.jsx:22-23`, `services/axiosClient.js:105-107` | Token trong localStorage | XSS lấy được refresh token dài hạn (chưa thấy sink XSS) | CSP (SEC-04), rút TTL, làm SEC-10; cookie HttpOnly cần duyệt contract | Review CSP, test refresh |
| SEC-06 | OPEN | `TP/shared/config/SecurityConfig.java:71`, `ID/config/SecurityConfig.java:66`, `AS/security/AuditSecurityConfiguration.java:34` không kiểm `iss`/`aud`; `ID/infrastructure/security/RsaKeyProvider.java:48` một `kid` cố định, `:71-76` tự sinh khóa khi thiếu file | Chưa có chiến lược khóa | Không xoay khóa được êm; mất volume sinh khóa mới âm thầm; token không ràng buộc issuer | Validator issuer/audience cho 3 service; JWKS nhiều khóa; fail closed ngoài dev | Test token sai issuer bị 401 |
| SEC-07 | PARTLY | `ID/config/RateLimitFilter.java:50-53` không có login/refresh; lockout ở `ID/application/service/AccountLockoutRecorder.java:115`. NGINX `limit_req` chỉ che đường qua proxy | Thiết kế lockout vĩnh viễn | Stuffing nhiều tài khoản; cố tình khóa tài khoản người khác | Limiter theo IP (sau SEC-01), lockout có thời hạn | Test 429 và tự mở khóa |
| SEC-22 | OPEN | `backend/identity-service/Dockerfile:23-30`, `backend/ticketing-platform/Dockerfile:23-30` không có `USER` (audit-service có). Compose không có `cap_drop`/`no-new-privileges` | Thiếu hardening | RCE chạy bằng root trong container giữ khóa ký | Thêm non-root user; chown volume khóa hiện hữu trước khi đổi; `no-new-privileges` | `docker compose exec ... id`; khởi động trên volume cũ |
| SEC-31 | OPEN | `backend/*/pom.xml` Spring Boot `3.3.10`; image dùng tag nổi (`nginx-unprivileged:stable-alpine`, `eclipse-temurin:21-jre-alpine`, `postgres:16-alpine`); CI chỉ có `npm audit` (`.github/workflows/ci.yml:60`) | Không có SCA cho Java/image | Có thể mang CVE đã công bố. **Chưa xác minh**: dòng 3.3.x đã hết hỗ trợ OSS; Tomcat/Spring đi kèm có advisory | Thêm SCA + image scan vào CI, nâng Boot (cần duyệt), pin digest | Báo cáo scanner |

## P3

| ID | Status | Evidence | Impact / root cause | Fix và verify |
|---|---|---|---|---|
| SEC-08 | OPEN | `ID/application/service/UserApplicationService.java:97-106` trả lỗi "email đã tồn tại"; login báo 423 cho tài khoản khóa | Dò tài khoản | Chấp nhận có ghi nhận, hoặc phản hồi đồng nhất |
| SEC-09 | OPEN | `ID/application/service/ValidationPolicy.java:21-29` chỉ kiểm độ dài | Mật khẩu yếu | Denylist mật khẩu phổ biến; unit test |
| SEC-10 | OPEN | `UserApplicationService.java:212-227` replay token đã revoke chỉ thất bại | Không thu hồi phiên khi token bị lộ | Reuse thì `revokeAllForUser` + audit; test |
| SEC-11 | OPEN | `TP/checkin/application/service/SubmitCheckinApplicationService.java:71-78` persist row cho key lạ/revoked trên route công khai | Ẩn danh làm phình bảng (không ảnh hưởng admission) | Đếm metric thay vì ghi row; test |
| SEC-12 | OPEN | `TP/catalog/web/EventImageController.java:28-43`; không quota upload riêng (chỉ NGINX 10r/s) | Áp lực heap khi upload song song | Giới hạn đồng thời theo user; load test |
| SEC-13 | OPEN | `UserApplicationService.java:123,195`, `AccountLockoutRecorder.java:113,124`, `AdminUserApplicationService.java:111,134` log email | PII trong log | Log `userId`; grep log test |
| SEC-15 | PARTLY | Scanner offline mới chọn khóa theo `kid` (`frontend/src/offline/trustBundle.js`); `TP/checkin/infrastructure/security/TicketQrVerifier.java:48` server vẫn bỏ qua `kid`; `ApiKeyHasher.java:32` `getBytes()` theo platform | Xoay khóa QR làm hỏng vé đã phát | Keyset theo `kid`, dùng UTF-8; test hai khóa |
| SEC-18 | OPEN | `CorsConfig` hai service: origin tường minh, `allowedHeaders=*` | Phụ thuộc giá trị môi trường (chưa xác minh) | Thu hẹp header; kiểm env triển khai |
| SEC-21 | PARTLY | Đã có `RouteAuthenticationGuardTest` chặn route ẩn danh ngoài danh sách. Danh sách vẫn lặp giữa `TP/shared/config/SecurityConfig.java` và `shared/security/CurrentAuthorityFilter.java`; `anyRequest().permitAll()` (`SecurityConfig.java:141`) | Route mới thiếu trong filter sẽ dùng role cũ từ JWT | Test đối chiếu hai danh sách, hoặc dùng chung một nguồn |
| SEC-23 | OPEN | `docker-compose.yml:65,91` `POSTGRES_ADMIN_PASSWORD` fallback sang `IDENTITY_DB_PASSWORD`; `.env.example` có khai báo biến riêng | `.env` cũ thiếu biến thì mật khẩu superuser trùng mật khẩu identity | Bắt buộc bằng `:?` (lưu ý volume cũ); `compose config` |
| SEC-24 | OPEN | `TP/catalog/web/CouponController.java:44-48` công khai; `CouponApplicationService.java:117` trả "unknown code"; không có rule trong `RateLimitFilter` | Dò mã giảm giá (qua 8091 không bị giới hạn) | Rule rate limit cho quote; test 429 |
| SEC-25 | OPEN | `RateLimitFilter.java` chỉ bao `/api/checkin[/batch]` và device reads, không bao 4 route `TP/checkin/web/OfflineSyncController.java`; `POST /api/event/{id}/views` (`reporting/web/EventAnalyticsController.java`) ẩn danh, `viewId` do client chọn | Spam/tải DB, thổi phồng lượt xem | Thêm bucket; test |
| SEC-26 | OPEN | `docker/kafka/provision.sh:39-50` ticketing có `WRITE` cả topic verification/password-reset của identity; SASL_PLAINTEXT; ZooKeeper không auth | Một container bị chiếm giả được event hoặc sửa ACL | Tách READ-only cho topic của identity (chưa xác minh retry không publish ngược); ZK auth/mạng riêng ngoài dev; test ACL |
| SEC-27 | OPEN | `docker-compose.yml:471` `DYNAMIC_CONFIG_ENABLED=true`, không cấu hình đăng nhập Kafka UI (chỉ 127.0.0.1) | Người truy cập máy đổi được cấu hình UI | Tắt dynamic config hoặc đặt trong profile tools |
| SEC-28 | OPEN | `frontend/src/offline/queue.js:76` `pruneAcked` không có nơi gọi; queue lưu `qrPayload` | Thiết bị dùng chung giữ QR vô thời hạn | Prune sau reconcile hoặc xóa khi kết thúc ca; unit test |
| SEC-29 | OPEN | `ValidationPolicy.java:9-18` chỉ kiểm độ dài tên; `TP/notification/application/service/NotificationRenderer.java:77-78` chèn `name` vào email text gửi tới địa chỉ chưa xác minh | Chèn câu chữ/link lừa đảo (tối đa 120 ký tự) vào email chính thức | Cấm xuống dòng/URL trong tên hoặc bỏ tên ở email xác minh; test |
| SEC-30 | OPEN | `AS/query/CsvSafety.java:6-14` chỉ xét ký tự đầu, không bỏ qua khoảng trắng như `TP/reporting/application/CsvWriter.java:46-52` | Phòng thủ yếu hơn; các cột hiện đa số là id/enum nên chưa thấy đường khai thác | Dùng cùng quy tắc; unit test `" =1+1"` |
| SEC-32 | OPEN (chấp nhận tạm, chỉ script seed; không có file bí mật nào được theo dõi trong git) | `backend/ticketing-platform/scripts/seed-offline-dataset-v7.mjs:72` có mật khẩu đăng nhập hardcode (không chép lại giá trị) | Nguy cơ nếu trùng tài khoản thật | Đọc từ env; đổi mật khẩu nếu từng dùng ngoài dữ liệu seed |
| SEC-33 | OPEN | `docker-compose.yml` `MAIL_STARTTLS_REQUIRED` mặc định `false` | Khi bật gửi thật, có thể hạ cấp sang plaintext | Mặc định `true` ngoài CAPTURE; test `MailSafetyPolicy` |

## Finding mới phát hiện khi chạy tích hợp (BATCH-14)

| ID | Status | Nội dung |
|---|---|---|
| PERF-OFF-01 | FIXED (code) | Đồng bộ offline 10 thiết bị đồng thời treo 60 s, 100% lỗi, Hikari 10 active/4 pending: `OfflineSyncJdbcAdapter` và `OfflineAuthorityJdbcAdapter` chạy ngoài transaction trong khi OSIV đã giữ 1 kết nối/request, nên mỗi request cần kết nối thứ hai. Sửa bằng `@Transactional` cấp lớp. Đo lại: 100/100 OK, p95 1,11 s, 0 5xx, 0 vé vào quá max_entries, 0 trùng idempotency key, 0 quan sát chéo sự kiện. Chỉ có bằng chứng k6; chưa có IT riêng (đề xuất B15). |
| NOTIF-01 | OPEN → B15 (P2) | Hạn mức gửi mail (90/ngày, 2900/tháng) giữ mọi mail PENDING, kể cả mail xác minh email và đặt lại mật khẩu xếp sau mail vé. Đề xuất ưu tiên riêng cho mail bảo mật. Stack cô lập đã nâng hạn mức. |
| UX-CLS-01 | FIXED (chưa đo lại) | CLS 0,224 ở `/`, `/events`, `/policies/tickets` do footer nhảy; thêm `min-h-[70vh]` cho vùng main. SEO 82: thêm meta description; `robots.txt` chưa có. |
| REL-01 | ĐÃ ĐÁNH GIÁ → B15 (không vi phạm độ bền) | Relay outbox giữ tối đa 1 kết nối Hikari. Dừng broker lúc 60 người mua đồng thời: 360 phản hồi, 100% 201, p95 553 ms; relay giữ đúng 1 kết nối; `OutboxBacklog` firing rồi inactive sau khi bật lại; outbox rỗng sau 11 s; 0 thanh toán COMPLETED thiếu vé. Đỉnh pool 10/10 và 46 pending đến từ đợt tải 60 VU trên pool 10, không phải relay. Việc còn lại (B15): cơ chế claim/lease cho nhiều replica. Không đổi số partition Kafka. |

## NOT_APPLICABLE (đã xác minh lại)

| ID | Kết quả |
|---|---|
| SEC-14 | Credential nội bộ so sánh constant-time (`TP/shared/infrastructure/audit/AuditSourceController.java:619-625`), NGINX chặn `/internal/`. Phụ thuộc SEC-03 cho truy cập trực tiếp. |
| SEC-16 | Device key hash, revoke, bundle khóa riêng và pin theo fingerprint. Ghi chú còn lại: key không hết hạn; bundle đã tải sống tới `notAfter`. |
| SEC-17 | Các query đã xem dùng tham số (gồm `AS/query/AuditQueryRepository.java:56-65`, notification status). Không truy vết mọi caller và mọi sort. |
| SEC-19 | Actuator ở port quản trị không publish, chỉ `health,info` trên cấu hình mặc định. Catch-all 500 và mọi message lỗi chưa rà. |
| SEC-20 | Không thấy IDOR: payment create/by-reservation/vnpay sync kiểm `assertOwnedBy`; refund ADMIN; waitlist leave lọc owner; coupon/ticket type/device đối chiếu event; records lọc theo `event_id`; notification che email. |

## Rà cross-organizer

Có kiểm ownership: PATCH event, POST ticket-types, GET event tickets, PATCH ticket status, guests, coupons (3), report, 2 CSV, analytics event, notifications, check-in stats/timeline/records/analytics, device register/list/revoke. Offline designations và admin payments: chỉ ADMIN. Upload ảnh: ADMIN/ORGANIZER, không gắn event. CSV export: hai CSV ticketing đã chống formula, audit xem SEC-30; web/mobile chỉ tải file do server sinh. Offline scanner: verify chữ ký, hạn, sai lệch giờ đạt; `services/checkinCrypto.js` (`verifyOffline`, không pin khóa) chỉ còn test `frontend/tests/screen13.test.mjs` import (app không dùng), nên cân nhắc xóa.

## Chưa xác minh

Runtime và giá trị môi trường; CVE dependency/image; quyền file khóa; TLS; policy object storage; timing enumeration ở login; validate `bannerUrl` phía server; mobile ngoài lưu token.

## Rà soát credential (BATCH-14, không in giá trị bí mật)
- Không có file bí mật nào được git theo dõi (`.env`, khóa PEM, keystore). `frontend/.env` từng xuất hiện trong lịch sử chỉ với 2 biến URL.
- Marker PEM trong repo là hằng số mã hoặc khóa sinh trong test; không phải khóa thật.
- `.env.example` chỉ chứa tên biến và placeholder; `API_BIND_ADDRESS` mới có mặc định an toàn.
- Mật khẩu/khóa của stack cô lập sinh ngẫu nhiên trong thư mục tạm, xóa khi dọn.
- Còn mở: SEC-32 (mật khẩu hardcode trong script seed, chỉ dữ liệu demo), SEC-23 (fallback mật khẩu superuser Postgres). Evidence đã lọc: không chứa token; `setup_data` của k6 không được sao chép.

## Rủi ro còn lại (residual risk) sau BATCH-14
| Rủi ro | Mức | Giảm thiểu / hướng xử lý |
|---|---|---|
| Chủ hộp thư bấm link xác minh của tài khoản kẻ tấn công đã đăng ký trước (kẻ đó biết mật khẩu) | Thấp–Trung bình | Đặt lại mật khẩu thu hồi phiên; B15: bắt đặt mật khẩu khi xác minh tài khoản đăng ký trước, hoặc cảnh báo trong email xác minh |
| CVE-2026-47884 (Medium) / CVE-2026-47890 (Low) `spring-webmvc` 6.2.19 | Spring phân loại Medium/Low; Trivy báo Critical. Điều kiện khai thác không có trong EventHub | `ViewRenderingSurfaceIT` làm hỏng build nếu thêm view/XSLT/SSE; nâng Spring 7 chỉ khi Owner duyệt |
| CVE-2026-54399 / 54428 (`httpcore5`, qua AWS SDK) | High, áp dụng thấp (client S3 tới RustFS nội bộ) | B15: theo dõi bản AWS SDK kéo httpcore5 ≥ 5.4.3 |
| Adapter JDBC không `@Transactional` trên request admin (`EventImageService`, `AdminPaymentController`) | Thấp (admin, lưu lượng thấp; đường mua/thanh toán/check-in đều có transaction) | B15: rà và thêm `@Transactional(readOnly)`; thêm IT cho pool starvation |
| Hạn mức mail chặn mail bảo mật (NOTIF-01) | Trung bình (vận hành) | B15: hàng ưu tiên cho mail xác minh/đặt lại mật khẩu |
| REL-01: relay outbox chưa có claim/lease cho nhiều replica | Thấp ở 1 replica | B15: acceptance = 2 replica không phát trùng, không mất event; hiện đã đo 1 replica, broker down, 0 mất vé |
