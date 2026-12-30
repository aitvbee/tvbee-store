#!/bin/bash
# 发布星选 TV 新版本：改版本号 → 打 release 包 → 在 GitHub 上创建 Release（已安装的星选 TV 会据此自更新）。
#
#   tools/release.sh 0.3.0                 # 发布说明用最近的改动摘要，可在 GitHub 上再改
#   tools/release.sh 0.3.0 notes.md        # 用文件里的内容做发布说明（显示在电视上的更新卡片里，前两行最重要）
#   tools/release.sh 0.3.0 --dry-run       # 只改版本号、打包，不发布
#
# Release 里的安装包固定叫 xingxuan-tv.apk（本地 dist/ 里另存一份带版本号的），
# 所以 https://github.com/aitvbee/tvbee-store/releases/latest/download/xingxuan-tv.apk 永远是最新版。
# 发布后还会把这个版本的信息写进仓库的 update/latest.json 并推送：电视经 jsDelivr 读它检查更新，
# 不占 GitHub API 每小时 60 次的额度（读不到时才退回 API）。
#
# 需要：gh 里登录了 aitvbee（tools/owner.sh：Release 和提交只以它的身份发布，不用 gh 当前的其他账号）；项目目录是这个仓库的 git 克隆（origin 指向它）。
# 每次发布都必须用同一把签名密钥（见 app/build.gradle.kts 里的 keystore.properties），否则电视上无法覆盖更新。
set -euo pipefail
cd "$(dirname "$0")/.."

REPO=aitvbee/tvbee-store
VERSION=${1:?用法: tools/release.sh <版本号，如 0.3.0> [notes.md|--dry-run]}
VERSION=${VERSION#v}
ARG2=${2:-}
GRADLE=app/build.gradle.kts

[[ $VERSION =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]] || { echo "版本号要写成 X.Y.Z"; exit 1; }
CUR_NAME=$(sed -nE 's/^ *versionName = "(.*)"/\1/p' $GRADLE)
CUR_CODE=$(sed -nE 's/^ *versionCode = ([0-9]+)/\1/p' $GRADLE)
newer=$(python3 -c "import sys;a,b=[tuple(map(int,x.split('.'))) for x in sys.argv[1:]];print(int(a>b))" "$VERSION" "$CUR_NAME")
if [[ $newer != 1 && $VERSION != "$CUR_NAME" ]]; then echo "新版本 $VERSION 必须高于当前的 $CUR_NAME"; exit 1; fi
if [[ ! -f keystore.properties && $ARG2 != --dry-run ]]; then
  echo "没有 keystore.properties：release 包会用 debug 密钥签名，已安装的电视无法覆盖更新。先把正式密钥配置好再发布。"; exit 1
fi
if [[ ! -f ~/.xingxuan/catalog-signing.pem && $ARG2 != --dry-run ]]; then
  echo "没有 ~/.xingxuan/catalog-signing.pem：update/latest.json 签不了名，电视不会认。"; exit 1
fi

[[ $ARG2 == --dry-run ]] || { source tools/owner.sh && owner_gh; }   # 铁律：只以 aitvbee 的身份发布

if [[ $VERSION != "$CUR_NAME" ]]; then
  CODE=$((CUR_CODE + 1))
  sed -i '' -E "s/^( *versionCode = )[0-9]+/\1$CODE/; s/^( *versionName = )\".*\"/\1\"$VERSION\"/" $GRADLE
  echo "版本号：$CUR_NAME ($CUR_CODE) → $VERSION ($CODE)"
fi

./gradlew -q :app:assembleRelease
mkdir -p dist
VERSIONED_APK="tvbee-store-v$VERSION.apk"
APK="dist/$VERSIONED_APK"
cp app/build/outputs/apk/release/app-release.apk "$APK"
cp "$APK" dist/tvbee-store.apk
# 混淆映射：U-APM 崩溃堆栈要用它还原类名和方法名（友盟后台 → U-APM → 设置 → 符号表管理，按版本上传）
cp app/build/outputs/mapping/release/mapping.txt "dist/mapping-v$VERSION.txt"
SHA256="$(shasum -a 256 "$APK" | cut -d' ' -f1)"
SIZE="$(stat -f %z "$APK")"
echo "安装包：$APK（$(du -h "$APK" | cut -f1)，SHA-256 ${SHA256:0:16}…）"
echo "官网固定包：dist/tvbee-store.apk"
echo "混淆映射：dist/mapping-v$VERSION.txt（发布后上传到友盟 U-APM 的符号表管理）"

[[ $ARG2 == --dry-run ]] && { echo "dry-run：未发布"; exit 0; }
if [[ -n $ARG2 ]]; then NOTES=(--notes-file "$ARG2"); else NOTES=(--generate-notes); fi
gh release create "v$VERSION" dist/tvbee-store.apk "$APK" -R "$REPO" --title "TVBee 商店 v$VERSION" "${NOTES[@]}"
echo "已发布：https://github.com/$REPO/releases/tag/v$VERSION"

# 双轨更新清单（严禁在上传 APK 到全部镜像并核验前发布清单）：
# 1. update/latest.json    -> https://store.tvbee.net/update/$VERSIONED_APK（长期兼容 <= v1.5.0 老版本白名单）
# 2. update/latest-v2.json -> https://store.tvbee.im/update/$VERSIONED_APK（供 >= v1.6.0 新版 3 级 API 签发 302 + 带签名双 CDN 容灾）
mkdir -p update
gh release view "v$VERSION" -R "$REPO" --json tagName,name,publishedAt,url,body | python3 -c '
import json, sys
r = json.load(sys.stdin)
apk, size, sha = sys.argv[1], int(sys.argv[2]), sys.argv[3]
base_meta = {"tag": r["tagName"], "name": r["name"], "publishedAt": r["publishedAt"], "url": r["url"], "body": r["body"]}
with open("update/latest.json", "w", encoding="utf-8") as f:
    json.dump({**base_meta, "assets": [{"name": apk, "size": size, "sha256": sha, "url": f"https://store.tvbee.net/update/{apk}"}]}, f, ensure_ascii=False, indent=1)
with open("update/latest-v2.json", "w", encoding="utf-8") as f:
    json.dump({**base_meta, "assets": [{"name": apk, "size": size, "sha256": sha, "url": f"https://store.tvbee.im/update/{apk}"}]}, f, ensure_ascii=False, indent=1)
' "$VERSIONED_APK" "$SIZE" "$SHA256"
python3 tools/sign_json.py update/latest.json
python3 tools/sign_json.py update/latest-v2.json
if git rev-parse --is-inside-work-tree >/dev/null 2>&1 && git remote get-url origin 2>/dev/null | grep -q "$REPO"; then
  owner_git
  git add update/latest.json update/latest-v2.json
  git diff --cached --quiet -- update/latest.json update/latest-v2.json || git commit -q -m "update: v$VERSION" -- update/latest.json update/latest-v2.json
  git pull -q --rebase --autostash -X theirs origin main && git push -q origin HEAD:main \
    && echo "已推送双轨签名清单 update/latest.json 与 update/latest-v2.json（请确保同步到 /srv/tvbee-store-public/update/ 与双 CDN）" \
    || echo "推送更新清单失败，请稍后手动 git push。"
else
  echo "提示：这里不是 $REPO 的 git 克隆，未自动推送 update/latest*.json。"
fi
