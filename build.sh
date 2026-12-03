#!/usr/bin/env bash
# UtauTTS Android 构建入口。
#
#   ./build.sh                        完整流程：原生库 + 资源 + APK（等价 CI）
#   ./build.sh :app:assembleRelease   只跑指定 Gradle 任务
#
# 完整流程需要：
#   UPSTREAM          已 apply engine/utautts-android.patch 的上游 UtauTTS 源码目录
#   ANDROID_NDK_HOME  NDK 根目录
set -euo pipefail

HERE="$(cd "$(dirname "$0")" && pwd)"
export JAVA_HOME="${JAVA_HOME:-/home/user/toolchains/jdk17}"
export ANDROID_HOME="${ANDROID_HOME:-/home/user/android-sdk}"
export ANDROID_NDK_HOME="${ANDROID_NDK_HOME:-$ANDROID_HOME/ndk/27.2.12479018}"

if [[ "${1:-}" == :* ]]; then
    exec "$HERE/gradlew" --no-daemon -p "$HERE" "$1"
fi

: "${UPSTREAM:?set UPSTREAM to the patched UtauTTS source directory}"

"$HERE/scripts/build-native-android.sh" "$UPSTREAM" "$HERE/app/src/main/jniLibs"
python3 "$HERE/scripts/build-assets.py" "$UPSTREAM" "$HERE/app/src/main/assets/data.zip"
if [[ ! -f "$HERE/utautts.keystore" ]]; then
  echo "missing utautts.keystore；签名密钥不随仓库分发，请向维护者获取或设置 UTAUTTS_* 环境变量" >&2
  exit 1
fi

exec "$HERE/gradlew" --no-daemon -p "$HERE" :app:assembleRelease
