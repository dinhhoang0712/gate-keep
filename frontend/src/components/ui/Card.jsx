import { cx } from './cx';

export default function Card({ as: Tag = 'section', padded = true, raised = false, interactive = false, className, children, ...rest }) {
  return (
    <Tag className={cx('rounded-xl border border-ink-200 bg-surface', raised ? 'shadow-raised' : 'shadow-card', padded && 'p-4 sm:p-6', interactive && 'transition-[transform,box-shadow] duration-200 ease-standard hover:-translate-y-0.5 hover:shadow-raised', className)} {...rest}>
      {children}
    </Tag>
  );
}
export function CardHeader({ title, description, actions, as: H = 'h2' }) {
  return (
    <div className="mb-4 flex flex-wrap items-start justify-between gap-3">
      <div className="min-w-0"><H className="font-sans text-base font-semibold tracking-normal text-ink-900">{title}</H>{description && <p className="mt-0.5 text-sm text-ink-600">{description}</p>}</div>
      {actions && <div className="flex shrink-0 flex-wrap gap-2">{actions}</div>}
    </div>
  );
}
