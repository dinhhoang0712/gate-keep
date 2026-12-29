# Kiến trúc hệ thống

Nguồn sự thật là code và `docker-compose.yml`. Khi tài liệu lệch code, code đúng. Đọc tiếp: [design.md](design.md) (cơ chế lõi), [database.md](database.md), [security.md](security.md).

## Bối cảnh

```mermaid
flowchart TB
    buyer([Người mua]) --> sys[Gate-Keep]
    org([Ban tổ chức]) --> sys
    gate([Nhân viên cổng]) --> sys
    admin([Quản trị]) --> sys
    sys --> smtp[(Máy chủ SMTP)]
    sys <-.-> vnpay[(VNPay, mặc định tắt)]
```

**Yêu cầu chất lượng dẫn dắt thiết kế:** đúng quota và chống dùng lại vé quan trọng hơn tốc độ; cổng phải làm việc được khi mạng yếu; mọi thao tác quan trọng truy vết được.

## Tổng quan

```text
 Trình duyệt (React PWA)                  App mobile (Expo)
          │ :5173                           │ :8087 / :8091 (LAN)
          ▼                                 ▼
   ┌─────────────────── NGINX (container frontend) ───────────────┐
   │ /api/user/**  → identity      /api/admin/audit/** → audit    │
   │ /api/**       → ticketing     /internal/**        → 404      │
   └──────┬──────────────────────────┬──────────────────┬─────────┘
          ▼                          ▼                  ▼
  identity-service :8087   ticketing-platform :8091   audit-service (không publish)
          │                          │                  ▲
          │        outbox → Kafka (SASL/SCRAM + ACL) ───┘
          ▼                          ▼                  ▼
   PostgreSQL 16 :5436: identity_service | ticketing_platform | audit_service
                                     │
                                     └── object storage (RustFS, ảnh bìa)
```

## Thành phần

| Thành phần | Trách nhiệm |
|---|---|
| `identity-service` | đăng ký, đăng nhập, refresh token, xác minh email, đặt lại mật khẩu, quản trị người dùng và role, phát JWT (RS256) và JWKS, trả lời kiểm tra quyền hiện hành cho service khác |
| `ticketing-platform` | modular monolith cho toàn bộ nghiệp vụ bán vé và soát vé |
| `audit-service` | thu nhận sự kiện kiểm toán từ hai service trên, tra cứu, đối soát, xuất dữ liệu (chỉ ADMIN) |
| `audit-contract` | thư viện Java dùng chung: định dạng sự kiện kiểm toán |
| `frontend` | ứng dụng web, gồm màn soát vé chạy được khi mất mạng |
| `mobile` | ứng dụng Expo (xem `mobile/README.md`) |

### Module trong `ticketing-platform`

| Module | Nội dung |
|---|---|
| `catalog` | sự kiện, ảnh bìa, loại vé, coupon, đặt chỗ, vé, chuyển nhượng, khách mời, danh sách chờ, lượt xem |
| `payment` | MOCK, FREE, VNPay; đối soát, hoàn tiền, hồ sơ tài chính cần xử lý |
| `checkin` | thiết bị cổng, soát vé online, quyền offline (designation), đồng bộ offline |
| `notification` | hàng đợi email bền vững và worker gửi SMTP |
| `reporting` | báo cáo, CSV, phân tích theo ngày (đọc dữ liệu của các module) |
| `shared` | bảo mật, outbox, object storage, lỗi HTTP, cấu hình |

Mỗi module theo lớp `web → application (port) → domain ← infrastructure`. Module không gọi thẳng bảng của nhau; phối hợp qua port hoặc sự kiện Kafka.

## Triển khai

Một lệnh `docker compose up` dựng toàn bộ.

| Container | Vai trò | Bộ nhớ tối đa |
|---|---|---|
| `frontend` | NGINX phục vụ web và proxy API | 256 MB |
| `identity-service`, `ticketing-platform`, `audit-service` | ứng dụng Spring Boot | 768 MB mỗi cái |
| `postgres` | ba database | 512 MB |
| `broker`, `zookeeper` | Kafka | 1 GB, 512 MB |
| `object-storage` | RustFS, ảnh bìa | 512 MB |
| `kafka-ui` | xem metadata Kafka, không đọc nội dung | 512 MB |
| `mailpit` | hộp thư demo: nhận mọi email hệ thống gửi, không gửi ra ngoài (UI `127.0.0.1:8025`) | 128 MB |
| `postgres-provision`, `kafka-security-init`, `kafka-provision`, `object-storage-provision`, `offline-key-init` | chạy một lần rồi thoát: role/database, tài khoản Kafka, topic và ACL, bucket và tài khoản ảnh, khóa ký gói offline (idempotent) | |
| `demo-seed` | chạy một lần sau khi web healthy: nạp bộ dữ liệu demo qua các API thật khi `DEMO_SEED_ENABLED=true`; không nạp trùng, không nạp vào stack đã có dữ liệu lạ | |

