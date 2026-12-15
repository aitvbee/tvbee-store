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
APK=dist/xingxuan-tv-v$VERSION.apk
cp app/build/outputs/apk/release/app-release.apk "$APK"
# 混淆映射：U-APM 崩溃堆栈要用它还原类名和方法名（友盟后台 → U-APM → 设置 → 符号表管理，按版本上传）
cp app/build/outputs/mapping/release/mapping.txt "dist/mapping-v$VERSION.txt"
echo "安装包：$APK（$(du -h "$APK" | cut -f1)，SHA-256 $(shasum -a 256 "$APK" | cut -c1-16)…）"
echo "混淆映射：dist/mapping-v$VERSION.txt（发布后上传到友盟 U-APM 的符号表管理）"

[[ $ARG2 == --dry-run ]] && { echo "dry-run：未发布"; exit 0; }
if [[ -n $ARG2 ]]; then NOTES=(--notes-file "$ARG2"); else NOTES=(--generate-notes); fi
# 上传时统一叫 xingxuan-tv.apk：README 里的下载地址 releases/latest/download/xingxuan-tv.apk 永远指向最新版
cp "$APK" dist/xingxuan-tv.apk
gh release create "v$VERSION" dist/xingxuan-tv.apk -R "$REPO" --title "星选 TV v$VERSION" "${NOTES[@]}"
echo "已发布：https://github.com/$REPO/releases/tag/v$VERSION"

# update/latest.json：电视检查更新时先读它（jsDelivr → ghfast 镜像），格式见 SelfUpdater.LatestJson
mkdir -p update
gh release view "v$VERSION" -R "$REPO" --json tagName,name,publishedAt,url,body | python3 -c '
import json, sys
r = json.load(sys.stdin); apk, size, sha, repo, tag = sys.argv[1:]
json.dump({"tag": r["tagName"], "name": r["name"], "publishedAt": r["publishedAt"], "url": r["url"], "body": r["body"],
           "assets": [{"name": apk, "size": int(size), "sha256": sha,
                       "url": f"https://github.com/{repo}/releases/download/{tag}/{apk}"}]},
          open("update/latest.json", "w"), ensure_ascii=False, indent=1)
' xingxuan-tv.apk "$(stat -f %z dist/xingxuan-tv.apk)" "$(shasum -a 256 dist/xingxuan-tv.apk | cut -d' ' -f1)" "$REPO" "v$VERSION"
python3 tools/sign_json.py update/latest.json   # 电视只认签过名的 latest.json（SignedJson.kt）
if git rev-parse --is-inside-work-tree >/dev/null 2>&1 && git remote get-url origin 2>/dev/null | grep -q "$REPO"; then
  owner_git
  git add update/latest.json
  git diff --cached --quiet -- update/latest.json || git commit -q -m "update: v$VERSION" -- update/latest.json
  # 每天的目录刷新（GitHub Actions）也会推送：先合并它的提交，冲突时以本地为准
  git pull -q --rebase --autostash -X theirs origin main && git push -q origin HEAD:main \
    && curl -fsS -o /dev/null "https://purge.jsdelivr.net/gh/$REPO@main/update/latest.json" \
    && echo "已推送 update/latest.json，并刷新了 jsDelivr 缓存" \
    || echo "推送 update/latest.json 失败：电视会退回 GitHub API 检查更新（受每小时 60 次限制）。稍后手动 git push。"
else
  echo "提示：这里不是 $REPO 的 git 克隆，update/latest.json 没有推送；电视会退回 GitHub API 检查更新。"
fi
