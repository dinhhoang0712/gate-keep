import { useCallback, useRef, useSyncExternalStore } from 'react';
import { AUDIO_PATTERNS } from '../components/ui/extraLogic';

const KEY = 'gate-keep.audiocue';
const listeners = new Set();
const read = () => { try { return localStorage.getItem(KEY) === '1'; } catch { return false; } };
const subscribe = (cb) => { listeners.add(cb); return () => listeners.delete(cb); };

/**
 * Opt-in WebAudio cues (<= 300ms, no files). Default OFF, persisted. The AudioContext is created lazily and must be
 * resumed from a user gesture: call `prime()` from the scan-start button. play() never throws.
 */
export default function useAudioCue() {
  const enabled = useSyncExternalStore(subscribe, read, () => false);
  const supported = typeof window !== 'undefined' && !!(window.AudioContext || window.webkitAudioContext);
  const ctxRef = useRef(null);
  const setEnabled = useCallback((on) => { try { localStorage.setItem(KEY, on ? '1' : '0'); } catch { /* private mode */ } listeners.forEach((l) => l()); }, []);
  const prime = useCallback(() => {
    try {
      const Ctx = window.AudioContext || window.webkitAudioContext;
      if (!Ctx) return;
      ctxRef.current ??= new Ctx();
      if (ctxRef.current.state === 'suspended') ctxRef.current.resume();
    } catch { /* ignore */ }
  }, []);
  const play = useCallback((pattern) => {
    if (!read()) return;
    try {
      prime();
      const ctx = ctxRef.current;
      if (!ctx) return;
      let t = ctx.currentTime;
      for (const [freq, ms, gap] of AUDIO_PATTERNS[pattern] ?? []) {
        const osc = ctx.createOscillator(); const gain = ctx.createGain();
        osc.frequency.value = freq; osc.type = freq < 300 ? 'sawtooth' : 'sine';
        gain.gain.setValueAtTime(0.0001, t); gain.gain.exponentialRampToValueAtTime(0.25, t + 0.01); gain.gain.exponentialRampToValueAtTime(0.0001, t + ms / 1000);
        osc.connect(gain).connect(ctx.destination); osc.start(t); osc.stop(t + ms / 1000 + 0.02);
        t += (ms + gap) / 1000;
      }
    } catch { /* ignore */ }
  }, [prime]);
  return { supported, enabled, setEnabled, prime, play };
}
