#!/usr/bin/env bash
# 静态检查：编译（-Xlint -Werror）+ PMD。
# 用法：mise run check（或 ./tools/check.sh，未激活 mise 时自动注入工具链）
set -euo pipefail
cd "$(dirname "$0")/.."

if [ -z "${ANDROID_SDK_ROOT:-}" ] || ! command -v pmd >/dev/null 2>&1; then
    exec mise exec -- "$0" "$@"
fi

SDK="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-$(mise where android-sdk)}}"
BT="$SDK/build-tools/${ANDROID_BUILD_TOOLS:-35.0.0}"
AJAR="$SDK/platforms/android-${ANDROID_COMPILE_SDK:-35}/android.jar"
OUT=build/check

rm -rf "$OUT"
mkdir -p "$OUT/classes"

# R.java 由 aapt2 生成，跟 build.sh 走同一条路
echo "--- aapt2 (R.java)"
"$BT/aapt2" compile --dir res -o "$OUT/res.zip" >/dev/null
"$BT/aapt2" link -o "$OUT/base.apk" -I "$AJAR" --java "$OUT/gen" \
    --manifest AndroidManifest.xml -A assets --auto-add-overlay "$OUT/res.zip"

# deprecation 单独关掉：minSdk 19 只能用 setBackgroundDrawable / TYPE_SYSTEM_ALERT
# 这些旧 API，它们不是「该改的地方」，-Werror 会把它们变成噪音。
echo "--- javac -Xlint:all -Werror"
find src "$OUT/gen" -name '*.java' | sort > "$OUT/sources.txt"
javac -source 8 -target 8 -encoding UTF-8 \
      -Xlint:all -Xlint:-options -Xlint:-deprecation -Xlint:-restricted -Xlint:-this-escape -Werror \
      -cp "$AJAR" -d "$OUT/classes" @"$OUT/sources.txt"

# 格式：google-java-format 的 AOSP 变体（4 空格、100 列、import 排序）
GJF=$(find "$(mise where http:google-java-format)" -name '*-all-deps.jar' 2>/dev/null | head -1)
if [ -n "$GJF" ]; then
    echo "--- format"
    DRIFT=$(find src -name '*.java' -print0 | xargs -0 java -jar "$GJF" --aosp --dry-run || true)
    if [ -n "$DRIFT" ]; then
        echo "$DRIFT"
        echo "上面这些文件不符合 Google Java Style，跑 mise run format" >&2
        exit 1
    fi
fi

echo "--- strings"
python3 tools/check-strings.py

echo "--- pmd"
pmd check --no-progress --no-cache -d src -R tools/pmd-ruleset.xml -f text

echo "OK: 格式一致，编译无警告，字符串参数一致，PMD 无违规"
