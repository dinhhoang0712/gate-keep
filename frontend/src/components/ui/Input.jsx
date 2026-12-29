import { forwardRef } from 'react';
import { cx } from './cx';
import FormField from './FormField';
import Icon from './Icon';

export const CONTROL = 'w-full rounded-md border-[1.5px] border-ink-300 bg-surface px-3.5 text-base text-ink-900 placeholder:text-ink-500 transition-[border-color,box-shadow] duration-150 hover:border-ink-400 focus-visible:border-brand-500 focus-visible:outline-none focus-visible:ring-4 focus-visible:ring-brand-100 disabled:cursor-not-allowed disabled:bg-ink-100 disabled:text-ink-500 aria-[invalid=true]:border-danger-600 aria-[invalid=true]:bg-danger-50 aria-[invalid=true]:focus-visible:ring-danger-200 read-only:bg-ink-50';

export const Input = forwardRef(function Input({ label, help, error, required, optional, leadingIcon, className, wrapperClassName, ...rest }, ref) {
  return (
    <FormField label={label} help={help} error={error} required={required} optional={optional} className={wrapperClassName}>
      {(a11y) => (
        <div className="relative">
          {leadingIcon && <Icon name={leadingIcon} size={18} className="pointer-events-none absolute left-3.5 top-1/2 -translate-y-1/2 text-ink-500" />}
          <input ref={ref} className={cx(CONTROL, 'min-h-[2.875rem] py-2', leadingIcon && 'pl-10', className)} {...a11y} {...rest} />
        </div>
      )}
    </FormField>
  );
});

export const Textarea = forwardRef(function Textarea({ label, help, error, required, optional, rows = 4, className, wrapperClassName, ...rest }, ref) {
  return (
    <FormField label={label} help={help} error={error} required={required} optional={optional} className={wrapperClassName}>
      {(a11y) => <textarea ref={ref} rows={rows} className={cx(CONTROL, 'py-2.5 leading-relaxed', className)} {...a11y} {...rest} />}
    </FormField>
  );
});

export const Select = forwardRef(function Select({ label, help, error, required, optional, options = [], placeholder, className, wrapperClassName, children, ...rest }, ref) {
  return (
    <FormField label={label} help={help} error={error} required={required} optional={optional} className={wrapperClassName}>
      {(a11y) => (
        <div className="relative">
          <select ref={ref} className={cx(CONTROL, 'min-h-[2.875rem] appearance-none py-2 pr-10', className)} {...a11y} {...rest}>
            {placeholder && <option value="">{placeholder}</option>}
            {options.map((o) => <option key={o.value} value={o.value} disabled={o.disabled}>{o.label}</option>)}
            {children}
          </select>
          <Icon name="chevronDown" size={18} className="pointer-events-none absolute right-3.5 top-1/2 -translate-y-1/2 text-ink-500" />
        </div>
      )}
    </FormField>
  );
});
