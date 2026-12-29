# Audit Service API

API chỉ dành cho ADMIN để tra cứu, xuất và đối soát nhật ký kiểm toán tập trung. Gọi qua NGINX tại `http://localhost:5173/api/admin/audit/**`; cổng 8092 của dịch vụ không publish ra ngoài.

## Quy ước chung

**Xác thực:** `Authorization: Bearer <JWT>`. Audit Service hỏi lại identity-service ở **mỗi** lần gọi, nên token cũ của người đã bị khóa hoặc bị gỡ quyền không dùng được.

| Status | `code` | Khi nào |
|---|---|---|
| 401 | — | thiếu hoặc sai JWT |
| 403 | `ADMIN_REQUIRED` | tài khoản hiện hành không phải ADMIN ACTIVE |
| 403 | `AUTHORITY_DENIED` | identity từ chối token |
| 503 | `AUTHORITY_UNAVAILABLE` | không hỏi được identity (từ chối chứ không cho qua) |
| 400 | `INVALID_FILTER`, `INVALID_ID`, `INVALID_LIMIT`, `INVALID_CURSOR` | tham số sai hoặc tham số lạ |
| 400 | `RANGE_REQUIRED` | thiếu khoảng thời gian (xem dưới) |
| 503 | `SELF_AUDIT_UNAVAILABLE` | không ghi được lượt truy cập nhạy cảm, nên không trả dữ liệu |

**Khoảng thời gian:** nếu truy vấn không có `resourceId`, `actorId` hoặc `correlationId` thì bắt buộc có cả `from` và `to` (ISO-8601), cách nhau tối đa 31 ngày.

**Phân trang:** `limit` 1..200 (mặc định 50) và `cursor` lấy từ `nextCursor` của trang trước. `nextCursor = null` là hết.

**Độ đầy đủ:** `asOf` cho biết dữ liệu mới đến đâu tại thời điểm truy vấn. `completeness` luôn là `NOT_ASSERTED`: chỉ lượt đối soát `COMPLETED` của từng nguồn mới nói được về độ đầy đủ.

## Tra cứu sự kiện

| Endpoint | Dùng để |
|---|---|
| `GET /api/admin/audit/events` | danh sách theo bộ lọc |
| `GET /api/admin/audit/resources/{type}/{id}/timeline` | lịch sử một tài nguyên |
| `GET /api/admin/audit/actors/{id}/timeline` | lịch sử một tác nhân |
| `GET /api/admin/audit/correlations/{correlationId}` | mọi sự kiện của một yêu cầu (có ghi lượt đọc) |
| `GET /api/admin/audit/events/{eventId}` | chi tiết, gồm `before`/`after` đã che (có ghi lượt đọc) |

**Bộ lọc:** `from`, `to`, `domain` (`IDENTITY`, `CATALOG`, `PAYMENT`, `CHECKIN`, `OFFLINE`, `AUDIT`, `REPORTING`), `action`, `outcome` (`SUCCESS`, `FAILURE`, `DENIED`, `OBSERVED`), `actorId`, `resourceType`, `resourceId` (phải đi kèm `resourceType`), `scopeEventId`, `correlationId`, `sourceService` (`identity-service`, `ticketing-platform`, `audit-service`).

```http
GET /api/admin/audit/events?from=2026-12-01T00:00:00Z&to=2026-12-18T00:00:00Z&domain=PAYMENT&limit=2
```

```json
{ "items": [ { "eventId": "uuid", "occurredAt": "…", "sourceService": "ticketing-platform", "domain": "PAYMENT",
      "action": "…", "outcome": "SUCCESS", "reasonCode": null,
      "actor": { "type": "…", "id": "…", "roles": ["ADMIN"] },
      "resource": { "type": "…", "id": "…" },
      "scopeEventId": null, "correlationId": "…", "requestId": "…", "fingerprint": "…", "origin": "…" } ],
  "nextCursor": "…",
  "asOf": { "queriedAt": "…", "completeness": "NOT_ASSERTED", "sources": [ { "sourceService": "identity-service", "newestEvent": { "occurredAt": "…", "ingestedAt": "…" } } ] } }
```

Chi tiết một sự kiện có thêm `sourceSeq`, `schemaVersion`, `ingestedAt`, `before`, `after`, `metadata`. Không tìm thấy → `404 EVENT_NOT_FOUND`.

## Xuất dữ liệu

`GET /api/admin/audit/export?format=csv|ndjson` cùng bộ lọc ở trên (không nhận `limit`, `cursor`).

