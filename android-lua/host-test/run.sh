#!/usr/bin/env bash
# Host-side JVM 验证：加载 Windows 构建的 lua_hal_jni.dll，跑 JNI 桥端到端测试。
#
# 前置：
#   cargo build --release --offline       # 生成 target/release/lua_hal_jni.dll
#   javac / java 在 PATH 上（JDK 8+）
#
# 用法：
#   bash android-lua/host-test/run.sh
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
CRATE="$(cd "$HERE/.." && pwd)"
ROOT="$(cd "$CRATE/.." && pwd)"

DLL_DIR="$CRATE/target/release"
CLASSES="$HERE/classes"
JNI_SRC="$ROOT/app/src/main/java/com/luamcu/jni"

if [ ! -f "$DLL_DIR/lua_hal_jni.dll" ]; then
    echo "missing $DLL_DIR/lua_hal_jni.dll -- run 'cargo build --release' first" >&2
    exit 1
fi

mkdir -p "$CLASSES"
javac -encoding UTF-8 -d "$CLASSES" \
    "$JNI_SRC/LuaException.java" \
    "$JNI_SRC/LuaFunction.java" \
    "$JNI_SRC/LuaState.java" \
    "$HERE/JniBridgeHarness.java"

java -Djava.library.path="$DLL_DIR" -cp "$CLASSES" JniBridgeHarness
