from lib import *

CSS = '''
body{background:#05090b;color:var(--color-gate-text)}
.board{display:grid;grid-template-columns:repeat(auto-fit,minmax(22.5rem,22.5rem));gap:1.5rem;justify-content:center;padding:1.5rem}
.frame{display:none;width:22.5rem;max-width:100%;min-height:46rem;background:var(--color-gate-bg);border:1px solid var(--color-gate-line);border-radius:1.5rem;overflow:hidden;flex-direction:column;position:relative}
body[data-s=all] .frame{display:flex}
body[data-s=admit] .frame.admit,body[data-s=provisional] .frame.provisional,body[data-s=deny] .frame.deny,body[data-s=duplicate] .frame.duplicate,body[data-s=scan] .frame.scan{display:flex}
body:not([data-s=all]) .board{padding:0;display:block}
body:not([data-s=all]) .frame{width:100%;min-height:100vh;border:0;border-radius:0}
.g-top{display:flex;align-items:center;gap:.6rem;padding:.8rem 1rem;background:var(--color-gate-raised);border-bottom:1px solid var(--color-gate-line)}
.g-top img{width:1.9rem;height:1.9rem}
.g-top b{font:700 1.05rem var(--font-display);color:#fff}.g-top b i{font-style:normal;color:var(--color-accent-400)}
.g-top small{display:block;font-size:.75rem;color:var(--color-gate-muted);line-height:1.1rem}
.pills{display:flex;gap:.5rem;padding:.7rem 1rem;flex-wrap:wrap}
.pill{display:inline-flex;align-items:center;gap:.4rem;padding:.3rem .75rem;border-radius:99px;font-size:.8125rem;font-weight:700;border:1.5px solid}
.pill .ico{width:1rem;height:1rem}
.p-on{background:#0f3b22;border-color:#2e9e5a;color:#c7f2d6}
.p-q{background:#3a2c07;border-color:var(--color-accent-400);color:var(--color-accent-100)}
.p-off{background:#1c2a33;border-color:#4f6674;color:#dbe6eb}
.g-body{flex:1;display:flex;flex-direction:column;padding:.4rem 1rem 1rem;gap:1rem}
.viewfinder{position:relative;flex:1;min-height:15rem;border-radius:1.25rem;background:radial-gradient(circle at 50% 40%,#1b2c34,#0a1013);display:grid;place-items:center;overflow:hidden;border:1px solid var(--color-gate-line)}
.corner{position:absolute;width:2.2rem;height:2.2rem;border:4px solid var(--color-accent-400)}
.c1{left:2rem;top:2rem;border-right:0;border-bottom:0;border-radius:.7rem 0 0 0}.c2{right:2rem;top:2rem;border-left:0;border-bottom:0;border-radius:0 .7rem 0 0}.c3{left:2rem;bottom:2rem;border-right:0;border-top:0;border-radius:0 0 0 .7rem}.c4{right:2rem;bottom:2rem;border-left:0;border-top:0;border-radius:0 0 .7rem 0}
.viewfinder p{color:var(--color-gate-muted);font-size:.9375rem;text-align:center;max-width:12rem}
.res{position:relative;border-radius:1.5rem;padding:1.4rem 1.2rem;text-align:center;display:grid;justify-items:center;gap:.55rem}
.res .glyph{width:4.25rem;height:4.25rem;display:grid;place-items:center;border-radius:50%}
.res .glyph .ico{width:2.6rem;height:2.6rem;stroke-width:2.4}
.res h2{font:800 1.9rem/2.2rem var(--font-sans);letter-spacing:.01em;color:inherit;font-variation-settings:normal}
.res p{font-size:1rem;line-height:1.5rem}
.res .meta2{font-size:.875rem;opacity:.95}
.res.admit{background:var(--color-gate-admit);color:#fff}
.res.admit .glyph{background:#fff;color:var(--color-gate-admit)}
.res.prov{background:repeating-linear-gradient(135deg,#fdebb8 0 14px,#fbe19a 14px 28px);color:var(--color-gate-provisional-text);border:4px dashed #8a5906}
.res.prov .glyph{background:#fff;color:#8a5906;border:3px dashed #8a5906}
.res.prov h2{font-size:1.45rem;line-height:1.8rem}
.res.deny{background:var(--color-gate-deny);color:#fff;clip-path:polygon(1.4rem 0,calc(100% - 1.4rem) 0,100% 1.4rem,100% calc(100% - 1.4rem),calc(100% - 1.4rem) 100%,1.4rem 100%,0 calc(100% - 1.4rem),0 1.4rem);border-radius:0;padding:1.6rem 1.4rem}
.res.deny .glyph{background:#fff;color:var(--color-gate-deny);clip-path:polygon(30% 0,70% 0,100% 30%,100% 70%,70% 100%,30% 100%,0 70%,0 30%);border-radius:0}
.res.dup{background:var(--color-gate-duplicate);color:#fff;outline:3px solid #fff;outline-offset:-10px;border:0}
.res.dup .glyph{background:#fff;color:var(--color-gate-duplicate);border-radius:1rem}
.res .tag{font-size:.75rem;letter-spacing:.12em;text-transform:uppercase;font-weight:700;opacity:.95}
.tk{margin-top:.3rem;padding-top:.7rem;border-top:1px dashed currentColor;width:100%;font-size:.875rem;display:grid;gap:.15rem}
.acts{margin-top:auto;display:grid;grid-template-columns:1fr 1fr;gap:.75rem}
.g-btn{display:inline-flex;align-items:center;justify-content:center;gap:.5rem;min-height:3.5rem;border-radius:1rem;font:700 1.05rem var(--font-sans);border:2px solid transparent;cursor:pointer}
.g-btn.pri{background:var(--color-accent-400);color:var(--color-ink-950)}
.g-btn.sec{background:transparent;color:#fff;border-color:#4a5f6b}
.g-btn.wide{grid-column:1/-1}
.cap{color:var(--color-gate-muted);font-size:.8125rem;text-align:center;padding:.5rem}
.index-bar{display:flex;gap:.5rem;justify-content:center;padding:1rem 1rem 0;flex-wrap:wrap}
body:not([data-s=all]) .index-bar{display:none}
.index-bar a{color:#fff;font-size:.875rem;padding:.4rem .9rem;border:1px solid #4a5f6b;border-radius:99px;text-decoration:none}
'''

