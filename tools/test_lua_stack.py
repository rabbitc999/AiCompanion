#!/usr/bin/env python3
"""本机一键测试 Lua 插件技术栈（mlua Lua 5.4 解释器 + 内置插件脚本）。

不需要模拟器，也不需要真机。分两层：

1. Lua 脚本：tools/lua_util_test.py 断言公共工具库；tools/lua_plugin_smoke.py
   用 android-lua 的 lua54 加载全部内置插件的 main.lua，验证 spec()/handle()/on_prompt()；
   tools/board_games_test.py 跑五子棋 / 象棋对弈；tools/rps_test.lua 跑猜拳纯规则；
   tools/rps_plugin_test.py 跑猜拳状态机钩子流程；tools/metro_info_test.py 跑地铁查询。
2. App 单测（可选 --with-gradle）：跑 Gradle testDebugUnitTest，
   校验 manifest / README / moduleDependencies / 十二城地铁数据。

lua54 与 App 的 JNI 引擎、release 字节码工具 luac54 共用同一个 mlua + vendored
Lua 5.4 crate，完全是同一套引擎与标准库；脚本缺失时会自动 cargo build。

用法（在仓库根目录执行）：

    python tools/test_lua_stack.py                 # 插件脚本
    python tools/test_lua_stack.py plugins         # 只跑插件脚本
    python tools/test_lua_stack.py plugins --sample='{"city":"上海",...}'
    python tools/test_lua_stack.py all --with-gradle   # 插件脚本 + Gradle 单测

Windows 上脚本会自动修正 JAVA_HOME：如果它误指到 `.../bin`，
会回退到父目录；也支持从 PATH / `C:/Program Files/Java/*` 自动发现。
"""
from __future__ import annotations

import argparse
import os
import shutil
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
ANDROID_LUA = ROOT / "android-lua"
LUA_EXE = ANDROID_LUA / "target" / "release" / ("lua54.exe" if os.name == "nt" else "lua54")
CARGO_EXE = "cargo.exe" if os.name == "nt" else "cargo"
LOCAL_PROPERTIES = ROOT / "local.properties"
SMOKE = ROOT / "tools" / "lua_plugin_smoke.py"
UTIL_TEST = ROOT / "tools" / "lua_util_test.py"
BOARD_TEST = ROOT / "tools" / "board_games_test.py"
RPS_TEST = ROOT / "tools" / "rps_plugin_test.py"
METRO_INFO_TEST = ROOT / "tools" / "metro_info_test.py"
LOCATION_WEATHER_TEST = ROOT / "tools" / "location_weather_test.py"
RPS_RULES_TEST = ROOT / "tools" / "rps_test.lua"
RPS_RULES_LUA = ROOT / "plugins/rps/rps.lua"
JSON_LIB = ROOT / "app/src/main/assets/lua/plugin_json_lib.lua"

JAVA_EXE = "java.exe" if os.name == "nt" else "java"


def step(title: str) -> None:
    """打印一个测试步骤标题（立即刷新）。"""
    print(f"\n==> {title}", flush=True)


def run(cmd: list[object], *, cwd: Path | None = None, env: dict[str, str] | None = None) -> int:
    """打印并执行命令，返回退出码；cwd/env 可选。"""
    text = [str(x) for x in cmd]
    print("+ " + " ".join(text), flush=True)
    return subprocess.run(text, cwd=str(cwd) if cwd else None, env=env).returncode


def require(ok: bool, message: str) -> None:
    """前置条件不满足时以 ERROR 退出进程。"""
    if not ok:
        raise SystemExit(f"ERROR: {message}")


def has_java(home: Path) -> bool:
    """判断给定目录是否为含 java 可执行文件的 JDK 根目录。"""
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


