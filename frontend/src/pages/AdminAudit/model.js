// Audit Center domain logic (pure, unit-tested with node --test). Human-readable sentences come from the event catalog
// (docs/design/batch-13/phase-07-audit/event-catalog.json, 58 actions); unknown codes fall back gracefully.
import CATALOG from './eventCatalog.json';

export const C = CATALOG;
export const TZ = 'Asia/Ho_Chi_Minh';
const OFFSET_MS = 7 * 3600 * 1000; // Asia/Ho_Chi_Minh has no DST

/* ------------------------------------------------------------------ icons: catalog icon names -> ui/Icon names */
const ICON_MAP = {
  user: 'user', lock: 'lock', shield: 'shield', x: 'x', calendar: 'calendar', ticket: 'ticket', check: 'check', clock: 'clock', send: 'arrowRight',
  money: 'wallet', refresh: 'refresh', alert: 'alert', scan: 'scan', stop: 'ban', copy: 'copy', wifioff: 'wifiOff', list: 'menu', eye: 'search',
  download: 'arrowRight', gift: 'star', brush: 'edit', bell: 'info', chart: 'sort', settings: 'dot', info: 'info', scroll: 'menu',
};
export const iconName = (name) => ICON_MAP[name] || 'info';

/* ------------------------------------------------------------------ catalog access (graceful for unknown codes) */
export const actionMeta = (action) => C.actions[action] || null;
export const isKnownAction = (action) => Boolean(C.actions[action]);
export const actionLabel = (action) => C.actions[action]?.label || action || 'Không rõ';
export const reasonLabel = (code) => (code ? C.reasons[code] || code : '');
export const outcomeMeta = (outcome) => C.outcomes[outcome] || { label: outcome || 'Không rõ', icon: 'info', explain: '' };
export const resourceNoun = (type) => C.resourceTypes[type] || (type ? String(type).toLowerCase().replace(/_/g, ' ') : 'đối tượng');
export const sourceLabel = (s) => C.sources[s] || s || '';
export const SEVERITY_RANK = { info: 0, notice: 1, warning: 2, critical: 3 };

export function severityOf(e) {
  const meta = actionMeta(e?.action);
  const fromCatalog = meta?.severity?.[e?.outcome];
  if (fromCatalog) return fromCatalog;
  if (e?.outcome === 'DENIED' || e?.outcome === 'FAILURE') return 'warning';
  return meta ? 'info' : C.fallback.severity;
}
export const severityMeta = (s) => C.severity[s] || C.severity.info;
export const iconOf = (e) => iconName(actionMeta(e?.action)?.icon || C.fallback.icon);
/** A routine row = info + success: rendered compact so the eye lands on the abnormal ones. */
export const isQuiet = (e) => severityOf(e) === 'info' && e.outcome === 'SUCCESS';
export const needsAttention = (e) => e.outcome === 'DENIED' || e.outcome === 'FAILURE' || SEVERITY_RANK[severityOf(e)] >= 2;

/** Actions that happen all day long (login, token refresh...). Hidden by the "Ẩn việc thường ngày" chip (client-side, on loaded rows). */
export const ROUTINE_ACTIONS = new Set(['LOGIN', 'TOKEN_REFRESHED', 'EMAIL_VERIFICATION_REQUESTED', 'DEVICE_AUTHENTICATED', 'ADMISSION_IDEMPOTENT_REPLAY', 'AUDIT_SENSITIVE_READ']);

/* ------------------------------------------------------------------ entities (the API returns ids only: no names, no emails) */
export const shortId = (id) => (id ? `…${String(id).slice(-4)}` : '');

export function actorName(e) {
  const t = e?.actor?.type;
  if (t === 'SYSTEM') return 'Hệ thống';
  if (t === 'UNAUTHENTICATED') return 'Người chưa đăng nhập';
  const roles = e?.actor?.roles || [];
  let noun = C.actorTypes[t]?.label || t || 'Người thực hiện';
  if (t === 'USER') noun = roles.includes('ADMIN') ? 'Quản trị viên' : roles.includes('ORGANIZER') ? 'Nhà tổ chức' : 'Người dùng';
  return `${noun} ${shortId(e?.actor?.id)}`.trim();
}
export const targetName = (e) => shortId(e?.resource?.id) || '';
export const targetPhrase = (e) => `${resourceNoun(e?.resource?.type)} ${targetName(e)}`.trim();

