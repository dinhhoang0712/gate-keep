# BATCH-03 — Test plan

## 1. Chiến lược
| Mức | Công cụ | Nhóm TC |
|---|---|---|
| UT | JUnit, jqwik (đã có) | MON-02, MON-06, AUTH-05 |
| MVC | `@WebMvcTest`/MockMvc (đã có `ManagementEndpointsSecurityTest`, `CatalogWriteStaleAuthorityTest`) | validate, lỗi, quyền |
| IT-PG | Testcontainers PostgreSQL 16 (có sẵn, `spring-boot-testcontainers`) | vòng đời, phân trang, CONC, FIN, DB |
| WU/E2E | `npm run test:unit`, Playwright live | WEB, MON-01/05 |
| REG | bộ hồi quy BATCH-02 | REG-01..07 |

Máy phát triển cần chọn engine Docker Linux cho Testcontainers (`DOCKER_HOST=npipe:////./pipe/dockerDesktopLinuxEngine`, theo BATCH-02).

## 2. Fixture (tách biệt, không trộn số đếm)
`CLK` đồng hồ cố định · `A`, `B` hai Organizer (ACTIVE, đã xác minh) · `ADM` · `USR` · `FX-EV` event DRAFT còn hạn + lịch bán · `FX-OWN` hai event mỗi chủ · `FX-PAGE25` 25 event công khai + 5 DRAFT · `FX-CAT` 25 MUSIC + SPORTS · `FX-HIST` event với từng trạng thái ticket (RESERVED, hết hạn, hủy, ISSUED, REFUNDED, TRANSFERRED) · `FX-DIRTY` dữ liệu cũ (category NULL, banner `http://`, tên dài) · `FX-DIRTY-TT` loại vé vi phạm (chỉ bản sao cô lập) · `FX-WILD` tên có `%`, `_`, `\` · `IMG` ảnh PNG hợp lệ/biên. Fixture test tự chứa, **không** dùng Standard Dataset chính; Standard Dataset v2.0 chỉ dùng cho xác minh trình diễn.

## 3. Đồng thời
Kỹ thuật: giữ khóa bên A bằng `CountDownLatch`; bên B ở luồng khác; **xác nhận B đang chờ** qua `pg_stat_activity (wait_event_type='Lock')` rồi mới thả A; chạy cả hai thứ tự; hạt giống cố định; `lock_timeout=5s`; theo dõi SQLState `40P01`.

## 4. Quy tắc kết quả
Một TC chỉ chuyển sang PASS sau khi chạy thật, có đường dẫn bằng chứng và build SHA. TC phụ thuộc chéo batch (CONC-01/02/06, EVT-04-S7, EVT-07-01/03, MON-06, FIN-04) không được tính PASS nếu phần batch kia chưa nghiệm thu. Dữ liệu migration xấu chỉ chạy trên DB cô lập tạm thời; DB chính không bị phá hủy.

## 5. Hồi quy sau triển khai
Ticketing `.\mvnw.cmd -B -ntp verify`; Frontend `npm ci`, `npm run lint`, `npm run test:unit`, `npm run build`; Playwright (screen13–18, permissions, live-backend); `docker compose --env-file .env.example config --quiet`; `LifecycleIT`, `ReservationPaymentFlowIT`, `PaymentRecoveryIT`, `VnpayPaymentFlowIT`, `CatalogWriteStaleAuthorityTest`; Identity `verify` chỉ khi chạm Identity.
