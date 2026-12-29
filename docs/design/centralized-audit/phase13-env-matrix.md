# Ma trận biến môi trường (INFRA-CLEANUP) — không chứa giá trị bí mật

Sinh tự động từ `docker-compose.yml`, `docker/dev/compose.dev-importer.yml`, `docker/qa/*.yml`, `.env.example`, danh sách **tên** biến trong file secrets Dev (không đọc giá trị nhạy cảm) và mã nguồn `backend/*/src/main`.

**Thứ tự ưu tiên (cao → thấp):** biến shell của người chạy `docker compose` → `--env-file` (Dev: `D:/Dev/project-secrets/dev-auth3.env`, ngoài git; mặc định `.env` ở thư mục repo) → giá trị mặc định `${VAR:-x}` trong Compose. Trong container: biến môi trường do Compose đặt → `application.properties` (placeholder `${ENV:default}`) → mặc định trong mã. `:?` = bắt buộc, thiếu thì Compose từ chối khởi động. Nguồn triển khai của mọi dòng dưới đây: file env (`--env-file`) → `environment:` của dịch vụ trong Compose.

Cột **Required**: required = có `:?` ở ít nhất một nơi dùng. **Sensitive**: theo tên (PASSWORD/SECRET/KEY/CREDENTIAL/JAAS/TOKEN). Giá trị mặc định của biến nhạy cảm không in.

Ngoài ma trận (có chủ đích): `SEED_*_PASSWORD` chỉ dùng cho `scripts/seed-standard-dataset.ps1` (không qua Compose); `VITE_*_URL` là build-arg của frontend (nhúng lúc build); các biến cố định trong Compose (đường dẫn khoá, cổng, Kafka listener, JDBC URL, tên role) không cấu hình qua env; khoá ký (`/app/keys/*.pem`) nằm trong volume `identity-service-keys` / `ticketing-platform-keys`, không trong git và không trong build context.

