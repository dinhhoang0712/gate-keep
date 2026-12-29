// Shared class constants for the extra components (tokens only; font-display falls back to the sans stack until WP-DSL1a ships Fraunces).
export const DISPLAY = '[font-family:var(--font-display,var(--font-sans))]';
export const EYEBROW = 'text-xs font-bold uppercase tracking-[0.09em] text-brand-700';
export const FOCUS_RING = 'focus-visible:outline-3 focus-visible:outline-offset-2 focus-visible:outline-brand-500';
export const TONE_BOX = {
  neutral: 'border-ink-200 bg-ink-50 text-ink-800',
  info: 'border-info-200 bg-info-50 text-info-800',
  success: 'border-success-200 bg-success-50 text-success-800',
  warning: 'border-warning-200 bg-warning-50 text-warning-800',
  danger: 'border-danger-200 bg-danger-50 text-danger-800',
  brand: 'border-brand-200 bg-brand-50 text-brand-800',
};
