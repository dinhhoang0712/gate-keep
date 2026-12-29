import axiosClient, { TICKETING_SERVICE_URL } from '../../services/axiosClient';

// One viewId per (browser tab session, event): reloads and retries re-send the SAME id, so the server counts the view once (POST /views is idempotent per viewId).
function viewIdFor(eventId) {
  const key = `gate-keep-view:${eventId}`;
  try {
    let id = sessionStorage.getItem(key);
    if (!id) { id = crypto.randomUUID(); sessionStorage.setItem(key, id); }
    return id;
  } catch { return crypto.randomUUID(); }
}

export default function recordView(eventId) {
  return axiosClient.post(`/api/event/${encodeURIComponent(eventId)}/views`, { viewId: viewIdFor(eventId) }, { baseURL: TICKETING_SERVICE_URL, skipAuth: true });
}
