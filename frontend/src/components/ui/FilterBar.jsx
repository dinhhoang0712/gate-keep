import { useEffect, useRef, useState } from 'react';
import { cx } from './cx';
import Icon from './Icon';
import useDebouncedValue from '../../hooks/useDebouncedValue';

/**
 * Search + filter chips. Props: search (controlled string from the URL/state), onSearch(q) (debounced `debounceMs`, default 300), placeholder, searchLabel,
 *  chips [{ id, label, active, count? }], onToggleChip(id) (chips are toggle buttons, aria-pressed), onReset (shown when anything is active),
 *  summary (text, e.g. "12 sự kiện", announced politely), children (extra controls such as Select/DateTimeField), className.
 * The input is uncontrolled while typing so the debounce never fights the caret; external `search` changes re-sync it.
 */
export default function FilterBar({ search = '', onSearch, placeholder = 'Tìm theo tên hoặc địa điểm', searchLabel = 'Tìm kiếm', debounceMs = 300, chips = [], onToggleChip, onReset, summary, children, className }) {
  const [text, setText] = useState(search);
  const debounced = useDebouncedValue(text, debounceMs);
  const last = useRef(search);
  useEffect(() => { if (search !== last.current) { last.current = search; setText(search); } }, [search]);
  useEffect(() => { if (debounced !== last.current) { last.current = debounced; onSearch?.(debounced); } }, [debounced, onSearch]);
  const anyActive = chips.some((c) => c.active) || text !== '';
  return (
    <div className={cx('grid gap-3', className)}>
      <div className="flex flex-wrap items-center gap-3">
        <div role="search" className="relative min-w-0 flex-1 basis-60">
          <label htmlFor="xd-fb-search" className="sr-only">{searchLabel}</label>
          <Icon name="search" size={18} className="pointer-events-none absolute left-3.5 top-1/2 -translate-y-1/2 text-ink-500" />
          <input id="xd-fb-search" type="search" value={text} onChange={(e) => setText(e.target.value)} placeholder={placeholder}
            className="min-h-11 w-full rounded-lg border border-ink-400 bg-surface pl-10 pr-3 text-base text-ink-900 placeholder:text-ink-500 hover:border-ink-500 focus-visible:border-brand-600 focus-visible:outline-3 focus-visible:outline-brand-500" />
        </div>
        {children}
      </div>
      {(chips.length > 0 || onReset) && (
        <div className="flex flex-wrap items-center gap-2" role="group" aria-label="Bộ lọc nhanh">
          {chips.map((c) => (
            <button key={c.id} type="button" aria-pressed={!!c.active} onClick={() => onToggleChip?.(c.id)}
              className={cx('inline-flex min-h-10 items-center gap-1.5 rounded-full border-[1.5px] px-3.5 text-sm font-medium transition-colors focus-visible:outline-3 focus-visible:outline-offset-2 focus-visible:outline-brand-500',
                c.active ? 'border-brand-700 bg-brand-700 text-white' : 'border-ink-300 bg-surface text-ink-800 hover:border-brand-400 hover:bg-brand-50')}>
              {c.active && <Icon name="check" size={14} strokeWidth={3} />}{c.label}{c.count !== undefined && <span className={cx('text-xs tabular-nums', c.active ? 'text-white/85' : 'text-ink-600')}>{c.count}</span>}
            </button>
          ))}
          {onReset && anyActive && <button type="button" onClick={() => { setText(''); onReset(); }} className="inline-flex min-h-10 items-center gap-1 px-2 text-sm font-semibold text-brand-700 underline-offset-2 hover:underline focus-visible:outline-3 focus-visible:outline-brand-500"><Icon name="x" size={14} />Xóa bộ lọc</button>}
        </div>
      )}
      {summary !== undefined && <p role="status" aria-live="polite" className="text-sm text-ink-600">{summary}</p>}
    </div>
  );
}
