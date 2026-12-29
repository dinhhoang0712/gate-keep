# 32 - Nginx and API Routing

> **Status: ROUND-2 REVISION PROPOSAL (baseline v1.1) for Technical Lead review. Not approved, not implemented.** Direction approved by the TL (ARCHITECTURE_DIRECTION_APPROVED); detailed design changes are proposals. Tags: VERIFIED = read in this repository/this phase; PROPOSED = design choice; UNVERIFIED = not checked at runtime; EXPERIMENT = must be proven in an isolated environment before implementation.

## 1. Current behaviour (VERIFIED: frontend/nginx.conf)
| Location | Upstream |
|---|---|
| `= /api/user`, `^~ /api/user/` | identity-service:8087 |
| `= /api`, `^~ /api/` | ticketing-platform:8080 (includes `/api/admin/payments`, `/api/checkin/**`, `/api/event/**`) |
| `= /.well-known/jwks.json` | ticketing-platform |
| everything else | static files / SPA fallback (`try_files ... /index.html`: unknown paths return 200 HTML) |
All proxied locations use `limit_req zone=api_per_ip burst=30 nodelay`; upstream host names are variables resolved by Docker DNS (`resolver 127.0.0.11`), so a stopped upstream yields 502 without breaking nginx start-up. Services also publish host ports (identity 8087 on all interfaces, ticketing 8091).

## 2. Proposed addition (applied at BATCH-12 after approval; NOT applied now)
```nginx
set $audit_backend audit-service:8092;            # port is a PROPOSAL; pick a free one at BATCH-12

location ^~ /api/admin/audit/ {
    limit_req zone=api_per_ip burst=30 nodelay;
    proxy_read_timeout 60s;                        # bounded synchronous export (D-A13)
    proxy_pass http://$audit_backend;
}

# Defence in depth: internal endpoints must never be reachable through the public proxy.
location ^~ /internal/ { return 404; }
```
No Spring Cloud Gateway application. No change to `/api/user/**` or to `/api/**` (including `/api/admin/payments`).

## 3. Route precedence
nginx chooses the **longest matching prefix**; a `^~` prefix match stops regex checks. `/api/admin/audit/` is longer than `/api/`, so `^~ /api/admin/audit/` wins for audit paths **regardless of declaration order**, while `/api/admin/payments/**` still matches only `^~ /api/`. The regex asset location (`~* \.(css|js|...)$`) is not consulted for `^~` matches, so `.../export.csv` under the audit namespace is not mistaken for a static asset. Precedence table to be proven by E-11:
| Path | Expected upstream |
|---|---|
| /api/admin/audit/events | audit-service |
| /api/admin/audit/events/{id} | audit-service |
| /api/admin/audit | ticketing-platform (no trailing slash: not matched by the audit prefix; the audit API defines no root resource) |
| /api/admin/payments/x | ticketing-platform (unchanged) |
| /api/user/x | identity-service (unchanged) |
| /api/event/x | ticketing-platform (unchanged) |
| /internal/audit-source/manifest | 404 from nginx |
| /events/123 (SPA route) | index.html |

## 4. Namespace and compatibility
Namespace `/api/admin/audit/**` (consistent with the existing `/api/admin/payments`; no version segment, matching existing paths; evolution by additive fields / new paths). Accepted Identity and Ticketing API paths are preserved; none of them starts with `/api/admin/audit`. (Verified by grep of `@RequestMapping` in both services.)

## 5. Internal endpoint isolation
- Source manifest/lookup endpoints live under `/internal/audit-source/**` in identity-service and ticketing-platform. nginx never proxies `/internal/` (explicit 404).
- Because identity (8087) and ticketing (8091) are published on host ports, `/internal/**` is still reachable by anyone who can reach those ports; therefore every internal endpoint **requires the dedicated service credential (D-A06)**, rejects user JWTs, and is read-only. Recommended hardening (needs approval, shared contract): bind those ports to 127.0.0.1 or publish only through nginx - out of scope here.
- audit-service exposes no internal HTTP endpoint in this design (reconciliation is outbound only); its port is not published to the host except possibly 127.0.0.1 for development.

## 6. Frontend and development
- Production/compose: same-origin calls to `/api/admin/audit/**` through nginx; no CORS needed.
- Dev server (Vite) calls services directly: add `VITE_AUDIT_SERVICE_URL` and, in audit-service, a CORS config exposing `X-Correlation-Id` like ticketing's `CorsConfig`. The existing `frontend/vite.config.*` proxy list (check-in routes only) is not required for audit.
- Auth: Bearer token as for the other services; audit-service validates it via the identity JWKS.

## 7. Risks
Wrong precedence would send audit traffic to ticketing (404/403 leak) - covered by E-11/TC-AUD-046; `limit_req` shares one zone per IP across all APIs (an export could consume burst) - tune at BATCH-14; 502 when audit-service is down is expected and independent of business flows.
