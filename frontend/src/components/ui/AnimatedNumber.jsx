import { useEffect, useRef, useState } from 'react';
import usePrefersReducedMotion from '../../hooks/usePrefersReducedMotion';

const easeOut = (t) => 1 - (1 - t) ** 3;

/**
 * Count-up on first appearance in the viewport (600ms, cubic ease-out, tabular-nums), integers/percentages only.
 * NEVER use for money, refunds or operational counts (door counts, remaining capacity): pass animate={false} or use plain text.
 * Props: value (number), format (fn, default vi-VN integer), duration (600), animate (true), className.
 * a11y: the animating node is aria-hidden; a visually hidden sibling holds the final formatted value. Reduced motion => final value at once.
 */
export default function AnimatedNumber({ value, format = (n) => Math.round(n).toLocaleString('vi-VN'), duration = 600, animate = true, className }) {
  const reduced = usePrefersReducedMotion();
  const ref = useRef(null);
  const done = useRef(false);
  const [shown, setShown] = useState(null); // null => show final value
  const skip = !animate || reduced || !Number.isFinite(value);

  useEffect(() => {
    if (skip || done.current) return undefined;
    const el = ref.current;
    if (!el || typeof IntersectionObserver === 'undefined') return undefined;
    let raf = 0;
    const io = new IntersectionObserver(([entry]) => {
      if (!entry.isIntersecting) return;
      io.disconnect(); done.current = true;
      const t0 = performance.now();
      const step = (now) => {
        const p = Math.min(1, (now - t0) / duration);
        setShown(p >= 1 ? null : value * easeOut(p));
        if (p < 1) raf = requestAnimationFrame(step);
      };
      raf = requestAnimationFrame(step);
    });
    io.observe(el);
    return () => { io.disconnect(); cancelAnimationFrame(raf); };
  }, [skip, value, duration]);

  const finalText = Number.isFinite(value) ? format(value) : String(value ?? '');
  return (
    <span className={className} style={{ fontVariantNumeric: 'tabular-nums' }}>
      <span ref={ref} aria-hidden="true">{shown === null ? finalText : format(shown)}</span>
      <span className="sr-only">{finalText}</span>
    </span>
  );
}
