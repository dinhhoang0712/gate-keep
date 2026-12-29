from lib import *
import p_organizer as po

CSS = po.CSS + '''
.filters{display:grid;grid-template-columns:2fr 1fr 1fr 1fr auto;gap:.75rem;align-items:end;padding:1.1rem 1.25rem;border-bottom:1px solid var(--color-ink-100)}
.t.audit td{font-size:.8125rem;padding:.7rem .9rem}.t.audit td:first-child,.t.audit td .mono{white-space:nowrap}
.t.audit tr.sel{background:var(--color-brand-50);box-shadow:inset 3px 0 0 var(--color-brand-600)}
.code{background:var(--color-gate-bg);color:#d6e4ea;border-radius:var(--radius-lg);padding:1rem 1.15rem;font:.8125rem/1.6 var(--font-mono);overflow-x:auto}
.code .k{color:#8fd0de}.code .s{color:#f2d27a}
.split{display:grid;grid-template-columns:minmax(0,1.6fr) minmax(0,1fr);gap:1.5rem;align-items:start}
.pagi{display:flex;justify-content:space-between;align-items:center;padding:.9rem 1.25rem;border-top:1px solid var(--color-ink-100);font-size:var(--text-sm);color:var(--color-ink-600);flex-wrap:wrap;gap:.5rem}
@media (max-width:64rem){.filters{grid-template-columns:1fr 1fr}.filters .field:first-child{grid-column:1/-1}}
@media (max-width:48rem){.card-pad[style*=grid-template-columns]{grid-template-columns:1fr!important}.filters{grid-template-columns:1fr}.t.audit td:first-child{white-space:normal}}
'''

ROWS = [
 ("17/12/2026 19:42:07", "checkin.scan.accepted", "Thiết bị Cổng A", "Vé EH-C543A2-0001", ("b-success", "check", "Thành công"), "9f3c-41ab"),
 ("17/12/2026 19:41:52", "checkin.scan.duplicate", "Thiết bị Cổng A", "Vé EH-C543A2-0001", ("b-danger", "copy", "Trùng lặp"), "9f3c-41aa"),
 ("17/12/2026 19:38:20", "payment.mock.completed", "minh.anh@…", "Đơn 7d21-0c5e", ("b-success", "check", "Thành công"), "7d21-0c5e"),
 ("17/12/2026 19:35:11", "device.key.revoked", "admin", "Thiết bị Cổng D", ("b-warning", "alert", "Cần xem xét"), "21be-88d0"),
 ("17/12/2026 19:33:58", "catalog.event.published", "ban.to.chuc@…", "Sự kiện c543a2f4", ("b-success", "check", "Thành công"), "a1d4-3f72"),
 ("17/12/2026 19:30:02", "identity.login.failed", "(không xác định)", "Tài khoản ***@example.com", ("b-danger", "x", "Thất bại"), "5c90-e1f3"),
 ("17/12/2026 19:27:45", "checkin.sync.batch", "Thiết bị Cổng B", "Lô 12 bản ghi", ("b-info", "refresh", "Đã đồng bộ"), "0b77-2d19"),
]


