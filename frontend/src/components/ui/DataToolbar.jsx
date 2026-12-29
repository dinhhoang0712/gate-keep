import { cx } from './cx';

/**
 * Toolbar above tables/lists. Props: children (left: search / filters), actions (right: primary buttons), total (text e.g. "128 vé"),
 *  selectedCount + selectionActions (a bulk bar replaces the left side while rows are selected), className.
 * Wraps on narrow screens; the selection bar is a labelled region with a polite count.
 */
export default function DataToolbar({ children, actions, total, selectedCount = 0, selectionActions, className }) {
  const selecting = selectedCount > 0;
  return (
    <div className={cx('flex flex-wrap items-center justify-between gap-3 rounded-xl border px-3 py-2.5 sm:px-4', selecting ? 'border-brand-200 bg-brand-50' : 'border-ink-200 bg-surface', className)} role="toolbar" aria-label="Công cụ bảng dữ liệu">
      {selecting ? (
        <div className="flex min-w-0 flex-1 flex-wrap items-center gap-3">
          <p role="status" aria-live="polite" className="text-sm font-bold text-brand-800">Đã chọn {selectedCount}</p>
          <div className="flex flex-wrap gap-2">{selectionActions}</div>
        </div>
      ) : (
        <div className="flex min-w-0 flex-1 flex-wrap items-center gap-3">{children}{total && <p className="text-sm text-ink-600">{total}</p>}</div>
      )}
      {actions && <div className="flex flex-wrap items-center gap-2">{actions}</div>}
    </div>
  );
}
