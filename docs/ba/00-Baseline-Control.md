# BA-00 — Kiểm soát baseline và quy ước đọc

**BA Baseline v2.2.0 — DECIDED_FOR_COURSE_SCOPE** · 18/12/2026. Quyết định BA được ủy quyền, không phải xác nhận của khách hàng/giảng viên. Trạng thái triển khai theo dõi ở sổ BA-29.

## Thẩm quyền và phiên bản
- Product owner cho phạm vi môn học: ChatGPT đóng vai BA Lead được ủy quyền theo chỉ dẫn của người dùng ngày 09/12/2026. Không bịa phê duyệt của stakeholder, chữ ký, rubric giảng viên hay phỏng vấn bên ngoài.
- Nguồn chuẩn: `requirements.json` (FR, AC, NFR, chính sách), [20-Policy-Decisions](20-Policy-Decisions.md) (cùng 18 quyết định), `contract_clarifications` trong JSON và [27-Contract-Delta](27-Contract-Delta.md). 03, 06, 07, 08, 18, `functional/*`, các tệp JSON và CSV còn lại là bản chiếu của baseline. Nếu thấy lệch, ghi lỗi tài liệu trước khi cài đặt hành vi bị ảnh hưởng.
- `19-Scope-Gaps.md` mô tả khoảng trống tài liệu và thay đổi mục tiêu có chủ đích, không phải kiểm toán mã. `21-v20-Review.md` chỉ ghi lần rà soát tài liệu đó.
- `DECIDED_FOR_COURSE_SCOPE`: quyết định BA có hiệu lực cho đồ án, thay đổi qua change control; không phải mô tả hành vi thực tế. `UNKNOWN`: chưa kết luận kiểm toán mã. `NOT_RUN`: chưa thực thi.
- **Cổng 1:** BA sẵn sàng để kiểm toán khi yêu cầu, quyết định, AC, truy vết và phạm vi đã đủ và nhất quán. **Cổng 2:** sản phẩm được chấp nhận chỉ khi hành vi đã kiểm chứng và UAT đã ghi. Cổng 2 không phải điều kiện của cổng 1.

## Lịch sử phiên bản ngắn
| Bản | Thay đổi nghĩa | Quy mô |
| --- | --- | --- |
| 2.1.1 | CR-IDN-001, CR-IDN-002: khóa đăng nhập và kiểm tra dữ liệu danh tính; thêm 10 AC | 70 FR, 277 AC |
| 2.2.0 | CR-BA-001, CR-BA-002: 7 FR dựng từ tính năng đã xây; tách AC gộp | 77 FR, 333 AC |

Chi tiết: [28-v21-Change-History](28-v21-Change-History.md).

