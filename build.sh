#!/usr/bin/env bash
# GameBox APK build: pure aapt2/javac/d8/zipalign/apksigner, no Gradle.
# 推荐入口：mise run build；直接执行 ./build.sh 时若没在 mise 环境里会自动注入工具链。
set -euo pipefail
cd "$(dirname "$0")"

if [ -z "${ANDROID_SDK_ROOT:-}" ]; then
    exec mise exec -- "$0" "$@"
fi

exec 2>&1  # surface all build output

SDK="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-$(mise where android-sdk)}}"
BT="$SDK/build-tools/${ANDROID_BUILD_TOOLS:-35.0.0}"
AJAR="$SDK/platforms/android-${ANDROID_COMPILE_SDK:-35}/android.jar"
KEYSTORE="${KEYSTORE:-$HOME/.android/gamebox-debug.keystore}"
KEY_ALIAS="${KEY_ALIAS:-gamebox}"
KEY_PASS="${KEY_PASS:-android}"

OUT=build
rm -rf "$OUT"; mkdir -p "$OUT/classes" "$OUT/pkg/lib/armeabi-v7a"

# 0. native libs (prebuilt .so tracked in jniLibs/; rebuild when missing, BUILD_JNI=1, or source is newer & syslib exists)
SYSLIB="${SYSLIB:-/tmp/syslib}"
BRIDGE=jniLibs/armeabi-v7a/libarcadebridge.so
if [ "${BUILD_JNI:-0}" = "1" ] || [ ! -f "$BRIDGE" ] || { [ -d "$SYSLIB" ] && { [ jni/arcade_bridge.c -nt "$BRIDGE" ] || [ jni/build-so.sh -nt "$BRIDGE" ]; }; }; then
    echo "--- rebuilding libarcadebridge.so"
    ./jni/build-so.sh
fi

TLS_SO=jniLibs/armeabi-v7a/libtls.so
if [ "${BUILD_JNI:-0}" = "1" ] || [ ! -f "$TLS_SO" ] || { [ -d "$SYSLIB" ] && { [ jni/tls_jni.c -nt "$TLS_SO" ] || [ jni/tls_mbedtls_config.h -nt "$TLS_SO" ] || [ jni/threading_alt.h -nt "$TLS_SO" ] || [ jni/build-tls.sh -nt "$TLS_SO" ]; }; }; then
    echo "--- rebuilding libtls.so"
    ./jni/build-tls.sh
fi

# 1. package manifest+resources（res/ 里的图标和 TV banner 先编译成 .flat 再 link）
"$BT/aapt2" compile --dir res -o "$OUT/res.zip" >/dev/null
# -0 apk：assets 里那个 Flash 运行时本来就是 zip，别再压一遍（省安装时的解压时间/空间）
# --java：生成 R.java，界面文案才能走 getString(R.string.…)
"$BT/aapt2" link -o "$OUT/base.apk" -I "$AJAR" --java "$OUT/gen" \
    --manifest AndroidManifest.xml -A assets -0 apk --auto-add-overlay "$OUT/res.zip"

# 2. compile java（源码 + aapt2 生成的 R.java）
find src "$OUT/gen" -name '*.java' > "$OUT/sources.txt"
javac -encoding UTF-8 -source 8 -target 8 \
    -bootclasspath "$AJAR" -d "$OUT/classes" @"$OUT/sources.txt"
jar cf "$OUT/classes.jar" -C "$OUT/classes" .

# 3. dex (min-api 19 for the box)
d8 --lib "$AJAR" --min-api 19 --output "$OUT" "$OUT/classes.jar"

# 4. assemble apk: base + dex + native libs
cp "$OUT/base.apk" "$OUT/unsigned.apk"
cp "$OUT/classes.dex" "$OUT/pkg/classes.dex"
for so in jniLibs/armeabi-v7a/*.so; do
    cp "$so" "$OUT/pkg/lib/armeabi-v7a/"
done
(cd "$OUT/pkg" && jar uf ../unsigned.apk .)
mv "$OUT/unsigned.apk" "$OUT/aligned-input.apk"
"$BT/zipalign" -f -p 4 "$OUT/aligned-input.apk" "$OUT/aligned.apk"

# 5. sign
if [ ! -f "$KEYSTORE" ]; then
    mkdir -p "$(dirname "$KEYSTORE")"
    keytool -genkeypair -keystore "$KEYSTORE" -storepass "$KEY_PASS" \
        -keypass "$KEY_PASS" -alias "$KEY_ALIAS" -keyalg RSA -keysize 2048 -validity 36500 \
        -dname "CN=GameBox Debug"
fi
"$BT/apksigner" sign --ks "$KEYSTORE" --ks-key-alias "$KEY_ALIAS" \
    --ks-pass "pass:$KEY_PASS" --key-pass "pass:$KEY_PASS" \
    --out gamebox.apk "$OUT/aligned.apk"
"$BT/apksigner" verify gamebox.apk
echo "OK: $(ls -l gamebox.apk | awk '{print $5}') bytes"
