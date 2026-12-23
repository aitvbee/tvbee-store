#!/usr/bin/env python3
"""
Generate Crisp Warm-Porcelain & Sky-Mist (清爽无泥灰浅主题) default grid artwork for GenTV (GHCP 1).

Optical cleanliness principle:
GenTV's native text scrims are cool deep navy (#060910 / #08111D). Putting warm yellow-beige or
brown directly under a cool navy scrim creates a muddy olive-gray middle band. By transitioning the
text-bearing edge through a clear, cool-tinted sky-mist / starlight-slate tone that resonates in hue
with GenTV's own scrim—and releasing swiftly into pure luminous warm porcelain (#FFFDF9)—every card
stays crisp, airy, and 100% mud-free while honoring TVBee Store's light porcelain & honey-gold identity.
"""

from __future__ import annotations

import math
from pathlib import Path
from PIL import Image, ImageDraw, ImageFilter

ROOT = Path(__file__).resolve().parent.parent
ASSETS_TILES = ROOT / "app" / "src" / "main" / "assets" / "tiles"
OUT_DIR = ROOT / "app" / "src" / "main" / "res" / "drawable-nodpi"

# Crisp TVBee Light-Porcelain Palette (high clarity, zero mud)
PURE_PORCELAIN = (255, 253, 249)   # #FFFDF9 crisp sunlit porcelain
WARM_IVORY = (249, 246, 238)       # #F9F6EE clean ivory
SKY_MIST = (108, 146, 206)         # clear sky-indigo that resonates cleanly with GenTV's 0x08111D scrim
SKY_PALE = (232, 240, 252)         # airy ice-mist bridge (zero yellow-blue mud clash)
HONEY_BRIGHT = (255, 214, 68)      # #FFD644
HONEY = (245, 166, 0)              # #F5A600
INDIGO = (79, 70, 229)             # #4F46E5


def lerp(a: float, b: float, t: float) -> float:
    return a + (b - a) * t


def lerp_rgb(c1: tuple[int, int, int], c2: tuple[int, int, int], t: float) -> tuple[int, int, int]:
    t = max(0.0, min(1.0, t))
    return (int(lerp(c1[0], c2[0], t)), int(lerp(c1[1], c2[1], t)), int(lerp(c1[2], c2[2], t)))


