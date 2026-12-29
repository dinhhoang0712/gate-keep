# 16 - Offline Scanner UX (extension of Scanner Portal; PROPOSAL, nothing implemented)

Aligned with `docs/design/ux-01` (ScannerShell, `ScanResultCard`, `ConnectionStatus`, state "Tạm thời - chờ đồng bộ" amber, `09-Domain-State-UX.md:85`). UX-01 marks offline as "BATCH-08 only with designation". Visual rule: **provisional is never green and never uses the word "CHO VÀO" alone**; green is reserved for server-confirmed results.

## Status bar (always visible, 48 px per UX-01)
| State | Text (Vietnamese) | Tone |
|---|---|---|
| Online, server-confirmed mode | "Trực tuyến · Kết quả do máy chủ xác nhận" | neutral |
| Online, designated, ready | "Trực tuyến · Đã chuẩn bị soát vé ngoại tuyến (hết hạn HH:mm)" | neutral |
| Offline, authorised | "Ngoại tuyến · Đang soát vé tạm thời (chứng thư còn đến HH:mm)" | amber |
| Offline, not authorised | "Ngoại tuyến · Không được phép soát vé tạm thời. Kết nối mạng để tiếp tục." | red |
| Pending count | "Chờ đồng bộ: N" (button -> queue) | amber if N>0 |
| Last sync | "Đồng bộ lần cuối: HH:mm (thành công/ lỗi)" | neutral |

## Result card
| Local/sync state | Title | Body | Tone |
|---|---|---|---|
| PROVISIONAL | "CHO VÀO TẠM THỜI" | "Chưa được máy chủ xác nhận. Lượt này sẽ được đối chiếu khi có mạng." + ticket id tail, local time | amber |
| Server ACCEPTED (online) | "CHO VÀO" | "Máy chủ đã xác nhận · Lượt #n" | green |
| Synced ACCEPTED (earlier provisional) | "ĐÃ XÁC NHẬN" | "Lượt vào tạm thời lúc HH:mm đã được máy chủ xác nhận (#n)." | green (in list only) |
| Sync DUPLICATE | "XUNG ĐỘT: VÉ ĐÃ DÙNG" | "Máy chủ đã ghi nhận vé này trước đó lúc HH:mm. Người cầm vé đã được cho vào tạm thời - cần xử lý tại cổng." | red |
| Sync EXPIRED_WINDOW | "XUNG ĐỘT: HẾT GIỜ" | "Đồng bộ sau thời điểm hết hạn vé nên máy chủ từ chối. Lượt tạm thời không có giá trị." | red |
| Sync TICKET_VOIDED | "XUNG ĐỘT: VÉ KHÔNG CÒN HIỆU LỰC" | "Vé đã hủy/hoàn tiền/chuyển nhượng." | red |
| Sync EVENT_CANCELLED | "XUNG ĐỘT: SỰ KIỆN ĐÃ HỦY" | "Các lượt vào tạm thời của sự kiện này không còn giá trị." | red |
| Sync WRONG_EVENT / INVALID_SIGNATURE | "XUNG ĐỘT: VÉ KHÔNG HỢP LỆ" | mã chi tiết | red |
| DEVICE_REVOKED | "THIẾT BỊ ĐÃ BỊ THU HỒI" | "Dừng soát vé tạm thời. Còn N lượt chưa đồng bộ - hãy liên hệ ban tổ chức. Không xóa dữ liệu trình duyệt." | red |
| PROTOCOL_CONFLICT | "YÊU CẦU XUNG ĐỘT" | "Không tự động gửi lại. Báo cho quản trị viên." | red |
| Unresolved (network) | "CHƯA XÁC NHẬN" | existing BATCH-07 text; retry same scan | amber |

Local refusals (no provisional): `NO_CERTIFICATE`/`NOT_DESIGNATED` "Thiết bị này chưa được chỉ định soát vé ngoại tuyến. Hãy kết nối mạng." · `CERTIFICATE_EXPIRED` "Chứng thư ngoại tuyến đã hết hạn. Kết nối mạng để làm mới." · `SNAPSHOT_STALE` "Dữ liệu đối chiếu đã cũ. Kết nối mạng để cập nhật." · `BAD_SIGNATURE`/`MALFORMED_QR`/`UNKNOWN_KID` "Mã QR không hợp lệ. Không cho vào." · `WRONG_EVENT` "Vé không thuộc sự kiện này." · `OUTSIDE_WINDOW` "Vé chưa đến giờ hoặc đã hết hạn." · `KNOWN_TICKET_NOT_ADMISSIBLE` "Vé đã bị hủy/hoàn tiền/chuyển nhượng." · `LOCAL_DUPLICATE` "Vé đã được quét tạm thời trên thiết bị này." · `KNOWN_EVENT_CANCELLED` "Sự kiện đã bị hủy. Không cho vào." · `KNOWN_DEVICE_REVOKED` "Thiết bị đã bị thu hồi." · `CLOCK_SUSPECT` "Đồng hồ thiết bị không đáng tin. Kết nối mạng." · `STORAGE_UNAVAILABLE` "Không lưu được lượt quét. Không cho vào tạm thời." · `UNSUPPORTED_BROWSER` "Trình duyệt không hỗ trợ chế độ ngoại tuyến." Refusals are tallied but **never stored as admissions**.

## Panels
1. **Queue panel**: counts by state (chờ / đang gửi / thử lại / xung đột / bị thu hồi), per-item rows with ticket tail, local time, state, server result; actions "Thử lại ngay", "Đồng bộ", "Xuất báo cáo đồng bộ" (no QR), per-conflict "Đã xử lý" (local audited disposition, does not change server data).
2. **Sync progress**: "Đang đồng bộ k/N…" with per-item failures listed; 429/5xx backoff countdown.
3. **Authorization panel**: designation state, certificate expiry, snapshot age, "Làm mới ngay" (online only), warning when expiry < 30 min.
4. **Storage panel**: usage/quota, `persist()` result, warnings.
5. **Update banner**: "Có bản cập nhật. Áp dụng khi hàng đợi đã lưu và không có lượt quét đang xử lý." (never auto-reload).

## Safe device disconnection
Button "Ngắt kết nối thiết bị": if the queue holds non-terminal items => modal "Còn N lượt quét chưa được máy chủ xác nhận" with primary "Đồng bộ rồi ngắt kết nối" (if online), secondary "Giữ lại và ngắt kết nối" (queue stays in browser storage, key cleared from memory), and **no option that deletes the queue**. Disconnect while offline clears the in-memory key only.

## Admin side (Studio, event Devices tab)
"Chỉ định thiết bị soát vé ngoại tuyến" (single choice among the event's ACTIVE devices), status chips ACTIVE / ĐANG KẾT THÚC (chưa đồng bộ xong) / ĐÃ ĐÓNG, "Kết thúc quyền ngoại tuyến", ADMIN-only "Xác nhận chấm dứt theo quy trình (cessation)" with mandatory reason + evidence reference + risk acknowledgement. Refund/transfer/void screens show the existing D-15 reason "Chưa xác lập được việc sử dụng vé ngoại tuyến".

## Accessibility and ergonomics
`aria-live` result region (existing), colour never the only cue (icon + text), 48 px targets, high-contrast amber/red, haptic/sound optional (feature-flag), large font for the status bar; `prefers-reduced-motion` respected.
