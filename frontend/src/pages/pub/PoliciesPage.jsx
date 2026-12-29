import { Link } from 'react-router-dom';
import { Alert, Card, Icon, PageHeader } from '../../components/ui';

const SECTIONS = [
  { id: 'hold', icon: 'clock', title: 'Giữ chỗ và hết hạn', body: (<>
    <p>Khi bạn bấm giữ vé, hệ thống giữ chỗ cho bạn trong một khoảng thời gian giới hạn để hoàn tất thanh toán. Thời hạn chính xác hiển thị trên trang thanh toán ngay sau khi giữ chỗ; hết hạn mà chưa thanh toán, vé được trả lại kho.</p>
    <p>Mỗi tài khoản chỉ được giữ tối đa 10 vé chưa thanh toán cùng lúc. Với loại vé gói, giới hạn tính theo số vé thực tế trong gói.</p>
  </>) },
  { id: 'payment', icon: 'wallet', title: 'Thanh toán thử nghiệm', body: (<>
    <p>Hệ thống hiện chạy thanh toán mô phỏng (mô phỏng hoặc miễn phí). <strong>Không thu tiền thật</strong> và không có khoản tiền thật nào được hoàn lại; mọi biên nhận chỉ là biên nhận thử nghiệm.</p>
  </>) },
  { id: 'transfer', icon: 'swap', title: 'Chuyển nhượng vé', body: (<>
    <p>Chủ vé có thể chuyển vé cho người khác khi vé chưa được dùng để vào cổng và còn trước mốc giờ chuyển nhượng của sự kiện. Mỗi vé gốc được chuyển tối đa 2 lần.</p>
    <p>Khi chuyển, vé cũ bị vô hiệu ngay lập tức và người nhận được vé mới với mã QR mới. Việc chuyển nhượng không làm thay đổi số tiền đã thanh toán.</p>
  </>) },
  { id: 'checkin', icon: 'scan', title: 'Vào cổng', body: (<>
    <p>Mỗi vé có mã QR có chữ ký. Nhân viên soát vé quét mã tại cổng; vé đã dùng hết số lượt vào sẽ bị từ chối. Khi thiết bị soát vé mất mạng, kết quả ngoại tuyến chỉ là <strong>tạm thời</strong> và được đối chiếu với máy chủ khi có mạng trở lại.</p>
  </>) },
  { id: 'cancel', icon: 'ban', title: 'Sự kiện bị hủy', body: (<>
    <p>Khi ban tổ chức hủy sự kiện, trang sự kiện hiển thị trạng thái “Đã hủy” và lý do hủy do ban tổ chức cung cấp; không thể giữ thêm vé. Cách xử lý đối với vé đã mua do quản trị viên xem xét theo từng trường hợp.</p>
  </>) },
];

export default function PoliciesPage() {
  return (
    <div className="mx-auto grid max-w-3xl gap-6 [&>header]:mb-0">
      <PageHeader title="Chính sách vé và hoàn tiền" description="Những quy tắc chính khi mua, giữ, chuyển nhượng và dùng vé trên Gate-Keep." breadcrumb={[{ label: 'Trang chủ', to: '/' }, { label: 'Chính sách vé' }]} />
      <Alert tone="info" title="Trang này đang được hoàn thiện">Các mục dưới đây mô tả hành vi hiện có của hệ thống. Mục hoàn tiền còn chờ xác nhận nội dung và chưa có cam kết nào.</Alert>
      <nav aria-label="Mục lục" className="rounded-xl border border-ink-200 bg-surface p-4">
        <ul className="grid gap-1 sm:grid-cols-2">
          {[...SECTIONS.slice(0, 4), { id: 'refund', title: 'Hoàn tiền' }, SECTIONS[4]].map((s) => (
            <li key={s.id}><a href={`#${s.id}`} className="inline-flex min-h-11 items-center font-medium text-brand-700 underline-offset-2 hover:underline">{s.title}</a></li>
          ))}
        </ul>
      </nav>
      {SECTIONS.slice(0, 4).map((s) => <PolicyCard key={s.id} {...s} />)}
      <Card as="section" id="refund" aria-labelledby="h-refund" className="scroll-mt-24 border-dashed">
        <h2 id="h-refund" className="mb-3 flex items-center gap-2 text-xl font-bold text-ink-950"><Icon name="undo" size={22} className="text-brand-700" />Hoàn tiền</h2>
        <Alert tone="warning" title="Nội dung chờ xác nhận">Quy định hoàn tiền (thời hạn, ai là người khởi xướng) chưa được duyệt nên chưa được công bố ở đây. Chúng tôi sẽ không nêu mốc thời gian hay cam kết nào trước khi có xác nhận.</Alert>
      </Card>
      <PolicyCard {...SECTIONS[4]} />
      <p className="text-sm text-ink-600">Thông tin liên hệ hỗ trợ: <span className="font-medium text-ink-800">chưa có nội dung</span>. <Link to="/events" className="font-semibold text-brand-700 underline-offset-2 hover:underline">Quay lại khám phá sự kiện</Link></p>
    </div>
  );
}

function PolicyCard({ id, icon, title, body }) {
  return (
    <Card as="section" id={id} aria-labelledby={`h-${id}`} className="scroll-mt-24">
      <h2 id={`h-${id}`} className="mb-3 flex items-center gap-2 text-xl font-bold text-ink-950"><Icon name={icon} size={22} className="text-brand-700" />{title}</h2>
      <div className="grid gap-3 text-base leading-relaxed text-ink-700">{body}</div>
    </Card>
  );
}
