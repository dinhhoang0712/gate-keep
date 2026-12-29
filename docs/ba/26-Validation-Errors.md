# BA-26 — Validation rules and error catalog

**BA Baseline v2.2.0 — DECIDED_FOR_COURSE_SCOPE** · 18/12/2026. Quyết định BA được ủy quyền, không phải xác nhận của khách hàng/giảng viên. Trạng thái triển khai theo dõi ở sổ BA-29.

## Common request rules
| Field / category | Target validation | Failure |
|---|---|---|
| UUID identifiers | canonical UUID; missing required field invalid | 400 |
| email | trim/lowercase for identity, valid syntax, <=254 | 400 |
| password/newPassword | 8..128 Unicode code points; no trim, case conversion, normalization or echo | 400 |
| name/label | trim first; fullName 1..120 Unicode code points; other existing field rules retained | 400 |
| venue/description/reason | venue<=200, description<=4000, reason required 1..500 for cancel/void/refund | 400 |
| quantity | integer 1..10 units; cap physical <=10 | 400 for invalid quantity; 429 active cap |
| quota/price | quota>=1, priceCents integer>=0; entries1..50, bundle1..20<=quota | 400 |
| time | ISO-8601 with offset; server UTC; validFrom<validUntil within event | 400; 409 for state/closed window |
| coupon | normalized uppercase, 3..40 A-Z0-9_-; percent1..100/fixed>=1; max>=1 if present | 400 invalid; 409 duplicate code |
| guests | array 1..200, every item valid | 400 for >200/invalid input; 409 for canceled/ineligible event, insufficient quota or eligible waitlist priority conflict |
| schedule | two timestamps or explicit clear; valid resulting interval | 400; 409 immutable commitment |
| list | page>=0,size1..100; default20; category enum | 400 |
| image | actual JPEG/PNG <=5MiB, <=20M pixels; HTTPS URL | 400/413; 403 wrong role |
| batch check-in | 1..500, required qrPayload/key/time; max chunk by client | 400 malformed batch |
| analytics | days 7/30/90; valid IANA timezone, default Asia/Ho_Chi_Minh | 400 |
| timeline | bucketMinutes 1..1440, default15 | 400 |

## API error semantics
Existing Identity body `{message,details}` and Ticketing body `{timestamp,status,error,message}` may remain compatible; clients normalize both. Do not expose internal exception/secret. Correlation ID from Ticketing response when available; use it for support. Numeric status and outcome are contractual; optional stable error code below is target semantic classification (not assertion current code returns these strings).
| HTTP | Semantic class | UI behavior | Mutation guarantee |
|---|---|---|---|
| 400 | VALIDATION / COUPON_INVALID / TOKEN_INVALID | Field error; fix input; verification link resend if appropriate; malformed logout/reset token is invalid | no partial writes |
| 401 | AUTH_REQUIRED | safe login/refresh; no infinite retry | no unauthorized data/write |
| 403 | FORBIDDEN / EMAIL_UNVERIFIED / ACCOUNT_INACTIVE | verify email, re-auth, or access denied; not show admin action | no protected mutation |
| 404 | NOT_FOUND_OR_OUT_OF_SCOPE | generic unavailable; no existence leak | no protected data/write |
| 409 | QUOTA_CONFLICT / STATE_CONFLICT / WAITLIST_PRIORITY / IDEMPOTENCY_CONFLICT | refresh state, suggest waitlist if applicable; pending not failed; in reservation precedence follows quota/event/waitlist checks | no partial mutation |
| 413 | IMAGE_TOO_LARGE | choose smaller image | no attach |
| 423 | ACCOUNT_LOCKED (identity login) | reset password or admin help | no token issued |
| 429 | RATE_LIMIT / RESERVATION_CAP | explain cap, retry after when available | no new business action |
| 5xx/network | UNAVAILABLE / PERSISTENCE_FAILURE | retry safe reads, preserve idempotency key/queue, query payment state; no false success | atomic business persistence or explicit recoverable state |

## Check-in business outcome catalog (HTTP 200)
| Outcome | Meaning | Operator action |
|---|---|---|
| ACCEPTED | server grants a valid entryNo | allow this server-confirmed entry |
| DUPLICATE | all entries consumed | deny and check history |
| INVALID_SIGNATURE | unreadable or altered QR/unknown signing key | deny; refresh keys only from trusted endpoint |
| WRONG_EVENT | device scoped to different event | direct correct gate |
| EVENT_CANCELLED | event canceled (TO-BE extension) | deny, follow organizer cancellation process |
| EVENT_NOT_ACTIVE | event draft/closed (TO-BE extension) | deny; verify event state |
| EXPIRED_WINDOW | server time outside half-open signed window | deny; show sync-late conflict if applicable |
| TICKET_VOIDED | revoked/refunded/transferred/refund unresolved | deny; do not reveal sensitive reason |
| DEVICE_NOT_FOUND | invalid/missing device key | reconfigure through organizer; no replay data |
| DEVICE_REVOKED | revoked device | stop scanning, obtain new authorized device |

`PROVISIONAL` is local-only, not a server ACCEPTED. Protocol conflict 409 (single) or explicit per-item conflict result in batch (order preserved); malformed batch 400. Infrastructure interruption may return non-2xx; keep unacknowledged queue items. Never silently convert unknown outcome into success. New outcomes need coordinated API and both client mapping; unknown values treated as not accepted.

## Payment result codes
VNPay IPN: 00 handled, 01 order unknown, 02 already handled, 04 amount mismatch, 97 bad signature. Validate provider contract; persistence/outbox error non-2xx and no successful acknowledgement. Browser return URL is not proof. Sync unknown leaves pending; refund unknown not REFUNDED. UI should display reason and support reference, never ask to pay again for confirmed capture.


For password validation, Java/code-unit or UTF-8 byte length is not the policy oracle: count Unicode code points on the exact unmodified input. Full name is trimmed before code-point count. Validation occurs before account, token, counter, session or outbox mutation as applicable.
