import usePrefersReducedMotion from '../../hooks/usePrefersReducedMotion';
import { resolveResult } from './extraLogic';
import './ResultPanel.css';

// Own glyphs (24px grid) for the four result shapes; none of them is a check except ADMIT.
const GLYPH = {
  admit: <path d="M5 12.5l4.5 4.5L19 7.5" />,
  provisional: <><circle cx="12" cy="12" r="8.5" strokeDasharray="3 2.4" /><path d="M12 7.5V12l3 2" /></>,
  deny: <><circle cx="12" cy="12" r="8.5" /><path d="M8.8 8.8l6.4 6.4M15.2 8.8l-6.4 6.4" /></>,
  duplicate: <><rect x="8.5" y="8.5" width="11" height="11" rx="2" /><path d="M15.5 8.5V6.5a2 2 0 00-2-2h-7a2 2 0 00-2 2v7a2 2 0 002 2h2" /></>,
};

/**
 * Check-in result at the gate. `result` = 'ADMIT' | 'PROVISIONAL_ADMIT' | 'PROVISIONAL_DENY' | 'DENY' | 'DUPLICATE' (null => empty live region, ready for the next scan).
 * `authoritative` (default true): false downgrades ADMIT/DENY to the PROVISIONAL form. Provisional NEVER uses admit wording alone, a check icon,
 *  an entry number or the word "ACCEPTED"; it always says "Chưa được máy chủ xác nhận".
 * Props: reason (what happened, e.g. "Mã không hợp lệ"), action (staff instruction), ticketType, code, entryNo, entryLimit (ADMIT only, "Lượt vào 1 / 1"),
 *  previousAt (DUPLICATE: "Đã vào lúc 19:41:52 · Cổng A"), motion (default true; reduced motion removes pop/nudge/ring/fade, frame + icon + text stay).
 * Live: authoritative => role=alert aria-live=assertive; provisional => role=status aria-live=polite. The live wrapper is always mounted.
 * Shapes: ADMIT solid rounded; PROVISIONAL dashed + diagonal stripes; DENY clipped octagon; DUPLICATE double frame.
 */
export default function ResultPanel({ result, authoritative = true, reason, action, ticketType, code, entryNo, entryLimit, previousAt, motion = true, className }) {
  const reduced = usePrefersReducedMotion();
  const r = result ? resolveResult(result, authoritative) : null;
  const assertive = r?.live !== 'polite';
  return (
    <div role={assertive ? 'alert' : 'status'} aria-live={assertive ? 'assertive' : 'polite'} aria-atomic="true" data-testid="result-live" className={className}>
      {r && (
        <section key={`${r.kind}-${code ?? ''}-${entryNo ?? ''}`} className="xd-res" data-shape={r.shape} data-kind={r.kind} data-authoritative={r.authoritative} data-motion={motion && !reduced ? 'on' : 'off'}>
          <span className="xd-res-glyph"><svg width="42" height="42" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="2.4" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true" focusable="false">{GLYPH[r.shape]}</svg></span>
          <p className="xd-res-tag">{r.tag}</p>
          <h2 className="xd-res-headline">{r.headline}</h2>
          {r.showEntryNo && entryNo !== undefined && <p className="xd-res-line">Lượt vào {entryNo}{entryLimit ? ` / ${entryLimit}` : ''}</p>}
          {r.kind === 'DUPLICATE' && previousAt && <p className="xd-res-line"><b>{previousAt}</b></p>}
          {reason && <p className="xd-res-line font-semibold">{reason}</p>}
          {r.note && <p className="xd-res-line font-semibold">{r.note}</p>}
          {r.shape === 'provisional' && <p className="xd-res-line text-sm">Quyết định sẽ được đồng bộ khi có mạng.</p>}
          {action && <p className="xd-res-line text-sm">{action}</p>}
          {(ticketType || code) && (
            <div className="xd-res-ticket">{ticketType && <b>{ticketType}</b>}{code && <span className="font-mono text-xs tracking-wide">{code}</span>}</div>
          )}
        </section>
      )}
    </div>
  );
}
