// Pure countdown logic (motion-spec section 7). No React, no timers: unit-tested in tests/extra.test.mjs.
export const STAGES = ['calm', 'notice', 'attention', 'final', 'expired'];
export const DEFAULT_THRESHOLDS = [300, 120, 30]; // seconds: notice <= 300, attention <= 120, final <= 30

export const MILESTONES = {
  notice: 'Còn 5 phút',
  attention: 'Còn 2 phút',
  final: 'Còn 30 giây',
  expired: 'Đã hết thời gian giữ chỗ',
};

/** Parses epoch ms / ISO string / Date. Invalid or empty => null (never a made-up time). */
export function toEpochMs(value) {
  if (value === null || value === undefined || value === '') return null;
  const ms = value instanceof Date ? value.getTime() : typeof value === 'number' ? value : Date.parse(value);
  return Number.isFinite(ms) ? ms : null;
}

/** offset = serverNow - clientNow, computed ONCE so the device clock alone is never trusted. */
export function computeOffset(serverNow, clientNowMs) {
  const server = toEpochMs(serverNow);
  return server === null ? 0 : server - clientNowMs;
}

/** Never negative. null when there is no expiresAt. */
export function remainingMs(expiresAt, clientNowMs, offset = 0) {
  const target = toEpochMs(expiresAt);
  if (target === null) return null;
  return Math.max(0, target - (clientNowMs + offset));
}

export function stageFor(remaining, thresholds = DEFAULT_THRESHOLDS) {
  if (remaining === null || remaining === undefined) return null;
  if (remaining <= 0) return 'expired';
  const sec = Math.ceil(remaining / 1000);
  const [notice, attention, final] = thresholds;
  if (sec > notice) return 'calm';
  if (sec > attention) return 'notice';
  if (sec > final) return 'attention';
  return 'final';
}

const pad = (n) => String(n).padStart(2, '0');

/** "mm:ss" (ceil, so 0:00 only at expiry); "h:mm:ss" from one hour. */
export function formatClock(ms) {
  const total = Math.max(0, Math.ceil((ms ?? 0) / 1000));
  const h = Math.floor(total / 3600);
  const m = Math.floor((total % 3600) / 60);
  const s = total % 60;
  return h > 0 ? `${h}:${pad(m)}:${pad(s)}` : `${pad(m)}:${pad(s)}`;
}

/** Rounded sentence for screen readers / text duration; not live. */
export function spokenRemaining(ms) {
  const sec = Math.ceil((ms ?? 0) / 1000);
  if (sec <= 0) return 'Đã hết thời gian giữ chỗ';
  if (sec < 60) return 'Còn dưới 1 phút';
  const min = Math.ceil(sec / 60);
  if (min >= 60) return `Còn khoảng ${Math.ceil(min / 60)} giờ`;
  return `Còn khoảng ${min} phút`;
}

/** Milliseconds until the next whole-second boundary of `remaining` (drift-corrected tick), min 20ms. */
export function nextTickDelay(remaining) {
  if (remaining === null || remaining <= 0) return null;
  const r = remaining % 1000;
  return Math.max(20, r === 0 ? 1000 : r);
}

/** The single milestone sentence for a stage (null for calm). Consumers announce each stage once. */
export function milestoneFor(stage) {
  return MILESTONES[stage] ?? null;
}
