#!/usr/bin/env python3
"""Build the bundled catalog for 星选 TV (XingXuan TV).

For every curated app in tools/apps.json this script:
  1. reads repo stats and releases from the GitHub API (via the `gh` CLI),
  2. picks the newest release that has a matching APK,
  3. range-reads AndroidManifest.xml + resources.arsc (+ the banner/icon image) out of that APK
     without downloading it, and runs `aapt2 dump badging` on them to learn the package name,
     version code, min SDK, TV (leanback) support and native ABIs,
  4. turns the TV banner (or the launcher icon) into a 16:10 tile image,
  5. looks for TV screenshots in the repo's fastlane metadata,
  6. picks the detail-page hero (TV screenshot > landscape repo screenshot), fills the preview shelf with
     landscape repo screenshots when there are no TV screenshots,
     and renders a blurred "ambient" backdrop from the tile that is bundled for every app.

Output goes to app/src/main/assets/{catalog.json,tiles/,ambient/,hero/}.
Usage:  python3 tools/build_catalog.py [app_id ...]
        python3 tools/build_catalog.py --artwork [app_id ...]   # heroes + ambients only
        python3 tools/build_catalog.py --curation               # offline: apply apps.json's texts, featured,
                                                                # picks and collections; drop apps no longer listed
"""
import colorsys, io, json, os, re, subprocess, sys, tempfile, zipfile, datetime, urllib.error, urllib.parse, urllib.request

from PIL import Image, ImageDraw, ImageEnhance, ImageFilter, ImageStat

sys.path.insert(0, os.path.dirname(__file__))
from rangezip import open_remote_zip, UA  # noqa: E402

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
ASSETS = os.path.join(ROOT, "app", "src", "main", "assets")


def find_aapt2():
    """$AAPT2, else the newest build-tools in $ANDROID_HOME (CI runners) or the macOS default SDK."""
    if os.environ.get("AAPT2"):
        return os.environ["AAPT2"]
    import glob
    for sdk in (os.environ.get("ANDROID_HOME"), os.environ.get("ANDROID_SDK_ROOT"), os.path.expanduser("~/Library/Android/sdk")):
        found = glob.glob(os.path.join(sdk or "", "build-tools", "*", "aapt2")) if sdk else []
        if found:
            return max(found, key=lambda p: [int(x) if x.isdigit() else 0 for x in re.split(r"[.-]", p.split("/")[-2])])
    return "aapt2"


AAPT2 = find_aapt2()
TILE_W, TILE_H = 520, 325          # 16:10, drawn at 400x250 design px (crisp when focused at 1.1x)
ABI_TOKENS = [
    ("arm64-v8a", r"arm64[-_]?v8a|arm64v8|aarch64|arm64"),
    ("armeabi-v7a", r"armeabi[-_]?v7a|arm32v7|armv7|(?<!64)[-_]arm(?![0-9a-z])"),
    ("x86_64", r"x86[-_]64|x64"),
    ("x86", r"(?<![_0-9])x86(?![-_]64)"),
]


def gh(path, paginate=False, tries=3):
    """GitHub API via the gh CLI. None on failure; network errors (not 4xx answers) are retried."""
    cmd = ["gh", "api", path] + (["--paginate"] if paginate else [])
    for _ in range(tries):
        try:
            # A stalled TLS handshake otherwise hangs the whole run (it did, and the run never got to save).
            r = subprocess.run(cmd, capture_output=True, text=True, timeout=90)
        except subprocess.TimeoutExpired:
            continue
        if r.returncode == 0:
            return json.loads(r.stdout)
        if re.search(r"HTTP 4\d\d", r.stderr):
            return None
    return None


def abis_from_name(name):
    low = name.lower()
    found = [abi for abi, pat in ABI_TOKENS if re.search(pat, low)]
    return found[:1]  # a split APK names exactly one ABI


def pick_release(app, releases):
    inc = re.compile(app["include"])
    for rel in releases:
        if rel.get("draft"):
            continue
        if rel.get("prerelease") and not app.get("prerelease"):
            continue
        assets = [a for a in rel["assets"] if a["name"].endswith(".apk") and inc.search(a["name"])
                  and not re.search(r"debug|x86", a["name"], re.I)]
        if assets:
            return rel, assets
    return None, []


def clean_notes(body, limit=10):
    lines = []
    for raw in (body or "").replace("\r", "").split("\n"):
        s = raw.strip()
        if not s or s.startswith(("<!--", "|", "```", "---")):
            continue
        s = re.sub(r"!\[[^\]]*\]\([^)]*\)", "", s)            # images
        s = re.sub(r"\[([^\]]+)\]\([^)]*\)", r"\1", s)          # links
        s = re.sub(r"<[^>]+>", "", s)                            # html
        s = re.sub(r"^#+\s*", "", s)
        s = re.sub(r"^[-*+]\s+", "", s)
        s = re.sub(r"(\*\*|__|`)", "", s)
        s = re.sub(r"https?://\S+", "", s).strip()
        if len(s) < 3 or s.lower().startswith(("full changelog", "what's changed", "new contributors")):
            continue
        lines.append(s[:160])
        if len(lines) >= limit:
            break
    return lines


def parse_badging(text):
    info = {}
    m = re.search(r"package: name='([^']+)' versionCode='([^']*)' versionName='([^']*)'", text)
    if m:
        info["packageName"], info["versionCode"], info["versionName"] = m.group(1), int(m.group(2) or 0), m.group(3)
    m = re.search(r"minSdkVersion:'(\d+)'", text)
    info["minSdk"] = int(m.group(1)) if m else 21
    m = re.search(r"^application: label='([^']*)' icon='([^']*)'(?: banner='([^']*)')?", text, re.M)
    if m:
        info["label"], info["icon"], info["banner"] = m.group(1), m.group(2), m.group(3) or ""
    icons = re.findall(r"application-icon-(\d+):'([^']+)'", text)
    info["icons"] = sorted(((int(d), p) for d, p in icons), reverse=True)
    info["tvReady"] = "leanback-launchable-activity" in text
    m = re.search(r"native-code: (.*)", text)
    if m:
        info["nativeCode"] = re.findall(r"'([^']+)'", m.group(1))
    return info


