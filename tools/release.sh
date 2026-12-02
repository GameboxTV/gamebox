#!/usr/bin/env bash
# 打 tag 时由 CI 调用，本地也能跑：
#   mise run release -- 0.4.0        （本地只构建，不发布）
#   GH_TOKEN=… mise run release -- 0.4.0
set -euo pipefail
cd "$(dirname "$0")/.."

if [ -z "${ANDROID_SDK_ROOT:-}" ]; then
    exec mise exec -- "$0" "$@"
fi

VERSION="${1:-${GITHUB_REF_NAME:-}}"
VERSION="${VERSION#v}"
[ -n "$VERSION" ] || { echo "用法：mise run release -- 0.4.0（或设 GITHUB_REF_NAME=v0.4.0）" >&2; exit 1; }
TAG="v$VERSION"

# 0.4.0 -> versionCode 400
CODE=$(echo "$VERSION" | awk -F. '{printf "%d", $1*10000 + $2*100 + $3}')

# 固定的发布签名：CI 从 secret 还原，本地用 KEYSTORE 或默认 debug key
if [ -n "${KEYSTORE_BASE64:-}" ]; then
    # 不能放 build/：build.sh 第一步就是 rm -rf build
    KS="${RUNNER_TEMP:-${TMPDIR:-/tmp}}/gamebox-release.keystore"
    echo "$KEYSTORE_BASE64" | base64 -d > "$KS"
    export KEYSTORE="$KS"
fi

echo "--- 版本 $VERSION（versionCode $CODE）"
python3 - "$VERSION" "$CODE" <<'PY'
import re, sys
version, code = sys.argv[1], sys.argv[2]
p = 'AndroidManifest.xml'
s = open(p, encoding='utf-8').read()
s = re.sub(r'android:versionCode="[0-9]*"', f'android:versionCode="{code}"', s)
s = re.sub(r'android:versionName="[^"]*"', f'android:versionName="{version}"', s)
open(p, 'w', encoding='utf-8').write(s)
PY

mise run check
mise run build
mv -f gamebox.apk "gamebox-$VERSION.apk"

NOTES=$(awk -v v="$VERSION" -v mm="${VERSION%.*}" '
  $0 ~ "^## \\[" v "\\]" { on = 1; next }
  !on && $0 ~ "^## \\[" mm "\\]" { on = 1; next }
  on && /^## \[/ { exit }
  on { print }
' CHANGELOG.md)
[ -n "$NOTES" ] || NOTES="GameBox $VERSION"

if [ -z "${GH_TOKEN:-}" ]; then
    echo "OK: gamebox-$VERSION.apk（没设 GH_TOKEN，只构建不发布）"
    exit 0
fi

gh release create "$TAG" "gamebox-$VERSION.apk" \
    --title "GameBox $VERSION" --notes "$NOTES"
echo "OK: 已发布 $TAG"
