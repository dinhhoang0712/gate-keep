# BA-09 — Screen inventory, Web/Mobile behavior & data contract

**BA Baseline v2.2.0 — DECIDED_FOR_COURSE_SCOPE** · 18/12/2026. Quyết định BA được ủy quyền, không phải xác nhận của khách hàng/giảng viên. Trạng thái triển khai theo dõi ở sổ BA-29.

## UX requirements shared across screens
- Screen/page inventory is a logical target, not a claim that routes already exist. Existing source screen names are audit leads from mobile parity and frontend tree. Reuse current navigation/components; no requirement for 24 separate pages.
- Show loading, empty, field error, unauthorized, conflict, retryable error, success and stale status where relevant. Disable duplicate submit during request, but server still enforces idempotency. Preserve nonsecret input on recoverable errors. Never store passwords in local persistence; session/device-key storage appropriate to channel; logout clears local credentials and sensitive views, queued device scans are separate and must not silently disappear.
- Display VND from `cents/100` without truncating fractional accounting units; amount confirmation uses exact server value. Display dates in local timezone, transmit ISO-8601 UTC/offset; server owns eligibility. UI cannot bypass role, quota or state rules. Show actual API error message only if safe; never show stack trace/secret.
- Responsive Web and mobile accessible controls: label fields and error text; keyboard navigation and visible focus on Web; status not conveyed by color alone; camera permission fallback manual; cancellation/refund/transfer destructive actions require confirmation. No dummy button for out-of-scope action.

## Navigation
```mermaid
flowchart TD
 Home --> Detail --> Quote --> Hold --> Payment --> Result --> Tickets --> TicketDetail
 Detail --> Waitlist
 Waitlist --> Hold
 Login --> Profile
 Home --> Login
 Manage --> EventForm --> EventOverview
 EventOverview --> TicketTypes
 EventOverview --> Coupons
 EventOverview --> Guests
 EventOverview --> Devices
 EventOverview --> Reports
 Devices --> Checkin
 Admin --> Users
 Admin --> Payments
 Admin --> Devices
```

