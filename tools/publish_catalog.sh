#!/bin/bash
# 发布精选目录：把 tools/apps.json 生成的目录推到 GitHub 仓库的 catalog/ 目录，电视上的星选 TV 下次启动就会用上，不用发新版 APK。
#
#   tools/publish_catalog.sh                  # 先全量重建目录（python3 tools/build_catalog.py），再发布
#   tools/publish_catalog.sh moonlight nova   # 只重建这几款应用，再发布
#   tools/publish_catalog.sh --no-build       # 不联网重建，只把 apps.json 的文案和编排应用到现有目录后发布（日常运营用这个）
#   MIN_APP_VERSION=7 tools/publish_catalog.sh --no-build   # 只给 versionCode ≥ 7 的星选 TV 用（目录用了新功能时）
#
# 需要：项目目录是 aitvbee/tvbee-store 的 git 仓库（origin 指向它），gh 里登录了 aitvbee（tools/owner.sh：只以它的身份提交和推送）。
# 电视按这个顺序读：jsDelivr（cdn.jsdelivr.net/gh/…@main/catalog/catalog.json）→ ghfast.top 镜像的 raw.githubusercontent
# → 上次成功的缓存 → APK 里打包的目录。脚本推送后会请求 jsDelivr 刷新缓存（它按分支缓存最多 12 小时）。
set -euo pipefail
cd "$(dirname "$0")/.."

REPO=aitvbee/tvbee-store
ASSETS=app/src/main/assets
CODE=$(sed -nE 's/^ *versionCode = ([0-9]+)/\1/p' app/build.gradle.kts)
MIN_APP_VERSION=${MIN_APP_VERSION:-5}   # 5 = 第一个会读远程目录的版本（0.3.0）

python3 -c 'import sys; sys.path.insert(0, "tools"); import sign_json; sys.exit(0 if sign_json.have_key() else 1)' \
  || { echo "没有目录签名密钥 ~/.xingxuan/catalog-signing.pem：电视只认签过名的目录"; exit 1; }
git rev-parse --is-inside-work-tree >/dev/null 2>&1 || { echo "这里还不是 git 仓库：先 git init 并把 origin 设成 https://github.com/$REPO"; exit 1; }
git remote get-url origin 2>/dev/null | grep -q "$REPO" || { echo "origin 不是 $REPO（当前：$(git remote get-url origin 2>/dev/null || echo 无)）"; exit 1; }
source tools/owner.sh && owner_setup   # 铁律：只以 aitvbee 的身份提交和推送（build_catalog 的 gh 调用也用它）
# 先拿到线上最新的 catalog/（GitHub Actions 每天会刷新它），下面合并时以它的实时数据为准
git pull -q --rebase --autostash origin main
python3 tools/sync_live.py   # 线上目录的 Star 数和新版本同步回本地，发布时不会被旧数据覆盖

if [[ ${1:-} == --no-build ]]; then shift; else python3 tools/build_catalog.py "$@"; fi
# apps.json 里的文案、轮播、精选、专题、删掉的应用，都在这一步落到打包的目录上（不联网）
python3 tools/build_catalog.py --curation
(( MIN_APP_VERSION <= CODE )) || echo "提示：MIN_APP_VERSION=$MIN_APP_VERSION 高于当前 versionCode $CODE，现在装着的版本都会忽略这份目录。"

# catalog/ = 生成的目录 + 打包的 GitHub 磁贴 + CDN 按需加载的 16:10 品牌磁贴（不删已生成的 znds_*.jpg）
mkdir -p catalog/tiles catalog/ambient catalog/hero
cp -f "$ASSETS/tiles/"*.jpg catalog/tiles/ 2>/dev/null || true
cp -f "$ASSETS/ambient/"*.jpg catalog/ambient/ 2>/dev/null || true
cp -f "$ASSETS/hero/"*.jpg catalog/hero/ 2>/dev/null || true
python3 - "$ASSETS/catalog.json" catalog/catalog.json "$MIN_APP_VERSION" <<'EOF'
import json, sys
src, dst, min_app = sys.argv[1], sys.argv[2], int(sys.argv[3])
d = json.load(open(src))
d = {"schemaVersion": 1, "minAppVersion": min_app, **{k: v for k, v in d.items() if k not in ("schemaVersion", "minAppVersion")}}
ids = {a["id"] for a in d["apps"]}
missing = [x for x in d.get("picks", []) + [f["app"] for f in d.get("featured", [])] if x not in ids]
if missing: print("提示：picks / featured 里有不存在的应用，电视会跳过：", ", ".join(sorted(set(missing))))
json.dump(d, open(dst, "w"), ensure_ascii=False, separators=(",", ":"))
print(f"目录：{len(d['apps'])} 款应用，{len(d.get('collections', []))} 个专题，minAppVersion={min_app}")
EOF
python3 tools/sign_json.py catalog/catalog.json   # 电视只认签过名的目录（SignedJson.kt）
python3 tools/readme_counts.py                     # README 里的应用数、专题数跟着目录走

# 精选清单、打包的目录（下个 APK 带的那份）和手工配的磁贴图随目录一起提交，保持一致
git add -A catalog "$ASSETS" tools/apps.json tools/brand/apps README.md
if git diff --cached --quiet -- catalog "$ASSETS" tools/apps.json tools/brand/apps README.md; then echo "目录没有变化，无需发布"; exit 0; fi
CHANGED=$(git diff --cached --name-only -- catalog)
git commit -q -m "catalog: $(date '+%Y-%m-%d %H:%M') 更新精选目录" -- catalog "$ASSETS" tools/apps.json tools/brand/apps README.md
# GitHub Actions 每天会推送刷新后的 catalog.json（.github/workflows/refresh-catalog.yml）：先合并，冲突时以这次发布的为准
git pull -q --rebase --autostash -X theirs origin main
git push -q origin HEAD:main
echo "已推送：$(echo "$CHANGED" | wc -l | tr -d ' ') 个文件"

# jsDelivr 按分支缓存：逐个请求刷新改过的文件（catalog.json 最重要，放最后保证图片先就位）
for f in $(echo "$CHANGED" | grep -v '^catalog/catalog.json$') catalog/catalog.json; do
  curl -fsS -o /dev/null "https://purge.jsdelivr.net/gh/$REPO@main/$f" || echo "刷新 jsDelivr 缓存失败：$f（最多 12 小时后自动生效）"
done
echo "完成：电视上的星选 TV 下次启动会读到新目录"
echo "核对：https://cdn.jsdelivr.net/gh/$REPO@main/catalog/catalog.json"