def build():
    rows = ""
    for i, (ts, act, who, res, st, cid) in enumerate(ROWS):
        rows += f'''<tr {'class="sel" aria-selected="true"' if i==1 else ''}><td class="mono" data-l="Thời gian">{ts}</td><td data-l="Hành động"><b class="mono" style="font-size:.8rem">{act}</b></td><td data-l="Tác nhân">{who}</td><td data-l="Đối tượng">{res}</td><td data-l="Kết quả"><span class="badge {st[0]}">{ic(st[1])}{st[2]}</span></td><td class="mono muted" data-l="Correlation">{cid}</td></tr>'''
    nav = [("shield", "Nhật ký audit", 1), ("refresh", "Đối soát", 0), ("money", "Thanh toán", 0), ("user", "Người dùng", 0), ("scan", "Thiết bị cổng", 0)]
    sidenav = "".join(f'<a href="#" {"aria-current=\"page\"" if a else ""}>{ic(i)}{l}</a>' for i, l, a in nav)
    mnav = "".join(f'<a href="#" {"aria-current=\"page\"" if a else ""}>{l}</a>' for i, l, a in nav)
    body = f'''<div class="shell">
 <aside class="side"><a class="brand" href="home.html"><img src="assets/logo-mark-light.svg" alt=""><b>Event<i>Hub</i></b></a>
  <div><p class="grp">Quản trị</p><nav>{sidenav}</nav></div>
  <div class="who"><span class="avatar">QT</span><div><b style="color:#fff;display:block">Quản trị viên</b><span style="font-size:var(--text-xs)">Chế độ: Quản trị</span></div></div></aside>
 <div><nav class="mnav">{mnav}</nav>
 <header class="top"><div><nav class="crumbs" aria-label="Breadcrumb"><span>Quản trị</span>{ic('chev','sm')}<span aria-current="page">Nhật ký audit</span></nav><h1 style="font:650 1.5rem/2rem var(--font-display)">Nhật ký audit</h1></div>
  <div class="row"><a class="btn btn-secondary" href="#">{ic('download','sm')}Xuất CSV</a></div></header>
 <main id="main" class="content">
  <section class="card" aria-labelledby="t1">
   <h2 id="t1" class="sr-only">Danh sách sự kiện audit</h2>
   <form class="filters"><div class="field"><label for="q">Tìm theo hành động, tác nhân hoặc mã</label><div class="input-icon">{ic('search')}<input id="q" class="input" placeholder="Ví dụ: checkin.scan"></div></div>
    <div class="field"><label for="f1">Kết quả</label><select id="f1" class="input"><option>Tất cả</option></select></div>
    <div class="field"><label for="f2">Từ ngày</label><input id="f2" class="input" value="17/12/2026"></div>
    <div class="field"><label for="f3">Đến ngày</label><input id="f3" class="input" value="17/12/2026"></div>
    <button class="btn btn-primary" type="button">{ic('filter','sm')}Lọc</button></form>
   <div class="table-wrap"><table class="t audit cards"><thead><tr><th>Thời gian</th><th>Hành động</th><th>Tác nhân</th><th>Đối tượng</th><th>Kết quả</th><th>Correlation</th></tr></thead><tbody>{rows}</tbody></table></div>
   <div class="pagi"><span>Hiển thị 1–7 trong 7 bản ghi minh họa</span><div class="row"><button class="btn btn-secondary" disabled>Trước</button><button class="btn btn-secondary" disabled>Sau</button></div></div>
  </section>
  <section class="card" aria-labelledby="d1"><div class="card-head"><h3 id="d1">Chi tiết bản ghi</h3><span class="badge b-danger">{ic('copy')}Trùng lặp</span></div>
   <div class="card-pad" style="display:grid;grid-template-columns:1fr 1.2fr;gap:1.5rem"><dl class="kv" style="border:0;padding:0;margin:0;grid-template-columns:1fr 1fr;display:grid;gap:1rem;align-content:start"><div><dt class="eyebrow">Hành động</dt><dd class="mono" style="margin:.2rem 0 0">checkin.scan.duplicate</dd></div><div><dt class="eyebrow">Thời gian</dt><dd style="margin:.2rem 0 0">19:41:52 · 17/12/2026</dd></div><div><dt class="eyebrow">Tác nhân</dt><dd style="margin:.2rem 0 0">Thiết bị Cổng A</dd></div><div><dt class="eyebrow">Correlation</dt><dd class="mono" style="margin:.2rem 0 0">9f3c-41aa</dd></div></dl>
   <div class="code" role="region" aria-label="Nội dung bản ghi" tabindex="0">{{<br>&nbsp;&nbsp;<span class="k">"outcome"</span>: <span class="s">"DUPLICATE"</span>,<br>&nbsp;&nbsp;<span class="k">"entryNo"</span>: 1,<br>&nbsp;&nbsp;<span class="k">"layer"</span>: <span class="s">"SERVER"</span><br>}}</div>
   </div><p class="hint" style="padding:0 1.5rem 1.25rem">Bản ghi chỉ đọc. Dữ liệu cá nhân được che theo chính sách audit.</p></section>
  <p class="proto-note">Các dòng audit trong trang này là mẫu minh họa bố cục (không lấy từ API vì cần quyền quản trị); tên cột và trạng thái theo tài liệu thiết kế Phase 03.</p>
 </main></div></div>'''
    page("audit.html", "Nhật ký audit", body, CSS)
