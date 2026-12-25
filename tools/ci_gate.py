#!/usr/bin/env python3
"""CI 门禁：本地与 GitHub Actions（.github/workflows/ci.yml）共用的发布前检查。

任何一步失败都直接退出非零，`tools/release.py` 默认会先跑一遍本脚本，
所以「发版前过一遍 CI 门禁」不是靠自觉，而是脚本硬挡住。

检查项（按快慢排序，失败即停）：
1. 密钥与签名文件扫描：追踪文件里不能出现真实 `sk-...`，也不能混进 `.jks` / `.keystore`。
2. 版本文档一致：`app/build.gradle.kts` 的 `versionName` 必须与 README / AGENTS / 开发指南一致。
3. CLI 单测：`cargo test`（198 项）。
4. Lua 引擎 JNI 冒烟：Windows 上编 host 库并跑 `android-lua/host-test/run.sh`（61 项）。
5. 插件测试：公共工具库单测 + 12 个内置插件冒烟 + 棋类/RPS/地铁/位置天气。
6. 插件 release 编译：用 `luac54` 把每个插件入口编成字节码（校验 0x54 版本字节）。
7. App 单测：`./gradlew :app:testDebugUnitTest`（727 项）。

用法：
    python tools/ci_gate.py            # 本地默认走 --offline，复用已有缓存
    python tools/ci_gate.py --online   # 需要联网拉依赖时用（CI 里用这个）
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
IS_WIN = os.name == "nt"

# Windows 控制台 / CI runner 的 Python 默认不是 UTF-8（常见 cp1252 / cp936）：
# 第一步打印中文步骤标题就会 UnicodeEncodeError，这里把自身与子进程都固定在 UTF-8。
os.environ.setdefault("PYTHONUTF8", "1")
os.environ.setdefault("PYTHONIOENCODING", "utf-8")
for _stream in (sys.stdout, sys.stderr):
    if hasattr(_stream, "reconfigure"):
        _stream.reconfigure(encoding="utf-8", errors="replace")

JAVA_EXE = "java.exe" if IS_WIN else "java"
GRADLE = ROOT / ("gradlew.bat" if IS_WIN else "gradlew")

# 真实密钥最小长度门槛：占位符（sk-test / sk-mock / sk-xxx 等）远短于它。
KEY_RE = re.compile(r"sk-[A-Za-z0-9_-]{20,}")
KEY_ALLOW_WORDS = ("test", "mock", "xxx", "example", "fake", "dummy", "invalid")
BINARY_EXT = {
    ".png", ".jpg", ".jpeg", ".webp", ".gif", ".ico", ".bmp",
    ".so", ".dll", ".exe", ".dylib", ".jar", ".apk", ".zip", ".gz",
    ".db", ".bak", ".ttf", ".woff", ".woff2", ".class",
}
SECRET_EXT = {".jks", ".keystore", ".p12"}
SECRET_NAMES = {"keystore.properties", "local.properties"}
MAX_SCAN_BYTES = 2 * 1024 * 1024


def step(title: str) -> None:
    """打印步骤标题（立即刷新，CI 日志里不会错位）。"""
    print(f"\n==> {title}", flush=True)


def run(cmd: list[object], *, env: dict[str, str] | None = None, cwd: Path = ROOT) -> int:
    """打印并执行一条命令，返回退出码。"""
    text = [str(x) for x in cmd]
    print("+ " + " ".join(text), flush=True)
    return subprocess.run(text, cwd=str(cwd), env=env).returncode


def fail(message: str) -> None:
    """以 ERROR 前缀抛错退出。"""
    raise SystemExit(f"ERROR: {message}")


def cargo_env() -> dict[str, str]:
    """cargo 子进程环境：Windows 沙箱里系统临时目录可能不可写，指到工作区。"""
    env = os.environ.copy()
    if IS_WIN:
        tmp = ROOT / ".tmp-build" / "cargo-tmp"
        tmp.mkdir(parents=True, exist_ok=True)
        env["TMP"] = str(tmp)
        env["TEMP"] = str(tmp)
    return env


def has_java(home: Path) -> bool:
    """判断给定目录是否为含 java 可执行文件的 JDK 根目录。"""
    return (home / "bin" / JAVA_EXE).is_file()


def resolve_java_home() -> Path:
    """返回 JDK 根目录；支持修正指到 bin 的 JAVA_HOME。"""
    raw = os.environ.get("JAVA_HOME", "").strip()
    candidates: list[Path] = []
    if raw:
        p = Path(raw)
        if has_java(p):
            candidates.append(p)
        elif p.name.lower() == "bin" and has_java(p.parent):
            candidates.append(p.parent)
    on_path = shutil.which(JAVA_EXE)
    if on_path:
        candidates.append(Path(on_path).resolve().parent.parent)
    if IS_WIN:
        for base in (Path("C:/Program Files/Android/Android Studio/jbr"),
                     Path("C:/Program Files/Java"),
                     Path("C:/Program Files/Eclipse Adoptium")):
            if has_java(base):
                candidates.append(base)
            elif base.is_dir():
                candidates.extend(sorted(base.glob("jdk-*")))
    for c in candidates:
        if has_java(c):
            return c
    fail("找不到可用 JDK：设置 JAVA_HOME 为 JDK 根目录（不是 bin）")
    raise AssertionError("unreachable")


def java_env(java_home: Path) -> dict[str, str]:
    """带 JAVA_HOME 的子进程环境。"""
    env = os.environ.copy()
    env["JAVA_HOME"] = str(java_home)
    return env


# ---------- 1. 密钥与签名文件扫描 ----------


def check_secrets() -> None:
    """扫描全部追踪文件，拦下真实密钥与签名材料。"""
    step("密钥与签名文件扫描")
    raw = subprocess.run(
        ["git", "-C", str(ROOT), "ls-files", "-z"],
        capture_output=True, check=True,
    ).stdout
    files = [p for p in raw.decode("utf-8").split("\0") if p]
    if not files:
        fail("git ls-files 返回空，不在仓库里？")
    violations: list[str] = []
    for rel in files:
        path = ROOT / rel
        name = path.name.lower()
        ext = path.suffix.lower()
        if ext in SECRET_EXT or name in SECRET_NAMES:
            violations.append(f"{rel}: 签名/本机配置文件不应入库")
            continue
        if ext in BINARY_EXT or not path.is_file():
            continue
        try:
            if path.stat().st_size > MAX_SCAN_BYTES:
                continue
            text = path.read_text(encoding="utf-8", errors="ignore")
        except OSError:
            continue
        for m in KEY_RE.finditer(text):
            token = m.group(0).lower()
            if any(w in token for w in KEY_ALLOW_WORDS):
                continue
            violations.append(f"{rel}: 发现疑似真实 API Key（已隐藏具体值）")
    if violations:
        fail("密钥门禁未通过：\n  - " + "\n  - ".join(violations))
    print(f"扫描 {len(files)} 个追踪文件，未发现真实密钥或签名材料", flush=True)


# ---------- 2. 版本口径一致 ----------


def check_versions() -> None:
    """versionName 与三处文档口径必须一致，避免发完版才发现文案没改。"""
    step("版本文档一致性")
    build = (ROOT / "app" / "build.gradle.kts").read_text(encoding="utf-8")
    m = re.search(r'versionName\s*=\s*"([^"]+)"', build)
    if not m:
        fail("app/build.gradle.kts 里没找到 versionName")
    version = m.group(1)
    expected = [
        ("README.md", f"当前版本 **{version}**"),
        ("AGENTS.md", f"版本 **{version}**"),
        ("doc/02-开发指南.md", f"| 版本 | {version}（"),
    ]
    missing: list[str] = []
    for rel, needle in expected:
        p = ROOT / rel
        if not p.is_file() or needle not in p.read_text(encoding="utf-8"):
            missing.append(rel)
    if missing:
        fail(
            f"版本文档不一致：app/build.gradle.kts 是 {version}，"
            f"以下文件未同步：{', '.join(missing)}"
        )
    print(f"版本口径一致：{version}", flush=True)


# ---------- 3~7 编译与测试 ----------


def offline_flag(online: bool) -> list[str]:
    """未显式 --online 且不在 CI 里时加 --offline，本地复用缓存更快。"""
    return [] if online or os.environ.get("CI") else ["--offline"]


def check_cli_tests(online: bool) -> None:
    """CLI（Rust）全量单测。"""
    step("CLI 单测（cargo test）")
    cmd: list[object] = ["cargo", "test", "--manifest-path", str(ROOT / "cli" / "Cargo.toml")]
    cmd += offline_flag(online)
    rc = run(cmd, env=cargo_env())
    if rc != 0:
        fail("CLI 单测失败")


def ensure_bin(bin_name: str, online: bool) -> Path:
    """确保 android-lua 的辅助二进制（lua54 / luac54）存在，缺失时用 cargo 构建。"""
    target = ROOT / "android-lua" / "target" / "release" / (bin_name + (".exe" if IS_WIN else ""))
    if target.is_file():
        return target
    cmd: list[object] = [
        "cargo", "build", "--release", "--bin", bin_name,
        "--manifest-path", str(ROOT / "android-lua" / "Cargo.toml"),
    ]
    cmd += offline_flag(online)
    rc = run(cmd, env=cargo_env())
    if rc != 0 or not target.is_file():
        fail(f"构建 {bin_name} 失败")
    return target


def check_lua_host_tests(java_home: Path, online: bool) -> None:
    """Lua 引擎 host JNI 冒烟：Windows 上编 host 库并跑 host-test/run.sh。"""
    step("Lua 引擎 JNI 冒烟（host-test）")
    build: list[object] = [
        "cargo", "build", "--release",
        "--manifest-path", str(ROOT / "android-lua" / "Cargo.toml"),
    ]
    build += offline_flag(online)
    rc = run(build, env=cargo_env())
    if rc != 0:
        fail("android-lua host 库构建失败")
    if not IS_WIN:
        print("非 Windows：JNI host-test 依赖 lua_hal_jni.dll，本步跳过", flush=True)
        return
    bash = shutil.which("bash")
    if not bash:
        for cand in (Path("C:/Program Files/Git/bin/bash.exe"),
                     Path("C:/Program Files/Git/usr/bin/bash.exe")):
            if cand.is_file():
                bash = str(cand)
                break
    if not bash:
        fail("找不到 bash，无法运行 android-lua/host-test/run.sh（装 Git for Windows）")
    env = java_env(java_home)
    # host-test/run.sh 直接调 javac / java：把 JDK bin 放进 PATH，别依赖系统 PATH 恰好在
    env["PATH"] = str(java_home / "bin") + os.pathsep + env.get("PATH", "")
    rc = run([bash, str(ROOT / "android-lua" / "host-test" / "run.sh")], env=env)
    if rc != 0:
        fail("Lua 引擎 JNI 冒烟失败")


def check_plugin_tests(java_home: Path, online: bool) -> None:
    """Lua 插件技术栈测试：工具库、12 插件冒烟、棋类 / RPS / 地铁 / 位置天气。"""
    step("Lua 插件测试（tools/test_lua_stack.py plugins）")
    ensure_bin("lua54", online)
    env = cargo_env()
    env["JAVA_HOME"] = str(java_home)
    rc = run([sys.executable, "tools/test_lua_stack.py", "plugins"], env=env)
    if rc != 0:
        fail("Lua 插件测试失败")


def check_plugin_compile(online: bool) -> None:
    """按 release 模式编译全部插件入口，校验字节码版本字节。"""
    step("插件 release 字节码编译")
    ensure_bin("luac54", online)
    rc = run([sys.executable, "tools/build_plugins.py", "release"], env=cargo_env())
    if rc != 0:
        fail("插件 release 字节码编译失败")


def check_app_tests(java_home: Path, online: bool) -> None:
    """App 全量单元测试。"""
    step("App 单测（:app:testDebugUnitTest）")
    cmd: list[object]
    if IS_WIN:
        cmd = ["cmd", "/c", str(GRADLE), ":app:testDebugUnitTest", "--console=plain", "--no-daemon"]
    else:
        cmd = [str(GRADLE), ":app:testDebugUnitTest", "--console=plain", "--no-daemon"]
    cmd += offline_flag(online)
    rc = run(cmd, env=java_env(java_home))
    if rc != 0:
        fail("App 单测失败")


def main() -> int:
    """依次执行全部门禁检查，全部通过返回 0。"""
    parser = argparse.ArgumentParser(description="AiCompanion CI 门禁（发布前必过）")
    parser.add_argument("--online", action="store_true", help="不传 --offline，允许联网拉依赖")
    args = parser.parse_args()

    java_home = resolve_java_home()
    print(f"JAVA_HOME = {java_home}", flush=True)

    steps = [
        ("secrets", lambda: check_secrets()),
        ("versions", lambda: check_versions()),
        ("cli", lambda: check_cli_tests(args.online)),
        ("lua-host", lambda: check_lua_host_tests(java_home, args.online)),
        ("plugins", lambda: check_plugin_tests(java_home, args.online)),
        ("plugin-compile", lambda: check_plugin_compile(args.online)),
        ("app", lambda: check_app_tests(java_home, args.online)),
    ]
    for _, fn in steps:
        fn()
    step("CI 门禁通过")
    print(f"共 {len(steps)} 项检查全部通过", flush=True)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
