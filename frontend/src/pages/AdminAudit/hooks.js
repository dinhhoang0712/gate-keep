import { createContext, useCallback, useContext, useEffect, useMemo, useRef, useState } from 'react';
import { useSearchParams } from 'react-router-dom';
import { auditService } from '../../services/auditService';
import { auditError, filtersFromParams, FILTER_KEYS, mergeStreams, streamsFor } from './model';

const isAborted = (e) => e?.code === 'ERR_CANCELED' || e?.name === 'CanceledError' || e?.name === 'AbortError';

/** Freshness stamp ("Dữ liệu tới HH:MM") shared with the page header. */
export const AuditContext = createContext({ asOf: null, reportAsOf: () => {} });
export const useAudit = () => useContext(AuditContext);

/** One request with abort + reload. `fn(signal)` returns a promise; `enabled=false` keeps it idle (used for sensitive reads that must follow a user action). */
export function useRemote(fn, deps, { enabled = true } = {}) {
  const [tick, setTick] = useState(0);
  const [state, setState] = useState({ key: null, data: null, error: null });
  const fnRef = useRef(fn);
  useEffect(() => { fnRef.current = fn; });
  const key = `${tick}|${JSON.stringify(deps)}`;
  useEffect(() => {
    if (!enabled) return undefined;
    const controller = new AbortController();
    fnRef.current(controller.signal)
      .then((data) => { if (!controller.signal.aborted) setState({ key, data, error: null }); })
      .catch((e) => { if (!controller.signal.aborted && !isAborted(e)) setState({ key, data: null, error: auditError(e) }); });
    return () => controller.abort();
  }, [key, enabled]);
  const reload = useCallback(() => setTick((t) => t + 1), []);
  const loading = enabled && state.key !== key;
  return { data: enabled ? state.data : null, error: loading || !enabled ? null : state.error, loading, reload };
}

/** URL-backed filters: every filter is a query parameter, so a view can be shared and the back button works. */
export function useAuditFilters() {
  const [params, setParams] = useSearchParams();
  const q = useMemo(() => filtersFromParams(params), [params]);
  const set = useCallback((patch) => {
    setParams((prev) => {
      const next = new URLSearchParams(prev);
      Object.entries(patch).forEach(([k, v]) => { if (v === '' || v === null || v === undefined || v === false) next.delete(k); else next.set(k, String(v)); });
      return next;
    }, { replace: true });
  }, [setParams]);
  const reset = useCallback((keep = []) => {
    setParams((prev) => {
      const next = new URLSearchParams();
      keep.forEach((k) => { if (prev.get(k)) next.set(k, prev.get(k)); });
      return next;
    }, { replace: true });
  }, [setParams]);
  return { q, set, reset, params };
}
export { FILTER_KEYS };

/**
 * Newest-first feed over one or several API streams (the API takes one outcome/action per call, so chips such as "Cần xem xét" merge two calls).
 * `loadMore` follows each stream's `nextCursor` (keyset; the API returns no total).
 */
export function useEventFeed(query, { onAsOf } = {}) {
  const key = JSON.stringify(query);
  const [state, setState] = useState({ key: null, streams: [], loading: true, more: false, error: null });
  const [tick, setTick] = useState(0);
  const onAsOfRef = useRef(onAsOf);
  useEffect(() => { onAsOfRef.current = onAsOf; });
  const reload = useCallback(() => setTick((t) => t + 1), []);
  const abortRef = useRef(null);

  useEffect(() => {
    const controller = new AbortController();
    abortRef.current = controller;
    const { streams, error } = streamsFor(query);
    if (error || !streams.length) {
      setState({ key, streams: [], loading: false, more: false, error: error ? { kind: 'filter', message: error } : null });
      return () => controller.abort();
    }
    setState((s) => ({ ...s, key, loading: true, error: null, streams: s.key === key ? s.streams : [] }));
    Promise.all(streams.map((params) => auditService.events(params, controller.signal).then((body) => ({ params, items: body.items || [], cursor: body.nextCursor || null, asOf: body.asOf }))))
      .then((res) => {
        if (controller.signal.aborted) return;
        if (res[0]?.asOf) onAsOfRef.current?.(res[0].asOf);
        setState({ key, streams: res, loading: false, more: false, error: null });
      })
      .catch((e) => { if (!controller.signal.aborted && !isAborted(e)) setState({ key, streams: [], loading: false, more: false, error: auditError(e) }); });
    return () => controller.abort();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [key, tick]);

  const loadMore = useCallback(async () => {
    const controller = abortRef.current;
    setState((s) => ({ ...s, more: true }));
    try {
      const next = await Promise.all(state.streams.map(async (st) => {
        if (!st.cursor) return st;
        const body = await auditService.events({ ...st.params, cursor: st.cursor }, controller?.signal);
        return { ...st, items: [...st.items, ...(body.items || [])], cursor: body.nextCursor || null };
      }));
      setState((s) => ({ ...s, streams: next, more: false }));
    } catch (e) {
      if (isAborted(e)) return;
      if (e?.response?.data?.code === 'INVALID_CURSOR') { setTick((t) => t + 1); return; } // an expired cursor restarts from the top
      setState((s) => ({ ...s, more: false, loadMoreError: auditError(e) }));
    }
  }, [state.streams]);

  const merged = useMemo(() => (state.streams.length ? mergeStreams(state.streams) : { visible: [], held: 0, hasMore: false }), [state.streams]);
  const stale = state.key !== key;
  return { items: merged.visible, held: merged.held, hasMore: merged.hasMore, loading: state.loading || stale, loadingMore: state.more, error: stale ? null : state.error, loadMoreError: state.loadMoreError, loadMore, reload };
}

/** Keyboard navigation for the log: j/k move focus between rows, Enter opens the focused row (native link), `/` focuses search. Ignored while typing or in a modal dialog. */
export function useListKeys({ searchRef, enabled = true }) {
  useEffect(() => {
    if (!enabled) return undefined;
    const handler = (e) => {
      const el = e.target;
      const typing = el && (el.tagName === 'INPUT' || el.tagName === 'TEXTAREA' || el.tagName === 'SELECT' || el.isContentEditable);
      if (e.metaKey || e.ctrlKey || e.altKey || typing) return;
      if (document.querySelector('[role="dialog"][aria-modal="true"]')) return;
      if (e.key === '/') { e.preventDefault(); searchRef?.current?.focus(); return; }
      if (e.key !== 'j' && e.key !== 'k') return;
      const rows = [...document.querySelectorAll('[data-audit-row]')];
      if (!rows.length) return;
      const at = rows.indexOf(document.activeElement);
      const next = e.key === 'j' ? Math.min(rows.length - 1, at + 1) : Math.max(0, at < 0 ? 0 : at - 1);
      e.preventDefault();
      rows[next].focus();
      rows[next].scrollIntoView?.({ block: 'nearest' });
    };
    window.addEventListener('keydown', handler);
    return () => window.removeEventListener('keydown', handler);
  }, [searchRef, enabled]);
}
