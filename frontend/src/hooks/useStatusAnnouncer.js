import { useEffect } from 'react';
import { announce, ensureRegions } from './announcerCore';

/**
 * `announce(message, { politeness = 'polite' })` writes to an app-level visually hidden live region.
 * Assertive is reserved for official check-in results and blocking errors. Regions are created on first mount,
 * before any message, so screen readers register them.
 */
export default function useStatusAnnouncer() {
  useEffect(() => { ensureRegions(); }, []);
  return { announce };
}
