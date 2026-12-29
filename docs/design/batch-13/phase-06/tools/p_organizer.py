from lib import *

CSS = '''
.shell>div{min-width:0}.card-pad svg{overflow:visible}.shell{display:grid;grid-template-columns:15.5rem minmax(0,1fr);min-height:100vh}
.side{background:var(--color-brand-950);color:var(--color-brand-100);padding:1.25rem 1rem;display:flex;flex-direction:column;gap:1.5rem;position:sticky;top:0;height:100vh}
.side .brand{color:#fff;padding:.25rem .5rem}.side .brand b i{color:var(--color-accent-400)}
.side nav{display:grid;gap:.2rem}
.side nav a{display:flex;gap:.7rem;align-items:center;padding:.65rem .75rem;border-radius:var(--radius-md);color:var(--color-brand-100);text-decoration:none;font-size:var(--text-sm);font-weight:500}
.side nav a:hover{background:rgb(255 255 255/.08);color:#fff}
.side nav a[aria-current=page]{background:var(--color-accent-400);color:var(--color-ink-950);font-weight:700}
.side .grp{font-size:.6875rem;letter-spacing:.1em;text-transform:uppercase;color:var(--color-brand-300);padding:.4rem .75rem 0;font-weight:700}
.side .who{margin-top:auto;display:flex;gap:.7rem;align-items:center;padding:.75rem;border-top:1px solid rgb(255 255 255/.12);font-size:var(--text-sm)}
.top{display:flex;align-items:center;justify-content:space-between;gap:1rem;padding:1rem 2rem;background:#fff;border-bottom:1px solid var(--color-ink-200);flex-wrap:wrap}
.content{padding:1.75rem 2rem 3rem;display:grid;gap:1.5rem;grid-template-columns:minmax(0,1fr)}
.evt{display:flex;gap:1rem;align-items:center}
.evt .banner{width:5.5rem;aspect-ratio:16/10;border-radius:var(--radius-md);flex:none}
.grid2{display:grid;grid-template-columns:minmax(0,1.3fr) minmax(0,1fr);gap:1.5rem}
.legend{display:flex;gap:1.25rem;font-size:var(--text-xs);color:var(--color-ink-600)}
.legend i{display:inline-block;width:.75rem;height:.75rem;border-radius:3px;margin-right:.4rem;vertical-align:-1px}
.chart text{font-family:var(--font-sans)}
.prog{height:.5rem;border-radius:99px;background:var(--color-ink-100);min-width:5rem;overflow:hidden}.prog i{display:block;height:100%;background:var(--color-brand-500)}
.mnav{display:none}.card-head{flex-wrap:wrap}.chart-scroll{overflow-x:auto}
@media (max-width:64rem){.grid2{grid-template-columns:minmax(0,1fr)}}
@media (max-width:48rem){.shell{grid-template-columns:minmax(0,1fr)}.side{display:none}.mnav{display:flex;gap:.25rem;overflow-x:auto;background:var(--color-brand-950);padding:.6rem .75rem}.mnav a{flex:none;color:var(--color-brand-100);text-decoration:none;font-size:var(--text-sm);padding:.55rem .85rem;border-radius:99px;font-weight:600}.mnav a[aria-current=page]{background:var(--color-accent-400);color:var(--color-ink-950)}.content{padding:1.25rem 1rem 2.5rem}.stats{grid-template-columns:1fr 1fr}.stat{padding:.9rem 1rem}.stat .val{font-size:1.5rem;line-height:2rem}.stat .lbl{font-size:var(--text-xs)}.top{padding:1rem}
 table.cards thead{display:none}table.cards,table.cards tbody,table.cards tr,table.cards td{display:block}table.cards tr{padding:.9rem 1rem;border-bottom:1px solid var(--color-ink-100)}table.cards td{border:0;padding:.2rem 0;display:flex;justify-content:space-between;gap:1rem;text-align:right}table.cards td::before{content:attr(data-l);color:var(--color-ink-500);font-size:var(--text-xs);text-align:left;font-weight:600}table.cards td:first-child{font-weight:700;text-align:left;display:block}table.cards td:first-child::before{display:none}}
'''


