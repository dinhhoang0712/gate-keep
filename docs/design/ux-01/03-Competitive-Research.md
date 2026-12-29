# 03 - Nghiên cứu đối thủ và mẫu thiết kế

Phương pháp: 5 truy vấn web công khai (tài liệu trợ giúp, tài liệu nhà phát triển, changelog, trang cửa hàng ứng dụng). **Không đăng nhập vào sản phẩm nào, không xem giao diện nội bộ.** Chỉ ghi điều nguồn nói rõ; khi nguồn không đủ, ghi "không xác nhận". Đây là mẫu tham khảo, không phải sao chép giao diện.

## 1. Ticketbox (Việt Nam)

| Mục | Nội dung |
|---|---|
| Nguồn | MoMo: [Mua vé Ticketbox thanh toán dễ dàng bằng MoMo](https://www.momo.vn/tin-tuc/tin-tuc-su-kien/mua-ve-ticketbox-thanh-toan-de-dang-bang-momo-324); App Store: [ticktBox Scan](https://apps.apple.com/vn/app/ticktbox-scan/id6447705953?l=vi), [Ticketbox Event Manager](https://apps.apple.com/us/app/ticketbox-event-manager/id986830728?uo=4) |
| Quan sát (xác nhận) | Có kênh thanh toán MoMo (bài 2017); có ứng dụng riêng cho nhà tổ chức quét QR bằng camera, kể cả không có internet (mô tả trên App Store); ứng dụng khách có tiếng Việt và Anh. |
| Không xác nhận | Thời gian giữ vé, luồng giao QR, bố cục giao diện: **không tìm thấy trong nguồn công khai**. Không suy diễn. |
| Ưu điểm có thể rút ra | Tách ứng dụng quét cho nhân viên khỏi ứng dụng người mua (hỗ trợ ý tưởng Scanner Portal riêng). Thanh toán nội địa là kỳ vọng của người dùng Việt. |
| Hạn chế | Thiếu bằng chứng cụ thể. |
| Áp dụng | Giữ VNPay/MOCK; hỗ trợ giả thuyết "người dùng Việt mong muốn luồng mua rất ngắn" nhưng cần kiểm chứng bằng nghiên cứu người dùng (UX-AC-USAB-01). |

## 2. Eventbrite (và mẫu chung của đơn vị bán vé)

| Mục | Nội dung |
|---|---|
| Nguồn | Trợ giúp Eventbrite: [Change the registration time limit](https://support.eventbrite.com/hc/it/articles/34862118224658-Change-the-registration-time-limit), [Organizing an event](https://www.eventbrite.ca/help/en-ca/articles/435853/how-to-increase-or-decrease-the-amount-of-time-to-complete-an-order/), [Embedded checkout](https://amp.eventbrite.es/platform/docs/embedded-checkout), [blog](https://www.eventbrite.com/blog/?p=408436); Ticketmaster: [Checkout cart docs](https://ignite.ticketmaster.com/docs/checkout-cart) |
| Quan sát (xác nhận) | Vé chọn được khóa cho đến hết thời hạn do nhà tổ chức đặt, nên nên đặt ngắn cho sự kiện nhu cầu cao. Widget checkout luôn mở ở bước chọn vé. Eventbrite báo cáo chuyển các câu hỏi tùy chọn của biểu mẫu sang sau thanh toán làm tăng chuyển đổi tới 2 lần (số liệu do chính hãng nêu). Ticketmaster mô tả đồng hồ đếm ngược xuất hiện trên mọi trang của checkout để người mua không giữ vé vô hạn. |
| Ưu điểm | Mẫu "chọn vé -> đồng hồ giữ chỗ luôn hiện -> xem lại -> trả tiền". Hạn chế thu thập thông tin trước thanh toán. |
| Hạn chế | Eventbrite không công bố chi tiết UI đồng hồ; một số nội dung chỉ là gợi ý tổng quát. |
| Áp dụng | `ReservationTimer` hiển thị bền vững trên checkout và kết quả; thu thập tối thiểu (tên/email người dùng vé là bắt buộc theo BA nên không thể bỏ). Đồng hồ **dựa `serverTime`** (đã có). Không sao chép "xếp hàng ảo" vì hệ thống không có. |

## 3. pretix (soát vé và quản trị sự kiện)

| Mục | Nội dung |
|---|---|
| Nguồn | [pretixSCAN](https://pretix.eu/about/en/scan), [hướng dẫn Android](https://docs.pretix.eu/guides/pretixscan/android/), [check-in features](https://exp.pretix.eu/about/en/features/checkin), [ticket secrets](https://docs.pretix.eu/en/latest/user/events/ticket_secrets.html), [pretix.cloud scan](https://pretix.cloud/about/en/scan), App Store changelog |
| Quan sát (xác nhận) | Chế độ online kiểm từng lượt với máy chủ để ngăn vào đôi; chế độ offline tải dữ liệu xuống thiết bị và đồng bộ sau; có thể bật offline giữa sự kiện. "Security profile" có thể tắt tính năng (hồ sơ không đồng bộ đơn hàng thì không quét offline; chế độ kiosk cũng vậy). Danh sách check-in độc lập, giới hạn theo sản phẩm. Từ phiên bản 1.21.0 thẻ kết quả hiển thị văn bản check-in và câu trả lời. Hỗ trợ máy quét USB/Bluetooth trên desktop. Tìm kiếm có thể kiểm tra hợp lệ bằng cùng logic với quét. |
| Không xác nhận | Danh sách chính xác các trạng thái kết quả quét (trang bảng so sánh bị cắt khi truy vấn). |
| Ưu điểm | Mô hình chế độ rõ ràng; kết quả tập trung vào một thẻ; "profile" giới hạn rủi ro theo thiết bị. |
| Hạn chế | Mô hình offline đầy đủ là khác với quyết định của BATCH-07/08 (offline chỉ với cờ chỉ định). |
| Áp dụng | `ScanResultCard` một thẻ lớn; thiết lập quét thể hiện rõ "chế độ" và quyền thiết bị; chế độ máy quét phần cứng (đã có trong hệ thống) giữ nguyên. Danh sách theo sự kiện giống "check-in list" cho `EventScope`. |

## 4. Stripe Dashboard

| Mục | Nội dung |
|---|---|
| Nguồn | [Dashboard](https://docs.stripe.com/dashboard), [Dashboard basics](https://docs.stripe.com/dashboard/basics), [Stripe Apps components](https://docs.stripe.com/stripe-apps/components), [Design patterns](https://docs.stripe.com/stripe-apps/patterns) |
| Quan sát (xác nhận) | Thanh bên chính (số dư, giao dịch, khách hàng, sản phẩm); khu "Shortcuts" ghim và trang vừa xem; danh sách lọc theo email, trạng thái, ngày; bộ component có Badge (trạng thái), Table, Chip để lọc, Select. Phân tích bên thứ ba (SaaSFrame) mô tả tab trạng thái, chip lọc viền đứt, badge 12px: **không chính thức**. Token nội bộ không công bố. |
| Ưu điểm | Mẫu danh sách + lọc + chi tiết rất quen thuộc cho Admin; badge trạng thái nhẹ. |
| Hạn chế | Không có tài liệu về token/spacing nên không thể sao chép; thiết kế cho người dùng chuyên nghiệp, mật độ cao. |
| Áp dụng | `DataTable` + `FilterBar` (chip) + trang chi tiết có timeline cho Admin Payments và Financial Cases; badge sáng viền mảnh thay vì nền đặc (cũng đạt tương phản trong `design-tokens.json`). Shortcuts có thể là "mục gần đây" của Studio (chỉ UI, lưu cục bộ). |

## 5. Linear

| Mục | Nội dung |
|---|---|
| Nguồn | [Changelog 2026-03-12 UI refresh](https://linear.app/changelog/2026-03-12-ui-refresh), [How we redesigned the Linear UI](https://linear.app/now/how-we-redesigned-the-linear-ui), [Behind the latest design refresh](https://linear.app/now/behind-the-latest-design-refresh), [Personalized sidebar](https://linear.app/changelog/2024-12-18-personalized-sidebar) |
| Quan sát (xác nhận) | Đợt làm mới 03/2026 nhắm tới giao diện yên tĩnh, nhất quán, dễ quét; header, điều hướng và điều khiển view thống nhất giữa các khu; icon vẽ lại. Bài 2024: giảm nhiễu thị giác, căn chỉnh nhãn/icon/nút, tăng mật độ và thứ bậc điều hướng. Phân tích bên thứ ba: thanh bên được làm mờ để không tranh chú ý khi đã tới đích (nguyên tắc "đừng tranh giành sự chú ý khi chưa xứng đáng": **trích từ phân tích bên thứ ba, chưa xác nhận hết từ bài gốc**). Heading dùng Inter Display, thân Inter. |
| Ưu điểm | Thanh bên trung tính + nội dung nổi; nhất quán header; thông tin dày nhưng yên. |
| Hạn chế | Tối ưu cho công cụ sử dụng hằng ngày; mức mật độ có thể quá cao cho người mua vé hiếm khi dùng. |
| Áp dụng | Sidebar Studio/Admin dùng màu trung tính, mục đang chọn được nhấn nhẹ; layout header trang thống nhất (tiêu đề + hành động chính phải + bộ lọc). Không áp dụng cho Marketplace. |

## 6. Mẫu cần rút ra (tổng hợp)

| # | Mẫu | Nguồn gợi ý | Áp dụng cho Gate-Keep |
|---|---|---|---|
| P1 | Đồng hồ giữ chỗ hiện bền vững qua các bước | Eventbrite, Ticketmaster | Checkout + Result; màu theo ngưỡng (`UX-F24`) |
| P2 | Thu thập tối thiểu trước thanh toán | Eventbrite | Giữ ô bắt buộc theo BA; không thêm câu hỏi |
| P3 | Một thẻ kết quả quét lớn | pretix | `ScanResultCard` |
| P4 | Chế độ/hồ sơ thiết bị tường minh | pretix | Thiết lập quét + thẻ thiết bị |
| P5 | Danh sách-lọc-chi tiết với badge trạng thái | Stripe | Admin, Studio tickets |
| P6 | Điều hướng trung tính, header nhất quán | Linear, Stripe | Studio/Admin shell |
| P7 | Ứng dụng quét tách khỏi ứng dụng mua | Ticketbox (App Store) | Scanner Portal tách layout |

## 7. Những điều không làm

Không sao chép bố cục, màu hay icon của bất kỳ sản phẩm nào. Không khẳng định tính năng của đối thủ ngoài những gì nguồn trên nói. Không có nghiên cứu người dùng thực; các hàm ý ở trên là **giả thuyết thiết kế**.
