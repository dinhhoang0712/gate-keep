# BATCH-15 evidence manifest (2026-12-18)

Không có token, mật khẩu, khóa thiết bị hay dump dữ liệu trong thư mục này. Dump và khóa nằm ngoài repo và đã bị xóa khi dọn dẹp.

| Thư mục / file | Nội dung | Kết quả |
|---|---|---|
| `nfr/` | NFR-11 trên image cuối (1 lượt: warm-up, tìm kiếm, đặt/thanh toán, soát vé, bất biến, top truy vấn) | PASS |
| `restore/` | diễn tập sao lưu/khôi phục ba database (`*.report`, checksum, số dòng, bất biến sau khôi phục) | PASS |
| `fresh-clone/` | bản clone sạch: `compose-ps.txt`, log nạp dữ liệu, `validate`, số dòng trước/sau restart và tạo lại | PASS |
| `authz/sec02-live-result.json` | SEC-02, auth/authz, soát vé online và quét trùng | 28/28 PASS |
| `offline/` | soát vé offline (k6 + bất biến SQL online/offline) | PASS |
| `rel01/skip-locked-two-relays.txt` | hai relay đồng thời với `FOR UPDATE SKIP LOCKED` | không trùng, không mất |
| `alert-rules-unit-tests.txt`, `alert-metrics-presence.txt` | `promtool test rules` cho 8 rule và sự tồn tại metric | PASS |
| `fresh-clone-v2/` | clone sạch lần hai: Mailpit, offline key, kịch bản điện thoại, cổng HTTPS 26/26, điện thoại ảo, tạo lại container | PASS (không gồm phần cứng thật) |

Kiểm thử chọn lọc (Maven, `-Pintegration-tests` khi là IT): `Batch10NotificationIT` 28/28; `ViewRenderingSurfaceIT` identity 2/2, audit 2/2.
Tệp tường thuật: [../final-report-vi.md](../final-report-vi.md), [../risk-assessments.md](../risk-assessments.md), [../../../operations/runbook.md](../../../operations/runbook.md), [../../../operations/fresh-clone-verification.md](../../../operations/fresh-clone-verification.md).
