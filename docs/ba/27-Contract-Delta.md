# BA-27 — Contract delta and compatibility review

**TO-BE decisions for course baseline v2.1; no implementation status assigned.**

GET /api/event?q=&category=&page=&size= và GET /api/manage/events?page=&size= là target paged contract khi page hoặc size được gửi: {content,page,size,totalElements,totalPages}; page mặc định 0, size mặc định 20/max100; filter trước page; stable sort. Để không phá client cũ, khi không truyền page/size vẫn chấp nhận dạng list legacy (public tối đa 100 theo API docs); cả Web/Mobile target gọi paged contract. POST /api/event/{eventId}/views nhận {viewId: UUID} cho target, response 200 empty; ghi dedup event+viewId; client cũ không có viewId chỉ có thể được giữ trong giai đoạn chuyển đổi có ghi nhận, không được đánh dấu đáp ứng dedup. Upload multipart field file trả url do server sinh (relative URL /api/event-images/{id} hợp lệ); URL nhập ngoài phải HTTPS. Phân trang và viewId là intentional contract deltas, cần update cả hai clients và contract tests.

## Directly inspected at snapshot
- [EventController.java](https://github.com/SE2026-30-2/reliable-event-ticketing/blob/cbb099ed650dd603fee5e03a798c63ebaff5377a/backend/ticketing-platform/src/main/java/com/ticketing/catalog/web/EventController.java): `GET /api/event` exposes q and returns `List<EventResponse>`; `GET /api/manage/events` returns list. Target pagination/category is not assumed to exist.
- [EventAnalyticsController.java](https://github.com/SE2026-30-2/reliable-event-ticketing/blob/cbb099ed650dd603fee5e03a798c63ebaff5377a/backend/ticketing-platform/src/main/java/com/ticketing/reporting/web/EventAnalyticsController.java): `POST /api/event/{eventId}/views` accepts only eventId in inspected method; target viewId is additional. `GET /api/manage/events/{eventId}/analytics` already declares days default 7 and timezone default Asia/Ho_Chi_Minh; semantic coverage still unknown.
- [EventImageController.java](https://github.com/SE2026-30-2/reliable-event-ticketing/blob/cbb099ed650dd603fee5e03a798c63ebaff5377a/backend/ticketing-platform/src/main/java/com/ticketing/catalog/web/EventImageController.java): multipart `file`, returns relative `/api/event-images/{id}`; target accepts that generated relative URL.

## Target deltas and design handoff
| Change | Target acceptance | Compatibility / audit |
|---|---|---|
| Public/manage paging | full filter before page; stable page envelope | additive page/size; retain no-param legacy list; both clients explicitly use new paging |
| View dedup | same event+viewId once, different viewId counts separately | add request field; update both clients atomically; no hidden dedup claim for legacy |
| Voluntary hold cancel | owner eligible only, state conflict, atomic vs pay | proposed route, e.g. DELETE /api/reservations/{reservationId}; Codex design contract before coding; not existing route claim |
| Event cancellation | reason, durable obligation, blocked new charge/entry | extend management views and outcome mapping; preserve historical tickets |
| Check-in replay | same device/payload returns old result, conflicts no leak | add 409 protocol semantics and ordered batch item error; update both clients for unknown outcome fail closed |
| Role/lock current authority | no stale privileged write/read; preserve last active admin | choose authority check mechanism at design stage; fail closed and test outage |
| Refund | reason, eligibility, unresolved access block, confirmed money only | provider sandbox; existing manual status endpoint cannot fabricate money |
| Delivery/recovery | no duplicate logical issue, visible pending, retry state | preserve existing internal event contracts where possible, migrate only if necessary |

Do not force a specific schema/architecture in BA. Codex audits actual delta, plans versioned changes and migration/backward compatibility before implementation.


## BA v2.1.1 controlled identity deltas
- Login can return 429 with `Retry-After` for the final ACTIVE ADMIN password throttle; previous client assumptions treating all fifth failures as 423 must be revised. Ordinary lock remains 423.
- Password and newPassword length means 8..128 Unicode code points, preserving the exact input. FullName is trimmed then counted at 1..120 code points. Email contract is unchanged.
- No route, request field name, response DTO or database schema is changed by this BA revision. Proposed internal authority route remains a design item.
