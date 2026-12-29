import { useCallback, useMemo, useState } from 'react';
import { Link, useLocation, useMatch, useNavigate } from 'react-router-dom';
import { Alert, Button, Card, EmptyState, Icon, Input, Select } from '../../components/ui';
import { FilterBar, SearchSelect, SegmentedControl } from '../../components/ui/extra';
import { cx } from '../../components/ui/cx';
import DetailSheet from './DetailSheet';
import { useAudit, useAuditFilters, useEventFeed, useListKeys } from './hooks';
import {
  SEV_BAR, activeFilterCount, C, dayHeading, dayKey, describeFilters, FIELD_KEYS, hm, iconOf, isAnchored, isQuiet, isSafeId, isUuid, MAX_WINDOW_DAYS,
  QUICK, RANGES, relTime, ROUTINE_ACTIONS, sentence, severityOf, toLocalYmd,
} from './model';
import { ActorChip, PageError, RawCode, ReasonChip, ResultBadge, RowsSkeleton, Sentence, SeverityMark, TargetChip } from './parts';

const SAVED_KEY = 'gate-keep-audit-saved-filters';
const DENSITY_KEY = 'gate-keep-audit-density';
const PRESETS = [
  { name: 'Cần xem xét hôm nay', query: 'range=today&quick=attention' },
  { name: 'Quét trùng 7 ngày', query: 'range=7d&quick=duplicate' },
  { name: 'Thanh toán lỗi 30 ngày', query: 'range=30d&quick=payfail' },
];
const readSaved = () => { try { return JSON.parse(localStorage.getItem(SAVED_KEY) || '[]').filter((s) => s?.name && s?.query); } catch { return []; } };
const searchRef = { get current() { return document.getElementById('xd-fb-search'); } };

const ACTION_OPTIONS = Object.values(C.actions).map((a) => ({ value: a.action, label: a.label, description: a.action, keywords: `${a.action} ${a.explain}` })).sort((a, b) => a.label.localeCompare(b.label, 'vi'));
const RESOURCE_OPTIONS = [{ value: '', label: 'Mọi đối tượng' }, ...Object.entries(C.resourceTypes).map(([v, l]) => ({ value: v, label: `${l[0].toUpperCase()}${l.slice(1)} (${v})` }))];

function Row({ e, active, density, to, onOpen }) {
  const sev = severityOf(e), quiet = isQuiet(e), compact = density === 'compact';
  const say = sentence(e);
  const text = say.map((s) => s.t).join('');
  const showReason = e.reasonCode && !text.includes(C.reasons[e.reasonCode] || e.reasonCode);
  return (
    <li>
      <Link to={to} data-audit-row data-event-id={e.eventId} aria-current={active ? 'true' : undefined} onClick={onOpen}
        className={cx('relative scroll-mt-28 grid grid-cols-[3.25rem_auto_minmax(0,1fr)] items-start gap-x-3 px-4 py-3 outline-none before:absolute before:inset-y-0 before:left-0 before:w-1 hover:bg-brand-50 focus-visible:bg-brand-50 focus-visible:outline-3 focus-visible:-outline-offset-3 focus-visible:outline-brand-500 sm:grid-cols-[4.5rem_auto_minmax(0,1fr)_auto] sm:px-5',
          SEV_BAR[sev], active && 'bg-brand-50', compact ? 'py-2' : 'py-3', quiet && 'text-ink-700')}>
        <span className="flex flex-col pt-0.5 text-xs leading-tight text-ink-600"><span className="text-sm font-semibold tabular-nums text-ink-900" title={e.occurredAt}>{hm(e.occurredAt)}</span>{!compact && <span>{relTime(e.occurredAt)}</span>}</span>
        <SeverityMark severity={sev} icon={iconOf(e)} size={quiet ? 'sm' : 'md'} />
        <span className="min-w-0">
          <span className={cx('block break-words text-sm leading-snug', quiet ? 'text-ink-800' : 'font-medium text-ink-900')}><Sentence parts={say} /></span>
          {!compact && !quiet && (
            <span className="mt-1.5 flex flex-wrap items-center gap-1.5"><ResultBadge severity={sev} outcome={e.outcome} /><ActorChip e={e} /><TargetChip e={e} />{showReason && <ReasonChip code={e.reasonCode} />}</span>
          )}
          <RawCode action={e.action} className="mt-1 block" />
        </span>
        <Icon name="chevronRight" size={18} className="hidden self-center text-ink-400 sm:block" />
      </Link>
    </li>
  );
}