def ensure_lua54() -> None:
    """确保 lua54 解释器存在；缺失时用 cargo 构建（与引擎同一 crate）。"""
    if LUA_EXE.is_file():
        print(f"+ 复用已有解释器 {LUA_EXE}", flush=True)
        return
    require(shutil.which(CARGO_EXE) is not None, "需要 Rust cargo 才能构建 lua54")
    step("构建 lua54 解释器（mlua vendored Lua 5.4）")
    env = os.environ.copy()
    # Windows 沙箱里 vendored Lua 编译可能因系统临时目录不可写失败，指到工作区。
    tmp = ROOT / ".tmp-build" / "cargo-tmp"
    tmp.mkdir(parents=True, exist_ok=True)
    env["TMP"] = str(tmp)
    env["TEMP"] = str(tmp)
    rc = run([CARGO_EXE, "build", "--release", "--bin", "lua54", "--offline"], cwd=ANDROID_LUA, env=env)
    require(rc == 0, "lua54 构建失败")
    require(LUA_EXE.is_file(), f"构建后仍找不到 {LUA_EXE}")


def test_plugins(sample: str | None = None) -> None:
    """依次运行工具库单测、插件冒烟、棋类/RPS/地铁/位置天气等测试；sample 传给冒烟脚本。"""
    ensure_lua54()
    require(SMOKE.is_file(), f"缺少插件冒烟脚本：{SMOKE}")
    require(UTIL_TEST.is_file(), f"缺少工具库单测：{UTIL_TEST}")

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
    rc = run([LUA_EXE, RPS_RULES_TEST, JSON_LIB, RPS_RULES_LUA], cwd=ROOT)
    require(rc == 0, "石头剪刀布纯规则单测失败")

    step("运行石头剪刀布插件状态机测试")
    require(RPS_TEST.is_file(), f"缺少 RPS 测试：{RPS_TEST}")
    rc = run([sys.executable, RPS_TEST], cwd=ROOT)
    require(rc == 0, "石头剪刀布插件测试失败")

    step("运行地铁信息查询测试（metro_info / 鸦岗端点 / 无链接）")
    require(METRO_INFO_TEST.is_file(), f"缺少地铁信息测试：{METRO_INFO_TEST}")
    rc = run([sys.executable, METRO_INFO_TEST], cwd=ROOT)
    require(rc == 0, "地铁信息查询测试失败")

    step("运行位置天气测试（离线反查 / 位移触发刷新 / 缓存优先 / 城市天气工具）")
    require(LOCATION_WEATHER_TEST.is_file(), f"缺少位置天气测试：{LOCATION_WEATHER_TEST}")
    rc = run([sys.executable, LOCATION_WEATHER_TEST], cwd=ROOT)
    require(rc == 0, "位置天气测试失败")


def test_gradle(java_home: Path) -> None:
    """用指定 JDK 运行 Gradle 的 testDebugUnitTest 单元测试。"""
    step("运行 App 单元测试（manifest / 数据 / Room 迁移）")
    env = os.environ.copy()
    env["JAVA_HOME"] = str(java_home)
    gradle = ROOT / ("gradlew.bat" if os.name == "nt" else "gradlew")
    rc = run([gradle, ":app:testDebugUnitTest", "--no-daemon"], cwd=ROOT, env=env)
    require(rc == 0, "Gradle 单测失败")


def main() -> int:
    """解析目标参数，按需运行插件测试与 Gradle 单测，返回退出码。"""
    p = argparse.ArgumentParser(description="本机测试 Lua 插件脚本，不需要模拟器")
    p.add_argument("target", nargs="?", default="all", choices=("all", "plugins", "gradle"))
    p.add_argument("--with-gradle", action="store_true", help="额外跑 Gradle testDebugUnitTest")
    p.add_argument("--sample", help="传给 lua_plugin_smoke.py 的工具参数 JSON")
    args = p.parse_args()

    java_home = resolve_java_home()
    print(f"JAVA_HOME = {java_home}")

    if args.target in ("all", "plugins"):
        test_plugins(args.sample)
    if args.target == "gradle" or args.with_gradle:
        test_gradle(java_home)

    step("全部通过")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
