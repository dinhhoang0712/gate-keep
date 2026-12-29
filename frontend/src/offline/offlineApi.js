// BATCH-08 device-facing HTTP client for the offline endpoints (docs/qa/batch-08/sync-contract-v2-frozen.json). The device key travels only as a header.
const base = (import.meta.env?.VITE_TICKETING_SERVICE_URL || 'http://localhost:8091').replace(/\/$/, '');

export function createOfflineApi(deviceKey, { fetchImpl = (...a) => fetch(...a), timeoutMs = 12000, baseUrl = base } = {}) {
  async function post(path, body) {
    const response = await fetchImpl(`${baseUrl}${path}`, {
      method: 'POST', headers: { 'X-Device-Key': deviceKey, ...(body ? { 'Content-Type': 'application/json' } : {}) },
      ...(body ? { body: JSON.stringify(body) } : {}), signal: AbortSignal.timeout(timeoutMs),
    });
    let json = null;
    try { json = await response.json(); } catch { /* error statuses may have no body */ }
    return { status: response.status, json };
  }
  return {
    authority: () => post('/api/checkin/offline/authority'),
    bundle: (designationId, authorityEpoch) => post('/api/checkin/offline/bundle', { designationId, authorityEpoch }),
    lease: (designationId, authorityEpoch) => post('/api/checkin/offline/lease', { designationId, authorityEpoch }),
    sync: (body) => post('/api/checkin/offline/sync', body),
  };
}
