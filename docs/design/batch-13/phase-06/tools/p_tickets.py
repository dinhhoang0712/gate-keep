from lib import *

CSS = '''
.big{--sw:15rem;--r:1rem}
.big .stub-main{padding:1.75rem 2rem;gap:.9rem}
.big h2{font-size:1.75rem;line-height:2.2rem}
.big .stub-side{padding:1.5rem;background:#fff;gap:.75rem}
.big .stub-side .qr{width:11rem;height:11rem;padding:.25rem;border:1px solid var(--color-ink-200);border-radius:var(--radius-md)}
.kv{display:grid;grid-template-columns:repeat(auto-fit,minmax(9rem,1fr));gap:1rem;padding-top:1rem;border-top:1px dashed var(--color-ink-300)}
.kv dt{font-size:.6875rem;letter-spacing:.08em;text-transform:uppercase;font-weight:700;color:var(--color-ink-500)}
.kv dd{margin:.15rem 0 0;font-weight:600}
.list{display:grid;gap:1.25rem}
.banner.sm-card{border-radius:var(--radius-md);width:5.5rem;aspect-ratio:1;flex:none}
.void{filter:grayscale(1);opacity:.75}
.ticket-actions{display:flex;gap:.5rem;flex-wrap:wrap;margin-top:.25rem}
@media (max-width:48rem){.big .stub-side{order:-1;border-top:0!important;border-bottom:2px dashed var(--color-brand-300)}.big{--sw:100%}.big .stub-inner{grid-template-columns:1fr;-webkit-mask:none;mask:none}.big .stub-side{border-left:0;border-top:2px dashed var(--color-brand-300);flex-direction:column}.big .stub-main{padding:1.25rem}
 .stub:not(.big) .stub-inner{grid-template-columns:1fr;-webkit-mask:none;mask:none}.stub:not(.big) .stub-side{border-left:0;border-top:2px dashed var(--color-brand-300);padding:.75rem}.stub:not(.big){--sw:0px}}
'''


def stub_small(e, label, badge, voided=False):
    side = (f'<div class="stub-side">{ic("x","lg")}<span style="font-size:var(--text-xs);color:var(--color-ink-700)">Vé không còn hiệu lực</span></div>' if voided else '<div class="stub-side"><img class="qr" src="assets/qr.svg" alt="Mã QR của vé"><span class="serial">Mở mã</span></div>')
    d, m = tab(e["startsAt"])
    return f'''<article class="stub {'void' if voided else ''}"><div class="stub-inner">
  <div class="stub-main"><div class="row" style="gap:.6rem;flex-wrap:nowrap"><div class="banner sm-card"><img src="{e['img']}" alt="" width="200" height="200"></div>
   <div style="min-width:0"><span class="kicker">{label}</span><h3 style="font-size:1.05rem;line-height:1.5rem">{h(e['name'])}</h3>
   <p class="meta">{ic('calendar','sm')}<span>{d_time(e['startsAt'])} · {d_long(e['startsAt'])}</span></p></div></div>
   <div class="row" style="justify-content:space-between"><span class="badge {badge[0]}">{ic(badge[1])}{badge[2]}</span><span class="serial">EH-{e['eventId'][:6].upper()}-0{len(e['name'])%7+1}</span></div></div>
  {side}</div></article>'''


def build():
    e = BY["c543a2f4"]; t = e["types"][0]
    other = [BY["46d897b4"], BY["f635da9e"]]
    body = f'''{header('tickets', user=True)}
<main id="main" class="wrap">
 <div class="page-head"><h1>Vé của tôi</h1><p class="muted">Mở mã QR và đưa cho nhân viên soát vé ở cổng.</p></div>
 <div class="tabs" role="tablist"><a class="tab" role="tab" aria-selected="true" href="#">Sắp tới <span class="badge b-brand">3</span></a><a class="tab" role="tab" aria-selected="false" href="#">Đã sử dụng</a><a class="tab" role="tab" aria-selected="false" href="#">Đã hủy</a></div>
 <div class="list" style="margin-top:1.5rem">
  <article class="stub big"><div class="stub-inner">
   <div class="stub-main"><div class="row between"><span class="kicker">Vé điện tử · {CAT[e['category']]}</span><span class="badge b-success">{ic('check')}Hợp lệ</span></div>
    <h2>{h(e['name'])}</h2>
    <p class="meta">{ic('calendar','sm')}<span>{d_long(e['startsAt'])} · {d_time(e['startsAt'])}</span></p>
    <p class="meta">{ic('pin','sm')}<span>{h(e['venue'])}</span></p>
    <dl class="kv"><div><dt>Loại vé</dt><dd>{h(t['name'])}</dd></div><div><dt>Người giữ vé</dt><dd>Nguyễn Minh Anh</dd></div><div><dt>Số lượt vào</dt><dd>{t['maxEntries']} lượt</dd></div><div><dt>Mã vé</dt><dd class="mono">EH-C543A2-0001</dd></div></dl>
    <div class="ticket-actions"><a class="btn btn-secondary" href="#">{ic('send','sm')}Chuyển nhượng</a><a class="btn btn-ghost" href="#">{ic('download','sm')}Lưu ảnh QR</a></div></div>
   <div class="stub-side"><img class="qr" src="assets/qr.svg" alt="Mã QR của vé EH-C543A2-0001"><p style="font-size:var(--text-xs);color:var(--color-ink-600)">Tăng độ sáng màn hình khi quét</p></div>
  </div></article>
  <h2 style="font-size:var(--text-xl);margin-top:.75rem">Các vé khác</h2>
  <div style="display:grid;grid-template-columns:repeat(auto-fit,minmax(min(100%,26rem),1fr));gap:1.25rem">
   {stub_small(other[0],'Vé Sinh viên',('b-success','check','Hợp lệ'))}
   {stub_small(other[1],'Vé VIP',('b-danger','x','Đã hủy'),True)}
  </div>
  <p class="proto-note">Dữ liệu vé, tên người dùng và mã QR trong trang này là minh họa; sự kiện và ảnh là dữ liệu thật từ môi trường Dev. Mã QR thật được sinh từ chữ ký của máy chủ.</p>
 </div></main>{footer()}'''
    page("tickets.html", "Vé của tôi", body, CSS)
