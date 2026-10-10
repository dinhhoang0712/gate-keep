/**
 * Types mirrored from ticketing-platform's actual DTOs - confirmed against a real running stack
 * (docker compose smoke test: create event -> create ticket type -> reserve -> pay -> poll issued
 * -> check in -> dashboard), not guessed from source alone.
 */

/** Spring Data's standard Page<T> JSON shape. Only the fields this app actually uses are typed. */
export interface Page<T> {
  content: T[];
  totalElements: number;
  totalPages: number;
  number: number; // current page index, 0-based
  size: number;
}

export type EventStatus = 'DRAFT' | 'PUBLISHED' | 'CANCELLED' | 'COMPLETED';

export interface EventSummary {
  eventId: string;
  name: string;
  venue: string | null;
  startsAt: string;
  endsAt: string;
  status: EventStatus;
  description: string | null;
  bannerUrl: string | null;
}

export interface TicketType {
  ticketTypeId: string;
  eventId: string;
  name: string;
  priceCents: number;
  quota: number;
  issuedCount: number;
  remaining: number;
  validFrom: string;
  validUntil: string;
  /** Scans allowed per ticket (1 = single use). */
  maxEntries: number;
  /** Tickets sold together per unit at priceCents (1 = ordinary). */
  bundleSize: number;
}

export type TicketStatus = 'RESERVED' | 'ISSUED' | 'CANCELLED' | 'VOID' | 'REFUNDED' | 'TRANSFERRED';

export interface Ticket {
  ticketId: string;
  ticketTypeId: string;
  eventId: string;
  /** The buyer account that owns the ticket. */
  ownerEmail: string | null;
  holderName: string | null;
  holderEmail: string | null;
  status: TicketStatus;
  statusReason: string | null;
  reservationId: string | null;
  reservationExpiresAt: string | null;
  issuedAt: string | null;
  validFrom: string;
  validUntil: string;
  qrPayload: string | null;
  source: 'PURCHASE' | 'GUEST' | 'TRANSFER';
  maxEntries: number;
  transferCount: number;
  priceCents: number;
}

export interface ReservationResult {
  reservationId: string;
  tickets: Ticket[];
  /** What the buyer owes, computed by the server (after any coupon). */
  totalCents: number;
  discountCents: number;
}

export interface PriceQuote {
  unitPriceCents: number;
  ticketCount: number;
  grossCents: number;
  discountCents: number;
  totalCents: number;
  couponCode: string | null;
}

export interface TransferResult {
  oldTicketId: string;
  newTicketId: string;
  toEmail: string;
}

export type WaitlistStatus = 'WAITING' | 'OFFERED' | 'CONVERTED' | 'EXPIRED' | 'CANCELLED';

export interface WaitlistEntry {
  entryId: string;
  ticketTypeId: string;
  quantity: number;
  status: WaitlistStatus;
  reservationId: string | null;
  failureReason: string | null;
  offeredAt: string | null;
  createdAt: string;
}

export type CouponKind = 'PERCENT' | 'FIXED';

export interface Coupon {
  couponId: string;
  eventId: string;
  code: string;
  type: CouponKind;
  value: number;
  ticketTypeId: string | null;
  maxRedemptions: number | null;
  redeemedCount: number;
  validFrom: string | null;
  validUntil: string | null;
  active: boolean;
}

export interface TimelineBucket {
  bucketStart: string;
  accepted: number;
  duplicate: number;
  rejected: number;
}

export interface ReportTicketTypeLine {
  ticketTypeId: string;
  name: string;
  priceCents: number;
  quota: number;
  issued: number;
  reserved: number;
  remaining: number;
  refunded: number;
  voided: number;
  guests: number;
  checkedIn: number;
  revenueCents: number;
}

export interface EventReport {
  eventId: string;
  name: string;
  generatedAt: string;
  ticketTypes: ReportTicketTypeLine[];
  totals: {
    ticketsIssued: number;
    guestTickets: number;
    refunded: number;
    voided: number;
    checkedIn: number;
    noShow: number;
    collectedCents: number;
    refundedCents: number;
    netRevenueCents: number;
    couponDiscountCents: number;
  };
}

/** One row of user-service's admin user list. */
export interface AdminUser {
  id: string;
  email: string;
  fullName: string;
  roles: string[];
  status: string;
  emailVerified: boolean;
}

export type PaymentStatus = 'PENDING' | 'COMPLETED' | 'FAILED' | 'REFUND_REQUIRED' | 'REFUNDED';

export interface PaymentRequestResult {
  paymentRequestId: string;
  reservationId: string;
  amountCents: number;
  status: PaymentStatus;
  createdAt: string;
  completedAt: string | null;
  provider: 'MOCK' | 'VNPAY';
  /** Online providers: the reference to sync by after returning from the hosted page. */
  txnRef: string | null;
  /** Present while a hosted payment is open - send the buyer here. */
  paymentUrl: string | null;
  failureReason: string | null;
}

export type DeviceStatus = 'ACTIVE' | 'REVOKED';

export interface RegisteredDevice {
  deviceId: string;
  label: string;
  eventId: string | null;
  /** Plaintext API key - only ever present in THIS response, never retrievable again. */
  apiKey: string;
}

export interface Device {
  deviceId: string;
  label: string;
  eventId: string | null;
  status: DeviceStatus;
  createdAt: string;
  revokedAt: string | null;
  lastSeenAt: string | null;
}

export type CheckinOutcome =
  | 'ACCEPTED'
  | 'DUPLICATE'
  | 'INVALID_SIGNATURE'
  | 'WRONG_EVENT'
  | 'EXPIRED_WINDOW'
  | 'TICKET_VOIDED'
  | 'DEVICE_NOT_FOUND'
  | 'DEVICE_REVOKED';

export interface CheckinResult {
  ticketId: string | null;
  outcome: CheckinOutcome;
  detail: string | null;
  serverReceivedAt: string;
  /** Which entry this was (1 for a single-use ticket); null unless ACCEPTED. */
  entryNo: number | null;
}

export interface CheckinStats {
  eventId: string;
  totalIssued: number;
  acceptedCount: number;
  duplicateCount: number;
  deviceRejectedCount: number;
  invalidCount: number;
}

export interface LoginResult {
  accessToken: string;
  tokenType: string;
  expiresIn: number;
  refreshToken: string;
  refreshExpiresIn: number;
}

/**
 * UserResponse.java carries several admin-facing fields (roles, status, failedLoginAttempts,
 * emailVerified, createdAt) this app never renders in full. Everything past email/fullName/roles
 * is typed loosely and read defensively so an extra/missing field never breaks the app.
 */
export interface UserProfile {
  id?: string;
  email: string;
  fullName?: string;
  roles?: string[];
  emailVerified?: boolean;
  [key: string]: unknown;
}
