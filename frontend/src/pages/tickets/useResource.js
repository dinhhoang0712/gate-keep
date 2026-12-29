import { useCallback, useEffect, useRef, useState } from 'react';

// In-memory (per tab, never persisted) cache: lets a page keep showing what it already loaded when the network drops.
// Signed QR payloads are deliberately NOT written to localStorage/IndexedDB here (Q-W6).
const cache = new Map();
export function clearTicketCache() { cache.clear(); }

/** Loads `fetcher(signal)`; keeps the previous data on a failed reload (error + data => stale/offline display). */
export default function useResource(key, fetcher) {
  const [state, setState] = useState(() => {
    const hit = cache.get(key);
    return { data: hit?.data ?? null, updatedAt: hit?.at ?? null, error: null, loading: !hit };
  });
  const fetchRef = useRef(fetcher);
  useEffect(() => { fetchRef.current = fetcher; });
  const run = useCallback((signal, quiet) => {
    if (!quiet) setState((s) => ({ ...s, loading: s.data == null, error: null }));
    return Promise.resolve(fetchRef.current(signal)).then((data) => {
      if (signal?.aborted) return;
      const at = Date.now();
      cache.set(key, { data, at });
      setState({ data, updatedAt: at, error: null, loading: false });
    }).catch((error) => {
      if (signal?.aborted || error?.code === 'ERR_CANCELED' || error?.name === 'CanceledError') return;
      const status = error?.response?.status;
      if (status === 401 || status === 403) {
        cache.delete(key);
        setState({ data: null, updatedAt: null, error, loading: false });
        return;
      }
      setState((s) => ({ ...s, error, loading: false }));
    });
  }, [key]);
  useEffect(() => {
    const ctl = new AbortController();
    // eslint-disable-next-line react-hooks/set-state-in-effect
    void run(ctl.signal);
    return () => ctl.abort();
  }, [run]);
  const reload = useCallback(() => run(undefined, false), [run]);
  const mutate = useCallback((fn) => setState((s) => { const data = fn(s.data); cache.set(key, { data, at: s.updatedAt ?? Date.now() }); return { ...s, data }; }), [key]);
  return { ...state, reload, mutate, stale: Boolean(state.error && state.data != null) };
}
