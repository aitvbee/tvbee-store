#!/usr/bin/env python3
"""Bring the published catalog's live data back into the bundled one, before curating or publishing.

GitHub Actions refreshes catalog/catalog.json every day (stars, forks, issues, last push, newest releases); the
bundled app/src/main/assets/catalog.json, which tools/publish_catalog.sh publishes from, is not. Publishing it as is
would roll those numbers back, so tools/publish_catalog.sh runs this first (after pulling): per app, whichever side
has the newer release wins, and the counts come from the published side when it was generated later.
Apps that are new, or now point at another repo / APK pattern, keep the local data.

Usage:  python3 tools/sync_live.py [published=catalog/catalog.json] [bundled=app/src/main/assets/catalog.json]
"""
import json, os, sys

sys.path.insert(0, os.path.dirname(__file__))
import sign_json  # noqa: E402

ROOT = os.path.abspath(os.path.join(os.path.dirname(__file__), ".."))
RELEASE_KEYS = ("release", "versionCode", "versionName", "minSdk", "tvReady")
COUNT_KEYS = ("stars", "forks", "openIssues", "pushedAt", "releaseCount")


def main():
    pub = os.path.join(ROOT, sys.argv[1] if len(sys.argv) > 1 else "catalog/catalog.json")
    dst = os.path.join(ROOT, sys.argv[2] if len(sys.argv) > 2 else "app/src/main/assets/catalog.json")
    if not os.path.exists(pub):
        print("还没有发布过目录，跳过同步")
        return
    prev = json.loads(sign_json.unsigned(open(pub, "rb").read()))
    d = json.load(open(dst))
    old = {a["id"]: a for a in prev["apps"]}
    newer_counts = prev.get("generatedAt", "") > d.get("generatedAt", "")
    releases = counts = 0
    for a in d["apps"]:
        p = old.get(a["id"])
        if not p or p.get("repo") != a.get("repo") or p.get("include") != a.get("include"):
            continue
        if p["release"].get("publishedAt", "") > a["release"].get("publishedAt", ""):
            for k in RELEASE_KEYS:
                if k in p:
                    a[k] = p[k]
            if "codeTag" in p:
                a["codeTag"] = p["codeTag"]
            else:
                a.pop("codeTag", None)
            releases += 1
        if newer_counts and any(a.get(k) != p.get(k) for k in COUNT_KEYS if k in p):
            for k in COUNT_KEYS:
                if k in p:
                    a[k] = p[k]
            counts += 1
    if newer_counts:
        d["generatedAt"] = prev["generatedAt"]
    if releases or counts or newer_counts:
        json.dump(d, open(dst, "w"), ensure_ascii=False, indent=1)
    print(f"同步线上实时数据：{releases} 款用了线上更新的版本，{counts} 款更新了 Star 等计数")


if __name__ == "__main__":
    main()