def chart(types):
    W, rowh, left, right = 520, 52, 150, 58
    H = 28 + rowh * len(types) + 30
    inner = W - left - right
    g = ""
    for p in (0, 25, 50, 75, 100):
        x = left + inner * p / 100
        g += f'<line x1="{x}" y1="14" x2="{x}" y2="{H-30}" stroke="#e3ddd0" stroke-dasharray="{"0" if p==0 else "3 4"}"/><text x="{x}" y="{H-10}" text-anchor="middle" font-size="11" fill="#6a6253">{p}%</text>'
    for i, t in enumerate(types):
        y = 22 + i * rowh
        pct = t["issuedCount"] / t["quota"]
        w = max(inner * pct, 3)
        name = t["name"] if len(t["name"]) < 24 else t["name"][:22] + "…"
        g += f'<text x="{left-14}" y="{y+17}" text-anchor="end" font-size="12.5" font-weight="600" fill="#2a2620">{h(name)}</text>'
        g += f'<rect x="{left}" y="{y}" width="{inner}" height="24" rx="6" fill="#f0ece3"/><rect x="{left}" y="{y}" width="{w:.1f}" height="24" rx="6" fill="#12788e"/>'
        g += f'<text x="{left+inner+10}" y="{y+17}" font-size="13" font-weight="700" fill="#1b1814">{t["issuedCount"]}/{t["quota"]}</text>'
    return f'<svg class="chart" viewBox="0 0 {W} {H}" role="img" aria-labelledby="ct cd" width="100%"><title id="ct">Tỷ lệ vé đã phát hành theo loại vé</title><desc id="cd">' + "; ".join(f'{t["name"]}: {t["issuedCount"]} trên {t["quota"]} vé' for t in types) + f'</desc>{g}</svg>'


