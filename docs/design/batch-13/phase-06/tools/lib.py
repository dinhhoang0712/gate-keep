"""Builds static prototype pages into ../prototypes/*.html from real Dev-stack data saved in prototypes/assets.
Run: python -X utf8 tools/build.py   (no network needed; assets were fetched once from the public API)."""
import json, glob, pathlib, html, datetime as dt, importlib, sys

ROOT = pathlib.Path(__file__).resolve().parent.parent / "prototypes"
A = ROOT / "assets"
sys.path.insert(0, str(pathlib.Path(__file__).resolve().parent))

VN = dt.timezone(dt.timedelta(hours=7))
WD = ["Thứ Hai", "Thứ Ba", "Thứ Tư", "Thứ Năm", "Thứ Sáu", "Thứ Bảy", "Chủ nhật"]
CAT = {"MUSIC": "Âm nhạc", "SPORTS": "Thể thao", "SEMINAR": "Hội thảo", "ARTS": "Nghệ thuật", "COMMUNITY": "Cộng đồng", "OTHER": "Khác"}
CAT_ICON = {"MUSIC": "music", "SPORTS": "run", "SEMINAR": "mic", "ARTS": "brush", "COMMUNITY": "heart", "OTHER": "grid"}
NOW = dt.datetime(2026, 12, 17, 12, 0, tzinfo=VN)  # fixed "now" so prototypes are reproducible


def h(s):
    return html.escape(str(s), quote=True)


def parse(t):
    return dt.datetime.fromisoformat(t.replace("Z", "+00:00")).astimezone(VN)


def money(cents):
    v = round(cents / 100)  # DEC-M11: API money = 1/100 dong
    return "Miễn phí" if v == 0 else f"{v:,}".replace(",", ".") + " ₫"


def d_long(t):
    x = parse(t); return f"{WD[x.weekday()]}, {x:%d/%m/%Y}"


def d_time(t):
    return f"{parse(t):%H:%M}"


def d_short(t):
    x = parse(t); return f"{x:%d/%m/%Y} · {x:%H:%M}"


def tab(t):
    x = parse(t); return x.strftime("%d"), "THG " + str(x.month)


def sales_state(e):
    s, en = e.get("salesStartAt"), e.get("salesEndAt")
    if s and parse(s) > NOW: return ("b-info", "clock", "Sắp mở bán")
    if en and parse(en) < NOW: return ("b-neutral", "lock", "Đã đóng bán")
    return ("b-success", "check", "Đang mở bán")