function SelectField({ label, value, onChange, options, placeholder }) {
  return <Select label={label} value={value || ''} onChange={(e) => onChange(e.target.value)} options={options} placeholder={placeholder} />;
}

function MoreFilters({ q, set }) {
  const outcomes = Object.entries(C.outcomes).map(([value, o]) => ({ value, label: o.label }));
  const domains = Object.entries(C.domains).map(([value, d]) => ({ value, label: d.label }));
  const sources = Object.entries(C.sources).map(([value, label]) => ({ value, label }));
  const [ids, setIds] = useState({ actorId: q.actorId || '', resourceId: q.resourceId || '', scopeEventId: q.scopeEventId || '', correlationId: q.correlationId || '' });
  const commit = (k) => set({ [k]: ids[k].trim() });
  const onKey = (k) => (e) => { if (e.key === 'Enter') { e.preventDefault(); commit(k); } };
  const idField = (k, label, help) => <Input key={k} label={label} help={help} value={ids[k]} onChange={(e) => setIds((s) => ({ ...s, [k]: e.target.value }))} onBlur={() => commit(k)} onKeyDown={onKey(k)} autoComplete="off" spellCheck={false} />;
  return (
    <div className="grid gap-4 rounded-lg border border-ink-200 bg-ink-50 p-4 sm:grid-cols-2 lg:grid-cols-3" role="group" aria-label="Bộ lọc chi tiết">
      <SearchSelect label="Hành động" options={ACTION_OPTIONS} value={q.action || ''} onChange={(v) => set({ action: v })} placeholder="Gõ tên việc, ví dụ “quét trùng”" />
      <SelectField label="Miền" value={q.domain} onChange={(v) => set({ domain: v })} options={domains} placeholder="Mọi miền" />
      <SelectField label="Kết quả" value={q.outcome} onChange={(v) => set({ outcome: v })} options={outcomes} placeholder="Mọi kết quả" />
      <SelectField label="Dịch vụ ghi" value={q.sourceService} onChange={(v) => set({ sourceService: v })} options={sources} placeholder="Mọi dịch vụ" />
      {idField('actorId', 'Người thực hiện (mã)', 'Mã người dùng hoặc thiết bị. API chỉ trả mã, không có tên.')}
      <SelectField label="Loại đối tượng" value={q.resourceType} onChange={(v) => set({ resourceType: v })} options={RESOURCE_OPTIONS.slice(1)} placeholder="Mọi loại" />
      {idField('resourceId', 'Mã đối tượng', q.resourceType ? 'Cần chọn loại đối tượng ở bên cạnh.' : 'Chọn loại đối tượng trước.')}
      {idField('scopeEventId', 'Sự kiện (mã)', 'Mã sự kiện mà bản ghi thuộc về.')}
      {idField('correlationId', 'Mã truy vết (correlation)', 'Gom mọi bản ghi của một yêu cầu.')}
    </div>
  );
}

function SavedFilters({ search, apply }) {
  const [saved, setSaved] = useState(readSaved);
  const [naming, setNaming] = useState(false);
  const [name, setName] = useState('');
  const persist = (list) => { setSaved(list); localStorage.setItem(SAVED_KEY, JSON.stringify(list)); };
  const save = () => {
    const n = name.trim();
    if (!n) return;
    persist([...saved.filter((s) => s.name !== n), { name: n, query: search.replace(/^\?/, '') }].slice(-8));
    setNaming(false); setName('');
  };
  return (
    <div className="flex flex-wrap items-center gap-2" role="group" aria-label="Bộ lọc đã lưu">
      <span className="text-xs font-bold uppercase tracking-[0.08em] text-ink-600">Đã lưu</span>
      {[...PRESETS, ...saved].map((s) => (
        <span key={s.name} className="inline-flex items-center rounded-full border border-dashed border-ink-400 bg-surface">
          <button type="button" onClick={() => apply(s.query)} className="min-h-10 rounded-full px-3 text-sm font-medium text-ink-800 hover:bg-brand-50"><Icon name="star" size={14} className="mr-1.5 inline text-accent-600" />{s.name}</button>
          {saved.includes(s) && <button type="button" aria-label={`Xóa bộ lọc đã lưu ${s.name}`} onClick={() => persist(saved.filter((x) => x !== s))} className="grid min-h-10 min-w-10 place-items-center rounded-full text-ink-600 hover:text-danger-800"><Icon name="x" size={14} /></button>}
        </span>
      ))}
      {naming ? (
        <form onSubmit={(e) => { e.preventDefault(); save(); }} className="flex items-center gap-2">
          <input aria-label="Tên bộ lọc" value={name} onChange={(e) => setName(e.target.value)} maxLength={40} placeholder="Tên bộ lọc" autoFocus className="min-h-10 w-44 rounded-md border-[1.5px] border-ink-300 px-3 text-sm" />
          <Button size="sm" type="submit" disabled={!name.trim()}>Lưu</Button><Button size="sm" variant="ghost" onClick={() => setNaming(false)}>Hủy</Button>
        </form>
      ) : <Button size="sm" variant="ghost" icon="plus" onClick={() => setNaming(true)}>Lưu bộ lọc này</Button>}
    </div>
  );
}

