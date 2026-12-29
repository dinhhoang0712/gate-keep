// Audit Center API (ADMIN only). 13 endpoints of audit-service via /api/admin/audit/*.
// Every call returns the response body (axios interceptors unwrap `data`). Query params are validated by the server (unknown params => 400 INVALID_FILTER).
import axiosClient, { TICKETING_SERVICE_URL } from './axiosClient';

const BASE = '/api/admin/audit';
const T = 25000;
const id = encodeURIComponent;
const clean = (p = {}) => Object.fromEntries(Object.entries(p).filter(([, v]) => v !== '' && v !== null && v !== undefined && v !== false));
const get = (path, params, signal) => axiosClient.get(`${BASE}${path}`, { params: clean(params), signal, timeout: T });

export function buildAuditExportUrl(baseUrl, params = {}, origin = typeof window !== 'undefined' ? window.location.origin : 'http://localhost') {
  const apiBase = String(baseUrl || '').replace(/\/+$/, '');
  const url = new URL(`${apiBase}${BASE}/export`, origin);
  Object.entries(clean(params)).forEach(([k, v]) => url.searchParams.set(k, v));
  return url;
}

export const PAGE_LIMIT = 100;

export const auditService = {
  // --- events (list rows have NO payload; before/after/metadata only in detail)
  events: (params, signal) => get('/events', { limit: PAGE_LIMIT, ...params }, signal), // GET /events
  // Detail and correlation are SENSITIVE READS: the server records an AUDIT_SENSITIVE_READ before answering (503 SELF_AUDIT_UNAVAILABLE if it cannot).
  // Call them only from a user action, never to prefetch.
  eventDetail: (eventId, signal) => get(`/events/${id(eventId)}`, {}, signal), // GET /events/{eventId}
  correlation: (correlationId, params, signal) => get(`/correlations/${id(correlationId)}`, { limit: 200, ...params }, signal), // GET /correlations/{id}
  resourceTimeline: (type, resourceId, params, signal) => get(`/resources/${id(type)}/${id(resourceId)}/timeline`, { limit: 200, ...params }, signal), // GET /resources/{type}/{id}/timeline
  actorTimeline: (actorId, params, signal) => get(`/actors/${id(actorId)}/timeline`, { limit: 200, ...params }, signal), // GET /actors/{id}/timeline

  // --- ingestion + reconciliation (read)
  // ingestion-failures accepts ONLY kind, resolved, limit, cursor (anything else => 400 INVALID_FILTER).
  ingestionFailures: (params, signal) => get('/ingestion-failures', { limit: 50, ...params }, signal),
  reconStatus: (signal) => get('/reconciliation/status', {}, signal),
  // runs accepts only sourceService, status, limit, cursor.
  reconRuns: (params, signal) => get('/reconciliation/runs', { limit: 30, ...params }, signal),
  // items accepts only sourceService, kind, open, runId, limit, cursor (no `status`).
  reconItems: (params, signal) => get('/reconciliation/items', { limit: 50, ...params }, signal),
  itemReviews: (itemId, signal) => get(`/reconciliation/items/${id(itemId)}/reviews`, {}, signal), // GET /reconciliation/items/{itemId}/reviews

  // --- writes (each leaves a trail; none edits or deletes an audit event)
  reviewItem: (itemId, body) => axiosClient.post(`${BASE}/reconciliation/items/${id(itemId)}/reviews`, body, { timeout: T }), // { status: INVESTIGATING|ACKNOWLEDGED, justification: 10..1000 }
  replay: (eventIds) => axiosClient.post(`${BASE}/replay`, { eventIds }, { timeout: 120000 }), // { replayId, requested, results{id: code} }

  /**
   * GET /export: synchronous, bounded (<= 10.000 rows, 422 EXPORT_TOO_LARGE otherwise). The result needs response headers (X-Audit-Export-*), which the axios
   * interceptor drops, so this one uses fetch with the same bearer token. Returns { blob, fileName, count, sha256, exportId }; throws { status, data } on failure.
   */
  async exportFile(params, retried = false) {
    const url = buildAuditExportUrl(TICKETING_SERVICE_URL, params, window.location.origin);
    const res = await fetch(url, { headers: { Authorization: `Bearer ${localStorage.getItem('access_token') || ''}` }, cache: 'no-store' });
    if (res.status === 401 && !retried) {
      await get('/reconciliation/status').catch(() => {}); // a cheap authenticated call lets the shared client refresh the token
      return this.exportFile(params, true);
    }
    if (!res.ok) {
      let data = {};
      try { data = await res.json(); } catch { /* not JSON */ }
      throw Object.assign(new Error(`HTTP ${res.status}`), { status: res.status, data });
    }
    const disposition = res.headers.get('Content-Disposition') || '';
    return {
      blob: await res.blob(),
      fileName: /filename="?([^";]+)"?/.exec(disposition)?.[1] || `audit-export.${params.format || 'csv'}`,
      count: res.headers.get('X-Audit-Export-Count') == null ? null : Number(res.headers.get('X-Audit-Export-Count')),
      sha256: res.headers.get('X-Audit-Export-Sha256') || '',
      exportId: res.headers.get('X-Audit-Export-Id') || '',
    };
  },
};

export default auditService;
