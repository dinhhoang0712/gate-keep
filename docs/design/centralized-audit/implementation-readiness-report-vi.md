# BATCH-12 Phase 01 - Báo cáo sẵn sàng triển khai (tiếng Việt)

Trạng thái: **đề xuất, chờ Technical Lead**. Giai đoạn này chỉ lập kế hoạch: không sửa code production, không tạo migration/topic, không cài dependency, không chạy thí nghiệm, không stage/commit.
Chi tiết: doc 35, `system-audit-coverage-matrix.csv`, `work-package-register.csv`.

## 1. Phát hiện đã xác minh
- Working tree sạch; mã B07 và migration V19 đã được commit trong `e686de8` (đính chính: V19 không còn "untracked"). Đã commit chưa phải đã được chấp nhận.
- Ticketing đã có V1..V19, số kế tiếp là **V20**.
- **Phát hiện mới F-ID-01 (chưa xác minh runtime):** identity có `V4_identity_integrity.sql` và `V5_security_events.sql` chỉ với **một** dấu gạch dưới. Flyway 10 yêu cầu `V<số>__<mô tả>`, nên hai file này có thể bị bỏ qua, nghĩa là `admin_user_audit` và `security_event` có thể chưa từng được tạo. Round 1 từng ghi các nguồn này là VERIFIED chỉ dựa trên code. Cần kiểm tra bằng Flyway trên DB scratch; không đổi tên khi chưa có phê duyệt vì file có thể đã được áp dụng.
- Revoke thiết bị đã dùng `UPDATE ... WHERE status='ACTIVE'` nên thời điểm thu hồi gốc không bị ghi đè; actor hiện chỉ nằm trong log.
- Ma trận bao phủ 38 hàng (từ controller thực tế): 21 hàng đã có trong catalog, 10 hàng cần sự kiện bổ sung, 5 hàng không audit (đọc/telemetry), 1 ngoài phạm vi (VNPay), 1 bị đóng băng (B08).
- Catalog 46 sự kiện **thiếu** các chức năng đã triển khai: loại vé, coupon, khách mời, ảnh sự kiện, gửi lại vé, waitlist, acknowledge ca tài chính, export CSV báo cáo (PII).

## 2. Quyết định
- D-A05: Chủ dự án đã chỉ định API audit chỉ ADMIN, nên đề xuất coi là đã giải quyết, chờ TL xác nhận.
- D-A07, 10, 14, 15, 16, 18: vẫn OPEN, giữ nguyên văn và khuyến nghị ở doc 35 §3 (D-A16 chặn WP12-03; D-A15 chặn cấu hình broker; D-A14 chặn nghiệm thu E-07).
- Đề xuất bổ sung catalog (AE-IDN-009/010, AE-CAT-001..007, AE-PAY-005, AE-RPT-001) và thí nghiệm mới E-13 (tính nguyên tử PG + REQUIRES_NEW) và E-14 (idempotent + fingerprint xung đột đồng thời). ID cũ không đổi.

## 3. Đóng B07 (CLOSURE-05, F7-12)
Đề xuất nhỏ nhất: migration `V20` thêm cột `revoked_by` nullable; hàng cũ để NULL (không bịa actor); revoke ghi actor trong cùng câu UPDATE có điều kiện; chỉ phát sự kiện audit khi `transitioned()` (id tất định). A7-0056 còn thiếu fixture hoàn tiền `CLAIMED` và `UNCONFIRMED`. A7-0090 và A7-0094 vẫn hoãn do phần cứng. B07 chưa được tuyên bố chấp nhận.

## 4. Thí nghiệm
E-01, E-02, E-05, E-06, E-07 giữ nguyên định nghĩa; tất cả NOT_EXECUTED. Chạy trong container scratch có nhãn, cổng 127.0.0.1, Maven offline, không đụng Kafka/PostgreSQL dùng chung. Cần TL xác nhận phạm vi và cô lập trước khi chạy.

## 5. Kế hoạch triển khai
11 work package WP12-01..10 và WP13-01 (acceptance, task, file dự kiến, migration, test, phụ thuộc, rủi ro, ranh giới rollback) trong `work-package-register.csv`. Thứ tự: đóng B07, B12, Admin Audit Center, rồi quay lại B08.

## 6. Blocker
1. TL phê duyệt gói sẵn sàng, E-13/E-14 và phần bổ sung catalog.
2. F-ID-01 phải được xác minh.
3. D-A15, D-A16 (và các quyết định còn lại ở §2).
4. Java canonicalization (E-09) phải đạt 34/34 vector.
5. Cơ chế credential service-to-service (R2-07) và chính sách XA-22.
6. B07 được chấp nhận và V20 được đóng trước khi tích hợp ledger cho check-in.

Dừng tại cổng TL implementation-readiness. Chưa có test nào được chạy trong giai đoạn này; mọi test vẫn NOT_EXECUTED.
