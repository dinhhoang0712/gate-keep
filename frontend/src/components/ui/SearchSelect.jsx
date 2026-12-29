import { useEffect, useId, useMemo, useRef, useState } from 'react';
import { cx } from './cx';
import Icon from './Icon';
import { CONTROL } from './Input';
import FormField from './FormField';
import { edgeEnabledIndex, filterOptions, nextEnabledIndex } from './extraLogic';

/**
 * Combobox with list autocomplete (ARIA 1.2: input role=combobox, popup role=listbox, aria-activedescendant).
 * Props: label, options [{ value, label, description?, disabled?, keywords? }], value, onChange(value|''), placeholder, emptyText, clearable (true),
 *  loading, onQueryChange(q) (async search: pass already-filtered options and set filter={false}), filter (true: local diacritic-insensitive), error, help, required, className.
 * Keys: ArrowDown/Up (open + move, wraps, skips disabled), Home/End, Enter (select), Escape (close, then clear), Tab (close).
 * A polite status announces the result count while open.
 */
export default function SearchSelect({ label, options = [], value, onChange, placeholder = 'Gõ để tìm…', emptyText = 'Không có kết quả phù hợp', clearable = true, loading = false, onQueryChange, filter = true, error, help, required, className }) {
  const uid = useId().replace(/:/g, '');
  const listId = `${uid}-list`;
  const selected = options.find((o) => o.value === value);
  const [query, setQuery] = useState(null); // null => show the selected label
  const [open, setOpen] = useState(false);
  const [active, setActive] = useState(-1);
  const wrap = useRef(null);
  const list = useRef(null);
  const text = query ?? selected?.label ?? '';
  const shown = useMemo(() => (filter && query !== null ? filterOptions(options, query) : options), [options, query, filter]);

  useEffect(() => {
    if (!open) return undefined;
    const onDown = (e) => { if (!wrap.current?.contains(e.target)) { setOpen(false); setQuery(null); } };
    document.addEventListener('mousedown', onDown);
    return () => document.removeEventListener('mousedown', onDown);
  }, [open]);
  useEffect(() => { if (active >= 0) list.current?.querySelector(`[data-idx="${active}"]`)?.scrollIntoView?.({ block: 'nearest' }); }, [active]);

  const choose = (o) => { if (!o || o.disabled) return; onChange?.(o.value); setQuery(null); setOpen(false); setActive(-1); };
  const openList = (pos) => { setOpen(true); if (pos) setActive(pos === 'first' ? edgeEnabledIndex(shown, 'first') : edgeEnabledIndex(shown, 'last')); };
  const onKey = (e) => {
    if (e.key === 'ArrowDown') { e.preventDefault(); if (!open) openList('first'); else setActive((a) => nextEnabledIndex(shown, a, 1)); }
    else if (e.key === 'ArrowUp') { e.preventDefault(); if (!open) openList('last'); else setActive((a) => nextEnabledIndex(shown, a < 0 ? 0 : a, -1)); }
    else if (e.key === 'Home' && open) { e.preventDefault(); setActive(edgeEnabledIndex(shown, 'first')); }
    else if (e.key === 'End' && open) { e.preventDefault(); setActive(edgeEnabledIndex(shown, 'last')); }
    else if (e.key === 'Enter' && open && active >= 0) { e.preventDefault(); choose(shown[active]); }
    else if (e.key === 'Escape') { if (open) { e.preventDefault(); e.stopPropagation(); setOpen(false); setActive(-1); setQuery(null); } else if (clearable && value) { e.preventDefault(); onChange?.(''); } }
    else if (e.key === 'Tab') { setOpen(false); setQuery(null); }
  };
  return (
    <FormField label={label} help={help} error={error} required={required} className={className}>
      {(a11y) => (
        <div ref={wrap} className="relative">
          <input {...a11y} type="text" role="combobox" aria-expanded={open} aria-controls={listId} aria-autocomplete="list" autoComplete="off"
            aria-activedescendant={open && active >= 0 ? `${uid}-o${active}` : undefined}
            value={text} placeholder={placeholder}
            onChange={(e) => { setQuery(e.target.value); onQueryChange?.(e.target.value); setOpen(true); setActive(-1); }}
            onClick={() => setOpen(true)} onKeyDown={onKey}
            className={cx(CONTROL, 'min-h-11 py-2 pl-10 pr-16')} />
          <Icon name="search" size={18} className="pointer-events-none absolute left-3.5 top-1/2 -translate-y-1/2 text-ink-500" />
          <span className="absolute right-1.5 top-1/2 flex -translate-y-1/2 items-center">
            {clearable && value && <button type="button" aria-label="Xóa lựa chọn" onClick={() => { onChange?.(''); setQuery(null); }} className="grid size-9 place-items-center rounded-md text-ink-600 hover:bg-ink-100 focus-visible:outline-3 focus-visible:outline-brand-500"><Icon name="x" size={16} /></button>}
            <span aria-hidden="true" className="grid size-9 place-items-center text-ink-500"><Icon name="chevronDown" size={18} /></span>
          </span>
          {open && (
            <ul id={listId} ref={list} role="listbox" aria-label={label} className="absolute z-30 mt-1.5 max-h-64 w-full overflow-auto rounded-xl border border-ink-200 bg-surface py-1 shadow-overlay">
              {loading && <li role="presentation" className="px-3.5 py-2.5 text-sm text-ink-600">Đang tải…</li>}
              {!loading && shown.length === 0 && <li role="presentation" className="px-3.5 py-2.5 text-sm text-ink-600">{emptyText}</li>}
              {shown.map((o, i) => (
                <li key={o.value} id={`${uid}-o${i}`} data-idx={i} role="option" aria-selected={o.value === value} aria-disabled={o.disabled || undefined}
                  onMouseDown={(e) => e.preventDefault()} onClick={() => choose(o)} onMouseMove={() => !o.disabled && setActive(i)}
                  className={cx('flex cursor-pointer items-center justify-between gap-3 px-3.5 py-2.5', i === active && 'bg-brand-50', o.disabled && 'cursor-not-allowed opacity-50')}>
                  <span className="min-w-0"><span className={cx('block text-sm', o.value === value ? 'font-bold text-brand-800' : 'font-medium text-ink-900')}>{o.label}</span>{o.description && <span className="block text-xs text-ink-600">{o.description}</span>}</span>
                  {o.value === value && <Icon name="check" size={16} className="text-brand-700" />}
                </li>
              ))}
            </ul>
          )}
          <p role="status" aria-live="polite" className="sr-only">{open && !loading ? (shown.length ? `${shown.length} kết quả` : emptyText) : ''}</p>
        </div>
      )}
    </FormField>
  );
}
export { SearchSelect as Combobox };
