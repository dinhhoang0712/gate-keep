# Evidence manifest - BATCH-14 (2026-12-18)
Mọi file đã lọc bí mật (không token, không mật khẩu, không nội dung .eml, không `setup_data` k6).
| Thư mục | Nội dung | Phục vụ |
|---|---|---|
| baseline, after, after-b500 | k6 NFR-11 3 vòng + bất biến + top query | Mục 2 báo cáo |
| nfr-boot35 | NFR 1 vòng trên Spring Boot 3.5.16 | Hồi quy hiệu năng sau nâng cấp |
| mixed-stress | S5 tải hỗn hợp, S6 stress duyệt 60→500 VU | Mục 2 |
| offline-s4 | Đồng bộ offline 10 thiết bị sau sửa pool + bất biến | PERF-OFF-01 |
| sec02 | 28 kiểm tra SEC-02 trên stack tích hợp | SEC-02 |
| trivy | Tóm tắt Trivy cuối (4 image) | SEC-31, cve-inventory.md |
| v30 | EXPLAIN ANALYZE trước/sau, chi phí ghi, khóa | PERF-02 |
| alerts | Diễn tập ServiceDown/OutboxBacklog + REL-01 (mẫu Hikari/outbox) | Mục 5 |
| soak | CSV 30 s/mẫu + tóm tắt k6, 30 phút | Mục 7 |
| lighthouse | before.json, after.json (20 trang) | Mục 7 |
Hồi quy: log Maven nằm ngoài repo (thư mục tạm); số liệu tóm tắt ở mục 8 của final-report-vi.md.
Không có: log đầy đủ Maven, JSON Trivy gốc (chỉ tóm tắt, để tránh phình repo).
