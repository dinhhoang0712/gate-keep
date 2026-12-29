import { useEffect, useState } from 'react';
import { eventService } from '../../services/eventService';

/** GET /api/event with q/category/page(0-based)/size. Returns { events, total, pages, loading, error, retry }. */
export default function useEventList({ q, category, page, size }) {
  const [state, setState] = useState({ key: '', events: [], total: 0, pages: 0, error: null });
  const [attempt, setAttempt] = useState(0);
  const key = JSON.stringify([q, category, page, size, attempt]);
  useEffect(() => {
    let cancelled = false;
    eventService.getEvents(q, page, size, category || undefined).then((data) => {
      if (!cancelled) setState({ key, events: data?.content || [], total: data?.totalElements ?? 0, pages: data?.totalPages ?? 0, error: null });
    }).catch((err) => { if (!cancelled) setState({ key, events: [], total: 0, pages: 0, error: err }); });
    return () => { cancelled = true; };
  }, [key, q, category, page, size]);
  const loading = state.key !== key;
  return { ...state, loading: loading, error: loading ? null : state.error, events: state.events, retry: () => setAttempt((n) => n + 1) };
}
