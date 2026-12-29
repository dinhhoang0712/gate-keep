# Integration Quality Report (BATCH-13)

Cập nhật: 2026-12-17 · Checkpoint: CP-00 (điều phối ban đầu).

**Chưa có cổng chất lượng nào được chạy.** Không có lint, unit, build, Playwright hay test backend nào được thực thi trong checkpoint này. Không đánh dấu PASS cho thứ chưa chạy.

## Cổng theo nhóm màn hình

| Nhóm | API integration | Loading/Empty/Error | Auth | Authz | Responsive | A11y | Business flow | Data consistency | FE lint/test/build | Hồi quy backend mục tiêu |
|---|---|---|---|---|---|---|---|---|---|---|
| DESIGN (shell, UI lib) | N/A | NOT_EXECUTED | NOT_EXECUTED | NOT_EXECUTED | NOT_EXECUTED | NOT_EXECUTED | N/A | N/A | NOT_EXECUTED | N/A |
| PUBLIC | NOT_EXECUTED | NOT_EXECUTED | NOT_EXECUTED | NOT_EXECUTED | NOT_EXECUTED | NOT_EXECUTED | NOT_EXECUTED | NOT_EXECUTED | NOT_EXECUTED | N/A |
| CHECKIN | NOT_EXECUTED | NOT_EXECUTED | NOT_EXECUTED | NOT_EXECUTED | NOT_EXECUTED | NOT_EXECUTED | NOT_EXECUTED | NOT_EXECUTED | NOT_EXECUTED | N/A |
| ORGANIZER | NOT_EXECUTED (B09–B11 BLOCKED bởi GAP-14) | NOT_EXECUTED | NOT_EXECUTED | NOT_EXECUTED | NOT_EXECUTED | NOT_EXECUTED | NOT_EXECUTED | NOT_EXECUTED | NOT_EXECUTED | NOT_EXECUTED |
| ADMIN | NOT_EXECUTED | NOT_EXECUTED | NOT_EXECUTED | NOT_EXECUTED | NOT_EXECUTED | NOT_EXECUTED | NOT_EXECUTED | NOT_EXECUTED | NOT_EXECUTED | N/A |

## Những gì đã kiểm chứng ở CP-00 (chỉ đọc / thăm dò ẩn danh)

| Hạng mục | Kết quả | Mức |
|---|---|---|
| Flyway Dev: ticketing 26, identity 8, audit 4 | đọc `flyway_schema_history` | VERIFIED |
| Image Dev: ticketing/audit `b08`, identity `dev-rev2`, frontend `b08`; các container hạ tầng healthy | `docker ps` | VERIFIED |
| Controller/route backend tồn tại | đọc `@*Mapping` | VERIFIED |
| `GET /api/event` 200; JWKS 200; endpoint bảo vệ trả 401; `checkin/.../analytics` 404 | `curl` ẩn danh qua cổng 5173 | VERIFIED |
| Refund = ADMIN-only | `SecurityConfig.java:126` | VERIFIED |
| `TicketResponse` không có tên sự kiện | đọc DTO | VERIFIED |
| Số route/trang FE, phân loại REDESIGN/KEEP, 33 phát hiện UX, K-01..K-10 | từ Phase 01 | PHASE01, **chưa kiểm lại** |

## Cảnh báo nền

- Cây làm việc có **105 mục chưa commit**; kết quả test sau này phải ghi rõ chạy trên cây nào, không đồng nhất với image Dev.
- Không chạy test trên Dev dùng chung có phá hủy dữ liệu; QA phá hủy dùng DB/stack riêng của phiên QA.
- Chưa có số đo hiệu năng, tương phản, độ trễ nào. Mọi con số như vậy phải đến từ phép đo thật ở các checkpoint sau.


## CP-02 — Backend WP-BE-01/02
| Hạng mục | Kết quả |
|---|---|
| Focused unit/web-slice tests (7 lớp) | **PASS 66/66** — trên bản sao cây (scratchpad), IMPLEMENTED + VERIFIED ở mức đơn vị/web slice |
| PostgreSQL IT cho `findByEventIdIn`, đếm câu SQL | NOT_EXECUTED |
| Full regression, audit-service, audit-contract | NOT_EXECUTED (theo quy tắc dự án) |
| Chạy trên cây chung | NOT_EXECUTED (cây chung từng hỏng test-compile theo B09; chưa tái kiểm) |
| FE tích hợp `event` / `COUPON_INVALID` | NOT_EXECUTED — chưa session FE nào mở |
