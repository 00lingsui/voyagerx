#!/usr/bin/env bash
# VoyagerX 云端编译（GitHub Actions）驱动脚本
#
# 用法：
#   export GITHUB_TOKEN=ghp_xxx        # 需要 Contents:Read/Write + Actions:Read 权限
#   export GITHUB_REPO=你的用户名/voyagerx
#   bash scripts/cloud-build.sh
#
# 本脚本不安装任何编译工具链，编译全部发生在 GitHub Actions 云端。
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"

: "${GITHUB_TOKEN:?请先设置 GITHUB_TOKEN}"
: "${GITHUB_REPO:?请先设置 GITHUB_REPO，例如 yourname/voyagerx}"

API="https://api.github.com/repos/${GITHUB_REPO}"
OUT="$ROOT/out"

echo "==> 准备 git 仓库"
if [ ! -d .git ]; then
  git init -q -b main
fi
git add -A
if git diff --cached --quiet; then
  echo "    无改动需要提交"
else
  git -c user.name="VoyagerX CI" -c user.email="ci@voyagerx.local" commit -q -m "build: update sources ($(date +%s))"
fi

echo "==> 推送到 ${GITHUB_REPO}"
git remote remove origin 2>/dev/null || true
git remote add origin "https://x-access-token:${GITHUB_TOKEN}@github.com/${GITHUB_REPO}.git"
git push -q --force origin HEAD:main

echo "==> 触发云端构建（GitHub Actions）"
curl -fsS -X POST \
  -H "Authorization: Bearer ${GITHUB_TOKEN}" \
  -H "Accept: application/vnd.github+json" \
  "${API}/actions/workflows/build-apk.yml/dispatches" \
  -d '{"ref":"main"}' -o /dev/null

RUN_ID=""
for i in $(seq 1 60); do
  sleep 5
  JSON=$(curl -fsS -H "Authorization: Bearer ${GITHUB_TOKEN}" -H "Accept: application/vnd.github+json" \
    "${API}/actions/workflows/build-apk.yml/runs?branch=main&per_page=5")
  RUN_ID=$(echo "$JSON" | grep -o '"id":[0-9]*' | head -1 | cut -d: -f2)
  STATUS=$(echo "$JSON" | grep -o '"status":"[^"]*"' | head -1 | cut -d'"' -f4)
  CONCL=$(echo "$JSON" | grep -o '"conclusion":"[^"]*"' | head -1 | cut -d'"' -f4)
  echo "    run=${RUN_ID:-?} status=${STATUS:-?} conclusion=${CONCL:-?}"
  [ "${STATUS:-}" = "completed" ] && break
done

if [ "${CONCL:-}" != "success" ]; then
  echo "[失败] 云端构建未成功，末尾日志："
  curl -fsS -H "Authorization: Bearer ${GITHUB_TOKEN}" "${API}/actions/runs/${RUN_ID}/logs" 2>/dev/null | tail -100 || true
  exit 1
fi

echo "==> 下载产物"
rm -rf "$OUT"; mkdir -p "$OUT"
ARTIFACTS=$(curl -fsS -H "Authorization: Bearer ${GITHUB_TOKEN}" -H "Accept: application/vnd.github+json" \
  "${API}/actions/runs/${RUN_ID}/artifacts")
for NAME in voyagerx-apks voyagerx-keystore; do
  URL=$(echo "$ARTIFACTS" | tr '{' '\n' | grep "\"name\":\"$NAME\"" | grep -o '"archive_download_url":"[^"]*"' | cut -d'"' -f4)
  [ -z "$URL" ] && { echo "    未找到 artifact: $NAME"; continue; }
  curl -fsSL -H "Authorization: Bearer ${GITHUB_TOKEN}" "$URL" -o "$OUT/$NAME.zip"
  mkdir -p "$OUT/$NAME" && (cd "$OUT/$NAME" && unzip -o -q "../$NAME.zip")
  echo "    已取回 $NAME"
done

echo "==> 整理 APK"
find "$OUT/voyagerx-apks" -name '*.apk' -exec cp {} "$OUT/" \; 2>/dev/null || true
if [ -d "$OUT/voyagerx-keystore" ]; then
  mkdir -p "$ROOT/keystore"
  cp -f "$OUT/voyagerx-keystore"/* "$ROOT/keystore/" 2>/dev/null || true
  cp -f "$OUT/voyagerx-keystore/keystore.properties" "$ROOT/keystore.properties" 2>/dev/null || true
fi
ls -lh "$OUT"/*.apk 2>/dev/null || true
echo "[完成] APK 位于 $OUT"
