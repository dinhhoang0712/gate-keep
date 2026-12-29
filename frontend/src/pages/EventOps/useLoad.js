import { useCallback, useEffect, useRef, useState } from 'react';
import { classify } from './opsApi';

/**
 * Loads `loader(signal)` on mount and whenever `deps` change. Returns { data, error, loading, reload, updatedAt, failures }.
 * `poll` (ms, 0 = off) refreshes silently: stale data stays visible. Data of other deps is never shown.
 */
export default function useLoad(loader, deps, { poll = 0 } = {}) {
  const depsKey = JSON.stringify(deps);
  const [state, setState] = useState({ key: depsKey, data: null, error: null, updatedAt: null, failures: 0 });
  const [tick, setTick] = useState(0);
  const loaderRef = useRef(loader);
  useEffect(() => { loaderRef.current = loader; });
  useEffect(() => {
    const controller = new AbortController();
    loaderRef.current(controller.signal).then((data) => {
      if (!controller.signal.aborted) setState({ key: depsKey, data, error: null, updatedAt: new Date(), failures: 0 });
    }).catch((err) => {
      if (controller.signal.aborted || err?.code === 'ERR_CANCELED') return;
      setState((s) => ({ key: depsKey, data: s.key === depsKey ? s.data : null, error: classify(err), updatedAt: s.key === depsKey ? s.updatedAt : null, failures: (s.key === depsKey ? s.failures : 0) + 1 }));
    });
    return () => controller.abort();
  }, [depsKey, tick]);
  useEffect(() => {
    if (!poll) return undefined;
    const id = setInterval(() => { if (document.visibilityState === 'visible') setTick((n) => n + 1); }, poll);
    return () => clearInterval(id);
  }, [poll]);
  const reload = useCallback(() => setTick((n) => n + 1), []);
  const fresh = state.key === depsKey;
  const data = fresh ? state.data : null;
  const error = fresh ? state.error : null;
  return { data, error, loading: !data && !error, updatedAt: fresh ? state.updatedAt : null, failures: fresh ? state.failures : 0, reload };
}
