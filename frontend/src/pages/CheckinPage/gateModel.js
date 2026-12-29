// Pure presentation model for the gate (no React). Server outcomes -> result shape + Vietnamese staff copy (wireframe 05-checkin-app §0).
export const OUTCOME_VIEW = {
  ACCEPTED: { kind: 'ADMIT', reason: 'Vé hợp lệ', action: 'Cho khách vào.' },
  DUPLICATE: { kind: 'DUPLICATE', reason: 'Vé đã dùng hết lượt vào', action: 'Không cho vào. Gọi ban tổ chức nếu khách phản đối.' },
  EXPIRED_WINDOW: { kind: 'DENY', reason: 'Ngoài thời gian hiệu lực của vé', action: 'Không cho vào.' },
  WRONG_EVENT: { kind: 'DENY', reason: 'Vé của sự kiện khác', action: 'Hướng khách đến đúng cổng hoặc sự kiện.' },
  TICKET_VOIDED: { kind: 'DENY', reason: 'Vé không còn hiệu lực', action: 'Không cho vào. Mời khách gặp ban tổ chức.' },
  INVALID_SIGNATURE: { kind: 'DENY', reason: 'Mã không hợp lệ', action: 'Quét lại. Lặp lại nhiều lần có thể là vé giả.' },
  EVENT_CANCELLED: { kind: 'DENY', reason: 'Sự kiện đã hủy', action: 'Dừng soát vé và báo ban tổ chức.' },
  EVENT_NOT_ACTIVE: { kind: 'DENY', reason: 'Sự kiện chưa mở soát vé hoặc đã kết thúc', action: 'Dừng soát vé và báo ban tổ chức.' },
};
export const DEVICE_FAULTS = ['DEVICE_REVOKED', 'DEVICE_NOT_FOUND'];

export const outcomeView = (outcome) => OUTCOME_VIEW[outcome] || { kind: 'DENY', reason: 'Kết quả chưa được hỗ trợ', action: 'Không cho vào. Báo ban tổ chức.' };

// Short Vietnamese labels for outcome codes in the history list; always shown next to the raw code.
export const HISTORY_LABEL = { ACCEPTED: 'Cho vào', DUPLICATE: 'Vé đã dùng', ...Object.fromEntries(Object.entries(OUTCOME_VIEW).filter(([k]) => !['ACCEPTED', 'DUPLICATE'].includes(k)).map(([k, v]) => [k, v.reason])),
  DEVICE_REVOKED: 'Thiết bị bị thu hồi', DEVICE_NOT_FOUND: 'Thiết bị không hợp lệ' };

// Local (device) reasons: unknown codes are shown as a generic phrase, never invented.
const LOCAL_REASON = {
  INSIDE_WINDOW: 'Vé trong thời gian hiệu lực',
  LOCAL_DUPLICATE: 'Vé đã vào đủ số lượt trên thiết bị này',
  TICKET_VOIDED: 'Vé nằm trong danh sách vé bị vô hiệu',
  WRONG_EVENT: 'Vé của sự kiện khác',
  BAD_SIGNATURE: 'Chữ ký của gói dữ liệu không khớp khóa đã ghim',
  FINGERPRINT_MISMATCH: 'Vân tay khóa không khớp',
  NO_PINNED_KEY: 'Chưa nhập khóa xác minh',
  NO_AUTHORITY: 'Thiết bị chưa được chỉ định soát vé ngoại tuyến',
  NETWORK: 'Không kết nối được máy chủ',
  NOT_PREPARED: 'Chưa chuẩn bị',
  PREPARING: 'Đang chuẩn bị',
  AUTHORITY_REVOKED: 'Quyền soát vé ngoại tuyến đã bị thu hồi',
  QUEUE_FAILED: 'Không lưu được lượt quét vào hàng đợi',
  STORAGE_UNAVAILABLE: 'Trình duyệt không cho phép lưu trữ bền',
  ROLE_SECONDARY: 'Thiết bị đang mở ở một tab khác. Đóng tab đó để tiếp tục',
  UNCALIBRATED: 'Chưa đồng bộ đồng hồ với máy chủ',
  CALIBRATION_LOST: 'Mất mốc đồng hồ',
  LEASE_EXPIRED: 'Hết thời hạn ngoại tuyến',
  UNCERTAIN: 'Đồng hồ thiết bị lệch hoặc không chắc chắn',
};
export function localReasonText(code) {
  if (!code) return 'Không đạt kiểm tra cục bộ';
  const c = String(code);
  return LOCAL_REASON[c] || (c.startsWith('HTTP_') ? 'Máy chủ từ chối yêu cầu' : c.startsWith('AUTHORITY_') ? 'Quyền ngoại tuyến không còn hiệu lực' : 'Không đạt kiểm tra cục bộ');
}

export const PHASE_LABEL = { OFF: 'Chưa chuẩn bị', PREPARING: 'Đang chuẩn bị…', READY: 'Sẵn sàng ngoại tuyến', DEGRADED: 'Suy giảm — không quyết định ngoại tuyến', TERMINATED: 'Quyền ngoại tuyến đã chấm dứt' };

/** Clock-skew banner: only meaningful once the device was prepared. Returns null when the clock is fine. */
export function clockWarning(status) {
  if (!status || status.phase === 'OFF' || !status.clockState || status.clockState === 'CALIBRATED') return null;
  return `Đồng hồ thiết bị không đáng tin (${status.clockState}). Không thể cho vào tạm thời cho đến khi có mạng để hiệu chỉnh lại.`;
}

export const shortId = (id) => (id ? String(id).slice(0, 8) : '—');
export const fmtTime = (v) => (v ? new Date(v).toLocaleTimeString('vi-VN', { timeZone: 'Asia/Ho_Chi_Minh' }) : '');
export const fmtDateTime = (v) => (v ? new Date(v).toLocaleString('vi-VN', { timeZone: 'Asia/Ho_Chi_Minh' }) : '');
