// Pure chart geometry for BarChart / LineChart / Sparkline / DonutRatio (no libs). Unit-tested.

/** "Nice" axis maximum + ticks: niceScale(87, 4) => { max: 100, ticks: [0, 25, 50, 75, 100] }. */
export function niceScale(maxValue, tickCount = 4) {
  const max = Number.isFinite(maxValue) && maxValue > 0 ? maxValue : 1;
  const rough = max / tickCount;
  const mag = 10 ** Math.floor(Math.log10(rough));
  const norm = rough / mag;
  const step = (norm <= 1 ? 1 : norm <= 2 ? 2 : norm <= 2.5 ? 2.5 : norm <= 5 ? 5 : 10) * mag;
  const top = Math.ceil(max / step) * step;
  const ticks = [];
  for (let v = 0; v <= top + step / 1000; v += step) ticks.push(Number(v.toPrecision(12)));
  return { max: top, ticks };
}

export function linearScale(domainMin, domainMax, rangeMin, rangeMax) {
  const span = domainMax - domainMin || 1;
  return (v) => rangeMin + ((v - domainMin) / span) * (rangeMax - rangeMin);
}

/** x positions for n points across [left, right]. One point is centred. */
export function pointXs(n, left, right) {
  if (n <= 0) return [];
  if (n === 1) return [(left + right) / 2];
  return Array.from({ length: n }, (_, i) => left + ((right - left) * i) / (n - 1));
}

/** SVG path "M x y L x y ..." from [x,y] pairs; null values break the line (gaps are not invented). */
export function linePath(points) {
  let d = '';
  let pen = false;
  for (const p of points) {
    if (!p || p[1] === null || !Number.isFinite(p[1])) { pen = false; continue; }
    d += `${pen ? 'L' : 'M'}${round(p[0])} ${round(p[1])}`;
    pen = true;
  }
  return d;
}

export function areaPath(points, baseY) {
  const valid = points.filter((p) => p && Number.isFinite(p[1]));
  if (valid.length < 2) return '';
  const first = valid[0];
  const last = valid[valid.length - 1];
  return `M${round(first[0])} ${round(baseY)}${valid.map((p) => `L${round(p[0])} ${round(p[1])}`).join('')}L${round(last[0])} ${round(baseY)}Z`;
}

const round = (n) => Math.round(n * 100) / 100;

/** How many x labels can be shown without overlap; returns the stride (1 = every label). */
export function labelStride(count, widthPx, minLabelPx = 52) {
  if (count <= 0) return 1;
  const fit = Math.max(1, Math.floor(widthPx / minLabelPx));
  return Math.max(1, Math.ceil(count / fit));
}

/** Donut arc paths for segments [{value}], radius r, stroke centred on r. Returns [{d, start, end}] in turns 0..1. */
export function donutArcs(values, cx, cy, r) {
  const total = values.reduce((a, v) => a + Math.max(0, v), 0);
  if (total <= 0) return [];
  let acc = 0;
  return values.map((v) => {
    const frac = Math.max(0, v) / total;
    const start = acc;
    acc += frac;
    return { start, end: acc, d: frac <= 0 ? '' : arcPath(cx, cy, r, start, Math.min(acc, start + Math.min(frac, 0.9999))) };
  });
}

function arcPath(cx, cy, r, startTurn, endTurn) {
  const a0 = startTurn * 2 * Math.PI - Math.PI / 2;
  const a1 = endTurn * 2 * Math.PI - Math.PI / 2;
  const large = endTurn - startTurn > 0.5 ? 1 : 0;
  return `M${round(cx + r * Math.cos(a0))} ${round(cy + r * Math.sin(a0))}A${r} ${r} 0 ${large} 1 ${round(cx + r * Math.cos(a1))} ${round(cy + r * Math.sin(a1))}`;
}

/** Percent 0..100 rounded to 1 decimal; invalid => null. */
export function ratioPercent(value, total) {
  if (!Number.isFinite(value) || !Number.isFinite(total) || total <= 0) return null;
  return Math.round((Math.min(Math.max(value, 0), total) / total) * 1000) / 10;
}

/** One sentence summary used as aria-label (min, max, last). */
export function summarizeSeries(labels, values, fmt = String, unit = '') {
  const idx = values.map((v, i) => [v, i]).filter(([v]) => Number.isFinite(v));
  if (!idx.length) return 'Chưa có dữ liệu';
  const hi = idx.reduce((a, b) => (b[0] > a[0] ? b : a));
  const lo = idx.reduce((a, b) => (b[0] < a[0] ? b : a));
  const last = idx[idx.length - 1];
  return `${idx.length} điểm dữ liệu. Cao nhất ${fmt(hi[0])}${unit} (${labels[hi[1]] ?? hi[1] + 1}), thấp nhất ${fmt(lo[0])}${unit} (${labels[lo[1]] ?? lo[1] + 1}), gần nhất ${fmt(last[0])}${unit} (${labels[last[1]] ?? last[1] + 1}).`;
}
