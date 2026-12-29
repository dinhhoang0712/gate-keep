import { useId } from 'react';
import { cx } from './cx';
import Icon from './Icon';

/**
 * Label + help + error wrapper. Children is a function receiving the a11y props to spread on the control:
 * ({ id, 'aria-describedby', 'aria-invalid', required }) => <input .../>
 * Errors are text with an icon (never colour only) and announced via role="alert".
 */
export default function FormField({ label, help, error, required, optional, className, children, labelHidden }) {
  const uid = useId();
  const id = `f${uid.replace(/:/g, '')}`;
  const helpId = help ? `${id}-help` : undefined;
  const errorId = error ? `${id}-err` : undefined;
  const describedBy = [helpId, errorId].filter(Boolean).join(' ') || undefined;
  return (
    <div className={cx('flex flex-col gap-1.5', className)}>
      <label htmlFor={id} className={cx('text-sm font-semibold text-ink-800', labelHidden && 'sr-only')}>
        {label}
        {required && <span className="text-danger-600" aria-hidden="true"> *</span>}
        {optional && <span className="font-normal text-ink-500"> (không bắt buộc)</span>}
      </label>
      {children({ id, 'aria-describedby': describedBy, 'aria-invalid': error ? true : undefined, required: required || undefined })}
      {help && <p id={helpId} className="text-sm text-ink-500">{help}</p>}
      {error && <p id={errorId} role="alert" className="flex items-start gap-1.5 text-sm font-medium text-danger-800"><Icon name="alert" size={16} className="mt-1" /><span>{error}</span></p>}
    </div>
  );
}