| Variable | Component(s) | Required | Compose default | Sensitive | In .env.example | In Dev secrets file | Backend refs (module) |
|---|---|---|---|---|---|---|---|
| AUDIT_APP_DB_PASSWORD | audit-service,postgres-provision | required | - | yes | active | yes | - |
| AUDIT_AUTHORITY_SECRET | audit-service,identity-service | required | - | yes | active | yes | - |
| AUDIT_EXPORT_MAX_ROWS | audit-service | optional | `10000` | no | commented | no | audit-service |
| AUDIT_LEGACY_ADMIN_USER_AUDIT_ENABLED | identity-service | optional | `false` | no | active | yes | identity-service |
| AUDIT_LEGACY_SECURITY_EVENT_ENABLED | identity-service | optional | `false` | no | active | yes | identity-service |
| AUDIT_MIGRATOR_DB_PASSWORD | audit-service,postgres-provision | required | - | yes | active | yes | - |
| AUDIT_READONLY_DB_PASSWORD | postgres-provision | required | - | yes | active | yes | - |
| AUDIT_RECONCILE_INTERVAL | audit-service | optional | `PT5M` | no | commented | no | audit-service |
| AUDIT_RECONCILIATION_CREDENTIAL_IDENTITY | audit-service,identity-service | required | - | yes | active | yes | identity-service |
| AUDIT_RECONCILIATION_CREDENTIAL_TICKETING | audit-service,ticketing-platform | required | - | yes | active | yes | ticketing-platform |
| CORS_ALLOWED_ORIGINS | identity-service,ticketing-platform | optional | `http://localhost:5173,http://localhost:5174` | no | active | yes | ticketing-platform |
| FRONTEND_BASE_URL | ticketing-platform | optional | `http://localhost:5173` | no | active | yes | ticketing-platform |
| IDENTITY_DB_PASSWORD | identity-service,postgres | required | - | yes | active | yes | - |
| IDENTITY_RUNTIME_DB_PASSWORD | identity-service,postgres-provision | required | - | yes | active | yes | - |
| IDENTITY_SERVICE_FLYWAY_LOCATIONS | identity-service | optional | `classpath:db/migration` | no | active | yes | - |
| INTERNAL_AUTHORITY_SHARED_SECRET | identity-service,ticketing-platform | required | - | yes | active | yes | audit-service,identity-service,ticketing-platform |
| KAFKA_ADMIN_PASSWORD | broker,kafka-provision,kafka-security-init | required | - | yes | active | yes | - |
| KAFKA_AUDIT_PASSWORD | audit-service,kafka-security-init | required | - | yes | active | yes | - |
| KAFKA_IDENTITY_PASSWORD | identity-service,kafka-security-init | required | - | yes | active | yes | - |
| KAFKA_TICKETING_PASSWORD | kafka-security-init,ticketing-platform | required | - | yes | active | yes | - |
| KAFKA_UI_PASSWORD | kafka-security-init,kafka-ui | required | - | yes | active | yes | - |
| MAIL_FROM | ticketing-platform | optional | `no-reply@ticketing.example` | no | active | yes | ticketing-platform |
| MAIL_HOST | ticketing-platform | optional | `sandbox.smtp.mailtrap.io` | no | commented | yes | ticketing-platform |
| MAIL_PASSWORD | ticketing-platform | optional | (empty) | yes | active | yes | ticketing-platform |
| MAIL_PORT | ticketing-platform | optional | `2525` | no | active | yes | ticketing-platform |
| MAIL_SMTP_AUTH | ticketing-platform | optional | `true` | no | commented | yes | ticketing-platform |
| MAIL_STARTTLS | ticketing-platform | optional | `true` | no | commented | yes | ticketing-platform |
| MAIL_USERNAME | ticketing-platform | optional | (empty) | no | active | yes | ticketing-platform |
| OBJECT_STORAGE_APP_ACCESS_KEY | ticketing-platform | required | - | yes | active | yes | ticketing-platform |
| OBJECT_STORAGE_APP_SECRET_KEY | ticketing-platform | required | - | yes | active | yes | ticketing-platform |
| OBJECT_STORAGE_ROOT_PASSWORD | object-storage | required | - | yes | active | yes | - |
| OBJECT_STORAGE_ROOT_USER | object-storage | required | - | no | active | yes | - |
| POSTGRES_ADMIN_PASSWORD | postgres,postgres-provision | optional | (masked) | yes | active | yes | - |
| SECURITY_CURRENT_AUTHORITY_CONNECT_TIMEOUT_MS | ticketing-platform | optional | `250` | no | commented | no | ticketing-platform |
| SECURITY_CURRENT_AUTHORITY_MAX_CONCURRENT_REQUESTS | ticketing-platform | optional | `64` | no | commented | no | ticketing-platform |
| SECURITY_CURRENT_AUTHORITY_READ_TIMEOUT_MS | ticketing-platform | optional | `750` | no | commented | no | ticketing-platform |
| SECURITY_RATE_LIMIT_AUTH_MAX_REQUESTS | identity-service | optional | `5` | no | commented | no | identity-service |
| TICKETING_DB_PASSWORD | postgres,ticketing-platform | required | - | yes | active | yes | - |
| TICKETING_PAYMENT_ALLOW_FORCE_OUTCOME | ticketing-platform | optional | `false` | no | active | yes | ticketing-platform |
| TICKETING_PAYMENT_MOCK_AUTHORIZED_ACCOUNTS | ticketing-platform | optional | (empty) | no | commented | no | - |
| TICKETING_PAYMENT_MOCK_CUSTOMER_CHECKOUT_ENABLED | ticketing-platform | optional | `true` | no | active | yes | - |
| TICKETING_PAYMENT_MOCK_ENABLED | ticketing-platform | optional | `true` | no | active | yes | - |
| TICKETING_PAYMENT_PROVIDER | ticketing-platform | optional | `mock` | no | commented | yes | ticketing-platform |
| TICKETING_PAYMENT_RECONCILE_MS | ticketing-platform | optional | `60000` | no | commented | no | ticketing-platform |
| TICKETING_PAYMENT_VNPAY_ENABLED | ticketing-platform | optional | `false` | no | active | yes | - |
| TICKETING_PAYMENT_VNPAY_ENVIRONMENT | ticketing-platform | optional | `VNPAY_SANDBOX` | no | active | yes | - |
| TICKETING_PAYMENT_VNPAY_INITIATION_ENABLED | ticketing-platform | optional | `false` | no | active | yes | - |
| TICKETING_PAYMENT_VNPAY_RECOVERY_ENABLED | ticketing-platform | optional | `false` | no | active | yes | - |
| TICKETING_PAYMENT_VNPAY_REFUND_ENABLED | ticketing-platform | optional | `false` | no | active | yes | - |
| TICKETING_RATE_LIMIT_TRUST_FORWARDED_FOR | ticketing-platform | optional | `false` | no | active | yes | ticketing-platform |
| TICKETING_REQUIRE_VERIFIED_EMAIL | ticketing-platform | optional | `true` | no | active | yes | ticketing-platform |
| TICKETING_RUNTIME_DB_PASSWORD | postgres-provision,ticketing-platform | required | - | yes | active | yes | - |
| TICKETING_TRANSFER_CUTOFF_MINUTES | ticketing-platform | optional | `60` | no | commented | no | ticketing-platform |
| TICKETING_TRANSFER_MAX | ticketing-platform | optional | `2` | no | commented | no | ticketing-platform |
| TICKETING_WAITLIST_INTERVAL_MS | ticketing-platform | optional | `30000` | no | commented | no | ticketing-platform |
| VNPAY_API_URL | ticketing-platform | optional | `https://sandbox.vnpayment.vn/merchant_webapi/api/transaction` | no | commented | no | ticketing-platform |
| VNPAY_HASH_SECRET | ticketing-platform | optional | (empty) | yes | active | no | ticketing-platform |
| VNPAY_PAY_URL | ticketing-platform | optional | `https://sandbox.vnpayment.vn/paymentv2/vpcpay.html` | no | commented | no | ticketing-platform |
| VNPAY_RETURN_URL | ticketing-platform | optional | (empty) | no | active | no | ticketing-platform |
| VNPAY_TMN_CODE | ticketing-platform | optional | (empty) | yes | active | no | ticketing-platform |
