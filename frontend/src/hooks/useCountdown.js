import { useEffect, useRef, useState } from 'react';
import { computeOffset, formatClock, milestoneFor, nextTickDelay, remainingMs, spokenRemaining, stageFor, toEpochMs, DEFAULT_THRESHOLDS } from './countdownLogic';

/**
 * Server-anchored countdown (motion-spec 7).
 *  expiresAt  ISO/epoch of the server deadline. Missing => { stage: null }, no timer.
 *  serverNow  server time at the moment the reservation was fetched; offset = serverNow - Date.now() is taken ONCE per (expiresAt, serverNow).
 *  onExpire   called once when remaining reaches 0. The caller must re-fetch: the server decides, not the client.
 * Returns { remainingMs, stage, text (mm:ss, aria-hidden), srText (not live), milestone (sentence for the stage) }.
 * Ticks aligned to second boundaries, pauses while the tab is hidden and re-syncs on visibilitychange.
 */
export default function useCountdown({ expiresAt, serverNow, onExpire, thresholds = DEFAULT_THRESHOLDS } = {}) {
  const target = toEpochMs(expiresAt);
  const [remaining, setRemaining] = useState(() => (target === null ? null : remainingMs(target, Date.now(), computeOffset(serverNow, Date.now()))));
  const onExpireRef = useRef(onExpire);
  useEffect(() => { onExpireRef.current = onExpire; });
  const firedFor = useRef(null);

  useEffect(() => {
    if (target === null) return undefined;
    const offset = computeOffset(serverNow, Date.now());
    let timer = null;
    const update = () => {
      clearTimeout(timer);
      if (document.hidden) return; // resumes on visibilitychange
      const rem = remainingMs(target, Date.now(), offset);
      setRemaining(rem);
      if (rem <= 0) {
        if (firedFor.current !== target) { firedFor.current = target; onExpireRef.current?.(); }
        return;
      }
      timer = setTimeout(update, nextTickDelay(rem));
    };
    update();
    document.addEventListener('visibilitychange', update);
    return () => { clearTimeout(timer); document.removeEventListener('visibilitychange', update); };
  }, [target, serverNow]);

  const stage = target === null ? null : stageFor(remaining, thresholds);
  return {
    remainingMs: target === null ? null : remaining,
    stage,
    text: target === null || remaining === null ? '' : formatClock(remaining),
    srText: target === null || remaining === null ? '' : spokenRemaining(remaining),
    milestone: milestoneFor(stage),
  };
}
