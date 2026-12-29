import { useRef } from 'react';
import { cx } from './cx';
import Icon from './Icon';
import { roveIndex } from './extraLogic';

/**
 * Mutually exclusive view switch (radiogroup with roving tabindex). Props: options [{ value, label, icon?, count?, disabled? }], value, onChange, label (REQUIRED),
 *  size ('md'|'sm'), fullWidth, className. Arrow keys move AND select (native radio behaviour); Home/End jump.
 * Use SegmentedControl to switch the SAME data (e.g. biểu đồ / bảng); use Tabs for different content sections.
 */
export default function SegmentedControl({ options, value, onChange, label, size = 'md', fullWidth = false, className }) {
  const refs = useRef([]);
  const enabled = options.map((o, i) => (o.disabled ? -1 : i)).filter((i) => i >= 0);
  const onKey = (e, i) => {
    const pos = enabled.indexOf(i);
    const to = roveIndex(e.key, pos, enabled.length);
    if (to === null) return;
    e.preventDefault();
    const target = enabled[to];
    onChange?.(options[target].value); refs.current[target]?.focus();
  };
  return (
    <div role="radiogroup" aria-label={label} className={cx('inline-flex max-w-full gap-0.5 overflow-x-auto rounded-xl border border-ink-200 bg-ink-100 p-1', fullWidth && 'flex w-full', className)}>
      {options.map((o, i) => {
        const on = o.value === value;
        return (
          <button key={o.value} ref={(el) => { refs.current[i] = el; }} type="button" role="radio" aria-checked={on} disabled={o.disabled} tabIndex={on || (!value && i === enabled[0]) ? 0 : -1}
            onClick={() => onChange?.(o.value)} onKeyDown={(e) => onKey(e, i)}
            className={cx('inline-flex items-center justify-center gap-1.5 whitespace-nowrap rounded-lg font-semibold transition-colors focus-visible:outline-3 focus-visible:outline-offset-1 focus-visible:outline-brand-500 disabled:cursor-not-allowed disabled:opacity-50',
              size === 'sm' ? 'min-h-8 px-3 text-xs' : 'min-h-10 px-4 text-sm', fullWidth && 'flex-1', on ? 'bg-surface text-brand-800 shadow-card' : 'text-ink-700 hover:bg-white/60')}>
            {o.icon && <Icon name={o.icon} size={size === 'sm' ? 14 : 16} />}{o.label}{o.count !== undefined && <span className="rounded-full bg-ink-200 px-1.5 text-xs tabular-nums text-ink-800">{o.count}</span>}
          </button>
        );
      })}
    </div>
  );
}
