import { cx } from './cx';
import Icon from './Icon';
import { formatDateTime } from './format';

const TONE = {
  neutral: 'bg-ink-100 text-ink-700 border-ink-300', brand: 'bg-brand-100 text-brand-800 border-brand-300', success: 'bg-success-50 text-success-800 border-success-600',
  warning: 'bg-warning-50 text-warning-800 border-warning-600', danger: 'bg-danger-50 text-danger-800 border-danger-600', info: 'bg-info-50 text-info-800 border-info-600',
};

/**
 * Vertical timeline for audit / check-in history. Props: items [{ id, at (ISO), title, description, tone, icon, meta (node), toneLabel (sr text) }],
 *  empty (node), dense, className. Time is an ISO <time>, shown in Asia/Ho_Chi_Minh. Each node has an icon so tone is not colour-only.
 */
export default function Timeline({ items = [], empty = null, dense = false, className }) {
  if (!items.length) return empty;
  return (
    <ol className={cx('relative', className)}>
      {items.map((it, i) => (
        <li key={it.id ?? i} className={cx('relative flex gap-3', dense ? 'pb-4' : 'pb-6', i === items.length - 1 && 'pb-0')}>
          {i < items.length - 1 && <span aria-hidden="true" className="absolute bottom-0 left-[0.9375rem] top-8 w-px border-l border-dashed border-ink-300" />}
          <span className={cx('relative z-[1] grid size-8 shrink-0 place-items-center rounded-full border', TONE[it.tone ?? 'neutral'])}><Icon name={it.icon ?? 'dot'} size={16} /></span>
          <div className="min-w-0 flex-1 pt-0.5">
            <div className="flex flex-wrap items-baseline justify-between gap-x-3">
              <p className="text-sm font-semibold text-ink-900">{it.toneLabel && <span className="sr-only">{it.toneLabel}: </span>}{it.title}</p>
              {it.at && <time dateTime={it.at} className="text-xs tabular-nums text-ink-600">{formatDateTime(it.at)}</time>}
            </div>
            {it.description && <p className="mt-0.5 break-words text-sm text-ink-700">{it.description}</p>}
            {it.meta && <div className="mt-1 text-xs text-ink-600">{it.meta}</div>}
          </div>
        </li>
      ))}
    </ol>
  );
}
