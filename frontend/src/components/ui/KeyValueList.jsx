import { cx } from './cx';

/**
 * Definition list. Props: items [{ label, value, mono, hidden }], columns (1|2|3, responsive), layout ('stacked' label above | 'inline' label left, hairlines), className.
 * Empty values render "–" (never a made-up value). Long values wrap (break-words), so 360px never overflows.
 */
export default function KeyValueList({ items = [], columns = 1, layout = 'stacked', className }) {
  const cols = { 1: '', 2: 'sm:grid-cols-2', 3: 'sm:grid-cols-2 lg:grid-cols-3' }[columns];
  return (
    <dl className={cx(layout === 'inline' ? 'divide-y divide-ink-100' : cx('grid gap-x-6 gap-y-4', cols), className)}>
      {items.filter((i) => !i.hidden).map((it) => (
        <div key={it.label} className={cx('min-w-0', layout === 'inline' && 'flex flex-wrap items-baseline justify-between gap-x-6 gap-y-0.5 py-2.5')}>
          <dt className={cx('text-ink-600', layout === 'inline' ? 'text-sm' : 'text-[0.6875rem] font-bold uppercase tracking-[0.08em] text-ink-500')}>{it.label}</dt>
          <dd className={cx('break-words font-semibold text-ink-900', layout === 'inline' ? 'text-right text-sm' : 'mt-0.5 text-sm', it.mono && 'font-mono text-xs tracking-wide')}>{it.value === null || it.value === undefined || it.value === '' ? <span className="font-normal text-ink-500">–</span> : it.value}</dd>
        </div>
      ))}
    </dl>
  );
}
