#!/usr/bin/env python3
"""把项目根 `plugins/`（源码真相源）构建到 `app/src/main/assets/plugins/`（随 APK 打包）。

两种构建模式：

- debug（默认）：原样复制源码，manifest.entry 保持 main.lua。方便本地调试、看 Lua 行号。
- release：用 Lua 5.4 的 luac54 把每个插件的入口 main.lua 编译成 main.luac 字节码，
  并把 manifest.entry 改写为 main.luac；其余文件（模块 .lua、SKILL.md、README.md、
  icon.svg、data/）原样复制。

为什么 release 只编译入口、不编译 require 的模块：
  - 模块加载走 `host_read_asset() -> load(source)` 的文本通道（见 plugin_module_loader.lua），
    字节码是二进制，经 UTF-8 字符串传递会损坏，所以模块必须保持 .lua 源码；
  - 入口是各插件主逻辑所在，编译它已达到「编译后运行」的目的。

字节码与引擎版本严格绑定：Android 引擎是 android-lua/（Rust + mlua vendored Lua 5.4），
CLI 也是同一套 Lua 5.4，两端字节码格式统一。必须用 android-lua/target/release/luac54
（由 `cargo build --release --bin luac54` 构建，和 JNI 引擎共用 crate），字节码版本字节 0x54。

用法：
    python tools/build_plugins.py            # 默认 debug
    python tools/build_plugins.py debug
    python tools/build_plugins.py release
    python tools/build_plugins.py release --luac /path/to/luac54
"""

from __future__ import annotations

import argparse
import json
import os
import shutil
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
SRC = ROOT / "plugins"
DST = ROOT / "app" / "src" / "main" / "assets" / "plugins"

# luac 候选路径：优先 android-lua/ 的 Lua 5.4 编译器，其次环境变量/PATH。
# 与 JNI 引擎共用 mlua crate，字节码版本字节必然是 0x54。
LUAC_CANDIDATES = [
    ROOT / "android-lua" / "target" / "release" / "luac54.exe",
    ROOT / "android-lua" / "target" / "release" / "luac54",
]

# Lua 5.4 字节码签名：ESC 'L' 'u' 'a' + 版本字节 0x54。
# 校验版本字节，防止误用别的 Lua 版本编出无法装载的字节码。
BYTECODE_MAGIC = b"\x1bLuaT"


def find_luac(explicit: str | None) -> Path | None:
    """查找 luac54 编译器：显式路径 → LUAC 环境变量 → 候选路径 → PATH；找不到返回 None。"""
    if explicit:
        p = Path(explicit)
        return p if p.is_file() else None
    env = os.environ.get("LUAC")
    if env:
        p = Path(env)
        if p.is_file():
            return p
    for c in LUAC_CANDIDATES:
        if c.is_file():
            return c
    found = shutil.which("luac")
    return Path(found) if found else None


def ensure_source() -> list[Path]:
    """校验插件源码目录存在且含 manifest，返回按名称排序的插件目录列表。"""
    if not SRC.is_dir():
        raise SystemExit(f"插件源码目录不存在: {SRC}")
    plugins = sorted(p for p in SRC.iterdir() if p.is_dir() and (p / "manifest.json").is_file())
    if not plugins:
        raise SystemExit(f"没有找到任何含 manifest.json 的插件: {SRC}")
    return plugins


def clean_dest() -> None:
    """清空并重建 assets 插件目标目录，避免残留旧插件文件。"""
    if DST.exists():
        shutil.rmtree(DST)
    DST.mkdir(parents=True, exist_ok=True)


def read_manifest(path: Path) -> dict:
    """读取并解析 manifest.json；文件缺失或 JSON 非法时退出并报错。"""
    try:
        return json.loads(path.read_text(encoding="utf-8"))
    except (OSError, ValueError) as e:
        raise SystemExit(f"读取 manifest 失败 {path}: {e}")


