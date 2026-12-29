import { cx } from './cx';
import Icon from './Icon';
import AnimatedNumber from './AnimatedNumber';
import { Skeleton } from './Feedback';
import { DISPLAY } from './extraStyles';

const DELTA = { up: ['arrowRight', '-rotate-90'], down: ['arrowRight', 'rotate-90'], flat: ['minus', ''] };

/**
 * KPI tile with a gold edge. Props: label, value (string | node | number), hint, icon, loading,
 *  delta { text, direction: 'up'|'down'|'flat', good: boolean (default direction==='up') } (icon + sr text, never colour only),
 *  countUp (default false: ONLY for plain integer counts; money/revenue/refunds/door counts must stay false), className.
 */
// A long unbreakable value (money) shrinks to the card width instead of being clipped. 0.62em ≈ one glyph of DISPLAY bold.
const fitValue = (value) => (typeof value === 'string' && value.length > 8
  ? { fontSize: `min(1.875rem, ${(100 / (value.length * 0.62)).toFixed(2)}cqi)` }
  : undefined);

export default function StatCard({ label, value, hint, icon, loading = false, delta, countUp = false, className }) {
  const good = delta ? (delta.good ?? delta.direction === 'up') : false;
  return (
    <div className={cx('relative overflow-hidden rounded-xl border border-ink-200 bg-surface p-5 pl-6 shadow-card', className)}>
      <span aria-hidden="true" className="absolute bottom-4 left-0 top-4 w-1 rounded-r bg-accent-400" />
      <p className="flex items-center gap-2 text-sm font-medium text-ink-600">{icon && <Icon name={icon} size={18} className="text-brand-600" />}{label}</p>
      {loading ? <Skeleton className="mt-2 h-9 w-28" /> : (
        <div className="@container mt-1">
          <p className={cx(DISPLAY, 'break-words text-3xl font-bold leading-tight tabular-nums text-ink-950')} style={fitValue(value)}>
            {countUp && typeof value === 'number' ? <AnimatedNumber value={value} /> : value}
          </p>
        </div>
      )}
      {(hint || delta) && !loading && (
        <p className="mt-1 flex flex-wrap items-center gap-x-2 text-xs text-ink-600">
          {delta && (
            <span className={cx('inline-flex items-center gap-1 font-semibold', delta.direction === 'flat' ? 'text-ink-700' : good ? 'text-success-800' : 'text-danger-800')}>
              <Icon name={DELTA[delta.direction ?? 'flat'][0]} size={14} className={DELTA[delta.direction ?? 'flat'][1]} />
              <span className="sr-only">{delta.direction === 'up' ? 'Tăng ' : delta.direction === 'down' ? 'Giảm ' : 'Không đổi '}</span>{delta.text}
            </span>
          )}
          {hint && <span>{hint}</span>}
        </p>
      )}
    </div>
  );
}
