# BA-12 — Role and permission matrix

**BA Baseline v2.2.0 — DECIDED_FOR_COURSE_SCOPE** · 18/12/2026. Quyết định BA được ủy quyền, không phải xác nhận của khách hàng/giảng viên. Trạng thái triển khai theo dõi ở sổ BA-29.

Buyer is a business actor, not a separate JWT role; Staff uses `X-Device-Key`. Role/ownership and current ACTIVE authority checked server-side. Admin global grants only where explicit. No UI-only security.

| Action | Guest | USER | ORGANIZER | ADMIN | Device | Trace |
| --- | --- | --- | --- | --- | --- | --- |
| Public event/type/quote/view analytics event | Yes | Yes | Yes | Yes | Public only | EVT-04,TYP-02,RPT-04 |
| Register/login/forgot/reset | Yes | Yes | Yes | Yes | No | IDN-01..08 |
| Own profile/refresh/logout | No (refresh token separately) | Own (ACTIVE unverified included) | Own (ACTIVE unverified included) | Own | No | IDN-02,03,04,09 |
| Admin list/role/lock | No | No | No | All (last admin guard) | No | IDN-10..12 |
| Reserve, join waitlist, create new payment | No | Verified own | Verified own | Verified own | No | RES-01..05,PAY-01,WLT-01..03 |
| Cancel eligible existing hold/waitlist entry | No | Own, ACTIVE account | Own, ACTIVE account | Only explicitly granted | No | RES-05,WLT-02 |
| Read/resolve existing payment obligation | No | Own, account ACTIVE | Own, account ACTIVE | All current-authority scope | No | PAY-03,06,07,09,10 |
| Create event / upload image | No | No | Yes | Yes | No | EVT-01,09 |
| Manage event, schedule, type, coupon, guest | No | No | Own event | All | No | EVT-02,03,05..08,TYP-01,CPN-01..02,GST-01 |
| Read ticket detail/resend | No | Own | Own as buyer | All detail/resend explicitly; resend targets stored holderEmail | No | TKT-03,04 |
| Transfer ticket | No | Own eligible | Own eligible | Own eligible only | No | TKT-05 |
| Void/manage event tickets | No | No | Own event; no QR list | All; no QR list | No | TKT-06,07 |
| Refund & payment admin lookup | No | No | No | All eligible | No | PAY-07,09,10 |
| Create/list/revoke/designate device | No | No | Own event; designation online; one offline authority/event | All/global; designation online | No | CHK-01..03,06 |
| Submit scans | No | No JWT alone | No JWT alone | No JWT alone | Active scoped or global | CHK-04..09 |
| Reports / export / analytics | No | No | Own event | All | No | RPT-01..03,05 |
| Central audit search/detail/export/reconciliation/replay | No | No | No | All | No | AUD-01..05 |
| Scan history | No | No | Own event | All | Own device only | CHK-10 |
| Notification delivery status | No | No | Own event | All | No | NTF-03 |

Protected resource access: invalid credentials 401; missing role/unverified/locked authority 403 (login locked 423); wrong ownership or hidden resource 404; business conflict 409. Check-in device outcomes per decision table. Test A/B, stale JWT after revocation, last ADMIN, global device, invalid and revoked keys.