/** Pasting an id: offer what it could mean (the API filters by exact id; there is no free-text search: PROPOSED_API #7). */
function IdSuggestions({ term, go, onClear }) {
  const t = term.trim();
  if (!t) return null;
  const options = [];
  if (isUuid(t)) options.push({ label: 'Mở bản ghi nhật ký có mã này', run: () => go({ open: t }) }, { label: 'Lọc theo người thực hiện (người dùng hoặc thiết bị)', run: () => go({ set: { actorId: t, range: 'all' } }) }, { label: 'Lọc theo sự kiện (scope)', run: () => go({ set: { scopeEventId: t } }) });
  if (isSafeId(t)) options.push({ label: 'Xem cả chuỗi theo mã truy vết (correlation)', run: () => go({ trace: t }) }, { label: 'Lọc theo mã truy vết trong nhật ký', run: () => go({ set: { correlationId: t, range: 'all' } }) });
  if (!options.length) return <p className="text-sm text-ink-600">Không nhận ra mã này. Dán một mã (UUID hoặc mã truy vết). Chưa hỗ trợ tìm theo tên hay email (chưa hỗ trợ).</p>;
  return (
    <div role="group" aria-label="Gợi ý cho mã vừa dán" className="grid gap-1 rounded-lg border border-brand-200 bg-brand-50 p-2">
      <p className="px-2 pt-1 text-xs font-semibold text-brand-800">Bạn muốn làm gì với mã “{t.length > 20 ? `${t.slice(0, 8)}…${t.slice(-4)}` : t}”?</p>
      {options.map((o) => <button key={o.label} type="button" onClick={() => { o.run(); onClear(); }} className="flex min-h-11 items-center justify-between gap-2 rounded-md px-3 text-left text-sm font-semibold text-ink-900 hover:bg-white">{o.label}<Icon name="arrowRight" size={16} /></button>)}
    </div>
  );
}