## Logical screen specifications
| ID | Screen | Actor | Field / data | Validation / constraints | Actions | UI states / failure behavior | FR suffix | Web / mobile audit lead |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| SCR-01 | Register | Guest | email,password,fullName | Required; email normalized <=254; password 8..128; fullName1..120; role not input | Submit, sign in, verify email instruction | 201; 400 field errors,409 duplicate,429 retry; no password echoed | IDN-01 | RegisterPage; register |
| SCR-02 | Login | Guest | email,password | Required; valid email; password opaque | Sign in, forgot, register | Loading,401 wrong,423 locked; ACTIVE unverified login carries email_verified=false and can reach profile/resend/public browsing | IDN-02,03,06 | LoginPage; login |
| SCR-03 | Verify email | Guest/User | token from link or manual | Required opaque; no token log | Verify, resend if signed in, refresh claims | 204 success;400 expired;429 resend; not verified before actual success | IDN-05,06 | VerifyEmail; verify-email |
| SCR-04 | Forgot/reset password | Guest | email; token,newPassword on reset | Email valid; password8..128; token required | Send reset; change password | Generic 204 for known/unknown;400 invalid token;429 rate; on success login again | IDN-07,08 | ForgotPasswordPage; forgot/reset |
| SCR-05 | Profile & session | User | Read id,email,fullName,roles,status,emailVerified | No edit profile/social link in scope; clear credentials on logout | Refresh/reverify/logout | 401 session expired; current account locked/403; no sensitive fields | IDN-03,04,09 | ProfilePage; (tabs)/profile |
| SCR-06 | Public event list | Everyone | q,category,page,size; sort startsAt then ID | category enum; page>=0,size1..100 default20; trim query | Search, filter, paginate, open event | Loading/empty/error; filter reset page0; never show draft/canceled/ended public | EVT-04,08 | HomePage; (tabs)/index |
| SCR-07 | Event detail & booking | Everyone; reserve verified buyer | eventId, type, quantity, holderName,holderEmail,couponCode | Type exists; quantity1..10; physical count=qty×bundle, cap; email; coupon format | Quote, reserve, sign in/verify, join waitlist if eligible | Show schedule/count/price/net; quote not guarantee; 400 field/coupon,403 verify,409 closed/quota,429 cap; view log nonblocking | EVT-04,07,RPT-04,TYP-02,RES-01,04,CPN-03,WLT-01 | EventDetailPage; events/[id] |
| SCR-08 | Checkout / hold | Owner | reservationId, snapshot total, expiresAt, tickets; provider info | Never accept price from client; now>=expiry disable new pay; refresh status | Pay, cancel eligible, recover pending | Countdown informational; 404 not owner,409 state; PENDING not failure; canceled hold no payment button | RES-01,03,05,PAY-01..03,08 | CheckoutPage; checkout/[id] |
| SCR-09 | Payment result | Owner | txnRef/reservationId, untrusted return params | Do not trust browser status/amount; verification gates new charge only | Sync/refresh, view ticket, resolve existing obligation, retry status not charge | PENDING,FAILED,COMPLETED awaiting issue,ISSUED,REFUND_REQUIRED,REFUNDED; unresolved alert/ADMIN queue; after30s refresh; after5min support | PAY-03,05,06,10,TKT-08 | PaymentPage; payment-result |
| SCR-10 | My tickets | Owner | page,size,status filter optional; ticket summary | Owner only; QR not exposed except eligible detail | List, open detail, continue payment if eligible, waitlist link | Empty, pending, canceled, issued, void, transferred, refunded; no stale QR | TKT-03,PAY-03,WLT-02 | MyTicketsPage; (tabs)/tickets |
| SCR-11 | Ticket detail & transfer | Owner; admin detail per permission | ticketId, QR display, toEmail,holderName optional | Eligible ISSUED; max2, cutoff60min exclusive, no accepted entry/refund unresolved; email != owner | Show QR, resend, transfer confirm | 202 resend;429;409 transfer;404; show old transferred, no QR of recipient | TKT-03,04,05,06 | MyTickets detail; tickets/[id] |
| SCR-12 | My waitlist | Verified owner | entryId,quantity,offer expiresAt,reservationId | WAITING/OFFERED/CONVERTED/EXPIRED/CANCELLED; verification required to join; WAITING owner can cancel; CONVERTED cannot cancel | Join from detail, view, cancel WAITING, decline eligible offer, pay offer | No indefinite reservation; PENDING protected; conflict409; no owner data leak | WLT-01..03 | MyTickets waitlist; tickets waitlist |
| SCR-13 | Manage events | Organizer/Admin | q,page,size,status,category | Ownership enforced server, stable pagination | List, create, edit, publish, cancel | Empty/error/403; no access to other organizer; canceled visible manager only | EVT-01..08 | ManageEventsPage; (tabs)/manage |
| SCR-14 | Event form | Organizer/Admin | name,venue,description,startsAt,endsAt,status,category,bannerUrl,salesStartAt,salesEndAt,clearSalesSchedule, image | PD-11/14/18; starts future for create, end>start; paired sales; JPEG/PNG limits; no date edits after commitment | Save draft, publish explicitly, preview upload, clear schedule | 400 field/time/image,403/404,409 locked date; preserve form on failure; owner not editable | EVT-01,02,06..09 | ManageEvents form; event-form |
| SCR-15 | Event overview & ticket types | Organizer/Admin | eventId, name,priceCents,quota,validFrom,validUntil,maxEntries,bundleSize | price>=0; quota>=1; entries1..50; bundle1..20<=quota; window inside event | Create type, view quota, tickets list, stats | 400 invalid;409 closed;404 wrong scope; no QR on list; distinguish issued historical/current | TYP-01,TKT-07,RPT-01,03 | EventManagementPage; manage/[id] |
| SCR-16 | Coupons | Organizer/Admin | code,type,value,ticketTypeId,maxRedemptions,validFrom,validUntil,active | 3..40 uppercase regex; percent1..100/fixed>=1; optional max>=1; time valid; same event | Create/list/enable/disable | 400/409/404; old hold price unchanged | CPN-01,02 | EventManagement coupons; manage/[id] |
| SCR-17 | Guest invitations | Organizer/Admin | ticketTypeId,guests{name,email} 1..200 | All entries valid, all-or-none, quota physical; no QR in response | Add rows/import by existing UI if available, review, issue | Show count and confirmation;409 insufficient;400 invalid row; no partial invite | GST-01 | EventManagement guests; manage/[id] |
| SCR-18 | Device management | Organizer/Admin | label,eventId,deviceId,status,lastSeenAt,offline designation state,one-time apiKey | Organizer own event only; global admin; designate at most one ACTIVE offline device/event while online; key copy once | Register/copy key once, designate, end authority, list, revoke confirm | 403/404/409; no offline self-designation or unsafe handover; no key/hash in list; replacement online-only until prior cessation is established | CHK-01..03,06 | AdminDevices / ManagementTabs; admin/manage |
| SCR-19 | Staff check-in | Device key | device key, qrPayload, local queue, idempotencyKey,clientCheckinAt | Secure key storage; QR signature and scope; queue durable; local clock informational; camera permission fallback manual | Scan camera/manual/hardware web, retry sync, inspect outcomes | Big distinct ACCEPTED/DUPLICATE/REJECTED/PROVISIONAL; show queue pending; no optimistic official accepted; no data leak on conflict | CHK-04..09 | CheckinPage; checkin |
| SCR-20 | Live check-in dashboard | Organizer/Admin | eventId,bucketMinutes, stats/timeline | bucket1..1440 default15; scope; separate unique vs accepted entries | Refresh, auto5s while visible, filter bucket | Loading/empty/retry; stale timestamp indication; no false live count after failure | RPT-03 | EventManagement live; manage/[id] |
| SCR-21 | Sales report & export | Organizer/Admin | eventId, report totals, days7/30/90, timezone, export type | Timezone IANA default Asia/Ho_Chi_Minh; no QR/token; simulated/sandbox labels | View report, analytics, refresh, download/share CSV | Separate report/analytics errors, zero-fill days, export error without losing report | RPT-01,02,04,05 | SalesChart / EventManagement; sales-report |
| SCR-22 | Admin users | ADMIN | page,size,userId,roles[],status | Valid role enum, nonempty, last ADMIN guard; current authority | Search/list/detail, confirm role update/lock/unlock | 400/403/404/409; no credential; refresh status after action | IDN-10..12 | AdminUsersPage; admin |
| SCR-23 | Admin payment & refund | ADMIN | paymentRequestId or reservationId, reason, amount/status/provider, alert and evidence-backed disposition | UUID; reason1..500; eligibility PD-12; no amount override; current admin | Lookup, acknowledge alert, investigate, record disposition, confirm eligible full refund, re-query unresolved | Durable alert at5min; ADMIN queue after24h; targets ack≤24h/action≤48h; no blind retry; never label confirmed before provider | PAY-06,07,09,10,EVT-10 | AdminPaymentsPage; admin |
| SCR-24 | Event cancellation handling | Organizer/Admin/affected buyer | eventId,reason, affected status summaries | reason1..500; DRAFT/PUBLISHED before end; confirm irreversible | Cancel, view obligations, admin lookup/refund, buyer view canceled status | Event remains CANCELLED on SMTP failure; no auto bulk refund; existing rights blocked at gate; explicit status pending refund | EVT-03,10,NTF-02 | Management + buyer history; existing screens can extend |
| SCR-25 | Audit center | ADMIN | from,to,domain,action,outcome,actor,resource; detail; failures, reconciliation | range<=31d khi không có mỏ neo; limit<=200; justification10..1000 | Search, timeline, detail, export, review, replay | 400/403/409/422/503; ghi rõ dữ liệu chưa khẳng định đầy đủ | AUD-01..05 | AuditCenter; không có mobile |
| SCR-26 | Scan history | Organizer/Admin, Staff | eventId,outcome,deviceId,from,to,page,size | size<=100; thiết bị chỉ 50 lượt của mình | Lọc, phân trang | 401/404; rỗng | CHK-10 | Checkin history; không có mobile |
| SCR-27 | Notification status | Organizer/Admin | eventId,status,type,page,size | size1..100 | Lọc, phân trang | 400/404; người nhận đã che; SENT chưa phải đã vào hộp thư | NTF-03 | Event management; không có mobile |


## Channel-specific obligations
| Capability | Web | Mobile native | Verification |
|---|---|---|---|
| Session | Avoid exposure to script/log, clear on logout; no password persistence | SecureStore or equivalent for credentials | expired token/refresh/logout, lock |
| QR scan | Camera, keyboard/manual input; browser permission | Camera/manual, native permission and app resume | true browser + native device |
| Offline queue | durable IndexedDB or equivalent | durable SQLite or equivalent | restart/response loss/duplicate/sync after expiry |
| VNPay | redirect and server sync on result | external browser; resume or reopen order to sync | sandbox or fake, native return path |
| CSV | download with safe MIME/name | share UTF-8 CSV content/file | inspect actual exported file |
| Image | file input/preview | image picker, native permission, upload | JPEG/PNG, rejected limit, form preservation |

Physical table design is outside BA; see [business data dictionary](25-Data-Dictionary.md) and [error catalog](26-Validation-Errors.md). FSD links to all FR/AC. Browser fixture does not prove native integration.