ICONS = {
    "search": '<circle cx="11" cy="11" r="6.5"/><path d="m16 16 4.5 4.5"/>',
    "calendar": '<rect x="3.5" y="5" width="17" height="15.5" rx="3"/><path d="M8 3v4M16 3v4M3.5 10h17"/>',
    "pin": '<path d="M12 21s-6.5-5.6-6.5-11a6.5 6.5 0 0 1 13 0c0 5.4-6.5 11-6.5 11z"/><circle cx="12" cy="10" r="2.3"/>',
    "ticket": '<path d="M4 7.5A2 2 0 0 1 6 5.5h12a2 2 0 0 1 2 2V10a2 2 0 0 0 0 4v2.5a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2V14a2 2 0 0 0 0-4z"/><path d="M14.5 6v2M14.5 11v2M14.5 16v2"/>',
    "user": '<circle cx="12" cy="8.5" r="3.5"/><path d="M5 20c.8-3.6 3.6-5.5 7-5.5s6.2 1.9 7 5.5"/>',
    "check": '<path d="m5 12.5 4.5 4.5L19 7.5"/>',
    "x": '<path d="M6 6l12 12M18 6 6 18"/>',
    "clock": '<circle cx="12" cy="12" r="8.5"/><path d="M12 7.5V12l3 2"/>',
    "alert": '<path d="M12 4 3 19.5h18z"/><path d="M12 10v4.5M12 17.2v.1"/>',
    "info": '<circle cx="12" cy="12" r="8.5"/><path d="M12 11v5M12 8v.1"/>',
    "lock": '<rect x="5" y="10.5" width="14" height="10" rx="2.5"/><path d="M8 10.5V8a4 4 0 0 1 8 0v2.5"/>',
    "arrow": '<path d="M5 12h14M13 6l6 6-6 6"/>',
    "chev": '<path d="m9 6 6 6-6 6"/>',
    "chevd": '<path d="m6 9 6 6 6-6"/>',
    "plus": '<path d="M12 5v14M5 12h14"/>',
    "minus": '<path d="M5 12h14"/>',
    "download": '<path d="M12 4v11M7 11l5 5 5-5M5 20h14"/>',
    "filter": '<path d="M4 6h16M7 12h10M10 18h4"/>',
    "shield": '<path d="M12 3.5 5 6v5.5c0 4.3 2.8 7.4 7 9 4.2-1.6 7-4.7 7-9V6z"/><path d="m9 12 2.2 2.2L15.5 10"/>',
    "scan": '<path d="M4 8V6.5A2.5 2.5 0 0 1 6.5 4H8M16 4h1.5A2.5 2.5 0 0 1 20 6.5V8M20 16v1.5a2.5 2.5 0 0 1-2.5 2.5H16M8 20H6.5A2.5 2.5 0 0 1 4 17.5V16M4 12h16"/>',
    "wifioff": '<path d="M3 3l18 18M8.5 8.8A10 10 0 0 0 3 12M5.8 15.3a9 9 0 0 1 4.2-2.4M15 12.6a9 9 0 0 1 3.2 2.7M12 19.5v.1M16.5 9.2A13 13 0 0 1 21 12"/>',
    "keyboard": '<rect x="3" y="6.5" width="18" height="11" rx="2.5"/><path d="M7 10.5h.1M11 10.5h.1M15 10.5h.1M7.5 14h9"/>',
    "copy": '<rect x="8.5" y="8.5" width="11" height="11" rx="2.5"/><path d="M15.5 8.5V6.5a2 2 0 0 0-2-2h-7a2 2 0 0 0-2 2v7a2 2 0 0 0 2 2h2"/>',
    "stop": '<path d="M8.5 3.5h7l5 5v7l-5 5h-7l-5-5v-7z"/><path d="m9 9 6 6M15 9l-6 6"/>',
    "menu": '<path d="M4 7h16M4 12h16M4 17h16"/>',
    "eye": '<path d="M2.5 12S6 5.5 12 5.5 21.5 12 21.5 12 18 18.5 12 18.5 2.5 12 2.5 12z"/><circle cx="12" cy="12" r="2.8"/>',
    "send": '<path d="M20 4 10 14M20 4l-6.5 16-3.5-6-6-3.5z"/>',
    "gift": '<rect x="4" y="9" width="16" height="11" rx="2"/><path d="M12 9v11M3.5 9h17M12 9c-2.5 0-4-1-4-2.5S9.5 4 12 9zm0 0c2.5 0 4-1 4-2.5S14.5 4 12 9z"/>',
    "chart": '<path d="M4 20V5M4 20h16M8 16v-4M12 16V8M16 16v-6"/>',
    "money": '<rect x="3" y="6.5" width="18" height="11" rx="2.5"/><circle cx="12" cy="12" r="2.6"/><path d="M6.5 12h.1M17.5 12h.1"/>',
    "list": '<path d="M9 7h11M9 12h11M9 17h11M4.5 7h.1M4.5 12h.1M4.5 17h.1"/>',
    "home": '<path d="M4 11 12 4l8 7v8.5a1 1 0 0 1-1 1h-4.5V15h-5v5.5H5a1 1 0 0 1-1-1z"/>',
    "settings": '<circle cx="12" cy="12" r="3"/><path d="M12 3.5v2.2M12 18.3v2.2M20.5 12h-2.2M5.7 12H3.5M18 6l-1.6 1.6M7.6 16.4 6 18M18 18l-1.6-1.6M7.6 7.6 6 6"/>',
    "music": '<path d="M9 18V6l10-2v12"/><circle cx="6.5" cy="18" r="2.5"/><circle cx="16.5" cy="16" r="2.5"/>',
    "run": '<circle cx="14" cy="5" r="1.8"/><path d="m8 21 3-6-2-3 3-3 3 3 3 1M11 9l-4 1.5"/>',
    "mic": '<rect x="9" y="3.5" width="6" height="10" rx="3"/><path d="M5.5 11.5a6.5 6.5 0 0 0 13 0M12 18v2.5"/>',
    "brush": '<path d="M14 6.5 17.5 3l3.5 3.5L17.5 10zM14 6.5 7 13.5c-1 1-1 2.4-1.6 4.2-.4 1.2-1.4 1.8-2.4 2.3 3.2.8 6.5-.1 8-1.9 1.4-1.7 1.4-2.6 2.5-3.7L17.5 10"/>',
    "heart": '<path d="M12 20s-7.5-4.6-7.5-10.2A4.3 4.3 0 0 1 12 7.2a4.3 4.3 0 0 1 7.5 2.6C19.5 15.4 12 20 12 20z"/>',
    "grid": '<rect x="4" y="4" width="6.5" height="6.5" rx="1.5"/><rect x="13.5" y="4" width="6.5" height="6.5" rx="1.5"/><rect x="4" y="13.5" width="6.5" height="6.5" rx="1.5"/><rect x="13.5" y="13.5" width="6.5" height="6.5" rx="1.5"/>',
    "bell": '<path d="M6 16.5V11a6 6 0 0 1 12 0v5.5l1.5 2h-15zM10 20.5h4"/>',
    "refresh": '<path d="M19.5 12a7.5 7.5 0 1 1-2.2-5.3M19.5 4.5v4h-4"/>',
    "scroll": '<path d="M8 4.5h10a2 2 0 0 1 2 2v1.5H10M8 4.5a2 2 0 0 0-2 2V18a2 2 0 0 0 2 2h9a2 2 0 0 0 2-2V8M8 4.5V18"/>',
}


