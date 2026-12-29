import { useCallback, useEffect, useState } from 'react';
import { apiError } from './workspaceApi';

/** loader(signal) -> { data, error, loading, reload }. Aborts on unmount/deps change; keeps stale data while reloading. */
export function useAsync(loader, deps) {
  const [tick, setTick] = useState(0);
  const key = `${JSON.stringify(deps)}#${tick}`;
  const [result, setResult] = useState({ key: null, data: null, error: null });
  useEffect(() => {
    const ctl = new AbortController();
    Promise.resolve(loader(ctl.signal))
      .then((data) => { if (!ctl.signal.aborted) setResult({ key, data, error: null }); })
      .catch((err) => { const e = apiError(err); if (!ctl.signal.aborted && !e.canceled) setResult((r) => ({ key, data: r.data, error: e })); });
    return () => ctl.abort();
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [key]);
  const reload = useCallback(() => setTick((n) => n + 1), []);
  const loading = result.key !== key;
  return { data: result.data, error: loading ? null : result.error, loading, reload };
}
