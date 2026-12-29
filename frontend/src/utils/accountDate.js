const formatter = new Intl.DateTimeFormat('vi-VN', {
  day: '2-digit', month: '2-digit', year: 'numeric', timeZone: 'Asia/Ho_Chi_Minh',
});

/** ISO 8601 instant from the Admin API -> dd/MM/yyyy (Asia/Ho_Chi_Minh). Missing/invalid -> '—' (never a fabricated date). */
export function formatAccountDate(value) {
  if (!value) return '—';
  const time = new Date(value);
  return Number.isNaN(time.getTime()) ? '—' : formatter.format(time);
}