def make_linear_bg(
    w: int,
    h: int,
    c_tl: tuple[int, int, int],
    c_br: tuple[int, int, int],
    angle_deg: float = 35.0,
) -> Image.Image:
    rad = math.radians(angle_deg)
    dx, dy = math.cos(rad), math.sin(rad)
    sw, sh = max(2, w // 2), max(2, h // 2)
    img = Image.new("RGB", (sw, sh))
    px = img.load()
    denom = abs(dx) * sw + abs(dy) * sh
    for y in range(sh):
        for x in range(sw):
            t = (x * dx + y * dy) / max(1.0, denom)
            px[x, y] = lerp_rgb(c_tl, c_br, t)
    return img.resize((w, h), Image.Resampling.BICUBIC).convert("RGBA")


def add_radial_glow(
    canvas: Image.Image,
    cx: float,
    cy: float,
    rx: float,
    ry: float,
    color: tuple[int, int, int],
    alpha_max: int,
    power: float = 1.85,
) -> None:
    w, h = canvas.size
    sw, sh = max(2, w // 2), max(2, h // 2)
    layer = Image.new("RGBA", (sw, sh), (0, 0, 0, 0))
    px = layer.load()
    scx, scy = cx * 0.5, cy * 0.5
    srx, sry = max(1.0, rx * 0.5), max(1.0, ry * 0.5)
    r, g, b = color
    for y in range(sh):
        dy = (y - scy) / sry
        dy2 = dy * dy
        if dy2 >= 1.0:
            continue
        for x in range(sw):
            dx = (x - scx) / srx
            d2 = dx * dx + dy2
            if d2 >= 1.0:
                continue
            a = int(alpha_max * ((1.0 - math.sqrt(d2)) ** power))
            if a > 0:
                px[x, y] = (r, g, b, a)
    canvas.alpha_composite(layer.resize((w, h), Image.Resampling.BICUBIC))


def add_porcelain_sheen(canvas: Image.Image, strength: int = 120) -> None:
    w, h = canvas.size
    ov = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    d = ImageDraw.Draw(ov)
    d.rectangle([0, 0, w, 1], fill=(255, 255, 255, strength))
    canvas.alpha_composite(ov)


def round_tile(tile_path: Path, tw: int, th: int, radius: int, rim_alpha: int = 210) -> Image.Image:
    src = Image.open(tile_path).convert("RGBA")
    tr, sr = tw / th, src.width / src.height
    if sr > tr:
        nw = int(src.height * tr)
        src = src.crop(((src.width - nw) // 2, 0, (src.width + nw) // 2, src.height))
    else:
        nh = int(src.width / tr)
        src = src.crop((0, (src.height - nh) // 2, src.width, (src.height + nh) // 2))
    src = src.resize((tw, th), Image.Resampling.LANCZOS)

    sc = 4
    mask = Image.new("L", (tw * sc, th * sc), 0)
    ImageDraw.Draw(mask).rounded_rectangle([0, 0, tw * sc - 1, th * sc - 1], radius=radius * sc, fill=255)
    mask = mask.resize((tw, th), Image.Resampling.LANCZOS)

    card = Image.new("RGBA", (tw, th), (0, 0, 0, 0))
    card.paste(src, (0, 0), mask)

    rim = Image.new("RGBA", (tw * sc, th * sc), (0, 0, 0, 0))
    ImageDraw.Draw(rim).rounded_rectangle(
        [2, 2, tw * sc - 3, th * sc - 3],
        radius=radius * sc - 2,
        outline=(255, 255, 255, rim_alpha),
        width=sc,
    )
    card.alpha_composite(rim.resize((tw, th), Image.Resampling.LANCZOS))
    return card


def paste_floating_card(
    canvas: Image.Image,
    card: Image.Image,
    cx: float,
    cy: float,
    angle: float = 0.0,
    opacity: float = 1.0,
    shadow_alpha: int = 64,
    shadow_blur: int = 16,
    shadow_dy: int = 10,
) -> None:
    """Crisp cool-slate studio drop shadow (zero brown muddiness on bright porcelain)."""
    if opacity < 0.999:
        card = card.copy()
        card.putalpha(card.getchannel("A").point(lambda v: int(v * opacity)))

    pad = shadow_blur * 3 + 24
    bw, bh = card.width + pad * 2, card.height + pad * 2

    sh = Image.new("RGBA", (bw, bh), (0, 0, 0, 0))
    scol = Image.new("RGBA", card.size, (18, 32, 56, shadow_alpha))
    scol.putalpha(card.getchannel("A").point(lambda v: int(v * (shadow_alpha / 255.0))))
    sh.paste(scol, (pad, pad))
    if abs(angle) > 0.01:
        sh = sh.rotate(angle, resample=Image.Resampling.BICUBIC, expand=True)
    sh = sh.filter(ImageFilter.GaussianBlur(shadow_blur))

    cl = Image.new("RGBA", (bw, bh), (0, 0, 0, 0))
    cl.paste(card, (pad, pad))
    if abs(angle) > 0.01:
        cl = cl.rotate(angle, resample=Image.Resampling.BICUBIC, expand=True)

    ox, oy = int(cx - cl.width / 2), int(cy - cl.height / 2)
    canvas.alpha_composite(sh, (ox, oy + shadow_dy))
    canvas.alpha_composite(cl, (ox, oy))


def draw_4point_star(
    draw: ImageDraw.ImageDraw,
    cx: float,
    cy: float,
    r_outer: float,
    r_inner: float,
    fill: tuple[int, int, int, int],
) -> None:
    k = r_inner * 0.72
    anchors = [
        ((cx, cy - r_outer), (cx + k, cy - k), (cx + r_outer, cy)),
        ((cx + r_outer, cy), (cx + k, cy + k), (cx, cy + r_outer)),
        ((cx, cy + r_outer), (cx - k, cy + k), (cx - r_outer, cy)),
        ((cx - r_outer, cy), (cx - k, cy - k), (cx, cy - r_outer)),
    ]
    pts: list[tuple[float, float]] = []
    segs = 14
    for p0, p1, p2 in anchors:
        for i in range(segs):
            t = i / segs
            mt = 1.0 - t
            pts.append((
                mt * mt * p0[0] + 2 * mt * t * p1[0] + t * t * p2[0],
                mt * mt * p0[1] + 2 * mt * t * p1[1] + t * t * p2[1],
            ))
    draw.polygon(pts, fill=fill)


def clean_badge_base(
    size: int,
    radius: int,
    tint_top: tuple[int, int, int],
    tint_bot: tuple[int, int, int],
) -> Image.Image:
    sc = 4
    S = size * sc
    R = radius * sc
    img = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    grad = make_linear_bg(S, S, tint_top, tint_bot, angle_deg=48.0)
    mask = Image.new("L", (S, S), 0)
    ImageDraw.Draw(mask).rounded_rectangle([0, 0, S - 1, S - 1], radius=R, fill=255)
    img.paste(grad, (0, 0), mask)

    spec = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    sd = ImageDraw.Draw(spec)
    sd.rounded_rectangle([sc, sc, S - sc - 1, S - sc - 1], radius=R - sc, outline=(255, 255, 255, 175), width=sc)
    sd.polygon([(0, 0), (S * 0.72, 0), (S * 0.28, S), (0, S)], fill=(255, 255, 255, 28))
    clipped = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    clipped.paste(spec, (0, 0), mask)
    img.alpha_composite(clipped)
    return img


def render_lead_hometheater() -> Image.Image:
    """
    480x600 Crisp Sky-Porcelain Lead Card:
    - Top 34%: Clear sapphire-teal sunlit header (clean hue, zero gray mud!) transitioning cleanly
      through airy ice-mist into pure luminous warm porcelain (#FFFDF9) across the lower 66%.
    - Lower 66%: Pure sunlit porcelain gallery with crisp floating app cards & soft cool studio shadows.
    """
    w, h = 480, 600
    # Smooth 3-stop vertical gradient: crisp cobalt-teal sky -> airy ice mist -> pure sunlit porcelain
    canvas = Image.new("RGBA", (w, h))
    px = canvas.load()
    c_top = (48, 104, 152)       # clear luminous cerulean-teal (high hue purity, zero mud under GenTV top scrim)
    c_mid = (218, 234, 248)      # crisp airy sky-mist bridge
    c_bot = PURE_PORCELAIN       # #FFFDF9 spotless porcelain
    for y in range(h):
        t = y / (h - 1)
        if t < 0.36:
            c = lerp_rgb(c_top, c_mid, (t / 0.36) ** 1.25)
        elif t < 0.56:
            c = lerp_rgb(c_mid, c_bot, (t - 0.36) / 0.20)
        else:
            c = lerp_rgb(c_bot, WARM_IVORY, (t - 0.56) / 0.44)
        for x in range(w):
            px[x, y] = (c[0], c[1], c[2], 255)

    # Delicate warm honey daylight kiss near bottom right
    add_radial_glow(canvas, w * 0.84, h * 0.92, w * 0.65, h * 0.36, HONEY_BRIGHT, alpha_max=58, power=2.0)
    # Crisp bright air glow top-right
    add_radial_glow(canvas, w * 0.90, h * 0.08, w * 0.55, h * 0.30, (140, 210, 255), alpha_max=48, power=2.0)

    # 4 curated app tiles floating cleanly over pure porcelain
    t_back_l = round_tile(ASSETS_TILES / "moonfin.jpg", 196, 122, radius=16, rim_alpha=215)
    t_back_r = round_tile(ASSETS_TILES / "nova.jpg", 206, 129, radius=16, rim_alpha=215)
    t_front = round_tile(ASSETS_TILES / "jellyfin.jpg", 260, 162, radius=20, rim_alpha=240)
    t_low = round_tile(ASSETS_TILES / "mpv.jpg", 178, 111, radius=14, rim_alpha=200)

    paste_floating_card(canvas, t_back_l, cx=122, cy=352, angle=7.0, opacity=0.92, shadow_alpha=54, shadow_blur=14, shadow_dy=8)
    paste_floating_card(canvas, t_back_r, cx=368, cy=374, angle=-6.0, opacity=0.96, shadow_alpha=58, shadow_blur=15, shadow_dy=9)
    paste_floating_card(canvas, t_low, cx=126, cy=510, angle=-4.0, opacity=0.92, shadow_alpha=54, shadow_blur=14, shadow_dy=8)
    paste_floating_card(canvas, t_front, cx=276, cy=458, angle=-2.4, opacity=1.0, shadow_alpha=88, shadow_blur=20, shadow_dy=13)

    # Crisp TVBee honey star sparkle upper-right
    sp = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    draw_4point_star(ImageDraw.Draw(sp), w - 40, 42, 13, 3.6, (255, 232, 128, 240))
    canvas.alpha_composite(sp)

    add_porcelain_sheen(canvas, strength=90)
    return canvas.convert("RGB")


def render_pick_charts() -> Image.Image:
    """
    480x300 Pure Sunlit Porcelain & Honey-Gold Card (showCaption=true):
    Zero self-added dark mud! Pure bright warm-porcelain canvas + subtle sky-clean bottom edge so
    GenTV's native bottom caption scrim (0xD9060910) renders crisp & clean without muddy brown banding.
    """
    w, h = 480, 300
    canvas = make_linear_bg(w, h, (255, 253, 246), (249, 246, 238), angle_deg=30.0)
    add_radial_glow(canvas, w * 0.74, h * 0.24, w * 0.62, h * 0.78, HONEY_BRIGHT, alpha_max=82, power=2.0)

    sc = 4
    art = Image.new("RGBA", (w * sc, h * sc), (0, 0, 0, 0))
    ad = ImageDraw.Draw(art)

    cx_r, cy_r = int(w * 0.72 * sc), int(h * 0.42 * sc)
    for rr, al in [(122, 18), (88, 24)]:
        ad.ellipse(
            [cx_r - rr * sc, cy_r - rr * sc, cx_r + rr * sc, cy_r + rr * sc],
            outline=(180, 140, 60, al),
            width=sc,
        )

    bars = [
        (268, 94, 48, 104, (168, 184, 206), (96, 114, 138), 245),
        (326, 58, 52, 140, (255, 214, 68), (235, 148, 0), 255),
        (388, 116, 48, 82, (238, 158, 96), (176, 88, 34), 245),
    ]
    for bx, by, bw, bh, c_top, c_bot, alpha in bars:
        x0, y0, x1, y1 = bx * sc, by * sc, (bx + bw) * sc, (by + bh) * sc
        ad.rounded_rectangle([x0 + 3 * sc, y0 + 8 * sc, x1 + 3 * sc, y1 + 8 * sc], radius=11 * sc, fill=(24, 38, 64, 28))
        bar_img = make_linear_bg(x1 - x0, y1 - y0, c_top, c_bot, angle_deg=85.0)
        bmask = Image.new("L", (x1 - x0, y1 - y0), 0)
        ImageDraw.Draw(bmask).rounded_rectangle([0, 0, x1 - x0 - 1, y1 - y0 - 1], radius=11 * sc, fill=alpha)
        art.paste(bar_img, (x0, y0), bmask)
        ad.rounded_rectangle([x0, y0, x1 - 1, y1 - 1], radius=11 * sc, outline=(255, 255, 255, 180), width=sc)

    draw_4point_star(ad, 352 * sc, 34 * sc, 20 * sc, 5.2 * sc, (245, 158, 11, 255))
    draw_4point_star(ad, 392 * sc, 52 * sc, 9.5 * sc, 2.6 * sc, (245, 170, 0, 210))

    art_small = art.resize((w, h), Image.Resampling.LANCZOS)
    p_alpha = art_small.getchannel("A")
    pa_px = p_alpha.load()
    for yy in range(152, h):
        f = max(0.0, 1.0 - (yy - 152) / 56.0)
        for xx in range(w):
            pa_px[xx, yy] = int(pa_px[xx, yy] * f)
    art_small.putalpha(p_alpha)
    canvas.alpha_composite(art_small)

    # Clean cool-mist transition at very bottom (resonates cleanly with GenTV's 0xD9060910 scrim -> zero olive mud!)
    veil = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    vd = ImageDraw.Draw(veil)
    sy = int(h * 0.62)
    for y in range(sy, h):
        t = (y - sy) / max(1, h - sy)
        vd.line([(0, y), (w, y)], fill=(120, 148, 192, int(110 * (t ** 1.4))))
    canvas.alpha_composite(veil)

    add_porcelain_sheen(canvas, strength=140)
    return canvas.convert("RGB")


def render_pick_github() -> Image.Image:
    """
    480x300 Pure Pearl-Porcelain & Starlight-Indigo Card (showCaption=true):
    Crisp bright pearl white + vibrant starlight-indigo glass emblem + zero mud.
    """
    w, h = 480, 300
    canvas = make_linear_bg(w, h, (252, 253, 255), (242, 245, 252), angle_deg=35.0)
    add_radial_glow(canvas, w * 0.76, h * 0.26, w * 0.62, h * 0.80, (116, 120, 252), alpha_max=66, power=2.0)

    sc = 4
    back_sq = clean_badge_base(108, 26, (255, 255, 255), (236, 240, 252)).resize((108, 108), Image.Resampling.LANCZOS)
    emblem = clean_badge_base(120, 30, (96, 90, 246), (62, 56, 210))
    ed = ImageDraw.Draw(emblem)
    S = emblem.width
    draw_4point_star(ed, S * 0.50, S * 0.50, S * 0.29, S * 0.082, (255, 255, 255, 250))
    draw_4point_star(ed, S * 0.74, S * 0.28, S * 0.10, S * 0.03, (255, 220, 90, 250))
    emblem_small = emblem.resize((120, 120), Image.Resampling.LANCZOS)

    paste_floating_card(canvas, back_sq, cx=308, cy=124, angle=10.5, opacity=0.95, shadow_alpha=44, shadow_blur=14, shadow_dy=8)
    paste_floating_card(canvas, emblem_small, cx=356, cy=108, angle=-5.0, opacity=1.0, shadow_alpha=74, shadow_blur=18, shadow_dy=12)

    spark = Image.new("RGBA", (w * sc, h * sc), (0, 0, 0, 0))
    sd = ImageDraw.Draw(spark)
    for sx, sy, sr, col in [(248, 56, 7, (79, 70, 229, 185)), (436, 54, 6, (245, 166, 0, 220))]:
        draw_4point_star(sd, sx * sc, sy * sc, sr * sc, sr * 0.28 * sc, col)
    canvas.alpha_composite(spark.resize((w, h), Image.Resampling.LANCZOS))

    add_porcelain_sheen(canvas, strength=140)
    return canvas.convert("RGB")


def render_row_bg(
    badge_top: tuple[int, int, int],
    badge_bot: tuple[int, int, int],
    glyph_kind: str,
) -> Image.Image:
    """
    480x180 Crisp Sky-Mist -> Pure Warm-Porcelain List Row (imageAsBackground=true):
    Left edge uses clear sky-mist blue (108, 146, 206) which blends with GenTV's 0x9608111D navy scrim
    into an ultra-clean alpine mist blue (zero muddy gray!), then opens swiftly into spotless luminous
    porcelain (#FFFDF9) on the right half.
    """
    w, h = 480, 180
    canvas = Image.new("RGBA", (w, h))
    px = canvas.load()
    for x in range(w):
        t = x / (w - 1)
        if t < 0.46:
            c = lerp_rgb(SKY_MIST, SKY_PALE, (t / 0.46) ** 1.15)
        else:
            c = lerp_rgb(SKY_PALE, PURE_PORCELAIN, (t - 0.46) / 0.54)
        for y in range(h):
            px[x, y] = (c[0], c[1], c[2], 255)

    # Whisper of crisp badge aura strictly behind right-side emblem (keeps porcelain spotless)
    add_radial_glow(canvas, w * 0.85, h * 0.50, w * 0.28, h * 0.82, badge_top, alpha_max=34, power=2.0)

    box = 96
    emblem = clean_badge_base(box, 24, badge_top, badge_bot)
    ed = ImageDraw.Draw(emblem)
    S = emblem.width
    lw = int(S * 0.068)
    white = (255, 255, 255, 248)
    soft = (255, 255, 255, 165)
    cx, cy = S * 0.5, S * 0.5

    if glyph_kind == "search":
        r = S * 0.18
        gx, gy = S * 0.45, S * 0.45
        ed.ellipse([gx - r, gy - r, gx + r, gy + r], outline=white, width=lw)
        ed.line([(gx + r * 0.72, gy + r * 0.72), (S * 0.74, S * 0.74)], fill=white, width=int(lw * 1.15))
        hr = int(lw * 0.58)
        ed.ellipse([S * 0.74 - hr, S * 0.74 - hr, S * 0.74 + hr, S * 0.74 + hr], fill=white)
    elif glyph_kind == "installed":
        r = S * 0.24
        ed.ellipse([cx - r, cy - r, cx + r, cy + r], outline=soft, width=int(lw * 0.8))
        ed.line([(cx, S * 0.35), (cx, S * 0.66)], fill=white, width=lw)
        ed.line([(S * 0.38, S * 0.47), (cx, S * 0.34), (S * 0.62, S * 0.47)], fill=white, width=lw, joint="curve")
    elif glyph_kind == "noads":
        ed.rounded_rectangle([S * 0.22, S * 0.29, S * 0.78, S * 0.67], radius=int(S * 0.10), outline=white, width=lw)
        ed.line([(S * 0.38, S * 0.75), (S * 0.62, S * 0.75)], fill=soft, width=int(lw * 0.85))
        draw_4point_star(ed, cx, S * 0.48, S * 0.13, S * 0.036, (255, 234, 142, 255))
    elif glyph_kind == "video":
        ed.polygon([(S * 0.40, S * 0.31), (S * 0.40, S * 0.69), (S * 0.71, S * 0.50)], fill=white)
    elif glyph_kind == "game":
        ed.rounded_rectangle([S * 0.22, S * 0.34, S * 0.78, S * 0.66], radius=int(S * 0.16), outline=white, width=lw)
        ed.line([(S * 0.34, S * 0.44), (S * 0.34, S * 0.56)], fill=white, width=int(lw * 0.75))
        ed.line([(S * 0.28, S * 0.50), (S * 0.40, S * 0.50)], fill=white, width=int(lw * 0.75))
        br = S * 0.042
        for bx, by in [(S * 0.61, S * 0.46), (S * 0.68, S * 0.53)]:
            ed.ellipse([bx - br, by - br, bx + br, by + br], fill=white)
    elif glyph_kind == "tool":
        for yk, xk in [(0.36, 0.38), (0.50, 0.62), (0.64, 0.44)]:
            yy = S * yk
            ed.line([(S * 0.26, yy), (S * 0.74, yy)], fill=soft, width=int(lw * 0.75))
            kr = S * 0.055
            xx = S * xk
            ed.ellipse([xx - kr, yy - kr, xx + kr, yy + kr], fill=white)

    paste_floating_card(
        canvas,
        emblem.resize((box, box), Image.Resampling.LANCZOS),
        cx=396,
        cy=90,
        angle=-2.0,
        opacity=1.0,
        shadow_alpha=54,
        shadow_blur=12,
        shadow_dy=6,
    )

    add_porcelain_sheen(canvas, strength=110)
    return canvas.convert("RGB")


def main() -> None:
    OUT_DIR.mkdir(parents=True, exist_ok=True)
    outputs: dict[str, Image.Image] = {
        "ghcp_default_lead.jpg": render_lead_hometheater(),
        "ghcp_default_pick_charts.jpg": render_pick_charts(),
        "ghcp_default_pick_github.jpg": render_pick_github(),
        "ghcp_default_row_search.jpg": render_row_bg((248, 172, 12), (214, 128, 0), "search"),
        "ghcp_default_row_installed.jpg": render_row_bg((20, 178, 132), (12, 132, 100), "installed"),
        "ghcp_default_row_noads.jpg": render_row_bg((236, 62, 102), (190, 34, 72), "noads"),
        "ghcp_default_row_video.jpg": render_row_bg((144, 68, 232), (102, 40, 186), "video"),
        "ghcp_default_row_game.jpg": render_row_bg((84, 78, 236), (56, 50, 188), "game"),
        "ghcp_default_row_tool.jpg": render_row_bg((24, 166, 206), (14, 118, 158), "tool"),
    }
    total_bytes = 0
    for name, img in outputs.items():
        path = OUT_DIR / name
        img.save(path, format="JPEG", quality=92, optimize=True, progressive=False)
        size = path.stat().st_size
        total_bytes += size
        print(f"  wrote {name}: {img.size[0]}x{img.size[1]} ({size / 1024:.1f} KB)")
    print(f"Total crisp porcelain default-grid artwork: {total_bytes / 1024:.1f} KB")


if __name__ == "__main__":
    main()
