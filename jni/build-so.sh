#!/bin/bash
# Build libarcadebridge.so (armv7, API 19) with zig — no NDK on this host.
#
# Only jni.h is needed from a JDK; bionic + GLES prototypes are declared in
# arcade_bridge.c. To get DT_NEEDED entries we link against the *device's* real
# system libraries pulled into $SYSLIB (see jni/pull-syslib.sh); without them zig
# would silently drop the DT_NEEDED tags and dlopen would not resolve at runtime.
set -euo pipefail
cd "$(dirname "$0")/.."

SYSLIB=${SYSLIB:-/tmp/syslib}
JH=$(dirname "$(dirname "$(readlink -f "$(which java)")")")/include
OUT=jniLibs/armeabi-v7a/libarcadebridge.so

for l in libdl liblog libGLESv1_CM libc; do
    [ -f "$SYSLIB/$l.so" ] || { echo "missing $SYSLIB/$l.so (run jni/pull-syslib.sh)" >&2; exit 1; }
done

# two phases: compile against zig's musl headers (jni.h needs stdio.h),
# then link with -nostdlib so nothing from musl gets pulled in.
mise x zig@0.17.1 -- zig cc \
    -target arm-linux-musleabi -mcpu=cortex_a7 \
    -fPIC -O2 -c \
    -I"$JH" -I"$JH/linux" \
    jni/arcade_bridge.c -o /tmp/arcade_bridge.o

mise x zig@0.17.1 -- zig cc \
    -target arm-linux-musleabi -mcpu=cortex_a7 \
    -shared -nostdlib /tmp/arcade_bridge.o -o "$OUT" \
    -L"$SYSLIB" -Wl,--allow-shlib-undefined -Wl,--no-as-needed \
    "$SYSLIB/libdl.so" "$SYSLIB/liblog.so" "$SYSLIB/libGLESv1_CM.so" "$SYSLIB/libc.so"

readelf -d "$OUT" | grep NEEDED
echo "OK: $OUT ($(stat -c%s "$OUT") bytes)"