## Quy ước áp dụng cho mọi tài liệu
1. "Owner" là chủ tài nguyên đã xác thực. ADMIN không tự động là người mua hay người chuyển nhượng nếu không được cấp rõ. `holderEmail` là địa chỉ giao vé, không phải quyền sở hữu. Danh sách quản lý không được lộ QR.
2. Mọi yêu cầu được bảo vệ cần chứng thư hợp lệ, chưa hết hạn và tài khoản đang ACTIVE. Thao tác ghi nhạy cảm và dữ liệu cá nhân/quản trị phải theo role, quyền sở hữu và trạng thái khóa **hiện hành**, kể cả khi JWT cũ. Không hỏi được nguồn thẩm quyền thì từ chối; duyệt công khai vẫn hoạt động. Tài khoản ACTIVE chưa xác minh email được đăng nhập (`email_verified=false`), xem sự kiện/hồ sơ, gửi lại xác minh, đăng xuất. Xác minh email chặn đặt chỗ, vào danh sách chờ và tạo thanh toán mới; không chặn khôi phục hay xử lý nghĩa vụ thanh toán đã có.
3. Khoảng thời gian là nửa mở [bắt đầu, kết thúc) trừ khi ghi khác. `now` là giờ server. Mốc hoàn tiền 24 giờ tính cả biên; mốc chuyển nhượng không tính biên; `endsAt` không tính biên. Soát online còn cần sự kiện PUBLISHED: DRAFT/COMPLETED trả `EVENT_NOT_ACTIVE`, CANCELLED trả `EVENT_CANCELLED`; `WRONG_EVENT` dành cho lệch phạm vi thiết bị. Offline không biết được trạng thái sự kiện, hoàn tiền hay thu hồi nếu chưa đồng bộ.
4. Hủy sự kiện ảnh hưởng quyền vào và nghĩa vụ về sau, không giả đảo ngược tiền đã thu. Vé đã ISSUED giữ payment COMPLETED tới khi hoàn tiền được xác nhận hoặc nghĩa vụ được phân loại. `REFUND_REQUIRED` dùng khi đã thu tiền mà không cấp được vé. Payment đang chờ mà sau đó xác nhận không thu tiền thì nhả hold; nếu thu tiền mà không cấp được vé thì giữ hold tới khi xử lý xong, rồi nhả đúng một lần. Không tạo giao dịch thu mới sau khi hủy.
5. Điều kiện hoàn tiền xét trên cả reservation và chuỗi vé hiện hành. VOID chỉ đổi quyền vào, không đổi trạng thái tài chính. Hoàn tự nguyện cần mọi vé hiện hành chưa dùng và còn trong hạn; sự kiện hủy hoặc lỗi cấp vé đã xác minh thì ADMIN xử lý hoàn toàn phần theo ngoại lệ, có lý do. Chuyển nhượng không lách được điều kiện hoàn. Không tuyên bố tiền MOCK/FREE đã được trả lại; tổng MOCK là số mô phỏng, tổng VNPay sandbox là số thử nghiệm.
6. `issuedCount` là tồn kho đã tiêu thụ cộng dồn theo quyền gốc: vé thay thế khi chuyển nhượng không cộng thêm, VOID hay hoàn sau khi cấp không trả lại. `totalIssued` trên dashboard là số vé ISSUED còn hiệu lực. Số vé đã vào (`checkedIn`) và số lượt vào (`acceptedCount`) phải ghi nhãn riêng. No-show tính trên vé còn hiệu lực chưa có lượt vào.
7. Một kịch bản còn liệt kê nhiều phương án là một họ test tham số hóa: chạy từng phương án với mã kỳ vọng cụ thể. `400` dữ liệu sai; `401` chưa xác thực; `403` thiếu quyền/xác minh (khóa đăng nhập: `423`); `404` không tồn tại hoặc ngoài phạm vi; `409` xung đột trạng thái; `429` vượt giới hạn; tệp quá lớn có thể `413`. Từ chối nghiệp vụ khi quét là HTTP 200 kèm outcome; dùng sai replay là 409 (đơn) hoặc lỗi từng phần tử (lô); lô sai định dạng 400; lỗi hạ tầng 5xx. Xem [26](26-Validation-Errors.md).
8. Không bắt buộc route mới nếu hợp đồng hiện có đáp ứng được. Endpoint đề xuất phải có ví dụ request/response/status và test trong kế hoạch trước khi viết mã; thay đổi phá tương thích phải có quyết định và phối hợp Web/Mobile/DB. Đây là tài liệu BA, không phải thiết kế vật lý.
9. Kiểm tải dùng tài khoản/IP giả lập riêng (nếu bỏ qua rate limit phải ghi rõ và có test rate limit riêng); không có công tắc ẩn cho giới hạn nghiệp vụ. Ngưỡng NFR là mục tiêu của đồ án. Trở ngại môi trường phải báo, không tính là đạt.
10. Ưu tiên Must/Should trong một bản phát hành đủ 77 FR (lớp Mobile hoãn theo CR-SCOPE-001). Chỉ change record mới được bỏ một FR; không tự bỏ vì khó làm. Không dùng tiền thật hay chứng thư production.
11. Đăng xuất với refresh token đúng định dạng (còn hiệu lực, đã thu hồi hoặc hết hạn) là 204 lặp lại được; thiếu hoặc sai định dạng là 400. Lưu không chắc chắn thì không báo đã thu hồi.
12. Với yêu cầu giữ chỗ đúng cấu trúc, thứ tự từ chối theo đúng `requirements.json` và bảng quyết định; bị từ chối thì không tạo reservation, vé, lượt coupon hay đổi tồn kho.
13. Thanh toán muộn chưa chắc chắn thì giữ hold và hồ sơ. Hết hạn SLA không bao giờ nghĩa là FAILED, REFUNDED hay đã xử lý. Callback đã xác minh được xử lý bất cứ lúc nào.
14. Cho vào tạm khi offline chỉ ở một thiết bị ACTIVE được chỉ định cho sự kiện và chuẩn bị khi còn online. Thiết bị thay thế cần bằng chứng quyền cũ đã kết thúc; không bảo đảm duy nhất tuyệt đối khi mất mạng.
15. Phân bổ tiền chỉ dùng số nguyên, phần dư gán ổn định; không dùng số thực.

## Phạm vi phê duyệt
Mọi lựa chọn chính sách trong baseline do vai BA được ủy quyền quyết định. Thiết bị di động, khả năng truy vấn của nhà cung cấp thanh toán, chứng thư sandbox, xác nhận của stakeholder, pháp lý khi triển khai thật và kết quả test vẫn là các cổng bằng chứng, không phải điều đã được kiểm chứng.

## Công cụ toàn vẹn (patch 2.0.1)
Bộ kiểm tra đọc văn bản UTF-8. SHA-256 tính sau khi đổi CRLF thành LF, giữ nguyên BOM, CR đơn lẻ, khoảng trắng, dòng trống và ký tự Unicode. `manifest.json` và `validation-report.json` không tự băm chính mình nhưng vẫn được đếm trong tổng số tệp. Kiểm tra JSON Schema báo riêng PASS, FAIL hoặc SKIPPED; SKIPPED không tính là đạt.

## Mốc mã nguồn
| Mốc | Commit | Dùng cho |
| --- | --- | --- |
| Mã được phân tích cho BA v2.0 | `cbb099e` (30/11/2026) | Link dẫn chứng lịch sử; tên tệp theo thời điểm đó |
| `source_snapshot` trong requirements, manifest, RTM | `641bdd8` (09/12/2026) | Commit đưa baseline BA vào repo |
| Mã đối chiếu cho bản 2.2.0 | `038e6ac` cộng thay đổi chưa commit | 7 FR mới và [sổ trạng thái](29-Implementation-Status.md) |
