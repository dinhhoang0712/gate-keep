import axiosClient from './axiosClient';

export function validatePayment(payment, reservationId) {
    if (typeof payment?.paymentRequestId !== 'string' || !payment.paymentRequestId.trim() || typeof payment.reservationId !== 'string' || !payment.reservationId.trim() || (reservationId && payment.reservationId.toLowerCase() !== reservationId.toLowerCase())
        || !['PENDING', 'COMPLETED', 'FAILED', 'REFUND_REQUIRED', 'REFUNDED'].includes(payment.status)
        || !['MOCK', 'VNPAY', 'FREE'].includes(payment.provider) || !Number.isSafeInteger(payment.amountCents) || payment.amountCents < 0) {
        throw new Error('Phản hồi thanh toán chưa xác nhận đúng giao dịch. Vui lòng tra cứu lại.');
    }
    return payment;
}

export const paymentService = {
    /** Methods this account can actually start, decided by the server (VNPay first). */
    getCapabilities: async ({ signal } = {}) => axiosClient.get('/api/payment/capabilities', { signal }),

    /** `method` is optional ("VNPAY" | "MOCK"): the server validates it for the caller, and FREE is never client selected. */
    createPaymentRequest: async (reservationId, forceOutcome = null, { signal, method = null } = {}) => {
        const body = { reservationId };
        if (forceOutcome) body.forceOutcome = forceOutcome;
        if (method) body.method = method;
        return axiosClient.post('/api/payment/requests', body, { signal });
    },

    syncPaymentStatus: async (txnRef, { signal } = {}) => {
        return axiosClient.post(
            `/api/payment/vnpay/sync/${encodeURIComponent(txnRef)}`,
            undefined,
            { signal }
        );
    },

    getPaymentByReservation: async (reservationId, { signal } = {}) => {
        return axiosClient.get(
            `/api/payment/requests/by-reservation/${encodeURIComponent(reservationId)}`,
            { signal }
        );
    },

    /** A refund needs a written reason (1..500 characters after trimming); there is no default. */
    refundPaymentRequest: async (paymentRequestId, reason, { signal } = {}) => {
        const trimmed = typeof reason === 'string' ? reason.trim() : '';
        if (!trimmed || trimmed.length > 500) throw new Error('Cần nhập lý do hoàn tiền (tối đa 500 ký tự).');
        return axiosClient.post(
            `/api/payment/requests/${encodeURIComponent(paymentRequestId)}/refund`,
            { reason: trimmed },
            { signal }
        );
    },
};
