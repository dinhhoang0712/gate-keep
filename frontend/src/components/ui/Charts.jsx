import { useId } from 'react';
import { cx } from './cx';
import useElementWidth from '../../hooks/useElementWidth';
import { areaPath, donutArcs, labelStride, linePath, linearScale, niceScale, pointXs, ratioPercent, summarizeSeries } from './chartMath';
import './Countdown.css';

const nf = new Intl.NumberFormat('vi-VN');
const defaultFmt = (v) => nf.format(v);
const SERIES = [
  { cls: 'stroke-brand-600 fill-brand-600', dash: undefined, marker: 'circle', text: 'Đường liền' },
  { cls: 'stroke-accent-600 fill-accent-600', dash: '6 4', marker: 'square', text: 'Nét đứt' },
  { cls: 'stroke-success-600 fill-success-600', dash: '2 3', marker: 'diamond', text: 'Chấm' },
];

function Table({ caption, labels, series, fmt }) {
  return (
    <details className="mt-2 text-sm">
      <summary className="cursor-pointer text-brand-700 underline-offset-2 hover:underline focus-visible:outline-3 focus-visible:outline-brand-500">Xem dạng bảng</summary>
      <div className="mt-2 overflow-x-auto">
        <table className="w-full min-w-[16rem] border-collapse text-left">
          <caption className="sr-only">{caption}</caption>
          <thead><tr><th scope="col" className="border-b border-ink-200 px-2 py-1.5 text-xs font-bold uppercase text-ink-600">Mốc</th>{series.map((s) => <th scope="col" key={s.name} className="border-b border-ink-200 px-2 py-1.5 text-right text-xs font-bold uppercase text-ink-600">{s.name}</th>)}</tr></thead>
          <tbody>{labels.map((l, i) => <tr key={`${l}-${i}`}><th scope="row" className="border-b border-ink-100 px-2 py-1.5 font-medium">{l}</th>{series.map((s) => <td key={s.name} className="border-b border-ink-100 px-2 py-1.5 text-right tabular-nums">{s.values[i] === null || s.values[i] === undefined ? '–' : fmt(s.values[i])}</td>)}</tr>)}</tbody>
        </table>
      </div>
    </details>
  );
}

function Axes({ w, m, ticks, y, fmt }) {
  return (
    <g aria-hidden="true">
      {ticks.map((t) => (
        <g key={t}>
          <line x1={m.l} x2={w - m.r} y1={y(t)} y2={y(t)} className={t === 0 ? 'stroke-ink-400' : 'stroke-ink-200'} strokeDasharray={t === 0 ? undefined : '3 4'} />
          <text x={m.l - 8} y={y(t)} dy="0.32em" textAnchor="end" className="fill-ink-600 text-[11px] tabular-nums">{fmt(t)}</text>
        </g>
      ))}
    </g>
  );
}

/**
 * Vertical bars. Props: data [{label, value}], title (REQUIRED, names the chart), height (240), formatValue, unit, color token class,
 *  tableFallback (true: "Xem dạng bảng"), animate (true; grows once, disabled by reduced motion), emptyText.
 * a11y: svg role="img" with a generated summary; marks are <title>d for pointer hover; the table is the accessible alternative.
 */
export function BarChart({ data = [], title, height = 240, formatValue = defaultFmt, unit = '', barClass = 'fill-brand-600', tableFallback = true, animate = true, emptyText = 'Chưa có dữ liệu', className }) {
  const [ref, w] = useElementWidth();
  const id = useId().replace(/:/g, '');
  if (!data.length) return <p className="rounded-lg border border-dashed border-ink-300 p-6 text-center text-sm text-ink-600">{emptyText}</p>;
  const labels = data.map((d) => d.label); const values = data.map((d) => d.value);
  const m = { l: 44, r: 8, t: 12, b: 28 };
  const { max, ticks } = niceScale(Math.max(...values.filter(Number.isFinite), 0));
  const y = linearScale(0, max, height - m.b, m.t);
  const slot = (w - m.l - m.r) / data.length; const bw = Math.min(40, slot * 0.62); const stride = labelStride(data.length, w - m.l - m.r);
  return (
    <figure ref={ref} className={cx('min-w-0', className)}>
      <svg width={w} height={height} viewBox={`0 0 ${w} ${height}`} role="img" aria-labelledby={`${id}t`} aria-describedby={`${id}d`} className="block max-w-full overflow-visible">
        <title id={`${id}t`}>{title}</title><desc id={`${id}d`}>{summarizeSeries(labels, values, formatValue, unit ? ` ${unit}` : '')}</desc>
        <Axes w={w} m={m} ticks={ticks} y={y} fmt={(v) => formatValue(v)} />
        {data.map((d, i) => {
          const x = m.l + slot * i + (slot - bw) / 2; const top = y(Math.max(0, d.value ?? 0));
          return (
            <g key={`${d.label}-${i}`}>
              <rect x={x} y={top} width={bw} height={Math.max(0, height - m.b - top)} rx="3" className={cx(barClass, animate && 'xd-grow')} style={animate ? { animationDelay: `${Math.min(i, 11) * 30}ms` } : undefined}><title>{`${d.label}: ${formatValue(d.value)}${unit ? ` ${unit}` : ''}`}</title></rect>
              {i % stride === 0 && <text x={x + bw / 2} y={height - 8} textAnchor="middle" aria-hidden="true" className="fill-ink-600 text-[11px]">{d.label}</text>}
            </g>
          );
        })}
      </svg>
      {tableFallback && <Table caption={title} labels={labels} series={[{ name: unit || 'Giá trị', values }]} fmt={formatValue} />}
    </figure>
  );
}

