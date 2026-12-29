import { useCallback, useEffect, useRef, useState } from 'react';
import { useSearchParams } from 'react-router-dom';
import { errorInfo, isAborted } from './api';

/**
 * Loads data with abort + reload. `fn(signal)` returns a promise. While a new request is in flight the previous
 * data stays available (`loading` true) so tables do not flash empty. Errors keep status/code for ErrorState.
 */
export function useRemote(fn, deps) {
  const [tick, setTick] = useState(0);
  const [result, setResult] = useState({ key: null, data: null, error: null });
  const fnRef = useRef(fn);
  useEffect(() => { fnRef.current = fn; });
  const key = `${tick}|${JSON.stringify(deps)}`;
  useEffect(() => {
    const controller = new AbortController();
    fnRef.current(controller.signal)
      .then((data) => { if (!controller.signal.aborted) setResult({ key, data, error: null }); })
      .catch((e) => { if (!controller.signal.aborted && !isAborted(e)) setResult({ key, data: null, error: errorInfo(e) }); });
    return () => controller.abort();
  }, [key]);
  const reload = useCallback(() => setTick((t) => t + 1), []);
  const loading = result.key !== key;
  return { data: result.data, error: loading ? null : result.error, loading, reload };
}

/** Filters live in the URL so a filtered view can be shared/bookmarked. `defaults` define the empty state. */
export function useUrlFilters(defaults) {
  const [params, setParams] = useSearchParams();
  const values = {};
  Object.keys(defaults).forEach((k) => { values[k] = params.get(k) ?? defaults[k]; });
  const page = Math.max(1, Number.parseInt(params.get('page') || '1', 10) || 1);
  const set = useCallback((patch) => {
    setParams((prev) => {
      const next = new URLSearchParams(prev);
      Object.entries(patch).forEach(([k, v]) => { if (v === '' || v === null || v === undefined || v === false) next.delete(k); else next.set(k, String(v)); });
      if (!('page' in patch)) next.delete('page');
      return next;
    }, { replace: true });
  }, [setParams]);
  const keySig = Object.keys(defaults).join('\0');
  const reset = useCallback(() => {
    setParams((prev) => {
      const next = new URLSearchParams(prev);
      keySig.split('\0').forEach((k) => { if (k) next.delete(k); });
      next.delete('page');
      return next;
    }, { replace: true });
  }, [setParams, keySig]);
  const active = Object.keys(defaults).filter((k) => values[k] !== defaults[k]).length;
  return { values, page, set, reset, active };
}
