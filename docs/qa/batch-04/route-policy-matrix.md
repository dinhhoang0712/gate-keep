# BATCH-04 — Route-policy matrix (F04-25)

Scope: the **BATCH-04 endpoints only**. No global security refactor was made; the three independent route lists remain
(`SecurityConfig`, `CurrentAuthorityFilter`, `RateLimitFilter`). A central route-policy evaluation is owned by **BATCH-14**.

## 1. Where each BATCH-04 route is declared

| Route | SecurityConfig | CurrentAuthorityFilter (Identity re-check, 503 if down) | RateLimitFilter | Ownership rule |
|---|---|---|---|---|
| `POST /api/ticket-types/{id}/reservations` | `authenticated()` | listed | **rule `reserve`** (default 10 per window per IP) | the authenticated account is the owner; cap per normalised owner |
| `GET /api/reservations/{id}` | `authenticated()` | listed | none (read; intentionally unlimited) | owner only; everyone else (incl. ADMIN, ORGANIZER) gets 404 |
| `POST /api/reservations/{id}/cancel` | `authenticated()` | listed | none (idempotent, owner-bound; intentionally unlimited) | owner only; 404 for everyone else, no ADMIN bypass |
| `GET /api/ticket-types/{id}/quote` | public (permitAll by design) | not listed (anonymous allowed) | none | visibility rule: non-PUBLISHED / finished event looks like a missing type (404) |
| `POST /api/ticket-types/{id}/waitlist`, `DELETE /api/waitlist/{id}` | `authenticated()` | listed | rule `waitlist` | unchanged by BATCH-04; owned by BATCH-09 |

Structural check (fails the build when a route is missing from a list): `Batch04RoutePolicyIT#everyBatch04RouteIsDeclaredInSecurityConfigAndInTheCurrentAuthorityFilter`,
`#onlyReserveIsRateLimitedByDesignDetailAndCancelAreNot`, plus the existing `EventAuthorityRoutesTest`.

## 2. Executed route x caller matrix (`Batch04RoutePolicyIT#theRouteByCallerMatrixKeepsEveryContract`, real filter chain, real PostgreSQL)

| Caller | quote | reserve | detail (not own) | detail (own) | cancel (not own) | cancel (own) |
|---|---|---|---|---|---|---|
| anonymous | 200 | 401 | 401 | — | 401 | — |
| locked account | 200 | 403 | 403 | — | 403 | — |
| unverified e-mail | — | 403 | — | — | — | — |
| other buyer | — | — | 404 | — | 404 | — |
| ADMIN (no ownership) | — | 201 (as its own account) | 404 | — | 404 | — |
| ORGANIZER (no ownership) | — | — | 404 | — | 404 | — |
| owner | — | 201 | — | 200 | — | 204 |
| Identity down | 200 (public) | 503 | 503 | — | 503 | — |

Also executed: an unverified **owner** can still read and cancel their hold but never reserve anew; a garbage bearer token gets 401 on every authenticated route;
refused callers never release the hold (asserted: the hold is still RESERVED after every refused cancel).

## 3. Status contract preserved

| Status | Where proved |
|---|---|
| 401 | anonymous / garbage bearer cells above |
| 403 | locked and unverified cells above |
| 404 | not-owner cells (ADMIN included), quote of a hidden event (`Batch04ApiMatrixIT#QTE_16..`) |
| 409 | window closed, quota, cap-vs-quota ordering, cancel of a protected/fulfilled reservation (`CanonicalReservationApiIT`, `Batch04ApiMatrixIT`) |
| 429 | `Batch04RateLimitIT#R04_10_*` (11th request in the window, per-IP buckets, untrusted `X-Forwarded-For` ignored, recovery after the window, cap refusal distinguishable from rate limit) |
| 503 | Identity down cells above; lock timeout -> 503 + `Retry-After` (`Batch04ReservationConcurrencyIT#aBlockedAccountLockEndsInABoundedTemporaryFailure`) |

## 4. Limitation (why F04-25 is RESOLVED_WITH_LIMITATION and not RESOLVED_VERIFIED)
The three lists are still maintained by hand and `SecurityConfig` still ends in a permit-all default for unlisted routes. BATCH-04 added its routes to all three lists and proved the contract
with executable tests, but did not centralise policy evaluation (that would change shared security contracts). Owner: **BATCH-14** (central route-policy evaluation / security hardening).
