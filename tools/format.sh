#!/usr/bin/env bash
# 按 Google Java Style（AOSP 变体：4 空格、100 列）重排 src/ 下所有源码。
# 用法：mise run format
set -euo pipefail
cd "$(dirname "$0")/.."

if [ -z "${ANDROID_SDK_ROOT:-}" ]; then
    exec mise exec -- "$0" "$@"
fi

GJF=$(find "$(mise where http:google-java-format)" -name '*-all-deps.jar' | head -1)
[ -n "$GJF" ] || { echo "找不到 google-java-format jar（mise install）" >&2; exit 1; }

find src -name '*.java' -print0 | xargs -0 java -jar "$GJF" --aosp --replace
echo "OK: src/ 已按 Google Java Style（AOSP）格式化"
