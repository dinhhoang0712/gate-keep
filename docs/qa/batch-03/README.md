# BATCH-03 — QA design

Trạng thái thực thi (QA01 closure, 2026-12-11): **145 PASS / 1 PARTIAL / 2 DEFERRED / 0 FAIL / 0 BLOCKED / 0 NOT_RUN** trên 148 TC (xem `test-execution-results.csv`, `acceptance-matrix.md`, `expectation-deltas.md`). Chưa nghiệm thu cuối cùng. Độ phủ thiết kế (30/30 AC có ≥1 TC) không phải nghiệm thu. Bằng chứng BATCH-02 (Identity 38, Ticketing 224, Frontend 13, Playwright 74 kịch bản duy nhất, validator 26/26, dataset 120 tài khoản, `stale-authority-live.json` 18/18, `CatalogWriteStaleAuthorityTest` 5 test) là **baseline hồi quy**, không được tính là kết quả BATCH-03.

| Tệp | Nội dung |
|---|---|
| `test-cases.json`, `test-cases.csv` | 148 TC (nguồn sự thật): 78 theo FR + 70 xuyên suốt; 30 TC chính giữ ID BA (`TC-EVT-xx-yy`, `TC-TYP-01-yy`) |
| `requirements-test-traceability.csv` | 30 AC → task, TC (xuôi/ngược; validator kiểm tra) |
| `test-automation-backlog.csv` | 7 mục tự động hóa |
| `Test-Plan.md` | Chiến lược, fixture, môi trường, hồi quy, tiêu chí kết quả |
| `Readiness-Checklist.md` | Điều kiện trước khi triển khai |

## Thay đổi so với 141 TC đã duyệt (có lý do)
| TC | Lý do |
|---|---|
| +TC-AUTH-06, TC-AUTH-07 | `/api/manage/**` và GET detail DRAFT chưa có bằng chứng BATCH-02 (F03-14 chỉ đóng cho ba route ghi) |
| +TC-FIN-01..04 | Bảo vệ tài chính tối thiểu khi hủy (F03-27) và ghi nhận khe hở RB-1 |
| +TC-CONC-12 | Điều kiện của U-06: kiểm chứng hàng đợi khóa trên PostgreSQL thật |
| Sửa TC-CONC-09 | `Confirm` sau hủy **không** phát hành vé (thay hành vi hiện trạng) |
| Sửa TC-DB-02..06 | Không có `catalog_backfill_log`; artifact bằng chứng; guard-and-fail; danh mục đúng PD-14 |
| Sửa TC-TYP-01-S3, TC-EVT-06-S3/S4, TC-EVT-03-S3, TC-EVT-09-S4 | Rút `price×quota`; DRAFT hết hạn (U-05); U-04; tên property U-08 |

Mobile: không TC thực thi (DEFERRED theo CR-SCOPE-001); mỗi TC ghi `mobile = DEFERRED`.
