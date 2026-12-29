from lib import *

CSS = '''
.progress{display:flex;gap:.5rem;align-items:center;margin:1.5rem 0 .5rem;font-size:var(--text-sm);flex-wrap:wrap}
.progress li{display:flex;align-items:center;gap:.5rem;color:var(--color-ink-600);font-weight:500;list-style:none}
.progress .n{display:grid;place-items:center;width:1.75rem;height:1.75rem;border-radius:50%;border:1.5px solid var(--color-ink-300);font-weight:700;font-size:.8rem;background:#fff}
.progress .done .n{background:var(--color-brand-600);border-color:var(--color-brand-600);color:#fff}
.progress .cur{color:var(--color-ink-950);font-weight:700}.progress .cur .n{background:var(--color-accent-400);border-color:var(--color-accent-500);color:var(--color-ink-950)}
.progress .bar{width:2.5rem;height:2px;background:var(--color-ink-300);border-radius:2px}
.co{display:grid;grid-template-columns:minmax(0,1fr) 25rem;gap:2rem;align-items:start;margin-top:1rem}
.hold{display:flex;gap:1rem;align-items:center;padding:1rem 1.25rem;background:var(--color-accent-50);border:1px solid var(--color-accent-200);border-radius:var(--radius-xl)}
.ring{position:relative;flex:none;width:4.25rem;height:4.25rem}
.ring svg{width:100%;height:100%;transform:rotate(-90deg)}
.ring circle{fill:none;stroke-width:6}
.ring .tr{stroke:var(--color-accent-200)}.ring .pg{stroke:var(--color-accent-700);stroke-linecap:round}
.ring b{position:absolute;inset:0;display:grid;place-items:center;font:700 .95rem var(--font-mono);color:var(--color-accent-700);font-variant-numeric:tabular-nums}
.sec{padding:1.5rem;display:grid;gap:1.1rem}
.sec h2{font:650 1.15rem var(--font-sans);letter-spacing:0;display:flex;gap:.6rem;align-items:center}
.sec h2 .num{display:grid;place-items:center;width:1.7rem;height:1.7rem;border-radius:50%;background:var(--color-brand-50);color:var(--color-brand-700);font-size:.85rem}
.two{display:grid;grid-template-columns:1fr 1fr;gap:1rem;align-items:start}
.pay{display:flex;gap:1rem;align-items:flex-start;padding:1rem 1.1rem;border:2px solid var(--color-brand-500);background:var(--color-brand-50);border-radius:var(--radius-lg)}
.pay .radio{flex:none;width:1.3rem;height:1.3rem;border-radius:50%;border:2px solid var(--color-brand-600);display:grid;place-items:center;margin-top:.15rem}
.pay .radio::after{content:"";width:.65rem;height:.65rem;border-radius:50%;background:var(--color-brand-600)}
.pay>div{flex:1 1 11rem;min-width:0}.pay .badge{order:3}
.pay.off{border:1.5px dashed var(--color-ink-300);background:var(--color-ink-50);color:var(--color-ink-600)}
.pay.off .radio{border-color:var(--color-ink-400)}.pay.off .radio::after{display:none}
.summary{position:sticky;top:5.5rem;overflow:hidden}
.mini{display:grid;grid-template-columns:5.5rem 1fr;gap:.9rem;padding:1.1rem 1.35rem;align-items:center}
.mini .banner{border-radius:var(--radius-md);aspect-ratio:1}
.lines{padding:0 1.35rem;display:grid;gap:.7rem;font-size:var(--text-sm)}
.lines div{display:flex;justify-content:space-between;gap:1rem}
.lines .tot{border-top:1px dashed var(--color-ink-300);padding-top:.9rem;margin-top:.2rem;font-size:var(--text-base);font-weight:700;align-items:baseline}
.lines .tot b{font:650 1.6rem var(--font-display)}
.summary .cta{padding:1.25rem 1.35rem;display:grid;gap:.75rem}
@media (max-width:64rem){.co{grid-template-columns:1fr}.summary{position:static}}
@media (max-width:40rem){.two{grid-template-columns:1fr}.progress .bar{width:1rem}.progress .lbl{display:none}.progress .cur .lbl{display:inline}}
'''