def sprite():
    s = "".join(f'<symbol id="i-{k}" viewBox="0 0 24 24">{v}</symbol>' for k, v in ICONS.items())
    return f'<svg xmlns="http://www.w3.org/2000/svg" style="display:none" aria-hidden="true">{s}</svg>'


def ic(name, cls=""):
    return f'<svg class="ico {cls}" aria-hidden="true"><use href="#i-{name}"/></svg>'


def load_events():
    base = {e["eventId"]: e for e in json.load(open(A / "events.json", encoding="utf-8"))["content"]}
    out = []
    for f in sorted(glob.glob(str(A / "ev-*.json"))):
        e = json.load(open(f, encoding="utf-8"))
        eid = e["eventId"]
        e["types"] = json.load(open(A / f"tt-{eid}.json", encoding="utf-8"))
        e["img"] = "assets/" + e["bannerUrl"].split("/")[-1] + ".jpg"
        out.append(e)
    out.sort(key=lambda e: e["startsAt"])
    return out


EVENTS = load_events()
BY = {e["eventId"][:8]: e for e in EVENTS}


def foot_left(e, st):
    if st[2] != "Đang mở bán":
        return f'<span class="badge {st[0]}">{ic(st[1])}{st[2]}</span>'
    days = (parse(e["startsAt"]) - NOW).days
    return f'<span class="meta" style="margin:0">{ic("clock","sm")}Còn {days} ngày</span>'


def ev_card(e, href="event.html"):
    st = sales_state(e)
    d, m = tab(e["startsAt"])
    return f'''<a class="ev" href="{href}">
  <div class="banner"><img src="{e['img']}" alt="" width="1600" height="900">
    <div class="date-tab"><span>{m}</span><b>{d}</b></div>
    <span class="badge b-neutral cat" style="background:#fff">{ic(CAT_ICON[e['category']],'sm')}{CAT[e['category']]}</span></div>
  <div class="ev-body">
    <h3 class="ev-title">{h(e['name'])}</h3>
    <p class="meta">{ic('clock','sm')}<span>{d_time(e['startsAt'])} · {d_long(e['startsAt'])}</span></p>
    <p class="meta">{ic('pin','sm')}<span>{h(e['venue'])}</span></p>
    <div class="ev-foot">{foot_left(e,st)}<span class="go">Xem vé {ic('arrow','sm')}</span></div>
  </div></a>'''


def header(active="", user=False, search=True):
    nav = f'''<nav class="nav" aria-label="Chính">
      <a href="index.html" {'aria-current="page"' if active=='home' else ''}>Khám phá</a>
      <a href="tickets.html" {'aria-current="page"' if active=='tickets' else ''}>Vé của tôi</a>
      <a href="#">Chính sách</a></nav>'''
    s = f'<form class="header-search" role="search"><div class="input-icon">{ic("search")}<input class="input" type="search" aria-label="Tìm sự kiện hoặc địa điểm" placeholder="Tìm sự kiện hoặc địa điểm"></div></form>' if search else '<span style="flex:1"></span>'
    s += f'<a class="icon-btn search-sm" href="#" aria-label="Tìm kiếm">{ic("search")}</a>' if search else ''
    acts = (f'<div class="header-actions"><a class="icon-btn" href="#" aria-label="Thông báo">{ic("bell")}</a><span class="avatar" aria-label="Tài khoản Nguyễn Minh Anh">MA</span></div>'
            if user else f'<div class="header-actions"><a class="btn btn-ghost btn-hide-sm" href="login.html">Đăng nhập</a><a class="btn btn-primary" href="login.html">Đăng ký</a></div>')
    return f'''<a class="skip" href="#main">Bỏ qua điều hướng</a>
<header class="site-header"><div class="wrap">
  <a class="brand" href="index.html"><img src="assets/logo-mark.svg" alt=""><b>Event<i>Hub</i></b></a>{nav}{s}{acts}</div></header>'''


def footer():
    return '''<footer class="site-footer"><div class="wrap">
  <a class="brand" href="index.html"><img src="assets/logo-mark-light.svg" alt=""><b>Event<i>Hub</i></b></a>
  <p>Thanh toán thử nghiệm: chưa phát sinh giao dịch thật.</p>
  <nav aria-label="Chân trang" class="row" style="gap:1.25rem"><a href="#">Chính sách vé và hoàn tiền</a><a href="#">Liên hệ</a></nav>
</div></footer>'''


def page(name, title, body, extra_css="", body_cls="", lang="vi"):
    doc = f'''<!doctype html>
<html lang="{lang}"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>{h(title)} — Gate-Keep</title>
<link rel="stylesheet" href="tokens.css"><link rel="stylesheet" href="app.css">
<style>{extra_css}</style></head>
<body class="{body_cls}">{sprite()}
{body}
</body></html>'''
    (ROOT / name).write_text(doc, encoding="utf-8")
    print("wrote", name, len(doc) // 1024, "KB")


