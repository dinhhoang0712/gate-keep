import { cx } from './cx';
import DateTab from './DateTab';
import './StubCard.css';

/**
 * Perforated ticket stub (signature element; use for tickets, hero and check-in only).
 * Props: children = main block, side = stub block (QR / status), muted (cancelled/used look), stackOnMobile (side moves on top below 26rem),
 *  as ('article' default), className, sideClassName. Notches are a CSS mask; the shadow is drop-shadow (box-shadow would be clipped).
 * date (ISO) puts a date tab at the top of the main block.
 * Stub width via style `--xd-sw` if you need to override.
 */
export default function StubCard({ children, side, date, muted = false, stackOnMobile = false, as: Tag = 'article', className, sideClassName, ...rest }) {
  return (
    <Tag className={cx('xd-stub', className)} data-muted={muted || undefined} data-stack={stackOnMobile || undefined} {...rest}>
      <div className="xd-stub-inner">
        <div className="xd-stub-main grid min-w-0 content-start gap-3 p-5 sm:px-6">{date && <DateTab value={date} className="justify-self-start" />}{children}</div>
        <div className={cx('xd-stub-side relative grid place-items-center content-center gap-2 p-4 text-center', sideClassName)}>{side}</div>
      </div>
    </Tag>
  );
}
