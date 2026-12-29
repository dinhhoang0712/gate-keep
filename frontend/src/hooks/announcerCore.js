// Framework-free live-region singleton. Two visually hidden regions (polite / assertive) appended to <body> on first use,
// so announcements work without mounting a provider. Dedupes identical messages within 1s and re-reads repeats.
let regions = null;
let last = { text: '', at: 0, politeness: '' };

const SR_ONLY = 'position:absolute;width:1px;height:1px;margin:-1px;padding:0;overflow:hidden;clip:rect(0 0 0 0);clip-path:inset(50%);white-space:nowrap;border:0';

export function ensureRegions() {
  if (typeof document === 'undefined') return null;
  if (regions && regions.polite.isConnected) return regions;
  const make = (politeness) => {
    const el = document.createElement('div');
    el.setAttribute('data-xd-live', politeness);
    el.setAttribute('role', politeness === 'assertive' ? 'alert' : 'status');
    el.setAttribute('aria-live', politeness);
    el.setAttribute('aria-atomic', 'true');
    el.style.cssText = SR_ONLY;
    document.body.appendChild(el);
    return el;
  };
  regions = { polite: make('polite'), assertive: make('assertive') };
  return regions;
}

export function announce(message, { politeness = 'polite' } = {}) {
  const r = ensureRegions();
  if (!r || !message) return false;
  const now = Date.now();
  if (last.text === message && last.politeness === politeness && now - last.at < 1000) return false;
  last = { text: message, at: now, politeness };
  const el = politeness === 'assertive' ? r.assertive : r.polite;
  el.textContent = '';
  setTimeout(() => { el.textContent = message; }, 30);
  return true;
}

export function resetAnnouncerForTests() { regions = null; last = { text: '', at: 0, politeness: '' }; }