def write_manifest(path: Path, data: dict) -> None:
    """以格式化 UTF-8 JSON 写回 manifest（保留中文、末尾补换行）。"""
    path.write_text(json.dumps(data, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")


def compile_entry(luac: Path, lua_file: Path, out_file: Path, staging: Path) -> None:
    """用 luac 把入口编译为字节码；失败时带插件名给出明确错误。

    字节码先让 luac 写到工作区内的 staging 目录，再由 Python 搬到 assets：
    - 不能走 stdout：Windows 下 C stdout 是文本模式，会把字节码里的 0x0A 写成 0x0D0A，损坏 chunk；
    - 不直接写 assets：部分沙箱/权限环境下 luac 直接 open 仓库内路径会被拒；
    - staging 用工作区路径（非 /tmp），保证 luac 有写权限，落盘前校验签名。
    """
    staging.mkdir(parents=True, exist_ok=True)
    staged = staging / (lua_file.parent.name + ".luac")
    if staged.exists():
        staged.unlink()
    proc = subprocess.run(
        [str(luac), "-o", str(staged), str(lua_file)],
        capture_output=True,
    )
    if proc.returncode != 0 or not staged.is_file():
        detail = (proc.stderr or proc.stdout or b"").decode("utf-8", errors="replace").strip()
        raise SystemExit(f"luac 编译失败 {lua_file}:\n{detail}")
    blob = staged.read_bytes()
    if not blob.startswith(BYTECODE_MAGIC):
        version = blob[4:5]
        raise SystemExit(
            f"编译产物不是 Lua 5.4 字节码: {lua_file}（前 5 字节 {blob[:5]!r}，"
            f"期望 {BYTECODE_MAGIC!r}）。当前引擎是 mlua vendored Lua 5.4，"
            f"请用 android-lua/target/release/luac54（cargo build --release --bin luac54）。"
        )
    shutil.copyfile(staged, out_file)


def build(mode: str, luac_explicit: str | None) -> None:
    """按 mode（debug/release）把源码插件构建到 assets；release 下编译入口并改写 manifest。"""
    plugins = ensure_source()
    luac = None
    if mode == "release":
        luac = find_luac(luac_explicit)
        if luac is None:
            raise SystemExit(
                "release 构建需要 luac54（Lua 5.4），未找到。\n"
                "  1) 先构建：cd android-lua && cargo build --release --bin luac54\n"
                "  2) 或用 --luac 指定路径 / 设置环境变量 LUAC"
            )
        print(f"[build_plugins] luac = {luac}")

    clean_dest()
    staging = ROOT / ".tmp-build" / "plugins-luac"
    if staging.exists():
        shutil.rmtree(staging)
    compiled = 0
    for src in plugins:
        dst = DST / src.name
        shutil.copytree(src, dst)
        manifest_path = dst / "manifest.json"
        manifest = read_manifest(manifest_path)
        entry = manifest.get("entry") or "main.lua"
        if not entry.endswith(".lua"):
            # 兼容已经是 .luac 的第三方声明：release 下重编，debug 下原样保留。
            if mode == "release" and entry.endswith(".luac"):
                entry = entry[:-5] + ".lua"
            else:
                print(f"[build_plugins] {src.name}: entry={entry}，跳过编译")
                continue
        lua_file = dst / entry
        if mode == "debug":
            continue
        # release：编译入口并改写 manifest
        if not lua_file.is_file():
            raise SystemExit(f"{src.name}: 入口文件不存在 {lua_file}")
        out_file = dst / (entry[:-4] + ".luac")
        compile_entry(luac, lua_file, out_file, staging)
        lua_file.unlink()  # 源码不进 release 包
        manifest["entry"] = out_file.name
        write_manifest(manifest_path, manifest)
        compiled += 1
        print(f"[build_plugins] {src.name}: {entry} -> {out_file.name}")

    if staging.exists():
        shutil.rmtree(staging)
    total = len(plugins)
    print(
        f"[build_plugins] mode={mode} 插件 {total} 个，编译入口 {compiled} 个，"
        f"输出 -> {DST.relative_to(ROOT)}"
    )


def main() -> int:
    """解析命令行模式与 luac 路径，执行构建并返回退出码。"""
    parser = argparse.ArgumentParser(description="构建内置插件到 assets（debug 源码 / release 字节码）")
    parser.add_argument("mode", nargs="?", choices=["debug", "release"], default="debug",
                        help="构建模式：debug（默认，源码）或 release（字节码）")
    parser.add_argument("--luac", default=None,
                        help="显式指定 luac 路径（release 用）；也可用环境变量 LUAC")
    args = parser.parse_args()
    build(args.mode, args.luac)
    return 0


if __name__ == "__main__":
    sys.exit(main())
