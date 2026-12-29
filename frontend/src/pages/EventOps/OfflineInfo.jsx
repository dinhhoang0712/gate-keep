import { Alert } from '../../components/ui';

/** ORG-14: information only. Organizers have no designation API (GAP-20), so no state and no button. */
export default function OfflineInfo() {
  return (
    <Alert tone="info" title="Soát vé khi mất mạng">
      Quản trị viên chỉ định thiết bị được soát vé ngoại tuyến cho từng sự kiện. Mọi lượt quét ngoại tuyến đều là <strong>tạm thời</strong> cho
      đến khi đồng bộ và được máy chủ xác nhận. Liên hệ Quản trị viên nếu cần chuẩn bị trước ngày diễn ra.
    </Alert>
  );
}
