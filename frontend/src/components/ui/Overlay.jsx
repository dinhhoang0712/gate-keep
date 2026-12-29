import { useEffect, useId, useRef } from 'react';
import { createPortal } from 'react-dom';
import { cx } from './cx';
import { IconButton } from './Button';

const FOCUSABLE = 'a[href],button:not([disabled]),input:not([disabled]):not([type="hidden"]),select:not([disabled]),textarea:not([disabled]),[tabindex]:not([tabindex="-1"])';
let openCount = 0;

/** Shared dialog behaviour: focus trap, Esc, scroll lock, focus restore, background click. */
function useDialog({ open, onClose, dismissible, panelRef }) {
  const onCloseRef = useRef(onClose);
  useEffect(() => { onCloseRef.current = onClose; });
  useEffect(() => {
    if (!open) return undefined;
    const opener = document.activeElement;
    const panel = panelRef.current;
    openCount += 1;
    document.body.style.overflow = 'hidden';
    const first = panel?.querySelector('[data-autofocus]') ?? panel?.querySelector(FOCUSABLE) ?? panel;
    first?.focus();
    const onKey = (e) => {
      if (e.key === 'Escape' && dismissible) { e.stopPropagation(); onCloseRef.current?.(); return; }
      if (e.key !== 'Tab' || !panel) return;
      const items = [...panel.querySelectorAll(FOCUSABLE)].filter((el) => el.offsetParent !== null || el === document.activeElement);
      if (!items.length) { e.preventDefault(); panel.focus(); return; }
      const [head, tail] = [items[0], items[items.length - 1]];
      if (e.shiftKey && (document.activeElement === head || !panel.contains(document.activeElement))) { e.preventDefault(); tail.focus(); }
      else if (!e.shiftKey && (document.activeElement === tail || !panel.contains(document.activeElement))) { e.preventDefault(); head.focus(); }
    };
    document.addEventListener('keydown', onKey, true);
    return () => {
      document.removeEventListener('keydown', onKey, true);
      openCount -= 1;
      if (openCount === 0) document.body.style.overflow = '';
      if (opener instanceof HTMLElement && document.contains(opener)) opener.focus();
    };
  }, [open, dismissible, panelRef]);
}

function Dialog({ open, onClose, title, description, children, footer, dismissible = true, side, size = 'md', labelledByHidden }) {
  const panelRef = useRef(null);
  const uid = useId().replace(/:/g, '');
  useDialog({ open, onClose, dismissible, panelRef });
  if (!open) return null;
  const titleId = `dt${uid}`;
  const descId = description ? `dd${uid}` : undefined;
  const widths = { sm: 'sm:max-w-sm', md: 'sm:max-w-lg', lg: 'sm:max-w-2xl' };
  return createPortal(
    <div className={cx('fixed inset-0 z-50 flex animate-fade-in bg-overlay', side ? (side === 'right' ? 'justify-end' : 'justify-start') : 'items-end justify-center sm:items-center sm:p-4')}
      onMouseDown={(e) => { if (dismissible && e.target === e.currentTarget) onClose?.(); }}>
      <div ref={panelRef} role="dialog" aria-modal="true" aria-labelledby={titleId} aria-describedby={descId} tabIndex={-1}
        className={cx('flex max-h-full flex-col bg-surface shadow-overlay outline-none',
          side ? cx('h-full w-[min(22rem,100vw)] sm:w-96', side === 'right' ? 'animate-slide-in-right' : 'animate-slide-in-left')
            : cx('w-full animate-pop rounded-t-2xl sm:rounded-2xl', widths[size]))}>
        <div className="flex items-start justify-between gap-3 border-b border-ink-200 px-5 py-4">
          <div className="min-w-0"><h2 id={titleId} className={cx('text-xl font-[650] text-ink-950', labelledByHidden && 'sr-only')}>{title}</h2>
            {description && <p id={descId} className="mt-1 text-sm text-ink-600">{description}</p>}</div>
          {dismissible && <IconButton icon="x" label="Đóng" size="sm" onClick={onClose} />}
        </div>
        <div className="min-h-0 flex-1 overflow-y-auto px-5 py-4">{children}</div>
        {footer && <div className="flex flex-wrap justify-end gap-2 border-t border-ink-200 bg-ink-50 px-5 py-3 sm:rounded-b-2xl">{footer}</div>}
      </div>
    </div>, document.body);
}

/** Centered dialog (bottom sheet below sm). State the consequence in `description` for destructive actions. */
export function Modal(props) { return <Dialog {...props} />; }
/** Side panel (nav drawer on mobile, detail panel on desktop). */
export function Drawer({ side = 'right', ...props }) { return <Dialog side={side} {...props} />; }
