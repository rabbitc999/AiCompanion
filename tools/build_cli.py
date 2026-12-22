#!/usr/bin/env python3
"""构建 CLI 的浏览器扫码登录页资源，并按需编译 Rust 二进制。

用法（在仓库任意目录）：
    python tools/build_cli.py              # 构建登录页资源 + cargo build --offline
    python tools/build_cli.py --release    # 同上，cargo build --release
    python tools/build_cli.py --web-only   # 只构建 cli/web 资源（不改 Rust 二进制）
    python tools/build_cli.py --online     # cargo 不加 --offline

登录页源码在 cli/web/：
    login.html   页面骨架（含 __TOKEN_JSON__ 占位符，由 Rust 端替换成本机 token）
    login.css    样式
    login.ts     前端逻辑（TypeScript，仅使用可擦除语法）
产物写到 cli/web/dist/（被 Rust 以 include_str! 编译期嵌入，需要入库）：
    login.js     由 login.ts 去掉类型后生成（优先用 Node 内置 stripTypeScriptTypes，
                 不引入 npm 依赖；没有新 Node 时回退 tsc）
    login.css    从 login.css 原样复制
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


def run(cmd: list[str], cwd: Path | None = None, env: dict[str, str] | None = None) -> None:
    print("+", " ".join(str(c) for c in cmd))
    subprocess.run(cmd, cwd=str(cwd) if cwd else None, env=env, check=True)


def build_ts() -> None:
    src = WEB / "login.ts"
    out = DIST / "login.js"
    if not src.exists():
        raise SystemExit(f"缺少 {src}")
    node = shutil.which("node")
    tsc = shutil.which("tsc")
    errors: list[str] = []
    if node:
        try:
            run([node, "--no-warnings", "-e", _NODE_STRIP, str(src), str(out)])
            # 语法自检：拼错括号/非法语法在这里暴露
            run([node, "--check", str(out)])
            print(f"[web] TS -> JS 完成（node stripTypeScriptTypes）：{out.relative_to(ROOT)}")
            return
        except subprocess.CalledProcessError as e:
            errors.append(f"node stripTypeScriptTypes 失败：{e}")
    if tsc:
        try:
            run([tsc, "--target", "ES2020", "--lib", "ES2020,DOM", "--skipLibCheck",
                 "--outFile", str(out), str(src)])
            print(f"[web] TS -> JS 完成（tsc）：{out.relative_to(ROOT)}")
            return
        except subprocess.CalledProcessError as e:
            errors.append(f"tsc 失败：{e}")
    if out.exists() and out.stat().st_mtime >= src.stat().st_mtime:
        print(f"[web] 未找到 Node/tsc，沿用已构建且不旧的 {out.relative_to(ROOT)}")
        return
    detail = "\n".join(errors) if errors else "未找到 node 或 tsc"
    raise SystemExit(
        "无法编译 login.ts：需要 Node >= 22.13（内置 stripTypeScriptTypes）或全局 tsc。\n" + detail
    )


def build_web() -> None:
    DIST.mkdir(parents=True, exist_ok=True)
    build_ts()
    css_src = WEB / "login.css"
    css_out = DIST / "login.css"
    if not css_src.exists():
        raise SystemExit(f"缺少 {css_src}")
    shutil.copyfile(css_src, css_out)
    print(f"[web] CSS 复制完成：{css_out.relative_to(ROOT)}")

    # 基本自检：HTML 必须引用外部样式/脚本，并保留 token 占位符
    html = (WEB / "login.html").read_text(encoding="utf-8")
    for needle in ("/assets/login.css", "/assets/login.js", "__TOKEN_JSON__"):
        if needle not in html:
            raise SystemExit(f"login.html 缺少必需内容：{needle}")
    js = (DIST / "login.js").read_text(encoding="utf-8")
    if not js.strip():
        raise SystemExit("login.js 为空")
    print("[web] 资源自检通过（HTML 引用 /assets/login.css 与 /assets/login.js，token 占位符存在）")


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
    ap = argparse.ArgumentParser(description="构建 CLI 登录页资源并编译 Rust 二进制")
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
