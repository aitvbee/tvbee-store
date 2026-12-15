#!/usr/bin/env python3
"""Keep the app / collection counts in README.md in step with the bundled catalog (run by tools/publish_catalog.sh)."""
import json, os, re

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
d = json.load(open(os.path.join(ROOT, "app/src/main/assets/catalog.json")))
n, c = len(d["apps"]), len(d.get("collections", []))
path = os.path.join(ROOT, "README.md")
s = t = open(path).read()
s = re.sub(r'alt="\d+ 款精选应用"', f'alt="{n} 款精选应用"', s)
s = re.sub(r"(%E7%B2%BE%E9%80%89%E5%BA%94%E7%94%A8-)\d+(%20%E6%AC%BE)", rf"\g<1>{n}\g<2>", s)
s = re.sub(r"\*\*\d+ 款精挑细选\*\*", f"**{n} 款精挑细选**", s)
s = re.sub(r"\d+ 个专题合集", f"{c} 个专题合集", s)
if s != t:
    open(path, "w").write(s)
    print(f"README：{n} 款应用，{c} 个专题")
