# Coordination Hub — SESSION-FULLSTACK-COORDINATOR

Cập nhật: 2026-12-17 · CP-02 (mở rộng vai trò). Đây là **nguồn thông tin điều phối duy nhất**; mọi sổ khác được liên kết từ đây, không nhân bản.

## 1. Điều lệ vai trò (hiệu lực từ CP-02)

SESSION-FE-COORDINATOR mở rộng thành **SESSION-FULLSTACK-COORDINATOR**: điều phối Backend, Frontend, Infrastructure, Integration; chủ động rà soát backend readiness, phát hiện lỗi, điều phối sửa chữa, quản lý API contract, kiểm chứng tích hợp, báo cáo định kỳ cho Project Owner và TL. Không có session điều phối nào khác.

**Không đổi (giữ nguyên ranh giới):**
- Phê duyệt TL cho: đổi Business Rule, nghiệp vụ ngoài BA, API không tương thích, phạm vi PII/quyền dữ liệu, migration rủi ro dữ liệu lịch sử, đổi kiến trúc/công nghệ, Kafka contract dùng chung, thay đổi lớn Audit/Payment.
- Coordinator tự xử lý được: lỗi trái BA, sai tài liệu API, thiếu field BA đã xác định, thay đổi bổ sung tương thích ngược, validation, phân quyền theo policy đã chốt, thiếu test hồi quy cho hành vi đã xác định.
- **Deployment control hiện hành** quyết định mọi triển khai Dev. Không tự triển khai, commit, push, tag. Không triển khai Dev từ working tree chưa nghiệm thu (DEC-C01).
- Quyền sở hữu file theo `frontend-ownership-matrix.md`; backend: một chủ cho mỗi module/contract/migration (xem §3). Không sửa migration đã áp dụng; không Flyway clean/reset volume; không test phá hủy trên Dev dùng chung; không chạy full regression sau thay đổi nhỏ; không email thật; không VNPay thật.
- Báo cáo phân biệt IMPLEMENTED / VERIFIED / BLOCKED / DEFERRED / NOT_EXECUTED.

## 2. Chỉ mục sổ

| Sổ | Nội dung |
|---|---|
| [session-work-register.md](session-work-register.md) | Session, wave, cổng, WP |
| [frontend-ownership-matrix.md](frontend-ownership-matrix.md) | Route/file → session |
| [backend-capability-matrix.md](backend-capability-matrix.md) → [phase-01/05](../phase-01/05-backend-capability-matrix.md) | Năng lực backend + baseline Dev |
| [api-contract-register.md](api-contract-register.md) | Hợp đồng tạm + nhật ký delta |
| [backend-gap-register.md](backend-gap-register.md) | Gap 01–15 |
| [be-work-packages.md](be-work-packages.md) | WP-BE-01/02 |
| [migration-register.md](migration-register.md) | Số migration, cấp phát |
| [dependency-register.md](dependency-register.md) | Phụ thuộc |
| [decision-register.md](decision-register.md) | Quyết định TL/Coordinator |
| [integration-quality-report.md](integration-quality-report.md) | Cổng chất lượng |
| [coordinator-report-vi.md](coordinator-report-vi.md) | Báo cáo theo checkpoint |
| [progress.json](progress.json) | Trạng thái máy đọc |
| (mới, sẽ lập) `readiness-register.md` | Kết quả rà soát backend readiness theo module |

## 3. Quyền sở hữu backend/infra (mới, bổ sung)

| Phạm vi | Chủ hiện tại | Ghi chú |
|---|---|---|
| Hợp đồng API, `api-contract-register`, Migration Register | Coordinator | Một nơi cấp số migration |
| Module `catalog`, `payment`, `checkin`, `notification`, `reporting` (ticketing) | **Chưa session nào đang sửa**; B09–B12 chưa commit thuộc các batch trước | Coordinator chỉ sửa file ngoài tập 105 mục bẩn, hoặc sau khi commit |
| identity-service, audit-service, `audit-contract` | như trên | Thay đổi audit/payment lớn → TL |
| Docker Compose, `.env.example`, nginx, scripts | Coordinator + deployment control | Đổi cần `docker compose --env-file .env.example config --quiet` |
| Dev environment | Deployment control | Không tự triển khai |

## 4. Kế hoạch rà soát Backend Readiness (chưa thực hiện — NOT_EXECUTED)

Mục tiêu: có `readiness-register.md` cho từng module, mỗi mục gắn BA/AC, controller, DTO, quyền, test hiện có, trạng thái trên Dev.

| Bước | Việc | Cách (local-first, không dựng thêm QA stack) |
|---|---|---|
| R1 | Đối chiếu từng controller ↔ DTO ↔ `docs/api/*`; chốt tên trường (đóng GAP-13, GAP-12) | đọc mã |
| R2 | Ma trận phân quyền route ↔ `SecurityConfig` ↔ `ROLE-PERMISSION-MATRIX-v2.1.1` | đọc mã; test mục tiêu hiện có |
| R3 | Kiểm tra Kafka/outbox/consumer trùng (Hybrid) | đọc cấu hình; không chạy worker trùng |
| R4 | Xác minh runtime bằng token thử (cần tài khoản thử do Owner/TL cấp) | gọi API Dev chỉ đọc hoặc local cô lập |
| R5 | Đối chiếu Development Upgrade V27–V29: danh mục thay đổi cần có trước khi nâng cấp | đọc migration + `docs/design/batch-10/04`, `batch-11` |
| R6 | WP-BE-01/02 (khi TL cho phép) + test mục tiêu | Maven reactor `-pl <service> -am`, test chọn lọc |

Thứ tự: R1 → R2 → R5 chạy được ngay (chỉ đọc). R4 chờ tài khoản thử. R6 chờ TL.
