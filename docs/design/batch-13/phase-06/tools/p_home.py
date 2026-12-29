from lib import *

CSS = '''
.hero{position:relative;background:var(--color-brand-950);color:#fff;overflow:hidden;isolation:isolate}
.hero::before{content:"";position:absolute;inset:0;z-index:-1;background:
  radial-gradient(60rem 30rem at 85% -10%,rgb(46 150 171/.38),transparent 60%),
  radial-gradient(circle,rgb(255 255 255/.07) 0 1.6px,transparent 2.4px) 0 0/26px 26px}
.hero .wrap{display:grid;grid-template-columns:1.08fr .92fr;gap:3rem;align-items:center;padding-block:4rem 4.5rem}
.hero .wrap>*{min-width:0}
.hero h1{color:#fff;font-size:3.25rem;line-height:3.7rem;font-weight:600;max-width:15ch}
.hero h1 em{font-style:italic;color:var(--color-accent-400);font-weight:500}
.hero .lead{color:var(--color-brand-100);font-size:var(--text-lg);line-height:1.75rem;max-width:34rem;margin-top:1rem}
.hero-search{margin-top:1.75rem;display:flex;gap:.5rem;background:#fff;padding:.4rem;border-radius:var(--radius-xl);box-shadow:var(--shadow-overlay);max-width:36rem}
.hero-search .input-icon{flex:1}.hero-search .input{border:0;min-height:3rem;background:transparent}.hero-search .input:focus{box-shadow:none}
.hero .chips{margin-top:1.25rem;gap:.4rem}.hero .chip{min-height:2.25rem;padding:.25rem .8rem}
.hero .chip{background:rgb(255 255 255/.08);border-color:rgb(255 255 255/.28);color:#fff}
.hero .chip:hover{background:rgb(255 255 255/.18);border-color:#fff;color:#fff}
.hero-ticket{color:var(--color-ink-900);position:relative;transform:rotate(1.8deg);transition:transform .4s var(--ease-standard)}
.hero-ticket:hover{transform:rotate(0)}
.hero-ticket .stub{--sw:7.5rem;filter:drop-shadow(0 30px 40px rgb(0 0 0/.35))}
.hero-ticket .banner{aspect-ratio:16/10;border-radius:var(--radius-xl) 0 0 0}
.hero-ticket .stub-inner{grid-template-columns:1fr var(--sw);grid-template-rows:auto auto}
.hero-ticket .full{grid-column:1/-1}
.hero-ticket .banner{border-radius:var(--radius-xl) var(--radius-xl) 0 0}
.hero-ticket .row-bottom{display:grid;grid-template-columns:1fr var(--sw)}
.hero-ticket .stub-inner{display:block}
.hero-tag{position:absolute;left:-.6rem;top:1.2rem;z-index:3;background:var(--color-accent-400);color:var(--color-ink-950);font-weight:700;font-size:.75rem;letter-spacing:.08em;text-transform:uppercase;padding:.4rem .9rem;border-radius:0 6px 6px 0;box-shadow:var(--shadow-raised)}
.steps{display:grid;grid-template-columns:repeat(3,1fr);gap:1rem;margin-top:-2.2rem;position:relative;z-index:2}
.step{display:flex;gap:1rem;align-items:flex-start;padding:1.1rem 1.25rem}
.step .n{flex:none;display:grid;place-items:center;width:2.5rem;height:2.5rem;border-radius:50%;background:var(--color-accent-100);color:var(--color-accent-700);font:700 1.05rem var(--font-display)}
.step p{font-size:var(--text-sm);color:var(--color-ink-600);margin-top:.15rem}
.section{padding-top:3.5rem}
.section-head{display:flex;align-items:end;justify-content:space-between;gap:1rem;margin-bottom:1.5rem;flex-wrap:wrap}
.pager{display:flex;justify-content:center;margin-top:2rem}
@media (max-width:60rem){.hero .wrap{grid-template-columns:1fr;gap:2rem;padding-block:2.5rem 3.5rem}.hero h1{font-size:2.5rem;line-height:2.9rem}.hero-ticket{display:none}.steps{grid-template-columns:1fr;margin-top:-1.8rem}}
@media (max-width:30rem){.hero h1{font-size:2.1rem;line-height:2.5rem}.hero-search{flex-direction:column;padding:.5rem}.hero-search .btn{width:100%}.hero .chips{flex-wrap:nowrap;overflow-x:auto;padding-bottom:.4rem;margin-inline:-1rem;padding-inline:1rem;scrollbar-width:none}.hero .chip{flex:none}}
'''