/**
 * Line chart, up to 3 series. Props: labels [x labels], series [{name, values:[number|null]}] (null = gap, never interpolated), title, height, formatValue, unit, area (first series), tableFallback.
 * Series differ by dash pattern and marker shape as well as colour; a legend names them.
 */
export function LineChart({ labels = [], series = [], title, height = 240, formatValue = defaultFmt, unit = '', area = true, tableFallback = true, animate = true, emptyText = 'Chưa có dữ liệu', className }) {
  const [ref, w] = useElementWidth();
  const id = useId().replace(/:/g, '');
  const all = series.flatMap((s) => s.values).filter(Number.isFinite);
  if (!labels.length || !all.length) return <p className="rounded-lg border border-dashed border-ink-300 p-6 text-center text-sm text-ink-600">{emptyText}</p>;
  const m = { l: 44, r: 14, t: 12, b: 28 };
  const { max, ticks } = niceScale(Math.max(...all, 0));
  const y = linearScale(0, max, height - m.b, m.t);
  const xs = pointXs(labels.length, m.l + 8, w - m.r - 8); const stride = labelStride(labels.length, w - m.l - m.r);
  return (
    <figure ref={ref} className={cx('min-w-0', className)}>
      <svg width={w} height={height} viewBox={`0 0 ${w} ${height}`} role="img" aria-labelledby={`${id}t`} aria-describedby={`${id}d`} className="block max-w-full overflow-visible">
        <title id={`${id}t`}>{title}</title><desc id={`${id}d`}>{series.map((s) => `${s.name}: ${summarizeSeries(labels, s.values, formatValue, unit ? ` ${unit}` : '')}`).join(' ')}</desc>
        <Axes w={w} m={m} ticks={ticks} y={y} fmt={(v) => formatValue(v)} />
        {labels.map((l, i) => (i % stride === 0 ? <text key={`${l}-${i}`} x={xs[i]} y={height - 8} textAnchor="middle" aria-hidden="true" className="fill-ink-600 text-[11px]">{l}</text> : null))}
        {series.slice(0, 3).map((s, si) => {
          const pts = s.values.map((v, i) => [xs[i], Number.isFinite(v) ? y(v) : null]);
          const st = SERIES[si];
          return (
            <g key={s.name}>
              {area && si === 0 && <path d={areaPath(pts, height - m.b)} fillOpacity="0.12" className={cx('fill-brand-600 stroke-none', animate && 'xd-fade')} />}
              <path d={linePath(pts)} fill="none" pathLength="1" strokeWidth="2.25" strokeLinejoin="round" strokeLinecap="round" strokeDasharray={st.dash} className={cx(st.cls, 'fill-none', animate && !st.dash && 'xd-draw')} />
              {pts.map((p, i) => p[1] === null ? null : <Marker key={i} kind={st.marker} x={p[0]} y={p[1]} cls={st.cls}><title>{`${s.name}, ${labels[i]}: ${formatValue(s.values[i])}${unit ? ` ${unit}` : ''}`}</title></Marker>)}
            </g>
          );
        })}
      </svg>
      {series.length > 1 && <ul className="mt-1 flex flex-wrap gap-x-4 gap-y-1 text-xs text-ink-700">{series.slice(0, 3).map((s, si) => <li key={s.name} className="flex items-center gap-1.5"><svg width="22" height="8" aria-hidden="true"><line x1="0" x2="22" y1="4" y2="4" strokeWidth="2.25" strokeDasharray={SERIES[si].dash} className={SERIES[si].cls} /></svg>{s.name}</li>)}</ul>}
      {tableFallback && <Table caption={title} labels={labels} series={series.map((s) => ({ name: s.name, values: s.values }))} fmt={formatValue} />}
    </figure>
  );
}

