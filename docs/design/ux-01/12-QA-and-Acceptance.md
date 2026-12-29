# 12 - Kế hoạch chất lượng UI và tiêu chí nghiệm thu

Tiêu chí đo được, có phương pháp và loại bằng chứng: [`ux-acceptance-criteria.json`](ux-acceptance-criteria.json) (31 tiêu chí). Tài liệu này mô tả chiến lược.

## 1. Nguyên tắc tách bằng chứng

| Nhãn | Nghĩa | Được dùng để khẳng định |
|---|---|---|
| `STATIC` | Đọc mã/token/tài liệu | Cấu trúc, tương phản token, không còn `window.alert` |
| `MOCKED` | Playwright với API giả (route-mock) | Giao diện xử lý đúng mọi trạng thái đã thiết kế |
| `LIVE` | Docker stack và backend thật, dataset đã seed | Hành trình nghiệp vụ end-to-end, quyền, tích hợp |
| `USER-RESEARCH` | Người tham gia thật | Khả dụng, thời gian hoàn thành tác vụ |

**Báo cáo QA không được gộp `MOCKED` vào `LIVE`.** Ảnh chụp mock không phải bằng chứng hoàn tiền/camera/thanh toán thật (cũng là quy tắc của `mobile/UI-REFERENCE.vi.md`). Quy ước của repo: không đánh dấu đạt nếu chưa chạy; ghi rõ mục bị bỏ qua và lý do môi trường. Theo ghi nhớ làm việc của dự án, chạy test **tập trung theo phạm vi thay đổi**, không chạy toàn bộ hồi quy trừ khi người dùng yêu cầu.

## 2. Ma trận kiểm thử

| Mảng | Cách kiểm | Công cụ hiện có / cần quyết định | Bằng chứng | Tiêu chí |
|---|---|---|---|---|
| Hồi quy chức năng | Giữ test hiện có; cập nhật selector theo trang đã chuyển; thêm test cho guard và alias | Playwright (đã có) + `node --test` | MOCKED | UX-AC-NAV-02, UX-AC-FORM-02 |
| Hồi quy hình ảnh | `toHaveScreenshot` cho 9 màn x 2 viewport; baseline trước khi đổi | Playwright (đã có) | MOCKED | UX-AC-VIS-01 |
| Responsive | Quét 320, 360, 390, 768, 1024, 1280, 1536 px; kiểm tràn ngang, mục chạm, nút chính bị cắt | Playwright | MOCKED | UX-AC-RESP-01, -02 |
| Bàn phím | Thứ tự tab, focus nhìn thấy, bẫy focus dialog, Esc, trả focus | Playwright + thủ công | MOCKED | UX-AC-A11Y-02 |
| Trình đọc màn hình | NVDA (Windows), VoiceOver (iOS) cho 5 hành trình: đăng nhập, đặt chỗ, thanh toán kết quả, chuyển nhượng, quét | Thủ công, nhật ký | LIVE | UX-AC-A11Y-03 |
| Tương phản | `contrast_checks` trong token + quét tương phản tự động | Script đã có + (axe: **cần duyệt dependency**) | STATIC, MOCKED | UX-AC-A11Y-04 |
| Khả dụng biểu mẫu | Test xác thực, bảo toàn dữ liệu, lỗi theo trường | Unit + Playwright | MOCKED | UX-AC-FORM-01 |
| Khôi phục lỗi | Mất mạng, 5xx, 401 giữa phiên, 429 | Playwright route-abort | MOCKED | UX-AC-STATE-02 |
| Tương thích route | Bảng route: mọi alias + URL hợp đồng | Playwright | MOCKED | UX-AC-NAV-02 |
| An toàn thông tin xác thực thiết bị | Khóa một lần: hiện một lần, xóa khi đóng, không vào URL/log | Playwright DOM + review mã | MOCKED | UX-AC-SAFE-05 |
| An toàn thanh toán | Ma trận trạng thái thanh toán; query giả mạo; đồng hồ máy khách lệch | Playwright | MOCKED + LIVE (mock provider) | UX-AC-SAFE-01..03 |
| An toàn soát vé | Ngắt mạng/timeout/5xx không bao giờ xanh; UUID giữ khi thử lại; outcome lạ -> từ chối | Playwright + unit | MOCKED; **LIVE khi BATCH-07 được chấp nhận** | UX-AC-SAFE-04, -06 |
| Tích hợp backend thật | Đăng ký-xác minh, giữ chỗ-thanh toán MOCK-nhận vé, chuyển nhượng, waitlist, tổ chức tạo-xuất bản, thiết bị đăng ký-thu hồi, admin tra cứu | Playwright live (harness có sẵn: `live-backend.spec`, `batchNN-*.live.spec`) | LIVE | UX-AC-INT-01 |
| Trình duyệt | Chrome/Edge/Firefox/Safari iOS 16+/Samsung Internet; scanner PWA trên Android Chrome, iOS Safari | Thủ công | LIVE | UX-AC-BROW-01 |
| Hiệu năng | Ngân sách JS vào trang đầu, LCP, CLS; độ phản hồi quét | Lighthouse/Playwright trace (**cần duyệt công cụ**) | MOCKED; thiết bị thật | UX-AC-PERF-01, -02 |
| Phông tiếng Việt | Trang mẫu dấu chồng trên 4 hệ điều hành | Thủ công | LIVE | UX-AC-I18N-02 |
| Khả dụng người dùng | 5 người mỗi nhóm persona; tác vụ có kịch bản | Phiên có điều phối | USER-RESEARCH | UX-AC-USAB-01 |