- Trả trọn kết quả, tối đa 10.000 dòng (`AUDIT_EXPORT_MAX_ROWS`). Vượt trần → `422 EXPORT_TOO_LARGE`; không bao giờ cắt bớt.
- Mỗi ADMIN một lượt xuất tại một thời điểm → `409 EXPORT_ALREADY_RUNNING`.
- `format` khác → `400 INVALID_FORMAT`.
- Header: `X-Audit-Export-Id`, `X-Audit-Export-Count`, `X-Audit-Export-Sha256`, `Cache-Control: no-store`.
- Tệp chỉ có trường định danh và tóm tắt, không có `before`/`after`/`metadata`. Ô CSV được vô hiệu hóa công thức.

## Lỗi thu nhận và đối soát

| Endpoint | Tham số | Trả về |
|---|---|---|
| `GET …/ingestion-failures` | `kind`, `resolved`, `limit`, `cursor` | `failureId, kind, eventId, sourceService, reasonCode, incomingFingerprint, storedFingerprint, occurrences, firstSeenAt, lastSeenAt, resolvedAt, resolvedBy` |
| `GET …/reconciliation/status` | — | `asOf`, `openIngestionFailures` |
| `GET …/reconciliation/runs` | `sourceService`, `status` (`RUNNING`, `COMPLETED`, `SOURCE_UNAVAILABLE`, `FAILED`), `limit`, `cursor` | `runId, sourceService, status, startedAt, finishedAt, sourceCount, matchedCount, discrepancyCount` |
| `GET …/reconciliation/items` | `sourceService`, `kind`, `open`, `runId`, `limit`, `cursor` | `itemId, runId, sourceService, eventId, kind, detail, openedAt, closedAt, reviewState` |

`kind` của lỗi thu nhận: `INVALID_SCHEMA`, `FORBIDDEN_FIELD`, `INTEGRITY_CONFLICT`, `SEQ_COLLISION`, `SOURCE_MISMATCH`, `UNEXPECTED_ERROR`, `DESERIALIZATION`.
`kind` của mục sai lệch: `NOT_YET_PUBLISHED`, `PUBLISHED_NOT_INGESTED`, `IN_DLT`, `MISSING_IN_CENTRAL`, `CONFLICT`, `SOURCE_UNAVAILABLE`, `ORPHAN_IN_CENTRAL`.

### Ghi nhận xem xét sai lệch

`POST …/reconciliation/items/{itemId}/reviews` → `201`

```json
{ "status": "INVESTIGATING", "justification": "Lý do, từ 10 đến 1000 ký tự" }
```

`status` là `INVESTIGATING` hoặc `ACKNOWLEDGED`. Việc này chỉ thêm một bản ghi, không sửa hay đóng mục (`itemChanged: false`). Lỗi: `400 INVALID_REQUEST` / `INVALID_JUSTIFICATION`, `404 ITEM_NOT_FOUND`, `409 ITEM_ALREADY_CLOSED`, `503 REVIEW_UNAVAILABLE`. `GET` cùng đường dẫn trả tối đa 200 lần xem xét, mới nhất trước.

## Phát lại bản ghi bị thiếu

`POST /api/admin/audit/replay`

```json
{ "eventIds": ["uuid"] }
```

Sao chép bản ghi từ nguồn vào kho trung tâm qua luồng thu nhận chuẩn. **Không** thực hiện lại nghiệp vụ. Chỉ áp dụng cho mục `MISSING_IN_CENTRAL`.

Trả `{ replayId, requested, results: { "<eventId>": "<kết quả>" } }`, kết quả gồm: `INSERTED`, `DUPLICATE`, `QUARANTINED`, `NOT_ELIGIBLE`, `UNRECOVERABLE`, `ID_MISMATCH`, `UNPARSEABLE`, `SOURCE_UNAVAILABLE`, `SKIPPED_SOURCE_UNAVAILABLE`, `SKIPPED_LEASE_LOST`.

Lỗi: `400 INVALID_REQUEST` (danh sách rỗng), `422 REPLAY_TOO_LARGE` (hơn 1000 ID), `409 REPLAY_ALREADY_RUNNING`, `503 REPLAY_UNAVAILABLE` (chưa bật đối soát).

## Route nội bộ: nguồn đối soát

identity-service và ticketing-platform cùng cung cấp, **không** đi qua proxy công khai (NGINX trả `404` cho `/internal/`). Xác thực bằng header `X-Audit-Reconciliation-Credential` (bí mật riêng, tối thiểu 32 ký tự); sai → `401`.

| Endpoint | Trả về |
|---|---|
| `GET /internal/audit-source/manifest?afterEventId=&limit=1000` | `{ sourceService, events: [{ eventId, fingerprint, deliveryStatus, publishedAt, createdAt }], nextAfterEventId, generatedAt }` |
| `GET /internal/audit-source/events/{eventId}` | nguyên bản bản ghi đã phát; không có → `404` |

Danh mục mã hành động: [event-catalog.json](../design/batch-13/phase-07-audit/event-catalog.json).