function Marker({ kind, x, y, cls, children }) {
  const common = { className: cx(cls, 'stroke-white'), strokeWidth: 1.5 };
  if (kind === 'square') return <rect x={x - 3.5} y={y - 3.5} width="7" height="7" {...common}>{children}</rect>;
  if (kind === 'diamond') return <path d={`M${x} ${y - 5}L${x + 5} ${y}L${x} ${y + 5}L${x - 5} ${y}Z`} {...common}>{children}</path>;
  return <circle cx={x} cy={y} r="3.75" {...common}>{children}</circle>;
}

/**
 * Inline trend line. Props: data [number], width (96), height (28), label (REQUIRED aria-label, e.g. "Vé bán 7 ngày qua: tăng"), className.
 * No axes; the surrounding text must carry the actual number.
 */
export function Sparkline({ data = [], width = 96, height = 28, label, className }) {
  const vals = data.filter(Number.isFinite);
  if (vals.length < 2) return <span className="text-xs text-ink-500">–</span>;
  const lo = Math.min(...vals); const hi = Math.max(...vals);
  const y = linearScale(lo, hi === lo ? lo + 1 : hi, height - 3, 3); const xs = pointXs(data.length, 2, width - 2);
  const pts = data.map((v, i) => [xs[i], Number.isFinite(v) ? y(v) : null]);
  const last = pts[pts.length - 1];
  return (
    <svg width={width} height={height} viewBox={`0 0 ${width} ${height}`} role="img" aria-label={label} className={cx('inline-block align-middle', className)}>
      <path d={areaPath(pts, height)} className="fill-brand-600 opacity-10" />
      <path d={linePath(pts)} fill="none" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" className="stroke-brand-600" />
      {last[1] !== null && <circle cx={last[0]} cy={last[1]} r="2.75" className="fill-brand-700 stroke-white" strokeWidth="1" />}
    </svg>
  );
}

/**
 * Ratio ring. Props: value, total, label (what it measures, e.g. "Đã check-in"), size (132), segments [{label, value, cls}] optional (multi-part),
 *  centerText (default "NN%"), caption. Plain ratio uses brand on a sunken track; the text value is always printed (not colour-only).
 */
export function DonutRatio({ value, total, label, size = 132, segments, centerText, caption, className }) {
  const pct = ratioPercent(value, total);
  // multi-segment mode: centre shows the total of all parts
  const r = 46; const c = 60;
  const parts = segments?.length ? segments : [{ label, value: value ?? 0, cls: 'stroke-brand-600' }, { label: 'Còn lại', value: Math.max(0, (total ?? 0) - (value ?? 0)), cls: 'stroke-ink-200' }];
  const arcs = donutArcs(parts.map((p) => p.value), c, c, r);
  const segTotal = segments?.reduce((a, s) => a + s.value, 0);
  const text = centerText ?? (segments?.length ? String(segTotal) : pct === null ? '–' : `${String(pct).replace('.', ',')}%`);
  const summary = !segments?.length && pct === null ? `${label}: chưa có dữ liệu` : segments?.length ? `${label}: ${segments.map((s) => `${s.label} ${s.value}`).join(', ')}` : `${label}: ${value} trên ${total}, ${text}`;
  return (
    <div className={cx('inline-flex items-center gap-4', className)}>
      <svg width={size} height={size} viewBox="0 0 120 120" role="img" aria-label={summary} className="shrink-0">
        <circle cx={c} cy={c} r={r} fill="none" strokeWidth="12" className="stroke-ink-100" />
        {arcs.map((a, i) => (a.d ? <path key={i} d={a.d} fill="none" strokeWidth="12" strokeLinecap="butt" className={cx(parts[i].cls ?? 'stroke-brand-600', i === 0 && 'xd-fade')} /> : null))}
        <text x={c} y={c} textAnchor="middle" dy="0.35em" aria-hidden="true" className="fill-ink-950 text-[22px] font-bold tabular-nums" style={{ fontFamily: 'var(--font-display, var(--font-sans))' }}>{text}</text>
      </svg>
      <div className="min-w-0 text-sm">
        <p className="font-semibold text-ink-900">{label}</p>
        {caption && <p className="text-ink-600">{caption}</p>}
        {segments?.length > 0 && <ul className="mt-1 grid gap-0.5 text-xs text-ink-700">{segments.map((s) => <li key={s.label}><span className="font-semibold tabular-nums">{s.value}</span> {s.label}</li>)}</ul>}
      </div>
    </div>
  );
}