Thứ tự khởi động: PostgreSQL và ZooKeeper → tạo role và database, tạo tài khoản Kafka → broker → tạo topic và ACL → object storage → tạo bucket, tạo khóa gói offline → ba service → NGINX → nạp dữ liệu demo. Dữ liệu và khóa nằm trong volume có tên.

## Cấu trúc mã nguồn

```text
backend/
├── audit-contract/        định dạng sự kiện kiểm toán
├── identity-service/      identity/{web, application, domain, infrastructure, audit, config}
├── ticketing-platform/    ticketing/{catalog, payment, checkin, notification, reporting, shared}
└── audit-service/         audit/{ingest, persistence, query, reconcile, security}
frontend/src/              pages, components/ui, services, offline
```

## Giao tiếp bất đồng bộ

Producer ghi sự kiện vào bảng `outbox_events` trong cùng transaction nghiệp vụ; relay định kỳ đẩy lên Kafka (at-least-once). Consumer phải khử trùng. Topic được tạo tường minh bởi `docker/kafka/provision.sh`; tự tạo topic đã tắt.

| Topic | Producer | Consumer |
|---|---|---|
| `ticket-reserved` | catalog | chưa có |
| `ticket-issued`, `ticket-resend-requested`, `waitlist-offered` | catalog | notification |
| `ticket-voided` | catalog | notification, checkin |
| `payment-completed`, `payment-failed`, `payment-refunded` | payment | catalog |
| `email-verification-requested`, `password-reset-requested` | identity | notification |
| `audit.events.identity.v1`, `audit.events.ticketing.v1` | identity, ticketing | audit-service |
| `audit.events.dlt.v1` | audit-service | — |

Mỗi topic nghiệp vụ có `<topic>.DLT`. Mỗi service có tài khoản Kafka riêng và chỉ có đúng quyền cần dùng.

## Luồng chính

**Mua vé:** đặt chỗ (vé `RESERVED`, giữ quota 10 phút) → tạo thanh toán → `payment-completed` → catalog ký QR, vé `ISSUED`, phát `ticket-issued` → notification gửi email.

Chi tiết từng cơ chế: [design.md](design.md).

**Soát vé online:** `POST /api/checkin` với `X-Device-Key`. Thứ tự: xác thực thiết bị → tra lặp theo `idempotencyKey` → chữ ký QR → phạm vi sự kiện → nhận vào có khóa theo từng vé.

**Soát vé offline:** ADMIN chỉ định thiết bị cho một sự kiện và kích hoạt → thiết bị tải trust bundle đã ký và lấy lease → khi mất mạng quyết định **tạm thời** tại chỗ, lưu hàng đợi → có mạng thì `POST /api/checkin/offline/sync`; máy chủ đối soát và đưa ra kết quả chính thức.

**Kiểm toán:** mỗi hành động ghi vào ledger cục bộ (`audit_source_event`) trong cùng transaction → relay lên Kafka → `audit-service` lưu vào `audit_events`. Job đối soát so ledger nguồn với kho trung tâm mỗi 5 phút qua `/internal/audit-source/**`.

## Bảo mật

- Access token JWT sống 15 phút, refresh token 7 ngày. Ticketing và audit xác minh chữ ký bằng JWKS.
- Quyền nhạy cảm được hỏi lại identity tại thời điểm gọi, nên thu hồi role hoặc khóa tài khoản có hiệu lực ngay; identity không trả lời thì từ chối (`503`).
- Ba role: `USER`, `ORGANIZER`, `ADMIN`. Chi tiết: [roles-permissions.md](roles-permissions.md).
- Database: mỗi service có role chạy ứng dụng (không sở hữu schema) tách khỏi role chạy migration.
- Cổng quản lý (`9087`, `9091`, `8093`) và `/internal/**` không đi qua proxy công khai.
- QR ký bằng khóa trong volume `ticketing-platform-keys`; mất khóa là mọi QR đã phát vô hiệu.

## Giới hạn đã biết

- Bản phát hành chỉ dùng thanh toán MOCK/FREE; VNPay tắt mặc định.
- Rate limit nằm trong bộ nhớ từng instance.
- Một broker Kafka, một PostgreSQL: cấu hình cho phát triển, chưa phải production.
- Thiết bị offline không biết vé vừa bị hủy hoặc đã dùng ở thiết bị khác cho tới khi đồng bộ.
