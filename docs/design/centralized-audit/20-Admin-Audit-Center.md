# 20 - Admin Audit Center (BATCH-13 preview)

> **Status: PROPOSAL for Technical Lead review. Nothing here is approved or implemented.** Evidence tags: VERIFIED = read in this repository during this phase; PROPOSED = design choice; UNVERIFIED = not checked.

Consumes **only** the doc 17 API under `/api/admin/audit/**` (never source services, never the audit DB). ADMIN-only; follows existing frontend conventions (React pages under `frontend/src/pages`, services under `frontend/src/services`, `axiosClient` with a new `AUDIT_SERVICE_URL`).

| Screen | Content | API |
|---|---|---|
| Search | filters, keyset "Load more", as-of banner showing lag | `GET /events` |
| Detail | envelope, before/after diff, fingerprint, origin | `GET /events/{id}` |
| Resource / actor timeline | chronological list | timeline endpoints |
| Correlation trace | cross-service chain with causation links | `GET /correlations/{id}` |
| Operations | ingestion failures, reconciliation runs/items, replay (confirm dialog) | failures/reconciliation/replay |
| Export | capped export with count + checksum shown | `GET /export` |
UX rules: show `OBSERVED` outcomes with a distinct "device observation (not authoritative)" label; show `UNAUTHENTICATED` actors as such; never render raw JSON values as HTML (escape); display times in the viewer's zone with UTC tooltip. Frontend validation when built: `npm ci`, `npm run lint`, `npm run test:unit`, `npm run build`.
