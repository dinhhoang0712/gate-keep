// DEV-only (mounted only when import.meta.env.DEV): every Gate-Keep UI component and state, plus shell demos at
// /__design/shells/:name. Shown data is sample data for design review only, never real records.
import { useState } from 'react';
import { Link, Route, Routes, useParams } from 'react-router-dom';
import {
  Alert, Badge, Button, Card, CardHeader, Checkbox, ChoiceGroup, DateTime, Drawer, EmptyState, ErrorState, Icon, ICON_NAMES, IconButton,
  Input, Modal, Money, PageHeader, Pagination, Radio, Select, Skeleton, StatusChip, STATUS_MAP, Table, Tabs, Textarea, Tooltip, useToast,
} from '../components/ui';
import { AppShell, AuthShell, GateShell, PublicShell } from '../components/layout';

const SWATCHES = {
  brand: ['50', '100', '200', '300', '400', '500', '600', '700', '800', '900', '950'],
  accent: ['50', '100', '200', '400', '500', '600', '700'],
  ink: ['0', '50', '100', '200', '300', '400', '500', '600', '700', '800', '900', '950'],
  success: ['50', '200', '600', '800'], warning: ['50', '200', '600', '800'], danger: ['50', '200', '600', '800'], info: ['50', '200', '600', '800'],
};
const SAMPLE = [
  { id: 1, name: 'Đêm nhạc Sài Gòn', status: 'PUBLISHED', start: '2030-12-01T11:00:00Z', price: 125000000 },
  { id: 2, name: 'Hội thảo Công nghệ & Đổi mới sáng tạo 2030', status: 'DRAFT', start: '2030-12-15T02:30:00Z', price: 0 },
  { id: 3, name: 'Triển lãm nghệ thuật đương đại', status: 'CANCELLED', start: '2031-01-09T13:00:00Z', price: 35050000 },
];
const COLUMNS = [
  { key: 'name', header: 'Sự kiện', primary: true },
  { key: 'status', header: 'Trạng thái', render: (r) => <StatusChip domain="event" value={r.status} /> },
  { key: 'start', header: 'Bắt đầu', render: (r) => <DateTime value={r.start} /> },
  { key: 'price', header: 'Giá vé', align: 'right', render: (r) => <Money cents={r.price} free /> },
];

function Section({ id, title, children }) {
  return (<section id={id} aria-labelledby={`${id}-h`} className="scroll-mt-20"><h2 id={`${id}-h`} className="mb-4 border-b border-ink-200 pb-2 text-xl font-[650] text-ink-950">{title}</h2><div className="flex flex-col gap-6">{children}</div></section>);
}
const Row = ({ children, label }) => (<div><p className="mb-2 text-xs font-bold uppercase tracking-wide text-ink-500">{label}</p><div className="flex flex-wrap items-center gap-3">{children}</div></div>);

