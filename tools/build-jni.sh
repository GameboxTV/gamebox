#!/usr/bin/env bash
# 重编两个 native 库（需要设备 syslib：DEV=<adb 序列号> mise run jni）
set -euo pipefail
cd "$(dirname "$0")/.."

if [ -z "${ANDROID_SDK_ROOT:-}" ] || ! command -v zig >/dev/null 2>&1; then
    exec mise exec -- "$0" "$@"
fi

[ -d "${SYSLIB:-/tmp/syslib}" ] || ./jni/pull-syslib.sh
./jni/build-so.sh
./jni/build-tls.sh
