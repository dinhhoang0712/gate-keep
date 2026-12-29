import { forwardRef } from 'react';
import { cx } from './cx';
import Icon from './Icon';

const VARIANTS = {
  primary: 'bg-brand-600 text-white hover:bg-brand-700 active:bg-brand-800 border-transparent shadow-[0_1px_0_rgb(255_255_255/0.18)_inset,0_2px_6px_-2px_rgb(12_98_119/0.5)]',
  secondary: 'bg-surface text-ink-900 border-ink-300 hover:bg-ink-50 hover:border-ink-400 active:bg-ink-100',
  ghost: 'bg-transparent text-brand-700 border-transparent hover:bg-brand-50 active:bg-brand-100',
  danger: 'bg-danger-600 text-white hover:bg-danger-800 border-transparent',
  accent: 'bg-accent-400 text-ink-950 hover:bg-accent-500 border-transparent shadow-[0_1px_0_rgb(255_255_255/0.4)_inset]',
};
const SIZES = {
  sm: 'min-h-9 px-3 text-sm gap-1.5',
  md: 'min-h-11 px-[1.15rem] text-sm gap-2', // 44px: touch-safe default
  lg: 'min-h-13 px-6 text-base gap-2',
  xl: 'min-h-14 px-5 text-lg gap-2.5', // GateShell
};
// Disabled is a distinct paper-grey state (not just faded) so it never reads as an active button. aria-disabled (loading) keeps the look.
const BASE = 'relative inline-flex items-center justify-center rounded-md border-[1.5px] font-semibold whitespace-nowrap select-none transition-[background-color,box-shadow,transform] duration-150 ease-standard active:translate-y-px disabled:cursor-not-allowed disabled:border-ink-200 disabled:bg-ink-100 disabled:text-ink-500 disabled:shadow-none aria-disabled:cursor-not-allowed';

export function Spinner({ size = 18 }) {
  return <svg width={size} height={size} viewBox="0 0 24 24" fill="none" aria-hidden="true" className="animate-spin motion-reduce:animate-none"><circle cx="12" cy="12" r="9" stroke="currentColor" strokeOpacity=".25" strokeWidth="3" /><path d="M21 12a9 9 0 00-9-9" stroke="currentColor" strokeWidth="3" strokeLinecap="round" /></svg>;
}

/** `loading` keeps the button focusable (aria-disabled) so focus is not lost, and blocks activation. */
const Button = forwardRef(function Button({ variant = 'primary', size = 'md', loading = false, loadingLabel, icon, iconRight, fullWidth, className, children, disabled, onClick, type = 'button', ...rest }, ref) {
  return (
    <button ref={ref} type={type} disabled={disabled} aria-disabled={loading || undefined} aria-busy={loading || undefined}
      onClick={loading ? (e) => e.preventDefault() : onClick}
      className={cx(BASE, VARIANTS[variant], SIZES[size], fullWidth && 'w-full', className)} {...rest}>
      {loading ? <Spinner /> : icon && <Icon name={icon} size={size === 'sm' ? 16 : 18} />}
      <span>{loading && loadingLabel ? loadingLabel : children}</span>
      {!loading && iconRight && <Icon name={iconRight} size={size === 'sm' ? 16 : 18} />}
    </button>
  );
});
export default Button;

/** Icon-only button: `label` is REQUIRED (accessible name) and doubles as the title tooltip. */
export const IconButton = forwardRef(function IconButton({ icon, label, variant = 'ghost', size = 'md', className, ...rest }, ref) {
  const dim = { sm: 'size-9', md: 'size-11', lg: 'size-12' }[size];
  return (
    <button ref={ref} type="button" aria-label={label} title={label}
      className={cx(BASE, VARIANTS[variant], dim, 'p-0', variant === 'ghost' && 'text-ink-700 hover:bg-ink-100', className)} {...rest}>
      <Icon name={icon} size={size === 'sm' ? 18 : 22} />
    </button>
  );
});