export default function LogTab() {
  const { q, set, reset } = useAuditFilters();
  const { reportAsOf } = useAudit();
  const navigate = useNavigate();
  const location = useLocation();
  const match = useMatch('/admin/audit/events/:eventId');
  const openId = match?.params.eventId || null;
  const [density, setDensityState] = useState(() => localStorage.getItem(DENSITY_KEY) || 'comfortable');
  const [showMore, setShowMore] = useState(false);
  const [term, setTerm] = useState('');
  const [today] = useState(() => toLocalYmd(Date.now()));
  const setDensity = (d) => { setDensityState(d); localStorage.setItem(DENSITY_KEY, d); };
  const query = useMemo(() => q, [q]);
  const feed = useEventFeed(query, { onAsOf: reportAsOf });
  const search = location.search;
  const detailTo = (id) => ({ pathname: `/admin/audit/events/${id}`, search });
  const closeSheet = useCallback(() => navigate({ pathname: '/admin/audit/events', search }, { replace: true }), [navigate, search]);
  useListKeys({ searchRef });

  const hide = Boolean(q.hide);
  const rows = hide ? feed.items.filter((e) => !ROUTINE_ACTIONS.has(e.action) || e.outcome !== 'SUCCESS') : feed.items;
  const hidden = feed.items.length - rows.length;
  const groups = [];
  rows.forEach((e) => { const k = dayKey(e.occurredAt); const last = groups[groups.length - 1]; if (last?.k === k) last.items.push(e); else groups.push({ k, head: dayHeading(e.occurredAt), items: [e] }); });
  const listItem = openId ? feed.items.find((e) => e.eventId === openId) : null;
  const active = describeFilters(q);
  const fieldsActive = FIELD_KEYS.filter((k) => q[k]).length;
  const range = q.range || '24h';
  const onSearch = useCallback((v) => setTerm(v), []);
  const go = ({ open, set: patch, trace }) => {
    if (open) navigate({ pathname: `/admin/audit/events/${open}`, search });
    else if (trace) navigate(`/admin/audit/trace/${encodeURIComponent(trace)}`);
    else if (patch) set(patch);
  };

  return (
    <div className="grid gap-4">
      <Card padded={false} className="grid gap-4 p-4 sm:p-5">
        <FilterBar search={term} onSearch={onSearch} placeholder="Dán mã người dùng, mã bản ghi hoặc mã truy vết…" searchLabel="Tìm theo mã"
          chips={QUICK.map((c) => ({ id: c.id, label: c.label, active: q.quick === c.id }))} onToggleChip={(id) => set({ quick: q.quick === id ? '' : id })}
          onReset={activeFilterCount(q) || q.range ? () => { setTerm(''); reset(); } : undefined}>
          <Button variant={showMore || fieldsActive ? 'primary' : 'secondary'} icon="filter" onClick={() => setShowMore((v) => !v)} aria-expanded={showMore}>Thêm bộ lọc{fieldsActive ? ` (${fieldsActive})` : ''}</Button>
        </FilterBar>
        <IdSuggestions term={term} go={go} onClear={() => setTerm('')} />
        <div className="flex flex-wrap items-center gap-2" role="group" aria-label="Khoảng thời gian">
          <span className="text-xs font-bold uppercase tracking-[0.08em] text-ink-600">Thời gian</span>
          {RANGES.map((r) => (
            <button key={r.id} type="button" aria-pressed={range === r.id} onClick={() => set({ range: r.id === '24h' ? '' : r.id, ...(r.id !== 'custom' && { from: '', to: '' }) })}
              className={cx('inline-flex min-h-10 items-center gap-1.5 rounded-full border-[1.5px] px-3.5 text-sm font-medium', range === r.id ? 'border-brand-700 bg-brand-700 text-white' : 'border-ink-300 bg-surface text-ink-800 hover:border-brand-400 hover:bg-brand-50')}>
              {range === r.id && <Icon name="check" size={14} strokeWidth={3} />}{r.label}
            </button>
          ))}
          {isAnchored(q) && (
            <button type="button" aria-pressed={range === 'all'} onClick={() => set({ range: range === 'all' ? '' : 'all' })} className={cx('inline-flex min-h-10 items-center rounded-full border-[1.5px] px-3.5 text-sm font-medium', range === 'all' ? 'border-brand-700 bg-brand-700 text-white' : 'border-ink-300 bg-surface text-ink-800 hover:bg-brand-50')}>Mọi thời gian</button>
          )}
        </div>
        {range === 'custom' && (
          <div className="grid max-w-xl gap-3 sm:grid-cols-2">
            <Input type="date" label="Từ ngày" value={q.from || ''} max={today} onChange={(e) => set({ from: e.target.value })} />
            <Input type="date" label="Đến ngày" value={q.to || ''} max={today} onChange={(e) => set({ to: e.target.value })} help={`Tối đa ${MAX_WINDOW_DAYS} ngày; giờ Việt Nam (UTC+7).`} />
          </div>
        )}
        {showMore && <MoreFilters key={`${q.actorId}|${q.resourceId}|${q.scopeEventId}|${q.correlationId}`} q={q} set={set} />}
        <SavedFilters search={search} apply={(qs) => { setTerm(''); navigate({ pathname: '/admin/audit/events', search: `?${qs}` }); }} />
        {active.length > 0 && <p className="text-sm text-ink-700" data-testid="active-filters"><strong className="font-semibold">Đang lọc:</strong> {active.join(' · ')}</p>}
      </Card>

      <div className="flex flex-wrap items-center justify-between gap-3">
        <p className="text-sm text-ink-700" role="status" aria-live="polite" data-testid="log-count">
          {feed.loading ? 'Đang tải…' : feed.error ? '' : `Hiển thị ${rows.length} bản ghi mới nhất${feed.hasMore ? ' (còn nữa)' : ''}${hidden ? ` · đã ẩn ${hidden} việc thường ngày` : ''}`}
        </p>
        <div className="flex flex-wrap items-center gap-3">
          <button type="button" aria-pressed={hide} onClick={() => set({ hide: hide ? '' : '1' })} className={cx('inline-flex min-h-10 items-center gap-1.5 rounded-full border-[1.5px] px-3.5 text-sm font-medium', hide ? 'border-brand-700 bg-brand-700 text-white' : 'border-ink-300 bg-surface text-ink-800 hover:bg-brand-50')}>{hide && <Icon name="check" size={14} strokeWidth={3} />}Ẩn việc thường ngày</button>
          <Link to={{ pathname: '/admin/audit/export', search }} className="inline-flex min-h-10 items-center gap-1.5 text-sm font-semibold text-brand-700 underline-offset-2 hover:underline"><Icon name="copy" size={14} />Xuất theo bộ lọc này</Link>
          <SegmentedControl label="Mật độ hiển thị" size="sm" value={density} onChange={setDensity} options={[{ value: 'comfortable', label: 'Thoải mái' }, { value: 'compact', label: 'Gọn' }]} />
          <p className="hidden text-xs text-ink-600 lg:block"><kbd className="rounded border border-ink-300 px-1">j</kbd> <kbd className="rounded border border-ink-300 px-1">k</kbd> chuyển dòng · <kbd className="rounded border border-ink-300 px-1">Enter</kbd> mở · <kbd className="rounded border border-ink-300 px-1">/</kbd> tìm · <kbd className="rounded border border-ink-300 px-1">Esc</kbd> đóng</p>
        </div>
      </div>

      {feed.error ? <PageError error={feed.error} onRetry={feed.reload} title="Chưa tải được nhật ký" /> : feed.loading && !feed.items.length ? <RowsSkeleton /> : rows.length === 0 ? (
        <EmptyState icon="search" title="Không có bản ghi nào khớp" description={hidden ? `Có ${hidden} việc thường ngày đang bị ẩn.` : 'Thử mở rộng khoảng thời gian hoặc bỏ bớt bộ lọc. Bản ghi mới có thể cần vài giây để xuất hiện.'}
          action={<div className="flex flex-wrap justify-center gap-2">{hidden > 0 && <Button variant="secondary" onClick={() => set({ hide: '' })}>Hiện việc thường ngày</Button>}{range !== '30d' && range !== 'all' && <Button variant="secondary" onClick={() => set({ range: '30d', from: '', to: '' })}>Xem 30 ngày</Button>}<Button variant="ghost" onClick={() => { setTerm(''); reset(); }}>Xóa bộ lọc</Button></div>} />
      ) : (
        <div className="overflow-hidden rounded-xl border border-ink-200 bg-surface shadow-card" aria-busy={feed.loading}>
          {groups.map((g) => (
            <section key={g.k} aria-label={g.head}>
              <h2 className="border-y border-ink-200 bg-ink-100 px-4 py-1.5 text-xs font-bold uppercase tracking-[0.08em] text-ink-700 first:border-t-0 sm:px-5">{g.head}</h2>
              <ul className="divide-y divide-ink-100">{g.items.map((e) => <Row key={e.eventId} e={e} density={density} active={e.eventId === openId} to={detailTo(e.eventId)} />)}</ul>
            </section>
          ))}
          <div className="flex flex-col items-center gap-2 border-t border-ink-200 bg-ink-50 p-4">
            {feed.loadMoreError && <Alert tone="warning" title="Chưa tải thêm được">{feed.loadMoreError.message}</Alert>}
            {feed.hasMore ? <Button variant="secondary" icon="chevronDown" loading={feed.loadingMore} loadingLabel="Đang tải…" onClick={feed.loadMore}>Tải thêm bản ghi cũ hơn</Button>
              : <p className="text-sm text-ink-600">Đã hết bản ghi trong khoảng này. API không trả tổng số, nên chỉ đếm số bản ghi đã tải.</p>}
          </div>
        </div>
      )}
      {openId && <DetailSheet key={openId} eventId={openId} listItem={listItem} onClose={closeSheet} />}
    </div>
  );
}
