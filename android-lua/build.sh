#!/usr/bin/env bash
# 交叉编译 liblua_hal_jni.so 并装进 app 的 jniLibs。
#
# 前置：
#   rustup target add aarch64-linux-android x86_64-linux-android
#   本机 NDK 27.2.12479018（路径见 .cargo/config.toml，换机器改那里）
#
# 用法：
#   bash android-lua/build.sh
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(cd "$HERE/.." && pwd)"
JNI_LIBS="$ROOT/app/src/main/jniLibs"

cd "$HERE"

for spec in "aarch64-linux-android:arm64-v8a" "x86_64-linux-android:x86_64"; do
    target="${spec%%:*}"
    abi="${spec##*:}"
    echo "==> building $target"
    cargo build --release --target "$target" --offline
    mkdir -p "$JNI_LIBS/$abi"
    cp "target/$target/release/liblua_hal_jni.so" "$JNI_LIBS/$abi/liblua_hal_jni.so"
    echo "    -> $JNI_LIBS/$abi/liblua_hal_jni.so"
done
