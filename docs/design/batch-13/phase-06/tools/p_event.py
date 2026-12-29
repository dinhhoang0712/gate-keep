from lib import *

CSS = '''
.hero-img{border-radius:var(--radius-2xl);box-shadow:var(--shadow-raised)}
.hero-img.banner::after{background:linear-gradient(180deg,transparent 70%,rgb(4 30 37/.35))}
.layout{display:grid;grid-template-columns:minmax(0,1fr) 24rem;gap:2.5rem;align-items:start;margin-top:1rem}
.title-row{display:flex;gap:1.25rem;align-items:flex-start;margin-top:1.75rem}
.title-row .date-tab{flex:none;min-width:4.25rem;box-shadow:var(--shadow-card);border:1px solid var(--color-ink-200);border-top:5px solid var(--color-accent-400);padding:.55rem .7rem}
.title-row .date-tab b{font-size:2rem}
.title-row h1{font-size:2.5rem;line-height:3rem}
.facts{display:grid;grid-template-columns:repeat(auto-fit,minmax(15rem,1fr));gap:1rem;margin-top:1.5rem}
.fact{display:flex;gap:.9rem;padding:1rem 1.1rem;align-items:flex-start}
.fact .ico-wrap{flex:none;display:grid;place-items:center;width:2.5rem;height:2.5rem;border-radius:var(--radius-md);background:var(--color-brand-50);color:var(--color-brand-700)}
.fact b{display:block;font-size:var(--text-sm)}
.fact span{font-size:var(--text-sm);color:var(--color-ink-600)}
.prose{max-width:42rem;display:grid;gap:1rem;color:var(--color-ink-800)}
.prose ul{margin:0;padding-left:1.2rem;display:grid;gap:.35rem}
.panel{position:sticky;top:5.5rem;overflow:hidden}
.panel-head{padding:1.15rem 1.35rem;background:var(--color-brand-900);color:#fff;display:flex;justify-content:space-between;align-items:center}
.panel-head h2{font:650 1.125rem var(--font-display);color:#fff}
.tt{display:grid;grid-template-columns:1fr auto;gap:.35rem 1rem;padding:1.05rem 1.35rem;border-bottom:1px dashed var(--color-ink-300);align-items:center}
.tt:last-of-type{border-bottom:0}
.tt .name{font-weight:600}
.tt .price{font:650 1.05rem var(--font-display);font-variant-numeric:lining-nums}
.tt .sub{grid-column:1/2;font-size:var(--text-xs);color:var(--color-ink-500);display:flex;gap:.4rem;align-items:center;flex-wrap:wrap}
.tt[data-soldout] .name,.tt[data-soldout] .price{color:var(--color-ink-500)}
.stepper{display:inline-flex;align-items:center;border:1.5px solid var(--color-ink-300);border-radius:var(--radius-md);background:#fff}
.stepper button{width:2.5rem;height:2.5rem;border:0;background:transparent;color:var(--color-ink-800);cursor:pointer;display:grid;place-items:center;border-radius:var(--radius-md)}
.stepper button:hover{background:var(--color-ink-100)}
.stepper output{min-width:2rem;text-align:center;font-weight:700;font-variant-numeric:tabular-nums}
.stepper button[disabled]{color:var(--color-ink-400);cursor:not-allowed}
.tt.sel{background:var(--color-brand-50)}
.sum{padding:1.15rem 1.35rem;border-top:1px solid var(--color-ink-200);background:var(--color-ink-50);display:grid;gap:.8rem}
.sum .total{display:flex;justify-content:space-between;align-items:baseline}
.sum .total b{font:650 1.6rem var(--font-display)}
.mbar{display:none}
@media (max-width:64rem){.layout{grid-template-columns:1fr}.panel{position:static}.mbar{display:flex;position:fixed;left:0;right:0;bottom:0;z-index:30;gap:1rem;align-items:center;justify-content:space-between;padding:.75rem 1rem;background:#fff;border-top:1px solid var(--color-ink-200);box-shadow:0 -8px 24px -12px rgb(27 24 20/.25)}.mbar b{font:650 1.25rem var(--font-display)}.mbar small{display:block;font-size:.75rem;color:var(--color-ink-600)}body{padding-bottom:5rem}.facts{grid-template-columns:1fr}}
@media (max-width:48rem){.title-row h1{font-size:1.75rem;line-height:2.2rem}.title-row{gap:.8rem}.hero-img{border-radius:var(--radius-lg);aspect-ratio:16/9}}
'''


