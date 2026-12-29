import { cx } from './cx';
import Icon from './Icon';

/**
 * Responsive data table. Desktop: real <table> with <th scope>. Below md: each row becomes a labelled card with
 * the SAME field order (CSS in index.css, labels from data-label). columns: [{ key, header, render?, align?, sortable?, primary? }]
 * Sorting is controlled: sort={{ key, direction: 'asc'|'desc' }} onSort(key).
 */
export default function Table({ caption, columns, rows, getRowKey = (r) => r.id, sort, onSort, empty, className, busy }) {
  if (!rows.length && empty) return empty;
  return (
    <div className={cx('overflow-hidden rounded-xl border border-ink-200 bg-surface shadow-card max-md:overflow-visible max-md:border-0 max-md:bg-transparent max-md:shadow-none', className)} aria-busy={busy || undefined}>
      <table className="ui-table text-sm">
        <caption className="sr-only">{caption}</caption>
        <thead className="bg-surface-sunken">
          <tr>
            {columns.map((c) => {
              const active = sort?.key === c.key;
              return (
                <th key={c.key} scope="col" aria-sort={c.sortable ? (active ? (sort.direction === 'asc' ? 'ascending' : 'descending') : 'none') : undefined}
                  className={cx('border-b border-ink-200 px-4 py-3 text-[0.6875rem] font-bold uppercase tracking-[0.07em] text-ink-600', c.align === 'right' ? 'text-right' : 'text-left')}>
                  {c.sortable ? (
                    <button type="button" onClick={() => onSort?.(c.key)} className="inline-flex min-h-9 items-center gap-1 uppercase tracking-wide hover:text-ink-900">
                      {c.header}<Icon name="sort" size={14} className={active ? 'text-brand-700' : 'text-ink-400'} />
                    </button>
                  ) : c.header}
                </th>
              );
            })}
          </tr>
        </thead>
        <tbody className="divide-y divide-ink-100">
          {rows.map((row) => (
            <tr key={getRowKey(row)}>
              {columns.map((c) => {
                const content = c.render ? c.render(row) : row[c.key];
                const Cell = c.primary ? 'th' : 'td';
                return (
                  <Cell key={c.key} scope={c.primary ? 'row' : undefined} data-label={c.header}
                    className={cx('px-4 py-3 align-middle text-ink-800', c.primary && 'font-semibold text-ink-900', c.align === 'right' ? 'text-right tabular-nums' : 'text-left')}>{content}</Cell>
                );
              })}
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}