/* ------------------------------------------------------------------ value formatting for payload facts */
const nf = new Intl.NumberFormat('vi-VN');
const dtf = (o) => new Intl.DateTimeFormat('vi-VN', { timeZone: TZ, ...o });
export const fmtMoney = (cents) => `${nf.format(Math.round(Number(cents) / 100))} ₫`;
export const fmtNum = (n) => nf.format(n);
export const hm = (iso) => dtf({ hour: '2-digit', minute: '2-digit', hour12: false }).format(new Date(iso));
export const hms = (iso) => dtf({ hour: '2-digit', minute: '2-digit', second: '2-digit', hour12: false }).format(new Date(iso));
export const dmy = (iso) => dtf({ day: '2-digit', month: '2-digit', year: 'numeric' }).format(new Date(iso));
export const dm = (iso) => dtf({ day: '2-digit', month: '2-digit' }).format(new Date(iso));
export const dayKey = (iso) => dtf({ year: 'numeric', month: '2-digit', day: '2-digit' }).format(new Date(iso));
export const fullTime = (iso) => `${hms(iso)} · ${dmy(iso)}`;

export function relTime(iso, now = Date.now()) {
  const s = Math.round((now - new Date(iso).getTime()) / 1000);
  if (Number.isNaN(s)) return '';
  if (s < -60) return 'trong tương lai';
  if (s < 45) return 'vừa xong';
  if (s < 3600) return `${Math.max(1, Math.round(s / 60))} phút trước`;
  if (s < 86400) return `${Math.round(s / 3600)} giờ trước`;
  if (dayKey(now - 86400e3) === dayKey(iso)) return 'hôm qua';
  return `${Math.round(s / 86400)} ngày trước`;
}
export function dayHeading(iso, now = Date.now()) {
  const k = dayKey(iso);
  if (k === dayKey(now)) return `Hôm nay · ${dm(iso)}`;
  if (k === dayKey(now - 86400e3)) return `Hôm qua · ${dm(iso)}`;
  return dmy(iso);
}
export function duration(sec) {
  const s = Math.max(0, Math.round(sec));
  if (s < 60) return `${s} giây`;
  if (s < 3600) return `${Math.floor(s / 60)} phút${s % 60 ? ` ${s % 60} giây` : ''}`;
  const h = Math.floor(s / 3600), m = Math.floor((s % 3600) / 60);
  return `${h} giờ${m ? ` ${m} phút` : ''}`;
}

export function formatFact(path, v) {
  const key = String(path).split('.').pop();
  if (v === null || v === undefined) return '(trống)';
  if (v === '[REDACTED]') return 'Đã che';
  if (typeof v === 'boolean') return v ? 'Có' : 'Không';
  if (/_cents$/.test(key)) return fmtMoney(v);
  if (Array.isArray(v)) return v.map((x) => C.enums[x] || String(x)).join(', ') || '(trống)';
  if (typeof v === 'object') return JSON.stringify(v);
  if (/_at$/.test(key) && typeof v === 'string' && !Number.isNaN(Date.parse(v))) return `${hms(v)} ${dm(v)}`;
  if (/(^|_)(ticket_id|device_id|new_ticket_id|record_id)$/.test(key)) return shortId(v);
  if (/seconds$/.test(key)) return `${v} giây`;
  if (typeof v === 'string') return C.enums[v] || v;
  return typeof v === 'number' ? nf.format(v) : String(v);
}
export const fieldLabel = (k) => C.fields[k] || k;
const PART = { meta: 'metadata', metadata: 'metadata', before: 'before', after: 'after' };
export function factValue(detail, path) {
  const [p, k] = String(path).split('.');
  const part = detail?.[PART[p]];
  return part ? part[k] : undefined;
}

