import { useCallback, useSyncExternalStore } from 'react';

/** Subscribes to a CSS media query. SSR-safe (false on the server). Example: useMediaQuery('(min-width: 48rem)'). */
export default function useMediaQuery(query) {
  const subscribe = useCallback((cb) => {
    const mq = window.matchMedia(query);
    mq.addEventListener('change', cb);
    return () => mq.removeEventListener('change', cb);
  }, [query]);
  return useSyncExternalStore(subscribe, () => window.matchMedia(query).matches, () => false);
}
