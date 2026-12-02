#!/usr/bin/env bash
# 装到设备：DEV=<adb 序列号> mise run install（DEV 可写在 mise.local.toml）
set -euo pipefail
cd "$(dirname "$0")/.."

if [ -z "${ANDROID_SDK_ROOT:-}" ]; then
    exec mise exec -- "$0" "$@"
fi

[ -f gamebox.apk ] || { echo "先 mise run build" >&2; exit 1; }
ADB=(adb)
[ -n "${DEV:-}" ] && ADB+=(-s "$DEV")
"${ADB[@]}" install -r gamebox.apk
