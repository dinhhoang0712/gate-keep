import { useId } from 'react';
import { cx } from './cx';
import Icon from './Icon';
import { clampQuantity } from './extraLogic';

/**
 * Quantity control for ticket types. Props: value, onChange(n), min (0), max (Infinity), label (REQUIRED accessible name, e.g. the ticket type),
 *  disabled, maxReason (text shown when max reached, e.g. "Tối đa 4 vé mỗi đơn"), size ('md'|'sm'), className.
 * Keyboard: ArrowUp/ArrowDown/Home/End on the field. Buttons are 44px touch targets and stay focusable via aria-disabled.
 */
export default function QuantityStepper({ value = 0, onChange, min = 0, max = Infinity, label, disabled = false, maxReason, size = 'md', className }) {
  const id = useId().replace(/:/g, '');
  const set = (n) => { const next = clampQuantity(n, min, max); if (next !== value) onChange?.(next); };
  const atMin = value <= min; const atMax = value >= max;
  const btn = cx('grid place-items-center rounded-lg border border-ink-300 bg-surface text-ink-800 transition-colors hover:bg-ink-50 active:bg-ink-100 aria-disabled:cursor-not-allowed aria-disabled:opacity-45 focus-visible:outline-3 focus-visible:outline-offset-2 focus-visible:outline-brand-500', size === 'sm' ? 'size-9' : 'size-11');
  return (
    <div className={cx('inline-flex flex-col gap-1', className)}>
      <div role="group" aria-label={label} className="inline-flex items-center gap-2">
        <button type="button" className={btn} aria-label={`Giảm số lượng ${label}`} aria-disabled={disabled || atMin || undefined} onClick={() => !disabled && set(value - 1)}><Icon name="minus" size={18} /></button>
        <input type="text" inputMode="numeric" role="spinbutton" aria-label={label} aria-valuemin={min} aria-valuemax={Number.isFinite(max) ? max : undefined} aria-valuenow={value}
          aria-describedby={atMax && maxReason ? `${id}-max` : undefined} disabled={disabled} value={value}
          onChange={(e) => set(e.target.value.replace(/\D/g, ''))}
          onKeyDown={(e) => { if (e.key === 'ArrowUp') { e.preventDefault(); set(value + 1); } else if (e.key === 'ArrowDown') { e.preventDefault(); set(value - 1); } else if (e.key === 'Home') { e.preventDefault(); set(min); } else if (e.key === 'End' && Number.isFinite(max)) { e.preventDefault(); set(max); } }}
          className={cx('rounded-lg border border-ink-300 bg-surface text-center text-base font-bold tabular-nums text-ink-900 focus-visible:border-brand-600 focus-visible:outline-3 focus-visible:outline-brand-500 disabled:bg-ink-100', size === 'sm' ? 'h-9 w-12' : 'h-11 w-14')} />
        <button type="button" className={btn} aria-label={`Tăng số lượng ${label}`} aria-disabled={disabled || atMax || undefined} onClick={() => !disabled && set(value + 1)}><Icon name="plus" size={18} /></button>
      </div>
      {atMax && maxReason && <p id={`${id}-max`} className="text-xs text-ink-600">{maxReason}</p>}
    </div>
  );
}
