import { ApiError, post, request } from "./api";
import {
  listOf,
  type Page,
  type Payment,
  type PaymentCapabilities,
  type PaymentMethodCapability,
  type ReservationDetail,
  type Ticket,
} from "./types";

export const MOCK_NOTICE =
  "Thanh toán thử nghiệm — Không phát sinh giao dịch tiền thật.";

export const BUYER_DETAIL: Record<string, { title: string; message: string }> = {
  AWAITING_PAYMENT: {
    title: "Đang chờ thanh toán",
    message:
      "Giao dịch chưa có kết quả cuối cùng từ cổng thanh toán. Không cần thanh toán lại; hãy kiểm tra lại trạng thái sau giây lát.",
  },
  UNDER_REVIEW: {
    title: "Đang kiểm tra với cổng thanh toán",
    message:
      "Hệ thống đang đối soát kết quả thanh toán của bạn. Chỗ vẫn được bảo vệ cho đến khi có xác nhận chính thức.",
  },
  PAID: {
    title: "Thanh toán thành công",
    message:
      "Máy chủ đã xác nhận thanh toán. Mở Vé của tôi để xem vé đã phát hành.",
  },
  FAILED: {
    title: "Thanh toán không thành công",
    message:
      "Giao dịch không hoàn tất. Bạn có thể quay lại trang sự kiện để đặt vé mới nếu còn vé.",
  },
  REFUND_PENDING: {
    title: "Cần hoàn tiền",
    message:
      "Khoản thanh toán của bạn không thể cấp vé và đã được chuyển vào hàng đợi hoàn tiền của quản trị viên.",
  },
  REFUND_PROCESSING: {
    title: "Đang xử lý hoàn tiền",
    message:
      "Yêu cầu hoàn tiền đã được gửi tới cổng thanh toán và đang chờ xác nhận.",
  },
  REFUNDED: {
    title: "Đã hoàn tiền",
    message:
      "Giao dịch đã được hoàn tiền. Các vé liên quan không còn hiệu lực sử dụng.",
  },
};

export function buyerDetailKey(payment?: Payment | null): string {
  if (!payment) return "UNDER_REVIEW";
  if (payment.statusDetail && BUYER_DETAIL[payment.statusDetail])
    return payment.statusDetail;
  if (payment.status === "COMPLETED") return "PAID";
  if (payment.status === "PENDING") return "AWAITING_PAYMENT";
  if (payment.status === "FAILED" || payment.status === "EXPIRED")
    return "FAILED";
  if (payment.status === "REFUND_REQUIRED") return "REFUND_PENDING";
  if (payment.status === "REFUNDED") return "REFUNDED";
  return "UNDER_REVIEW";
}

export function buyerDetail(payment?: Payment | null) {
  return BUYER_DETAIL[buyerDetailKey(payment)] || BUYER_DETAIL.UNDER_REVIEW;
}

export function normalizeMethods(
  capabilities?: PaymentCapabilities | null,
): PaymentMethodCapability[] {
  const list = Array.isArray(capabilities?.methods) ? capabilities.methods : [];
  const allowed = list.filter(
    (m) => m && (m.code === "VNPAY" || m.code === "MOCK"),
  );
  return allowed.sort((a, b) => (a.code === "VNPAY" ? -1 : b.code === "VNPAY" ? 1 : 0));
}

export function methodLabel(code: string) {
  if (code === "VNPAY") return "VNPay";
  if (code === "MOCK") return "Thanh toán mô phỏng (MOCK)";
  if (code === "FREE") return "Miễn phí";
  return code;
}

export const terminalPayment = (status: string) =>
  ["COMPLETED", "FAILED", "EXPIRED", "REFUNDED", "REFUND_REQUIRED"].includes(
    status,
  );

export async function findPayment(reservationId: string, signal?: AbortSignal) {
  try {
    return await request<Payment>(
      `/api/payment/requests/by-reservation/${encodeURIComponent(reservationId)}`,
      { signal },
    );
  } catch (error) {
    // A reservation can exist before its first payment request (or use the mock provider).
    if (error instanceof ApiError && error.status === 404) return null;
    throw error;
  }
}
export async function getReservationDetail(
  reservationId: string,
  signal?: AbortSignal,
): Promise<ReservationDetail | null> {
  try {
    return await request<ReservationDetail>(
      `/api/reservations/${encodeURIComponent(reservationId)}`,
      { signal },
    );
  } catch {
    return null;
  }
}
export const cancelReservation = (reservationId: string) =>
  post<void>(`/api/reservations/${encodeURIComponent(reservationId)}/cancel`, {});
export async function getPaymentCapabilities(
  signal?: AbortSignal,
): Promise<PaymentMethodCapability[] | null> {
  try {
    const data = await request<PaymentCapabilities>(
      "/api/payment/capabilities",
      { signal },
    );
    return normalizeMethods(data);
  } catch {
    return null;
  }
}
export const syncPayment = (txnRef: string) =>
  post<Payment>(`/api/payment/vnpay/sync/${encodeURIComponent(txnRef)}`);

export async function reservationTickets(
  reservationId: string,
  signal: AbortSignal,
) {
  const tickets: Ticket[] = [];
  for (let page = 0; ; page++) {
    const result = await request<Page<Ticket> | Ticket[]>(
      `/api/my/tickets?page=${page}&size=100`,
      { signal },
    );
    tickets.push(
      ...listOf(result).filter(
        (ticket) => ticket.reservationId === reservationId,
      ),
    );
    if (Array.isArray(result) || page + 1 >= result.totalPages) break;
  }
  return tickets;
}
