#!/bin/bash
# Pull the runtime system libraries off an adb device so native bridges can be
# linked with real DT_NEEDED entries (no NDK stub libs required).
# Usage: DEV=<adb-serial> ./jni/pull-syslib.sh [dest]
set -euo pipefail
DEV=${DEV:-${ANDROID_SERIAL:-}}
DEST=${1:-/tmp/syslib}
mkdir -p "$DEST"
ADB=(adb)
[ -n "$DEV" ] && ADB+=(-s "$DEV")
for l in libc libdl liblog libm libz libGLESv1_CM libEGL; do
    "${ADB[@]}" pull "/system/lib/$l.so" "$DEST/$l.so" >/dev/null
    echo "pulled $l"
done
