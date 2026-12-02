#!/usr/bin/env bash
# UtauTTS Android 构建入口（Gradle + AGP）。
# 原生库（libutautts.so / WORLD / Open JTalk）需先按 README 的步骤交叉编译，
# 产物放在 app/src/main/jniLibs/<abi>/。
set -euo pipefail

HERE="$(cd "$(dirname "$0")" && pwd)"
GRADLE="${GRADLE_BIN:-$(command -v gradle || echo /home/user/toolchains/gradle-8.10.2/bin/gradle)}"
export JAVA_HOME="${JAVA_HOME:-/home/user/toolchains/jdk17}"
export ANDROID_HOME="${ANDROID_HOME:-/home/user/android-sdk}"

TASK="${1:-:app:assembleRelease}"
exec "$GRADLE" --no-daemon -p "$HERE" "$TASK"
