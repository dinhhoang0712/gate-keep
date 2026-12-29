import { useId, useRef } from 'react';
import { cx } from './cx';

/**
 * Controlled, WAI-ARIA tabs (automatic activation). tabs: [{ id, label, count?, panel }].
 * Arrow/Home/End move focus+selection; only the active tab is in the tab order.
 */
export default function Tabs({ tabs, value, onChange, label, className }) {
  const base = useId().replace(/:/g, '');
  const refs = useRef({});
  const idx = Math.max(0, tabs.findIndex((t) => t.id === value));
  const move = (next) => { const t = tabs[(next + tabs.length) % tabs.length]; onChange(t.id); refs.current[t.id]?.focus(); };
  const onKey = (e) => {
    if (e.key === 'ArrowRight') { e.preventDefault(); move(idx + 1); }
    else if (e.key === 'ArrowLeft') { e.preventDefault(); move(idx - 1); }
    else if (e.key === 'Home') { e.preventDefault(); move(0); }
    else if (e.key === 'End') { e.preventDefault(); move(tabs.length - 1); }
  };
  return (
    <div className={className}>
      <div role="tablist" aria-label={label} onKeyDown={onKey} className="scroll-x flex gap-1 overflow-x-auto border-b border-ink-200">
        {tabs.map((t, i) => {
          const selected = i === idx;
          return (
            <button key={t.id} ref={(el) => { refs.current[t.id] = el; }} role="tab" type="button" id={`${base}-t-${t.id}`}
              aria-selected={selected} aria-controls={`${base}-p-${t.id}`} tabIndex={selected ? 0 : -1} onClick={() => onChange(t.id)}
              className={cx('-mb-px inline-flex min-h-11 shrink-0 items-center gap-2 border-b-[3px] px-4 text-sm font-semibold transition-colors', selected ? 'border-brand-600 text-brand-800' : 'border-transparent text-ink-600 hover:text-ink-950')}>
              {t.label}
              {t.count !== undefined && <span className={cx('rounded-full px-2 text-xs', selected ? 'bg-brand-100 text-brand-800' : 'bg-ink-100 text-ink-700')}>{t.count}</span>}
            </button>
          );
        })}
      </div>
      {tabs.map((t, i) => (
        <div key={t.id} role="tabpanel" id={`${base}-p-${t.id}`} aria-labelledby={`${base}-t-${t.id}`} hidden={i !== idx} tabIndex={0} className="pt-4">
          {i === idx && t.panel}
        </div>
      ))}
    </div>
  );
}
