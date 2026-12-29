import { useEffect, useRef } from 'react';
import { createPortal } from 'react-dom';
import { Link } from 'react-router-dom';
import { Alert, Badge, Button, Icon, IconButton, Skeleton } from '../../components/ui';
import { CopyField, JsonViewer, KeyValueList } from '../../components/ui/extra';
import { cx } from '../../components/ui/cx';
import { auditService } from '../../services/auditService';
import { useRemote } from './hooks';
import { SEV_BAR, actionMeta, actorName, C, factValue, fieldLabel, formatFact, fullTime, iconOf, outcomeMeta, reasonLabel, relTime, resourceNoun, sentence, severityOf, shortId, sourceLabel, targetName } from './model';
import { PageError, RawCode, ResultBadge, Sentence } from './parts';

// Opening a detail is itself audited by the server (AUDIT_SENSITIVE_READ). React StrictMode runs effects twice in dev, so identical requests
// made within a few seconds share one call; closing and re-opening later reads (and is recorded) again.
const recent = new Map();
function readDetail(eventId, force) {
  const hit = recent.get(eventId);
  if (!force && hit && Date.now() - hit.at < 4000) return hit.promise;
  const promise = auditService.eventDetail(eventId); // no AbortSignal: a shared request must not be cancelled by one of its consumers
  recent.set(eventId, { at: Date.now(), promise });
  promise.catch(() => recent.delete(eventId));
  return promise;
}

const HIDDEN_META = /^(legacy|historical|actor_state|record_id|request_fingerprint)/;
function changeRows(detail) {
  const keys = new Set();
  ['before', 'after'].forEach((p) => Object.keys(detail[p] || {}).forEach((k) => keys.add(k)));
  const same = (a, b) => JSON.stringify(a) === JSON.stringify(b);
  return [...keys].map((k) => {
    const b = detail.before?.[k], a = detail.after?.[k];
    const changed = detail.before && detail.after && b !== undefined && !same(a, b);
    return { k, label: fieldLabel(k), before: b, after: a, changed, hasBefore: Boolean(detail.before) };
  });
}

function Section({ icon, title, children }) {
  return <section className="grid gap-2"><h3 className="flex items-center gap-2 text-xs font-bold uppercase tracking-[0.08em] text-ink-600"><Icon name={icon} size={14} />{title}</h3>{children}</section>;
}

