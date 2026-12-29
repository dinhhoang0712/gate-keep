import { Link } from 'react-router-dom';
import { cx } from '../../components/ui/cx';
import { CATEGORIES } from './pubLogic';

const CHIP = 'inline-flex min-h-11 items-center rounded-full border-[1.5px] px-4 text-sm font-semibold whitespace-nowrap transition-colors focus-visible:outline-3 focus-visible:outline-offset-2 focus-visible:outline-brand-500';

/** Category chips as links to /events?category=. Horizontal scroll row on mobile is deliberate. */
export default function CategoryLinks({ active = '', className }) {
  return (
    <nav aria-label="Danh mục sự kiện" className={cx('scroll-x -mx-4 px-4 sm:mx-0 sm:px-0', className)}>
      <ul className="flex gap-2 sm:flex-wrap">
        {CATEGORIES.map(([id, label]) => (
          <li key={id}><Link to={`/events?category=${id}`} aria-current={active === id ? 'true' : undefined}
            className={cx(CHIP, active === id ? 'border-brand-700 bg-brand-700 text-white' : 'border-ink-300 bg-surface text-ink-800 hover:border-brand-400 hover:bg-brand-50')}>{label}</Link></li>
        ))}
      </ul>
    </nav>
  );
}
