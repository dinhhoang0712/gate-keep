import { useCallback, useEffect, useRef, useState } from 'react';
import { announce } from './announcerCore';

/**
 * copy(text) -> Promise<boolean>. status: 'idle' | 'copied' | 'error' (resets to idle after `resetMs`, default 2s).
 * Falls back to execCommand in insecure contexts; announces the outcome politely (opt out with { announce: false }).
 */
export default function useCopyToClipboard({ resetMs = 2000, announce: say = true } = {}) {
  const [status, setStatus] = useState('idle');
  const timer = useRef(null);
  useEffect(() => () => clearTimeout(timer.current), []);
  const copy = useCallback(async (text) => {
    let ok;
    try {
      if (navigator.clipboard?.writeText && window.isSecureContext) { await navigator.clipboard.writeText(text); ok = true; }
      else {
        const ta = document.createElement('textarea');
        ta.value = text; ta.setAttribute('readonly', ''); ta.style.cssText = 'position:fixed;opacity:0;top:0';
        document.body.appendChild(ta); ta.select();
        ok = document.execCommand?.('copy') === true;
        ta.remove();
      }
    } catch { ok = false; }
    ok = ok === true;
    setStatus(ok ? 'copied' : 'error');
    if (say) announce(ok ? 'Đã sao chép' : 'Không thể sao chép. Hãy chọn và sao chép thủ công');
    clearTimeout(timer.current);
    timer.current = setTimeout(() => setStatus('idle'), ok ? resetMs : resetMs * 3);
    return ok;
  }, [resetMs, say]);
  return { copy, status };
}