def paras(desc):
    out, ul = [], []
    for line in desc.split("\n"):
        line = line.strip()
        if line.startswith("- "):
            ul.append(f"<li>{h(line[2:])}</li>")
        else:
            if ul: out.append("<ul>" + "".join(ul) + "</ul>"); ul = []
            if line: out.append(f"<p>{h(line)}</p>")
    if ul: out.append("<ul>" + "".join(ul) + "</ul>")
    return "".join(out)


def build():
    e = BY["c543a2f4"]
    d, m = tab(e["startsAt"])
    types = [t for t in e["types"]][:5]
    rows = ""
    for i, t in enumerate(types):
        rem = t["remaining"]
        sold = rem == 0
        low = 0 < rem <= 5
        sel = i == 0
        qty = 2 if sel else 0
        hint = (f'<span class="badge b-neutral">{ic("lock")}Hết vé</span>' if sold else
                f'<span class="badge b-warning">{ic("alert")}Chỉ còn {rem} vé</span>' if low else f'Còn {rem} vé')
        ctl = '<span class="hint">Không thể chọn</span>' if sold else f'''<div class="stepper" role="group" aria-label="Số lượng {h(t['name'])}"><button aria-label="Giảm" {'disabled' if qty==0 else ''}>{ic('minus','sm')}</button><output>{qty}</output><button aria-label="Tăng">{ic('plus','sm')}</button></div>'''
        rows += f'''<div class="tt{' sel' if sel else ''}" {'data-soldout' if sold else ''}><div class="name">{h(t['name'])}</div><div class="price">{money(t['priceCents'])}</div>
        <div class="sub">{hint}<span>· {t['maxEntries']} lượt vào / vé</span></div>{ctl}</div>'''
    price = types[0]["priceCents"] * 2
    body = f'''{header('home')}
<main id="main" class="wrap">
 <nav class="crumbs" aria-label="Breadcrumb" style="margin-top:1.5rem"><a href="index.html">Khám phá</a>{ic('chev','sm')}<a href="#">{CAT[e['category']]}</a>{ic('chev','sm')}<span aria-current="page">{h(e['name'])}</span></nav>
 <div class="layout">
  <div>
   <div class="banner hero-img r-16x9"><img src="{e['img']}" alt="Sân khấu {h(e['name'])}" width="1600" height="900"></div>
   <div class="title-row"><div class="date-tab"><span>{m}</span><b>{d}</b></div>
    <div><span class="badge b-brand" style="margin-bottom:.6rem">{ic('music','sm')}{CAT[e['category']]}</span><h1>{h(e['name'])}</h1></div></div>
   <div class="facts">
    <div class="card fact"><span class="ico-wrap">{ic('calendar')}</span><div><b>{d_long(e['startsAt'])}</b><span>{d_time(e['startsAt'])} – {d_time(e['endsAt'])} ({d_long(e['endsAt'])[:-5].split(', ')[1]})</span></div></div>
    <div class="card fact"><span class="ico-wrap">{ic('pin')}</span><div><b>{h(e['venue'])}</b><span>Địa điểm tổ chức</span></div></div>
    <div class="card fact"><span class="ico-wrap">{ic('ticket')}</span><div><b>Mở bán đến {d_short(e['salesEndAt'])}</b><span>Từ {d_short(e['salesStartAt'])}</span></div></div>
    <div class="card fact"><span class="ico-wrap">{ic('shield')}</span><div><b>Vé có mã QR riêng</b><span>Mỗi lượt vào được ghi nhận một lần</span></div></div>
   </div>
   <h2 style="margin:2.25rem 0 1rem;font-size:var(--text-xl)">Giới thiệu sự kiện</h2>
   <div class="prose">{paras(e['description'])}</div>
  </div>
  <aside class="card panel" aria-labelledby="pt">
   <div class="panel-head"><h2 id="pt">Chọn vé</h2><span class="badge b-success" style="background:rgb(255 255 255/.12);border-color:rgb(255 255 255/.35);color:#fff">{ic('check')}Đang mở bán</span></div>
   {rows}
   <div class="sum"><div class="total"><span class="muted">Tạm tính · 2 vé</span><b>{money(price)}</b></div>
    <a class="btn btn-primary btn-lg btn-block" href="checkout.html">Giữ vé {ic('arrow','sm')}</a>
    <p class="hint" style="display:flex;gap:.4rem">{ic('info','sm')}<span>Thanh toán thử nghiệm: chưa phát sinh giao dịch thật. Vé được giữ trong thời gian có hạn sau khi bạn bấm Giữ vé.</span></p></div>
  </aside>
 </div>
</main>{footer()}
<div class="mbar"><div><small>Tạm tính · 2 vé</small><b>{money(price)}</b></div><a class="btn btn-primary btn-lg" href="checkout.html">Giữ vé</a></div>'''
    page("event.html", e["name"], body, CSS)
