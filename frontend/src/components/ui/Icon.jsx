import { PATHS } from './icon-paths';

// Small own icon set (24px grid, stroke 2, currentColor). Decorative by default (aria-hidden); pass `label` to expose.


export default function Icon({ name, size = 20, label, className = '', strokeWidth = 2 }) {
  const d = PATHS[name] ?? PATHS.help;
  return (
    <svg width={size} height={size} viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth={strokeWidth}
      strokeLinecap="round" strokeLinejoin="round" className={`shrink-0 ${className}`}
      role={label ? 'img' : undefined} aria-label={label} aria-hidden={label ? undefined : true} focusable="false">
      <path d={d} />
    </svg>
  );
}
