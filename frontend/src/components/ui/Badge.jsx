import { cx } from './cx';
import Icon from './Icon';
import { statusInfo } from './format';

// Tone -> surface/border/text from semantic tokens; every pair is AA-tested in tests/design.test.mjs.
const TONE_CLASSES = {
  neutral: 'bg-ink-100 text-ink-700 border-ink-200',
  brand: 'bg-brand-50 text-brand-800 border-brand-200',
  success: 'bg-success-50 text-success-800 border-success-200',
  warning: 'bg-warning-50 text-warning-800 border-warning-200',
  danger: 'bg-danger-50 text-danger-800 border-danger-200',
  info: 'bg-info-50 text-info-800 border-info-200',
};

export function Badge({ tone = 'neutral', icon, children, className }) {
  return (
    <span className={cx('inline-flex items-center gap-1.5 whitespace-nowrap rounded-full border py-0.5 pl-2 pr-2.5 text-xs font-semibold leading-[1.1rem]', TONE_CLASSES[tone], className)}>
      {icon && <Icon name={icon} size={14} />}{children}
    </span>
  );
}

/** Status is never colour-only: icon + Vietnamese text from the shared status table. */
export function StatusChip({ domain, value, label, className }) {
  const info = statusInfo(domain, value);
  return <Badge tone={info.tone} icon={info.icon} className={className}>{label ?? info.label}</Badge>;
}