JS = "<script>document.body.dataset.s=(location.hash||'#all').slice(1)</script>"


def frame(cls, pills, middle, caption=""):
    return f'''<section class="frame {cls}" aria-label="Màn hình cổng">
 <header class="g-top"><img src="assets/logo-mark-light.svg" alt=""><div><b>Event<i>Hub</i> Cổng</b><small>Cổng A · Đêm nhạc Hà Nội Live 2027</small></div></header>
 <div class="pills">{pills}</div>
 <div class="g-body">{middle}</div></section>'''


ONLINE = f'<span class="pill p-on">{ic("check")}Đã kết nối</span><span class="pill p-q">{ic("clock")}Hàng đợi: 0</span>'
OFFLINE = f'<span class="pill p-off">{ic("wifioff")}Ngoại tuyến</span><span class="pill p-q">{ic("clock")}Hàng đợi: 3</span>'
BTNS = f'<div class="acts"><button class="g-btn pri">{ic("scan")}Quét tiếp</button><button class="g-btn sec">{ic("keyboard")}Nhập tay</button></div>'


def build():
    scan = f'<div class="viewfinder"><span class="corner c1"></span><span class="corner c2"></span><span class="corner c3"></span><span class="corner c4"></span><p>Đưa mã QR của vé vào khung</p></div>{BTNS}'
    admit = f'''<div class="res admit" role="status" aria-live="assertive"><span class="glyph">{ic('check')}</span><span class="tag">Máy chủ xác nhận</span><h2>CHO VÀO</h2><p>Lượt vào 1 / 1</p>
    <div class="tk"><b>Vé Tiêu chuẩn</b><span class="mono">EH-C543A2-0001</span></div></div>{BTNS}'''
    prov = f'''<div class="res prov" role="status" aria-live="polite"><span class="glyph">{ic('clock')}</span><span class="tag">Tạm thời · trên thiết bị</span><h2>TẠM THỜI: CHO VÀO</h2><p><b>Chưa được máy chủ xác nhận.</b><br>Quyết định sẽ được đồng bộ khi có mạng.</p>
    <div class="tk"><b>Vé Tiêu chuẩn</b><span class="mono">EH-C543A2-0002</span></div></div>{BTNS}'''
    deny = f'''<div class="res deny" role="alert" aria-live="assertive"><span class="glyph">{ic('stop')}</span><span class="tag">Máy chủ xác nhận</span><h2>KHÔNG CHO VÀO</h2><p>Mã không hợp lệ</p><p class="meta2">Quét lại. Nếu lặp lại nhiều lần, báo ban tổ chức.</p></div>{BTNS}'''
    dup = f'''<div class="res dup" role="alert" aria-live="assertive"><span class="glyph">{ic('copy')}</span><span class="tag">Máy chủ xác nhận</span><h2>VÉ ĐÃ DÙNG</h2><p>Đã vào lúc <b>19:41:52</b> · Cổng A</p><p class="meta2">Không cho vào. Gọi ban tổ chức nếu khách phản đối.</p>
    <div class="tk"><b>Vé Tiêu chuẩn</b><span class="mono">EH-C543A2-0001</span></div></div>{BTNS}'''
    body = f'''<main id="main"><nav class="index-bar" aria-label="Trạng thái"><a href="#all" onclick="setTimeout(()=>location.reload())">Tất cả</a></nav>
<div class="board">{frame('scan', ONLINE, scan)}{frame('admit', ONLINE, admit)}{frame('provisional', OFFLINE, prov)}{frame('deny', ONLINE, deny)}{frame('duplicate', ONLINE, dup)}</div></main>{JS}'''
    page("gate.html", "Check-in", body, CSS)
