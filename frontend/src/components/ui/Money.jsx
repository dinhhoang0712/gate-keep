import { cx } from './cx';
import { formatMoney } from './format';

/** `display` = Fraunces lining numerals for hero prices/stat values (opt-in; tables stay sans). DEC-M11: `cents` is 1/100 dong from the API. `free` shows "Miễn phí" for 0 (only where the spec says so). */
export default function Money({ cents, free = false, display = false, className }) {
  const text = formatMoney(cents, { freeLabel: free });
  return text ? <span className={cx(display ? 'num-display' : 'tabular-nums', className)}>{text}</span> : <span className={className}><span aria-hidden="true">—</span><span className="sr-only">Không có dữ liệu</span></span>;
}