def build():
    feat = BY["c543a2f4"]
    d, m = tab(feat["startsAt"])
    chips = "".join(f'<a class="chip" href="#" >{ic(CAT_ICON[k],"sm")}{v}</a>' for k, v in CAT.items())
    # one card per category first for variety, then by time
    pick = ["c543a2f4", "46d897b4", "63633edd", "29332748", "f635da9e", "909c705e", "bacbcca2", "2b58ae1a"]
    cards = "".join(ev_card(BY[k]) for k in pick)
    body = f'''{header('home')}
<main id="main">
<section class="hero" aria-labelledby="h1">
 <div class="wrap">
  <div>
   <p class="eyebrow" style="color:var(--color-accent-400)">Vé sự kiện · QR vào cổng</p>
   <h1 id="h1" style="margin-top:.6rem">Giữ chỗ cho những <em>đêm đáng nhớ.</em></h1>
   <p class="lead">Tìm sự kiện, chọn vé, nhận mã QR. Vào cổng chỉ cần một lần quét, kể cả khi mạng chập chờn.</p>
   <form class="hero-search" role="search"><div class="input-icon">{ic('search')}<input class="input" type="search" aria-label="Tìm theo tên sự kiện hoặc địa điểm" placeholder="Tìm theo tên sự kiện hoặc địa điểm"></div><button class="btn btn-primary btn-lg" type="submit">Tìm kiếm</button></form>
   <div class="chips" role="list" aria-label="Danh mục">{chips}</div>
  </div>
  <a class="hero-ticket" href="event.html" aria-label="Sự kiện sắp diễn ra: {h(feat['name'])}" style="text-decoration:none;color:inherit">
   <span class="hero-tag">Sắp diễn ra</span>
   <div class="stub"><div class="stub-inner">
     <div class="banner"><img src="{feat['img']}" alt="" width="1600" height="900"></div>
     <div class="row-bottom">
      <div class="stub-main"><span class="kicker">{CAT[feat['category']]}</span><h3>{h(feat['name'])}</h3>
        <p class="meta">{ic('calendar','sm')}<span>{d_long(feat['startsAt'])} · {d_time(feat['startsAt'])}</span></p>
        <p class="meta">{ic('pin','sm')}<span>{h(feat['venue'])}</span></p></div>
      <div class="stub-side" style="border-left:2px dashed var(--color-brand-300);border-radius:0 0 var(--radius-xl) 0"><span class="kicker">Thg {parse(feat['startsAt']).month}</span><b style="font:700 2.6rem/1 var(--font-display)">{d}</b><span class="serial">{parse(feat['startsAt']).year}</span></div>
     </div></div></div>
  </a>
 </div>
</section>
<div class="wrap">
 <ol class="steps" style="list-style:none;padding:0;margin-bottom:0;margin-top:-2.2rem">
  <li class="card step"><span class="n">1</span><div><h4>Chọn vé</h4><p>Xem loại vé, số lượng còn lại và giữ chỗ trong thời gian có hạn.</p></div></li>
  <li class="card step"><span class="n">2</span><div><h4>Thanh toán thử nghiệm</h4><p>Hệ thống đang chạy thử: chưa phát sinh giao dịch thật.</p></div></li>
  <li class="card step"><span class="n">3</span><div><h4>Quét QR vào cổng</h4><p>Vé điện tử nằm trong “Vé của tôi”, sẵn sàng khi bạn tới cổng.</p></div></li>
 </ol>
 <section class="section" aria-labelledby="up">
  <div class="section-head"><div><p class="eyebrow">Theo thời gian diễn ra</p><h2 id="up">Sự kiện sắp diễn ra</h2></div><a class="btn btn-secondary" href="#">Xem tất cả {ic('arrow','sm')}</a></div>
  <div class="grid-events">{cards}</div>
 </section>
</div></main>
{footer()}'''
    page("home.html", "Khám phá sự kiện", body, CSS)
