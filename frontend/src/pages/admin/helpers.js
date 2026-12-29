import { formatMoney } from '../../components/ui/format';
import { errorInfo } from './api';
import { PROVIDER, label } from './labels';

export const money = (cents) => (Number.isFinite(cents) ? formatMoney(cents) : '–');
export const UUID_RE = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

export const isSimulated = (p) => p?.provider === 'MOCK' || p?.provider === 'FREE' || p?.providerEnvironment === 'MOCK_SIMULATED' || p?.providerEnvironment === 'FREE';
export const providerText = (p) => label(PROVIDER, p?.provider);
export const REFUND_REASON_MAX = 500;
export const CASE_REASON_MAX = 1000;

export const CODE_TEXT = {
  METHOD_NOT_ALLOWED: 'Máy chủ Dev chưa có API liệt kê designation (GET /api/checkin/offline/designations). Cần triển khai bản backend mới hơn.',
  OFFLINE_GATE_DISABLED: 'Chế độ quét offline đang tắt trên máy chủ nên không thể thao tác authority.',
  OFFLINE_BUNDLE_NOT_CONFIGURED: 'Máy chủ chưa cấu hình khóa ký gói offline (mặc định an toàn: từ chối).',
  OFFLINE_DESIGNATION_NOT_FOUND: 'Không tìm thấy designation này.',
  OFFLINE_EVIDENCE_REQUIRED: 'Thiếu hoặc sai bằng chứng khi đóng. E1 cần đồng bộ đóng đã được xác nhận đủ; E2 cần mã tham chiếu.',
  OFFLINE_BAD_REQUEST: 'Yêu cầu không hợp lệ. Kiểm tra lại dữ liệu.',
  OFFLINE_INVALID_REQUEST: 'Bộ lọc không hợp lệ.',
  OFFLINE_EVENT_NOT_ELIGIBLE: 'Sự kiện này chưa đủ điều kiện (cần sự kiện đang mở bán).',
  OFFLINE_DEVICE_NOT_ELIGIBLE: 'Thiết bị này chưa đủ điều kiện (cần thiết bị đang hoạt động, đúng sự kiện).',
  OFFLINE_AUTHORITY_EXISTS: 'Thiết bị hoặc sự kiện này đã có designation chưa đóng.',
  OFFLINE_FORBIDDEN_TRANSITION: 'Không thể chuyển sang trạng thái này từ trạng thái hiện tại. Hãy tải lại.',
};
export const offlineError = (e) => { const i = errorInfo(e); return CODE_TEXT[i.code] ? `${CODE_TEXT[i.code]} (${i.code})` : `${i.message}${i.code ? ` (${i.code})` : ''}`; };
