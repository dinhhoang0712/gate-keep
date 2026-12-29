export interface User {
  id: string;
  email: string;
  fullName: string;
  roles: string[];
  status: string;
  emailVerified: boolean;
  createdAt: string;
  failedLoginAttempts?: number;
}
export interface Event {
  eventId: string;
  name: string;
  venue: string;
  startsAt: string;
  endsAt: string;
  status: string;
  description?: string;
  bannerUrl?: string;
  category?: string;
  salesStartAt?: string;
  salesEndAt?: string;
  createdAt?: string;
}
export interface TicketType {
  ticketTypeId: string;
  eventId: string;
  name: string;
  priceCents: number;
  remaining: number;
  quota: number;
  maxEntries: number;
  bundleSize: number;
}
export interface EventSummary {
  eventId: string;
  name: string;
  venue?: string;
  startsAt?: string;
  endsAt?: string;
  status?: string;
  bannerUrl?: string;
}
export interface Ticket {
  ticketId: string;
  ticketTypeId: string;
  eventId: string;
  holderName: string;
  holderEmail: string;
  status: string;
  statusReason?: string;
  priceCents: number;
  qrPayload?: string;
  reservationId: string;
  reservationExpiresAt?: string;
  validFrom: string;
  validUntil: string;
  canDisplayQr?: boolean;
  canTransfer?: boolean;
  canResend?: boolean;
  canVoid?: boolean;
  unavailableReasonCode?: string;
  transferDeadline?: string;
  remainingTransfers?: number;
  event?: EventSummary | null;
}
export interface ReservationDetail {
  reservationId: string;
  eventId: string;
  ticketTypeId: string;
  status: string;
  physicalTicketCount: number;
  quantity?: number | null;
  totalCents: number;
  expiresAt: string;
  serverTime: string;
  paymentStatus?: string | null;
  canCancel: boolean;
  canPay: boolean;
}
export interface PaymentMethodCapability {
  code: string;
  environment?: string;
  purpose?: string;
}
export interface PaymentCapabilities {
  methods: PaymentMethodCapability[];
}
export interface WaitlistEntry {
  entryId: string;
  ticketTypeId: string;
  quantity: number;
  status: string;
  reservationId?: string;
  offeredAt?: string;
  offerExpiresAt?: string;
}
export interface Page<T> {
  content: T[];
  totalPages: number;
  totalElements: number;
}
export interface Quote {
  grossCents: number;
  discountCents: number;
  totalCents: number;
}
export interface Reservation {
  reservationId: string;
  tickets: Ticket[];
  totalCents: number;
  discountCents: number;
}
export interface Payment {
  paymentRequestId: string;
  reservationId: string;
  amountCents: number;
  status: string;
  statusDetail?: string;
  providerEnvironment?: string;
  reconciliationState?: string;
  refundState?: string;
  createdAt: string;
  completedAt?: string;
  provider: string;
  txnRef?: string;
  paymentUrl?: string;
  failureReason?: string;
}
export interface FinancialCase {
  caseId: string;
  paymentRequestId?: string;
  caseType: string;
  state: string;
  severity: string;
  providerEnvironment?: string;
  openedAt: string;
  ackDueAt?: string;
  actionDueAt?: string;
  overdue?: boolean;
  summary?: string;
}
export interface FinancialCaseDisposition {
  dispositionId: string | number;
  action: string;
  actor: string;
  reason?: string;
  occurredAt: string;
}
export interface FinancialCaseDetail {
  financialCase: FinancialCase;
  dispositions: FinancialCaseDisposition[];
}
export interface Device {
  deviceId: string;
  label: string;
  eventId?: string;
  status: string;
  createdAt: string;
  apiKey?: string;
  lastSeenAt?: string;
  revokedAt?: string;
}
export interface Coupon {
  couponId: string;
  code: string;
  type: string;
  value: number;
  active: boolean;
  redeemedCount: number;
  ticketTypeId?: string;
  maxRedemptions?: number;
  validFrom?: string;
  validUntil?: string;
}
export const money = (cents: number) =>
  new Intl.NumberFormat("vi-VN", {
    style: "currency",
    currency: "VND",
    maximumFractionDigits: 2,
  }).format(cents / 100);
export const dateTime = (value?: string) =>
  value && Number.isFinite(Date.parse(value))
    ? new Date(value).toLocaleString("vi-VN")
    : "Chưa cập nhật";
export const listOf = <T>(value: T[] | Page<T>): T[] =>
  Array.isArray(value) ? value : value.content;
export const messageOf = (error: unknown) =>
  error instanceof Error ? error.message : "Có lỗi xảy ra. Vui lòng thử lại.";
export const isEmail = (value: string) =>
  /^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(value.trim());
export function isEmailVerification403(
  status?: number,
  message?: string,
  code?: string,
  user?: { emailVerified?: boolean } | null,
): boolean {
  if (status !== 403) return false;
  if (code === "EMAIL_NOT_VERIFIED" || /verif|xác minh/i.test(message || ""))
    return true;
  if (user?.emailVerified === true) return false;
  return true;
}
