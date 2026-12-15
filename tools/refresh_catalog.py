#!/usr/bin/env python3
"""Refresh the live numbers of a published catalog: stars / forks / issues / last push, and each app's newest release.

Run daily by .github/workflows/refresh-catalog.yml on catalog/catalog.json, so TVs get fresh numbers from jsDelivr
and never need the GitHub API themselves (60 calls/hour per IP, and a full refresh of 80 apps takes 160).

Curation (the app list, texts, artwork, collections) is left alone: that is tools/build_catalog.py +
tools/publish_catalog.sh. For a new release the APK's manifest is range-read with aapt2 (as build_catalog.py does)
to learn its versionCode; when that fails, `codeTag` keeps naming the release the versionCode belongs to, and the
TV learns the new code once it downloads the APK.

Usage:  python3 tools/refresh_catalog.py [catalog/catalog.json]
Needs:  gh (logged in, or GH_TOKEN set), Pillow (imported by build_catalog), aapt2 ($AAPT2 / $ANDROID_HOME),
        the catalog signing key (tools/sign_json.py: $CATALOG_SIGNING_KEY or ~/.xingxuan/catalog-signing.pem).
"""
import datetime, json, os, sys, tempfile

sys.path.insert(0, os.path.dirname(__file__))
from build_catalog import ROOT, gh, pick_release, probe_apk, release_entry, abis_from_name  # noqa: E402
import sign_json  # noqa: E402

KEEPALIVE = datetime.timedelta(hours=36)   # rewrite an unchanged catalog this often, so generatedAt stays recent


def now():
    return datetime.datetime.now(datetime.timezone.utc)


def parse_time(s):
    try:
        return datetime.datetime.strptime(s, "%Y-%m-%dT%H:%M:%SZ").replace(tzinfo=datetime.timezone.utc)
    except (TypeError, ValueError):
        return None


def refresh_app(e, tmp):
    """Update entry [e] in place. Returns a short note of what changed (or "")."""
    notes = []
    meta = gh(f"repos/{e['repo']}")
    if meta:
        for key, src in (("stars", "stargazers_count"), ("forks", "forks_count"), ("openIssues", "open_issues_count"),
                         ("pushedAt", "pushed_at")):
            if meta.get(src) is not None:
                e[key] = meta[src]
    releases = gh(f"repos/{e['repo']}/releases?per_page=30")
    if not releases:
        return "" if meta else "GitHub 无响应"
    e["releaseCount"] = min(len(releases), 30)
    rel, assets = pick_release({"include": e.get("include", r"\.apk$"), "prerelease": e.get("prerelease")}, releases)
    old = e["release"]
    if not rel or rel["tag_name"] == old["tag"] or rel["published_at"] < old.get("publishedAt", ""):
        return ""
    code_tag = e.get("codeTag") or old["tag"]
    try:
        probe, _, _, _, lib_abis, _, info = probe_apk(e["id"], assets, tmp)
        if info.get("packageName") != e.get("packageName"):
            raise ValueError(f"包名变成了 {info.get('packageName')}")
        e.update({k: info[k] for k in ("versionCode", "versionName", "minSdk", "tvReady") if info.get(k) is not None})
        e["release"] = release_entry(rel, assets, probe, lib_abis)
        e.pop("codeTag", None)
        notes.append(f"{old['tag']} → {rel['tag_name']}（versionCode {e['versionCode']}）")
    except Exception as ex:  # noqa: BLE001
        # Same as the TV's own refresh: take the release, keep versionCode tied to the release it came from.
        e["release"] = release_entry(rel, assets, None, [])
        universal = next((a["abis"] for a in old["assets"] if not abis_from_name(a["name"]) and a.get("abis")), None)
        for a in e["release"]["assets"]:
            if not a["abis"] and universal:
                a["abis"] = universal
        e["codeTag"] = code_tag
        notes.append(f"{old['tag']} → {rel['tag_name']}（没读到 versionCode：{ex}）")
    return "；".join(notes)


def main():
    path = os.path.join(ROOT, sys.argv[1] if len(sys.argv) > 1 else "catalog/catalog.json")
    published = os.path.relpath(path, ROOT).startswith("catalog" + os.sep)
    if published and not sign_json.have_key():
        sys.exit("没有目录签名密钥（CATALOG_SIGNING_KEY / ~/.xingxuan/catalog-signing.pem）：电视不认没签名的目录")
    text = sign_json.unsigned(open(path, "rb").read()).decode()
    catalog = json.loads(text)
    before = json.dumps(catalog["apps"], sort_keys=True)
    failed = 0
    with tempfile.TemporaryDirectory() as tmp:
        for e in catalog["apps"]:
            if e.get("source", "github") != "github" or not e.get("repo"):
                continue
            try:
                note = refresh_app(e, tmp)
            except Exception as ex:  # noqa: BLE001
                note = f"失败：{ex}"
            if note:
                print(f"  {e['id']:14} {note}")
                failed += note.startswith(("失败", "GitHub 无响应"))
    if failed > len(catalog["apps"]) // 2:
        sys.exit(f"{failed} 款应用没刷新成功，GitHub 可能出了问题；目录保持不变")
    changed = json.dumps(catalog["apps"], sort_keys=True) != before
    age = now() - (parse_time(catalog.get("generatedAt")) or datetime.datetime.min.replace(tzinfo=datetime.timezone.utc))
    if not changed and age < KEEPALIVE:
        print("没有变化")
        return
    catalog["generatedAt"] = now().strftime("%Y-%m-%dT%H:%M:%SZ")
    tmp_path = path + ".tmp"
    with open(tmp_path, "w") as f:
        if "\n" in text[:200]:
            json.dump(catalog, f, ensure_ascii=False, indent=1)
        else:  # the published copy is compact (tools/publish_catalog.sh)
            json.dump(catalog, f, ensure_ascii=False, separators=(",", ":"))
    os.replace(tmp_path, path)
    if published:
        sign_json.sign_file(path)
    print(f"已更新 {os.path.relpath(path, ROOT)}（{'数据有变化' if changed else '数据没变，只刷新时间'}）")


if __name__ == "__main__":
    main()
