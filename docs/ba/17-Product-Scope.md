# BA-17 — Phạm vi sản phẩm và ranh giới phát hành

**BA Baseline v2.2.0 — DECIDED_FOR_COURSE_SCOPE** · 18/12/2026. Quyết định BA được ủy quyền, không phải xác nhận của khách hàng/giảng viên. Trạng thái triển khai theo dõi ở sổ BA-29.

## Phạm vi baseline
77 FR trong [18-Feature-Catalog](18-Feature-Catalog.md) thuộc 17 miền, 12 NFR, 18 quyết định chính sách. Gồm: danh tính và phân quyền; tạo, sửa, danh mục, ảnh bìa, lịch bán sự kiện; tìm kiếm và phân trang; giữ chỗ và tồn kho; thanh toán, đối soát, hoàn tiền; vòng đời vé; thiết bị và soát vé online/offline; coupon, danh sách chờ, khách mời; thông báo; báo cáo và phân tích; kiểm toán tập trung.

Cho vào tạm khi offline chỉ trên một thiết bị được chỉ định mỗi sự kiện, có thay thế có kiểm soát. Theo dõi thanh toán treo gồm cảnh báo bền và xử lý của ADMIN có dẫn chứng. Job nội bộ không cần màn hình riêng trừ khi FR yêu cầu hiển thị trạng thái.

## Ngoài phạm vi
Chọn ghế và sơ đồ chỗ ngồi; chợ bán lại công khai; giá động; NFT/blockchain; vận hành tiền thật; dự phòng đa vùng; kế toán/thuế bên ngoài; đăng nhập mạng xã hội; sửa hồ sơ và tính năng mạng xã hội; universal link; hoàn tiền một phần; đa tiền tệ; tự động hoàn tiền hàng loạt qua nhà cung cấp; tích hợp phần cứng cổng ngoài camera/nhập tay/đầu đọc bàn phím; trình soạn chính sách; bắt khách mời xác minh email trước khi cấp vé; sửa loại vé sau khi tạo. Muốn thêm phải có change record. Quy trình thủ công cho hủy và hoàn tiền vẫn trong phạm vi.

## Bản phát hành hiện tại: Web trước

**CR-SCOPE-001 — APPROVED — hiệu lực 10/12/2026, từ BATCH-02 trở đi.**

| Trong phạm vi | Hoãn |
| --- | --- |
| Ứng dụng React Web, giao diện đáp ứng | Cài đặt và sửa lỗi riêng cho di động native |
| Identity Service, Ticketing Platform, Audit Service | Bản build Android/iOS và bằng chứng nghiệm thu native |
| REST API, xác thực, phân quyền | Môi trường phát triển Expo, E2E và đơn vị cho di động |
| PostgreSQL, Flyway, đồng thời ở tầng dữ liệu | |
| Hạ tầng Docker, test backend/API/Web, tích hợp | |

Mã Expo giữ nguyên, không tính là bằng chứng cho bản phát hành này. Yêu cầu dùng chung Web/Mobile được thực hiện qua Web.

**CR-SCOPE-002 (chỉ MOCK/FREE) — PROPOSED, chưa duyệt.** Ảnh hưởng nếu duyệt: xem [11-Change-Review](11-Change-Review.md).

## Cam kết theo kênh
- **Web:** người mua, organizer, admin, soát vé bằng camera, nhập tay hoặc đầu đọc; hàng đợi offline bền.
- **Di động native (hoãn):** cùng hành trình người dùng, lưu khóa an toàn, hàng đợi native, quay lại từ trang thanh toán, chia sẻ tệp. Không yêu cầu giống từng điểm ảnh. Bản web của Expo không phải bằng chứng native.
- **API:** giữ hợp đồng ổn định trừ khi yêu cầu đổi; gọi trực tiếp vẫn chịu cùng quyền và bất biến.
- **Dữ liệu:** trạng thái bền, ràng buộc giao dịch; BA không quy định lược đồ vật lý.

## Cổng
BA baseline sẵn sàng để đối chiếu; không cần duyệt từng chính sách. Chấp nhận sản phẩm là việc riêng, cần bằng chứng test và ý kiến người dùng. Chính sách production thật hay phê duyệt của nhà cung cấp nằm ngoài baseline.
