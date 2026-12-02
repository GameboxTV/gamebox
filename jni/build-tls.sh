#!/bin/bash
# Build libtls.so (armv7, API 19) using mbedTLS 3.6.8 + zig cc against device syslib.
set -euo pipefail
cd "$(dirname "$0")/.."

SYSLIB=${SYSLIB:-/tmp/syslib}
MBED_VER=3.6.8
MBED_DIR=.cache/mbedtls/mbedtls-$MBED_VER
JH=$(dirname "$(dirname "$(readlink -f "$(which java)")")")/include
OUT=jniLibs/armeabi-v7a/libtls.so

for l in liblog libc; do
    [ -f "$SYSLIB/$l.so" ] || { echo "missing $SYSLIB/$l.so (run jni/pull-syslib.sh)" >&2; exit 1; }
done

if [ ! -d "$MBED_DIR/library" ]; then
    mkdir -p .cache/mbedtls
    curl -fsSL -o ".cache/mbedtls/mbedtls-$MBED_VER.tar.bz2" \
        "https://github.com/Mbed-TLS/mbedtls/releases/download/mbedtls-$MBED_VER/mbedtls-$MBED_VER.tar.bz2"
    tar -xjf ".cache/mbedtls/mbedtls-$MBED_VER.tar.bz2" -C .cache/mbedtls
fi

OBJ=/tmp/gamebox-tls-obj
rm -rf "$OBJ"
mkdir -p "$OBJ"

CFLAGS=(
    -target arm-linux-musleabi
    -mcpu=cortex_a7
    -fPIC -O2 -Os -fno-builtin-bcmp
    -ffunction-sections -fdata-sections
    -Ijni
    -I"$MBED_DIR/include"
    -I"$MBED_DIR/library"
    -DMBEDTLS_USER_CONFIG_FILE=\"tls_mbedtls_config.h\"
)

echo "--- compiling mbedTLS $MBED_VER"
i=0
for src in "$MBED_DIR"/library/*.c; do
    i=$((i + 1))
    mise x zig@0.17.1 -- zig cc "${CFLAGS[@]}" -c "$src" -o "$OBJ/m_$i.o" &
    if [ $((i % 8)) -eq 0 ]; then wait; fi
done
wait

echo "--- compiling jni/tls_jni.c"
mise x zig@0.17.1 -- zig cc "${CFLAGS[@]}" -I"$JH" -I"$JH/linux" -c jni/tls_jni.c -o "$OBJ/tls_jni.o"

echo "--- linking $OUT"
mkdir -p "$(dirname "$OUT")"
mise x zig@0.17.1 -- zig cc \
    -target arm-linux-musleabi -mcpu=cortex_a7 \
    -shared -nostdlib -Wl,--gc-sections -Wl,-s \
    "$OBJ"/*.o -o "$OUT" \
    -L"$SYSLIB" -Wl,--allow-shlib-undefined -Wl,--no-as-needed \
    "$SYSLIB/liblog.so" "$SYSLIB/libc.so"

rm -rf "$OBJ"
readelf -d "$OUT" | grep NEEDED
echo "OK: $OUT ($(stat -c%s "$OUT") bytes)"
