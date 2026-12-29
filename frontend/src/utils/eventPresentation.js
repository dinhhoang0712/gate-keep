// Presentation helpers shared by the public catalog, event detail and the management screens.
// Pure functions only (unit-tested in tests/eventPresentation.test.mjs); no network, no invented metrics.

export const DISPLAY_TIME_ZONE = 'Asia/Ho_Chi_Minh';
const IMAGE_PATH = /^\/api\/event-images\/[0-9a-f-]{36}$/i;

/**
 * Resolves a stored banner URL for display. Application image URLs (relative or absolute) get the requested
 * rendition (`thumbnail` ≈ 480 px, `banner` ≈ 1600 px); external URLs are returned untouched. Returns '' when empty.
 */
const SAFE_EXTERNAL = /^(https:\/\/|http:\/\/(localhost|127\.0\.0\.1)(:\d+)?\/)/i;
/** HTTPS (or local development HTTP) only: legacy http:, javascript:, data: banners are never rendered. */
export const isSafeExternalImage = (url) => SAFE_EXTERNAL.test(String(url || '').trim());
/** Banner text the organizer may save: empty, an HTTPS URL, or an uploaded-image application path. */
export const isValidBannerInput = (url) => {
  const v = String(url || '').trim();
  return !v || /^https:\/\/\S+$/i.test(v) || IMAGE_PATH.test(v);
};

export function imageUrl(bannerUrl, variant, baseUrl = '') {
  if (!bannerUrl) return '';
  let path = bannerUrl;
  let origin = baseUrl.replace(/\/$/, '');
  if (/^https?:\/\//i.test(bannerUrl)) {
    try {
      const parsed = new URL(bannerUrl);
      path = parsed.pathname;
      origin = parsed.origin;
    } catch { return ''; }
  }
  if (!IMAGE_PATH.test(path)) return isSafeExternalImage(bannerUrl) ? bannerUrl : '';
  return `${origin}${path}${variant ? `?variant=${variant}` : ''}`;
}

/** srcSet pair for responsive rendering of application-hosted images; undefined for external URLs. */
export function imageSrcSet(bannerUrl, baseUrl = '') {
  const thumb = imageUrl(bannerUrl, 'thumbnail', baseUrl);
  const banner = imageUrl(bannerUrl, 'banner', baseUrl);
  return thumb && banner && thumb !== bannerUrl && banner !== bannerUrl ? `${thumb} 480w, ${banner} 1600w` : undefined;
}

/**
 * Sales presentation derived only from event fields the API already returns.
 * tone: success | info | warning | muted | danger.
 */
export function salesState(event, now = new Date()) {
  const t = now.getTime();
  if (!event) return { key: 'UNKNOWN', label: 'Không xác định', tone: 'muted', onSale: false };
  if (event.status === 'DRAFT') return { key: 'DRAFT', label: 'Bản nháp', tone: 'muted', onSale: false };
  if (event.status === 'CANCELLED') return { key: 'CANCELLED', label: 'Đã hủy', tone: 'danger', onSale: false };
  if (event.status === 'COMPLETED' || (event.endsAt && Date.parse(event.endsAt) <= t)) return { key: 'ENDED', label: 'Đã kết thúc', tone: 'muted', onSale: false };
  const start = event.salesStartAt ? Date.parse(event.salesStartAt) : null;
  const end = event.salesEndAt ? Date.parse(event.salesEndAt) : null;
  if (start !== null && t < start) return { key: 'UPCOMING', label: 'Sắp mở bán', tone: 'info', onSale: false };
  if (end !== null && t >= end) return { key: 'CLOSED', label: 'Đã đóng bán', tone: 'warning', onSale: false };
  if (end !== null && end - t <= 72 * 3600 * 1000) return { key: 'CLOSING_SOON', label: 'Sắp đóng bán', tone: 'warning', onSale: true };
  return { key: 'OPEN', label: 'Đang mở bán', tone: 'success', onSale: true };
}

/** Exact currency text for an amount in 1/100 VND ("cents"): never rounds to whole VND (e.g. 1050 -> 10,5 ₫). */
export function formatCents(cents) {
  if (cents === null || cents === undefined || !Number.isFinite(Number(cents))) return '';
  return new Intl.NumberFormat('vi-VN', { style: 'currency', currency: 'VND', minimumFractionDigits: 0, maximumFractionDigits: 2 }).format(Number(cents) / 100);
}

export function formatVnd(priceCents) {
  if (priceCents === null || priceCents === undefined || Number.isNaN(Number(priceCents))) return '';
  const vnd = Number(priceCents) / 100;
  return vnd === 0 ? 'Miễn phí' : `${new Intl.NumberFormat('vi-VN', { maximumFractionDigits: 2 }).format(vnd)}đ`;
}

export function formatDateTime(iso, options = {}) {
  if (!iso) return '';
  const date = new Date(iso);
  if (Number.isNaN(date.getTime())) return '';
  return new Intl.DateTimeFormat('vi-VN', { timeZone: DISPLAY_TIME_ZONE, day: '2-digit', month: '2-digit', year: 'numeric', hour: '2-digit', minute: '2-digit', ...options }).format(date);
}

/** Lowest listed price among ticket types, for "Từ …" labels; null when none is known. */
export function lowestPriceCents(ticketTypes) {
  const prices = (ticketTypes || []).map((type) => type.priceCents).filter((p) => Number.isFinite(p));
  return prices.length ? Math.min(...prices) : null;
}
