#!/usr/bin/env bash
# Android 原生库构建：Go 引擎（JNI, c-shared）+ WORLD + Open JTalk。
#
# 用法:
#   ANDROID_NDK_HOME=/path/to/ndk scripts/build-native-android.sh <upstream源码目录> [输出目录]
#
# 输出（默认 app/src/main/jniLibs/<abi>/）:
#   libutautts.so                  Go 引擎，Java 侧 System.loadLibrary("utautts")
#   libutautts-world-engine.so     WORLD 合成，Go 侧 dlopen
#   libutautts-openjtalk-engine.so Open JTalk 前端，Go 侧 dlopen
set -euo pipefail

SOURCE="${1:?usage: build-native-android.sh <upstream-dir> [jniLibs-dir]}"
OUT="${2:-app/src/main/jniLibs}"
: "${ANDROID_NDK_HOME:?set ANDROID_NDK_HOME to the NDK root}"
GO="${GO:-go}"
ABIS="${ABIS:-arm64-v8a armeabi-v7a}"
WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT

HOST_TAG="linux-x86_64"
if [[ "$(uname -s)" == "Darwin" ]]; then HOST_TAG="darwin-x86_64"; fi
STRIP="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/$HOST_TAG/bin/llvm-strip"

echo "==> NDK: $ANDROID_NDK_HOME"
echo "==> upstream: $SOURCE"
echo "==> output: $OUT"

mkdir -p "$OUT"

for ABI in $ABIS; do
    echo "==> building native libraries for $ABI"
    BUILD="$WORK/$ABI"
    cmake -S "$SOURCE/native/world-engine" -B "$BUILD/world" -G Ninja \
        -DCMAKE_TOOLCHAIN_FILE="$ANDROID_NDK_HOME/build/cmake/android.toolchain.cmake" \
        -DANDROID_ABI="$ABI" -DANDROID_PLATFORM=android-21 \
        -DCMAKE_BUILD_TYPE=Release >/dev/null
    cmake --build "$BUILD/world" >/dev/null

    cmake -S "$SOURCE/native/openjtalk-engine" -B "$BUILD/openjtalk" -G Ninja \
        -DCMAKE_TOOLCHAIN_FILE="$ANDROID_NDK_HOME/build/cmake/android.toolchain.cmake" \
        -DANDROID_ABI="$ABI" -DANDROID_PLATFORM=android-21 \
        -DCMAKE_BUILD_TYPE=Release >/dev/null
    cmake --build "$BUILD/openjtalk" -j "$(nproc)" >/dev/null

    mkdir -p "$OUT/$ABI"
    cp "$BUILD/world/utautts-world-engine.so" "$OUT/$ABI/libutautts-world-engine.so"
    cp "$BUILD/openjtalk/utautts-openjtalk-engine.so" "$OUT/$ABI/libutautts-openjtalk-engine.so"

    case "$ABI" in
        arm64-v8a)
            GOARCH=arm64
            CC="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/$HOST_TAG/bin/aarch64-linux-android21-clang"
            ;;
        armeabi-v7a)
            GOARCH=arm
            CC="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/$HOST_TAG/bin/armv7a-linux-androideabi21-clang"
            ;;
        x86_64)
            GOARCH=amd64
            CC="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/$HOST_TAG/bin/x86_64-linux-android21-clang"
            ;;
        *)
            echo "unsupported ABI: $ABI" >&2
            exit 1
            ;;
    esac

    (
        cd "$SOURCE"
        CGO_ENABLED=1 GOOS=android GOARCH="$GOARCH" GOARM=7 CC="$CC" \
            "$GO" build -buildmode=c-shared -trimpath -ldflags "-s -w" \
            -o "$WORK/$ABI/libutautts.so" ./cmd/utautts-android
    )
    # c-shared 会额外生成同名 .h 头文件，只保留 .so 进 jniLibs
    cp "$WORK/$ABI/libutautts.so" "$OUT/$ABI/libutautts.so"

    "$STRIP" --strip-unneeded "$OUT/$ABI/libutautts-world-engine.so" \
        "$OUT/$ABI/libutautts-openjtalk-engine.so" 2>/dev/null || true
    ls -lh "$OUT/$ABI"
done

echo "==> done"
