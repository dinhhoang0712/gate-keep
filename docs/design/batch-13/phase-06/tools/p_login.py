from lib import *

CSS = '''
.auth{min-height:100vh;display:grid;grid-template-columns:minmax(0,1fr) minmax(0,1.1fr)}
.auth-form{display:grid;align-content:center;justify-items:center;padding:2rem}
.auth-card{width:min(100%,26rem);display:grid;gap:1.4rem}
.auth-side{position:relative;color:#fff;display:grid;align-content:end;padding:3rem;isolation:isolate;overflow:hidden;background:var(--color-brand-950)}
.auth-side img.bg{position:absolute;inset:0;width:100%;height:100%;object-fit:cover;z-index:-2}
.auth-side::before{content:"";position:absolute;inset:0;z-index:-1;background:linear-gradient(180deg,rgb(4 30 37/.25) 0,rgb(4 30 37/.92) 78%)}
.auth-side h2{color:#fff;font-size:2.1rem;line-height:2.6rem;max-width:18ch;font-weight:600}
.auth-side p{color:var(--color-brand-100);margin-top:.75rem;max-width:30rem}
.pw{position:relative}.pw .toggle{position:absolute;right:.35rem;top:50%;translate:0 -50%}
@media (max-width:60rem){.auth{grid-template-columns:1fr}.auth-side{display:none}}
'''


def build():
    e = BY["f635da9e"]
    body = f'''<main id="main" class="auth">
 <section class="auth-form"><div class="auth-card">
  <a class="brand" href="home.html"><img src="assets/logo-mark.svg" alt=""><b>Event<i>Hub</i></b></a>
  <div><h1>Chào mừng trở lại</h1><p class="muted" style="margin-top:.4rem">Đăng nhập để xem vé và theo dõi đơn hàng của bạn.</p></div>
  <form class="stack" style="gap:1.1rem">
   <div class="field"><label for="e">Email</label><input id="e" class="input" type="email" autocomplete="email" placeholder="ten@example.com"></div>
   <div class="field"><div class="row between"><label for="p">Mật khẩu</label><a href="#" style="font-size:var(--text-sm)">Quên mật khẩu?</a></div>
    <div class="pw"><input id="p" class="input" type="password" autocomplete="current-password" value="matkhau123"><button type="button" class="icon-btn toggle" aria-label="Hiện mật khẩu">{ic('eye')}</button></div></div>
   <button class="btn btn-primary btn-lg btn-block" type="submit">Đăng nhập</button>
  </form>
  <p style="text-align:center;font-size:var(--text-sm)" class="muted">Chưa có tài khoản? <a href="#">Đăng ký</a></p>
  <p class="alert alert-info">{ic('info')}<span>Hệ thống đang chạy thử nghiệm: thanh toán chưa phát sinh giao dịch thật.</span></p>
 </div></section>
 <aside class="auth-side"><img class="bg" src="{e['img']}" alt=""><div><span class="badge" style="background:rgb(255 255 255/.14);border-color:rgb(255 255 255/.4);color:#fff;margin-bottom:1rem">{ic('ticket')}Vé điện tử có mã QR</span><h2>Mọi tấm vé của bạn, một nơi duy nhất.</h2><p>{h(e['name'])} · {h(e['venue'])}</p></div></aside>
</main>'''
    page("login.html", "Đăng nhập", body, CSS)