function Gallery() {
  const toast = useToast();
  const [modal, setModal] = useState(false);
  const [drawer, setDrawer] = useState(false);
  const [tab, setTab] = useState('a');
  const [page, setPage] = useState(2);
  const [sort, setSort] = useState({ key: 'start', direction: 'asc' });
  const [loading, setLoading] = useState(false);
  const sections = ['tokens', 'type', 'buttons', 'forms', 'status', 'surfaces', 'navigation', 'data', 'overlays', 'feedback', 'format', 'icons', 'shells'];
  return (
    <div className="mx-auto max-w-6xl px-4 py-6 sm:px-6">
      <a href="#gallery-main" className="skip-link">Bỏ qua đến nội dung</a>
      <header className="mb-6"><h1 className="text-3xl font-[650]">Gate-Keep - Thư viện thiết kế <Badge tone="warning" icon="alert">Chỉ môi trường DEV</Badge></h1>
        <p className="mt-1 text-ink-600">Mọi thành phần và trạng thái dùng chung. Dữ liệu chỉ là mẫu để duyệt giao diện.</p>
        <nav aria-label="Mục lục thư viện" className="mt-3 flex flex-wrap gap-2">{sections.map((s) => <a key={s} href={`#${s}`} className="rounded-full border border-ink-300 bg-surface px-3 py-1 text-sm font-semibold text-brand-700 hover:bg-brand-50">{s}</a>)}</nav></header>
      <main id="gallery-main" tabIndex={-1} className="flex flex-col gap-12 outline-none">
        <Section id="tokens" title="Màu sắc (design tokens)">
          {Object.entries(SWATCHES).map(([name, steps]) => (
            <Row key={name} label={name}>{steps.map((s) => (
              <div key={s} className="w-20 text-center text-xs"><div className="h-12 rounded-lg border border-ink-200" style={{ background: `var(--color-${name}-${s})` }} /><span className="font-mono text-ink-700">{name}-{s}</span></div>))}</Row>
          ))}
          <Row label="Đổ bóng và bo góc">{['card', 'raised', 'overlay', 'ticket'].map((s) => <div key={s} className="grid h-20 w-32 place-items-center rounded-xl bg-surface text-sm font-semibold" style={{ boxShadow: `var(--shadow-${s})` }}>shadow-{s}</div>)}
            {['sm', 'md', 'lg', 'xl', '2xl'].map((r) => <div key={r} className="grid h-14 w-20 place-items-center border border-ink-300 bg-surface text-xs font-semibold" style={{ borderRadius: `var(--radius-${r})` }}>{r}</div>)}</Row>
          <Row label="gate (nền tối cho màn soát vé)">{['bg', 'raised', 'line', 'text', 'muted', 'admit', 'deny', 'duplicate', 'provisional-bg', 'provisional-text'].map((n) => (
            <div key={n} className="w-20 text-center text-xs"><div className="h-12 rounded-lg border border-ink-200" style={{ background: `var(--color-gate-${n})` }} /><span className="font-mono text-ink-700">{n}</span></div>))}</Row>
        </Section>
        <Section id="type" title="Kiểu chữ (tiếng Việt)">
          <Card><div className="flex flex-col gap-2">
            <p className="font-display text-4xl font-bold">Đặng Thị Hương - Ưu đãi đặc biệt</p><p className="font-display text-3xl font-semibold">Nguyễn Văn Quyết, Trương Thị Ngọc</p>
            <p className="font-display text-2xl font-semibold">Hội thảo Phát triển Bền vững &amp; Đổi mới</p><p className="font-display text-xl font-semibold">Vé Thường - Khu vực Khán đài A</p>
            <p className="text-lg font-semibold">Be Vietnam Pro 600: Vé Thường - Khu vực Khán đài A</p>
            <p className="num-display text-3xl font-semibold">1.250.000 ₫ · 0123456789</p>
            <p className="text-base">Nội dung chính: Quý khách vui lòng mang theo vé điện tử và giấy tờ tùy thân để được soát vé nhanh chóng tại cổng số 3.</p>
            <p className="text-sm text-ink-600">Chữ phụ: Thời gian hoàn tiền tối đa 7 ngày làm việc kể từ ngày yêu cầu được chấp nhận.</p><p className="text-xs text-ink-600">Chú thích nhỏ: Ắ Ằ Ẳ Ẵ Ặ Ế Ề Ể Ễ Ệ Ố Ồ Ổ Ỗ Ộ Ớ Ờ Ở Ỡ Ợ Ứ Ừ Ử Ữ Ự Ỳ Ỷ Ỹ Ỵ</p>
            <p className="font-mono text-sm">Mã vé: EVH-2030-ABCD-1234</p></div></Card>
        </Section>
        <Section id="buttons" title="Nút">
          {['primary', 'secondary', 'ghost', 'danger', 'accent'].map((v) => (
            <Row key={v} label={v}><Button variant={v}>Tiếp tục</Button><Button variant={v} icon="plus">Thêm mới</Button><Button variant={v} disabled>Vô hiệu</Button>
              <Button variant={v} loading={loading} loadingLabel="Đang gửi" onClick={() => { setLoading(true); setTimeout(() => setLoading(false), 1500); }}>Bấm để tải</Button><Button variant={v} size="sm">Nhỏ</Button></Row>
          ))}
          <Row label="Cỡ lg / xl (Gate)"><Button size="lg">Lớn</Button><Button size="xl" icon="scan">Quét mã</Button></Row>
          <Row label="IconButton (bắt buộc có nhãn)"><IconButton icon="edit" label="Chỉnh sửa" /><IconButton icon="copy" label="Sao chép" variant="secondary" /><IconButton icon="x" label="Xóa" variant="danger" /></Row>
        </Section>
        <Section id="forms" title="Biểu mẫu">
          <div className="grid gap-5 md:grid-cols-2">
            <Input label="Họ và tên" required placeholder="Nguyễn Văn A" help="Như trên giấy tờ tùy thân." />
            <Input label="Email" type="email" required defaultValue="khong-hop-le" error="Email chưa đúng định dạng." />
            <Input label="Tìm kiếm" leadingIcon="search" placeholder="Tên sự kiện, địa điểm" optional />
            <Input label="Mã giảm giá" disabled defaultValue="HETHAN" />
            <Select label="Thành phố" placeholder="Chọn thành phố" options={[{ value: 'hn', label: 'Hà Nội' }, { value: 'hcm', label: 'TP. Hồ Chí Minh' }, { value: 'dn', label: 'Đà Nẵng' }]} />
            <Select label="Loại vé" error="Vui lòng chọn loại vé." options={[]} placeholder="Chọn loại vé" />
            <Textarea label="Mô tả sự kiện" help="Tối đa 2000 ký tự." className="md:col-span-2" wrapperClassName="md:col-span-2" />
            <ChoiceGroup legend="Phương thức nhận vé"><Radio name="r" label="Vé điện tử (QR)" help="Gửi qua email và trong mục Vé của tôi." defaultChecked /><Radio name="r" label="Nhận tại quầy" /></ChoiceGroup>
            <ChoiceGroup legend="Tùy chọn"><Checkbox label="Nhận email nhắc lịch" defaultChecked /><Checkbox label="Tôi đồng ý với điều khoản" /><Checkbox label="Không khả dụng" disabled /></ChoiceGroup>
          </div>
        </Section>
        <Section id="status" title="Nhãn trạng thái (biểu tượng + chữ, không chỉ màu)">
          <Row label="Badge tones">{['neutral', 'brand', 'success', 'warning', 'danger', 'info'].map((t) => <Badge key={t} tone={t} icon="dot">{t}</Badge>)}</Row>
          {Object.entries(STATUS_MAP).map(([domain, map]) => (<Row key={domain} label={domain}>{Object.keys(map).map((k) => <StatusChip key={k} domain={domain} value={k} />)}</Row>))}
        </Section>
        <Section id="surfaces" title="Thẻ và tiêu đề trang">
          <div className="grid gap-4 md:grid-cols-3">
            <Card><CardHeader title="Thẻ cơ bản" description="Nội dung mô tả ngắn." actions={<Button size="sm" variant="secondary">Sửa</Button>} /><p className="text-sm text-ink-700">Phần thân thẻ.</p></Card>
            <Card raised interactive><CardHeader title="Thẻ nổi, có hover" /><p className="text-sm text-ink-700">Dùng cho mục có thể bấm.</p></Card>
            <Card padded={false}><div className="p-4 text-sm">Thẻ không đệm (cho bảng/ảnh).</div></Card>
          </div>
          <Card><PageHeader as="h3" breadcrumb={[{ label: 'Sự kiện', to: '/__design' }, { label: 'Đêm nhạc Sài Gòn', to: '/__design' }, { label: 'Thiết lập' }]} title="Thiết lập sự kiện" status={<StatusChip domain="event" value="PUBLISHED" />}
            description="Tiêu đề h1 duy nhất, đường dẫn có aria-current ở mục cuối." actions={<><Button variant="secondary">Xem trước</Button><Button>Lưu thay đổi</Button></>} /></Card>
        </Section>
        <Section id="navigation" title="Tab và phân trang">
          <Tabs label="Ví dụ tab" value={tab} onChange={setTab} tabs={[{ id: 'a', label: 'Tất cả', count: 12, panel: <p>Danh sách tất cả.</p> }, { id: 'b', label: 'Nháp', count: 3, panel: <p>Danh sách nháp.</p> }, { id: 'c', label: 'Đang bán', panel: <p>Đang bán.</p> }]} />
          <Pagination page={page} pageSize={10} total={87} onPageChange={setPage} />
        </Section>
        <Section id="data" title="Bảng (thành thẻ dưới 768px)">
          <Table caption="Danh sách sự kiện mẫu" columns={COLUMNS.map((c) => (c.key === 'start' ? { ...c, sortable: true } : c))} rows={SAMPLE} sort={sort} onSort={(key) => setSort((s) => ({ key, direction: s.direction === 'asc' ? 'desc' : 'asc' }))} />
          <Table caption="Bảng trống" columns={COLUMNS} rows={[]} empty={<EmptyState icon="calendar" title="Chưa có sự kiện nào" description="Bộ lọc hiện tại không khớp sự kiện nào. Xóa bộ lọc để xem tất cả." action={<Button variant="secondary">Xóa bộ lọc</Button>} />} />
        </Section>
        <Section id="overlays" title="Hộp thoại, ngăn kéo, chú giải, thông báo">
          <Row label="Kích hoạt"><Button onClick={() => setModal(true)}>Mở hộp thoại</Button><Button variant="secondary" onClick={() => setDrawer(true)}>Mở ngăn kéo</Button>
            <Tooltip text="Chú giải bổ sung, hiện khi rê chuột hoặc focus"><Button variant="secondary" icon="info">Rê vào đây</Button></Tooltip>
            {['success', 'info', 'warning', 'danger'].map((t) => <Button key={t} variant="ghost" onClick={() => toast({ tone: t, title: `Thông báo ${t}`, description: 'Tự đóng sau tối thiểu 6 giây.' })}>Toast {t}</Button>)}</Row>
          <Modal open={modal} onClose={() => setModal(false)} title="Hủy sự kiện?" description="Hệ quả: toàn bộ vé đã bán sẽ chuyển sang hoàn tiền và không thể hoàn tác."
            footer={<><Button variant="secondary" onClick={() => setModal(false)}>Giữ sự kiện</Button><Button variant="danger" onClick={() => setModal(false)}>Hủy sự kiện</Button></>}>
            <Input label="Nhập tên sự kiện để xác nhận" data-autofocus /></Modal>
          <Drawer open={drawer} onClose={() => setDrawer(false)} title="Chi tiết đơn hàng" footer={<Button onClick={() => setDrawer(false)}>Xong</Button>}>
            <p className="mb-3 text-sm text-ink-700">Nội dung ngăn kéo cuộn độc lập, focus bị giữ trong ngăn.</p><Input label="Ghi chú" /><Checkbox label="Gửi email xác nhận" /></Drawer>
        </Section>
        <Section id="feedback" title="Tải, trống, lỗi, cảnh báo">
          <div className="grid gap-4 md:grid-cols-2"><Card><Skeleton lines={4} /></Card><Card><div className="flex gap-3"><Skeleton className="size-14 rounded-lg" /><div className="flex-1"><Skeleton className="mb-2 h-5 w-1/2" /><Skeleton lines={2} label="Đang tải thẻ" /></div></div></Card></div>
          <div className="grid gap-4 md:grid-cols-2"><EmptyState icon="ticket" title="Bạn chưa có vé nào" description="Khi đặt vé thành công, vé của bạn sẽ xuất hiện tại đây." action={<Button>Khám phá sự kiện</Button>} />
            <ErrorState title="Không tải được danh sách sự kiện" onRetry={() => toast({ title: 'Đang thử lại…' })} correlationId="a1b2c3d4" /></div>
          <div className="flex flex-col gap-3"><Alert tone="info" title="Thanh toán thử nghiệm">Đơn này dùng cổng MOCK, không phát sinh giao dịch thật.</Alert><Alert tone="success" title="Đã lưu thay đổi" /><Alert tone="warning" title="Cần xác minh email" action={<Button size="sm" variant="secondary">Gửi lại email</Button>}>Cần xác minh email trước khi giữ chỗ.</Alert><Alert tone="danger" title="Thao tác quá nhanh">Thử lại sau 12 giây.</Alert></div>
        </Section>
        <Section id="format" title="Tiền tệ và thời gian">
          <Card><dl className="grid grid-cols-[auto_1fr] gap-x-6 gap-y-2 text-sm">
            <dt className="text-ink-600">125000000 cents</dt><dd><Money cents={125000000} /></dd>
            <dt className="text-ink-600">0 (vé miễn phí)</dt><dd><Money cents={0} free /></dd><dt className="text-ink-600">0 (không phải vé miễn phí)</dt><dd><Money cents={0} /></dd>
            <dt className="text-ink-600">Không có dữ liệu</dt><dd><Money cents={null} /></dd>
            <dt className="text-ink-600">2030-12-01T11:00:00Z</dt><dd><DateTime value="2030-12-01T11:00:00Z" /> (Asia/Ho_Chi_Minh)</dd>
            <dt className="text-ink-600">Chỉ ngày / giờ</dt><dd><DateTime value="2030-12-31T18:00:00Z" mode="date" /> / <DateTime value="2030-12-31T18:00:00Z" mode="time" /></dd></dl></Card>
        </Section>
        <Section id="icons" title="Biểu tượng">
          <div className="grid grid-cols-3 gap-3 sm:grid-cols-6 lg:grid-cols-8">{ICON_NAMES.map((n) => <div key={n} className="flex flex-col items-center gap-1 rounded-lg border border-ink-200 bg-surface p-2 text-xs"><Icon name={n} size={24} /><span className="font-mono text-ink-600">{n}</span></div>)}</div>
        </Section>
        <Section id="shells" title="Khung trang (shell)">
          <ul className="flex flex-wrap gap-2">{[['public', 'PublicShell'], ['auth', 'AuthShell'], ['customer', 'Customer'], ['organizer', 'Organizer'], ['admin', 'Admin'], ['gate', 'GateShell']].map(([k, l]) => <li key={k}><Link className="inline-flex min-h-11 items-center rounded-lg border border-ink-300 bg-surface px-4 font-semibold text-brand-700 hover:bg-brand-50" to={`/__design/shells/${k}`}>{l}</Link></li>)}</ul>
        </Section>
      </main>
    </div>
  );
}

