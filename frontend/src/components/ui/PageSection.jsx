import { useId } from 'react';
import { cx } from './cx';
import { DISPLAY, EYEBROW } from './extraStyles';

/**
 * Heading block for a section. Props: title, eyebrow (small caps above), description, actions (right), level (2 | 3), id (for aria-labelledby), className.
 * Uses the display face for h2/h3; actions wrap under the title on narrow screens.
 */
export function SectionHeader({ title, eyebrow, description, actions, level = 2, id, className }) {
  const H = `h${level}`;
  return (
    <div className={cx('mb-4 flex flex-wrap items-end justify-between gap-x-4 gap-y-2', className)}>
      <div className="min-w-0">
        {eyebrow && <p className={cx(EYEBROW, 'mb-1')}>{eyebrow}</p>}
        <H id={id} className={cx(DISPLAY, 'font-bold text-ink-950', level === 2 ? 'text-2xl leading-snug' : 'text-xl leading-snug')}>{title}</H>
        {description && <p className="mt-1 max-w-prose text-sm text-ink-600 sm:text-base">{description}</p>}
      </div>
      {actions && <div className="flex flex-wrap gap-2">{actions}</div>}
    </div>
  );
}

/**
 * Page region with a labelled heading. Props: title, eyebrow, description, actions, level, card (wrap content in a white bordered card), children (laid out in a grid with gap-6), className.
 * Landmark: <section aria-labelledby>. Section spacing is the caller's (use a vertical stack with gap-10/14).
 */
export default function PageSection({ title, eyebrow, description, actions, level = 2, card = false, children, className }) {
  const id = `s${useId().replace(/:/g, '')}`;
  return (
    <section aria-labelledby={id} className={className}>
      <SectionHeader id={id} title={title} eyebrow={eyebrow} description={description} actions={actions} level={level} />
      <div className={card ? 'grid gap-6 rounded-xl border border-ink-200 bg-surface p-4 shadow-card sm:p-6' : 'grid gap-6'}>{children}</div>
    </section>
  );
}