/* ------------------------------------------------------------------ sentences. Returned as segments so React renders text (never HTML). */
function fill(tpl, e, detail) {
  let missing = false;
  const out = [];
  let last = 0;
  const re = /\[\[(.*?)\]\]|\{([a-z_.]+)\}/g;
  let m;
  while ((m = re.exec(tpl))) {
    if (m.index > last) out.push({ t: tpl.slice(last, m.index) });
    if (m[1] !== undefined) {
      const sub = fill(m[1], e, detail);
      if (sub) out.push(...sub);
    } else {
      const key = m[2];
      let v;
      if (key === 'actor') v = actorName(e);
      else if (key === 'target') v = targetName(e);
      else if (key === 'reason') v = reasonLabel(e.reasonCode) || 'không rõ lý do';
      else if (key === 'outcome') v = outcomeMeta(e.outcome).label;
      else if (!detail) missing = true;
      else {
        const raw = factValue(detail, key);
        if (raw === undefined || raw === null || (raw === 0 && /suppressed_count$/.test(key))) missing = true;
        else v = formatFact(key, raw);
      }
      if (v !== undefined) out.push({ t: v, b: true });
    }
    last = m.index + m[0].length;
  }
  if (last < tpl.length) out.push({ t: tpl.slice(last) });
  return missing ? null : out;
}

/** List-level sentences use actor/target/reason only (the list API has no payload). Detail-level sentences add facts. */
export function sentence(e, detail = null) {
  const c = actionMeta(e.action);
  if (!c) {
    return [{ t: actorName(e), b: true }, { t: ` · ${e.action} · ${outcomeMeta(e.outcome).label}${e.reasonCode ? ` — ${reasonLabel(e.reasonCode)}` : ''}` }];
  }
  if (e.outcome !== 'SUCCESS' && c.outcomes.includes('SUCCESS')) {
    const t = c.templateByOutcome?.[e.outcome];
    if (t) {
      const r = fill(t, e, null) || fill(t, e, detail);
      if (r) return r;
    }
    return [{ t: actorName(e), b: true }, { t: ` · ${c.label} ${C.outcomePhrase[e.outcome] || outcomeMeta(e.outcome).label.toLowerCase()}${e.reasonCode ? ` — ${reasonLabel(e.reasonCode)}` : ''}` }];
  }
  if (detail && c.templateDetail) {
    const r = fill(c.templateDetail, e, detail);
    if (r) return r;
  }
  return fill(c.template, e, null) || [{ t: c.label }];
}
export const sentenceText = (e, detail) => sentence(e, detail).map((s) => s.t).join('');

/* ------------------------------------------------------------------ time ranges and filters (URL <-> API) */
export const RANGES = [
  { id: 'today', label: 'Hôm nay' },
  { id: '24h', label: '24 giờ' },
  { id: '7d', label: '7 ngày' },
  { id: '30d', label: '30 ngày' },
  { id: 'custom', label: 'Chọn ngày' },
];
export const MAX_WINDOW_DAYS = 31;
export const DEFAULT_RANGE = '24h';
/** Start of the current day in Asia/Ho_Chi_Minh, as epoch ms. */
export const startOfLocalDay = (now = Date.now()) => Math.floor((now + OFFSET_MS) / 86400000) * 86400000 - OFFSET_MS;
/** `YYYY-MM-DD` (local day) -> epoch ms of its start. */
export const localDayStart = (ymd) => Date.parse(`${ymd}T00:00:00+07:00`);
export const toLocalYmd = (ms) => new Date(ms + OFFSET_MS).toISOString().slice(0, 10);

export function resolveRange(q, now = Date.now()) {
  const range = q.range || DEFAULT_RANGE;
  if (range === 'all') return { from: null, to: null };
  if (range === 'custom') {
    const f = q.from && localDayStart(q.from);
    const t = q.to && localDayStart(q.to) + 86400000;
    if (!f || !t || Number.isNaN(f) || Number.isNaN(t)) return { from: null, to: null, invalid: 'Chọn đủ ngày bắt đầu và ngày kết thúc.' };
    if (t <= f) return { from: null, to: null, invalid: 'Ngày kết thúc phải sau ngày bắt đầu.' };
    if (t - f > MAX_WINDOW_DAYS * 86400000) return { from: null, to: null, invalid: `Khoảng thời gian tối đa ${MAX_WINDOW_DAYS} ngày.` };
    return { from: new Date(f).toISOString(), to: new Date(Math.min(t, now + 60000)).toISOString() };
  }
  const span = { '24h': 86400000, '7d': 7 * 86400000, '30d': 30 * 86400000 }[range];
  const from = range === 'today' ? startOfLocalDay(now) : now - (span || 86400000);
  return { from: new Date(from).toISOString(), to: new Date(now + 60000).toISOString() };
}

