import { Link, useLocation } from 'react-router-dom';
import { Alert, Button, Card, EmptyState, Money, PageHeader } from '../../components/ui';
import { Countdown, StepIndicator, KeyValueList } from '../../components/ui/extra';
import { STEPS } from './steps';

/** Only reached when the provider returned a paymentUrl (not MOCK/FREE). Leaving this page is NOT a payment: the result page re-reads the server. */
export default function PaymentGatewayPage() {
  const s = useLocation().state || {};
  const safeUrl = typeof s.paymentUrl === 'string' && /^https:\/\//i.test(s.paymentUrl) ? s.paymentUrl : '';
  const wrap = (c) => <div className="mx-auto w-full max-w-3xl px-4 py-6 sm:py-8"><PageHeader title="Chuyển sang cổng thanh toán" breadcrumb={[{ label: 'Sự kiện', to: '/events' }, { label: 'Cổng thanh toán' }]} /><StepIndicator className="my-5" steps={STEPS} current="pay" />{c}</div>;
  if (!s.txnRef || !safeUrl) return wrap(<EmptyState icon="wallet" title="Không có giao dịch cần chuyển tiếp" description="Hãy bắt đầu lại từ đơn đặt chỗ của bạn." action={<Link className="font-semibold text-brand-700 underline" to="/me/tickets">Vé của tôi</Link>} />);
  const resultUrl = `/payment-result?reservationId=${encodeURIComponent(s.reservationId || '')}&vnp_TxnRef=${encodeURIComponent(s.txnRef)}`;
  return wrap(
    <div className="space-y-5">
      {s.expiresAt && <Countdown expiresAt={s.expiresAt} />}
      <Card><KeyValueList layout="inline" items={[{ label: 'Sự kiện', value: s.eventName }, { label: 'Số tiền', value: <Money cents={s.amountCents} free /> }, { label: 'Mã giao dịch', value: s.txnRef, mono: true }]} /></Card>
      <Alert tone="info" title="Bạn sẽ rời Gate-Keep">Hoàn tất thanh toán trên cổng của nhà cung cấp. Sau đó quay lại đây; trạng thái chỉ được tính khi máy chủ xác nhận.</Alert>
      <div className="flex flex-col gap-3 sm:flex-row">
        <a href={safeUrl} rel="noopener noreferrer"><Button size="lg" icon="wallet" className="w-full sm:w-auto">Đến cổng thanh toán</Button></a>
        <Link to={resultUrl} className="inline-flex min-h-11 items-center justify-center font-semibold text-brand-700 underline">Tôi đã thanh toán, kiểm tra kết quả</Link>
      </div>
    </div>);
}
