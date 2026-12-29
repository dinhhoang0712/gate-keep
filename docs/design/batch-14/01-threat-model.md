# BATCH-14 / 01 - Threat model (WP14-01)

Phạm vi: đọc mã tĩnh tại HEAD `2dcaea9`, nhánh `feat/batch-14-hardening`. Không chạy service, không mở `.env`. Hệ thống mô phỏng (thanh toán MOCK/FREE, VNPay mặc định OFF). Chi tiết finding: `docs/qa/batch-14/security-findings.md`.

## 1. Data-flow diagram

```mermaid
flowchart LR
  subgraph Public["Vùng không tin cậy"]
    B["Browser (buyer / organizer / admin)"]
    D["Check-in device + offline PWA (IndexedDB)"]
    M["Mobile app"]
    A["Anonymous / LAN client"]
  end
  N["NGINX :5173 (/internal/ = 404, limit_req)"]
  subgraph Compose["Compose network"]
    I["identity-service :8087"]
    T["ticketing-platform :8080 (host 8091)"]
    AU["audit-service :8092 (không publish)"]
    K["Kafka (SASL/SCRAM + ACL) / ZooKeeper"]
    P[("PostgreSQL: 3 database")]
    O[("Object storage")]
  end
  SMTP["Mail provider (mặc định CAPTURE)"]
  V["VNPay sandbox (OFF)"]

  B --> N
  D --> N
  M -->|"trực tiếp 8087/8091"| I & T
  A -->|"bỏ qua NGINX"| I & T
  N --> I & T & AU
  T -->|"JWKS, /internal/v1/authority/check"| I
  AU -->|"JWKS, authority check"| I
  AU -->|"/internal/audit-source"| I & T
  I --> K
  T <--> K
  K --> AU
  I --> P
  T --> P
  AU --> P
  T --> O
  T --> SMTP
  T <--> V
```

## 2. Tài sản

| Tài sản | Giá trị | Nơi lưu |
|---|---|---|
| Vé QR (bearer credential) | Quyền vào cổng | ticketing DB, email, ticket API, IndexedDB thiết bị |
| Access/refresh token | Chiếm tài khoản | localStorage (web), SecureStore (mobile) |
| Device API key | Soát vé, tải trust bundle, sync offline | hash trong DB; bản rõ chỉ trả một lần |
| Khóa ký JWT, QR, offline bundle | Giả mạo danh tính / vé / bundle | volume `*-keys` |
| PII (email, tên người mua/khách) | Quyền riêng tư | DB, CSV export, log, email |
| Audit trail | Bằng chứng | audit DB, `audit_source_event` |
| Quota, coupon, thanh toán | Toàn vẹn kinh doanh | ticketing DB |
| Secret hạ tầng (DB, Kafka, internal credential, token sealing key) | Toàn hệ thống | môi trường runtime |

## 3. Trust boundary, abuse case, kiểm soát, rủi ro còn lại

| Boundary | Abuse case | Kiểm soát đã có | Rủi ro còn lại |
|---|---|---|---|
| Browser - NGINX | Brute force, spam, clickjacking, XSS lấy token | `limit_req` 10r/s theo IP, ghi đè `X-Forwarded-For`, chặn `/internal/`, body 6m | Không có security header cho SPA (SEC-04); token trong localStorage (SEC-05) |
| Client - backend trực tiếp | Bỏ qua NGINX, giả `X-Forwarded-For`, đọc Swagger | JWT/device key ở từng route; actuator ở port riêng | 8087/8091 mở mọi interface (SEC-03) |
| Identity | Credential stuffing, khóa tài khoản người khác, dò email | Argon2id, lockout, refresh rotation có row lock, token một lần được hash | SEC-01, 07, 08, 10; JWT không kiểm `iss`/`aud` (SEC-06) |
| Ticketing (buyer) | IDOR vé/đặt chỗ/thanh toán/waitlist, chiếm vé theo email, gom vé | Owner check trả 404; verified email khi reserve/waitlist/pay | QR đọc được bởi tài khoản chưa xác minh (SEC-02); bucket dùng chung (SEC-01) |
| Ticketing (organizer) | Truy cập event của organizer khác | `ManagementAccess.assertCanManage` ở mọi manage endpoint đã rà; coupon/ticket type/device được đối chiếu với event; role đọc lại từ Identity | Danh sách route bị lặp ở hai nơi (SEC-21) |
| Audit | Đọc/xuất log trái phép, CSV injection, replay | ADMIN theo authority hiện tại, deny-all còn lại, self-audit fail-closed, export có lease và giới hạn dòng | SEC-30; search list không self-audit (theo thiết kế) |
| PostgreSQL | Service bị chiếm leo sang DB khác, sửa ledger | DB/role riêng, runtime không DDL, ledger chỉ INSERT/SELECT, publish 127.0.0.1 | Fallback mật khẩu superuser (SEC-23) |
| Kafka | Giả event, đọc token, đổi ACL | SCRAM mỗi service, ACL tường minh, không auto-create, token được AES-GCM seal | SASL_PLAINTEXT, ZooKeeper không auth, ACL rộng (SEC-26); Kafka UI (SEC-27) |
| Object storage | Upload file độc, đọc ảnh người khác | Decode và re-encode ảnh, giới hạn size/pixel, key UUID, app key riêng | URL ảnh công khai theo thiết kế; policy bucket chưa xác minh |
| Mail provider | Gửi nhầm người thật, chèn nội dung lừa đảo | CAPTURE mặc định + allowlist, HTML escape cho email vé | SEC-29, SEC-33 |
| Check-in device (online) | Key bị lộ, quét trùng, sai event | Key 256-bit chỉ lưu hash, revoke, device gắn event, admission theo giờ server dưới DB lock | Key không hết hạn; ghi row từ key lạ (SEC-11) |
| Offline PWA | Bundle giả, chỉnh giờ máy, admit trùng giữa hai máy, đọc dữ liệu cache | Bundle RS256 với khóa pin thủ công theo fingerprint; clock hiệu chỉnh theo server + monotonic, fail closed; lease; quyết định chỉ `PROVISIONAL`; service worker không cache `/api` | Thiết bị bị revoke giữ bundle tới `notAfter`; denied list là snapshot; QR nằm lại trong IndexedDB (SEC-28) |
| Build / supply chain | Image/dependency có CVE | `npm audit` trong CI, object storage pin digest | SEC-22, SEC-31 |

## 4. Giả định

- Mạng Compose là tin cậy; TLS kết thúc ngoài repo (chưa xác minh).
- ADMIN được tin cậy. MOCK checkout cho user đã xác minh là chủ ý của bản mô phỏng.
- Ownership event/vé dựa trên email (`sub`); hệ thống không có chức năng đổi email.

## 5. Chưa xác minh

Giá trị môi trường thực tế; quyền file trên volume khóa; TLS; policy object storage; CVE của dependency/image (không chạy scanner); mobile ngoài việc lưu token; hành vi runtime (không gửi request nào).
