import { useCallback, useSyncExternalStore } from 'react';
import { HAPTIC_PATTERNS } from '../components/ui/extraLogic';

const KEY = 'gate-keep.haptics';
const listeners = new Set();
const read = () => { try { return localStorage.getItem(KEY) === '1'; } catch { return false; } };
const subscribe = (cb) => { listeners.add(cb); return () => listeners.delete(cb); };

/** Opt-in vibration for gate results. Default OFF, persisted. pulse() never throws and is a no-op when unsupported (iOS Safari). */
export default function useHaptics() {
  const enabled = useSyncExternalStore(subscribe, read, () => false);
  const supported = typeof navigator !== 'undefined' && 'vibrate' in navigator;
  const setEnabled = useCallback((on) => { try { localStorage.setItem(KEY, on ? '1' : '0'); } catch { /* private mode */ } listeners.forEach((l) => l()); }, []);
  const pulse = useCallback((pattern) => {
    if (!read() || !('vibrate' in navigator)) return;
    try { navigator.vibrate(Array.isArray(pattern) ? pattern : HAPTIC_PATTERNS[pattern] ?? []); } catch { /* ignore */ }
  }, []);
  return { supported, enabled, setEnabled, pulse };
}
