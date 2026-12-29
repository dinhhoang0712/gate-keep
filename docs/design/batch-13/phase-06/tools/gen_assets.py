"""Generates prototypes/assets/qr.svg (decorative placeholder QR-like matrix, NOT a scannable code) and logo SVGs."""
import random, pathlib
out = pathlib.Path(__file__).resolve().parent.parent / "prototypes" / "assets"
N = 29; random.seed(20270110)
g = [[0]*N for _ in range(N)]
def finder(x, y):
    for i in range(7):
        for j in range(7):
            on = i in (0,6) or j in (0,6) or (2<=i<=4 and 2<=j<=4)
            g[y+j][x+i] = 1 if on else 0
fixed = set()
for (x,y) in ((0,0),(N-7,0),(0,N-7)):
    finder(x,y)
    for i in range(-1,8):
        for j in range(-1,8):
            if 0<=x+i<N and 0<=y+j<N: fixed.add((x+i,y+j))
for y in range(N):
    for x in range(N):
        if (x,y) not in fixed: g[y][x] = 1 if random.random() < 0.48 else 0
# alignment-like square
for i in range(5):
    for j in range(5):
        g[N-9+j][N-9+i] = 1 if (i in (0,4) or j in (0,4) or (i==2 and j==2)) else 0
d = "".join(f"M{x} {y}h1v1h-1z" for y in range(N) for x in range(N) if g[y][x])
(out/"qr.svg").write_text(f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="-2 -2 {N+4} {N+4}" shape-rendering="crispEdges"><rect x="-2" y="-2" width="{N+4}" height="{N+4}" fill="#fff"/><path d="{d}" fill="#110f0c"/></svg>', encoding="utf-8")
# Logo mark: a ticket with two side notches and a perforated divider; the right part is the "stub".
mark = '''<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 40 40" fill="none">
<path fill="#0c6277" fill-rule="evenodd" d="M8 7h24a4 4 0 0 1 4 4v4.6a4.4 4.4 0 0 0 0 8.8V29a4 4 0 0 1-4 4H8a4 4 0 0 1-4-4v-4.6a4.4 4.4 0 0 0 0-8.8V11a4 4 0 0 1 4-4z"/>
<path stroke="#f2b93b" stroke-width="2.2" stroke-linecap="round" stroke-dasharray="0.1 4.2" d="M26 11.5v17"/>
<path stroke="#fff" stroke-width="2.6" stroke-linecap="round" stroke-linejoin="round" d="M11 20.4l3.6 3.6 6.4-7.6"/></svg>'''
(out/"logo-mark.svg").write_text(mark, encoding="utf-8")
(out/"logo-mark-light.svg").write_text(mark.replace('#0c6277','#ffffff').replace('stroke="#fff"','stroke="#0c6277"'), encoding="utf-8")
print("ok")
