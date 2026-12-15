# 铁律：这个仓库发布的一切（提交、推送、Release、目录、latest.json）都以 aitvbee 的身份进行。
# 由 tools/release.sh 和 tools/publish_catalog.sh 引用（source）；也可以手动 `source tools/owner.sh && owner_setup`。
#
# - gh：只用这个账号的令牌（gh auth token -u …），不管 gh 当前切到哪个账号；没登录就停下，绝不换别的账号。
#   取到令牌后核对账号 ID 和用户名，任何一个对不上都停下。
# - git：作者和提交者都是 aitvbee <GitHub noreply 邮箱>，不用这台电脑的全局身份，也不暴露真实邮箱。
# - 推送前检查：待推送的提交只要有一个不是 aitvbee 写的，就拒绝推送（.git/hooks/pre-push 也会拦）。

OWNER=aitvbee
OWNER_ID=368998826   # GitHub 账号 ID，改名也不变
OWNER_EMAIL=$OWNER_ID+$OWNER@users.noreply.github.com
OWNER_KEYRING=("$OWNER")

owner_gh() {
  local t="" u
  for u in "${OWNER_KEYRING[@]}"; do
    t=$(gh auth token -h github.com -u "$u" 2>/dev/null) || t=""
    [[ -n $t ]] && break
  done
  [[ -n $t ]] \
    || { echo "gh 里没有登录 $OWNER：先运行 gh auth login 并用 $OWNER 账号授权。不会用其他账号发布。" >&2; exit 1; }
  export GH_TOKEN=$t   # 只在这个脚本里生效；git 推送经 gh auth git-credential 也用它
  [[ $(gh api user --jq '"\(.id) \(.login)"') == "$OWNER_ID $OWNER" ]] \
    || { echo "gh 身份不是 $OWNER（账号 ID $OWNER_ID），停止" >&2; exit 1; }
}

owner_git() {
  unset GIT_AUTHOR_NAME GIT_AUTHOR_EMAIL GIT_COMMITTER_NAME GIT_COMMITTER_EMAIL
  git config user.name "$OWNER"
  git config user.email "$OWNER_EMAIL"
  local hook
  hook="$(git rev-parse --git-path hooks)/pre-push"
  # 钩子里写着允许的身份；没有钩子、或者身份和现在的不一样（比如账号改名之后）就重新安装
  if [[ ! -f $hook ]] || ! grep -qF "OWNER_IDENT=\"$OWNER <$OWNER_EMAIL>\"" "$hook"; then
    mkdir -p "$(dirname "$hook")"
    printf '%s\n' '#!/bin/bash' \
      "# 由 tools/owner.sh 安装：只允许推送 $OWNER 写的提交" \
      "OWNER_IDENT=\"$OWNER <$OWNER_EMAIL>\"" > "$hook"
    cat >> "$hook" <<'HOOK'
z=0000000000000000000000000000000000000000
while read -r _ local_sha _ remote_sha; do
  [[ $local_sha == "$z" ]] && continue
  range=$local_sha; [[ $remote_sha != "$z" ]] && range="$remote_sha..$local_sha"
  bad=$(git log --format='%h %an <%ae> / %cn <%ce>' "$range" --not --remotes | grep -vF "$OWNER_IDENT / $OWNER_IDENT" || true)
  if [[ -n $bad ]]; then echo "拒绝推送：以下提交不是仓库所有者写的" >&2; echo "$bad" >&2; exit 1; fi
done
HOOK
    chmod +x "$hook"
  fi
}

owner_setup() { owner_gh; owner_git; }
