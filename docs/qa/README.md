# Kiểm thử và QA

- [testing.md](testing.md): **cách chạy test hiện tại**.
- Các thư mục còn lại (`batch-*`, `centralized-audit`, `consolidation-*`) và `ROLE-PERMISSION-VERIFICATION-v2.1.1.md` là báo cáo, bằng chứng của từng đợt. Đó là hồ sơ lịch sử, không cập nhật theo code.

## Đợt mới nhất

| Đợt | Nội dung |
|---|---|
| [batch-14/](batch-14/final-report-vi.md) | tăng cường: NFR-11, bảo mật, CVE, giám sát, soak, Lighthouse |
| [batch-15/](batch-15/final-report-vi.md) | sao lưu/khôi phục, runbook, dữ liệu demo, kiểm tra clone sạch, đánh giá rủi ro ([risk-assessments.md](batch-15/risk-assessments.md)), bằng chứng ([MANIFEST](batch-15/evidence/MANIFEST.md)) |
| [ba-ac-acceptance/](ba-ac-acceptance/README.md) | nghiệm thu theo AC: 7 AC có thẻ trong mã test (5 PASS, 2 PARTIAL), chạy trên Postgres thật; baseline BA giữ nguyên `NOT_RUN` |
| [mobile-verification/](mobile-verification/handoff-session-mobile.md) | kiểm chứng camera và soát vé trên điện thoại thật: ma trận, kết quả, phát hiện |

## Bằng chứng đã đổi chỗ (18/12/2026)

Thư mục `output/` ở gốc dự án không còn nữa. Các biên bản cũ vẫn ghi đường dẫn tại thời điểm lập; tra theo bảng sau:

| Đường dẫn cũ | Vị trí hiện tại |
|---|---|
| `output/system-audit/ba-v2.1/remediation/` | đã gỡ khỏi cây mã; xem trong [lịch sử git tại 038e6ac](https://github.com/SE2026-30-2/reliable-event-ticketing/tree/038e6ac/output/system-audit/ba-v2.1/remediation) |
| `output/evidence/vt-048/`, `output/pdf/` | [`docs/qa/vt-048/`](vt-048/) |
| `output/local-runtime/`, `output/dev-mail/`, `output/standard-dataset/` | `.local/runtime/`, `.local/dev-mail/`, `.local/standard-dataset/` (chỉ trên máy chạy, git bỏ qua) |
| `tools/scanner-lab/` | `scripts/scanner-lab/` |
