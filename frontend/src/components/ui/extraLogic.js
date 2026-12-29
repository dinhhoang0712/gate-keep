// Pure helpers for the "extra" building blocks. No React; unit-tested in tests/extra.test.mjs.
import { DISPLAY_TIME_ZONE } from './format.js';

// ---- EventCard status -------------------------------------------------------------------------------------------
const DAY = 86400000;
/**
 * Status line for an event card. Inputs are server fields; `now` is injected for determinism.
 * Returns { key, label, tone } with tone in neutral|success|warning|danger|info.
 */
export function eventCardStatus({ status, startsAt, endsAt, salesStartAt, soldOut = false, now = Date.now() } = {}) {
  const t = (v) => { const ms = v ? Date.parse(v) : NaN; return Number.isFinite(ms) ? ms : null; };
  const start = t(startsAt); const end = t(endsAt) ?? start; const salesStart = t(salesStartAt);
  if (status === 'CANCELLED') return { key: 'cancelled', label: 'Đã hủy', tone: 'danger' };
  if (status === 'DRAFT') return { key: 'draft', label: 'Nháp', tone: 'neutral' };
  if (status === 'COMPLETED' || status === 'ENDED' || (end !== null && end < now)) return { key: 'ended', label: 'Đã kết thúc', tone: 'neutral' };
  if (salesStart !== null && salesStart > now) return { key: 'soon', label: 'Sắp mở bán', tone: 'info' };
  if (soldOut) return { key: 'soldout', label: 'Hết vé', tone: 'danger' };
  if (start !== null && start <= now) return { key: 'live', label: 'Đang diễn ra', tone: 'success' };
  if (start !== null) {
    const dayIdx = (ms) => Math.floor((ms + 7 * 3600000) / DAY); // calendar days in Asia/Ho_Chi_Minh
    const days = dayIdx(start) - dayIdx(now);
    return { key: 'days', label: days <= 0 ? 'Diễn ra hôm nay' : `Còn ${days} ngày`, tone: 'success' };
  }
  return { key: 'unknown', label: '', tone: 'neutral' };
}

/** Day / short month / weekday for the date tab, always in Asia/Ho_Chi_Minh. Invalid => null. */
export function dateTabParts(value) {
  const ms = value instanceof Date ? value.getTime() : Date.parse(value);
  if (!Number.isFinite(ms)) return null;
  const f = (o) => new Intl.DateTimeFormat('vi-VN', { timeZone: DISPLAY_TIME_ZONE, ...o }).format(new Date(ms));
  return { day: f({ day: '2-digit' }), month: `THG ${Number(f({ month: 'numeric' }))}`, weekday: f({ weekday: 'long' }), year: f({ year: 'numeric' }) };
}

// ---- Quantity -----------------------------------------------------------------------------------------------------
export function clampQuantity(value, min = 0, max = Infinity) {
  const n = Math.trunc(Number(value));
  if (!Number.isFinite(n)) return min;
  return Math.min(Math.max(n, min), max);
}

// ---- Combobox ------------------------------------------------------------------------------------------------------
/** Lower-case, strip Vietnamese diacritics (đ -> d) so "ha noi" finds "Hà Nội". */
export function foldText(s) {
  return String(s ?? '').normalize('NFD').replace(/[̀-ͯ]/g, '').replace(/đ/g, 'd').replace(/Đ/g, 'd').toLowerCase().trim();
}
export function filterOptions(options, query) {
  const q = foldText(query);
  if (!q) return options;
  return options.filter((o) => foldText(`${o.label} ${o.description ?? ''} ${o.keywords ?? ''}`).includes(q));
}
/** Next enabled index with wrap; dir = 1 | -1; from = -1 means "none active". */
export function nextEnabledIndex(options, from, dir) {
  const n = options.length;
  if (!n) return -1;
  for (let step = 1; step <= n; step += 1) {
    const i = ((from + dir * step) % n + n) % n;
    if (!options[i].disabled) return i;
  }
  return -1;
}
export function edgeEnabledIndex(options, which) {
  return which === 'first' ? nextEnabledIndex(options, -1, 1) : nextEnabledIndex(options, 0, -1);
}

// ---- Radio-group keyboard (SegmentedControl) -----------------------------------------------------------------------
export function roveIndex(key, index, count) {
  if (key === 'ArrowRight' || key === 'ArrowDown') return (index + 1) % count;
  if (key === 'ArrowLeft' || key === 'ArrowUp') return (index - 1 + count) % count;
  if (key === 'Home') return 0;
  if (key === 'End') return count - 1;
  return null;
}

