# 09 — Cấp lại chứng chỉ và dọn dẹp sau nghiệm thu

Nguyên tắc: **không xóa dữ liệu Development** nếu Owner chưa quyết định. Mọi bước dưới đây hoặc chỉ ảnh hưởng container/file của phiên Mobile, hoặc là thu hồi (revoke), không xóa.

## A. Chứng chỉ (CA + server, thư mục `%USERPROFILE%\.gate-keep-dev-tls`, ngoài repo)
| Tình huống | Làm gì |
|---|---|
| Còn hạn ≥3 ngày, SAN đúng IP | `mobile-up.ps1` tự **REUSE** — không làm gì. Kiểm tra riêng: `mobile-cert.ps1 -CheckOnly` (thoát mã 3 nếu cần cấp lại). |
| IP LAN đổi (DHCP) / chứng chỉ server sắp hết hạn, **CA còn hạn** | `mobile-up.ps1` tự cấp lại **chỉ chứng chỉ server** (CA giữ nguyên ⇒ **không phải cài lại CA trên điện thoại**). Khuyến nghị đặt DHCP reservation cho PC. |
| **CA** sắp hết hạn (hiện hết hạn 2026-12-27) | Script dừng và báo. Gỡ CA cũ khỏi mọi điện thoại → xóa thư mục TLS (hoặc `mobile-down.ps1 -RemoveCertificates`) → chạy lại `mobile-up.ps1` → cài CA mới (so vân tay SHA-256 in ra) và bật tin cậy lại. |
| Nghi lộ khóa riêng | Như dòng trên **ngay lập tức**, rồi gỡ CA cũ ở mọi thiết bị. |
Hạn 14 ngày là chủ ý (giảm thiệt hại nếu lộ); không kéo dài để tiện.

## B. Sau nghiệm thu
1. Thu thập evidence (`docs/qa/mobile-verification/evidence/`) — không chứa khóa/QR.
2. `scripts\mobile\mobile-prepare.ps1 cleanup --owner-authorized`: thu hồi (revoke) authority và thiết bị `MV-*`. **Không xóa** sự kiện/vé; liệt kê id để Owner quyết định hủy/xóa theo quy trình của dự án.
3. `scripts\mobile\mobile-down.ps1` (recreate `frontend` không kèm cổng HTTPS; backend/DB không đổi); thêm `-RemoveCertificates` sau khi đã gỡ CA khỏi điện thoại.
4. Xóa file riêng `.local\runtime\mobile\*.private.*` (khóa thiết bị + QR) khi không còn cần.
5. Điện thoại: gỡ hồ sơ CA, xóa biểu tượng Home Screen, xóa dữ liệu website; PC: `netstat -ano | findstr :443` không còn LISTENING (hoặc `docker ps` không còn `->8443/tcp` ở `frontend`).
6. Dữ liệu Dev còn lại: sự kiện `MV-<ngày> …`, vé khách mời, bản ghi check-in và audit do các bài test tạo — là **bằng chứng**, giữ nguyên cho tới khi Owner/TL quyết định.
