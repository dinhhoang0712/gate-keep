import { Alert, Button, Card, DateTime, Skeleton } from '../../components/ui';
import PurchasePanel from '../buy/PurchasePanel';

/** "Chọn vé" card: sale-window messaging + loading/error around the buy wave's PurchasePanel (reservation, quote, waitlist). */
export default function PurchaseArea({ eventId, sale, ticketTypes, loading, error, onReload }) {
  const note = sale.key === 'upcoming' ? <>Mở bán lúc <DateTime value={sale.opensAt} />.</>
    : sale.key === 'closing' ? <>Đóng bán lúc <DateTime value={sale.closesAt} />.</> : null;
  return (
    <Card as="section" aria-labelledby="tp-h" raised id="chon-ve" className="grid min-w-0 gap-4 lg:sticky lg:top-24">
      <h2 id="tp-h" className="text-xl font-bold text-ink-950">Chọn vé</h2>
      {sale.key !== 'open' && sale.label && <Alert tone={sale.tone === 'neutral' ? 'info' : sale.tone === 'danger' ? 'warning' : sale.tone} title={sale.label}>{note}</Alert>}
      {loading ? <div className="grid gap-3" aria-busy="true" role="status"><span className="sr-only">Đang tải loại vé</span><Skeleton className="h-16" /><Skeleton className="h-16" /></div>
        : error ? <Alert tone="danger" title="Không tải được loại vé" action={<Button size="sm" variant="secondary" onClick={onReload}>Thử lại</Button>}>{error}</Alert>
        : ticketTypes.length === 0 ? <Alert tone="info" title="Chưa có loại vé">Ban tổ chức chưa mở loại vé nào cho sự kiện này.</Alert>
        : <PurchasePanel key={ticketTypes.map((t) => t.ticketTypeId).join()} eventId={eventId} ticketTypes={ticketTypes} eventOpen={sale.onSale} returnTo={`/events/${encodeURIComponent(eventId)}`} />}
    </Card>
  );
}
