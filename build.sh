#!/bin/bash
# XJFront prototype build: pure aapt2/javac/d8/zipalign/apksigner, no Gradle.
set -euo pipefail
cd "$(dirname "$0")"
exec 2>&1  # surface all build output

SDK=~/.local/share/mise/installs/android-sdk/latest
BT=$SDK/build-tools/35.0.0
AJAR=$SDK/platforms/android-35/android.jar
D8=$SDK/cmdline-tools/23.0/bin/d8
JDK=$(dirname "$(dirname "$(readlink -f "$(which java)")")")
KEYSTORE=~/.android/xjfront-debug.keystore

OUT=build
rm -rf "$OUT"; mkdir -p "$OUT/classes" "$OUT/pkg/lib/armeabi-v7a"

# 0. native bridge (only when its source changed; needs the box's system libs)
BRIDGE=jniLibs/armeabi-v7a/libarcadebridge.so
if [ jni/arcade_bridge.c -nt "$BRIDGE" ] || [ jni/build-so.sh -nt "$BRIDGE" ]; then
    echo "--- rebuilding libarcadebridge.so"
    ./jni/build-so.sh
fi

TLS_SO=jniLibs/armeabi-v7a/libtls.so
if [ ! -f "$TLS_SO" ] || [ jni/tls_jni.c -nt "$TLS_SO" ] || [ jni/tls_mbedtls_config.h -nt "$TLS_SO" ] || [ jni/threading_alt.h -nt "$TLS_SO" ] || [ jni/build-tls.sh -nt "$TLS_SO" ]; then
    echo "--- rebuilding libtls.so"
    ./jni/build-tls.sh
fi

# 1. package manifest+resources（res/ 里的图标和 TV banner 先编译成 .flat 再 link）
"$BT/aapt2" compile --dir res -o "$OUT/res.zip" >/dev/null
# -0 apk：assets 里那个 Flash 运行时本来就是 zip，别再压一遍（省安装时的解压时间/空间）
"$BT/aapt2" link -o "$OUT/base.apk" -I "$AJAR" \
    --manifest AndroidManifest.xml -A assets -0 apk --auto-add-overlay "$OUT/res.zip"

# 2. compile java
find src -name '*.java' > "$OUT/sources.txt"
"$JDK/bin/javac" -encoding UTF-8 -source 8 -target 8 \
    -bootclasspath "$AJAR" -d "$OUT/classes" @"$OUT/sources.txt"
"$JDK/bin/jar" cf "$OUT/classes.jar" -C "$OUT/classes" .

# 3. dex (min-api 19 for the box)
"$D8" --lib "$AJAR" --min-api 19 --output "$OUT" "$OUT/classes.jar"

# 4. assemble apk: base + dex + native libs
cp "$OUT/base.apk" "$OUT/unsigned.apk"
cp "$OUT/classes.dex" "$OUT/pkg/classes.dex"
for so in jniLibs/armeabi-v7a/*.so; do
    cp "$so" "$OUT/pkg/lib/armeabi-v7a/"
done
(cd "$OUT/pkg" && "$JDK/bin/jar" uf ../unsigned.apk .)
mv "$OUT/unsigned.apk" "$OUT/aligned-input.apk"
"$BT/zipalign" -f -p 4 "$OUT/aligned-input.apk" "$OUT/aligned.apk"

# 5. sign
if [ ! -f "$KEYSTORE" ]; then
    mkdir -p ~/.android
    "$JDK/bin/keytool" -genkeypair -keystore "$KEYSTORE" -storepass android \
        -keypass android -alias xjfront -keyalg RSA -keysize 2048 -validity 36500 \
        -dname "CN=XJFront Debug"
fi
"$BT/apksigner" sign --ks "$KEYSTORE" --ks-pass pass:android --key-pass pass:android \
    --out gamebox.apk "$OUT/aligned.apk"
"$BT/apksigner" verify gamebox.apk
echo "OK: $(ls -l gamebox.apk | awk '{print $5}') bytes"
