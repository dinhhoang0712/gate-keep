import { cloneElement, useEffect, useId, useState } from 'react';
import { cx } from './cx';

/** Supplementary text only (never the sole carrier of required info). Shows on hover and keyboard focus; Esc dismisses. */
export default function Tooltip({ text, children, placement = 'top' }) {
  const id = `tt${useId().replace(/:/g, '')}`;
  const [open, setOpen] = useState(false);
  useEffect(() => {
    if (!open) return undefined;
    const onKey = (e) => { if (e.key === 'Escape') setOpen(false); };
    document.addEventListener('keydown', onKey);
    return () => document.removeEventListener('keydown', onKey);
  }, [open]);
  return (
    <span className="relative inline-flex" onMouseEnter={() => setOpen(true)} onMouseLeave={() => setOpen(false)} onFocus={() => setOpen(true)} onBlur={() => setOpen(false)}>
      {cloneElement(children, { 'aria-describedby': id })}
      <span role="tooltip" id={id} className={cx('pointer-events-none absolute left-1/2 z-40 w-max max-w-64 -translate-x-1/2 rounded-md bg-ink-900 px-2.5 py-1.5 text-xs font-medium text-white shadow-raised transition-opacity duration-100',
        placement === 'top' ? 'bottom-full mb-2' : 'top-full mt-2', open ? 'opacity-100' : 'invisible opacity-0')}>{text}</span>
    </span>
  );
}
