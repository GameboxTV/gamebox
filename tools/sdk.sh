#!/usr/bin/env bash
# 确保 android-sdk 里有编译器需要的 build-tools 与 platform（mise 只装 commandlinetools）。
# 已经有了就什么都不做，所以本地和 CI 都能无脑跑。
set -euo pipefail
cd "$(dirname "$0")/.."

if [ -z "${ANDROID_SDK_ROOT:-}" ]; then
    exec mise exec -- "$0" "$@"
fi

PLATFORM="platforms;android-${ANDROID_COMPILE_SDK:-35}"
BUILDTOOLS="build-tools;${ANDROID_BUILD_TOOLS:-35.0.0}"
NEED=()
[ -d "$ANDROID_SDK_ROOT/platforms/android-${ANDROID_COMPILE_SDK:-35}" ] || NEED+=("$PLATFORM")
[ -d "$ANDROID_SDK_ROOT/build-tools/${ANDROID_BUILD_TOOLS:-35.0.0}" ] || NEED+=("$BUILDTOOLS")

[ ${#NEED[@]} -eq 0 ] && exit 0

echo "--- sdkmanager: ${NEED[*]}"
yes | sdkmanager --licenses > /dev/null || true
sdkmanager "${NEED[@]}"