def resource_files(mini):
    """Map resource name -> list of (config, file) from `aapt2 dump resources`."""
    out = subprocess.run([AAPT2, "dump", "resources", mini], capture_output=True, text=True).stdout
    table, by_file, cur = {}, {}, None
    for line in out.splitlines():
        m = re.match(r"\s+resource (0x[0-9a-f]+) (\S+)", line)
        if m:
            cur = (m.group(1), m.group(2))
            table[cur] = []
            continue
        m = re.match(r"\s+\(([^)]*)\) \(file\) (\S+)", line)
        if m and cur:
            table[cur].append((m.group(1), m.group(2)))
            by_file[m.group(2)] = cur
    return table, by_file


DENS = {"ldpi": 120, "mdpi": 160, "tvdpi": 213, "hdpi": 240, "xhdpi": 320, "xxhdpi": 480, "xxxhdpi": 640, "nodpi": 1}


def best_raster(entries):
    best = None
    for cfg, path in entries:
        if not path.lower().endswith((".png", ".webp", ".jpg")):
            continue
        d = max([v for k, v in DENS.items() if k in cfg.split("-")] or [160])
        if best is None or d > best[0]:
            best = (d, path)
    return best[1] if best else None


def adaptive_layers(z, mini_dir, icon_path, table, by_file):
    """Resolve <adaptive-icon> foreground/background to raster files when possible."""
    with zipfile.ZipFile(os.path.join(mini_dir, "x.apk"), "w") as out:
        out.writestr("AndroidManifest.xml", z.read("AndroidManifest.xml"))
        out.writestr("resources.arsc", z.read("resources.arsc"))
        out.writestr(icon_path, z.read(icon_path))
    tree = subprocess.run([AAPT2, "dump", "xmltree", "--file", icon_path, os.path.join(mini_dir, "x.apk")],
                          capture_output=True, text=True).stdout
    layers = {}
    for layer in ("background", "foreground"):
        m = re.search(r"E: " + layer + r".*?\n(?:.*\n)*?\s+A: http://schemas.android.com/apk/res/android:drawable\(0x[0-9a-f]+\)=@(0x[0-9a-f]+)", tree)
        if not m:
            continue
        rid = m.group(1)
        key = next((k for k in table if k[0] == rid), None)
        if key:
            layers[layer] = (key, best_raster(table[key]))
    return layers


def load_img(z, path):
    return Image.open(io.BytesIO(z.read(path))).convert("RGBA")


def dominant(img):
    small = img.convert("RGBA").resize((48, 48))
    px = [p for p in small.getdata() if p[3] > 200]
    if not px:
        return (90, 100, 120)
    q = Image.new("RGB", (len(px), 1))
    q.putdata([p[:3] for p in px])
    pal = q.quantize(colors=5).convert("RGB")
    counts = sorted(pal.getcolors(), reverse=True)
    # prefer the most common colour that is not near-white / near-black
    for _, c in counts:
        if 40 < sum(c) / 3 < 225:
            return c
    return counts[0][1]


def shade(c, f):
    return tuple(max(0, min(255, int(v * f))) for v in c)


def hexc(c):
    return "#%02X%02X%02X" % c[:3]


