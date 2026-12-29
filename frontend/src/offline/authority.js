// WP08-A: authority lifecycle model (D-B08-34, doc 35 s4). Pure and deterministic.
export const State = Object.freeze({ GRANTED: 'GRANTED', ACTIVE: 'ACTIVE', REVOKED: 'REVOKED', EXPIRED: 'EXPIRED', CLOSED: 'CLOSED' });
export const Resolution = Object.freeze({ UNRESOLVED: 'UNRESOLVED', RECONCILED: 'RECONCILED', CESSATION: 'CESSATION' });

const NEXT = {
  GRANTED: ['ACTIVE', 'REVOKED', 'EXPIRED'],
  ACTIVE: ['REVOKED', 'EXPIRED'],
  REVOKED: ['CLOSED'],
  EXPIRED: ['CLOSED'],
  CLOSED: [],
};
export class AuthorityError extends Error { constructor(code, msg) { super(msg || code); this.code = code; } }

export function newAuthority({ designationId, eventId, deviceId, epoch }) {
  if (!designationId || !eventId || !deviceId || !Number.isInteger(epoch) || epoch < 1) throw new AuthorityError('INVALID_AUTHORITY');
  return Object.freeze({ designationId, eventId, deviceId, epoch, state: State.GRANTED, resolution: Resolution.UNRESOLVED, evidence: null });
}
export function assertInvariant(a) {
  const open = a.state !== State.CLOSED;
  if (open && a.resolution !== Resolution.UNRESOLVED) throw new AuthorityError('INVARIANT', 'non-CLOSED requires UNRESOLVED');
  if (!open && a.resolution === Resolution.UNRESOLVED) throw new AuthorityError('INVARIANT', 'CLOSED requires RECONCILED or CESSATION');
  if (a.state === State.CLOSED && !a.evidence) throw new AuthorityError('INVARIANT', 'CLOSED requires evidence');
}
/** evidence: {kind:'E1'|'E2', ...}. E1 -> RECONCILED, E2 -> CESSATION. */
export function transition(a, to, evidence = null) {
  if (!NEXT[a.state]?.includes(to)) throw new AuthorityError('FORBIDDEN_TRANSITION', `${a.state} -> ${to}`);
  if (to === State.CLOSED) {
    if (!evidence || !['E1', 'E2'].includes(evidence.kind)) throw new AuthorityError('EVIDENCE_REQUIRED');
    const next = { ...a, state: to, resolution: evidence.kind === 'E1' ? Resolution.RECONCILED : Resolution.CESSATION, evidence };
    assertInvariant(next); return Object.freeze(next);
  }
  const next = { ...a, state: to }; assertInvariant(next); return Object.freeze(next);
}
/** Handover of an event to a new device is only possible when nothing is open; epoch is the fencing token. */
export function handover(previous, { designationId, deviceId }) {
  if (previous && previous.state !== State.CLOSED) throw new AuthorityError('OPEN_AUTHORITY_EXISTS');
  return newAuthority({ designationId, eventId: previous.eventId, deviceId, epoch: previous.epoch + 1 });
}
/** Conditions for NEW provisional admission (never for observation preservation). */
export function mayAdmit(a, { epoch, eventId, deviceRevoked = false }) {
  if (a.state !== State.ACTIVE) return { ok: false, reason: 'AUTHORITY_NOT_ACTIVE' };
  if (a.epoch !== epoch) return { ok: false, reason: 'EPOCH_MISMATCH' };
  if (a.eventId.toLowerCase() !== String(eventId).toLowerCase()) return { ok: false, reason: 'WRONG_EVENT' };
  if (deviceRevoked) return { ok: false, reason: 'DEVICE_REVOKED' };
  return { ok: true };
}
/** Financial rule D-15 (Option A): closure/revocation/expiry/cessation never prove non-use. */
export function provesNonUse() { return false; }
