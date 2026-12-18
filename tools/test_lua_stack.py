#!/usr/bin/env python3
"""本机一键测试 Lua 技术栈（LUA-HAL native/JNI + 内置插件 Lua 脚本）。

不需要模拟器，也不需要真机。分三层：

1. native / JNI：配置并构建 third_party/LUA-HAL/build-jni，然后 ctest 跑
   status_api / memory_failures / runtime_depth / runtime_dispatch /
   runtime_fastpaths / compiler_roundtrip / jni_bridge 等回归。
2. Lua 脚本：tools/lua_util_test.py 断言公共工具库；tools/lua_plugin_smoke.py
   用 build-jni/lua.exe 加载全部内置插件的 main.lua，验证 spec()/handle()/on_prompt()；
   tools/board_games_test.py 跑五子棋 / 象棋对弈；tools/rps_test.lua 跑猜拳纯规则；
   tools/rps_plugin_test.py 跑猜拳状态机钩子流程。
3. App 单测（可选 --with-gradle）：跑 Gradle testDebugUnitTest，
   校验 manifest / README / moduleDependencies / 十二城地铁数据。

用法（在仓库根目录执行）：

    python tools/test_lua_stack.py                 # native/JNI + 插件脚本
    python tools/test_lua_stack.py native          # 只跑 native/JNI
    python tools/test_lua_stack.py plugins         # 只跑插件脚本
    python tools/test_lua_stack.py plugins --sample='{"city":"上海",...}'
    python tools/test_lua_stack.py all --with-gradle

Windows 上脚本会自动修正 JAVA_HOME：如果它误指到 `.../bin`，
会回退到父目录；也支持从 PATH / `C:/Program Files/Java/*` 自动发现。
CMake 路径优先取 local.properties 的 cmake.dir，其次取 PATH。
"""
from __future__ import annotations

import argparse
import os
import re
import shutil
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
LUA_DIR = ROOT / "third_party" / "LUA-HAL"
BUILD_DIR = LUA_DIR / "build-jni"
CMAKE_CACHE = BUILD_DIR / "CMakeCache.txt"
LOCAL_PROPERTIES = ROOT / "local.properties"
SMOKE = ROOT / "tools" / "lua_plugin_smoke.py"
UTIL_TEST = ROOT / "tools" / "lua_util_test.py"
BOARD_TEST = ROOT / "tools" / "board_games_test.py"
RPS_TEST = ROOT / "tools" / "rps_plugin_test.py"
METRO_INFO_TEST = ROOT / "tools" / "metro_info_test.py"
RPS_RULES_TEST = ROOT / "tools" / "rps_test.lua"
RPS_RULES_LUA = ROOT / "app/src/main/assets/plugins/rps/rps.lua"
JSON_LIB = ROOT / "app/src/main/assets/lua/plugin_json_lib.lua"

JAVA_EXE = "java.exe" if os.name == "nt" else "java"
CMAKE_EXE = "cmake.exe" if os.name == "nt" else "cmake"
CTEST_EXE = "ctest.exe" if os.name == "nt" else "ctest"


def step(title: str) -> None:
    print(f"\n==> {title}", flush=True)


def run(cmd: list[object], *, cwd: Path | None = None, env: dict[str, str] | None = None) -> int:
    text = [str(x) for x in cmd]
    print("+ " + " ".join(text), flush=True)
    return subprocess.run(text, cwd=str(cwd) if cwd else None, env=env).returncode


def require(ok: bool, message: str) -> None:
    if not ok:
        raise SystemExit(f"ERROR: {message}")


def has_java(home: Path) -> bool:
    return (home / "bin" / JAVA_EXE).is_file()


def resolve_java_home() -> Path:
    """返回 JDK 根目录；顺手修正指到 bin 的 JAVA_HOME。"""
    candidates: list[Path] = []

    raw = os.environ.get("JAVA_HOME", "").strip()
    if raw:
        p = Path(raw)
        if has_java(p):
            candidates.append(p)
        elif p.name.lower() == "bin" and has_java(p.parent):
            candidates.append(p.parent)

    on_path = shutil.which(JAVA_EXE)
    if on_path:
        java = Path(on_path).resolve()
        candidates.append(java.parent.parent)

    if os.name == "nt":
        for base in (Path("C:/Program Files/Java"), Path("C:/Program Files/Eclipse Adoptium")):
            if base.is_dir():
                candidates.extend(sorted(base.glob("jdk-*")))

    for c in candidates:
        if has_java(c):
            return c
    raise SystemExit(
        "ERROR: 找不到可用 JDK。请设置 JAVA_HOME 为 JDK 根目录（不是 bin），例如 "
        "C:/Program Files/Java/jdk-22"
    )


def resolve_cmake() -> tuple[Path, Path]:
    """返回 (cmake, ctest)。优先 local.properties 的 cmake.dir。"""
    candidates: list[Path] = []
    if LOCAL_PROPERTIES.is_file():
        m = re.search(r"^cmake\.dir=(.*)$", LOCAL_PROPERTIES.read_text(encoding="utf-8"), re.M)
        if m:
            val = m.group(1).strip().replace("\\:", ":").replace("\\\\", "/").replace("\\", "/")
            candidates.append(Path(val) / "bin")

    for name in (CMAKE_EXE, CTEST_EXE):
        found = shutil.which(name)
        if found:
            candidates.append(Path(found).resolve().parent)

    for d in candidates:
        cmake, ctest = d / CMAKE_EXE, d / CTEST_EXE
        if cmake.is_file() and ctest.is_file():
            return cmake, ctest
    raise SystemExit("ERROR: 找不到 cmake / ctest，请安装 CMake 或在 local.properties 配 cmake.dir")


