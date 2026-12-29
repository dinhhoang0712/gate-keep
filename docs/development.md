# Hướng dẫn cho thành viên phát triển

Dành cho người vừa kéo code về, cần chạy hệ thống bằng Docker rồi phát triển hoặc sửa lỗi. **Chưa từng chạy dự án?** Làm [getting-started.md](getting-started.md) trước. Cấu hình chi tiết: [setup.md](setup.md); vận hành: [operations/runbook.md](operations/runbook.md).

## 1. Lần đầu

Cần Git và Docker Desktop (Compose v2), khoảng 8 GB RAM. Để sửa code cần thêm Java 21 (backend) và Node 22 (web, mobile).

```bash
git clone https://github.com/SE2026-30-2/reliable-event-ticketing.git
cd reliable-event-ticketing
bash scripts/init-env.sh        # PowerShell: .\scripts\init-env.ps1
```

`init-env` tạo `.env` từ `.env.example` (không ghi đè) và sinh `NOTIFICATION_TOKEN_KEY` (bắt buộc). Nên đổi cả các giá trị `change-me`; hai khóa `OBJECT_STORAGE_APP_ACCESS_KEY` và `OBJECT_STORAGE_APP_SECRET_KEY` cần tối thiểu 20 ký tự (job `object-storage-provision` tự tạo bucket và tài khoản).

```bash
docker compose up -d --build
docker compose ps -a
```

Kết quả đúng: các dịch vụ `healthy`; các job khởi tạo (`postgres-provision`, `kafka-security-init`, `kafka-provision`, `object-storage-provision`) ở trạng thái `Exited (0)`. Job `demo-seed` nạp dữ liệu demo (khoảng 15 phút vì giới hạn auth 5 lần mỗi phút; xem `docker compose logs -f demo-seed`); nó chỉ chạy một lần, các lần `up` sau nhận ra đã nạp. Tắt bằng `DEMO_SEED_ENABLED=false`.

Mở <http://localhost:5173>, đăng nhập `admin@ticketing.local` / `Admin@12345`.

> Mật khẩu database và Kafka được ghi vào volume ở lần chạy đầu. Đổi chúng trong `.env` sau đó có thể làm dịch vụ không đăng nhập được.

## 2. Mỗi ngày

```bash
git switch main
git pull
docker compose up -d --build      # build lại phần có thay đổi
```

Sau khi pull, so `.env` với `.env.example` để thêm biến mới.

```bash
docker compose stop               # tạm dừng, giữ nguyên dữ liệu
docker compose down               # gỡ container, giữ dữ liệu
```

> **Không** dùng `docker compose down -v`: lệnh này xóa database, khóa ký vé và ảnh đã tải lên.

## 3. Sửa code

### Sửa web (`frontend/`)

Container web phải build lại mỗi lần sửa, nên khi phát triển hãy chạy Vite và để Docker lo backend:

```bash
docker compose stop frontend
cd frontend
npm ci
npm run dev                        # http://localhost:5173, tự tải lại khi sửa
```

Vite gọi thẳng `localhost:8087` và `localhost:8091`, không cần cấu hình gì.

Riêng các trang **kiểm toán** (`/admin/audit`) không chạy được trên Vite vì `audit-service` chỉ đi qua NGINX. Kiểm tra chúng bằng `docker compose up -d --build frontend`.

### Sửa backend (`backend/`)

Build lại đúng dịch vụ vừa sửa:

```bash
docker compose up -d --build ticketing-platform     # hoặc identity-service, audit-service
docker compose logs -f ticketing-platform
```

Sửa `audit-contract` thì build lại cả ba dịch vụ. Chạy từ mã nguồn trên Windows không qua Docker: xem phần đầu của `scripts/local-hybrid/start.ps1`.

### Sửa app mobile (`mobile/`)

```bash
cd mobile && npm ci && npm start
```

Xem [mobile/README.md](../mobile/README.md).