// ---- File validation -----------------------------------------------------------------------------------------------
export const IMAGE_TYPES = ['image/png', 'image/jpeg'];
export function formatBytes(bytes) {
  if (!Number.isFinite(bytes)) return '';
  if (bytes < 1024) return `${bytes} B`;
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(0)} KB`;
  return `${(bytes / 1024 / 1024).toFixed(1).replace('.', ',')} MB`;
}
/** => { ok: true } | { ok: false, code, message } (Vietnamese, says what to do). */
export function validateImageFile(file, { accept = IMAGE_TYPES, maxBytes = 5 * 1024 * 1024 } = {}) {
  if (!file) return { ok: false, code: 'EMPTY', message: 'Chưa chọn tệp nào.' };
  if (!accept.includes(file.type)) {
    const names = accept.map((t) => t.replace('image/', '').toUpperCase().replace('JPEG', 'JPG')).join(', ');
    return { ok: false, code: 'TYPE', message: `Định dạng không được hỗ trợ. Hãy chọn ảnh ${names}.` };
  }
  if (file.size === 0) return { ok: false, code: 'EMPTY', message: 'Tệp trống. Hãy chọn ảnh khác.' };
  if (file.size > maxBytes) return { ok: false, code: 'SIZE', message: `Ảnh nặng ${formatBytes(file.size)}, tối đa ${formatBytes(maxBytes)}. Hãy nén hoặc chọn ảnh nhỏ hơn.` };
  return { ok: true };
}

// ---- Date / time fields ---------------------------------------------------------------------------------------------
const ICT_OFFSET_MIN = 7 * 60;
/** ISO instant -> "YYYY-MM-DDTHH:mm" in Asia/Ho_Chi_Minh for <input type=datetime-local>. */
export function toLocalInputValue(iso) {
  const ms = Date.parse(iso);
  if (!Number.isFinite(ms)) return '';
  const d = new Date(ms + ICT_OFFSET_MIN * 60000);
  return d.toISOString().slice(0, 16);
}
/** "YYYY-MM-DDTHH:mm" read as Vietnam time -> ISO UTC instant (no seconds drift). Invalid => ''. */
export function fromLocalInputValue(local) {
  const m = /^(\d{4})-(\d{2})-(\d{2})T(\d{2}):(\d{2})/.exec(local ?? '');
  if (!m) return '';
  const ms = Date.UTC(+m[1], +m[2] - 1, +m[3], +m[4], +m[5]) - ICT_OFFSET_MIN * 60000;
  return new Date(ms).toISOString();
}
const WEEKDAYS = ['Chủ nhật', 'Thứ Hai', 'Thứ Ba', 'Thứ Tư', 'Thứ Năm', 'Thứ Sáu', 'Thứ Bảy'];
/** "Thứ Sáu, 10/01/2027 · 18:00" from a local input value, in vi-VN regardless of browser locale. */
export function localPreview(local, mode = 'datetime-local') {
  const m = /^(\d{4})-(\d{2})-(\d{2})(?:T(\d{2}):(\d{2}))?$/.exec(local ?? '');
  if (!m) return '';
  const wd = WEEKDAYS[new Date(Date.UTC(+m[1], +m[2] - 1, +m[3])).getUTCDay()];
  const date = `${wd}, ${m[3]}/${m[2]}/${m[1]}`;
  return mode === 'date' || !m[4] ? date : `${date} · ${m[4]}:${m[5]}`;
}

// ---- ConfirmDialog typed confirm ------------------------------------------------------------------------------------
export function matchesTypedConfirm(input, phrase) {
  if (!phrase) return true;
  return String(input ?? '').trim().normalize('NFC').toLowerCase() === String(phrase).trim().normalize('NFC').toLowerCase();
}

// ---- JSON viewer ----------------------------------------------------------------------------------------------------
/** Accepts a value or a JSON string. => { ok, value, error }. Never evaluates anything. */
export function safeParseJson(input) {
  if (typeof input !== 'string') return { ok: true, value: input };
  try { return { ok: true, value: JSON.parse(input) }; } catch (e) { return { ok: false, value: input, error: e instanceof Error ? e.message : 'JSON không hợp lệ' }; }
}
export function jsonKind(v) {
  if (v === null) return 'null';
  if (Array.isArray(v)) return 'array';
  return typeof v;
}
export function jsonSummary(v) {
  if (Array.isArray(v)) return v.length === 0 ? '[]' : `[${v.length} mục]`;
  if (v && typeof v === 'object') { const n = Object.keys(v).length; return n === 0 ? '{}' : `{${n} khóa}`; }
  return '';
}

// ---- Check-in result model --------------------------------------------------------------------------------------------
export const RESULT_KINDS = ['ADMIT', 'PROVISIONAL_ADMIT', 'PROVISIONAL_DENY', 'DENY', 'DUPLICATE'];
const RESULT_COPY = {
  ADMIT: { headline: 'CHO VÀO', tag: 'Máy chủ xác nhận', live: 'assertive' },
  PROVISIONAL_ADMIT: { headline: 'TẠM THỜI: CHO VÀO', tag: 'Tạm thời · trên thiết bị', live: 'polite', note: 'Chưa được máy chủ xác nhận.' },
  PROVISIONAL_DENY: { headline: 'TẠM THỜI: KHÔNG CHO VÀO', tag: 'Tạm thời · trên thiết bị', live: 'polite', note: 'Chưa được máy chủ xác nhận.' },
  DENY: { headline: 'KHÔNG CHO VÀO', tag: 'Máy chủ xác nhận', live: 'assertive' },
  DUPLICATE: { headline: 'VÉ ĐÃ DÙNG', tag: 'Máy chủ xác nhận', live: 'assertive' },
};
/**
 * Single place that decides what the gate may say. Rules:
 *  - `authoritative=false` downgrades ADMIT/DENY to their PROVISIONAL_* form (never admit wording, no check icon, no entry number).
 *  - PROVISIONAL_* are never authoritative regardless of the prop.
 */
export function resolveResult(kind, authoritative = true) {
  let k = RESULT_KINDS.includes(kind) ? kind : 'DENY';
  if (!authoritative) { if (k === 'ADMIT') k = 'PROVISIONAL_ADMIT'; else if (k === 'DENY') k = 'PROVISIONAL_DENY'; }
  const provisional = k.startsWith('PROVISIONAL');
  const copy = { ...RESULT_COPY[k] };
  if (!provisional && !authoritative) copy.tag = 'Tạm thời · trên thiết bị';
  return { kind: k, shape: provisional ? 'provisional' : k === 'ADMIT' ? 'admit' : k === 'DENY' ? 'deny' : 'duplicate', authoritative: authoritative && !provisional, showCheck: k === 'ADMIT', showEntryNo: k === 'ADMIT', ...copy };
}

// ---- Offline banner model ---------------------------------------------------------------------------------------------------
/** => { kind: 'hidden'|'offline'|'syncing'|'synced'|'conflict', tone, icon, text } */
export function bannerModel({ online = true, offlineConfirmed = false, syncState = 'idle', pending = 0, conflicts = 0 } = {}) {
  if (!online) {
    return offlineConfirmed
      ? { kind: 'offline', tone: 'warning', icon: 'wifiOff', text: `Đang ngoại tuyến. Kết quả quét là TẠM THỜI${pending ? `, ${pending} lượt chờ đồng bộ` : ''}.` }
      : { kind: 'hidden' };
  }
  if (syncState === 'syncing') return { kind: 'syncing', tone: 'info', icon: 'refresh', text: `Đang đồng bộ ${pending} lượt quét` };
  if (conflicts > 0) return { kind: 'conflict', tone: 'warning', icon: 'alert', text: `Đã đồng bộ, có ${conflicts} lượt quét cần xem lại` };
  if (syncState === 'synced') return { kind: 'synced', tone: 'success', icon: 'check', text: 'Đã đồng bộ' };
  return { kind: 'hidden' };
}

// ---- Haptic / audio patterns --------------------------------------------------------------------------------------------------
export const HAPTIC_PATTERNS = { admit: [80], provisional: [50, 60, 50], deny: [320], duplicate: [90, 60, 90, 60, 90] };
// [frequencyHz, durationMs, gapMs] per blip
export const AUDIO_PATTERNS = {
  admit: [[880, 90, 0]],
  provisional: [[520, 80, 90], [520, 80, 0]],
  deny: [[180, 320, 0]],
  duplicate: [[440, 70, 80], [440, 70, 80], [440, 70, 0]],
};

// ---- Ticket card states ------------------------------------------------------------------------------------------------
export const TICKET_STATES = {
  ISSUED: { label: 'Hợp lệ', tone: 'success', icon: 'check' },
  USED: { label: 'Đã sử dụng', tone: 'neutral', icon: 'check', note: 'Vé này đã được dùng để vào cổng.' },
  CANCELLED: { label: 'Đã hủy', tone: 'danger', icon: 'ban', note: 'Vé không còn hiệu lực.' },
  TRANSFERRED: { label: 'Đã chuyển nhượng', tone: 'info', icon: 'swap', note: 'Vé đã chuyển cho người khác.' },
  EXPIRED: { label: 'Đã hết hạn', tone: 'neutral', icon: 'clock', note: 'Sự kiện đã kết thúc.' },
  REFUND_PROTECTED: { label: 'Đang xử lý hoàn tiền', tone: 'warning', icon: 'clock', note: 'Mã QR tạm ẩn trong lúc xử lý hoàn tiền.' },
};
