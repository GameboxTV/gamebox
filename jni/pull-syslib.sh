#!/bin/bash
# Pull the runtime system libraries off the target box so the bridge can be
# linked with real DT_NEEDED entries (no NDK stub libs are available here).
set -euo pipefail
DEV=${DEV:-10.0.0.210:5555}
DEST=${1:-/tmp/syslib}
mkdir -p "$DEST"
for l in libc libdl liblog libm libz libGLESv1_CM libEGL; do
    adb -s "$DEV" pull "/system/lib/$l.so" "$DEST/$l.so" >/dev/null
    echo "pulled $l"
done
