# BATCH-03 — Event & Ticket Type Management: thiết kế

| Mục | Giá trị |
|---|---|
| Trạng thái | **WP03-00 hoàn thành, chờ phê duyệt của Technical Lead.** Chưa cho phép triển khai mã nguồn sản xuất; chưa tuyên bố sẵn sàng/PASS |
| Baseline | `main` @ `e9d5445012d3259d92dfb43406e5997957799ad8`, tag `batch-02-v1.0` (BATCH-02 `ACCEPTED_WITH_DEFERRED_DEPENDENCIES`) |
| BA | v2.1.1, SHA-256 `19f3ad2a…a5e401` (khớp), WEB_FIRST, Mobile DEFERRED |
| Phạm vi | FR-EVT-01..09, FR-TYP-01 = 10 FR / 30 AC; 30 finding; 148 TC thiết kế (NOT_RUN); 10 WP / 36 task |

Tài liệu: `01` phạm vi · `02` kiến trúc · `03` ma trận vòng đời · `04` đồ thị giao dịch và khóa · `05` hủy và an toàn tài chính · `06` DB và migration · `07` hợp đồng API · `08` Web · `09` Standard Dataset v2.0 · `10` ADR và quyết định · `11` phụ thuộc chéo batch · `12` kế hoạch triển khai · `implementation-tasks.json` · `cross-batch-obligations.json` · `standard-dataset-v2/ticketing-roster.json`.
QA: `docs/qa/batch-03/`. Kiểm toán: `output/system-audit/ba-v2.1/batches/BATCH-03/`. Bằng chứng/validator: `output/system-audit/ba-v2.1/remediation/BATCH-03/`.

Kiểm tra artifact: `python output/system-audit/ba-v2.1/remediation/BATCH-03/tools/validate_batch03_artifacts.py --repo . --report <file>`. Việc kiểm tra này chỉ xác minh tính nhất quán thiết kế, không phải thực thi TC.
