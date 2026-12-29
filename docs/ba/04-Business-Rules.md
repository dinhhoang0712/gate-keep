# BA-04 — Business rules and invariants

**BA Baseline v2.2.0 — DECIDED_FOR_COURSE_SCOPE** · 18/12/2026. Quyết định BA được ủy quyền, không phải xác nhận của khách hàng/giảng viên. Trạng thái triển khai theo dõi ở sổ BA-29.

| Rule | Normative rule | Policy | Trace |
| --- | --- | --- | --- |
| BRule-001 | Chỉ PUBLISHED trong cửa sổ bán, event chưa end; hủy dừng bán; hậu quả theo EVT-10. | PD-03,PD-11 | FR-EVT-03,FR-RES-01 |
| BRule-002 | issuedCount+reservedCount<=quota; đếm physical ticket, transfer không tăng. | PD-01,PD-16 | FR-RES-02 |
| BRule-003 | TTL 10 phút; expiresAt exclusive; protected payment không tự release. | PD-02 | FR-RES-03,FR-RES-05 |
| BRule-004 | ACTIVE unverified users may login with email_verified=false; verification gates new reserve, waitlist and payment creation, not recovery or existing payment obligation resolution. | PD-08 | FR-RES-01,FR-WLT-01 |
| BRule-005 | Tiền nguyên cents=1/100 VND; giá chốt ở reserve; server tính. | PD-16 | FR-PAY-01,FR-CPN-03 |
| BRule-006 | Một payment/reservation; authorize trước replay. | PD-13 | FR-PAY-02 |
| BRule-007 | Chỉ verified payment mới issue PURCHASE; FREE cũng completed; GUEST/TRANSFER là ngoại lệ hợp lệ. | PD-17 | FR-TKT-01,FR-GST-01 |
| BRule-008 | VNPay signature+amount+state verified; browser không authoritative. | PD-13 | FR-PAY-04,FR-PAY-05 |
| BRule-009 | Verified late collection without fulfillment creates one durable REFUND_REQUIRED obligation; unresolved collection is never auto-failed/refunded; only provider-confirmed full refund records REFUNDED; ADMIN follows durable alert and 24h/48h operational targets. | PD-12 | FR-PAY-07,FR-PAY-10 |
| BRule-010 | Device key một lần, hash at rest, global chỉ ADMIN. | PD-13,PD-15 | FR-CHK-01,FR-CHK-03 |
| BRule-011 | maxEntries 1..50, distinct accepted entries <= N; atomic. | PD-05,PD-13 | FR-CHK-05 |
| BRule-012 | Offline admission is PROVISIONAL and server commit order/time is final; only one event-scoped ACTIVE designated device may admit offline; late sync rejects; no global uniqueness guarantee during partition. | PD-04,PD-05 | FR-CHK-06,FR-CHK-07 |
| BRule-013 | Organizer chỉ own event; wrong ownership 404; admin role hiện hành. | PD-08 | FR-EVT-05,FR-TKT-07 |
| BRule-014 | Transfer old→TRANSFERRED, new ID/QR; max2, cutoff exclusive, unused. | PD-06 | FR-TKT-05 |
| BRule-015 | Coupon one redemption/reservation; rollback/release đúng một lần. | PD-16 | FR-CPN-03 |
| BRule-016 | Bundle 1..20; integer net allocation orders physical tickets by reservation ordinal 1..N, uses base=floor(T/N), remainder=T mod N, gives base+1 to first remainder tickets; sum exactly T; no floating-point. | PD-16 | FR-TYP-01,FR-CPN-03 |
| BRule-017 | First-fitting waitlist, live cap5, one per type; offer real hold. | PD-07 | FR-WLT-01,FR-WLT-03 |
| BRule-018 | Guest 1..200 all-or-none, 0 cash, no QR list. | PD-16 | FR-GST-01 |
| BRule-019 | Audit fresh attempt; exact authenticated replay no new count. | PD-13 | FR-CHK-08,FR-CHK-09 |
| BRule-020 | Revenue from actual confirmed (simulated/sandbox) payment, CSV safe. | PD-12,PD-15 | FR-RPT-01,FR-RPT-02 |
| BRule-021 | Cap active reserved 10 physical/account across types; rate10/min/IP. | PD-01 | FR-RES-04 |
| BRule-022 | Schedule half-open; existing holds survive schedule edit, cancel special. | PD-11 | FR-EVT-07 |
| BRule-023 | Cancel event classifications durable; no new rights, no fabricated refunds. | PD-03 | FR-EVT-10 |
| BRule-024 | Refund full reservation; 24h inclusive voluntary; unresolved locks rights; no partial. | PD-12 | FR-PAY-07 |
| BRule-025 | Access authority current; protect last ADMIN ACTIVE. | PD-08 | FR-IDN-11,FR-IDN-12 |
| BRule-026 | Replay bound device and canonical request; conflicting UUID no data disclosure. | PD-13 | FR-CHK-09 |
| BRule-027 | Delivery failure never changes entitlement; retry and visible status. | PD-17 | FR-NTF-01,FR-NTF-02 |
| BRule-028 | Retention minimizes PII, preserves unresolved payment. | PD-15 | NFR-05,NFR-10,NFR-12 |
| BRule-029 | Analytics unique per viewId, calendar buckets timezone, no buyer flow dependency. | PD-14 | FR-RPT-04,FR-RPT-05 |
| BRule-030 | Field validation server mandatory, owner/price not accepted from client. | PD-18 | FR-RES-01,FR-PAY-01 |
| BRule-031 | Đọc nhạy cảm, xuất và replay kiểm toán phải được ghi nhận trước khi thực hiện; không ghi được thì từ chối. | PD-13,PD-15 | FR-AUD-02,FR-AUD-03,FR-AUD-05 |
| BRule-032 | Không cắt bớt im lặng kết quả xuất kiểm toán; kết quả tra cứu không khẳng định đã đầy đủ. | PD-15 | FR-AUD-01,FR-AUD-03 |
| BRule-033 | Bằng chứng kiểm toán chỉ được thêm; xem xét sai lệch không sửa, đóng hay xóa dữ liệu; replay không lặp lại nghiệp vụ. | PD-13 | FR-AUD-04,FR-AUD-05 |