## 3. Cổng kiểm tra cho mỗi bước chuyển đổi (M1..M8)

1. `npm run lint` không lỗi; `npm run test:unit`; `npm run build` thành công.
2. Spec Playwright liên quan chạy xanh (mocked); các spec LIVE liên quan khi backend dev sẵn sàng.
3. Tìm kiếm tĩnh: không còn `window.alert/confirm`, không còn import chéo `pages/` -> `components/`, không `outline-none` thiếu thay thế, không `#hex` ngoài `tokens.css` trong mã mới.
4. Bảng trạng thái (`ui-state-matrix.csv`): mỗi hàng của màn vừa chuyển có test.
5. Chụp lại baseline hình ảnh; xem ảnh bằng mắt người (không chỉ so điểm ảnh).
6. Báo cáo ghi rõ mục nào MOCKED, mục nào LIVE, mục nào BỎ QUA và vì sao.

## 4. Tiêu chí chấp nhận UX tổng thể (cổng chuyển giao)

- 100% màn trong `screen-inventory.csv` có trạng thái EXISTS/NEW hoàn thiện đủ 4 trạng thái chung (tải, rỗng, lỗi, không quyền).
- 100% hàng `ui-state-matrix.csv` của phạm vi đã chuyển có biểu diễn và test.
- 0 vi phạm axe nghiêm trọng; mọi tiêu chí `Must` trong JSON đạt hoặc có ngoại lệ được Technical Lead ký.
- Không có hồi quy so với bất biến an toàn (UX-F36).
- Không có thay đổi hợp đồng backend ngoài `10-API-to-UI-Mapping.md` đã duyệt.

## 5. Rủi ro kiểm thử

| Rủi ro | Biện pháp |
|---|---|
| Playwright chưa có trình duyệt trên máy này | Cài bằng quy trình đã duyệt ở UX-02 (cần phê duyệt vì là tải xuống nhị phân); báo cáo hiện tại không có ảnh mới |
| BATCH-07 chưa chấp nhận nên test thiết bị/scanner dễ lệch | Làm M7 sau; test mocked bám `admission-result-contract.json` của BATCH-07 |
| Test cũ bám DOM/class | Chuyển selector sang role/label/testid theo từng trang |
| Ảnh baseline phụ thuộc phông/hệ điều hành | Cố định môi trường chụp; so sánh ngưỡng 0,2% và xem tay |
| Người dùng thật chưa tham gia | Nhãn `USER-RESEARCH` không được tính là đã đạt cho đến khi có phiên thực |
