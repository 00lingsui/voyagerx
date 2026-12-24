#!/usr/bin/env bash
# VoyagerX 构建脚本（macOS / Linux）
set -euo pipefail

: "${ANDROID_HOME:?请先设置 ANDROID_HOME 指向 Android SDK}"
command -v java >/dev/null || { echo "[错误] 未找到 java，请安装 JDK 17"; exit 1; }

cd "$(dirname "$0")"

if [ ! -x ./gradlew ]; then
  echo "[提示] 首次构建，正在生成 gradle wrapper ..."
  gradle wrapper --gradle-version 8.9
fi

./gradlew clean assembleDebug

echo ""
echo "[完成] APK 位置："
echo "   $(pwd)/app/build/outputs/apk/debug/app-debug.apk"
echo ""
echo "安装后在 LSPosed 里启用本模块，作用域勾选 Gemini，然后强制停止并重开 Gemini。"