def build():
    e = BY["c543a2f4"]; t = e["types"][0]
    sub = t["priceCents"] * 2
    body = f'''{header('', user=True, search=False)}
<main id="main" class="wrap">
 <ol class="progress" aria-label="Các bước" style="padding:0">
  <li class="done"><span class="n">{ic('check','sm')}</span><span class="lbl">Chọn vé</span></li><span class="bar"></span>
  <li class="cur" aria-current="step"><span class="n">2</span><span class="lbl">Thanh toán</span></li><span class="bar"></span>
  <li><span class="n">3</span><span class="lbl">Nhận vé</span></li></ol>
 <h1 style="margin-top:1rem">Hoàn tất đơn hàng</h1>
 <div class="co">
  <div class="stack" style="gap:1.25rem">
   <div class="hold" role="status"><div class="ring" aria-hidden="true"><svg viewBox="0 0 64 64"><circle class="tr" cx="32" cy="32" r="27"/><circle class="pg" cx="32" cy="32" r="27" stroke-dasharray="169.6" stroke-dashoffset="30"/></svg><b>09:42</b></div>
    <div><b>Vé đang được giữ cho bạn</b><p style="font-size:var(--text-sm);color:var(--color-ink-700)">Còn <b>9 phút 42 giây</b> để thanh toán. Hết giờ, vé tự động được trả lại.</p></div></div>
   <section class="card sec" aria-labelledby="s1"><h2 id="s1"><span class="num">1</span>Thông tin người nhận vé</h2>
    <div class="two"><div class="field"><label for="n">Họ và tên</label><input id="n" class="input" value="Nguyễn Minh Anh" autocomplete="name"></div>
    <div class="field"><label for="m">Email nhận vé</label><input id="m" class="input" type="email" value="minh.anh@example.com" autocomplete="email"><span class="hint">Vé và mã QR cũng nằm trong mục “Vé của tôi”.</span></div></div></section>
   <section class="card sec" aria-labelledby="s2"><h2 id="s2"><span class="num">2</span>Mã giảm giá</h2>
    <div class="row" style="flex-wrap:nowrap"><div class="field" style="flex:1"><label class="sr-only" for="c">Mã giảm giá</label><input id="c" class="input" placeholder="Nhập mã giảm giá"></div><button class="btn btn-secondary">Áp dụng</button></div></section>
   <section class="card sec" aria-labelledby="s3"><h2 id="s3"><span class="num">3</span>Phương thức thanh toán</h2>
    <div class="pay" role="radio" aria-checked="true"><span class="radio"></span><div><b>Thanh toán thử nghiệm</b><p style="font-size:var(--text-sm);color:var(--color-ink-700)">Mô phỏng thanh toán thành công. Chưa phát sinh giao dịch thật, không trừ tiền.</p></div><span class="badge b-info" style="margin-left:auto;white-space:nowrap">{ic('info')}Thử nghiệm</span></div>
    <div class="pay off" role="radio" aria-checked="false" aria-disabled="true"><span class="radio"></span><div><b>Cổng thanh toán trực tuyến</b><p style="font-size:var(--text-sm)">Chưa mở ở phiên bản thử nghiệm.</p></div><span class="badge b-neutral" style="margin-left:auto">{ic('lock')}Chưa mở</span></div></section>
  </div>
  <aside class="card summary" aria-labelledby="os"><div class="mini"><div class="banner"><img src="{e['img']}" alt="" width="400" height="400"></div><div><h2 id="os" style="font:650 1rem/1.4rem var(--font-display)">{h(e['name'])}</h2><p class="meta" style="margin-top:.3rem">{ic('calendar','sm')}<span>{d_time(e['startsAt'])} · {d_long(e['startsAt'])}</span></p></div></div>
   <div class="lines"><div><span>{h(t['name'])} × 2</span><span>{money(sub)}</span></div><div><span>Giảm giá</span><span>0 ₫</span></div><div class="tot"><span>Tổng cộng</span><b>{money(sub)}</b></div></div>
   <div class="cta"><button class="btn btn-primary btn-lg btn-block">{ic('lock','sm')}Thanh toán thử nghiệm</button><a class="btn btn-ghost btn-block" href="event.html">Quay lại chọn vé</a>
   <p class="hint">Bằng việc tiếp tục, bạn đồng ý với chính sách vé và hoàn tiền.</p></div></aside>
 </div></main>{footer()}'''
    page("checkout.html", "Thanh toán", body, CSS)
