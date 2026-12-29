import { cx } from './cx';
import Icon from './Icon';

/**
 * Checkout steps. Props: steps [{ id, label, description? }], current (id), className, ariaLabel.
 * Ordered list; the current step has aria-current="step"; completed steps show a check AND "đã xong" for screen readers.
 * Below sm it collapses to "Bước 2/4: Thanh toán" plus a thin progress track (the full list stays in the DOM for assistive tech).
 */
export default function StepIndicator({ steps, current, className, ariaLabel = 'Các bước đặt vé' }) {
  const idx = Math.max(0, steps.findIndex((s) => s.id === current));
  return (
    <nav aria-label={ariaLabel} className={className}>
      <p className="mb-2 text-sm font-semibold text-ink-800 sm:hidden" aria-hidden="true">Bước {idx + 1}/{steps.length}: {steps[idx]?.label}</p>
      <div className="mb-3 h-1.5 overflow-hidden rounded-full bg-ink-200 sm:hidden" aria-hidden="true"><div className="h-full rounded-full bg-brand-600" style={{ width: `${((idx + 1) / steps.length) * 100}%` }} /></div>
      <ol className="sr-only sm:not-sr-only sm:flex sm:items-start">
        {steps.map((s, i) => {
          const done = i < idx; const here = i === idx;
          return (
            <li key={s.id} aria-current={here ? 'step' : undefined} className="relative flex min-w-0 flex-1 items-start gap-3 sm:flex-col sm:items-center sm:text-center">
              {i > 0 && <span aria-hidden="true" className={cx('absolute right-1/2 top-4 hidden h-0.5 w-full sm:block', i <= idx ? 'bg-brand-600' : 'bg-ink-200')} />}
              <span className={cx('relative z-[1] grid size-8 shrink-0 place-items-center rounded-full border-2 text-sm font-bold',
                done && 'border-brand-600 bg-brand-600 text-white', here && 'border-brand-600 bg-white text-brand-800 ring-4 ring-brand-100', !done && !here && 'border-ink-300 bg-white text-ink-600')}>
                {done ? <Icon name="check" size={16} strokeWidth={3} /> : i + 1}
              </span>
              <span className="min-w-0 sm:mt-2">
                <span className={cx('block text-sm font-semibold', here ? 'text-ink-950' : 'text-ink-700')}>{s.label}{done && <span className="sr-only"> (đã xong)</span>}{here && <span className="sr-only"> (bước hiện tại)</span>}</span>
                {s.description && <span className="block text-xs text-ink-600">{s.description}</span>}
              </span>
            </li>
          );
        })}
      </ol>
    </nav>
  );
}
