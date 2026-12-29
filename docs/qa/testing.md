# Chạy kiểm thử

## Backend

Luôn chạy từ reactor `backend/` để `audit-contract` được build từ checkout hiện tại.

- Lệnh `verify` mặc định chạy **test đơn vị và lát cắt** (surefire). Các test tích hợp `*IT.java` (Testcontainers: PostgreSQL và Kafka thật, cần Docker đang chạy) chỉ chạy khi thêm profile `-Pintegration-tests` (failsafe). CI mặc định chỉ chạy phần đầu.
- Số lớp IT: ticketing-platform 52, identity-service 7, audit-service 6.

```powershell
cd backend
.\mvnw.cmd -B -ntp -pl ticketing-platform -am verify     # identity-service, audit-service tương tự
```

Chạy cả test tích hợp của một service:

```powershell
.\mvnw.cmd -B -ntp -pl ticketing-platform -am verify -Pintegration-tests
```

Chỉ một lớp test (thêm `-Pintegration-tests` khi lớp đó là IT):

```powershell
.\mvnw.cmd -B -ntp -pl ticketing-platform -am verify "-Dit.test=Batch08OfflineSyncIT" "-Dtest=NoSuchTest" "-Dsurefire.failIfNoSpecifiedTests=false" "-Dfailsafe.failIfNoSpecifiedTests=false"
```

## Frontend

```powershell
cd frontend
npm ci
npm run lint
npm run test:unit
npm run build
```

Test trình duyệt (Playwright) dùng API giả lập. Cấu hình riêng theo từng đợt đã được gỡ khỏi repo; chỉ còn `playwright.config.mjs`.

## Mobile

Xem `mobile/README.md`, mục "Kiểm tra".

## Docker Compose

```powershell
docker compose --env-file .env.example config --quiet
```

## CI

GitHub Actions chạy test ba service backend, lint/unit/build frontend, rồi build và khởi động toàn bộ stack để kiểm tra health. Mobile có workflow riêng.

## Kiểm tra hệ thống đang chạy (stack Compose)

| Muốn kiểm | Lệnh | Kết quả đúng |
|---|---|---|
| Bộ dữ liệu demo và bất biến (không bán vượt, không trùng thanh toán, vé đã phát hành) | `bash scripts/demo/seed.sh validate` | `"result": "PASS"` |
| Bất biến dữ liệu sau tải | `docker exec -i postgres psql -U postgres -d ticketing_platform -At < scripts/perf/verify.sql` | mọi dòng bằng 0 |
| Cổng HTTPS của điện thoại | `node scripts/mobile/mobile-verify.mjs --url https://<IP> --ca <ca.crt>` | 26/26 |
| Sao lưu và khôi phục ba database | `scripts/ops/restore-drill.sh <postgres> <thư-mục-ngoài-repo>` | báo cáo schema, số dòng, Flyway khớp |
| Luật cảnh báo Prometheus | `docker run --rm --entrypoint promtool -v "<repo>/docker/monitoring:/t:ro" prom/prometheus:v2.55.1 test rules /t/alerts.test.yml` | `SUCCESS` |
| Bảo mật xác minh email và soát vé online (SEC-02), chỉ trên stack cô lập | `node scripts/perf/sec02-live.mjs <thư-mục-mail> <kết-quả.json>` | 28/28 |
| Tải NFR-11 và soát vé offline, chỉ trên stack cô lập (`docker/perf/compose.perf.yml`) | `scripts/perf/run.sh`, `scripts/perf/k6/offline.js` | ngưỡng đạt, bất biến 0 |
| Kiểm tra bản clone sạch | [fresh-clone-verification.md](../operations/fresh-clone-verification.md) | |

Các script `scripts/perf` từ chối chạy với cổng của stack Development (5173, 8087, 8091).

## Chưa được kiểm thử tự động

Camera và thiết bị thật, mất mạng thật (có kiểm tay trên iPhone Safari: [mobile-checkin-testing.md](../mobile-checkin-testing.md), [ma trận](mobile-verification/platform-test-matrix.md)), VNPay sandbox bằng tài khoản merchant, gửi email thật. Tải NFR-11 đo bằng k6 trên stack cô lập, không chạy trong CI.