/** Quick chips. `streams` = one API query per entry (the API takes one outcome/action per call; PROPOSED_API #7 would make these single calls). */
export const QUICK = [
  { id: 'attention', label: 'Cần xem xét', icon: 'alert', streams: [{ outcome: 'DENIED' }, { outcome: 'FAILURE' }], hint: 'Bị từ chối + thất bại (2 truy vấn gộp lại)' },
  { id: 'failure', label: 'Thất bại', icon: 'alert', streams: [{ outcome: 'FAILURE' }] },
  { id: 'denied', label: 'Bị từ chối', icon: 'ban', streams: [{ outcome: 'DENIED' }] },
  { id: 'duplicate', label: 'Vé quét trùng', icon: 'copy', streams: [{ action: 'ADMISSION_DUPLICATE' }] },
  { id: 'payfail', label: 'Thanh toán lỗi', icon: 'wallet', streams: [{ action: 'PAYMENT_CAPTURED_OR_CONFIRMED', outcome: 'FAILURE' }] },
  { id: 'account', label: 'Tài khoản & đăng nhập', icon: 'user', streams: [{ domain: 'IDENTITY' }] },
  { id: 'roles', label: 'Đổi quyền / khóa tài khoản', icon: 'lock', streams: [{ action: 'ROLE_CHANGED' }, { action: 'ACCOUNT_STATUS_CHANGED' }] },
  { id: 'audit', label: 'Xem / xuất / phát lại audit', icon: 'shield', streams: [{ domain: 'AUDIT' }] },
];
export const QUICK_BY_ID = Object.fromEntries(QUICK.map((q) => [q.id, q]));

export const FIELD_KEYS = ['domain', 'action', 'outcome', 'sourceService', 'actorId', 'resourceType', 'resourceId', 'scopeEventId', 'correlationId'];
export const FILTER_KEYS = ['range', 'from', 'to', 'quick', 'hide', ...FIELD_KEYS];

export function filtersFromParams(params) {
  const q = {};
  FILTER_KEYS.forEach((k) => { const v = params.get(k); if (v) q[k] = v; });
  return q;
}
export const isAnchored = (q) => Boolean(q.actorId || q.resourceId || q.correlationId);
export function activeFilterCount(q) {
  return FIELD_KEYS.filter((k) => q[k]).length + (q.quick ? 1 : 0) + (q.hide ? 1 : 0);
}

/** API streams for a filter: explicit field filters win over the quick chip. */
export function streamsFor(q, now = Date.now()) {
  const range = resolveRange(q, now);
  if (range.invalid) return { error: range.invalid, streams: [] };
  const base = {};
  if (range.from && !(isAnchored(q) && q.range === 'all')) { base.from = range.from; base.to = range.to; }
  FIELD_KEYS.forEach((k) => { if (q[k]) base[k] = q[k]; });
  if (q.resourceId && !q.resourceType) return { error: 'Lọc theo mã đối tượng cần chọn thêm loại đối tượng.', streams: [] };
  const quick = QUICK_BY_ID[q.quick];
  const variants = quick ? quick.streams : [{}];
  const streams = variants.map((v) => ({ ...v, ...base })); // explicit fields override the chip's
  const unique = [...new Map(streams.map((s) => [JSON.stringify(s), s])).values()];
  return { streams: unique, anchored: isAnchored(q) };
}

/** Human sentence describing the active filters ("Đang lọc: ..."). */
export function describeFilters(q) {
  const parts = [];
  const quick = QUICK_BY_ID[q.quick];
  if (quick) parts.push(quick.label);
  if (q.domain) parts.push(`miền ${C.domains[q.domain]?.label || q.domain}`);
  if (q.action) parts.push(actionLabel(q.action));
  if (q.outcome) parts.push(outcomeMeta(q.outcome).label);
  if (q.sourceService) parts.push(sourceLabel(q.sourceService));
  if (q.actorId) parts.push(`người ${shortId(q.actorId)}`);
  if (q.resourceType || q.resourceId) parts.push(`${resourceNoun(q.resourceType)} ${shortId(q.resourceId)}`.trim());
  if (q.scopeEventId) parts.push(`sự kiện ${shortId(q.scopeEventId)}`);
  if (q.correlationId) parts.push(`yêu cầu ${q.correlationId}`);
  if (q.hide) parts.push('ẩn việc thường ngày');
  return parts;
}

