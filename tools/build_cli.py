#!/usr/bin/env python3
"""构建 CLI 的浏览器管理台页面资源，并按需编译 Rust 二进制。

用法（在仓库任意目录）：
    python tools/build_cli.py              # 构建前端资源 + cargo build --offline
    python tools/build_cli.py --release    # 同上，cargo build --release
    python tools/build_cli.py --web-only   # 只构建 cli/web 资源（不改 Rust 二进制）
    python tools/build_cli.py --online     # cargo 不加 --offline

页面源码在 cli/web/：
    admin.html / admin.css / admin.ts     -> /            用户管理台（含 QQ / 微信扫码登录）
HTML 含 __TOKEN_JSON__ 占位符，由 Rust 端替换成本机 token；JS 从 window.__ADMIN_TOKEN__ 读取。
产物写到 cli/web/dist/（被 Rust 以 include_str! 编译期嵌入，需要入库）：
    admin.js / admin.css
JS 由 TypeScript 去掉类型后生成（优先用 Node 内置 stripTypeScriptTypes，
不引入 npm 依赖；没有新 Node 时回退 tsc）。
"""

from __future__ import annotations

import argparse
import os
import shutil
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
CLI = ROOT / "cli"
WEB = CLI / "web"
DIST = WEB / "dist"

# 用 Node 22.13+ 内置的 TypeScript 类型剥离 API，无需安装 typescript/npm 包。
_NODE_STRIP = r"""
const fs = require('fs');
const { stripTypeScriptTypes } = require('node:module');
const src = fs.readFileSync(process.argv[1], 'utf8');
const out = stripTypeScriptTypes(src, { mode: 'strip' });
fs.writeFileSync(process.argv[2], out);
"""

# 唯一用户管理台页面；扫码登录已并入「机器人管理」，不再单独构建登录页。
PAGES = ("admin",)


# ---- 命令执行与前端资源构建 ----

def run(cmd: list[str], cwd: Path | None = None, env: dict[str, str] | None = None) -> None:
    print("+", " ".join(str(c) for c in cmd))
    subprocess.run(cmd, cwd=str(cwd) if cwd else None, env=env, check=True)


def build_ts(name: str, node: str | None, tsc: str | None) -> None:
    src = WEB / f"{name}.ts"
    out = DIST / f"{name}.js"
    if not src.exists():
        raise SystemExit(f"缺少 {src}")
    errors: list[str] = []
    if node:
        try:
            run([node, "--no-warnings", "-e", _NODE_STRIP, str(src), str(out)])
            # 语法自检：拼错括号/非法语法在这里暴露
            run([node, "--check", str(out)])
            print(f"[web] {name}.ts -> JS 完成（node stripTypeScriptTypes）：{out.relative_to(ROOT)}")
            return
        except subprocess.CalledProcessError as e:
            errors.append(f"node stripTypeScriptTypes 失败：{e}")
    if tsc:
        try:
            run([tsc, "--target", "ES2020", "--lib", "ES2020,DOM", "--skipLibCheck",
                 "--outFile", str(out), str(src)])
            print(f"[web] {name}.ts -> JS 完成（tsc）：{out.relative_to(ROOT)}")
            return
        except subprocess.CalledProcessError as e:
            errors.append(f"tsc 失败：{e}")
    if out.exists() and out.stat().st_mtime >= src.stat().st_mtime:
        print(f"[web] 未找到 Node/tsc，沿用已构建且不旧的 {out.relative_to(ROOT)}")
        return
    detail = "\n".join(errors) if errors else "未找到 node 或 tsc"
    raise SystemExit(
        f"无法编译 {name}.ts：需要 Node >= 22.13（内置 stripTypeScriptTypes）或全局 tsc。\n" + detail
    )


def build_web() -> None:
    DIST.mkdir(parents=True, exist_ok=True)
    node = shutil.which("node")
    tsc = shutil.which("tsc")
    for name in PAGES:
        build_ts(name, node, tsc)
        css_src = WEB / f"{name}.css"
        css_out = DIST / f"{name}.css"
        if not css_src.exists():
            raise SystemExit(f"缺少 {css_src}")
        shutil.copyfile(css_src, css_out)
        print(f"[web] CSS 复制完成：{css_out.relative_to(ROOT)}")

        html = (WEB / f"{name}.html").read_text(encoding="utf-8")
        for needle in (f"/assets/{name}.css", f"/assets/{name}.js", "__TOKEN_JSON__"):
            if needle not in html:
                raise SystemExit(f"{name}.html 缺少必需内容：{needle}")
        js = (DIST / f"{name}.js").read_text(encoding="utf-8")
        if not js.strip():
            raise SystemExit(f"{name}.js 为空")
    print("[web] 资源自检通过（管理台引用独立 CSS/JS，token 占位符存在）")


# ---- Rust 二进制编译（TMP/TEMP 指到 cli/target/tmp，规避 Windows 临时目录权限问题）----

def build_rust(release: bool, offline: bool) -> None:
    env = os.environ.copy()
    tmp = CLI / "target" / "tmp"
    try:
        tmp.mkdir(parents=True, exist_ok=True)
        env["TMP"] = str(tmp)
        env["TEMP"] = str(tmp)
    except OSError:
        pass
    cargo = shutil.which("cargo")
    if not cargo:
        raise SystemExit("未找到 cargo，无法编译 Rust 二进制（可加 --web-only 只构建前端资源）")
    cmd = [cargo, "build"]
    if release:
        cmd.append("--release")
    if offline:
        cmd.append("--offline")
    run(cmd, cwd=CLI, env=env)


def main() -> int:
    ap = argparse.ArgumentParser(description="构建 CLI 管理台资源并编译 Rust 二进制")
    ap.add_argument("--release", action="store_true", help="cargo build --release")
    ap.add_argument("--web-only", action="store_true", help="只构建 cli/web 资源，不跑 cargo build")
    ap.add_argument("--online", action="store_true", help="cargo build 不使用 --offline")
    args = ap.parse_args()

    build_web()
    if args.web_only:
        return 0
    build_rust(release=args.release, offline=not args.online)
    return 0


if __name__ == "__main__":
    try:
        raise SystemExit(main())
    except subprocess.CalledProcessError as exc:
        print(f"构建失败：{exc}", file=sys.stderr)
        raise SystemExit(exc.returncode or 1)
