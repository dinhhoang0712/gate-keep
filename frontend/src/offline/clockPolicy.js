// WP08-C: server-calibrated clock with monotonic source (doc 33). Pure logic, injectable clocks.
// Wall clock is only a discontinuity detector, never the time source.
export const CLOCK_PARAMS = Object.freeze({
  offlineWindowMs: 30 * 60_000,      // W_max (PoC parameter, TL ruling)
  conditionalMaxWindowMs: 60 * 60_000,
  acceptUncertaintyMs: 2_000,        // u_accept
  maxUncertaintyMs: 5_000,           // u_max
  calibrationIntervalMs: 30_000,     // T_cal
  discontinuityMs: 2_000,
  timerResolutionMs: 100,            // eps placeholder (UNVERIFIED, doc 33)
  driftPpm: 200,                     // rho placeholder (UNVERIFIED, doc 33)
});

export const ClockState = Object.freeze({
  UNCALIBRATED: 'UNCALIBRATED',
  CALIBRATED: 'CALIBRATED',
  CALIBRATION_LOST: 'CALIBRATION_LOST',
  UNCERTAIN: 'UNCERTAIN',
  LEASE_EXPIRED: 'LEASE_EXPIRED',
});

export class ServerClock {
  #p; #wall; #mono; #cal = null; #lost = false; #absorbed = 0; #lastWall = null; #lastMono = null;
  constructor({ wall = () => Date.now(), mono = () => performance.now(), params = CLOCK_PARAMS } = {}) {
    this.#p = params; this.#wall = wall; this.#mono = mono;
  }
  /** One calibration sample. Returns {accepted, uCal}. Rejected if u_cal > u_accept; a rejected sample never helps. */
  calibrate({ serverTimeMs, sentMono, receivedMono }) {
    const rtt = receivedMono - sentMono;
    if (!Number.isFinite(serverTimeMs) || !Number.isFinite(rtt) || rtt < 0) return { accepted: false, reason: 'BAD_SAMPLE' };
    const uCal = rtt / 2 + this.#p.timerResolutionMs;
    if (uCal > this.#p.acceptUncertaintyMs) return { accepted: false, reason: 'UNCERTAINTY_TOO_HIGH', uCal };
    const sample = { s: serverTimeMs + rtt / 2, m: receivedMono, uCal };
    // keep the best (smallest u) among a still-trusted calibration, or replace when none/lost
    if (!this.#cal || this.#lost || this.#uAt(this.#cal, receivedMono) >= uCal) this.#cal = sample;
    this.#lost = false; this.#absorbed = 0;
    this.#lastWall = this.#wall(); this.#lastMono = receivedMono;
    this.#cal.contactMono = receivedMono;
    return { accepted: true, uCal };
  }
  #uAt(cal, m) { return cal.uCal + (this.#p.driftPpm / 1e6) * (m - cal.m) + this.#absorbed; }
  /** Compare wall vs monotonic progress since the previous check; call before every decision. */
  checkDiscontinuity() {
    if (!this.#cal || this.#lastWall === null) return;
    const m = this.#mono(), w = this.#wall();
    const d = (w - this.#lastWall) - (m - this.#lastMono);
    if (Math.abs(d) > this.#p.discontinuityMs) this.#lost = true; // rollback, jump, or monotonic stall (sleep)
    this.#lastWall = w; this.#lastMono = m;
  }
  /** Snapshot for a decision at the current instant. */
  now() {
    this.checkDiscontinuity();
    const m = this.#mono();
    if (!this.#cal) return { state: ClockState.UNCALIBRATED };
    if (this.#lost) return { state: ClockState.CALIBRATION_LOST };
    const u = this.#uAt(this.#cal, m);
    const e = this.#cal.s + (m - this.#cal.m);
    if (m - this.#cal.contactMono > this.#p.offlineWindowMs) return { state: ClockState.LEASE_EXPIRED, estimateMs: e, uncertaintyMs: u };
    if (u > this.#p.maxUncertaintyMs) return { state: ClockState.UNCERTAIN, estimateMs: e, uncertaintyMs: u };
    return { state: ClockState.CALIBRATED, estimateMs: e, uncertaintyMs: u };
  }
  /** Restart / cold start: monotonic origin is new, so all calibration is gone (fail closed). */
  static afterRestart(opts) { return new ServerClock(opts); }
  /** Absorb a sub-threshold discontinuity into the uncertainty (doc 33). */
  absorb(ms) { this.#absorbed += Math.abs(ms); }
}
