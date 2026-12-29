import { dateTabParts } from './extraLogic';

/**
 * Tear-off calendar leaf with a gold top edge (visual-direction 2). `value` = ISO instant; shown in Asia/Ho_Chi_Minh.
 * Renders nothing for an invalid date (never a made-up date). Decorative: pair with real text elsewhere (aria-hidden).
 */
export default function DateTab({ value, className }) {
  const p = dateTabParts(value);
  if (!p) return null;
  return <div aria-hidden="true" className={`xd-date-tab ${className ?? ''}`}><span>{p.month}</span><b>{p.day}</b></div>;
}
