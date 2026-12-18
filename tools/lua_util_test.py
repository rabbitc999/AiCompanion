#!/usr/bin/env python3
"""在桌面 Lua 解释器里跑公共工具库单测（tools/lua_util_test.lua）。

不需要模拟器：dofile App 注入的同一份 assets/lua/plugin_util.lua，逐项断言。
"""
from __future__ import annotations

import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
UTIL_LUA = ROOT / "app/src/main/assets/lua/plugin_util.lua"
TEST_LUA = ROOT / "tools/lua_util_test.lua"
LUA_EXE = ROOT / "third_party/LUA-HAL/build-jni/lua.exe"


def main() -> int:
    if not LUA_EXE.is_file():
        print(f"缺少 Lua 解释器：{LUA_EXE}", file=sys.stderr)
        return 2
    proc = subprocess.run(
        [str(LUA_EXE), str(TEST_LUA), str(UTIL_LUA)],
        capture_output=True, text=True, encoding="utf-8", errors="replace",
    )
    if proc.stdout:
        print(proc.stdout, end="")
    if proc.returncode != 0:
        print(proc.stderr, file=sys.stderr, end="")
        return proc.returncode
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
