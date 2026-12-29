import axiosClient from './axiosClient';

const TIMEOUT = 20000;

export function paymentError(error) {
  const status = error.response?.status;
  if (status === 401) return 'Phiên đăng nhập đã hết hạn. Vui lòng đăng nhập lại.';
  if (status === 403) return 'Bạn không có quyền thực hiện thao tác này.';
  if (status === 404) return 'Không tìm thấy giao dịch với mã đã nhập.';
  if (status === 400) return 'Dữ liệu chưa hợp lệ. Kiểm tra lý do (bắt buộc, tối đa 500 ký tự) và các trường bắt buộc.';
  if (status === 409) return 'Giao dịch không còn đủ điều kiện hoàn tiền, đang chờ xác nhận từ VNPay hoặc thao tác không được phép. Hãy tra cứu lại trạng thái.';
  if (status === 429) return 'Bạn thao tác quá nhanh. Vui lòng thử lại sau.';
  if (!error.response) return 'Không nhận được phản hồi từ máy chủ. Hãy tra cứu lại trạng thái trước khi thử hoàn tiền lần nữa.';
  return error.response.data?.message || error.response.data?.detail || 'Không thể xử lý giao dịch. Vui lòng thử lại sau.';
}

export const adminPaymentService = {
  lookup: (id, signal, kind = 'reservation') => axiosClient.get(kind === 'payment' ? `/api/admin/payments/${encodeURIComponent(id)}` : `/api/admin/payments/by-reservation/${encodeURIComponent(id)}`, { signal, timeout: TIMEOUT }),
  // Full refund only; the reason is required (1..500 characters after trimming) and has no default.
  refund: (paymentId, reason) => {
    const trimmed = typeof reason === 'string' ? reason.trim() : '';
    if (!trimmed || trimmed.length > 500) return Promise.reject(new Error('Cần nhập lý do hoàn tiền (tối đa 500 ký tự).'));
    return axiosClient.post(`/api/payment/requests/${encodeURIComponent(paymentId)}/refund`, { reason: trimmed }, { timeout: TIMEOUT });
  },
  list: (filters = {}, signal) => axiosClient.get('/api/admin/payments', { params: cleanParams(filters), signal, timeout: TIMEOUT }),
  providerEvents: (paymentId, signal) => axiosClient.get(`/api/admin/payments/${encodeURIComponent(paymentId)}/provider-events`, { signal, timeout: TIMEOUT }),
  cases: (filters = {}, signal) => axiosClient.get('/api/admin/payments/financial-cases', { params: cleanParams(filters), signal, timeout: TIMEOUT }),
  caseDetail: (caseId, signal) => axiosClient.get(`/api/admin/payments/financial-cases/${encodeURIComponent(caseId)}`, { signal, timeout: TIMEOUT }),
  acknowledge: (caseId, reason) => axiosClient.post(`/api/admin/payments/financial-cases/${encodeURIComponent(caseId)}/acknowledge`, reason ? { reason } : {}, { timeout: TIMEOUT }),
  disposition: (caseId, body) => axiosClient.post(`/api/admin/payments/financial-cases/${encodeURIComponent(caseId)}/dispositions`, body, { timeout: TIMEOUT }),
};

function cleanParams(filters) {
  return Object.fromEntries(Object.entries(filters).filter(([, value]) => value !== '' && value !== null && value !== undefined && value !== false));
}
