import { forwardRef, useId } from 'react';
import { cx } from './cx';

// Selected rows get the paper-teal card look (2px brand border); disabled rows use a dashed ink border.
const ROW = 'flex min-h-11 cursor-pointer items-start gap-3 rounded-md border-2 border-transparent px-2 py-2 transition-colors hover:bg-ink-50 has-[:checked]:border-brand-500 has-[:checked]:bg-brand-50 has-[:disabled]:cursor-not-allowed has-[:disabled]:border-dashed has-[:disabled]:border-ink-300 has-[:disabled]:bg-transparent has-[:disabled]:text-ink-500';
const BOX = 'mt-0.5 size-5 shrink-0 cursor-pointer accent-brand-600 disabled:cursor-not-allowed';

export const Checkbox = forwardRef(function Checkbox({ label, help, className, ...rest }, ref) {
  const id = `c${useId().replace(/:/g, '')}`;
  return (
    <div className={className}>
      <label className={ROW} htmlFor={id}>
        <input ref={ref} id={id} type="checkbox" className={cx(BOX, 'rounded')} aria-describedby={help ? `${id}-h` : undefined} {...rest} />
        <span className="text-base text-ink-900">{label}{help && <span id={`${id}-h`} className="block text-sm text-ink-500">{help}</span>}</span>
      </label>
    </div>
  );
});

export const Radio = forwardRef(function Radio({ label, help, className, ...rest }, ref) {
  const id = `r${useId().replace(/:/g, '')}`;
  return (
    <div className={className}>
      <label className={ROW} htmlFor={id}>
        <input ref={ref} id={id} type="radio" className={BOX} aria-describedby={help ? `${id}-h` : undefined} {...rest} />
        <span className="text-base text-ink-900">{label}{help && <span id={`${id}-h`} className="block text-sm text-ink-500">{help}</span>}</span>
      </label>
    </div>
  );
});

/** Group wrapper for radios/checkboxes with a real <fieldset><legend>. */
export function ChoiceGroup({ legend, error, children, className }) {
  return (
    <fieldset className={cx('flex flex-col gap-0.5', className)} aria-invalid={error ? true : undefined}>
      <legend className="mb-1 text-sm font-semibold text-ink-800">{legend}</legend>
      {children}
      {error && <p role="alert" className="mt-1 text-sm font-medium text-danger-800">{error}</p>}
    </fieldset>
  );
}
