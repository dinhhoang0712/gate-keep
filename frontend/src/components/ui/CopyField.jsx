import { useId, useRef } from 'react';
import { cx } from './cx';
import Icon from './Icon';
import useCopyToClipboard from '../../hooks/useCopyToClipboard';

/**
 * Read-only value + copy button. Props: label, value, mono (default true), help, className.
 * Success: button becomes check + "Đã sao chép" for 2s and a polite live region says so. Failure: message appears, the text is selected so it can be copied by hand.
 */
export default function CopyField({ label, value, mono = true, help, className }) {
  const id = useId().replace(/:/g, '');
  const input = useRef(null);
  const { copy, status } = useCopyToClipboard({ announce: false });
  const onCopy = async () => { const ok = await copy(value); if (!ok) input.current?.select(); };
  return (
    <div className={cx('flex flex-col gap-1.5', className)}>
      <label htmlFor={id} className="text-sm font-semibold text-ink-800">{label}</label>
      <div className="flex gap-2">
        <input ref={input} id={id} readOnly value={value ?? ''} onFocus={(e) => e.target.select()} aria-describedby={help ? `${id}h` : undefined}
          className={cx('min-h-11 min-w-0 flex-1 rounded-lg border border-ink-400 bg-ink-50 px-3 text-sm text-ink-900 focus-visible:border-brand-600 focus-visible:outline-3 focus-visible:outline-brand-500', mono && 'font-mono text-[0.8125rem]')} />
        <button type="button" onClick={onCopy}
          className={cx('inline-flex min-h-11 shrink-0 items-center gap-2 rounded-lg border px-3.5 text-sm font-semibold transition-colors focus-visible:outline-3 focus-visible:outline-offset-2 focus-visible:outline-brand-500',
            status === 'copied' ? 'border-success-200 bg-success-50 text-success-800' : 'border-ink-300 bg-surface text-ink-800 hover:bg-ink-50')}>
          <Icon name={status === 'copied' ? 'check' : 'copy'} size={16} />{status === 'copied' ? 'Đã sao chép' : 'Sao chép'}
        </button>
      </div>
      {help && <p id={`${id}h`} className="text-sm text-ink-500">{help}</p>}
      <p role="status" aria-live="polite" className={cx(status === 'error' ? 'flex items-center gap-1.5 text-sm font-medium text-danger-800' : 'sr-only')}>
        {status === 'copied' && 'Đã sao chép'}{status === 'error' && 'Không thể sao chép. Hãy chọn và sao chép thủ công.'}
      </p>
    </div>
  );
}
