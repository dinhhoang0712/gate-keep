import { cx } from './cx';
import Icon from './Icon';

function pageWindow(page, pages) {
  const set = new Set([1, pages, page, page - 1, page + 1].filter((p) => p >= 1 && p <= pages));
  const sorted = [...set].sort((a, b) => a - b);
  const out = [];
  sorted.forEach((p, i) => { if (i && p - sorted[i - 1] > 1) out.push('gap'); out.push(p); });
  return out;
}

/** 1-based page. Shows "‹from›–‹to› / ‹total›" per phase-03 DataTable rule. */
export default function Pagination({ page, pageSize, total, onPageChange, label = 'Phân trang' }) {
  const pages = Math.max(1, Math.ceil(total / pageSize));
  const from = total === 0 ? 0 : (page - 1) * pageSize + 1;
  const to = Math.min(total, page * pageSize);
  const btn = 'inline-flex min-h-11 min-w-11 items-center justify-center rounded-md border-[1.5px] px-3 text-sm font-semibold tabular-nums transition-colors disabled:cursor-not-allowed disabled:border-ink-200 disabled:bg-ink-100 disabled:text-ink-500';
  return (
    <nav aria-label={label} className="flex flex-wrap items-center justify-between gap-3">
      <p className="text-sm text-ink-600" aria-live="polite">{from}–{to} / {total}</p>
      <ul className="flex items-center gap-1">
        <li><button type="button" className={cx(btn, 'border-ink-300 bg-surface hover:bg-ink-50')} disabled={page <= 1} onClick={() => onPageChange(page - 1)} aria-label="Trang trước"><Icon name="chevronLeft" size={18} /></button></li>
        {pageWindow(page, pages).map((p, i) => p === 'gap'
          ? <li key={`g${i}`} aria-hidden="true" className="px-1 text-ink-500">…</li>
          : <li key={p}><button type="button" aria-label={`Trang ${p}`} aria-current={p === page ? 'page' : undefined} onClick={() => onPageChange(p)}
            className={cx(btn, p === page ? 'border-brand-600 bg-brand-600 text-white shadow-[0_1px_0_rgb(255_255_255/0.18)_inset]' : 'border-ink-300 bg-surface hover:bg-ink-50')}>{p}</button></li>)}
        <li><button type="button" className={cx(btn, 'border-ink-300 bg-surface hover:bg-ink-50')} disabled={page >= pages} onClick={() => onPageChange(page + 1)} aria-label="Trang sau"><Icon name="chevronRight" size={18} /></button></li>
      </ul>
    </nav>
  );
}
