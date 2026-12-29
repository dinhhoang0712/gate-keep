// DEV-only (mounted at /__design-extra when import.meta.env.DEV): WP-DSL1b building blocks and all their states.
// Sample data for design review only, never real records.
import { useEffect, useMemo, useState } from 'react';
import QRCode from 'qrcode';
import { Button } from '../components/ui';
import {
  BarChart, Combobox, ConfirmDialog, CopyField, Countdown, DataToolbar, DateTimeField, DonutRatio, EventCard, FileDropzone, FilterBar, JsonViewer, KeyValueList,
  LineChart, NetworkStatus, OfflineBanner, PageSection, QuantityStepper, ResultPanel, SegmentedControl, Sparkline, StatCard, StepIndicator, StubCard, TicketQrCard,
  Timeline, fromLocalInputValue, toLocalInputValue, useAudioCue, useHaptics, useMediaQuery, usePrefersReducedMotion,
} from '../components/ui/extra';

const DAY = 86400000;
const CITIES = [
  { value: 'hn', label: 'Hà Nội', description: '12 địa điểm' }, { value: 'hcm', label: 'TP. Hồ Chí Minh', description: '31 địa điểm' }, { value: 'dn', label: 'Đà Nẵng', description: '6 địa điểm' },
  { value: 'hp', label: 'Hải Phòng', description: '3 địa điểm', disabled: true }, { value: 'ct', label: 'Cần Thơ' }, { value: 'dl', label: 'Đà Lạt' },
];
const AUDIT_JSON = { action: 'CHECKIN_ADMIT', actor: { id: 'u-17', role: 'GATE_STAFF' }, ticket: { code: 'EH-C543A2-0001', serial: 7 }, tags: ['gate-a', 'offline'], note: '<img src=x onerror=alert(1)>', ok: true, retries: 0, parent: null, long: 'x'.repeat(300) };
const LABELS = ['T2', 'T3', 'T4', 'T5', 'T6', 'T7', 'CN'];
const vnd = (v) => `${(v / 1000).toLocaleString('vi-VN')}k`;

function QrSlot({ text }) {
  const [src, setSrc] = useState('');
  useEffect(() => { QRCode.toDataURL(text, { margin: 1, width: 104 }).then(setSrc); }, [text]);
  return src ? <img src={src} alt={`Mã QR của vé ${text}`} width="104" height="104" /> : <div className="size-[104px]" />;
}

function Demo({ title, children }) {
  return <div className="min-w-0"><p className="mb-2 text-xs font-bold uppercase tracking-wide text-ink-500">{title}</p>{children}</div>;
}

