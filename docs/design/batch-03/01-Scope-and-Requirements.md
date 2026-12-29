# 01 — Phạm vi và kiểm kê yêu cầu BATCH-03

Baseline BA v2.1.1, `docs/ba/requirements.json` SHA-256 `19f3ad2a90a410e93a017c5a9b1d27df50119d44ac776da35e530f23b6a5e401` (đã xác minh khớp). Phạm vi phát hành WEB_FIRST (CR-SCOPE-001); Mobile **DEFERRED**, không phải N/A nghiệp vụ.

| FR | Tên | AC |
|---|---|---|
| FR-EVT-01 | Tạo event | AC-EVT-01-01..03 |
| FR-EVT-02 | Publish | AC-EVT-02-01..03 |
| FR-EVT-03 | Hủy | AC-EVT-03-01..03 |
| FR-EVT-04 | Xem công khai và tìm kiếm | AC-EVT-04-01..03 |
| FR-EVT-05 | Quản lý event | AC-EVT-05-01..03 |
| FR-EVT-06 | Sửa event | AC-EVT-06-01..03 |
| FR-EVT-07 | Lịch bán | AC-EVT-07-01..03 |
| FR-EVT-08 | Danh mục và lọc | AC-EVT-08-01..03 |
| FR-EVT-09 | Ảnh banner | AC-EVT-09-01..03 |
| FR-TYP-01 | Tạo loại vé | AC-TYP-01-01..03 |

**10 FR / 30 AC** (đối soát bằng validator từ `requirements.json`). Ngoài phạm vi: FR-TYP-02 (BATCH-04/09), FR-EVT-10 (nghĩa vụ chuyển batch, xem `11-Cross-Batch-Dependencies.md`; BATCH-03 không tuyên bố hoàn tất).

**Kiểm kê hiện hành:** 30 finding F03-01..F03-30 (`output/.../batches/BATCH-03/findings.json`); **148 test case thiết kế** (78 theo FR + 70 xuyên suốt; thay cho 141 đã duyệt do thêm TC-AUTH-06/07, TC-FIN-01..04, TC-CONC-12 — mỗi TC thêm có lý do trong `docs/qa/batch-03/README.md`); 10 work package; 36 task; 15 nghĩa vụ chuyển batch. Tất cả TC **NOT_RUN**; độ phủ thiết kế 30/30 AC **không phải** nghiệm thu.

Chính sách liên quan: PD-03, 05, 08, 11, 14, 16, 18; BRule-001, 005, 013, 016, 022, 023.