/** API params of the export for a filter (the export takes the same filters, a mandatory window, and `format`). */
export function exportParams(q, format, now = Date.now()) {
  const { streams, error } = streamsFor(q, now);
  if (error) return { error };
  if (streams.length !== 1) return { error: 'Bộ lọc nhanh này gộp nhiều truy vấn nên chưa xuất được một lần. Chọn bộ lọc cụ thể hơn (kết quả hoặc hành động).' };
  return { params: { ...streams[0], format } };
}

/* ------------------------------------------------------------------ id detection for the quick search */
const UUID_RE = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
export const isUuid = (s) => UUID_RE.test(String(s).trim());
export const isSafeId = (s) => /^[A-Za-z0-9._:-]{1,64}$/.test(String(s).trim());

/* ------------------------------------------------------------------ merging several API streams (keyset order, newest first) */
const rowKey = (e) => e.eventId;
/** Streams are individually sorted newest-first. Rows older than the oldest row of any stream that still has more pages may be missing, so hold them back. */
export function mergeStreams(states) {
  const all = new Map();
  states.forEach((s) => s.items.forEach((e) => all.set(rowKey(e), e)));
  const sorted = [...all.values()].sort((a, b) => (a.occurredAt < b.occurredAt ? 1 : a.occurredAt > b.occurredAt ? -1 : a.eventId < b.eventId ? 1 : -1));
  const open = states.filter((s) => s.cursor && s.items.length);
  const floor = open.length ? open.map((s) => s.items[s.items.length - 1].occurredAt).reduce((a, b) => (a > b ? a : b)) : null;
  const visible = floor ? sorted.filter((e) => e.occurredAt >= floor) : sorted;
  return { visible, held: sorted.length - visible.length, hasMore: states.some((s) => s.cursor) };
}

/* ------------------------------------------------------------------ overview aggregation */
export function aggregate(items, { from, to }) {
  const byOutcome = {}, byAction = {}, byActor = {};
  items.forEach((e) => {
    byOutcome[e.outcome] = (byOutcome[e.outcome] || 0) + 1;
    byAction[e.action] = (byAction[e.action] || 0) + 1;
    const a = `${e.actor?.type}|${e.actor?.id || ''}`;
    byActor[a] = byActor[a] || { n: 0, e };
    byActor[a].n += 1;
  });
  const topActions = Object.entries(byAction).sort((a, b) => b[1] - a[1]).slice(0, 7).map(([action, n]) => ({ action, n }));
  const topActors = Object.values(byActor).filter((x) => x.e.actor?.type !== 'UNAUTHENTICATED' || x.e.actor.id).sort((a, b) => b.n - a.n).slice(0, 5)
    .map((x) => ({ name: actorName(x.e), type: x.e.actor?.type, id: x.e.actor?.id, n: x.n }));
  const t0 = from ?? Math.min(...items.map((e) => Date.parse(e.occurredAt)));
  const t1 = to ?? Math.max(...items.map((e) => Date.parse(e.occurredAt)));
  const hourly = t1 - t0 <= 2 * 86400000 + 3600000;
  const step = hourly ? 3600000 : 86400000;
  const snap = (ms) => (hourly ? Math.floor(ms / step) * step : startOfLocalDay(ms));
  const buckets = new Map();
  for (let t = snap(t0); t <= snap(t1); t += step) buckets.set(t, { t, SUCCESS: 0, FAILURE: 0, DENIED: 0, OBSERVED: 0 });
  items.forEach((e) => {
    const b = buckets.get(snap(Date.parse(e.occurredAt)));
    if (b) b[e.outcome] = (b[e.outcome] || 0) + 1;
  });
  const series = [...buckets.values()].map((b) => ({ ...b, label: hourly ? `${hm(b.t)}` : dm(b.t), full: hourly ? `${hm(b.t)} ${dm(b.t)}` : dmy(b.t), total: b.SUCCESS + b.FAILURE + b.DENIED + b.OBSERVED }));
  return { total: items.length, byOutcome, topActions, topActors, series, hourly };
}

