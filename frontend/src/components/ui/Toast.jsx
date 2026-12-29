import { useCallback, useMemo, useState } from 'react';
import { ToastContext } from './toast-context';
import { cx } from './cx';
import Icon from './Icon';
import { IconButton } from './Button';

const TONE = {
  success: ['border-success-200 bg-success-50 text-success-800', 'check'],
  info: ['border-info-200 bg-info-50 text-info-800', 'info'],
  warning: ['border-warning-200 bg-warning-50 text-warning-800', 'alert'],
  danger: ['border-danger-200 bg-danger-50 text-danger-800', 'x'],
};
const MIN_MS = 6000; // phase-03: toasts persist >= 6s. Errors that need action belong in an inline Alert, not a toast.

export function ToastProvider({ children }) {
  const [items, setItems] = useState([]);
  const [timers] = useState(() => new Map());
  const dismiss = useCallback((id) => { clearTimeout(timers.get(id)); timers.delete(id); setItems((l) => l.filter((t) => t.id !== id)); }, [timers]);
  const push = useCallback(({ tone = 'info', title, description, duration = MIN_MS }) => {
    const id = `${Date.now()}-${Math.random().toString(36).slice(2)}`;
    setItems((l) => [...l.slice(-3), { id, tone, title, description }]);
    timers.set(id, setTimeout(() => dismiss(id), Math.max(duration, MIN_MS)));
    return id;
  }, [dismiss, timers]);
  const value = useMemo(() => Object.assign((options) => push(options), { dismiss }), [push, dismiss]);
  return (
    <ToastContext.Provider value={value}>
      {children}
      <div role="status" aria-live="polite" aria-atomic="false" className="pointer-events-none fixed inset-x-0 bottom-0 z-[60] flex flex-col items-center gap-2 p-4 sm:items-end">
        {items.map((t) => (
          <div key={t.id} className={cx('pointer-events-auto flex w-full max-w-sm animate-pop items-start gap-3 rounded-lg border p-3.5 shadow-raised', TONE[t.tone][0])}>
            <Icon name={TONE[t.tone][1]} size={20} className="mt-0.5" />
            <div className="min-w-0 flex-1"><p className="font-semibold">{t.title}</p>{t.description && <p className="text-sm">{t.description}</p>}</div>
            <IconButton icon="x" label="Đóng thông báo" size="sm" onClick={() => dismiss(t.id)} />
          </div>
        ))}
      </div>
    </ToastContext.Provider>
  );
}
