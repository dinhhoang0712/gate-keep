import { useEffect, useState } from 'react';
import { getCheckinStats, getCheckinTimeline } from '../../api/checkin';
import type { CheckinStats, TimelineBucket } from '../../api/types';

const REFRESH_MS = 5000;

function Timeline({ buckets }: { buckets: TimelineBucket[] }) {
  const max = Math.max(1, ...buckets.map((b) => b.accepted + b.duplicate + b.rejected));
  return (
    <div className="timeline" role="img" aria-label="Check-ins over time">
      {buckets.map((b) => {
        const total = b.accepted + b.duplicate + b.rejected;
        const time = new Date(b.bucketStart).toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' });
        return (
          <div key={b.bucketStart} className="timeline-col" title={`${time}: ${b.accepted} in, ${b.duplicate} duplicate, ${b.rejected} rejected`}>
            <div className="timeline-bar" style={{ height: `${(total / max) * 100}%` }}>
              <span className="seg seg-ok" style={{ flexGrow: b.accepted }} />
              <span className="seg seg-dup" style={{ flexGrow: b.duplicate }} />
              <span className="seg seg-bad" style={{ flexGrow: b.rejected }} />
            </div>
            <span className="timeline-label">{time}</span>
          </div>
        );
      })}
    </div>
  );
}

export function LiveTab({ eventId }: { eventId: string }) {
  const [stats, setStats] = useState<CheckinStats | null>(null);
  const [timeline, setTimeline] = useState<TimelineBucket[]>([]);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    let cancelled = false;
    const load = () => {
      getCheckinStats(eventId).then((s) => !cancelled && setStats(s)).catch((e: Error) => !cancelled && setError(e.message));
      getCheckinTimeline(eventId, 15).then((t) => !cancelled && setTimeline(t)).catch(() => undefined);
    };
    load();
    const timer = window.setInterval(load, REFRESH_MS);
    return () => {
      cancelled = true;
      window.clearInterval(timer);
    };
  }, [eventId]);

  if (error) return <p className="error">{error}</p>;
  if (!stats) return <div className="page-status">Loading...</div>;
  const pct = stats.totalIssued > 0 ? Math.round((stats.acceptedCount / stats.totalIssued) * 100) : 0;

  return (
    <div>
      <div className="stat-grid">
        <div className="card">
          <h2>{stats.acceptedCount} / {stats.totalIssued}</h2>
          <p>Entries / valid tickets ({pct}%)</p>
          <progress value={stats.acceptedCount} max={Math.max(stats.totalIssued, 1)} />
        </div>
        <div className="card"><h2>{stats.duplicateCount}</h2><p>Duplicate scans blocked</p></div>
        <div className="card"><h2>{stats.deviceRejectedCount}</h2><p>Rejected - unknown/revoked device</p></div>
        <div className="card"><h2>{stats.invalidCount}</h2><p>Invalid / expired / voided</p></div>
      </div>
      <h2>Arrivals over time</h2>
      {timeline.length === 0 ? <p>No scans yet.</p> : <Timeline buckets={timeline} />}
      <p className="muted">Refreshes every {REFRESH_MS / 1000}s. Bars are 15-minute buckets by the time of the scan at the gate, even if the device synced later.</p>
    </div>
  );
}
