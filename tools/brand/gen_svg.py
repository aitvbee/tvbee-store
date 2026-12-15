#!/usr/bin/env python3
"""Write tools/brand/icon.svg + banner.svg (rendered to PNGs by tools/make_brand.py).

tvOS App Store look, matching the app's pages: a top-lit systemBlue gradient and one white, lifted glyph —
a shopping bag (the store) carrying a blue faceted star (星选, the curated pick), with a small sparkle.
Usage:  python3 tools/brand/gen_svg.py tools/brand app/src/main/res/font/geist.ttf
"""
import math, os, sys

out, geist = sys.argv[1], sys.argv[2]
# Relative to the SVG, so the committed files carry no machine-specific path.
geist = os.path.relpath(os.path.abspath(geist), os.path.abspath(out))
f = lambda p: f"{p[0]:.2f},{p[1]:.2f}"


def star(cx, cy, R, sw):
    pts = []
    for i in range(10):
        a = math.radians(-90 + i * 36); r = R if i % 2 == 0 else R * .5
        pts.append((cx + r * math.cos(a), cy + r * math.sin(a)))
    facets = "".join(f'<path d="M{cx},{cy} L{f(pts[i])} L{f(pts[i + 1])} Z" fill="#fff" opacity=".22"/>' for i in range(0, 10, 2))
    return (f'<polygon points="{" ".join(map(f, pts))}" fill="url(#ink)" stroke="url(#ink)" stroke-width="{sw}" '
            f'stroke-linejoin="round"/>{facets}')


def sparkle(cx, cy, s):
    k = s * .18
    return (f'<path d="M{cx},{cy - s} Q{cx + k},{cy - k} {cx + s},{cy} Q{cx + k},{cy + k} {cx},{cy + s} '
            f'Q{cx - k},{cy + k} {cx - s},{cy} Q{cx - k},{cy - k} {cx},{cy - s} Z" fill="#fff" filter="url(#lift)"/>')


# The glyph in the icon's 108-unit space (bag spans x 28..80, y 26..86).
GLYPH = ('<g filter="url(#lift)"><path d="M43,44 V37 a11,11 0 0 1 22,0 V44" fill="none" stroke="#fff" stroke-width="5" '
         'stroke-linecap="round"/><path d="M30,46 Q30,41 35,41 H73 Q78,41 78,46 L80,80 Q80,86 74,86 H34 Q28,86 28,80 Z" '
         'fill="#fff"/></g><circle cx="43" cy="49" r="2.4" fill="#C9DDF5"/><circle cx="65" cy="49" r="2.4" fill="#C9DDF5"/>'
         + star(54, 65, 13, 4) + sparkle(84, 27, 7))

DEFS = f'''<defs>
<linearGradient id="bg" x2="0" y2="1"><stop stop-color="#3CCBFF"/><stop offset=".55" stop-color="#0A84FF"/><stop offset="1" stop-color="#0559D6"/></linearGradient>
<linearGradient id="ink" x2="0" y2="1"><stop stop-color="#38BDFF"/><stop offset="1" stop-color="#0A6CF0"/></linearGradient>
<radialGradient id="glow" cx=".28" cy="0" r=".9"><stop stop-color="#fff" stop-opacity=".28"/><stop offset="1" stop-color="#fff" stop-opacity="0"/></radialGradient>
<filter id="lift" x="-30%" y="-30%" width="160%" height="170%"><feDropShadow dy="1.9" stdDeviation="2.3" flood-color="#00307F" flood-opacity=".38"/></filter>
<style>@font-face{{font-family:Geist;src:url("{geist}");font-weight:100 900}}</style>
</defs>'''

# Square icon: rounded square 3..105 rx 24 (make_brand.py cuts the corners along it).
open(f"{out}/icon.svg", "w").write(
    f'<svg xmlns="http://www.w3.org/2000/svg" width="512" height="512" viewBox="0 0 108 108">{DEFS}'
    '<rect x="3" y="3" width="102" height="102" rx="24" fill="url(#bg)"/>'
    f'<rect x="3" y="3" width="102" height="102" rx="24" fill="url(#glow)"/>{GLYPH}</svg>')

# 640x360 banner in the top of a 640x640 canvas (Quick Look renders square).
open(f"{out}/banner.svg", "w").write(
    f'<svg xmlns="http://www.w3.org/2000/svg" width="1280" height="1280" viewBox="0 0 640 640">{DEFS}'
    '<rect width="640" height="360" fill="url(#bg)"/><rect width="640" height="360" fill="url(#glow)"/>'
    f'<g transform="translate(2 42) scale(2.5)">{GLYPH}</g>'
    '<text x="262" y="211" font-family="PingFang SC" font-size="88" font-weight="600" letter-spacing="3" fill="#fff" '
    'filter="url(#lift)">星选<tspan dx="14" font-family="Geist" font-weight="700" letter-spacing="-2" fill-opacity=".86">TV</tspan></text>'
    '</svg>')
print("ok")