def build():
    e = BY["c543a2f4"]; ts = [t for t in e["types"] if "º" not in t["name"] and "Ã" not in t["name"]]
    quota = sum(t["quota"] for t in ts); issued = sum(t["issuedCount"] for t in ts); rem = sum(t["remaining"] for t in ts)
    rev = sum(t["issuedCount"] * t["priceCents"] for t in ts)
    nav = [("home", "Tổng quan", 1), ("calendar", "Sự kiện", 0), ("ticket", "Loại vé", 0), ("gift", "Coupon", 0), ("scan", "Check-in", 0), ("chart", "Báo cáo", 0)]
    sidenav = "".join(f'<a href="#" {"aria-current=\"page\"" if a else ""}>{ic(i)}{l}</a>' for i, l, a in nav)
    mnav = "".join(f'<a href="#" {"aria-current=\"page\"" if a else ""}>{l}</a>' for i, l, a in nav)
    rows = ""
    for t in ts:
        pct = round(100 * t["issuedCount"] / t["quota"])
        rows += f'''<tr><td data-l="Loại vé"><b>{h(t['name'])}</b></td><td class="num" data-l="Giá">{money(t['priceCents'])}</td><td class="num" data-l="Đã phát hành">{t['issuedCount']}/{t['quota']}</td><td data-l="Tỷ lệ" style="min-width:8rem"><div class="row" style="flex-wrap:nowrap;justify-content:flex-end"><div class="prog" aria-hidden="true"><i style="width:{max(pct,2)}%"></i></div><span class="mono">{pct}%</span></div></td><td class="num" data-l="Còn lại">{t['remaining']}</td><td data-l="Trạng thái">{'<span class="badge b-neutral">'+ic("lock")+'Hết vé</span>' if t['remaining']==0 else '<span class="badge b-success">'+ic("check")+'Đang bán</span>'}</td></tr>'''
    body = f'''<div class="shell">
 <aside class="side" aria-label="Điều hướng ban tổ chức"><a class="brand" href="home.html"><img src="assets/logo-mark-light.svg" alt=""><b>Event<i>Hub</i></b></a>
  <div><p class="grp">Ban tổ chức</p><nav>{sidenav}</nav></div>
  <div class="who"><span class="avatar">TC</span><div><b style="color:#fff;display:block">Ban tổ chức</b><span style="font-size:var(--text-xs)">Chế độ: Tổ chức</span></div></div></aside>
 <div><nav class="mnav" aria-label="Điều hướng">{mnav}</nav>
 <header class="top"><div class="evt"><div class="banner"><img src="{e['img']}" alt="" width="320" height="200"></div><div><p class="eyebrow">Sự kiện đang quản lý</p><h1 style="font:650 1.35rem/1.8rem var(--font-display)">{h(e['name'])}</h1></div></div>
  <div class="row"><span class="badge b-success">{ic('check')}Đang mở bán</span><a class="btn btn-secondary" href="#">{ic('download','sm')}Xuất báo cáo</a><a class="btn btn-primary" href="#">{ic('plus','sm')}Thêm loại vé</a></div></header>
 <main id="main" class="content">
  <section class="stats" aria-label="Số liệu chính">
   <div class="card stat"><span class="lbl">{ic('ticket')}Tổng số vé mở bán</span><b class="val">{quota:,}</b><span class="sub">{len(ts)} loại vé</span></div>
   <div class="card stat"><span class="lbl">{ic('check')}Đã phát hành</span><b class="val">{issued:,}</b><span class="sub">{round(100*issued/quota,1)}% tổng số vé</span></div>
   <div class="card stat"><span class="lbl">{ic('list')}Còn lại</span><b class="val">{rem:,}</b><span class="sub">Có thể bán</span></div>
   <div class="card stat"><span class="lbl">{ic('money')}Doanh thu tạm tính</span><b class="val">{money(rev)}</b><span class="sub">Thanh toán thử nghiệm</span></div>
  </section>
  <div class="grid2">
   <section class="card" aria-labelledby="c1"><div class="card-head"><h3 id="c1">Tỷ lệ phát hành theo loại vé</h3><div class="legend"><span><i style="background:var(--color-brand-500)"></i>Đã phát hành</span><span><i style="background:var(--color-ink-100);border:1px solid var(--color-ink-300)"></i>Còn lại</span></div></div><div class="card-pad chart-scroll"><div style="min-width:30rem">{chart(ts[:5])}</div></div></section>
   <section class="card" aria-labelledby="c2"><div class="card-head"><h3 id="c2">Cần chú ý</h3></div><div class="card-pad stack">
    <div class="alert alert-warning">{ic('alert')}<div><b>Suất giới hạn SD4-191 sắp hết</b>Còn 1 trên 4 vé. Cân nhắc mở thêm hoặc đóng bán.</div></div>
    <div class="alert alert-info">{ic('info')}<div><b>Mở bán đến {d_short(e['salesEndAt'])}</b>Bán vé sẽ tự động đóng sau thời điểm này.</div></div>
    <div class="alert alert-success">{ic('shield')}<div><b>Check-in sẵn sàng</b>Thiết bị cổng dùng khóa riêng; chạy được cả khi mất mạng.</div></div></div></section>
  </div>
  <section class="card" aria-labelledby="c3"><div class="card-head"><h3 id="c3">Loại vé</h3><span class="muted" style="font-size:var(--text-sm)">{len(ts)} loại</span></div>
   <div class="table-wrap"><table class="t cards"><thead><tr><th>Loại vé</th><th class="num">Giá</th><th class="num">Đã phát hành</th><th>Tỷ lệ</th><th class="num">Còn lại</th><th>Trạng thái</th></tr></thead><tbody>{rows}</tbody></table></div></section>
  <p class="proto-note">Số liệu tính từ loại vé thật của sự kiện trên môi trường Dev (quota, đã phát hành, còn lại, giá). Doanh thu = đã phát hành × giá, chỉ để minh họa; báo cáo thật lấy từ API báo cáo.</p>
 </main></div></div>'''
    page("organizer.html", "Tổng quan sự kiện", body, CSS)