const DEMO = { ADMIN: { fullName: 'Quản Trị Viên', email: 'admin@example.test', roles: ['ADMIN'] }, ORGANIZER: { fullName: 'Nhà Tổ Chức', email: 'org@example.test', roles: ['ORGANIZER'] }, CUSTOMER: { fullName: 'Nguyễn Văn An', email: 'an@example.test', roles: ['CUSTOMER'] } };

function DemoBody({ title }) {
  return (<>
    <PageHeader title={title} description="Nội dung trang nằm trong khung. Chỉ có một h1 cho mỗi trang." breadcrumb={[{ label: 'Trang chủ', to: '/__design' }, { label: title }]} actions={<Button icon="plus">Tạo mới</Button>} />
    <Table caption="Mẫu" columns={COLUMNS} rows={SAMPLE} />
    <div className="mt-6 grid gap-4 md:grid-cols-2"><Card><CardHeader title="Thẻ phụ" /><Skeleton lines={3} /></Card><Alert tone="info" title="Thanh toán thử nghiệm">Không phát sinh giao dịch thật.</Alert></div>
  </>);
}

function ShellDemo() {
  const { name } = useParams();
  switch (name) {
    case 'public': return <PublicShell user={null}><DemoBody title="Khám phá sự kiện" /></PublicShell>;
    case 'auth': return <AuthShell><h1 className="mb-1 text-2xl font-[650]">Đăng nhập</h1><p className="mb-5 text-sm text-ink-600">Dùng email đã đăng ký.</p><div className="flex flex-col gap-4"><Input label="Email" type="email" required /><Input label="Mật khẩu" type="password" required /><Button fullWidth>Đăng nhập</Button><p className="text-center text-sm">Chưa có tài khoản? <Link className="font-semibold text-brand-700 underline" to="/__design">Đăng ký</Link></p></div></AuthShell>;
    case 'customer': return <AppShell variant="customer" user={DEMO.CUSTOMER}><DemoBody title="Vé của tôi" /></AppShell>;
    case 'organizer': return <AppShell variant="organizer" user={DEMO.ORGANIZER}><DemoBody title="Sự kiện của tôi" /></AppShell>;
    case 'admin': return <AppShell variant="admin" user={DEMO.ADMIN}><DemoBody title="Quản trị người dùng" /></AppShell>;
    case 'gate': return (
      <GateShell deviceLabel="Cổng A - Đêm nhạc Sài Gòn" statusItems={[{ key: 'c', icon: 'check', label: 'Đã kết nối', tone: 'ok' }, { key: 'q', icon: 'clock', label: 'Hàng đợi: 3', tone: 'warn' }, { key: 'o', icon: 'wifiOff', label: 'Ngoại tuyến', tone: 'idle' }]}
        actions={<><Button size="xl" variant="accent" icon="scan">Quét mã</Button><Button size="xl" variant="secondary" icon="edit">Nhập tay</Button></>}>
        <h1 className="sr-only">Soát vé</h1>
        <div className="grid min-h-64 place-items-center rounded-2xl border-2 border-warning-200 bg-warning-50 p-6 text-center text-warning-800"><div><Icon name="clock" size={48} className="mx-auto" /><p className="mt-3 text-3xl font-extrabold">Tạm thời: cho vào</p><p className="mt-1 text-lg">Chưa được máy chủ xác nhận.</p></div></div>
      </GateShell>);
    default: return <p className="p-6">Không có khung &quot;{name}&quot;.</p>;
  }
}

export default function DesignGallery() {
  return (<Routes><Route path="shells/:name" element={<ShellDemo />} /><Route path="*" element={<Gallery />} /></Routes>);
}
