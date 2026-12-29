import { Link } from 'react-router-dom';
import Icon from './Icon';

/** Exactly one h1 per page. Breadcrumb: [{ label, to? }] - the last item is the current page. */
export default function PageHeader({ as: Heading = 'h1', title, description, breadcrumb, actions, status }) {
  return (
    <header className="mb-6">
      {breadcrumb?.length > 0 && (
        <nav aria-label="Đường dẫn" className="mb-2">
          <ol className="flex flex-wrap items-center gap-1 text-sm text-ink-500">
            {breadcrumb.map((b, i) => {
              const last = i === breadcrumb.length - 1;
              return (
                <li key={`${b.label}${i}`} className="flex items-center gap-1">
                  {b.to && !last ? <Link to={b.to} className="rounded font-medium text-ink-600 underline-offset-2 hover:text-brand-800 hover:underline">{b.label}</Link> : <span aria-current={last ? 'page' : undefined} className={last ? 'font-semibold text-ink-900' : undefined}>{b.label}</span>}
                  {!last && <Icon name="chevronRight" size={14} className="text-ink-400" />}
                </li>
              );
            })}
          </ol>
        </nav>
      )}
      <div className="flex flex-wrap items-start justify-between gap-x-6 gap-y-3">
        <div className="min-w-0">
          <div className="flex flex-wrap items-center gap-3"><Heading className="text-2xl font-[650] text-ink-950 sm:text-3xl">{title}</Heading>{status}</div>
          {description && <p className="mt-1.5 max-w-3xl text-base text-ink-600">{description}</p>}
        </div>
        {actions && <div className="flex flex-wrap gap-2">{actions}</div>}
      </div>
    </header>
  );
}
