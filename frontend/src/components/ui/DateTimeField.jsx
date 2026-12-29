import { CONTROL } from './Input';
import FormField from './FormField';
import { cx } from './cx';
import Icon from './Icon';
import { localPreview } from './extraLogic';

/**
 * Native date/time input with vi-VN presentation. Value is the browser's local string ("YYYY-MM-DDTHH:mm" | "YYYY-MM-DD" | "HH:mm");
 * convert with toLocalInputValue / fromLocalInputValue from extraLogic (Asia/Ho_Chi_Minh <-> ISO UTC).
 * Props: label, value, onChange(value), type ('datetime-local' | 'date' | 'time'), min, max, error, help, required, showTimezone (true), className.
 * Shows a vi-VN preview line ("Thứ Sáu, 10/01/2027 · 18:00") because native pickers follow the browser locale, plus the timezone note.
 */
export default function DateTimeField({ label, value, onChange, type = 'datetime-local', min, max, error, help, required, optional, showTimezone = true, className, ...rest }) {
  const preview = type === 'time' ? '' : localPreview(value, type);
  return (
    <FormField label={label} help={help} error={error} required={required} optional={optional} className={className}>
      {(a11y) => (
        <>
          <input type={type} value={value ?? ''} min={min} max={max} lang="vi-VN" onChange={(e) => onChange?.(e.target.value)} className={cx(CONTROL, 'min-h-11 py-2')} {...a11y} {...rest} />
          {(preview || showTimezone) && (
            <p className="flex flex-wrap items-center gap-x-2 text-sm text-ink-600" aria-live="polite">
              {preview && <span className="font-semibold text-ink-800">{preview}</span>}
              {showTimezone && <span className="inline-flex items-center gap-1"><Icon name="clock" size={14} />Giờ Việt Nam (UTC+7)</span>}
            </p>
          )}
        </>
      )}
    </FormField>
  );
}