def edge_color(img):
    w, h = img.size
    strip = img.crop((0, 0, w, max(1, h // 20))).convert("RGB")
    return tuple(int(v) for v in ImageStat.Stat(strip).mean)


def gradient(size, top, bottom):
    w, h = size
    g = Image.new("RGB", (1, h))
    for y in range(h):
        t = y / max(1, h - 1)
        g.putpixel((0, y), tuple(int(top[i] + (bottom[i] - top[i]) * t) for i in range(3)))
    return g.resize((w, h)).convert("RGBA")


def tile_from_banner(img):
    """Fit the 16:9 TV banner to the tile width (never crop its artwork) and extend its own
    top / bottom edge colours into the extra 16:10 height."""
    w, h = img.size
    scale = TILE_W / w
    img = img.resize((TILE_W, round(h * scale)), Image.LANCZOS)
    if img.height >= TILE_H:
        y = (img.height - TILE_H) // 2
        return img.crop((0, y, TILE_W, y + TILE_H))
    top = img.crop((0, 0, TILE_W, 1)).resize((TILE_W, TILE_H))
    bottom = img.crop((0, img.height - 1, TILE_W, img.height)).resize((TILE_W, TILE_H))
    tile = Image.new("RGBA", (TILE_W, TILE_H))
    y = (TILE_H - img.height) // 2
    tile.alpha_composite(top.crop((0, 0, TILE_W, y + 1)), (0, 0))
    tile.alpha_composite(bottom.crop((0, 0, TILE_W, TILE_H - y - img.height + 1)), (0, y + img.height - 1))
    opaque = Image.new("RGBA", img.size, edge_color(img) + (255,))
    opaque.alpha_composite(img)
    tile.alpha_composite(opaque, (0, y))
    return tile


def tile_from_icon(fg, bg_layer=None, adaptive=False):
    base = dominant(bg_layer if bg_layer is not None else fg)
    if bg_layer is not None:
        top, bottom = shade(base, 1.08), shade(base, 0.9)
    else:
        top, bottom = shade(base, 1.12), shade(base, 0.78)
    tile = gradient((TILE_W, TILE_H), top, bottom)
    if adaptive:
        s = int(TILE_H * 1.25)           # 108dp canvas; the 72dp safe zone ends up ~0.83 of tile height
    else:
        s = int(TILE_H * 0.62)
    icon = fg.resize((s, s), Image.LANCZOS)
    shadow = Image.new("RGBA", (TILE_W, TILE_H), (0, 0, 0, 0))
    alpha = icon.split()[3].point(lambda a: int(a * 0.35))
    sh = Image.new("RGBA", icon.size, (0, 0, 0, 255))
    sh.putalpha(alpha)
    ox, oy = (TILE_W - s) // 2, (TILE_H - s) // 2
    shadow.alpha_composite(sh, (ox, oy + 8))
    shadow = shadow.filter(ImageFilter.GaussianBlur(10))
    tile.alpha_composite(shadow)
    tile.alpha_composite(icon, (ox, oy))
    return tile


def avatar_tile(owner):
    url = f"https://github.com/{owner}.png?size=320"
    data = urllib.request.urlopen(urllib.request.Request(url, headers=UA), timeout=60).read()
    av = Image.open(io.BytesIO(data)).convert("RGBA").resize((320, 320))
    mask = Image.new("L", av.size, 0)
    ImageDraw.Draw(mask).rounded_rectangle((0, 0, 319, 319), 72, fill=255)
    av.putalpha(mask)
    return tile_from_icon(av)


def find_screenshots(repo, branch):
    shots = []
    for base in ("fastlane/metadata/android", "metadata"):
        for loc in ("en-US", "zh-CN", "en"):
            path = f"{base}/{loc}/images/tvScreenshots"
            items = gh(f"repos/{repo}/contents/{path}?ref={branch}")
            if isinstance(items, list):
                for it in items:
                    if it["name"].lower().endswith((".png", ".jpg", ".jpeg", ".webp")):
                        shots.append(f"https://cdn.jsdelivr.net/gh/{repo}@{branch}/{it['path']}")
                if shots:
                    return shots[:6]
    return shots


# ---- detail-page artwork -------------------------------------------------------------------------------
# The detail page shows a 1920x760 band (2.53:1) behind the app's title. Each app gets:
#   hero    — a real landscape picture (URL on jsDelivr, or an asset path), chosen here, loaded over the network;
#   ambient — a small blurred colour field made from the app's own tile, bundled, shown underneath at once.
AMBIENT_W, AMBIENT_H = 640, 254      # 1/3 of the band; it is blurred, so upscaling on the TV is invisible
HERO_MIN_W = 960
HERO_ASPECT = (1.55, 2.6)            # 16:9 screenshots .. 2.05:1 Play feature graphics
CACHE = os.path.join(ROOT, "tools", ".cache")
SHOT_DIR = re.compile(r"(^|/)(screenshots?|screens|previews?|images?|img|media|graphics)(/|$)|screenshot|preview", re.I)
SHOT_SKIP = re.compile(
    r"(^|/)(res|mipmap[^/]*|drawable[^/]*|node_modules|third_party|vendor|exoplayer[^/]*|ash|chrome|src/main|"
    r"phoneScreenshots|sevenInchScreenshots|tenInchScreenshots|wearScreenshots)/|"
    r"ic_launcher|icon|logo|badge|qr|appreciate|donat|wechat|alipay|sponsor|phone|mobile|fold|tablet|dualscreen|"
    r"widget|avatar|emoji|favicon|caption_pref|wallpaper|banner|social-preview|comparison|behind-the-scenes|debug|"
    r"(^|/)pad/|qq|group|zfb|wxpay|reward", re.I)
FEATURE = re.compile(r"feature[-_]?graphic|promo[-_]?graphic", re.I)


def repo_images(repo, branch):
    """Image paths in the repo, or None when GitHub can't be reached (callers then keep what they had).
    Listings are cached in tools/.cache/trees, so re-running --artwork needs no API calls; delete to refresh."""
    os.makedirs(os.path.join(CACHE, "trees"), exist_ok=True)
    local = os.path.join(CACHE, "trees", re.sub(r"[^A-Za-z0-9._-]", "_", f"{repo}@{branch}") + ".json")
    if os.path.exists(local):
        return json.load(open(local))
    tree = gh(f"repos/{repo}/git/trees/{branch}?recursive=1")
    if tree is None:
        return None
    paths = [t["path"] for t in tree.get("tree", []) if t["type"] == "blob"
             and t["path"].lower().endswith((".png", ".jpg", ".jpeg", ".webp"))]
    json.dump(paths, open(local, "w"))
    return paths


def shot_candidates(paths):
    """Landscape-screenshot guesses outside tvScreenshots, in the repo's own (natural) order. Play feature graphics
    and TV banners are left out on purpose: they are mostly the app's name in huge type, which would sit right
    behind (and repeat) the detail page title."""
    other = [p for p in paths if SHOT_DIR.search(p) and not SHOT_SKIP.search(p) and not FEATURE.search(p)
             and "tvScreenshots" not in p]
    natural = lambda p: [int(t) if t.isdigit() else t.lower() for t in re.split(r"(\d+)", p)]
    seen, out = set(), []
    for p in sorted(other, key=natural):
        stem = os.path.splitext(p)[0]
        if stem not in seen:              # same picture saved as .png and .webp
            seen.add(stem)
            out.append(p)
    return out[:12]


def hero_rank(path):
    """Prefer TV-looking, then "home" screenshots for the hero."""
    return (not re.search(r"(^|[/_-])tv|android ?tv|leanback", path, re.I),
            not re.search(r"home|main|overview|01|_1\.|-1\.", path, re.I))


def cdn(repo, branch, path):
    return f"https://cdn.jsdelivr.net/gh/{repo}@{branch}/{urllib.parse.quote(path)}"


def fetch_image(app_id, repo, branch, path):
    """Download one repo image (cached under tools/.cache/hero-src) and return it as a PIL image, or None."""
    os.makedirs(os.path.join(CACHE, "hero-src"), exist_ok=True)
    key = re.sub(r"[^A-Za-z0-9._-]", "_", path)[-90:]
    local = os.path.join(CACHE, "hero-src", f"{app_id}--{key}")
    if not os.path.exists(local):
        url = f"https://raw.githubusercontent.com/{repo}/{branch}/{urllib.parse.quote(path)}"
        data = None
        for _ in range(3):
            try:
                data = urllib.request.urlopen(urllib.request.Request(url, headers=UA), timeout=60).read()
                break
            except urllib.error.HTTPError:
                return None
            except Exception:  # noqa: BLE001  (timeouts / resets: try again)
                continue
        if data is None:
            return None
        open(local, "wb").write(data)
    try:
        return Image.open(local).convert("RGB")
    except Exception:  # noqa: BLE001
        return None


def usable_hero(img):
    w, h = img.size
    if w < HERO_MIN_W or not (HERO_ASPECT[0] <= w / h <= HERO_ASPECT[1]):
        return False
    # reject near-blank pictures (placeholder graphics, mostly-white docs images)
    return sum(ImageStat.Stat(img.resize((64, 32))).stddev) / 3 > 18


def pick_artwork(spec, entry):
    """Returns (hero, heroSource, gallery). `gallery` holds every usable landscape repo screenshot (CDN URLs, up to 6)
    for the detail page's preview shelf. `hero` in apps.json overrides the hero: an asset path / URL, or "none"."""
    repo, branch = entry["repo"], entry["defaultBranch"]
    paths = repo_images(repo, branch)
    if paths is None:
        return None
    gallery, thumbs = [], []
    # `skipShots` in apps.json: path fragments of repo pictures that pass the filters but aren't the app's interface
    # (a logo splash, a project cover, a marketing slide, a frame of someone else's video).
    skip = spec.get("skipShots", [])
    # `shots` in apps.json: repo paths of the screenshots to use, in order — for repos that keep them somewhere
    # the guess above doesn't look (e.g. docs/home.jpg).
    picks = [p for p in spec.get("shots", []) if p in paths] or shot_candidates(paths)
    for path in picks:
        if any(s in path for s in skip):
            continue
        img = fetch_image(entry["id"], repo, branch, path)
        if img is None or not usable_hero(img):
            continue
        thumb = img.resize((16, 9)).convert("L").tobytes()
        if any(sum(abs(x - y) for x, y in zip(thumb, t)) < 16 * 9 * 6 for t in thumbs):
            continue                      # the same screen exported twice
        thumbs.append(thumb)
        gallery.append(path)
        if len(gallery) >= 6:
            break
    manual = spec.get("hero")
    if manual == "none":
        hero, source = None, "none"
    elif manual:
        hero, source = manual, "manual"
    else:
        tv = next((p for p in paths if "tvScreenshots" in p), None)
        if tv and (img := fetch_image(entry["id"], repo, branch, tv)) is not None and usable_hero(img):
            hero, source = cdn(repo, branch, tv), "tvScreenshot"
        elif gallery:
            hero, source = cdn(repo, branch, min(gallery, key=hero_rank)), "repo"
        else:
            hero, source = None, ""
    return hero, source, [cdn(repo, branch, p) for p in gallery]


def palette(img, n=4):
    q = img.convert("RGB").resize((64, 40)).quantize(colors=8).convert("RGB")
    cols = [c for _, c in sorted(q.getcolors(), reverse=True)]
    keep = [c for c in cols if 35 < sum(c) / 3 < 235] or cols
    return keep[:n]


def ambient_for(entry):
    """A soft colour field from the app's own artwork. A TV banner is blurred as it is (it is already landscape
    art); an icon tile would blur into a pale blob in the middle, so it becomes a mesh of its colours instead."""
    W, H = AMBIENT_W, AMBIENT_H
    banner = os.path.join(CACHE, f"{entry['id']}-banner.png")
    if entry.get("tileSource") == "banner" and os.path.exists(banner):
        src = Image.open(banner).convert("RGB")
    elif entry.get("tileSource") == "banner":
        src = Image.open(os.path.join(ASSETS, entry["tile"])).convert("RGB")
    else:
        src = None
    if src is not None:
        s = max(W / src.width, H / src.height) * 1.1
        big = src.resize((max(W, int(src.width * s)), max(H, int(src.height * s))), Image.LANCZOS)
        x, y = (big.width - W) // 2, (big.height - H) // 2
        out = big.crop((x, y, x + W, y + H)).filter(ImageFilter.GaussianBlur(26))
    else:
        # icon tile: a soft mesh of its main colour and two hue-shifted neighbours
        c0 = palette(Image.open(os.path.join(ASSETS, entry["tile"])))[0]
        cols = [hue_shift(c0, 28, 1.15), hue_shift(c0, -24, 0.85), shade(c0, 1.25)]
        out = gradient((W, H), shade(c0, 1.05), shade(c0, 0.92)).convert("RGB")
        d = ImageDraw.Draw(out)
        for (cx, cy, r), c in zip([(0.82, 0.2, 0.34), (0.15, 0.1, 0.3), (0.5, 0.95, 0.36)], cols):
            d.ellipse(((cx - r) * W, cy * H - r * W, (cx + r) * W, cy * H + r * W), fill=c)
        out = out.filter(ImageFilter.GaussianBlur(40))
    out = ImageEnhance.Color(out).enhance(1.12)
    # The page is light and its text dark: lift very dark art toward the page colour so text over it stays legible.
    lum = ImageStat.Stat(out.convert("L")).mean[0]
    if lum < 150:
        out = Image.blend(out, Image.new("RGB", out.size, (236, 236, 241)), min(0.55, (150 - lum) / 220))
    return out


def hue_shift(c, deg, light=1.0):
    h, l, sat = colorsys.rgb_to_hls(*(v / 255 for v in c))
    r, g, b = colorsys.hls_to_rgb((h + deg / 360) % 1, max(0, min(1, l * light)), sat)
    return int(r * 255), int(g * 255), int(b * 255)


def add_artwork(spec, entry):
    os.makedirs(os.path.join(ASSETS, "ambient"), exist_ok=True)
    ambient_for(entry).save(os.path.join(ASSETS, "ambient", f"{entry['id']}.jpg"), quality=84)
    entry["ambient"] = f"ambient/{entry['id']}.jpg"
    picked = pick_artwork(spec, entry)
    if picked is None:
        print(f"  !! {entry['id']}: GitHub unreachable, kept its previous hero and screenshots")
        return
    entry["hero"], entry["heroSource"], gallery = picked
    # The preview shelf: official TV screenshots when the repo has them, else its landscape screenshots.
    if entry.get("screenshotSource") == "repo" or not entry.get("screenshots"):
        entry["screenshots"], entry["screenshotSource"] = gallery, ("repo" if gallery else "")
    else:
        entry["screenshotSource"] = "tv"


def probe_apk(app_id, assets, tmpdir):
    """Range-read one of the release's APKs (the armeabi-v7a split, else the universal one) and run aapt2 on its
    manifest. Returns (probe asset, zip, range file, names, lib ABIs, mini APK path, badging info)."""
    probe = (next((a for a in assets if abis_from_name(a["name"]) == ["armeabi-v7a"]), None)
             or next((a for a in assets if not abis_from_name(a["name"])), None) or assets[0])
    z, rf = open_remote_zip(probe["browser_download_url"])
    names = z.namelist()
    lib_abis = sorted({n.split("/")[1] for n in names if n.startswith("lib/") and n.count("/") >= 2})
    mini = os.path.join(tmpdir, f"{app_id}.apk")
    with zipfile.ZipFile(mini, "w") as out:
        out.writestr("AndroidManifest.xml", z.read("AndroidManifest.xml"))
        if "resources.arsc" in names:
            out.writestr("resources.arsc", z.read("resources.arsc"))
    badging = subprocess.run([AAPT2, "dump", "badging", mini], capture_output=True, text=True).stdout
    info = parse_badging(badging)
    if not info["tvReady"]:
        # badging misses LEANBACK_LAUNCHER on activity-aliases and some intent-filter layouts; read the manifest itself.
        tree = subprocess.run([AAPT2, "dump", "xmltree", "--file", "AndroidManifest.xml", mini],
                              capture_output=True, text=True).stdout
        info["tvReady"] = "android.intent.category.LEANBACK_LAUNCHER" in tree
    return probe, z, rf, names, lib_abis, mini, info


def release_entry(rel, assets, probe, lib_abis):
    """The catalog's `release` object. A universal APK's ABIs come from the probed APK's lib/ folders."""
    out_assets = []
    for a in assets:
        abis = abis_from_name(a["name"])
        if not abis:
            abis = [x for x in lib_abis if x in ("armeabi-v7a", "arm64-v8a", "x86", "x86_64")] if (a is probe or len(assets) == 1) else []
        out_assets.append({
            "name": a["name"], "size": a["size"], "url": a["browser_download_url"],
            "sha256": (a.get("digest") or "").replace("sha256:", ""), "abis": abis,
        })
    return {
        "tag": rel["tag_name"], "name": rel.get("name") or rel["tag_name"], "publishedAt": rel["published_at"],
        "prerelease": rel["prerelease"], "url": rel["html_url"], "notes": clean_notes(rel.get("body")),
        "assets": out_assets,
    }


def build_app(app, tmpdir):
    repo = app["repo"]
    meta = gh(f"repos/{repo}")
    releases = gh(f"repos/{repo}/releases?per_page=30") or []
    rel, assets = pick_release(app, releases)
    if not rel:
        print(f"  !! {app['id']}: no matching APK release, skipped")
        return None
    entry = {k: app[k] for k in ("id", "repo", "name", "category", "subtitle", "description", "supports")}
    entry.update({
        "owner": repo.split("/")[0],
        "stars": meta["stargazers_count"], "forks": meta["forks_count"], "openIssues": meta["open_issues_count"],
        "license": (meta.get("license") or {}).get("spdx_id") or "", "language": meta.get("language") or "",
        "pushedAt": meta["pushed_at"], "repoDescription": meta.get("description") or "",
        "homepage": meta.get("homepage") or "", "defaultBranch": meta["default_branch"],
        "releaseCount": len(releases) if len(releases) < 30 else 30,
        "prerelease": bool(app.get("prerelease")),
        "include": app["include"],
    })
    probe, z, rf, names, lib_abis, mini, info = probe_apk(app["id"], assets, tmpdir)
    entry.update({k: info.get(k) for k in ("packageName", "versionCode", "versionName", "minSdk", "tvReady")})
    entry["release"] = release_entry(rel, assets, probe, lib_abis)

    # ---- tile art: "banner" in apps.json (new artwork not in a release yet) > TV banner > adaptive icon layers
    #      > legacy icon > owner avatar
    tile, source = None, ""
    try:
        if app.get("banner"):
            raw = Image.open(os.path.join(ROOT, app["banner"])).convert("RGBA")
            os.makedirs(os.path.join(ROOT, "tools", ".cache"), exist_ok=True)
            raw.save(os.path.join(ROOT, "tools", ".cache", f"{app['id']}-banner.png"))
            tile, source = tile_from_banner(raw), "banner"
        if tile is None and info.get("banner") and info["banner"].lower().endswith((".png", ".webp", ".jpg")):
            raw = load_img(z, info["banner"])
            os.makedirs(os.path.join(ROOT, "tools", ".cache"), exist_ok=True)
            raw.save(os.path.join(ROOT, "tools", ".cache", f"{app['id']}-banner.png"))
            tile, source = tile_from_banner(raw), "banner"
        if tile is None and "resources.arsc" in names:
            table, by_file = resource_files(mini)
            icon_path = info.get("icon") or ""
            if icon_path.endswith(".xml"):
                layers = adaptive_layers(z, tmpdir, icon_path, table, by_file)
                fg = layers.get("foreground", (None, None))[1]
                bgp = layers.get("background", (None, None))[1]
                if fg:
                    tile = tile_from_icon(load_img(z, fg), load_img(z, bgp) if bgp else None, adaptive=True)
                    source = "adaptive"
            if tile is None:
                raster = next((p for _, p in info.get("icons", []) if p.lower().endswith((".png", ".webp"))), None)
                if raster is None and icon_path in by_file:
                    raster = best_raster(table[by_file[icon_path]])
                if raster:
                    tile, source = tile_from_icon(load_img(z, raster)), "icon"
    except Exception as e:  # noqa: BLE001
        print(f"  .. {app['id']}: icon extraction failed: {e}")
    if tile is None:
        tile, source = avatar_tile(entry["owner"]), "avatar"
    os.makedirs(os.path.join(ASSETS, "tiles"), exist_ok=True)
    tile.convert("RGB").save(os.path.join(ASSETS, "tiles", f"{app['id']}.jpg"), quality=90)
    c = dominant(tile)
    entry.update({"tile": f"tiles/{app['id']}.jpg", "tileSource": source,
                  "color": hexc(shade(c, 1.0)), "colorDark": hexc(shade(c, 0.45))})
    entry["screenshots"] = find_screenshots(repo, meta["default_branch"])
    add_artwork(app, entry)
    print(f"  ok {app['id']:13} {entry['packageName']} v{entry['versionName']} ({entry['versionCode']}) "
          f"tv={entry['tvReady']} abis={lib_abis} tile={source} shots={len(entry['screenshots'])} "
          f"hero={entry['heroSource'] or '-'} "
          f"rangeReqs={rf.requests}")
    return entry


def retile_from_cache():
    """Re-render banner tiles from tools/.cache without touching the network."""
    import glob
    for f in glob.glob(os.path.join(ROOT, "tools", ".cache", "*-banner.png")):
        app_id = os.path.basename(f)[:-len("-banner.png")]
        tile_from_banner(Image.open(f).convert("RGBA")).convert("RGB").save(
            os.path.join(ASSETS, "tiles", f"{app_id}.jpg"), quality=90)
        print("retiled", app_id)


def save_catalog(catalog, path):
    """Write catalog.json atomically: an interrupted run leaves the previous file whole, never half of one."""
    tmp = path + ".tmp"
    with open(tmp, "w") as f:
        json.dump(catalog, f, ensure_ascii=False, indent=1)
    os.replace(tmp, path)


def check_catalog(catalog):
    """Every GitHub app must point at its bundled ambient backdrop. A run that dies after rendering the images but before
    saving leaves exactly this behind (the files exist, the catalog doesn't name them), so say so loudly."""
    missing = [a["id"] for a in catalog["apps"]
               if a.get("source", "github") == "github"
               and (not a.get("ambient") or not os.path.exists(os.path.join(ASSETS, a["ambient"])))]
    if missing:
        print(f"!! {len(missing)} apps have no ambient backdrop in catalog.json: {' '.join(missing)}")
        print("   run: python3 tools/build_catalog.py --artwork " + " ".join(missing))


def _github_sub_category(e, col_ids):
    """Map an existing GitHub app into the unified 2-level subCategory taxonomy."""
    cat = e.get("category", "tool")
    aid = e.get("id", "")
    if cat == "launcher" or cat == "screensaver":
        return "launcher_screen"
    if cat == "game":
        if aid in ("moonlight", "artemis", "xstreaming"):
            return "cloud_stream"
        if aid in ("lemuroid", "flycast", "azahar"):
            return "emulator"
        return "casual_board"
    if cat == "video":
        if "music" in col_ids or aid in ("md3music", "ultimatefm", "massdroid", "ghosten", "nightjar", "nori"):
            return "music_ktv"
        if "hometheater" in col_ids or aid in ("jellyfin", "wholphin", "streamyfin", "moonfin", "litefin", "jellybox", "chaichaiemby", "nova", "mpv", "justplayer", "mzdkplayer", "enji", "wuplay", "anantplay"):
            return "theater_player"
        return "clean_client"
    if cat == "tool":
        if aid in ("localsend", "leancast", "casthub", "castbay", "miracast"):
            return "cast_transfer"
        if aid in ("immichtv", "aves"):
            return "cloud_nas"
        if aid in ("tvbro", "leankeyboard", "matvt", "keymapper"):
            return "input_office"
        if aid in ("studyontv", "growquiz"):
            return "k12_study"
        return "system_net"
    return "system_net"


def enrich_github_entry(e, spec, col_map, make_pinyin):
    """Populate unified dual-source metadata on a GitHub curated entry."""
    aid = e["id"]
    col_ids = col_map.get(aid, set())
    sub = _github_sub_category(e, col_ids)
    # Move pure study GitHub apps into family -> k12_study while preserving GitHub星选 membership
    if sub == "k12_study":
        e["category"] = "family"
    e["source"] = "github"
    e["subCategory"] = sub
    tags = ["opensource"]
    if "noads" in col_ids:
        tags.append("noads")
    if sub in ("theater_player", "cloud_nas"):
        tags.append("nas")
    if "gamepad" in (e.get("supports") or []):
        tags.append("gamepad")
    e["tags"] = sorted(set(tags))
    e["pinyin"] = make_pinyin(f"{e.get('name', '')} {e.get('subtitle', '')[:12]}")
    featured_ids = {f["app"] for f in spec.get("featured", [])}
    pick_ids = set(spec.get("picks", []))
    stars = int(e.get("stars") or 0)
    e["tier"] = 0 if (aid in featured_ids or aid in pick_ids or stars >= 2000) else 1
    # Map GitHub stars smoothly onto the 0..10000 unified popularity scale
    import math
    e["popularity"] = int(min(9800, 1200 + math.log10(max(10, stars)) * 1800 + (800 if e["tier"] == 0 else 0)))
    return e


def merge_znds_and_collections(gh_apps, spec):
    """Merge optional local external catalog (if present) and append curated collections."""
    try:
        from sync_znds import make_pinyin_index
    except ImportError:
        def make_pinyin_index(name: str, app_id: str = "") -> str:
            return f"{name} {app_id}".strip().lower()

    col_map = {}
    for c in spec.get("collections", []):
        for aid in c.get("apps", []):
            col_map.setdefault(aid, set()).add(c["id"])

    apps = [enrich_github_entry(dict(a), spec, col_map, make_pinyin_index) for a in gh_apps]
    # Rewrite mirrored GitHub APK URLs.
    # Default keeps https://store.tvbee.net so legacy clients (<= v1.5.0) preserve 3-domain failover;
    # modern clients (>= v1.6.0) transparently route managed /apks/ paths to dl.tvbcdn.im/store -> dl.tvbcdn.com/store.
    # Set STORE_APK_DL_BASE=https://dl.tvbcdn.im/store once legacy client share drops below 5%.
    apk_dl_base = os.environ.get("STORE_APK_DL_BASE", "https://store.tvbee.net").rstrip("/")
    mirror_manifest_path = os.path.join(os.path.dirname(__file__), "server_apks_manifest.json")
    if os.path.exists(mirror_manifest_path):
        mirrored = {
            (m["appId"], m["name"]): m
            for m in json.load(open(mirror_manifest_path))
            if m.get("ok") and m.get("rel")
        }
        rewritten = 0
        for a in apps:
            rel = a.get("release") or {}
            new_assets = []
            for asset in rel.get("assets", []):
                m = mirrored.get((a["id"], asset["name"]))
                if m:
                    asset = dict(asset)
                    asset["url"] = apk_dl_base + "/" + m["rel"].lstrip("/")
                    asset["size"] = m["size"]
                    if m.get("sha256"):
                        asset["sha256"] = m["sha256"]
                    rewritten += 1
                new_assets.append(asset)
            a["release"] = {**rel, "assets": new_assets}
        print(f"rewrote {rewritten} GitHub APK URLs to {apk_dl_base}/apks/")
    existing_ids = {a["id"] for a in apps}
    existing_pkgs = {a.get("packageName") for a in apps if a.get("packageName")}

    znds_path = os.path.join(os.path.dirname(__file__), "znds_apps.json")
    cdn_tiles_dir = os.path.join(ROOT, "catalog", "tiles")
    znds_apps = []
    if os.path.exists(znds_path):
        raw_znds = json.load(open(znds_path)).get("apps", [])
        for z in raw_znds:
            if z["id"] in existing_ids:
                continue
            if z.get("packageName") and z["packageName"] in existing_pkgs:
                continue
            z = dict(z)
            # If a redesigned 16:10 CDN tile exists in catalog/tiles/<id>.jpg, point to it for on-demand CDN loading
            if os.path.exists(os.path.join(cdn_tiles_dir, f"{z['id']}.jpg")):
                z["tile"] = f"tiles/{z['id']}.jpg?v=2"
                z["tileSource"] = "cdn_banner"
            if os.path.exists(os.path.join(ROOT, "catalog", "hero", f"{z['id']}.jpg")):
                z["hero"] = f"hero/{z['id']}.jpg"
            znds_apps.append(z)
            existing_ids.add(z["id"])
            if z.get("packageName"):
                existing_pkgs.add(z["packageName"])
    apps.extend(znds_apps)
    ids = {a["id"] for a in apps}

    # Build mainstream living-room collections led by network-collected apps when ZNDS catalog is present;
    # GitHub open-source apps stay focused in the dedicated "GitHub星选" tab and Home spotlight shelf.
    if znds_apps:
        mainstream_collections = [
            {
                "id": "musthave",
                "title": "新电视装机必备",
                "subtitle": "主流影视、投屏、网盘与顺手工具一次配齐",
                "colors": ["#2F80ED", "#1B4DB1"],
                "apps": ["znds_2324", "znds_1220", "znds_1420", "znds_1613", "znds_6289", "znds_7098", "znds_7493", "znds_1020", "znds_7754", "znds_9045", "znds_1724", "znds_92"],
            },
            {
                "id": "music_ktv",
                "title": "客厅听歌与 K 歌",
                "subtitle": "无损曲库、歌词屏保与家庭 KTV 麦克风欢唱",
                "colors": ["#D91E48", "#881337"],
                "apps": ["znds_8338", "znds_395", "znds_5692", "znds_6751", "znds_7496", "znds_2424"],
            },
            {
                "id": "nascloud",
                "title": "NAS 与网盘全家桶",
                "subtitle": "私有云、主流网盘与大屏海报墙一站装齐",
                "colors": ["#0EA5A4", "#0F5E6E"],
                "apps": ["znds_9045", "znds_7567", "znds_8911", "znds_8152", "znds_7754", "znds_8453", "znds_8536", "znds_864", "znds_8870", "znds_9090"],
            },
            {
                "id": "cloudgame",
                "title": "客厅游戏与云玩",
                "subtitle": "云端 3A 大作、体感运动与休闲棋牌接上手柄就能玩",
                "colors": ["#2B3F8C", "#5B7BE0"],
                "apps": ["znds_7680", "znds_7409", "znds_5561", "znds_8401", "znds_9324", "znds_462", "znds_7925", "znds_3192", "znds_7958"],
            },
            {
                "id": "kidsbest",
                "title": "严选少儿启蒙",
                "subtitle": "从百款教育应用里挑出好口碑识字与同步课",
                "colors": ["#F59E0B", "#D9480F"],
                "apps": ["znds_7690", "znds_2687", "znds_4190", "znds_9183", "znds_9195", "znds_6682", "znds_5198", "znds_9080", "znds_6512", "znds_8417", "znds_5119", "znds_7938"],
            },
            {
                "id": "parents",
                "title": "爸妈客厅角",
                "subtitle": "戏曲、广场舞与居家瑜伽，全家一起动起来",
                "colors": ["#1D6B45", "#0E4A2F"],
                "apps": ["znds_6694", "znds_8813", "znds_4850", "znds_1117", "znds_5831", "znds_3888", "znds_8411", "znds_6016", "znds_1426"],
            },
        ]
        collections = []
        for c in mainstream_collections:
            members = [a for a in c["apps"] if a in ids]
            if members:
                collections.append({**c, "apps": members})
    else:
        collections = [
            {**c, "apps": [a for a in c["apps"] if a in ids]}
            for c in spec.get("collections", [])
            if any(a in ids for a in c["apps"])
        ]

    return apps, ids, collections


class build_lock:
    """One build at a time: two runs each read catalog.json, change it and write it back, and the later write
    silently drops the earlier run's work."""
    def __enter__(self):
        import fcntl
        os.makedirs(CACHE, exist_ok=True)
        self.f = open(os.path.join(CACHE, "build.lock"), "w")
        try:
            fcntl.flock(self.f, fcntl.LOCK_EX | fcntl.LOCK_NB)
        except BlockingIOError:
            sys.exit("another build_catalog.py run is in progress (tools/.cache/build.lock); wait for it to finish")
        return self

    def __exit__(self, *exc):
        self.f.close()


TEXT_KEYS = ("name", "category", "subtitle", "description", "supports")


def apply_curation():
    """Offline: bring the bundled catalog in line with apps.json's curation without touching GitHub. Texts and the
    home-page arrangement come from apps.json; apps no longer listed are dropped (with their tile / backdrop / hero
    images); apps listed but never built are reported (build them with `build_catalog.py <id>`)."""
    spec = json.load(open(os.path.join(os.path.dirname(__file__), "apps.json")))
    out_path = os.path.join(ASSETS, "catalog.json")
    cat = json.load(open(out_path))
    built = {a["id"]: a for a in cat["apps"] if a.get("source", "github") == "github"}
    gh_apps, unbuilt = [], []
    for app in spec["apps"]:
        e = built.get(app["id"])
        if not e:
            unbuilt.append(app["id"])
            continue
        e.update({k: app[k] for k in TEXT_KEYS if k in app})
        gh_apps.append(e)
    gh_ids = {a["id"] for a in gh_apps}
    dropped = sorted(set(built) - gh_ids)
    # Sweep every image whose GitHub app is no longer listed.
    for folder in ("tiles", "ambient", "hero"):
        d = os.path.join(ASSETS, folder)
        for name in (os.listdir(d) if os.path.isdir(d) else []):
            if name.endswith(".jpg") and name[:-4] not in gh_ids:
                os.remove(os.path.join(d, name))
    apps, ids, collections = merge_znds_and_collections(gh_apps, spec)
    cat.update({
        "generatedAt": datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
        "apps": apps,
        "featured": [f for f in spec["featured"] if f["app"] in ids],
        "picks": [p for p in spec["picks"] if p in ids],
        "collections": collections,
    })
    save_catalog(cat, out_path)
    check_catalog(cat)
    znds_count = len(apps) - len(gh_apps)
    print(f"curation applied: {len(apps)} apps (GitHub={len(gh_apps)}, ZNDS={znds_count}, collections={len(collections)})"
          + (f", dropped {' '.join(dropped)}" if dropped else "")
          + (f"; NOT BUILT (run build_catalog.py {' '.join(unbuilt)}): {' '.join(unbuilt)}" if unbuilt else ""))
    return 1 if unbuilt else 0


def rebuild_artwork(only):
    """Re-pick heroes and re-render ambients for the bundled catalog, without reading any APK."""
    spec = {a["id"]: a for a in json.load(open(os.path.join(os.path.dirname(__file__), "apps.json")))["apps"]}
    out_path = os.path.join(ASSETS, "catalog.json")
    catalog = json.load(open(out_path))
    for e in catalog["apps"]:
        if only and e["id"] not in only:
            continue
        add_artwork(spec.get(e["id"], {}), e)
        print(f"  {e['id']:13} hero={e.get('heroSource') or '-':13} "
              f"shots={len(e['screenshots'])}({e.get('screenshotSource') or '-'}) {e.get('hero') or ''}")
        # Saved after every app, not once at the end: a run that is stopped or crashes halfway (GitHub timing out,
        # a closed terminal) keeps what it has done instead of losing all of it.
        save_catalog(catalog, out_path)
    check_catalog(catalog)


def main():
    if sys.argv[1:] == ["--retile"]:
        return retile_from_cache()
    if sys.argv[1:2] == ["--artwork"]:
        return rebuild_artwork(set(sys.argv[2:]))
    if sys.argv[1:] == ["--curation"]:
        sys.exit(apply_curation())
    spec = json.load(open(os.path.join(os.path.dirname(__file__), "apps.json")))
    only = set(sys.argv[1:])
    out_path = os.path.join(ASSETS, "catalog.json")
    old = {}
    if only and os.path.exists(out_path):
        old = {a["id"]: a for a in json.load(open(out_path))["apps"]}
    apps = []
    with tempfile.TemporaryDirectory() as tmp:
        for app in spec["apps"]:
            if only and app["id"] not in only:
                if app["id"] in old:
                    apps.append(old[app["id"]])
                continue
            print(f"- {app['id']} ({app['repo']})")
            try:
                e = build_app(app, tmp)
            except Exception as ex:  # noqa: BLE001
                print(f"  !! {app['id']} failed: {ex}")
                e = old.get(app["id"])
            if e:
                apps.append(e)
    apps, ids, collections = merge_znds_and_collections(apps, spec)
    catalog = {
        "generatedAt": datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
        "apps": apps,
        "featured": [f for f in spec["featured"] if f["app"] in ids],
        "picks": [p for p in spec["picks"] if p in ids],
        "collections": collections,
    }
    os.makedirs(ASSETS, exist_ok=True)
    save_catalog(catalog, out_path)
    check_catalog(catalog)
    print(f"wrote {out_path}: {len(apps)} apps")


if __name__ == "__main__":
    with build_lock():
        main()
