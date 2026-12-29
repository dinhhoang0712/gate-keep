# 13 - Ước lượng phạm vi và quyết định cần Technical Lead

## 1. Kiểm kê thực tế làm cơ sở ước lượng

| Hạng mục | Số lượng | Nguồn |
|---|---|---|
| Mã nguồn frontend | ~7.800 dòng JS/JSX/CSS (19 page component, 29 thẻ `<Route>`) | `frontend/src` |
| Màn hình logic | 36: 32 hiện có (một số cần tách hoặc dựng lại), 3 mới, 1 hoãn | `screen-inventory.csv` |
| Dòng route | 34 (17 giữ nguyên, 8 di chuyển tab -> đường dẫn, 4 alias, 3 mới, 1 đổi, 1 cải thiện) | `route-mapping.csv` |
| Component | 34 (P0: 13, P1: 14, P2: 7) | `component-inventory.csv` |
| Trạng thái UI | 36 | `ui-state-matrix.csv` |
| Phát hiện UX | 38 (8 High, 22 Medium, 6 Low, 2 Info) | `ux-findings.csv` |
| Dòng ánh xạ API | 46 (36 sẵn sàng ở FE, 5 chờ BATCH-07, 3 thiếu API, 2 UI-only) | `api-screen-mapping.csv` |
| Tiêu chí nghiệm thu | 31 | `ux-acceptance-criteria.json` |
| File test hiện có | 38 (8 unit + spec Playwright) cần bảo trì selector | `frontend/tests` |

## 2. Ước lượng công sức (khoảng, người-ngày)

> **Đây là ước lượng thô từ kiểm kê, chưa phải cam kết.** Giả định: 1 kỹ sư frontend thành thạo React/Tailwind + 1 người làm thiết kế/QA bán thời gian; mã được viết bởi người (không tính AI hỗ trợ); chưa tính chờ BATCH-07; độ tin cậy trung bình, biên +/-30%. Cần hiệu chỉnh sau prototype UX-02.

| Bước | Phạm vi | Ước lượng |
|---|---|---|
| UX-02 Prototype và duyệt | Mock hi-fi cho 6 màn then chốt, phông, thử nghiệm với người dùng nhỏ, cài/chuẩn bị công cụ QA | 8-12 |
| M0 Việc nhỏ | 5 sửa nhanh + test | 1-2 |
| M1 Nền tảng | tokens, 13 component P0, format, từ điển trạng thái, story/test | 8-12 |
| M2 Shell + route | 5 shell, bảng route, alias, switcher, 404/403 + test bảng route | 5-7 |
| M3 Marketplace | Catalog, Detail (tách 648 dòng), Checkout, Result | 10-14 |
| M4 Personal | Tách MyTickets (740 dòng), trang chi tiết vé, hàng đợi, Profile | 8-11 |
| M5 Studio | 11 màn, sidebar, checklist, chuyển tab -> route, cập nhật test | 12-16 |
| M6 Admin | Overview, Users, Devices, Payments + case deep link | 7-10 |
| M7 Scanner | Layout, 3 lớp kết quả, camera states, test an toàn (sau BATCH-07) | 6-9 |
| M8 Auth + dọn | 5 màn auth, xóa CSS/icon trùng | 4-6 |
| QA xuyên suốt | Baseline hình ảnh, quét responsive, kiểm tra trợ năng, live journeys | 10-14 |
| **Tổng** | | **~79-113 người-ngày** (khoảng 4-6 tháng-người; 10-14 tuần với 2 người) |

Phần chưa được tính: nghiên cứu người dùng thật quy mô lớn, nội dung (chính sách hoàn/chuyển, hỗ trợ), minh họa/ảnh, i18n ngoài tiếng Việt, mobile (Expo), thay đổi backend cho các GAP.

## 3. Thứ tự và phụ thuộc

```text
Duyệt UX-01 -> UX-02 (prototype) -> M0 -> M1 -> M2 -> M3 -> M4 -> M5 -> M6 -> M8
                                                              \-> M7 (sau khi BATCH-07 chấp nhận)
GAP-03 (xác nhận DTO vé) phải xong trước M4; GAP-04 trước hiển thị doanh thu ở M5.
```

