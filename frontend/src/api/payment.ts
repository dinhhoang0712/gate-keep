import { apiPost } from './client';
import type { PaymentRequestResult } from './types';

export interface CreatePaymentRequestInput {
  reservationId: string;
  /** "COMPLETED"/"FAILED" to force an outcome - a demo hook the server rejects (400) unless it is
   * explicitly enabled; omit for the mock gateway's normal behaviour. The amount is never sent:
   * the server prices the reservation itself. */
  forceOutcome?: 'COMPLETED' | 'FAILED';
}

export function createPaymentRequest(input: CreatePaymentRequestInput): Promise<PaymentRequestResult> {
  return apiPost<PaymentRequestResult>('/api/payment/requests', input, { auth: true });
}

/** After returning from the hosted page: ask the server to confirm with the provider and settle now.
 * The return URL's own query string is never trusted - only this server-side check counts. */
export function syncOnlinePayment(txnRef: string): Promise<PaymentRequestResult> {
  return apiPost<PaymentRequestResult>(`/api/payment/vnpay/sync/${encodeURIComponent(txnRef)}`, undefined, { auth: true });
}