/* ------------------------------------------------------------------ trace storytelling */
export function traceSummary(items) {
  const sorted = [...items].sort((a, b) => (a.occurredAt < b.occurredAt ? -1 : a.occurredAt > b.occurredAt ? 1 : 0));
  if (!sorted.length) return null;
  const t0 = Date.parse(sorted[0].occurredAt), t1 = Date.parse(sorted[sorted.length - 1].occurredAt);
  const services = [...new Set(sorted.map((e) => e.sourceService))];
  const top = sorted.reduce((m, e) => Math.max(m, SEVERITY_RANK[severityOf(e)] ?? 0), 0);
  const topSeverity = Object.keys(SEVERITY_RANK).find((k) => SEVERITY_RANK[k] === top);
  const failIdx = sorted.findIndex((e) => e.outcome === 'FAILURE' || e.outcome === 'DENIED');
  let story = null;
  if (failIdx >= 0) {
    const f = sorted[failIdx], next = sorted[failIdx + 1];
    story = { point: sentenceText(f), reason: f.reasonCode ? reasonLabel(f.reasonCode) : null, after: next ? sentenceText(next) : null, eventId: f.eventId };
  }
  return { sorted, count: sorted.length, services, seconds: Math.round((t1 - t0) / 1000), topSeverity, story, t0, t1 };
}

/* ------------------------------------------------------------------ errors */
const STATUS_TEXT = {
  401: 'Phiên đăng nhập đã hết hạn. Hãy đăng nhập lại.',
  403: 'Chỉ quản trị viên đang hoạt động mới được dùng Trung tâm audit.',
  423: 'Tài khoản của bạn đang bị khóa, nên không thể dùng Trung tâm audit.',
  429: 'Bạn thao tác quá nhanh. Hãy thử lại sau ít phút.',
  502: 'Dịch vụ audit chưa phản hồi. Hãy thử lại sau.',
  503: 'Dịch vụ audit tạm thời không khả dụng. Hãy thử lại sau.',
  504: 'Dịch vụ audit phản hồi quá chậm. Hãy thử lại sau.',
};
/** Maps an axios/fetch failure to { status, code, message, kind }. `kind` drives the page-level state (denied / locked / expired / network / error). */
export function auditError(error) {
  const status = error?.response?.status ?? error?.status ?? null;
  const data = error?.response?.data || error?.data || {};
  const code = (typeof data.code === 'string' && data.code) || (typeof data.error === 'string' && data.error) || null;
  const serverMessage = typeof data.message === 'string' ? data.message : '';
  let message = (code && C.apiErrors[code]) || STATUS_TEXT[status] || '';
  if (!message) {
    if (!status) message = 'Không kết nối được máy chủ. Kiểm tra mạng rồi thử lại.';
    else message = /[À-ỹ]/.test(serverMessage) ? serverMessage : 'Đã có lỗi xảy ra. Hãy thử lại sau.';
  }
  const kind = status === 401 ? 'expired' : status === 423 ? 'locked' : status === 403 || code === 'FORBIDDEN' ? 'denied' : !status ? 'network' : 'error';
  return { status, code, message, kind, serverMessage };
}

/* ------------------------------------------------------------------ shared presentation maps and small helpers */
export const SEV_BAR = { info: 'before:bg-transparent', notice: 'before:bg-info-600', warning: 'before:bg-warning-600', critical: 'before:bg-danger-600' };
export const SEV_MARK = { info: 'bg-ink-100 text-ink-700', notice: 'bg-info-50 text-info-800', warning: 'bg-warning-50 text-warning-800', critical: 'bg-danger-50 text-danger-800' };
export const resultMeta = (code) => C.replayResults[code] || { label: code, icon: 'info', tone: 'neutral' };
/** Items that need an administrator's attention: open ingestion failures + open reconciliation discrepancies (both exact, from /reconciliation/status). */
export function attentionOf(status) {
  if (!status) return null;
  const open = (status.asOf?.sources || []).reduce((n, s) => n + Object.values(s.openItemsByKind || {}).reduce((a, b) => a + Number(b), 0), 0);
  const failures = Number(status.openIngestionFailures || 0);
  return { failures, items: open, total: failures + open };
}
