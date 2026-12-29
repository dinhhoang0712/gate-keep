// WP08-A: provisional admission decision model (Rule S0, doc 33 s3). Local decisions are NEVER authoritative ACCEPTED.
import { ClockState } from './clockPolicy.js';
import { mayAdmit } from './authority.js';
export const Decision = Object.freeze({ PROVISIONAL_ADMIT: 'PROVISIONAL_ADMIT', PROVISIONAL_DENY: 'PROVISIONAL_DENY', NO_DECISION: 'NO_DECISION' });
const nd = (reason) => ({ decision: Decision.NO_DECISION, reason });
const deny = (reason) => ({ decision: Decision.PROVISIONAL_DENY, reason });
/**
 * input: {qr:{verdict,claims}, authority, authorityInput:{epoch,eventId,deviceRevoked}, clock:{state,estimateMs,uncertaintyMs}, bundleOk}
 * Half-open validity [vf, vu). Boundary within uncertainty => NO_DECISION (online required).
 */
export function decide({ qr, authority, authorityInput, clock, bundleOk }) {
  if (!bundleOk) return nd('NO_TRUSTED_BUNDLE');
  switch (qr.verdict) {
    case 'UNKNOWN_KID': return nd('UNKNOWN_KID');            // ticket may be genuine; server decides
    case 'KEY_EXPIRED': return nd('KEY_EXPIRED');
    case 'KEY_REVOKED': case 'INVALID_SIGNATURE': case 'MALFORMED': case 'BAD_CLAIMS': return deny(qr.verdict);
    case 'VALID': break;
    default: return nd('UNKNOWN_VERDICT');
  }
  const a = mayAdmit(authority, authorityInput);
  if (!a.ok) return a.reason === 'WRONG_EVENT' ? deny('WRONG_EVENT') : nd(a.reason);
  if (qr.claims.eventId !== String(authorityInput.eventId).toLowerCase()) return deny('WRONG_EVENT');
  if (clock.state !== ClockState.CALIBRATED) return nd(clock.state);
  const t = clock.estimateMs / 1000, u = clock.uncertaintyMs / 1000;
  const { validFrom: vf, validUntil: vu } = qr.claims;
  if (t + u < vf || t - u >= vu) return deny('EXPIRED_WINDOW'); // clearly outside
  if (t - u >= vf && t + u < vu) return { decision: Decision.PROVISIONAL_ADMIT, reason: 'INSIDE_WINDOW' };
  return nd('NEAR_BOUNDARY');
}
/** Rule S0 client side: only PROVISIONAL_ADMIT is eligible for the authoritative Admission Engine. */
export const eligibleForAdmissionEngine = (decision) => decision === Decision.PROVISIONAL_ADMIT;