export default function DesignGalleryExtra() {
  const reduced = usePrefersReducedMotion();
  const wide = useMediaQuery('(min-width: 48rem)');
  const haptics = useHaptics(); const audio = useAudioCue();
  const [base] = useState(() => Date.now());
  const [cdKey, setCdKey] = useState(0);
  const [cdExpired, setCdExpired] = useState(0);
  const [qty, setQty] = useState(2);
  const [step, setStep] = useState('pay');
  const [city, setCity] = useState('');
  const [view, setView] = useState('chart');
  const [result, setResult] = useState('ADMIT');
  const [auth, setAuth] = useState(true);
  const [dt, setDt] = useState(() => toLocalInputValue(new Date(base + 40 * DAY).toISOString()));
  const [confirm, setConfirm] = useState(false);
  const [chips, setChips] = useState([{ id: 'music', label: 'Âm nhạc', active: true }, { id: 'tech', label: 'Công nghệ' }, { id: 'free', label: 'Miễn phí' }]);
  const [search, setSearch] = useState('');
  const [selected, setSelected] = useState(0);
  const [net, setNet] = useState({ online: true, sync: 'idle' });
  const expires = useMemo(() => new Date(base + 6 * 60000).toISOString(), [base]);
  const iso = (d) => new Date(base + d * DAY).toISOString();
  const steps = [{ id: 'pick', label: 'Chọn vé' }, { id: 'info', label: 'Thông tin' }, { id: 'pay', label: 'Thanh toán' }, { id: 'done', label: 'Hoàn tất' }];
  const bars = LABELS.map((label, i) => ({ label, value: [120, 340, 280, 510, 460, 820, 640][i] * 1000 }));

  return (
    <div className="mx-auto max-w-6xl px-4 py-6 sm:px-6">
      <header className="mb-8"><h1 className="text-3xl font-bold">Gate-Keep - Khối giao diện bổ sung <span className="ml-2 rounded-full border border-warning-200 bg-warning-50 px-2.5 py-0.5 align-middle text-xs font-semibold text-warning-800">Chỉ môi trường DEV</span></h1>
        <p className="mt-1 text-ink-600">Dữ liệu mẫu để duyệt giao diện. Chuyển động giảm: <b data-testid="reduced">{String(reduced)}</b> · màn rộng: <b>{String(wide)}</b></p></header>
      <main className="flex flex-col gap-14">
        <PageSection title="Thẻ sự kiện và cuống vé" eyebrow="Thẻ">
          <div className="grid gap-6 sm:grid-cols-2 lg:grid-cols-3">
            <EventCard to="#" title="Đêm nhạc Hà Nội Live 2027 với dàn nghệ sĩ khách mời đặc biệt" startsAt={iso(12)} endsAt={iso(12.2)} venue="Nhà hát Hồ Gươm, Hà Nội" category="Âm nhạc" bannerUrl="/images/auth-side.jpg" fromPriceCents={25000000} now={base} />
            <EventCard to="#" title="Techconnect Summit 2027 (không ảnh, không giá)" startsAt={iso(40)} venue="GEM Center, TP. Hồ Chí Minh" category="Công nghệ" now={base} />
            <EventCard to="#" title="Workshop miễn phí: làm quen với vẽ màu nước" startsAt={iso(3)} salesStartAt={iso(1)} venue="Cà phê Sách, Đà Nẵng" category="Workshop" fromPriceCents={0} now={base} />
            <EventCard to="#" title="Sài Gòn Jazz Under The Stars" startsAt={iso(-9)} endsAt={iso(-9)} venue="Công viên Tao Đàn" category="Âm nhạc" bannerUrl="/images/auth-side.jpg" now={base} />
            <EventCard to="#" title="Đêm hội đã hủy" startsAt={iso(20)} status="CANCELLED" venue="Nhà văn hóa Thanh Niên" now={base} />
            <EventCard to="#" title="Vé đã bán hết cho đêm diễn tối nay" startsAt={new Date(base + 6 * 3600000).toISOString()} soldOut venue="Rạp Hòa Bình" now={base} />
          </div>
          <StubCard date={iso(12)} side={<><p className="text-xs font-bold uppercase tracking-wide text-brand-700">Cuống vé</p><p className="font-mono text-xs">EH-0001</p></>}>
            <p className="text-xs font-bold uppercase tracking-[0.09em] text-brand-700">Vé điện tử · Âm nhạc</p><h3 className="text-xl font-bold">StubCard cơ bản</h3><p className="text-sm text-ink-600">Phần chính bên trái, cuống bên phải, hai khuyết cắt bằng mask.</p>
          </StubCard>
        </PageSection>

        <PageSection title="Vé và mã QR" eyebrow="Vé của tôi" description="Mã QR luôn đến từ máy chủ; thẻ chỉ chứa chỗ đặt (children).">
          <div className="grid gap-6 lg:grid-cols-2">
            <TicketQrCard state="ISSUED" kicker="Vé điện tử · Âm nhạc" title="Đêm nhạc Hà Nội Live 2027" startsAt={iso(12)} venue="Nhà hát Hồ Gươm, Hà Nội" fields={[{ label: 'Loại vé', value: 'Vé Tiêu chuẩn' }, { label: 'Người giữ vé', value: 'Nguyễn Minh Anh' }, { label: 'Mã vé', value: 'EH-C543A2-0001', mono: true }]} actions={<Button variant="secondary" size="sm">Chuyển nhượng</Button>}><QrSlot text="EH-C543A2-0001" /></TicketQrCard>
            <TicketQrCard state="ISSUED" canDisplayQr={false} qrUnavailableReason="Mã QR chưa sẵn sàng. Thử lại sau ít phút." kicker="Vé sinh viên" title="Techconnect Summit 2027" startsAt={iso(40)} venue="GEM Center" fields={[{ label: 'Loại vé', value: 'Sinh viên' }]}><QrSlot text="never-rendered" /></TicketQrCard>
            {['USED', 'CANCELLED', 'TRANSFERRED', 'EXPIRED', 'REFUND_PROTECTED'].map((s) => <TicketQrCard key={s} state={s} kicker="Vé VIP" title={`Sài Gòn Jazz (${s})`} startsAt={iso(-9)} venue="Công viên Tao Đàn" fields={[{ label: 'Mã vé', value: `EH-F635DA-${s.length}`, mono: true }]}><QrSlot text="hidden" /></TicketQrCard>)}
          </div>
        </PageSection>

        <PageSection title="Đặt vé" eyebrow="Thanh toán">
          <div className="grid gap-6 lg:grid-cols-2">
            <Demo title="Các bước (bấm để đổi)"><StepIndicator steps={steps} current={step} /><div className="mt-3 flex flex-wrap gap-2">{steps.map((s) => <Button key={s.id} size="sm" variant="secondary" onClick={() => setStep(s.id)}>{s.label}</Button>)}</div></Demo>
            <Demo title="Số lượng vé"><QuantityStepper label="Vé Tiêu chuẩn" value={qty} onChange={setQty} min={0} max={4} maxReason="Tối đa 4 vé mỗi đơn" /></Demo>
          </div>
          <div className="grid gap-4 md:grid-cols-2">
            <Demo title="Đếm ngược giữ chỗ (đồng hồ thật, 6 phút)"><Countdown key={cdKey} expiresAt={expires} serverNow={new Date(base).toISOString()} onExpire={() => setCdExpired((n) => n + 1)} expiredAction={<Button size="sm" onClick={() => setCdKey((k) => k + 1)}>Chọn lại</Button>} /><p className="mt-2 text-xs text-ink-500">onExpire đã gọi: <b data-testid="expire-count">{cdExpired}</b></p></Demo>
            <Demo title="Đang xác nhận thanh toán (đóng băng)"><Countdown frozen expiresAt={expires} serverNow={new Date(base).toISOString()} /></Demo>
            {[['attention', 100], ['final', 20], ['expired', 0], ['notice', 200]].map(([n, s]) => <Demo key={n} title={`Giai đoạn tĩnh: ${n}`}><Countdown expiresAt={new Date(base + s * 1000).toISOString()} serverNow={new Date(base).toISOString()} expiredAction={<Button size="sm">Chọn lại</Button>} /></Demo>)}
          </div>
        </PageSection>

        <PageSection title="Số liệu và biểu đồ" eyebrow="Tổ chức">
          <div className="grid gap-4 sm:grid-cols-2 lg:grid-cols-4">
            <StatCard label="Vé đã bán" icon="ticket" value={1284} countUp delta={{ text: '+12%', direction: 'up' }} hint="so với tuần trước" />
            <StatCard label="Doanh thu" icon="wallet" value="1.250.000 ₫" delta={{ text: '-3%', direction: 'down' }} />
            <StatCard label="Đã check-in" icon="scan" value="642" hint="trên 1.284 vé" delta={{ text: 'Không đổi', direction: 'flat' }} />
            <StatCard label="Đang tải" loading />
          </div>
          <div className="flex items-center gap-3 text-sm">Vé bán 7 ngày <Sparkline data={[3, 5, 4, 9, 7, 12, 15]} label="Vé bán 7 ngày qua: tăng từ 3 lên 15" /> <b>15 vé/ngày</b></div>
          <SegmentedControl label="Kiểu hiển thị" value={view} onChange={setView} options={[{ value: 'chart', label: 'Biểu đồ', icon: 'star' }, { value: 'line', label: 'Đường' }, { value: 'donut', label: 'Tỉ lệ' }]} />
          <div className="grid gap-6 lg:grid-cols-2">
            <div className="rounded-xl border border-ink-200 bg-surface p-4"><h3 className="mb-2 font-bold">Doanh thu theo ngày</h3>{view === 'donut' ? <DonutRatio value={642} total={1284} label="Đã check-in" caption="642 trên 1.284 vé" /> : <BarChart title="Doanh thu theo ngày trong tuần" data={bars} formatValue={vnd} unit="₫" />}</div>
            <div className="rounded-xl border border-ink-200 bg-surface p-4"><h3 className="mb-2 font-bold">Vé bán và hoàn</h3><LineChart title="Vé bán và hoàn trong tuần" labels={LABELS} series={[{ name: 'Bán', values: [4, 9, 7, 15, 12, 22, 18] }, { name: 'Hoàn', values: [0, 1, null, 2, 1, 3, 1] }]} /></div>
            <div className="rounded-xl border border-ink-200 bg-surface p-4"><h3 className="mb-2 font-bold">Trống</h3><BarChart title="Không dữ liệu" data={[]} /></div>
            <div className="rounded-xl border border-ink-200 bg-surface p-4"><h3 className="mb-2 font-bold">Nhiều phần</h3><DonutRatio label="Trạng thái vé" segments={[{ label: 'Hợp lệ', value: 120, cls: 'stroke-brand-600' }, { label: 'Đã dùng', value: 80, cls: 'stroke-success-600' }, { label: 'Đã hủy', value: 20, cls: 'stroke-danger-600' }]} /></div>
          </div>
        </PageSection>

        <PageSection title="Nhật ký, dữ liệu và sao chép" eyebrow="Quản trị">
          <div className="grid gap-6 lg:grid-cols-2">
            <Timeline items={[{ id: 1, at: iso(-1), title: 'Cho vào: Vé Tiêu chuẩn', description: 'Cổng A · Lượt vào 1/1', tone: 'success', icon: 'check', toneLabel: 'Thành công' }, { id: 2, at: iso(-1.1), title: 'Quét lặp', description: 'Vé đã vào trước đó 19:41:52', tone: 'warning', icon: 'alert', toneLabel: 'Cảnh báo', meta: <span className="font-mono">corr: 9f2c-77aa</span> }, { id: 3, at: iso(-2), title: 'Đồng bộ ngoại tuyến', tone: 'info', icon: 'refresh' }]} />
            <div className="grid gap-4"><KeyValueList columns={2} items={[{ label: 'Mã sự kiện', value: 'evt-7f3a-2c91', mono: true }, { label: 'Trạng thái', value: 'Đang mở bán' }, { label: 'Ghi chú', value: '' }, { label: 'Địa chỉ rất dài', value: 'Số 1 đường Lý Thái Tổ, Phường Lý Thái Tổ, Quận Hoàn Kiếm, Thành phố Hà Nội' }]} /><KeyValueList layout="inline" items={[{ label: 'Tạm tính', value: '500.000 ₫' }, { label: 'Phí', value: '0 ₫' }]} /></div>
          </div>
          <div className="grid gap-6 lg:grid-cols-2"><CopyField label="Mã tham chiếu" value="REF-2027-0001-ABCD" help="Gửi mã này khi liên hệ hỗ trợ." /><JsonViewer value={AUDIT_JSON} title="Payload audit" /></div>
          <JsonViewer value="{ không phải json" title="JSON lỗi" />
        </PageSection>

        <PageSection title="Biểu mẫu" eyebrow="Nhập liệu">
          <div className="grid gap-6 md:grid-cols-2">
            <FileDropzone label="Ảnh bìa sự kiện" onChange={() => {}} />
            <div className="grid content-start gap-5">
              <DateTimeField label="Bắt đầu" value={dt} onChange={setDt} required help={`ISO: ${fromLocalInputValue(dt)}`} />
              <Combobox label="Thành phố" options={CITIES} value={city} onChange={setCity} placeholder="Gõ để tìm, ví dụ: ha noi" />
            </div>
          </div>
          <FilterBar search={search} onSearch={setSearch} chips={chips} onToggleChip={(id) => setChips((cs) => cs.map((c) => (c.id === id ? { ...c, active: !c.active } : c)))} onReset={() => { setChips((cs) => cs.map((c) => ({ ...c, active: false }))); setSearch(''); }} summary={`Từ khóa: "${search}" · ${chips.filter((c) => c.active).length} bộ lọc`} />
          <DataToolbar total="128 vé" actions={<Button size="sm" icon="plus">Tạo mới</Button>} selectedCount={selected} selectionActions={<Button size="sm" variant="danger" onClick={() => setSelected(0)}>Vô hiệu hóa</Button>}><Button size="sm" variant="secondary" onClick={() => setSelected(3)}>Chọn 3 dòng</Button></DataToolbar>
          <div><Button variant="danger" onClick={() => setConfirm(true)}>Hủy sự kiện…</Button>
            <ConfirmDialog open={confirm} onClose={() => setConfirm(false)} title="Hủy sự kiện này?" description="Đêm nhạc Hà Nội Live 2027" consequences={['Mọi vé đã bán sẽ được hoàn tiền.', 'Khách hàng nhận email thông báo.']} typedConfirm="Đêm nhạc Hà Nội Live 2027" confirmLabel="Hủy sự kiện" onConfirm={async () => { await new Promise((r) => setTimeout(r, 400)); setConfirm(false); }} /></div>
        </PageSection>

        <section aria-labelledby="gate-h" className="rounded-2xl bg-[#0d1518] p-4 text-[#f3f1ec] sm:p-6">
          <h2 id="gate-h" className="mb-1 text-2xl font-bold">Cổng check-in (nền tối)</h2>
          <p className="mb-4 text-sm text-[#a9b8c0]">Mạng, kết quả bốn dạng, cài đặt rung / âm báo (mặc định tắt).</p>
          <div className="mb-4 flex flex-wrap items-center gap-3"><NetworkStatus dark online={net.online} pending={net.online ? 0 : 3} />
            <Button size="sm" variant="secondary" onClick={() => setNet({ online: !net.online, sync: net.online ? 'idle' : 'syncing' })}>{net.online ? 'Giả lập mất mạng' : 'Có mạng lại'}</Button>
            {net.sync === 'syncing' && <Button size="sm" variant="secondary" onClick={() => setNet({ online: true, sync: 'synced' })}>Xong đồng bộ</Button>}</div>
          <div className="mb-4 overflow-hidden rounded-xl"><OfflineBanner online={net.online} pending={3} syncState={net.sync} /></div>
          <div className="mb-4 flex flex-wrap gap-2" role="group" aria-label="Chọn kết quả mẫu">
            {[['ADMIT', true], ['ADMIT', false], ['DENY', true], ['DUPLICATE', true], ['PROVISIONAL_DENY', false]].map(([k, a]) => <button key={`${k}${a}`} type="button" onClick={() => { setResult(k); setAuth(a); }} className="min-h-11 rounded-xl border-2 border-[#4a5f6b] px-4 text-sm font-bold text-white hover:bg-[#16222a] focus-visible:outline-3 focus-visible:outline-[#f2b93b]">{k}{a ? '' : ' · không chính thức'}</button>)}
          </div>
          <div className="mx-auto max-w-sm" data-testid="result-demo"><ResultPanel result={result} authoritative={auth} entryNo={1} entryLimit={1} ticketType="Vé Tiêu chuẩn" code="EH-C543A2-0001" reason={result === 'DENY' ? 'Mã không hợp lệ' : undefined} previousAt="Đã vào lúc 19:41:52 · Cổng A" action={result === 'DENY' ? 'Quét lại. Nếu lặp lại nhiều lần, báo ban tổ chức.' : undefined} /></div>
          <h3 className="mb-3 mt-8 text-lg font-bold">Bốn dạng cạnh nhau</h3>
          <div className="grid gap-4 sm:grid-cols-2 xl:grid-cols-4" data-testid="result-all">
            <ResultPanel result="ADMIT" entryNo={1} entryLimit={1} ticketType="Vé Tiêu chuẩn" code="EH-C543A2-0001" motion={false} />
            <ResultPanel result="PROVISIONAL_ADMIT" ticketType="Vé Tiêu chuẩn" code="EH-C543A2-0002" motion={false} />
            <ResultPanel result="DENY" reason="Mã không hợp lệ" action="Quét lại. Nếu lặp lại nhiều lần, báo ban tổ chức." motion={false} />
            <ResultPanel result="DUPLICATE" previousAt="Đã vào lúc 19:41:52 · Cổng A" action="Không cho vào. Gọi ban tổ chức nếu khách phản đối." ticketType="Vé Tiêu chuẩn" code="EH-C543A2-0001" motion={false} />
          </div>
          <div className="mt-4 flex flex-wrap gap-6 text-sm">
            <label className="flex min-h-11 items-center gap-2"><input type="checkbox" checked={haptics.enabled} onChange={(e) => haptics.setEnabled(e.target.checked)} className="size-5" /> Rung khi quét {!haptics.supported && <span className="text-[#a9b8c0]">(thiết bị này không hỗ trợ)</span>}</label>
            <label className="flex min-h-11 items-center gap-2"><input type="checkbox" checked={audio.enabled} onChange={(e) => audio.setEnabled(e.target.checked)} className="size-5" /> Âm báo khi quét</label>
          </div>
        </section>
      </main>
    </div>
  );
}
