/* Audit Center prototype renderer. Static: reads window.CATALOG (event-catalog.json), window.AUDIT (synthetic sample), window.ICONS (phase-06 sprite). */
(function () {
'use strict';
const C = window.CATALOG, A = window.AUDIT, Q = new URLSearchParams(location.search);
const NOW = new Date(A.now), TZ = 'Asia/Ho_Chi_Minh';
const $ = (s, r = document) => r.querySelector(s);
const esc = (s) => String(s ?? '').replace(/[&<>"]/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' }[c]));
const ic = (n, cls = '') => `<svg class="ico ${cls}" aria-hidden="true"><use href="#i-${n}"/></svg>`;
const fmt = (o) => new Intl.DateTimeFormat('vi-VN', Object.assign({ timeZone: TZ }, o));
const hm = (iso) => fmt({ hour: '2-digit', minute: '2-digit', hour12: false }).format(new Date(iso));
const hms = (iso) => fmt({ hour: '2-digit', minute: '2-digit', second: '2-digit', hour12: false }).format(new Date(iso));
const dm = (iso) => { const p = Object.fromEntries(fmt({ day: '2-digit', month: '2-digit' }).formatToParts(new Date(iso)).map((x) => [x.type, x.value])); return p.day + '/' + p.month; };
const dmy = (iso) => fmt({ day: '2-digit', month: '2-digit', year: 'numeric' }).format(new Date(iso));
const dayKey = (iso) => fmt({ year: 'numeric', month: '2-digit', day: '2-digit' }).format(new Date(iso));
const money = (cents) => new Intl.NumberFormat('vi-VN').format(Math.round(cents / 100)) + ' ₫';
const num = (n) => new Intl.NumberFormat('vi-VN').format(n);
function rel(iso) {
  const s = Math.round((NOW - new Date(iso)) / 1000);
  if (s < 45) return 'vừa xong'; if (s < 3600) return Math.round(s / 60) + ' phút trước';
  if (s < 86400) return Math.round(s / 3600) + ' giờ trước';
  if (dayKey(new Date(NOW - 86400e3)) === dayKey(iso)) return 'hôm qua'; return Math.round(s / 86400) + ' ngày trước';
}
function dur(sec) { if (sec < 60) return sec + ' giây'; if (sec < 3600) return Math.floor(sec / 60) + ' phút' + (sec % 60 ? ' ' + (sec % 60) + ' giây' : ''); const h = Math.floor(sec / 3600), m = Math.floor((sec % 3600) / 60); return h + ' giờ' + (m ? ' ' + m + ' phút' : ''); }

/* ---------- catalog access with graceful fallback for unknown actions */
const cat = (a) => C.actions[a] || null;
const sevOf = (e) => (cat(e.action) ? cat(e.action).severity[e.outcome] : null) || (e.outcome === 'DENIED' || e.outcome === 'FAILURE' ? 'warning' : C.fallback.severity);
const iconOf = (e) => (cat(e.action) ? cat(e.action).icon : C.fallback.icon);
const labelOf = (e) => (cat(e.action) ? cat(e.action).label : e.action);
const reasonLabel = (r) => (r ? C.reasons[r] || r : '');
const dirName = (id) => A.directory[id];
const shortId = (id) => (id ? '…' + String(id).slice(-4) : '');

function actorChip(e, big) {
  const t = e.actor.type, tt = C.actorTypes[t] || { label: t, icon: 'user' };
  if (t === 'SYSTEM') return `<span class="ent">${ic('settings')}<b>Hệ thống</b></span>`;
  if (t === 'UNAUTHENTICATED') return `<span class="ent">${ic('lock')}<b>Chưa đăng nhập</b></span>`;
  const d = dirName(e.actor.id);
  return `<span class="ent">${ic(tt.icon)}<b>${esc(d ? d.name : tt.label)}</b>${d ? (d.role ? `<span class="ent-sub">${esc(d.role)}</span>` : '') : `<span class="ent-sub">${shortId(e.actor.id)}</span>`}</span>`;
}
function actorName(e) { const t = e.actor.type; if (t === 'SYSTEM') return 'Hệ thống'; if (t === 'UNAUTHENTICATED') return 'Người chưa đăng nhập'; const d = dirName(e.actor.id); return d ? d.name : (C.actorTypes[t]?.label || t) + ' ' + shortId(e.actor.id); }
function targetName(e) {
  const r = e.resource, noun = C.resourceTypes[r.type];
  const d = dirName(r.id); return d ? d.name : shortId(r.id);
}
function targetChip(e) {
  const r = e.resource, noun = C.resourceTypes[r.type] || r.type, d = dirName(r.id);
  const icon = { TICKET: 'ticket', EVENT: 'calendar', USER: 'user', DEVICE: 'scan', PAYMENT: 'money', RESERVATION: 'ticket', ADMISSION: 'scan' }[r.type] || 'scroll';
  return `<span class="ent">${ic(icon)}<span style="color:var(--color-ink-500)">${esc(noun)}</span><b>${esc(d ? d.name : shortId(r.id))}</b></span>`;
}

/* ---------- value formatting for payload facts */
function fv(path, v) {
  const key = path.split('.').pop();
  if (v === null || v === undefined) return '(trống)';
  if (typeof v === 'boolean') return v ? 'Có' : 'Không';
  if (/_cents$/.test(key)) return money(v);
  if (Array.isArray(v)) return v.map((x) => C.enums[x] || x).join(', ');
  if (/_at$/.test(key) && typeof v === 'string') return hms(v) + ' ' + dm(v);
  if (/(^|_)(ticket_id|device_id|new_ticket_id)$/.test(key)) { const d = dirName(v); return d ? d.name : shortId(v); }
  if (/seconds$/.test(key)) return v + ' giây';
  if (typeof v === 'string') return C.enums[v] || v;
  return typeof v === 'number' ? num(v) : JSON.stringify(v);
}
const get = (d, path) => { const [p, k] = path.split('.'); const part = { meta: d.metadata, metadata: d.metadata, before: d.before, after: d.after }[p]; return part ? part[k] : undefined; };
function sub(tpl, e, d) {
  let miss = false;
  let out = tpl.replace(/\[\[(.*?)\]\]/g, (_, inner) => { const r = sub(inner, e, d); return r === null ? '' : r; });
  out = out.replace(/\{([a-z_.]+)\}/g, (m, k) => {
    if (k === 'actor') return `<b>${esc(actorName(e))}</b>`;
    if (k === 'target') return `<b>${esc(targetName(e))}</b>`;
    if (k === 'reason') return esc(reasonLabel(e.reasonCode) || 'không rõ lý do');
    if (k === 'outcome') return esc(C.outcomes[e.outcome]?.label || e.outcome);
    if (!d) { miss = true; return ''; }
    const v = get(d, k); if (v === undefined || v === null || (v === 0 && /suppressed_count$/.test(k))) { miss = true; return ''; }
    return `<b>${esc(fv(k, v))}</b>`;
  });
  return miss ? null : out;
}
function sentence(e, detail) {
  const c = cat(e.action);
  if (!c) return `<b>${esc(actorName(e))}</b> · <span class="code">${esc(e.action)}</span> · ${esc(C.outcomes[e.outcome]?.label || e.outcome)}${e.reasonCode ? ' — ' + esc(reasonLabel(e.reasonCode)) : ''}`;
  if (e.outcome !== 'SUCCESS' && c.outcomes.includes('SUCCESS')) {
    const t = c.templateByOutcome[e.outcome];
    if (t) return sub(t, e, null) || sub(t, e, detail || null);
    return `<b>${esc(actorName(e))}</b> · ${esc(c.label)} ${esc(C.outcomePhrase[e.outcome] || '')}${e.reasonCode ? ' — ' + esc(reasonLabel(e.reasonCode)) : ''}`;
  }
  if (detail && c.templateDetail) { const r = sub(c.templateDetail, e, detail); if (r) return r; }
  return sub(c.template, e, null) || esc(c.label);
}

/* ---------- row ---------- */
function sevPill(s, always) { if (s === 'info' && !always) return '';
   const m = C.severity[s]; return `<span class="sev-pill sev sev-${s}">${ic(m.icon)}${m.label}</span>`; }
function combo(e) { const s = sevOf(e), m = C.severity[s], o = C.outcomes[e.outcome];
  if (e.outcome === 'SUCCESS' || !o) return sevPill(s) + (s !== 'info' ? oBadge(e.outcome) : '');
  return `<span class="sev-pill sev sev-${s}" title="${esc(o.explain)}">${ic(o.icon)}${s === 'info' ? '' : m.label + ' · '}${o.label}</span>`; }
function oBadge(o) { const m = C.outcomes[o]; return m ? `<span class="o-badge o-${o}">${ic(m.icon)}${m.label}</span>` : `<span class="reason">${esc(o)}</span>`; }
function row(e, sel) {
  const s = sevOf(e); const unknown = !cat(e.action); const quiet = s === 'info' && e.outcome === 'SUCCESS'; const say = sentence(e, null);
  return `<a class="srow sev sev-${s} ${quiet ? 'quiet' : ''}" href="log.html?sheet=${e.eventId}" data-id="${e.eventId}" aria-selected="${sel ? 'true' : 'false'}" role="option">
  <div class="when"><span>${hm(e.occurredAt)}</span><small>${rel(e.occurredAt)}</small></div>
  <span class="mark sev sev-${s}" title="${esc(C.severity[s].label)}">${ic(iconOf(e))}</span>
  <div class="body"><div class="say">${say}</div>
   <div class="meta">${quiet ? '' : combo(e)}${e.reasonCode && !say.includes(esc(reasonLabel(e.reasonCode))) ? `<span class="reason">${esc(reasonLabel(e.reasonCode))}</span>` : ''}${quiet ? '' : actorChip(e) + targetChip(e)}
   <span class="code" title="${unknown ? 'Mã chưa có trong từ điển' : 'Mã gốc'}">${esc(e.action)}${unknown ? ' · chưa có trong từ điển' : ''}</span></div></div>
  <span class="go">${ic('chev')}</span></a>`;
}

/* ---------- JSON viewer ---------- */
function jsonHtml(o) {
  const s = JSON.stringify(o, null, 2);
  return esc(s).replace(/(&quot;[^&]*?&quot;)(\s*:)?|\bnull\b/g, (m, a, b) => (b ? `<span class="k">${a}</span>${b}` : a ? `<span class="s">${a}</span>` : `<span class="nu">${m}</span>`));
}
function sheet(e) {
  const c = cat(e.action), s = sevOf(e);
  const facts = (c ? c.keyFacts : []).map((f) => [f.label, get(e, f.path), f.path]).filter(([, v]) => v !== undefined && v !== null);
  const people = [['Người thực hiện', actorName(e) + (e.actor.roles?.length ? ' (' + e.actor.roles.join(', ') + ')' : '')], ['Đối tượng', dirName(e.resource.id) ? targetName(e) : (C.resourceTypes[e.resource.type] || e.resource.type) + ' ' + targetName(e)]];
  const same = A.events.filter((x) => x.correlationId === e.correlationId).length;
  const keys = new Set(); ['before', 'after'].forEach((p) => Object.keys(e[p] || {}).forEach((k) => keys.add(k)));
  const keyFactKeys = new Set((c ? c.keyFacts : []).map((f) => f.path.split('.')[1]));
  const diffRows = [...keys].map((k) => { const b = e.before?.[k], a = e.after?.[k]; const ch = e.before && b !== undefined && JSON.stringify(a) !== JSON.stringify(b);
    return `<tr class="${ch ? 'chg' : ''}"><td>${esc(C.fields[k] || k)}</td><td>${e.before ? (b === undefined ? '<span class="muted">(không có)</span>' : `<span class="${ch ? 'from' : ''}">${esc(fv(k, b))}</span>`) : ''}${ch ? ' → ' : ''}${ch || !e.before ? `<b>${esc(fv(k, a))}</b>` : ''}</td></tr>`; }).join('');
  const metaRows = Object.entries(e.metadata || {}).filter(([k]) => !/^legacy|historical|actor_state/.test(k)).map(([k, v]) => `<tr><td>${esc(C.fields[k] || k)}</td><td>${esc(fv(k, v))}</td></tr>`).join('');
  const raw = { eventId: e.eventId, occurredAt: e.occurredAt, sourceService: e.sourceService, domain: e.domain, action: e.action, outcome: e.outcome, reasonCode: e.reasonCode, actor: e.actor, resource: e.resource, scopeEventId: e.scopeEventId, correlationId: e.correlationId, requestId: e.requestId, before: e.before, after: e.after, metadata: e.metadata };
  return `<aside class="sheet sev sev-${s}" id="sheet" role="dialog" aria-label="Chi tiết bản ghi" aria-modal="false">
  <div class="sheet-head"><div class="row"><div class="row" style="gap:.4rem">${sevPill(s, true)}${oBadge(e.outcome)}</div><button class="icon-btn" data-close aria-label="Đóng (Esc)">${ic('x')}</button></div>
   <h3 class="sentence">${sentence(e, e)}</h3>
   <div class="muted" style="font-size:.8125rem">${hms(e.occurredAt)} · ${dmy(e.occurredAt)} (giờ Việt Nam) · ${rel(e.occurredAt)}</div></div>
  <div class="sheet-body">
   ${c ? `<p style="font-size:.875rem;color:var(--color-ink-700)">${esc(c.explain)}</p>` : `<div class="alert alert-info">${ic('info')}<div><b>Hành động chưa có trong từ điển</b>Hiển thị mã gốc và dữ liệu thô. Hãy báo đội phát triển thêm vào từ điển.</div></div>`}
   ${e.reasonCode ? `<div class="callout sev sev-${s}">${ic('info')}<div><b>Lý do: ${esc(reasonLabel(e.reasonCode))}</b><br><span class="code">${esc(e.reasonCode)}</span></div></div>` : ''}
   <section><div class="sec-t">${ic('list', 'sm')}Thông tin chính</div><dl class="facts">${people.map(([l, v]) => `<div><dt>${l}</dt><dd>${esc(v)}</dd></div>`).join('')}${facts.map(([l, v, p]) => `<div><dt>${esc(l)}</dt><dd>${esc(fv(p, v))}</dd></div>`).join('')}</dl></section>
   <section><div class="sec-t">${ic('arrow', 'sm')}Liên quan</div><div class="rel">
     <a href="trace.html?mode=corr&id=${encodeURIComponent(e.correlationId)}"><span>Cả chuỗi xử lý cùng yêu cầu${same > 1 ? ` <span class="n">(${same} sự kiện)</span>` : ''}</span>${ic('chev', 'sm')}</a>
     <a href="trace.html?mode=${e.resource.type === 'TICKET' || e.metadata?.ticket_id ? 'ticket' : 'res'}&id=${encodeURIComponent(e.metadata?.ticket_id || e.resource.id)}"><span>Lịch sử của ${esc(e.metadata?.ticket_id ? 'vé này' : (C.resourceTypes[e.resource.type] || 'đối tượng') + ' này')}</span>${ic('chev', 'sm')}</a>
     <a href="trace.html?mode=actor&id=${encodeURIComponent(e.actor.id || 'anon')}"><span>Mọi việc ${esc(actorName(e))} đã làm</span>${ic('chev', 'sm')}</a></div></section>
   ${(diffRows || metaRows) ? `<section><div class="sec-t">${ic('scroll', 'sm')}Nội dung thay đổi</div>${diffRows ? `<table class="diff"><thead><tr><th>Trường</th><th>${e.before ? 'Trước → Sau' : 'Giá trị'}</th></tr></thead><tbody>${diffRows}</tbody></table>` : ''}${metaRows ? `<div class="sec-t" style="margin-top:.9rem">Bổ sung</div><table class="diff"><tbody>${metaRows}</tbody></table>` : ''}</section>` : ''}
   <details class="raw"><summary>${ic('chev', 'sm chv')}Dữ liệu kỹ thuật (JSON gốc)</summary>
     <dl class="tech"><dt>Mã bản ghi</dt><dd>${e.eventId}</dd><dt>Mã truy vết</dt><dd>${esc(e.correlationId)}</dd><dt>Mã yêu cầu</dt><dd>${esc(e.requestId)}</dd><dt>Dịch vụ nguồn</dt><dd>${esc(e.sourceService)} · số thứ tự ${e.sourceSeq ?? ''}</dd><dt>Dấu vân tay</dt><dd>${(e.fingerprint || '').slice(0, 24)}…</dd><dt>Phiên bản</dt><dd>${esc(e.schemaVersion || '1.0')} · ${esc(e.origin)}</dd></dl>
     <pre class="json" tabindex="0">${jsonHtml(raw)}</pre><div style="padding:0 .85rem .85rem"><button class="btn btn-secondary" style="min-height:2.25rem">${ic('copy', 'sm')}Sao chép JSON</button></div></details>
  </div>
  <div class="sheet-foot">${ic('eye', 'sm')}<span>Bản ghi chỉ đọc, không sửa hay xóa được. Việc bạn mở chi tiết cũng được ghi lại trong nhật ký (<span class="code">AUDIT_SENSITIVE_READ</span>). Thông tin nhạy cảm đã được che.</span></div></aside>`;
}

/* ---------- shell ---------- */
const TABS = [['overview', 'Tổng quan', 'chart'], ['log', 'Nhật ký', 'list'], ['trace', 'Truy vết', 'arrow'], ['recon', 'Đối soát & tiếp nhận', 'refresh', 5], ['export', 'Xuất & phát lại', 'download']];
function shell(page, title, sub, main, extra) {
  const side = `<aside class="a-side"><a class="brand" href="#"><img src="../../phase-06/prototypes/assets/logo-mark-light.svg" alt="" width="36" height="36"><b>Event<i>Hub</i></b></a>
   <div><p class="grp">Quản trị</p><nav aria-label="Quản trị"><a href="#">${ic('home')}Tổng quan hệ thống</a><a href="overview.html" aria-current="page">${ic('shield')}Trung tâm audit</a><a href="#">${ic('money')}Thanh toán</a><a href="#">${ic('user')}Người dùng</a><a href="#">${ic('scan')}Thiết bị cổng</a></nav></div>
   <div class="who"><span class="avatar">QT</span><div><b style="color:#fff;display:block">Quản trị viên</b><span style="font-size:var(--text-xs)">Chỉ ADMIN xem được audit</span></div></div></aside>`;
  const tabs = TABS.map(([k, l, i, n]) => `<a href="${k}.html" ${k === page ? 'aria-current="page"' : ''}>${ic(i, 'sm')}${l}${n ? `<span class="count" title="Số mục cần chú ý">${n}</span>` : ''}</a>`).join('');
  document.body.insertAdjacentHTML('afterbegin', `<svg xmlns="http://www.w3.org/2000/svg" style="display:none" aria-hidden="true">${window.ICONS}</svg>
  <div class="a-shell">${side}<div><div class="a-mnav"><a class="brand" href="#" style="display:flex;gap:.5rem;align-items:center;text-decoration:none"><img src="../../phase-06/prototypes/assets/logo-mark-light.svg" alt="" width="28" height="28"><b>Event<i style="font-style:normal">Hub</i></b></a><span style="margin-left:auto;font-size:.75rem;font-weight:600">Quản trị</span></div>
   <header class="a-head"><div class="a-head-top"><div><h1>${title}</h1><p class="sub">${sub}</p></div>
    <div class="fresh" title="Trung tâm audit ghi lại những gì các dịch vụ gửi sang. Mốc thời gian này không khẳng định đã đầy đủ.">${'<span class="dot"></span>'}Dữ liệu tới ${hm(A.recon.status.asOf.queriedAt)} · trễ vài giây</div></div>
    <nav class="a-tabs" aria-label="Trung tâm audit">${tabs}</nav></header>
   <main class="a-main" id="main">${main}<p class="proto-note" style="justify-self:start">Prototype: dữ liệu minh họa sinh từ hợp đồng audit (xem data/README.md), không phải dữ liệu Dev thật.</p></main></div></div>${extra || ''}`);
}

/* ---------- charts ---------- */
const OC = { SUCCESS: 'var(--color-success-600)', FAILURE: 'var(--color-warning-600)', DENIED: 'var(--color-danger-600)', OBSERVED: 'var(--color-info-600)' };
function legend(ords, totals) { return `<div class="legend">${ords.map((o) => `<span><i style="background:${OC[o]}"></i>${C.outcomes[o].label}${totals ? ' · <b>' + num(totals[o] || 0) + '</b>' : ''}</span>`).join('')}</div>`; }
function volumeChart(range) {
  let buckets;
  if (range === '24h') buckets = Object.entries(A.agg.byHour).map(([k, v]) => [k.slice(11, 13) + 'h', v, k + ':00']);
  else { const n = range === '7d' ? 7 : 30; buckets = Object.entries(A.agg.byDay).slice(-n).map(([k, v]) => [k.slice(8, 10) + '/' + k.slice(5, 7), v, k]); }
  const W = 640, H = 230, L = 38, B = 26, T = 8, bw = (W - L) / buckets.length;
  const max = Math.max(...buckets.map(([, v]) => (v.SUCCESS || 0) + (v.FAILURE || 0) + (v.DENIED || 0))), top = Math.ceil(max / 50) * 50 || 50;
  const y = (v) => T + (H - T - B) * (1 - v / top);
  let g = ''; for (let i = 0; i <= 3; i++) { const v = (top / 3) * i, yy = y(v); g += `<line x1="${L}" x2="${W}" y1="${yy}" y2="${yy}" stroke="var(--color-ink-100)"/><text x="${L - 6}" y="${yy + 4}" text-anchor="end">${num(Math.round(v))}</text>`; }
  let bars = '', every = Math.ceil(buckets.length / 8);
  buckets.forEach(([lab, v, full], i) => {
    let acc = 0; const x = L + i * bw + bw * .14, w = bw * .72;
    ['SUCCESS', 'FAILURE', 'DENIED'].forEach((o) => { const n = v[o] || 0; if (!n) return; const y1 = y(acc + n), y0 = y(acc); bars += `<rect x="${x}" y="${y1}" width="${w}" height="${Math.max(y0 - y1 - 1.5, 1)}" rx="2" fill="${OC[o]}" stroke="#fff" stroke-width=".5"><title>${full}: ${C.outcomes[o].label} ${n}</title></rect>`; acc += n; });
    if (i % every === 0 || i === buckets.length - 1) bars += `<text x="${x + w / 2}" y="${H - 8}" text-anchor="middle">${lab}</text>`;
  });
  return `<svg viewBox="0 0 ${W} ${H}" role="img" aria-label="Số bản ghi theo thời gian, chia theo kết quả">${g}${bars}</svg>`;
}
function donut(t) {
  const ords = ['SUCCESS', 'FAILURE', 'DENIED', 'OBSERVED'].filter((o) => t.byOutcome[o]); const tot = t.total, R = 62, CIR = 2 * Math.PI * R; let off = 0, arcs = '';
  ords.forEach((o) => { const f = t.byOutcome[o] / tot, len = Math.max(f * CIR - 2.5, 1); arcs += `<circle r="${R}" cx="90" cy="90" fill="none" stroke="${OC[o]}" stroke-width="22" stroke-dasharray="${len} ${CIR - len}" stroke-dashoffset="${-off}" transform="rotate(-90 90 90)"><title>${C.outcomes[o].label}: ${num(t.byOutcome[o])}</title></circle>`; off += f * CIR; });
  const ok = Math.round((t.byOutcome.SUCCESS / tot) * 1000) / 10;
  return `<div style="display:grid;gap:.75rem;justify-items:center"><svg viewBox="0 0 180 180" style="width:12rem" role="img" aria-label="Tỷ lệ kết quả">${arcs}<text x="90" y="86" text-anchor="middle" style="font:650 24px var(--font-display);fill:var(--color-ink-950)">${String(ok).replace('.', ',')}%</text><text x="90" y="106" text-anchor="middle" style="font-size:11px">thành công</text></svg>
  <div style="display:grid;gap:.25rem;width:100%">${ords.map((o) => `<a class="hbar" style="grid-template-columns:1fr auto" href="log.html?outcome=${o}"><span class="nm"><i style="display:inline-block;width:.7rem;height:.7rem;border-radius:3px;margin-right:.45rem;background:${OC[o]}"></i>${C.outcomes[o].label}</span><span class="v">${num(t.byOutcome[o])} <span class="muted" style="font-weight:500">(${String(Math.round(t.byOutcome[o] / tot * 1000) / 10).replace('.', ',')}%)</span></span></a>`).join('')}</div></div>`;
}
function topActions(t) {
  const items = Object.entries(t.byAction).slice(0, 7), max = items[0][1];
  return items.map(([a, n]) => `<a class="hbar" href="log.html?action=${a}"><span class="nm">${esc(cat(a)?.label || a)}<span class="code">${a}</span></span><span class="tr"><i style="width:${n / max * 100}%"></i></span><span class="v">${num(n)}</span></a>`).join('');
}
function health() {
  const S = A.recon.status.asOf.sources, names = C.sources;
  return S.map((s) => {
    const cp = s.checkpoint, open = Object.values(s.openItemsByKind).reduce((a, b) => a + b, 0), lr = s.latestRun;
    let tone = 'success', icon = 'check', head, subl;
    if (!cp) { tone = 'info'; icon = 'info'; head = 'Chỉ ghi nhận, không đối soát'; subl = 'Dịch vụ audit tự ghi các lần xem/xuất, không có nguồn bên ngoài để so.'; }
    else if (lr && lr.status !== 'COMPLETED') { tone = 'warning'; icon = 'wifioff'; head = 'Lần đối soát gần nhất không hỏi được nguồn'; subl = 'Chạy lúc ' + hm(lr.startedAt) + ' · ' + rel(lr.startedAt); }
    else if (open) { tone = 'warning'; icon = 'alert'; head = `Thiếu ${open} bản ghi so với nguồn`; subl = `Trung tâm có ${num(cp.centralEventCount)}/${num(cp.sourceEventCount)} bản ghi · đối soát ${rel(cp.lastCompleteStartedAt)}`; }
    else { head = 'Khớp hoàn toàn với nguồn'; subl = `${num(cp.centralEventCount)}/${num(cp.sourceEventCount)} bản ghi · đối soát ${rel(cp.lastCompleteStartedAt)}`; }
    const pct = cp ? cp.centralEventCount / cp.sourceEventCount * 100 : 100;
    return `<a class="src sev sev-${tone === 'success' ? 'info' : tone}" href="recon.html" style="text-decoration:none;color:inherit"><span class="mark" style="${tone === 'success' ? 'background:var(--color-success-50);color:var(--color-success-800);border-color:var(--color-success-200)' : ''}">${ic(icon)}</span>
    <div><div class="t">${names[s.sourceService]}</div><div class="s">${head}</div><div class="s muted">${subl} · ghi mới nhất ${rel(s.newestEvent.occurredAt)}</div>${cp ? `<div class="meter" title="${num(cp.centralEventCount)} / ${num(cp.sourceEventCount)}"><i style="width:${pct}%;${open ? 'background:var(--color-warning-600)' : ''}"></i></div>` : ''}</div>
    </a>`;
  }).join('');
}

/* ================= PAGES ================= */
const PAGES = {};
PAGES.overview = () => {
  const range = Q.get('range') || '7d', R = A.agg.ranges[range], rl = { '24h': '24 giờ qua', '7d': '7 ngày qua', '30d': '30 ngày qua' }[range];
  const ao = R.byAO || {}, dup = ao['ADMISSION_DUPLICATE|DENIED'] || 0, payf = ao['PAYMENT_CAPTURED_OR_CONFIRMED|FAILURE'] || 0, openItems = 3, fails = A.recon.failures.filter((f) => !f.resolvedAt);
  const crit = fails.find((f) => C.failureKinds[f.kind].severity === 'critical');
  const att = [
    ['critical', 'alert', fails.length + ' lỗi tiếp nhận chưa xử lý', crit ? `Có một lỗi <b>${C.failureKinds[crit.kind].label.toLowerCase()}</b>: bản ghi đã lưu có thể bị sửa. Cần báo Technical Lead.` : 'Bản ghi bị từ chối khi nhận.', 'Xem lỗi', 'recon.html?tab=failures'],
    ['warning', 'refresh', openItems + ' mục lệch so với nguồn', 'Có 2 bản ghi nguồn đã gửi nhưng trung tâm chưa có. Có thể phát lại an toàn.', 'Đối soát ngay', 'recon.html'],
    ['warning', 'copy', dup + ' vé bị quét trùng', 'Cùng một vé được quét lại ở cổng. Xem có phải khách quét lại hay vé bị sao chép.', 'Xem các lượt quét trùng', 'log.html?preset=duplicate'],
    ['warning', 'money', payf + ' thanh toán lỗi', 'Thanh toán thử nghiệm bị lỗi khi xử lý. Khách có thể đã mất đơn giữ chỗ.', 'Xem thanh toán lỗi', 'log.html?preset=payment'],
  ];
  const notable = A.events.filter((e) => ['warning', 'critical'].includes(sevOf(e))).slice(0, 5);
  const ords = ['SUCCESS', 'FAILURE', 'DENIED'];
  const main = `
  <section aria-labelledby="att-h"><div class="row between" style="margin-bottom:.75rem"><h2 id="att-h" style="font:650 1.0625rem/1.5rem var(--font-sans);letter-spacing:0">Cần bạn xem hôm nay</h2><div class="seg" role="group" aria-label="Khoảng thời gian">${[['24h', '24 giờ'], ['7d', '7 ngày'], ['30d', '30 ngày']].map(([k, l]) => `<a href="?range=${k}" ${k === range ? 'aria-current="true"' : ''}>${l}</a>`).join('')}</div></div>
   <div class="attn">${att.map(([s, i, big, p, cta, href]) => `<a class="sev sev-${s}" href="${href}"><div class="row" style="gap:.6rem;flex-wrap:nowrap"><span class="mark" style="width:2.25rem;height:2.25rem">${ic(i)}</span><span class="big" style="font-size:1.25rem;line-height:1.6rem">${big}</span></div><p>${p}</p><span class="cta">${cta} ${ic('arrow', 'sm')}</span></a>`).join('')}</div></section>
  <section class="kpis" aria-label="Số liệu ${rl}">
   <div class="kpi"><div class="l">${ic('list', 'sm')}Bản ghi (${rl})</div><div class="v">${num(R.total)}</div><div class="d">${num(Math.round(R.total / (range === '24h' ? 24 : range === '7d' ? 7 : 30)))} mỗi ${range === '24h' ? 'giờ' : 'ngày'} trung bình</div></div>
   <div class="kpi"><div class="l">${ic('check', 'sm')}Thành công</div><div class="v">${String(Math.round(R.byOutcome.SUCCESS / R.total * 1000) / 10).replace('.', ',')}%</div><div class="d">${num(R.byOutcome.SUCCESS)} bản ghi</div></div>
   <div class="kpi ${R.byOutcome.DENIED > 0 ? 'warn' : ''}"><div class="l">${ic('stop', 'sm')}Bị từ chối</div><div class="v">${num(R.byOutcome.DENIED || 0)}</div><div class="d">quyền hoặc chính sách không cho phép</div></div>
   <div class="kpi ${R.byOutcome.FAILURE > 0 ? 'warn' : ''}"><div class="l">${ic('alert', 'sm')}Lỗi hệ thống</div><div class="v">${num(R.byOutcome.FAILURE || 0)}</div><div class="d">hệ thống gặp sự cố khi xử lý</div></div></section>
  <section class="grid-2">
   <div class="cardx chart"><div class="row between"><div><h2>Số bản ghi theo thời gian</h2><p class="why" style="margin-top:.15rem">Cột nhô đỏ hoặc cam là lúc có nhiều việc bị từ chối hoặc lỗi.</p></div></div>${volumeChart(range)}${legend(ords)}</div>
   <div class="cardx"><h2>Kết quả chung</h2><p class="why">Phần lớn việc diễn ra bình thường; phần còn lại cần theo dõi.</p>${donut(R)}</div></section>
  <section class="grid-2">
   <div class="cardx"><div class="row between"><h2>Việc xảy ra nhiều nhất (${rl})</h2><a href="log.html" style="font-size:.8125rem;font-weight:600">Mở nhật ký</a></div><div>${topActions(R)}</div></div>
   <div class="cardx"><div class="row between"><h2>Sức khỏe ghi nhận &amp; đối soát</h2><a href="recon.html" style="font-size:.8125rem;font-weight:600">Chi tiết</a></div><p class="why">So số bản ghi trung tâm có với số nguồn đã ghi, ở lần đối soát gần nhất.</p><div>${health()}</div></div></section>
  <section class="list-card"><div class="list-tools"><b style="color:var(--color-ink-950)">Việc đáng chú ý gần đây</b><a href="log.html?preset=attention" style="font-weight:600">Xem tất cả cần xem xét</a></div>${notable.map((e) => row(e)).join('')}</section>`;
  shell('overview', 'Trung tâm audit', 'Ai đã làm gì, khi nào, và hệ thống có ghi đủ không. Chỉ đọc: không bản ghi nào sửa hay xóa được.', main);
};
const PRESETS = {
  attention: ['Cần xem xét', 'alert', (e) => ['warning', 'critical'].includes(sevOf(e))], failed: ['Lỗi hệ thống', 'alert', (e) => e.outcome === 'FAILURE'], denied: ['Bị từ chối', 'stop', (e) => e.outcome === 'DENIED'],
  duplicate: ['Vé quét trùng', 'copy', (e) => e.action === 'ADMISSION_DUPLICATE'], payment: ['Thanh toán lỗi', 'money', (e) => e.action.startsWith('PAYMENT') && e.outcome !== 'SUCCESS'],
  account: ['Tài khoản & quyền', 'user', (e) => e.domain === 'IDENTITY' && !['LOGIN', 'TOKEN_REFRESHED'].includes(e.action)], admin: ['Việc của quản trị', 'shield', (e) => e.domain === 'AUDIT' || e.actor.roles?.includes('ADMIN')],
};
PAGES.log = () => {
  const preset = Q.get('preset') || (Q.get('action') || Q.get('outcome') ? '' : ''), range = Q.get('range') || '7d', dense = Q.get('dense') === '1';
  let evs = A.events.slice(); const hrs = { '24h': 24, '7d': 168, '30d': 720, today: 17 }[range] || 168;
  evs = evs.filter((e) => NOW - new Date(e.occurredAt) <= hrs * 3600e3);
  if (PRESETS[preset]) evs = evs.filter(PRESETS[preset][2]); if (Q.get('action')) evs = evs.filter((e) => e.action === Q.get('action')); if (Q.get('outcome')) evs = evs.filter((e) => e.outcome === Q.get('outcome'));
  if (Q.get('quiet') === '1') evs = evs.filter((e) => !(['TOKEN_REFRESHED', 'EMAIL_VERIFICATION_REQUESTED', 'AUDIT_SENSITIVE_READ'].includes(e.action) || (e.action === 'LOGIN' && e.outcome === 'SUCCESS')));
  evs = evs.slice(0, 40);
  const sheetId = Q.get('sheet') === 'dup' ? A.stories.duplicate : Q.get('sheet'); const sel = sheetId ? A.events.find((e) => e.eventId === sheetId) : null;
  const quiet = Q.get('quiet') === '1'; const q = (o) => '?' + new URLSearchParams(Object.assign({}, preset && { preset }, range !== '7d' && { range }, dense && { dense: 1 }, quiet && { quiet: 1 }, o)).toString();
  const chip = (k, l, i) => `<a class="chip sm" href="${q({ preset: k })}" ${preset === k ? 'aria-current="true"' : ''}>${ic(i)}${l}</a>`;
  let lastDay = '', rows = '';
  evs.forEach((e) => { const dk = dayKey(e.occurredAt); if (dk !== lastDay) { lastDay = dk; const isT = dk === dayKey(NOW), isY = dk === dayKey(new Date(NOW - 86400e3)); rows += `<div class="day">${isT ? 'Hôm nay' : isY ? 'Hôm qua' : ''} · ${dm(e.occurredAt)}</div>`; } rows += row(e, sel && e.eventId === sel.eventId); });
  const active = [PRESETS[preset] && PRESETS[preset][0], Q.get('action') && 'Việc: ' + (cat(Q.get('action'))?.label || Q.get('action')), Q.get('outcome') && C.outcomes[Q.get('outcome')].label].filter(Boolean);
  const main = `
  <section class="fbar" aria-label="Bộ lọc">
   <div class="frow" style="flex-wrap:nowrap"><div class="input-icon" style="flex:1;min-width:0">${ic('search')}<input class="input" placeholder="Tìm theo tên người, mã vé, mã truy vết…" aria-label="Tìm kiếm" id="q"></div><button class="btn btn-secondary" style="flex:none">${ic('filter', 'sm')}<span class="hide-sm">Thêm bộ lọc</span></button></div>
   <div class="frow"><span class="flabel">Thời gian</span><div class="frow scroll" style="gap:.5rem">${[['today', 'Hôm nay'], ['24h', '24 giờ'], ['7d', '7 ngày'], ['30d', '30 ngày']].map(([k, l]) => `<a class="chip sm" href="${q({ range: k })}" ${range === k ? 'aria-current="true"' : ''}>${l}</a>`).join('')}<a class="chip sm" href="#">${ic('calendar')}Chọn ngày…</a></div></div>
   <div class="frow"><span class="flabel">Lọc nhanh</span><div class="frow scroll" style="gap:.5rem">${Object.entries(PRESETS).map(([k, [l, i]]) => chip(k, l, i)).join('')}<a class="chip sm" href="${q({ quiet: quiet ? '' : 1 })}" ${quiet ? 'aria-current="true"' : ''}>${ic('eye')}Ẩn việc thường ngày</a></div></div>
   <div class="frow"><span class="flabel">Đã lưu</span><div class="frow scroll" style="gap:.5rem"><a class="chip sm saved" href="${q({ preset: 'duplicate', range: '7d' })}">${ic('heart')}Quét trùng tuần này</a><a class="chip sm saved" href="${q({ preset: 'payment', range: '30d' })}">${ic('heart')}Lỗi thanh toán 30 ngày</a><a class="chip sm saved" href="${q({ preset: 'admin' })}">${ic('heart')}Việc của quản trị</a><a class="chip sm" href="#" style="border-color:transparent;color:var(--color-brand-700)">${ic('plus')}Lưu bộ lọc này</a></div></div>
   ${active.length ? `<div class="active-filter"><span>Đang lọc:</span>${active.map((a) => `<span class="chip sm" aria-current="true" style="min-height:2rem">${esc(a)} ${ic('x', 'sm')}</span>`).join('')}<a href="log.html" style="font-weight:600;font-size:.8125rem">Xóa bộ lọc</a></div>` : ''}
  </section>
  <section class="list-card ${dense ? 'dense' : ''}" aria-label="Danh sách bản ghi"><div class="list-tools"><span>Hiển thị <b style="color:var(--color-ink-950)">${evs.length}</b> bản ghi mới nhất${evs.length === 40 ? ' (còn nữa)' : ''}</span>
   <span class="row" style="gap:.5rem"><span class="shortcuts"><span><span class="kbd">j</span> <span class="kbd">k</span> chuyển dòng</span><span><span class="kbd">Enter</span> mở</span><span><span class="kbd">/</span> tìm</span></span>
   <span class="seg" aria-label="Mật độ"><a href="${q({ dense: '' })}" ${!dense ? 'aria-current="true"' : ''}>Thoải mái</a><a href="${q({ dense: 1 })}" ${dense ? 'aria-current="true"' : ''}>Gọn</a></span></span></div>
   <div role="listbox" aria-label="Bản ghi">${rows || `<div class="empty">${ic('search', 'lg')}<b style="color:var(--color-ink-900)">Không có bản ghi nào khớp</b><span>Thử mở rộng khoảng thời gian hoặc bỏ bớt bộ lọc.</span><a class="btn btn-secondary" href="log.html">Xóa bộ lọc</a></div>`}</div>
   ${rows ? `<div class="more"><button class="btn btn-secondary">Tải thêm bản ghi cũ hơn</button></div>` : ''}</section>`;
  shell('log', 'Nhật ký audit', 'Mỗi dòng là một việc đã xảy ra, viết thành câu. Bấm vào dòng để xem chi tiết, người liên quan và dữ liệu gốc.', main, sel ? sheet(sel) : '');
  document.addEventListener('keydown', (ev) => { if (ev.target.tagName === 'INPUT') { if (ev.key === 'Escape') ev.target.blur(); return; } const rows = [...document.querySelectorAll('.srow')]; let i = rows.findIndex((r) => r.getAttribute('aria-selected') === 'true' || r === document.activeElement);
    if (ev.key === '/') { ev.preventDefault(); $('#q').focus(); } else if (ev.key === 'j' || ev.key === 'k') { i = Math.max(0, Math.min(rows.length - 1, i + (ev.key === 'j' ? 1 : -1))); rows.forEach((r) => r.setAttribute('aria-selected', 'false')); rows[i].setAttribute('aria-selected', 'true'); rows[i].focus(); rows[i].scrollIntoView({ block: 'nearest' }); } else if (ev.key === 'Escape') { const s = $('#sheet'); if (s) s.remove(); } });
  document.querySelectorAll('[data-close]').forEach((b) => b.addEventListener('click', () => $('#sheet').remove()));
  document.querySelectorAll('.srow').forEach((r) => r.addEventListener('click', (ev) => { ev.preventDefault(); const e = A.events.find((x) => x.eventId === r.dataset.id); const old = $('#sheet'); if (old) old.remove(); document.body.insertAdjacentHTML('beforeend', sheet(e)); document.querySelectorAll('.srow').forEach((x) => x.setAttribute('aria-selected', x === r ? 'true' : 'false')); $('[data-close]').addEventListener('click', () => $('#sheet').remove()); }));
};
PAGES.trace = () => {
  const mode = Q.get('mode') || 'corr'; let id = Q.get('id');
  let evs, title, subj;
  if (mode === 'ticket') { id = id || A.stories.ticket; evs = A.events.filter((e) => e.resource.id === id || e.metadata?.ticket_id === id); subj = dirName(id)?.name || 'vé'; title = 'Lịch sử của ' + subj; }
  else if (mode === 'actor') { id = id || A.stories.traceBuyer; evs = A.events.filter((e) => e.actor.id === id); subj = dirName(id)?.name || 'người dùng'; title = 'Mọi việc ' + subj + ' đã làm'; evs = evs.slice(0, 12); }
  else { id = id || A.stories.traceCorrelation; evs = A.events.filter((e) => e.correlationId === id); subj = id; title = 'Chuỗi xử lý của một yêu cầu'; }
  evs.sort((a, b) => a.occurredAt.localeCompare(b.occurredAt));
  const t0 = new Date(evs[0].occurredAt), t1 = new Date(evs.at(-1).occurredAt), svcs = [...new Set(evs.map((e) => e.sourceService))];
  const worst = evs.map((e) => ['info', 'notice', 'warning', 'critical'].indexOf(sevOf(e))).reduce((a, b) => Math.max(a, b), 0), wl = ['info', 'notice', 'warning', 'critical'][worst];
  const bad = evs.find((e) => e.outcome === 'FAILURE' || e.outcome === 'DENIED');
  let story = '';
  if (mode === 'corr' && bad) { const nx = evs[evs.indexOf(bad) + 1]; story = `<div class="callout sev sev-${sevOf(bad)}">${ic('alert')}<div><b>Điểm lỗi:</b> ${sentence(bad, bad)}. ${nx ? '<b>Sau đó:</b> ' + sentence(nx, nx) + '.' : ''}</div></div>`; }
  if (mode === 'ticket') story = `<div class="callout sev sev-notice">${ic('info')}<div><b>Có hai lần quét cách nhau ${dur(Math.round((new Date(evs.at(-1).occurredAt) - new Date(evs.at(-2).occurredAt)) / 1000))}.</b> Lần đầu cho vào ở <b>Cổng A</b>, lần hai bị từ chối ở <b>Cổng B</b> vì vé đã dùng. <span class="muted">Các lượt quét được nối vào vé qua <span class="code">metadata.ticket_id</span> (API hiện chưa lọc được theo trường này, xem đề xuất).</span></div></div>`;
  let items = '', prev = null;
  evs.forEach((e) => {
    const s = sevOf(e), off = Math.round((new Date(e.occurredAt) - t0) / 1000);
    if (prev && (new Date(e.occurredAt) - new Date(prev.occurredAt)) > 60e3 * (mode === 'corr' ? 1 : 30)) items += `<div class="gap">${ic('clock', 'sm')}${dur(Math.round((new Date(e.occurredAt) - new Date(prev.occurredAt)) / 1000))} sau</div>`;
    items += `<div class="tl-item"><div class="tl-off">${mode === 'corr' ? '+' + Math.floor(off / 60) + ':' + String(off % 60).padStart(2, '0') : hm(e.occurredAt)}<small>${mode === 'corr' ? hms(e.occurredAt) : dm(e.occurredAt)}</small></div><span class="mark sev sev-${s}">${ic(iconOf(e))}</span>
    <a class="tl-card sev sev-${s}" href="log.html?sheet=${e.eventId}" style="text-decoration:none;color:inherit"><div class="say" style="font-weight:600;line-height:1.45rem">${sentence(e, e)}</div><div class="meta" style="display:flex;gap:.4rem;flex-wrap:wrap;align-items:center"><span class="svc svc-${e.sourceService}">${esc(C.sources[e.sourceService])}</span>${sevPill(s)}${oBadge(e.outcome)}${e.reasonCode ? `<span class="reason">${esc(reasonLabel(e.reasonCode))}</span>` : ''}<span class="code">${esc(e.action)}</span></div></a></div>`;
    prev = e;
  });
  const span = Math.round((t1 - t0) / 1000), lanes = svcs.map((sv) => `<div class="row" style="gap:.5rem;font-size:.75rem;flex-wrap:nowrap"><span class="svc svc-${sv}" style="min-width:8.5rem;justify-content:center">${esc(C.sources[sv])}</span><span class="muted">${evs.filter((e) => e.sourceService === sv).length} bước</span></div>`).join('');
  const main = `
  <section class="cardx" style="gap:.85rem"><div class="row between"><div class="seg" role="tablist" aria-label="Truy vết theo">${[['corr', 'Theo yêu cầu'], ['ticket', 'Theo vé'], ['actor', 'Theo người']].map(([k, l]) => `<a href="?mode=${k}" ${mode === k ? 'aria-current="true"' : ''}>${l}</a>`).join('')}</div>
    <div class="input-icon" style="flex:1;min-width:14rem;max-width:30rem">${ic('search')}<input class="input" value="${esc(mode === 'corr' ? id : mode === 'ticket' ? dirName(id)?.name : dirName(id)?.name)}" aria-label="Mã truy vết, vé hoặc người"></div></div>
   <div class="row" style="gap:1.5rem"><div><div class="eyebrow">${mode === 'corr' ? 'Mã truy vết' : mode === 'ticket' ? 'Vé' : 'Người'}</div><h2 style="font:650 1.25rem/1.7rem var(--font-display)">${esc(title)}</h2></div>
    <div class="row" style="gap:1.5rem;margin-left:auto"><div><div class="eyebrow">Sự kiện</div><b style="font-size:1.1rem">${evs.length}</b></div><div><div class="eyebrow">Dịch vụ</div><b style="font-size:1.1rem">${svcs.length}</b></div><div><div class="eyebrow">Kéo dài</div><b style="font-size:1.1rem">${dur(span)}</b></div><div><div class="eyebrow">Mức cao nhất</div>${sevPill(wl, true)}</div></div></div>${story}</section>
  <section class="grid-2"><div class="cardx"><h2>Diễn biến theo thời gian</h2><p class="why">Từ trên xuống là cũ đến mới. Bấm một bước để xem chi tiết.</p><div class="tl">${items}</div></div>
   <div style="display:grid;gap:1.5rem"><div class="cardx"><h3>Dịch vụ tham gia</h3>${lanes}<p class="why" style="margin:0">Trình tự lấy theo giờ ghi nhận; API chưa trả quan hệ nguyên nhân giữa các bước (causationId).</p></div>
   <div class="cardx"><h3>Thông tin chuỗi</h3><dl class="tech" style="margin:0"><dt>Bắt đầu</dt><dd>${hms(evs[0].occurredAt)} ${dmy(evs[0].occurredAt)}</dd><dt>Kết thúc</dt><dd>${hms(evs.at(-1).occurredAt)}</dd>${mode === 'corr' ? `<dt>Mã truy vết</dt><dd>${esc(id)}</dd>` : ''}</dl><div class="alert alert-info" style="margin:0">${ic('eye')}<div>Mở chuỗi này đã được ghi lại (<span class="code">AUDIT_SENSITIVE_READ</span>).</div></div></div></div></section>`;
  shell('trace', 'Truy vết', 'Theo dấu một yêu cầu, một vé hoặc một người qua nhiều dịch vụ để trả lời "chuyện gì đã xảy ra".', main);
};

PAGES.recon = () => {
  const tab = Q.get('tab') || 'items', dlg = Q.get('dialog'), S = A.recon.status.asOf, R = A.recon;
  const tabs = `<div class="tabs" role="tablist" style="margin-bottom:-.5rem">${[['items', 'Mục lệch (3)'], ['failures', 'Lỗi tiếp nhận (2)'], ['runs', 'Các lần chạy']].map(([k, l]) => `<a class="tab" href="?tab=${k}" role="tab" aria-selected="${tab === k}">${l}</a>`).join('')}</div>`;
  const srcCards = `<section class="grid-3">${S.sources.filter((s) => s.checkpoint).map((s) => { const open = Object.values(s.openItemsByKind).reduce((a, b) => a + b, 0), cp = s.checkpoint;
    return `<div class="cardx sev sev-${open ? 'warning' : 'info'}" style="${open ? 'border-color:var(--color-warning-200)' : ''}"><div class="row between"><h3>${C.sources[s.sourceService]}</h3>${open ? `<span class="sev-pill sev sev-warning">${ic('alert')}${open} mục lệch</span>` : `<span class="o-badge o-SUCCESS">${ic('check')}Khớp</span>`}</div>
     <div class="row" style="align-items:baseline;gap:.4rem"><span style="font:650 1.75rem/2rem var(--font-display)">${num(cp.centralEventCount)}</span><span class="muted">/ ${num(cp.sourceEventCount)} bản ghi nguồn</span></div><div class="meter"><i style="width:${cp.centralEventCount / cp.sourceEventCount * 100}%;${open ? 'background:var(--color-warning-600)' : ''}"></i></div>
     <div class="muted" style="font-size:.8125rem">Đối soát lần cuối ${rel(cp.lastCompleteStartedAt)} (${hm(cp.lastCompleteStartedAt)})</div></div>`; }).join('')}
    <div class="cardx"><h3>Cách đọc trang này</h3><p style="font-size:.8125rem;color:var(--color-ink-700)">Hệ thống so danh sách bản ghi của từng dịch vụ nguồn với kho audit. <b>"Khớp"</b> chỉ đúng tại lần chạy gần nhất, không phải cam kết rằng không bao giờ mất bản ghi.</p></div></section>`;
  let body = '';
  if (tab === 'items') {
    const its = R.items.filter((i) => !i.closedAt);
    body = `<section class="list-card"><div class="list-tools"><div class="frow scroll" style="gap:.5rem"><a class="chip sm" aria-current="true" href="#">Đang mở</a><a class="chip sm" href="#">Đã đóng</a><a class="chip sm" href="#">Mất ở trung tâm</a><a class="chip sm" href="#">Mọi nguồn</a></div><span class="muted">Chọn nhiều mục để phát lại cùng lúc</span></div>
    ${its.map((i) => { const k = C.itemKinds[i.kind], rs = i.reviewState ? C.reviewStates[i.reviewState] : null;
      return `<div class="item sev sev-${k.severity}"><input type="checkbox" class="cb" ${k.replayable ? '' : 'disabled'} aria-label="Chọn mục ${i.itemId}"><div><div class="row" style="gap:.5rem;margin-bottom:.35rem"><span class="sev-pill sev sev-${k.severity}">${ic(C.severity[k.severity].icon)}${C.severity[k.severity].label}</span><h4>${k.label}</h4>${rs ? `<span class="b-info badge">${ic(rs.icon)}${rs.label}</span>` : `<span class="badge b-neutral">Chưa ai xem</span>`}</div>
       <p style="font-size:.875rem;color:var(--color-ink-700)">${k.explain}</p><div class="meta" style="display:flex;gap:.4rem;flex-wrap:wrap;margin-top:.4rem"><span class="svc svc-${i.sourceService}">${esc(C.sources[i.sourceService])}</span><span class="ent">${ic('clock')}Phát hiện ${rel(i.openedAt)}</span><span class="code">bản ghi ${i.eventId.slice(0, 8)}…</span><span class="code">item #${i.itemId}</span></div>
       <div class="do"><b>Nên làm:</b> ${k.action}</div></div>
       <div class="acts">${k.replayable ? `<a class="btn btn-primary" href="export.html?panel=replay&state=confirm">${ic('refresh', 'sm')}Phát lại</a>` : ''}<a class="btn btn-secondary" href="?tab=items&dialog=review">${ic('eye', 'sm')}Ghi chú rà soát</a></div></div>`; }).join('')}</section>`;
  } else if (tab === 'failures') {
    body = `<div class="alert alert-info">${ic('info')}<div><b>Lỗi tiếp nhận là bản ghi dịch vụ nguồn gửi sang nhưng trung tâm từ chối.</b>Trung tâm không lưu chúng, nên ở đây chỉ có thông tin lỗi, không có nội dung bản ghi. API hiện chưa cho đánh dấu "đã xử lý"; mục tự đóng khi nguồn gửi lại đúng.</div></div>
    <section class="list-card">${R.failures.map((f) => { const k = C.failureKinds[f.kind], done = !!f.resolvedAt;
      return `<div class="item sev sev-${done ? 'info' : k.severity}" style="grid-template-columns:2.5rem minmax(0,1fr) auto"><span class="mark">${ic(done ? 'check' : C.severity[k.severity].icon)}</span><div><div class="row" style="gap:.5rem;margin-bottom:.3rem"><h4>${k.label}</h4>${done ? `<span class="o-badge o-SUCCESS">${ic('check')}Đã xử lý ${rel(f.resolvedAt)}</span>` : `<span class="sev-pill sev sev-${k.severity}">${ic(C.severity[k.severity].icon)}${C.severity[k.severity].label}</span><span class="badge b-neutral">Chưa xử lý</span>`}</div>
       <p style="font-size:.875rem;color:var(--color-ink-700)">${k.explain}</p><div class="meta" style="display:flex;gap:.4rem;flex-wrap:wrap;margin-top:.4rem"><span class="svc svc-${f.sourceService}">${esc(C.sources[f.sourceService])}</span><span class="ent">${ic('refresh')}Gặp ${f.occurrences} lần</span><span class="ent">${ic('clock')}Lần đầu ${rel(f.firstSeenAt)}</span><span class="ent">Gần nhất ${rel(f.lastSeenAt)}</span><span class="code">${esc(f.reasonCode)}</span></div>
       ${f.storedFingerprint ? `<dl class="cmp"><dt>Bản đã lưu</dt><dd>${f.storedFingerprint.slice(0, 40)}…</dd><dt>Bản mới gửi</dt><dd class="diffhl">${f.incomingFingerprint.slice(0, 40)}…</dd></dl>` : ''}
       ${done ? '' : `<div class="do"><b>Nên làm:</b> ${k.action}</div>`}</div></div>`; }).join('')}</section>`;
  } else {
    body = `<section class="list-card"><div class="table-wrap"><table class="t"><thead><tr><th>Bắt đầu</th><th>Nguồn</th><th>Trạng thái</th><th class="num">Số bản ghi nguồn</th><th class="num">Khớp</th><th class="num">Lệch</th><th>Thời gian chạy</th></tr></thead><tbody>${R.runs.slice(0, 10).map((r) => { const st = C.runStatus[r.status];
      return `<tr><td>${hm(r.startedAt)} · ${dm(r.startedAt)}<br><span class="muted" style="font-size:.75rem">${rel(r.startedAt)}</span></td><td><span class="svc svc-${r.sourceService}">${esc(C.sources[r.sourceService])}</span></td><td><span class="badge b-${st.tone === 'danger' ? 'danger' : st.tone === 'warning' ? 'warning' : st.tone === 'success' ? 'success' : 'info'}">${ic(st.icon)}${st.label}</span></td><td class="num">${r.sourceCount == null ? '—' : num(r.sourceCount)}</td><td class="num">${r.matchedCount == null ? '—' : num(r.matchedCount)}</td><td class="num">${r.discrepancyCount ? `<b style="color:var(--color-warning-800)">${r.discrepancyCount}</b>` : r.discrepancyCount === 0 ? '0' : '—'}</td><td>${dur(Math.round((new Date(r.finishedAt) - new Date(r.startedAt)) / 1000))}</td></tr>`; }).join('')}</tbody></table></div></section>`;
  }
  const dialog = dlg === 'review' ? `<div class="scrim"><div class="dlg" role="dialog" aria-modal="true" aria-labelledby="rv"><div class="dlg-h"><span class="mark sev sev-notice">${ic('eye')}</span><div><h2 id="rv">Ghi chú rà soát</h2><p class="muted" style="font-size:.875rem">Mục #41 · Mất ở trung tâm · Dịch vụ bán vé</p></div></div>
   <div class="dlg-b"><div role="radiogroup" aria-label="Trạng thái" style="display:grid;gap:.6rem"><div class="opt" role="radio" aria-checked="true">${ic('eye')}<b>Đang điều tra</b><small>Chưa kết luận, bạn đang tìm nguyên nhân.</small></div><div class="opt" role="radio" aria-checked="false">${ic('check')}<b>Đã xác nhận</b><small>Bạn đã biết và chấp nhận theo dõi tiếp.</small></div></div>
    <div class="field"><label for="why">Lý do / ghi chú (10 đến 1000 ký tự)</label><textarea id="why" class="input">Đã hỏi đội vé: bản ghi gửi lúc 02:10, đang chờ kiểm tra hàng đợi.</textarea><span class="hint">66/1000 ký tự</span></div>
    <div class="alert alert-info">${ic('info')}<div>Ghi chú được lưu kèm tên bạn và <b>không thay đổi hay đóng mục này</b>. Mục chỉ đóng khi đối soát thấy khớp hoặc sau khi phát lại.</div></div></div>
   <div class="dlg-f"><a class="btn btn-secondary" href="?tab=items">Hủy</a><a class="btn btn-primary" href="?tab=items">Lưu ghi chú</a></div></div></div>` : '';
  shell('recon', 'Đối soát &amp; tiếp nhận', 'Kiểm tra hệ thống có làm mất hay từ chối bản ghi nào không, và xử lý từng trường hợp.', `${srcCards}${tabs}${body}`, dialog);
};

PAGES.export = () => {
  const panel = Q.get('panel') || 'export', st = Q.get('state') || 'idle', R = A.recon;
  const steps = (cur, labels) => `<ul class="steps">${labels.map((l, i) => `<li class="${i < cur ? 'done' : i === cur ? 'cur' : ''}"><span class="st">${i < cur ? ic('check', 'sm') : i === cur ? ic('refresh', 'sm') : ''}</span><span>${l}</span><span class="muted" style="font-size:.75rem">${i < cur ? 'xong' : i === cur ? 'đang làm' : ''}</span></li>`).join('')}</ul>`;
  const exportCard = `<div class="cardx"><h2>Xuất nhật ký ra tệp</h2><p class="why">Dùng khi cần gửi cho kiểm toán hoặc lưu trữ. Tối đa 10.000 dòng mỗi lần; quá thì phải thu hẹp thời gian.</p>
   <div class="field"><span class="label">Phạm vi (lấy từ bộ lọc ở Nhật ký)</span><div class="frow"><span class="chip sm" aria-current="true">7 ngày qua</span><span class="chip sm" aria-current="true">Bị từ chối</span><a class="btn btn-ghost" href="log.html">Đổi bộ lọc</a></div></div>
   <div class="field"><span class="label">Định dạng</span><div class="grid-eq" style="gap:.75rem"><div class="opt" role="radio" aria-checked="true">${ic('list')}<b>CSV</b><small>Mở bằng Excel. Ô bắt đầu bằng = + - @ được vô hiệu hóa.</small></div><div class="opt" role="radio" aria-checked="false">${ic('scroll')}<b>NDJSON</b><small>Mỗi dòng một bản ghi JSON, cho hệ thống khác đọc.</small></div></div></div>
   <div class="alert alert-info">${ic('shield')}<div>Tệp chỉ gồm thông tin nhận dạng và tóm tắt. <b>Không gồm nội dung trước/sau và dữ liệu bổ sung.</b></div></div>
   <div class="row"><a class="btn btn-primary btn-lg" href="?state=confirm">${ic('download', 'sm')}Xuất tệp…</a><span class="muted" style="font-size:.8125rem">Việc xuất được ghi vào nhật ký</span></div></div>`;
  const hist = `<div class="cardx"><h3>Lần xuất gần đây</h3><p class="why">Lấy từ nhật ký (<span class="code">AUDIT_EXPORT_CREATED</span>). Tệp không được lưu lại trên máy chủ.</p>${A.events.filter((e) => e.action === 'AUDIT_EXPORT_CREATED').slice(0, 4).map((e) => `<div class="src" style="grid-template-columns:2.25rem 1fr auto"><span class="mark" style="width:2.25rem;height:2.25rem">${ic('download')}</span><div><div class="t" style="font-size:.875rem">${e.metadata ? fv('row_count', e.metadata.row_count) + ' dòng · ' + String(e.metadata.format).toUpperCase() : ''}</div><div class="s">${esc(actorName(e))} · ${rel(e.occurredAt)}</div></div><span class="code">${hm(e.occurredAt)}</span></div>`).join('')}</div>`;
  const miss = R.items.filter((i) => !i.closedAt && i.kind === 'MISSING_IN_CENTRAL');
  const replayCard = `<div class="cardx"><h2>Phát lại bản ghi bị thiếu</h2><p class="why">Chỉ dùng cho mục "Mất ở trung tâm": trung tâm lấy lại bản ghi từ dịch vụ nguồn. Không lặp lại bất kỳ giao dịch nào.</p>
   ${miss.map((i, n) => `<label class="item" style="grid-template-columns:auto 1fr auto;padding:.8rem 0;border-bottom:1px solid var(--color-ink-100)"><input type="checkbox" class="cb" checked><div><b style="font-size:.9rem">${C.itemKinds[i.kind].label}</b><div class="muted" style="font-size:.8125rem">${esc(C.sources[i.sourceService])} · phát hiện ${rel(i.openedAt)}</div></div><span class="code">#${i.itemId}</span></label>`).join('')}
   <div class="row"><a class="btn btn-primary btn-lg" href="?panel=replay&state=confirm">${ic('refresh', 'sm')}Phát lại ${miss.length} bản ghi…</a></div></div>`;
  let dlg = '';
  if (panel === 'export' && st === 'confirm') dlg = `<div class="scrim"><div class="dlg" role="alertdialog" aria-modal="true" aria-labelledby="d1"><div class="dlg-h"><span class="mark sev sev-notice">${ic('download')}</span><div><h2 id="d1">Xuất nhật ký ra CSV?</h2><p class="muted" style="font-size:.875rem">7 ngày qua · Bị từ chối</p></div></div><div class="dlg-b"><ul class="will"><li class="yes">${ic('check')}<span>Tệp CSV gồm: thời gian, hành động, kết quả, lý do, người thực hiện, đối tượng, mã truy vết.</span></li><li class="no">${ic('x')}<span>Không gồm nội dung trước/sau và dữ liệu bổ sung.</span></li><li class="yes">${ic('eye')}<span>Việc xuất của bạn sẽ được ghi lại trước khi tệp được tạo. Nếu không ghi được, sẽ không có tệp.</span></li><li class="no">${ic('clock')}<span>Mỗi lần chỉ một lệnh xuất; vượt 10.000 dòng sẽ bị từ chối chứ không cắt bớt.</span></li></ul></div><div class="dlg-f"><a class="btn btn-secondary" href="export.html">Hủy</a><a class="btn btn-primary" href="?state=progress">Xuất tệp</a></div></div></div>`;
  if (panel === 'export' && st === 'progress') dlg = `<div class="scrim"><div class="dlg" role="dialog" aria-modal="true" aria-busy="true" aria-labelledby="d1"><div class="dlg-h"><span class="mark sev sev-notice">${ic('download')}</span><div><h2 id="d1">Đang xuất…</h2><p class="muted" style="font-size:.875rem">Đừng đóng cửa sổ này.</p></div></div><div class="dlg-b"><div class="pbar ind"><i></i></div>${steps(2, ['Kiểm tra bộ lọc và giới hạn 10.000 dòng', 'Ghi lại việc xuất vào nhật ký', 'Tạo tệp và tính mã kiểm tra', 'Tải tệp về máy'])}<p class="muted" style="font-size:.8125rem">Máy chủ trả tệp một lần nên không có phần trăm; thường dưới 30 giây.</p></div><div class="dlg-f"><button class="btn btn-secondary" disabled>Hủy</button></div></div></div>`;
  if (panel === 'export' && st === 'done') dlg = `<div class="scrim"><div class="dlg" role="dialog" aria-modal="true" aria-labelledby="d1"><div class="dlg-h"><span class="mark o-SUCCESS" style="--c:var(--color-success-800)">${ic('check')}</span><div><h2 id="d1">Đã xuất 312 dòng</h2><p class="muted" style="font-size:.875rem">Tệp đã được tải về máy của bạn.</p></div></div><div class="dlg-b"><dl class="tech" style="margin:0"><dt>Tên tệp</dt><dd>audit-export-5f0c…2a91.csv</dd><dt>Số dòng</dt><dd>312</dd><dt>Mã xuất</dt><dd>5f0c1a7e-…-2a91</dd></dl><div><div class="eyebrow" style="margin-bottom:.3rem">Mã kiểm tra SHA-256 (để đối chiếu tệp không bị sửa)</div><div class="hashrow"><span style="flex:1">9b1f6c0e4a77d2…c41e08aa73b5</span><button class="btn btn-secondary" style="min-height:2rem">${ic('copy', 'sm')}Chép</button></div></div></div><div class="dlg-f"><a class="btn btn-primary" href="export.html">Xong</a></div></div></div>`;
  if (panel === 'export' && st === 'error') dlg = `<div class="scrim"><div class="dlg" role="alertdialog" aria-modal="true" aria-labelledby="d1"><div class="dlg-h"><span class="mark sev sev-warning">${ic('alert')}</span><div><h2 id="d1">Chưa xuất được</h2><p class="muted code">EXPORT_TOO_LARGE · 422</p></div></div><div class="dlg-b"><p>${C.apiErrors.EXPORT_TOO_LARGE}</p><div class="alert alert-warning">${ic('info')}<div>Thử: chọn <b>24 giờ</b> hoặc <b>7 ngày</b> thay vì 30 ngày, hoặc thêm bộ lọc "Bị từ chối".</div></div></div><div class="dlg-f"><a class="btn btn-secondary" href="export.html">Đóng</a><a class="btn btn-primary" href="log.html">Đổi bộ lọc</a></div></div></div>`;
  const rr = [['INSERTED', 'Bản ghi #41 nạp lại thành công'], ['ALREADY_PRESENT', 'Bản ghi #42 đã có sẵn (đóng mục)']];
  if (panel === 'replay' && st === 'confirm') dlg = `<div class="scrim"><div class="dlg" role="alertdialog" aria-modal="true" aria-labelledby="d1"><div class="dlg-h"><span class="mark sev sev-warning">${ic('refresh')}</span><div><h2 id="d1">Phát lại ${miss.length} bản ghi?</h2><p class="muted" style="font-size:.875rem">Dịch vụ bán vé · Mất ở trung tâm</p></div></div><div class="dlg-b"><ul class="will"><li class="yes">${ic('check')}<span>Trung tâm lấy lại <b>đúng bản ghi gốc</b> từ dịch vụ nguồn (giữ nguyên thời gian và người thực hiện).</span></li><li class="no">${ic('x')}<span><b>Không</b> lặp lại giao dịch nào: không thu thêm tiền, không phát thêm vé.</span></li><li class="no">${ic('x')}<span>Không động vào mục Nội dung khác nhau hay Có ở trung tâm nhưng nguồn không có.</span></li><li class="yes">${ic('eye')}<span>Việc phát lại được ghi vào nhật ký trước khi bắt đầu. Mỗi lúc chỉ một lần phát lại.</span></li></ul></div><div class="dlg-f"><a class="btn btn-secondary" href="export.html?panel=replay">Hủy</a><a class="btn btn-primary" href="?panel=replay&state=progress">Phát lại ${miss.length} bản ghi</a></div></div></div>`;
  if (panel === 'replay' && st === 'progress') dlg = `<div class="scrim"><div class="dlg" role="dialog" aria-modal="true" aria-busy="true" aria-labelledby="d1"><div class="dlg-h"><span class="mark sev sev-notice">${ic('refresh')}</span><div><h2 id="d1">Đang phát lại…</h2></div></div><div class="dlg-b"><div class="pbar"><i style="width:50%"></i></div><ul class="steps"><li class="done"><span class="st">${ic('check', 'sm')}</span><span>Ghi lại yêu cầu phát lại</span><span class="muted" style="font-size:.75rem">xong</span></li><li class="done"><span class="st">${ic('check', 'sm')}</span><span>Bản ghi #41</span><span class="muted" style="font-size:.75rem">đã nạp lại</span></li><li class="cur"><span class="st">${ic('refresh', 'sm')}</span><span>Bản ghi #42</span><span class="muted" style="font-size:.75rem">đang lấy từ nguồn</span></li></ul></div><div class="dlg-f"><button class="btn btn-secondary" disabled>Đang chạy…</button></div></div></div>`;
  if (panel === 'replay' && st === 'done') dlg = `<div class="scrim"><div class="dlg" role="dialog" aria-modal="true" aria-labelledby="d1"><div class="dlg-h"><span class="mark o-SUCCESS" style="--c:var(--color-success-800)">${ic('check')}</span><div><h2 id="d1">Xong: 2 bản ghi</h2><p class="muted code">replayId 8c3e…b1f0</p></div></div><div class="dlg-b"><ul class="will">${rr.map(([k, t]) => `<li class="yes">${ic(C.replayResults[k].icon)}<span><b>${C.replayResults[k].label}</b> · ${t}</span></li>`).join('')}</ul><p class="muted" style="font-size:.8125rem">Mục đối soát sẽ tự đóng ở lần đối soát tiếp theo nếu khớp.</p></div><div class="dlg-f"><a class="btn btn-primary" href="recon.html">Về đối soát</a></div></div></div>`;
  const main = `<div class="grid-2 w13"><div style="display:grid;gap:1.5rem">${exportCard}${replayCard}</div>${hist}</div>`;
  shell('export', 'Xuất &amp; phát lại', 'Xuất nhật ký ra tệp, hoặc nạp lại bản ghi bị thiếu. Mọi thao tác đều được ghi lại và hỏi xác nhận.', main, dlg);
};

(PAGES[document.body.dataset.page] || (() => {}))();
})();
