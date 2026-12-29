import { formatDate, formatDateTime, formatTime } from './format';

/** Renders UTC ISO-8601 as Asia/Ho_Chi_Minh ("18:00, 01/12/2030") inside a machine-readable <time>. */
export default function DateTime({ value, mode = 'datetime', className }) {
  const text = { datetime: formatDateTime, date: formatDate, time: formatTime }[mode](value);
  if (!text) return <span className={className}><span aria-hidden="true">—</span><span className="sr-only">Không có dữ liệu</span></span>;
  return <time dateTime={new Date(value).toISOString()} className={className}>{text}</time>;
}
