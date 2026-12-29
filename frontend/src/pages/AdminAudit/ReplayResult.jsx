import { Alert, Badge } from '../../components/ui';
import { fmtNum, iconName, resultMeta, shortId } from './model';

const TONE = { success: 'success', info: 'info', warning: 'warning', danger: 'danger' };

export default function ReplayResult({ result }) {
  const entries = Object.entries(result.results || {});
  const counts = entries.reduce((m, [, c]) => { const t = resultMeta(c).tone; m[t] = (m[t] || 0) + 1; return m; }, {});
  const bad = (counts.warning || 0) + (counts.danger || 0);
  return (
    <div className="grid gap-4" role="status">
      <Alert tone={bad ? 'warning' : 'success'} title={bad ? `${fmtNum(entries.length - bad)} thành công, ${fmtNum(bad)} cần xem lại` : `Hoàn tất ${fmtNum(entries.length)} bản ghi`}>
        Đã yêu cầu {fmtNum(result.requested)} bản ghi. Mã lần phát lại: <span className="font-mono text-xs">{result.replayId}</span>. Mục lệch chỉ đóng ở lần đối soát kế tiếp.
      </Alert>
      <ul className="grid max-h-80 gap-1 overflow-y-auto">
        {entries.map(([id, code]) => {
          const m = resultMeta(code);
          return <li key={id} className="flex flex-wrap items-center justify-between gap-2 rounded-md border border-ink-200 px-3 py-2 text-sm"><span className="font-mono text-xs text-ink-700" title={id}>{shortId(id)} · {id.slice(0, 8)}</span><Badge tone={TONE[m.tone] || 'neutral'} icon={iconName(m.icon)}>{m.label}</Badge></li>;
        })}
      </ul>
    </div>
  );
}