## 4. Quyết định cần Technical Lead

| ID | Quyết định | Khuyến nghị của nghiên cứu | Hậu quả nếu bỏ lỡ |
|---|---|---|---|
| D-UX-01 | Chấp nhận mô hình 5 portal trong một SPA (không tách ứng dụng) | Chấp nhận | Phải chọn lại kiến trúc |
| D-UX-02 | Giữ màu thương hiệu `#4353ff` hay đổi | Giữ, gom về token | Đổi sẽ cần chọn lại toàn bộ palette và kiểm tương phản |
| D-UX-03 | Phông: ngăn xếp hệ thống hay tự lưu trữ (Inter / Be Vietnam Pro / Plus Jakarta Sans); ảnh hưởng PWA scanner | Đánh giá bằng trang mẫu dấu chồng ở UX-02, mặc định hệ thống | Rủi ro dấu bị cắt, hoặc tăng tải/ngoại tuyến |
| D-UX-04 | Route chuẩn mới (`/events`, `/account/*`) với alias vĩnh viễn; giữ `/manage`, `/admin`, `/checkin`; không đổi `/checkout/:reservationId`, `/payment-result`, `/payment/result`, `/reset-password`, `/verify-email` | Chấp nhận; **xác nhận mẫu email identity-service** | Link email hoặc return URL VNPay hỏng |
| D-UX-05 | Cho phép công cụ QA mới (axe-core, Lighthouse CI, tải trình duyệt Playwright) | Cho phép riêng ở UX-02 | Không đo được trợ năng/hiệu năng |
| D-UX-06 | Thêm quy tắc ESLint `no-restricted-imports` để thi hành ranh giới module | Chấp nhận (cấu hình, không dependency) | Phụ thuộc chéo quay lại |
| D-UX-07 | Phạm vi nhúng tài sản (icon registry nội bộ, minh họa) thay emoji | Chấp nhận icon nội bộ, không thêm thư viện icon | Phải duyệt thư viện icon |
| D-UX-08 | Hoãn PC-06 Đơn hàng và ORG-10 Lịch sử vào cổng tới khi có API (GAP-01, GAP-07) | Hoãn | Dựng lên API chưa tồn tại |
| D-UX-09 | Thứ tự M7 Scanner sau BATCH-07; không sửa file BATCH-07 đang viết | Chấp nhận | Xung đột hợp đồng thiết bị/outcome |
| D-UX-10 | Trả lời các GAP-03..GAP-06 (DTO tóm tắt vé, cờ mô phỏng trong báo cáo, số vé còn lại, phản hồi hủy sự kiện) | Xác nhận đầu UX-02 | Thiết kế dựa trên dữ liệu có thể không có |
| D-UX-11 | Chính sách giao diện cho thanh toán MOCK trong môi trường chạy thật (banner bền, nhãn doanh thu) | Bắt buộc | Có nguy cơ hiểu nhầm doanh thu |
| D-UX-12 | Có thực hiện nghiên cứu người dùng thật (>= 5 người/nhóm) trước M3 | Có, ở UX-02 | Persona vẫn chỉ là giả thuyết |

## 5. Rủi ro chính

1. **Luồng tiền và soát vé** (M3, M7) có hậu quả cao nếu hồi quy; dùng bộ bất biến `UX-F36`/`UX-AC-SAFE-*` làm cổng.
2. **Đụng chạm BATCH-07** ở thiết bị/scanner; tránh bằng thứ tự và quyết định D-UX-09.
3. **Bảo trì test**: 38 file test phụ thuộc DOM; ngân sách cập nhật đã nằm trong ước lượng.
4. **Dữ liệu chưa xác nhận** (GAP-03..06) có thể thay đổi thiết kế thẻ vé và báo cáo.
5. **Chưa có bằng chứng viewport**: có thể phát hiện thêm vấn đề responsive khi chạy quét ở UX-02.