## Invariants
- `0 <= reservedCount`, `0 <= issuedCount`, `reservedCount + issuedCount <= quota`; `remaining = quota - reservedCount - issuedCount`.
- `ticketCount = quantity * bundleSize`; `activeReserved(owner) <= 10` under default; protected holds remain counted until release. No quota consumed by WAITING entry alone.
- `gross = quantity * unitPriceCents`; percent discount = floor(gross * percent /100); fixed discount = min(gross, quantity * fixedCents); `net = gross-discount`; sum priceCents of original reservation tickets = net. For N physical tickets distribute floor(net/N), add 1 cent to first net mod N tickets. Never double-charge on transfer.
- Each reservation has at most one internal payment request; verified settlement transitions once logically, redelivery harmless; provider uncertainty cannot be interpreted as failure or refund success.
- `0 <= acceptedEntries(ticket) <= maxEntries`; unique entryNo in 1..N; transfers never occur after accepted entry; old transferred/void/refunded QR not accepted. Event cancel/unresolved refund checked online. Device local result is never authoritative.
- Coupon redemption <= maxRedemptions when present; one increment/reservation, at most one release for canceled unissued hold. Guest all-or-none. One live waitlist entry per owner/type, <=5 overall.
- Owner authorization for every resource access; no protected QR from manager list; no sensitive raw credential logs.
- Net revenue = sum verified captured amounts − sum verified full refunds; report distinguishes provider MODE, simulated receipts and sandbox; no revenue from GUEST/FREE. VOID does not imply refund.

See [state transition tables](23-State-Transitions.md) and [decision tables](13-Decision-Tables.md).