### Đổi database

Thêm **file Flyway mới** trong `src/main/resources/db/migration` của service. Không sửa file đã chạy. Số phiên bản mới nhất: [database.md](system/database.md).

## 4. Tìm lỗi

| Muốn | Lệnh |
|---|---|
| Xem dịch vụ nào hỏng | `docker compose ps -a` |
| Log một dịch vụ | `docker compose logs --tail 200 ticketing-platform` |
| Theo dõi log trực tiếp | `docker compose logs -f identity-service ticketing-platform` |
| Vào database | `docker compose exec postgres psql -U postgres -d ticketing_platform` |
| Xem sự kiện Kafka | <http://localhost:8086> |
| Thử API | <http://localhost:8091/swagger-ui.html>, <http://localhost:8087/swagger-ui.html> |
| Khởi động lại một dịch vụ | `docker compose restart ticketing-platform` |

Database gồm `ticketing_platform`, `identity_service` và `audit_service`.

**Thứ tự nên làm khi gặp lỗi:** xem `ps -a` → đọc log của dịch vụ không `healthy` (tìm `ERROR` đầu tiên, không phải cuối cùng) → nếu là lỗi từ giao diện, mở tab Network để lấy mã trạng thái và `code` trong phản hồi → tìm quy tắc liên quan trong [nghiệp vụ](system/business-flows.md) và [API](api/README.md).

| Triệu chứng | Nguyên nhân thường gặp |
|---|---|
| Dịch vụ khởi động lại liên tục, log nhắc `NOTIFICATION_TOKEN_KEY` | chưa sinh khóa |
| `port is already allocated` | cổng 5173, 8087, 8091, 5436, 9092, 8086, 8025 hoặc 9000 đang bị chiếm |
| Flyway báo lỗi phiên bản 27 | database từ bản cũ, xem [setup.md](setup.md#nâng-cấp-từ-bản-cũ-lỗi-flyway-phiên-bản-27) |
| Build dừng khi tải thư viện | mạng chập chờn, chạy lại lệnh build |
| `403` khi đặt vé | email chưa xác minh; máy cá nhân có thể đặt `TICKETING_REQUIRE_VERIFIED_EMAIL=false` |
| Tải ảnh bìa lỗi (503) | `docker compose run --rm object-storage-provision` |
| `429` khi đăng nhập/đăng ký | giới hạn 5 lần mỗi phút mỗi IP, chờ một phút |
| Không thấy dữ liệu demo | `docker compose logs demo-seed`; xem [setup.md](setup.md#bộ-dữ-liệu-demo) |
| Không thấy email | hộp thư demo <http://localhost:8025> |
| Điện thoại không bật camera | cần HTTPS: [mobile-checkin-testing.md](mobile-checkin-testing.md) |
| Soát vé offline báo chưa cấu hình | `.env` để trống `TICKETING_CHECKIN_OFFLINE_BUNDLE_*` hoặc chưa kích hoạt quyền offline ở `/admin/offline-authority` |

## 5. Trước khi gửi code

Chạy kiểm tra cho phần đã sửa:

```bash
# backend
cd backend && ./mvnw -B -ntp -pl ticketing-platform -am verify
# web
cd frontend && npm run lint && npm run test:unit && npm run build
# compose
docker compose --env-file .env.example config --quiet
```

Một số test backend cần Docker đang chạy. Xem [cách chạy test](qa/testing.md).

```bash
git switch -c fix/ten-loi          # hoặc feat/…, docs/…, chore/…
git add <các file đã sửa>
git commit -m "fix(checkin): mô tả ngắn"
git push -u origin fix/ten-loi
```

Mở pull request vào `main`, đợi CI xanh và có người review.

**Không** commit `.env`, khóa, mật khẩu hay file trong `.local/`. Quy tắc đầy đủ: [CONTRIBUTING.md](../CONTRIBUTING.md) và [AGENTS.md](../AGENTS.md).
