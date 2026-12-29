import { useSyncExternalStore } from 'react';

const subscribe = (cb) => { window.addEventListener('online', cb); window.addEventListener('offline', cb); return () => { window.removeEventListener('online', cb); window.removeEventListener('offline', cb); }; };
/** navigator.onLine as a subscribed value (true on the server). Treat as a hint: only a failed request proves a lost connection. */
export default function useOnlineStatus() { return useSyncExternalStore(subscribe, () => navigator.onLine, () => true); }
