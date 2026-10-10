import { useEffect, useState } from 'react';
import { downloadCsv, getEventReport } from '../../api/manage';
import type { EventReport } from '../../api/types';
import { formatVnd } from '../../utils/format';

export function ReportTab({ eventId }: { eventId: string }) {
  const [report, setReport] = useState<EventReport | null>(null);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    getEventReport(eventId).then(setReport).catch((e: Error) => setError(e.message));
  }, [eventId]);

  async function download(kind: 'attendees' | 'payments') {
    setError(null);
    try {
      await downloadCsv(eventId, kind);
    } catch (e) {
      setError((e as Error).message);
    }
  }

  if (!report) return <div className="page-status">{error ?? 'Loading...'}</div>;
  const t = report.totals;

  return (
    <div>
      <div className="stat-grid">
        <div className="card"><h2>{formatVnd(t.netRevenueCents)}</h2><p>Net revenue</p></div>
        <div className="card"><h2>{formatVnd(t.refundedCents)}</h2><p>Refunded</p></div>
        <div className="card"><h2>{formatVnd(t.couponDiscountCents)}</h2><p>Given away in coupons</p></div>
        <div className="card"><h2>{t.ticketsIssued}</h2><p>Valid tickets ({t.guestTickets} guest)</p></div>
        <div className="card"><h2>{t.checkedIn}</h2><p>Checked in ({t.noShow} not yet / no-show)</p></div>
        <div className="card"><h2>{t.refunded} / {t.voided}</h2><p>Refunded / voided tickets</p></div>
      </div>

      <h2>By ticket type</h2>
      <table className="table">
        <thead>
          <tr><th>Type</th><th>Price</th><th>Quota</th><th>Valid</th><th>Held</th><th>Left</th><th>Checked in</th><th>Revenue</th></tr>
        </thead>
        <tbody>
          {report.ticketTypes.map((l) => (
            <tr key={l.ticketTypeId}>
              <td>{l.name}</td><td>{formatVnd(l.priceCents)}</td><td>{l.quota}</td><td>{l.issued}</td><td>{l.reserved}</td><td>{l.remaining}</td>
              <td>{l.checkedIn}</td><td>{formatVnd(l.revenueCents)}</td>
            </tr>
          ))}
        </tbody>
      </table>

      <p className="row-actions">
        <button type="button" onClick={() => download('attendees')}>Download attendees (CSV)</button>
        <button type="button" className="button-outline" onClick={() => download('payments')}>Download payments (CSV)</button>
      </p>
      {error && <p className="error">{error}</p>}
      <p className="muted">Generated {new Date(report.generatedAt).toLocaleString()}. Money is what payments actually collected and returned.</p>
    </div>
  );
}
