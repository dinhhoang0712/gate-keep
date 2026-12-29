import { useSyncExternalStore } from 'react';

const QUERY = '(prefers-reduced-motion: reduce)';

function subscribe(cb) {
  const mq = typeof window !== 'undefined' && window.matchMedia ? window.matchMedia(QUERY) : null;
  mq?.addEventListener?.('change', cb);
  // In-app override (motion-spec 15): <html data-reduce-motion="true">.
  const mo = typeof MutationObserver !== 'undefined' ? new MutationObserver(cb) : null;
  mo?.observe(document.documentElement, { attributes: true, attributeFilter: ['data-reduce-motion'] });
  return () => { mq?.removeEventListener?.('change', cb); mo?.disconnect(); };
}
const snapshot = () => (typeof window !== 'undefined' && window.matchMedia?.(QUERY).matches === true) || document.documentElement.dataset.reduceMotion === 'true';

/** Single source of truth for JS-driven motion. True when the OS asks for less motion or the in-app override is on. */
export default function usePrefersReducedMotion() {
  return useSyncExternalStore(subscribe, snapshot, () => false);
}
