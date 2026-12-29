export const nf = new Intl.NumberFormat('vi-VN');
export const num = (v) => (v === null || v === undefined ? '–' : nf.format(v));
export const pct = (v) => (v === null || v === undefined ? '–' : `${new Intl.NumberFormat('vi-VN', { maximumFractionDigits: 1 }).format(v * 100)}%`);
const TZ = 'Asia/Ho_Chi_Minh';
export const hhmm = (iso) => new Intl.DateTimeFormat('vi-VN', { hour: '2-digit', minute: '2-digit', timeZone: TZ }).format(new Date(iso));
export const dm = (iso) => new Intl.DateTimeFormat('vi-VN', { day: '2-digit', month: '2-digit', timeZone: TZ }).format(new Date(iso));
export const OUTCOME_TONE = { ACCEPTED: ['success', 'check'], DUPLICATE: ['warning', 'alert'] };
