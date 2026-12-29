import { useState } from 'react';
import { cx } from './cx';
import Icon from './Icon';
import useCopyToClipboard from '../../hooks/useCopyToClipboard';
import { jsonKind, jsonSummary, safeParseJson } from './extraLogic';

const MAX_STR = 240;
const VALUE_CLS = { string: 'text-success-800', number: 'text-info-800', boolean: 'text-warning-800', null: 'text-ink-600 italic' };

function Leaf({ v }) {
  const [more, setMore] = useState(false);
  const kind = jsonKind(v);
  if (kind === 'string') {
    const long = v.length > MAX_STR;
    return <span className={cx(VALUE_CLS.string, 'break-all')}>&quot;{long && !more ? v.slice(0, MAX_STR) : v}&quot;{long && <button type="button" onClick={() => setMore(!more)} className="ml-1.5 text-xs font-semibold text-brand-700 underline focus-visible:outline-3 focus-visible:outline-brand-500">{more ? 'Thu gọn' : `Hiện thêm (${v.length} ký tự)`}</button>}</span>;
  }
  return <span className={VALUE_CLS[kind] ?? ''}>{String(v)}</span>;
}

function Node({ name, value, depth, openDepth }) {
  const kind = jsonKind(value);
  const container = kind === 'object' || kind === 'array';
  const [open, setOpen] = useState(depth < openDepth);
  const isOpen = open;
  const keys = container ? (kind === 'array' ? value.map((_, i) => i) : Object.keys(value)) : [];
  return (
    <li className="min-w-0">
      <div className="flex min-w-0 flex-wrap items-baseline gap-x-1.5 py-0.5">
        {container && keys.length > 0
          ? <button type="button" aria-expanded={isOpen} onClick={() => setOpen(!isOpen)} className="-ml-1 inline-flex items-center gap-0.5 rounded px-1 text-left hover:bg-ink-100 focus-visible:outline-3 focus-visible:outline-brand-500"><Icon name="chevronRight" size={14} className={cx('transition-transform motion-reduce:transition-none', isOpen && 'rotate-90')} /><span className="sr-only">{isOpen ? 'Thu gọn' : 'Mở rộng'} </span>{name !== undefined && <span className="font-semibold text-brand-800">{String(name)}:</span>}</button>
          : name !== undefined && <span className="font-semibold text-brand-800">{String(name)}:</span>}
        {container ? <span className="text-ink-600">{jsonSummary(value)}</span> : <Leaf v={value} />}
      </div>
      {container && isOpen && keys.length > 0 && (
        <ul className="ml-2 border-l border-dashed border-ink-300 pl-3">{keys.map((k) => <Node key={k} name={k} value={value[k]} depth={depth + 1} openDepth={openDepth} />)}</ul>
      )}
    </li>
  );
}

/**
 * Read-only collapsible JSON (audit payloads). Props: value (object OR JSON string), openDepth (1), title, className, maxHeight (rem class).
 * Redacts nothing and never executes or injects anything: every string is rendered as a text node. Invalid JSON string => shown raw with a notice.
 * Has Mở rộng tất cả / Thu gọn tất cả and Sao chép JSON.
 */
export default function JsonViewer({ value, openDepth = 1, title = 'Dữ liệu JSON', className, maxHeight = 'max-h-96' }) {
  const parsed = safeParseJson(value);
  const [ctl, setCtl] = useState({ depth: openDepth, v: 0 }); // changing v remounts the tree with the new default depth
  const { copy, status } = useCopyToClipboard();
  const raw = parsed.ok ? JSON.stringify(parsed.value, null, 2) : String(parsed.value);
  return (
    <section aria-label={title} className={cx('min-w-0 rounded-xl border border-ink-200 bg-ink-50', className)}>
      <div className="flex flex-wrap items-center justify-between gap-2 border-b border-ink-200 px-3 py-2">
        <p className="text-xs font-bold uppercase tracking-[0.08em] text-ink-600">{title}</p>
        <div className="flex gap-1">
          {parsed.ok && typeof parsed.value === 'object' && parsed.value !== null && (
            <>
              <button type="button" onClick={() => setCtl((c) => ({ depth: 99, v: c.v + 1 }))} className="min-h-8 rounded px-2 text-xs font-semibold text-brand-700 hover:bg-ink-100 focus-visible:outline-3 focus-visible:outline-brand-500">Mở rộng tất cả</button>
              <button type="button" onClick={() => setCtl((c) => ({ depth: 0, v: c.v + 1 }))} className="min-h-8 rounded px-2 text-xs font-semibold text-brand-700 hover:bg-ink-100 focus-visible:outline-3 focus-visible:outline-brand-500">Thu gọn tất cả</button>
            </>
          )}
          <button type="button" onClick={() => copy(raw)} className="inline-flex min-h-8 items-center gap-1 rounded px-2 text-xs font-semibold text-brand-700 hover:bg-ink-100 focus-visible:outline-3 focus-visible:outline-brand-500"><Icon name={status === 'copied' ? 'check' : 'copy'} size={14} />{status === 'copied' ? 'Đã sao chép' : 'Sao chép JSON'}</button>
        </div>
      </div>
      {!parsed.ok && <p role="status" className="flex items-center gap-1.5 border-b border-warning-200 bg-warning-50 px-3 py-2 text-xs font-medium text-warning-800"><Icon name="alert" size={14} />Không đọc được JSON, hiển thị nguyên văn.</p>}
      <div className={cx('overflow-auto p-3 font-mono text-[0.8125rem] leading-5', maxHeight)}>
        {parsed.ok ? <ul><Node key={ctl.v} value={parsed.value} depth={0} openDepth={ctl.depth} /></ul> : <pre className="whitespace-pre-wrap break-all">{raw}</pre>}
      </div>
    </section>
  );
}