function Body({ detail, onNavigate }) {
  const e = detail;
  const c = actionMeta(e.action);
  const facts = (c?.keyFacts || []).map((f) => ({ f, v: factValue(e, f.path) })).filter(({ v }) => v !== undefined && v !== null);
  const rows = changeRows(e);
  const meta = Object.entries(e.metadata || {}).filter(([k]) => !HIDDEN_META.test(k));
  const factKeys = new Set(facts.map(({ f }) => f.path.split('.').pop()));
  const ticketId = e.metadata?.ticket_id;
  const raw = { eventId: e.eventId, occurredAt: e.occurredAt, sourceService: e.sourceService, domain: e.domain, action: e.action, outcome: e.outcome, reasonCode: e.reasonCode, actor: e.actor, resource: e.resource, scopeEventId: e.scopeEventId, correlationId: e.correlationId, requestId: e.requestId, before: e.before, after: e.after, metadata: e.metadata };
  const people = [
    { label: 'Người thực hiện', value: `${actorName(e)}${e.actor?.roles?.length ? ` (${e.actor.roles.map((r) => C.enums[r] || r).join(', ')})` : ''}` },
    { label: 'Đối tượng', value: `${resourceNoun(e.resource?.type)} ${targetName(e)}`.trim() },
    ...facts.map(({ f, v }) => ({ label: f.label, value: formatFact(f.path, v) })),
    ...(e.scopeEventId ? [{ label: 'Thuộc sự kiện', value: shortId(e.scopeEventId) }] : []),
    { label: 'Dịch vụ ghi', value: sourceLabel(e.sourceService) },
  ];
  return (
    <div className="grid gap-5">
      {c ? <p className="text-sm text-ink-700">{c.explain}</p> : (
        <Alert tone="info" title="Hành động chưa có trong từ điển">{C.fallback.explain} Hãy báo đội phát triển thêm vào từ điển.</Alert>
      )}
      {e.reasonCode && (
        <div className="rounded-lg border border-warning-200 bg-warning-50 px-4 py-3 text-sm text-warning-800"><p className="font-bold">Lý do: {reasonLabel(e.reasonCode)}</p><code className="font-mono text-[0.6875rem] text-ink-600">{e.reasonCode}</code></div>
      )}
      <Section icon="menu" title="Thông tin chính"><KeyValueList columns={2} items={people} /></Section>
      <Section icon="arrowRight" title="Liên quan">
        <div className="grid gap-2">
          {[
            e.correlationId && { to: `/admin/audit/trace/${encodeURIComponent(e.correlationId)}`, label: 'Cả chuỗi xử lý cùng yêu cầu', sub: 'Mở sẽ được ghi lại trong nhật ký' },
            e.resource?.id && e.resource?.type && { to: `/admin/audit/trace?mode=res&type=${encodeURIComponent(e.resource.type)}&id=${encodeURIComponent(e.resource.id)}`, label: `Mọi bản ghi của ${resourceNoun(e.resource.type)} này` },
            e.actor?.id && e.actor.type !== 'UNAUTHENTICATED' && { to: `/admin/audit/trace?mode=actor&id=${encodeURIComponent(e.actor.id)}`, label: `Mọi việc ${actorName(e)} đã làm` },
            e.scopeEventId && { to: `/admin/audit/events?range=30d&scopeEventId=${encodeURIComponent(e.scopeEventId)}`, label: 'Mọi bản ghi của sự kiện này' },
          ].filter(Boolean).map((l) => (
            <Link key={l.to} to={l.to} onClick={onNavigate} className="flex min-h-11 items-center justify-between gap-3 rounded-lg border border-ink-200 px-3.5 py-2 text-sm font-semibold text-ink-900 hover:border-brand-400 hover:bg-brand-50">
              <span>{l.label}{l.sub && <span className="block text-xs font-normal text-ink-600">{l.sub}</span>}</span><Icon name="chevronRight" size={16} />
            </Link>
          ))}
          {ticketId && <p className="text-xs text-ink-600">Vé liên quan {shortId(ticketId)}: API chưa lọc được theo mã vé (chưa hỗ trợ), nên chưa có &ldquo;lịch sử của vé&rdquo;.</p>}
        </div>
      </Section>
      {rows.length > 0 && (
        <Section icon="swap" title="Nội dung thay đổi">
          <div className="overflow-x-auto rounded-lg border border-ink-200">
            <table className="w-full text-left text-sm">
              <thead className="bg-ink-100 text-xs text-ink-700"><tr><th scope="col" className="px-3 py-2">Trường</th><th scope="col" className="px-3 py-2">{rows[0].hasBefore ? 'Trước → Sau' : 'Giá trị'}</th></tr></thead>
              <tbody>
                {rows.map((r) => (
                  <tr key={r.k} className={cx('border-t border-ink-100 align-top', r.changed && 'bg-warning-50')}>
                    <th scope="row" className="px-3 py-2 font-medium text-ink-800">{r.label}</th>
                    <td className="px-3 py-2 break-words text-ink-900">
                      {r.hasBefore && r.changed ? <><span className="text-ink-600 line-through">{r.before === undefined ? '(không có)' : formatFact(r.k, r.before)}</span><span aria-hidden="true"> → </span><span className="sr-only"> đổi thành </span><strong>{formatFact(r.k, r.after)}</strong></> : <strong className="font-semibold">{formatFact(r.k, r.after === undefined ? r.before : r.after)}</strong>}
                      {r.changed && <Badge tone="warning" className="ml-2">Đã đổi</Badge>}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </Section>
      )}
      {meta.length > 0 && (
        <Section icon="info" title="Bổ sung">
          <KeyValueList layout="inline" items={meta.filter(([k]) => !factKeys.has(k)).map(([k, v]) => ({ label: fieldLabel(k), value: formatFact(k, v) }))} />
        </Section>
      )}
      <details className="rounded-lg border border-ink-200 bg-surface">
        <summary className="flex min-h-11 cursor-pointer items-center gap-2 px-3.5 text-sm font-semibold text-ink-900"><Icon name="chevronRight" size={16} />Dữ liệu kỹ thuật (JSON gốc)</summary>
        <div className="grid gap-3 border-t border-ink-100 p-3.5">
          <CopyField label="Mã bản ghi" value={e.eventId} />
          {e.correlationId && <CopyField label="Mã truy vết (correlation)" value={e.correlationId} />}
          {e.requestId && <CopyField label="Mã yêu cầu" value={e.requestId} />}
          <KeyValueList layout="inline" items={[
            { label: 'Dịch vụ nguồn', value: `${e.sourceService} · số thứ tự ${e.sourceSeq ?? '–'}` },
            { label: 'Dấu vân tay', value: e.fingerprint ? `${e.fingerprint.slice(0, 24)}…` : '', mono: true },
            { label: 'Phiên bản / nguồn gốc', value: `${e.schemaVersion || '1.0'} · ${e.origin === 'IMPORTED' ? 'Nhập từ lịch sử' : e.origin || ''}` },
            { label: 'Trung tâm nhận lúc', value: e.ingestedAt ? fullTime(e.ingestedAt) : '' },
          ]} />
          <JsonViewer value={raw} openDepth={1} title="Bản ghi (dữ liệu nhạy cảm đã che)" maxHeight="max-h-72" />
        </div>
      </details>
      <p className="flex items-start gap-2 rounded-lg bg-ink-100 px-3 py-2.5 text-xs text-ink-700"><Icon name="lock" size={14} className="mt-0.5 shrink-0" />Bản ghi chỉ đọc, không sửa hay xóa được. Việc bạn mở chi tiết cũng được ghi lại (AUDIT_SENSITIVE_READ). Thông tin nhạy cảm đã được che; email không có trong nhật ký.</p>
    </div>
  );
}

/**
 * Right-hand detail sheet (480px; full-screen below sm). Non-modal on desktop so the list stays usable. The detail is requested only when this
 * component mounts, i.e. after the user opened a row (never prefetched on hover/focus).
 */
export default function DetailSheet({ eventId, listItem, onClose, onNavigate }) {
  const ref = useRef(null);
  const opener = useRef(typeof document !== 'undefined' ? document.activeElement : null);
  const { data, error, loading, reload } = useRemote(() => readDetail(eventId), [eventId]);
  const d = data || null;
  const view = d || listItem || null;
  const sev = view ? severityOf(view) : 'info';

  useEffect(() => {
    ref.current?.focus();
    const onKey = (ev) => { if (ev.key === 'Escape' && !document.querySelector('[role="dialog"][aria-modal="true"]')) { ev.stopPropagation(); onClose(); } };
    document.addEventListener('keydown', onKey);
    const back = opener.current;
    return () => { document.removeEventListener('keydown', onKey); if (back && document.contains(back)) back.focus?.(); };
  }, [onClose]);

  return createPortal(
    <div className="fixed inset-0 z-40 sm:left-auto sm:w-[30rem]" data-testid="audit-sheet">
      <aside ref={ref} role="dialog" aria-modal="false" aria-label="Chi tiết bản ghi" tabIndex={-1}
        className={cx('relative flex h-full w-full flex-col overflow-hidden bg-surface shadow-overlay outline-none sm:border-l sm:border-ink-200', 'before:absolute before:inset-y-0 before:left-0 before:w-1', SEV_BAR[sev])}>
        <header className="grid gap-2 border-b border-ink-200 px-5 pb-4 pt-4">
          <div className="flex items-start justify-between gap-3">
            <div className="flex flex-wrap items-center gap-2">{view && <ResultBadge severity={sev} outcome={view.outcome} always />}{view && <span className="sr-only">{outcomeMeta(view.outcome).label}</span>}</div>
            <IconButton icon="x" label="Đóng chi tiết (Esc)" onClick={onClose} />
          </div>
          {view ? (
            <>
              <h2 className="font-display text-xl font-bold leading-snug text-ink-950" style={{ fontFamily: 'var(--font-display, inherit)' }}><Sentence parts={sentence(view, d)} /></h2>
              <p className="text-sm text-ink-600">{fullTime(view.occurredAt)} (giờ Việt Nam) · {relTime(view.occurredAt)}</p>
              <p className="flex items-center gap-2 text-xs text-ink-600"><Icon name={iconOf(view)} size={14} /><RawCode action={view.action} /></p>
            </>
          ) : <Skeleton className="h-16 w-full" />}
        </header>
        <div className="min-h-0 flex-1 overflow-y-auto px-5 py-4" aria-busy={loading}>
          {loading && !d && <div role="status" aria-label="Đang tải chi tiết" className="grid gap-3"><Skeleton className="h-4 w-full" /><Skeleton className="h-24 w-full" /><Skeleton className="h-24 w-full" /><p className="text-xs text-ink-600">Đang tải chi tiết. Việc mở chi tiết được ghi lại trong nhật ký.</p></div>}
          {error && (error.status === 404 ? <Alert tone="warning" title="Không tìm thấy bản ghi này">{error.message}</Alert> : <PageError error={error} onRetry={reload} title="Chưa mở được chi tiết" />)}
          {d && <Body detail={d} onNavigate={onNavigate} />}
        </div>
        {error && <div className="border-t border-ink-200 px-5 py-3"><Button variant="secondary" onClick={onClose}>Đóng</Button></div>}
      </aside>
    </div>, document.body);
}