def test_native(java_home: Path, *, no_configure: bool = False) -> None:
    require(LUA_DIR.is_dir(), f"缺少 vendored 引擎目录：{LUA_DIR}")
    cmake, ctest = resolve_cmake()
    env = os.environ.copy()
    env["JAVA_HOME"] = str(java_home)

    step("配置 / 构建 LUA-HAL native + JNI")
    if no_configure and CMAKE_CACHE.is_file():
        print("+ 复用已有 CMakeCache（--no-configure）", flush=True)
    else:
        require(shutil.which("ninja") is not None, "需要 Ninja：AGENTS.md 要求 Ninja + GCC，MSVC 不支持源码里的 __builtin_expect")
        rc = run(
            [
                cmake, "-S", LUA_DIR, "-B", BUILD_DIR, "-G", "Ninja",
                "-DCMAKE_BUILD_TYPE=Debug",
                "-DBUILD_TESTING=ON",
                "-DLUA_BUILD_TOOLS=ON",
                "-DLUA_BUILD_JNI=ON",
            ],
            env=env,
        )
        require(rc == 0, "CMake 配置失败")

    rc = run([cmake, "--build", BUILD_DIR, "--parallel"], env=env)
    require(rc == 0, "LUA-HAL 构建失败")

    step("运行 ctest（native + JNI 回归）")
    rc = run(
        [ctest, "--test-dir", BUILD_DIR, "--output-on-failure", "--no-tests=error"],
        env=env,
    )
    require(rc == 0, "ctest 失败")


def test_plugins(sample: str | None = None) -> None:
    require(SMOKE.is_file(), f"缺少插件冒烟脚本：{SMOKE}")
    require(UTIL_TEST.is_file(), f"缺少工具库单测：{UTIL_TEST}")
    lua_exe = BUILD_DIR / ("lua.exe" if os.name == "nt" else "lua")
    require(lua_exe.is_file(), f"缺少 {lua_exe}，请先跑 native 构建")

    step("运行公共工具库 Lua 单测")
    rc = run([sys.executable, UTIL_TEST], cwd=ROOT)
    require(rc == 0, "公共工具库 Lua 单测失败")

    step("运行内置插件 Lua 冒烟")
    cmd = [sys.executable, SMOKE]
    if sample:
        cmd.append(f"--sample={sample}")
    rc = run(cmd, cwd=ROOT)
    require(rc == 0, "插件 Lua 冒烟失败")

    step("运行棋类插件对弈测试（五子棋 + 象棋）")
    require(BOARD_TEST.is_file(), f"缺少棋类测试：{BOARD_TEST}")
    rc = run([sys.executable, BOARD_TEST], cwd=ROOT)
    require(rc == 0, "棋类插件对弈测试失败")

    step("运行石头剪刀布纯规则 Lua 单测")
    require(RPS_RULES_TEST.is_file(), f"缺少 RPS 规则单测：{RPS_RULES_TEST}")
    require(RPS_RULES_LUA.is_file(), f"缺少 RPS 规则脚本：{RPS_RULES_LUA}")
    rc = run([lua_exe, RPS_RULES_TEST, JSON_LIB, RPS_RULES_LUA], cwd=ROOT)
    require(rc == 0, "石头剪刀布纯规则单测失败")

    step("运行石头剪刀布插件状态机测试")
    require(RPS_TEST.is_file(), f"缺少 RPS 测试：{RPS_TEST}")
    rc = run([sys.executable, RPS_TEST], cwd=ROOT)
    require(rc == 0, "石头剪刀布插件测试失败")

    step("运行地铁信息查询测试（metro_info / 鸦岗端点 / 无链接）")
    require(METRO_INFO_TEST.is_file(), f"缺少地铁信息测试：{METRO_INFO_TEST}")
    rc = run([sys.executable, METRO_INFO_TEST], cwd=ROOT)
    require(rc == 0, "地铁信息查询测试失败")


def test_gradle(java_home: Path) -> None:
    step("运行 App 单元测试（manifest / 数据 / Room 迁移）")
    env = os.environ.copy()
    env["JAVA_HOME"] = str(java_home)
    gradle = ROOT / ("gradlew.bat" if os.name == "nt" else "gradlew")
    rc = run([gradle, ":app:testDebugUnitTest", "--no-daemon"], cwd=ROOT, env=env)
    require(rc == 0, "Gradle 单测失败")


def main() -> int:
    p = argparse.ArgumentParser(description="本机测试 LUA-HAL + 插件 Lua 脚本，不需要模拟器")
    p.add_argument("target", nargs="?", default="all", choices=("all", "native", "plugins", "gradle"))
    p.add_argument("--with-gradle", action="store_true", help="额外跑 Gradle testDebugUnitTest")
    p.add_argument("--sample", help="传给 lua_plugin_smoke.py 的工具参数 JSON")
    p.add_argument("--no-configure", action="store_true", help="已有 CMakeCache 时跳过 CMake 配置")
    args = p.parse_args()

    java_home = resolve_java_home()
    print(f"JAVA_HOME = {java_home}")

    if args.target in ("all", "native"):
        test_native(java_home, no_configure=args.no_configure)
    if args.target in ("all", "plugins"):
        test_plugins(args.sample)
    if args.target == "gradle" or args.with_gradle:
        test_gradle(java_home)

    step("全部通过")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
