#!/usr/bin/env bash
# 一键编译 + 安装到手机（真机 / 模拟器都行）。
#
# 用法：
#   tools/install.sh                     # 默认 debug：完整构建 → 安装 → 拉起
#   tools/install.sh --release           # release：插件编成字节码，完整构建 → 安装
#   tools/install.sh --release --build-only  # 只构建 release APK，不碰手机
#   tools/install.sh -s 998f7aff         # 指定设备（同时连着模拟器和真机时必须指定）
#   tools/install.sh --no-prebuild       # 跳过 Rust .so / 插件资源，只跑 Gradle（只改了 Kotlin 时用）
#   tools/install.sh --no-build          # 跳过全部编译，直接装现有 APK
#   tools/install.sh --no-launch         # 装完不拉起 App
#   tools/install.sh --log               # 装完清一次 logcat 并跟本应用进程日志（Ctrl-C 退出）
#   tools/install.sh -h                  # 显示本帮助
#
# 当前构建链（和老版本不同，别漏步）：
#   1. android-lua/build.sh        交叉编译 Rust/mlua 引擎 → app/src/main/jniLibs/<abi>/*.so
#   2. tools/build_plugins.py      debug 复制源码 / release 用 luac54 编 main.luac
#   3. Gradle assembleDebug / assembleRelease 打包
# release 第 2 步需要 luac54（cargo build --release --bin luac54），脚本会自动构建。
#
# 这台机器上的两个坑，脚本已经替你处理：
# 1. 系统 JDK 22 不能用来跑 Gradle，必须用 Android Studio 自带的 jbr；
# 2. Git Bash 会把 adb 参数里的路径改写成 Windows 路径，所以全程 export MSYS_NO_PATHCONV=1。

set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"

PKG="com.rabbitc.aicompanion"
LAUNCHER="$PKG/.ui.onboarding.SplashActivity"

# Git Bash 的路径自动转换会把 /data/local/tmp 这类参数变成 C:/Program Files/...，
# adb 全部命令都因此失败。这个开关必须最先设。
export MSYS_NO_PATHCONV=1

BUILD_TYPE="debug"
SERIAL=""
DO_BUILD=1
DO_PREBUILD=1
DO_LAUNCH=1
DO_LOG=0
BUILD_ONLY=0

usage() {
    sed -n '2,23p' "${BASH_SOURCE[0]}" | sed 's/^# \{0,1\}//'
}

while [ $# -gt 0 ]; do
    case "$1" in
        -s|--serial)    SERIAL="${2:-}"; [ -n "$SERIAL" ] || { echo "缺少设备号" >&2; exit 2; }; shift 2 ;;
        --release)      BUILD_TYPE="release"; shift ;;
        --debug)        BUILD_TYPE="debug"; shift ;;
        --build-only)   BUILD_ONLY=1; shift ;;
        --no-prebuild)  DO_PREBUILD=0; shift ;;
        --no-build)     DO_BUILD=0; shift ;;
        --no-launch)    DO_LAUNCH=0; shift ;;
        --log)          DO_LOG=1; shift ;;
        -h|--help)      usage; exit 0 ;;
        *)              echo "未知参数：$1" >&2; usage; exit 2 ;;
    esac
done

say() { printf '\033[36m==>\033[0m %s\n' "$*"; }
warn() { printf '\033[33m!!\033[0m %s\n' "$*" >&2; }
die() { printf '\033[31mxx\033[0m %s\n' "$*" >&2; exit 1; }

case "$BUILD_TYPE" in
    debug)   APK_REL="app/build/outputs/apk/debug/app-debug.apk" ;;
    release) APK_REL="app/build/outputs/apk/release/app-release.apk" ;;
esac

# ---------- 1. JDK：优先 Android Studio 的 jbr ----------
pick_java() {
    local candidates=(
        "/c/Program Files/Android/Android Studio/jbr"
        "/c/Program Files/Android/Android Studio Preview/jbr"
        "$HOME/AppData/Local/Programs/Android Studio/jbr"
        "/Applications/Android Studio.app/Contents/jbr/Contents/Home"
        "$HOME/Applications/Android Studio.app/Contents/jbr/Contents/Home"
    )
    for c in "${candidates[@]}"; do
        if [ -x "$c/bin/java" ]; then
            export JAVA_HOME="$c"
            return 0
        fi
    done
    # 没装 Android Studio：把现有 JAVA_HOME 交给 Gradle，不行它会自己报错
    if [ -n "${JAVA_HOME:-}" ] && [ -x "$JAVA_HOME/bin/java" ]; then
        return 0
    fi
    return 1
}

if [ "$DO_BUILD" -eq 1 ]; then
    pick_java || die "找不到 JDK：装个 Android Studio，或 export JAVA_HOME 指向 JDK 17+"
    say "JDK: $JAVA_HOME"

    if [ "$DO_PREBUILD" -eq 1 ]; then
        # Windows 沙箱里 vendored Lua 的 C 编译可能因系统临时目录不可写失败，
        # 统一指到工作区内已被 git 排除的目录。
        local_tmp="$ROOT/.tmp-build/cargo-tmp"
        mkdir -p "$local_tmp"
        if command -v cygpath >/dev/null 2>&1; then
            export TMP="$(cygpath -m "$local_tmp")" TEMP="$(cygpath -m "$local_tmp")"
        else
            export TMP="$local_tmp" TEMP="$local_tmp"
        fi

        # 1a. Rust/mlua 引擎 → 两个 ABI 的 .so
        [ -f "$ROOT/android-lua/build.sh" ] || die "缺少 android-lua/build.sh，构建链不完整"
        say "编译 Lua 引擎（Rust + mlua，arm64-v8a / x86_64）…"
        (cd "$ROOT/android-lua" && bash build.sh) || die "Lua 引擎编译失败"

        # 1b. release 还需要 Lua 5.4 字节码编译器
        if [ "$BUILD_TYPE" = "release" ]; then
            say "编译 luac54…"
            (cd "$ROOT/android-lua" && cargo build --release --bin luac54 --offline) \
                || die "luac54 编译失败"
        fi

        # 1c. 插件资源：debug 源码 / release 字节码
        # Windows 的 python.exe 不认 Git Bash 的 /d/... 路径（会当成 D:\d\...），转成 D:/...
        BUILD_PLUGINS="$ROOT/tools/build_plugins.py"
        if command -v cygpath >/dev/null 2>&1; then
            BUILD_PLUGINS="$(cygpath -m "$BUILD_PLUGINS")"
        fi
        say "生成插件资源（$BUILD_TYPE）…"
        python "$BUILD_PLUGINS" "$BUILD_TYPE" || die "插件资源生成失败"
    else
        warn "跳过 Rust .so 与插件资源（--no-prebuild）"
    fi

    case "$BUILD_TYPE" in
        debug)   GRADLE_TASK=":app:assembleDebug" ;;
        release) GRADLE_TASK=":app:assembleRelease" ;;
    esac
    start=$(date +%s)
    say "编译 $BUILD_TYPE APK…"
    "$ROOT/gradlew" "$GRADLE_TASK" --console=plain || die "编译失败（上面是 Gradle 的报错）"
    say "编译完成，用时 $(( $(date +%s) - start ))s"
fi

[ -f "$APK_REL" ] || die "找不到 $APK_REL：先跑一次不带 --no-build 的构建"
say "APK: $APK_REL ($(du -h "$APK_REL" | cut -f1))"

if [ "$BUILD_ONLY" -eq 1 ]; then
    say "只构建模式，跳过安装。"
    exit 0
fi

# ---------- 2. adb ----------
resolve_adb() {
    if [ -n "${ADB:-}" ] && [ -x "$ADB" ]; then return 0; fi
    if command -v adb >/dev/null 2>&1; then ADB="$(command -v adb)"; return 0; fi
    local candidates=(
        "${ANDROID_HOME:-}/platform-tools/adb"
        "${ANDROID_SDK_ROOT:-}/platform-tools/adb"
        "$HOME/AppData/Local/Android/Sdk/platform-tools/adb.exe"
        "$HOME/Library/Android/sdk/platform-tools/adb"
        "$HOME/Android/Sdk/platform-tools/adb"
    )
    for c in "${candidates[@]}"; do
        if [ -n "$c" ] && [ -x "$c" ]; then ADB="$c"; return 0; fi
    done
    return 1
}

resolve_adb || die "找不到 adb：把 platform-tools 加进 PATH，或 export ADB=/path/to/adb"

# ---------- 3. 选设备 ----------
"$ADB" start-server >/dev/null 2>&1 || true

# 只认状态为 device 的（offline / unauthorized 都不算）
devices() {
    "$ADB" devices | awk 'NR>1 && $2=="device" { print $1 }'
}

if [ -n "$SERIAL" ]; then
    if ! devices | grep -qx "$SERIAL"; then
        warn "设备 $SERIAL 现在不是 device 状态。当前在线："
        "$ADB" devices
        die "换一台，或者先在手机上确认「允许 USB 调试」"
    fi
else
    mapfile -t online < <(devices)
    # 真机优先：模拟器常年挂着，用户说「装到手机」就是想装真机。
    # 两台以上真机（或没有真机又有多个模拟器）还是让用户自己指定。
    mapfile -t physical < <(printf '%s\n' "${online[@]}" | grep -v '^emulator-' || true)
    mapfile -t emulators < <(printf '%s\n' "${online[@]}" | grep '^emulator-' || true)
    case "${#online[@]}" in
        0)
            "$ADB" devices
            die "没有在线的设备：插好数据线 / 打开 USB 调试 / 或者 adb connect <ip>"
            ;;
        1)  SERIAL="${online[0]}" ;;
        *)
            if [ "${#physical[@]}" -eq 1 ]; then
                SERIAL="${physical[0]}"
                say "跳过模拟器（${emulators[*]}），自动选真机 $SERIAL" >&2
            elif [ "${#physical[@]}" -eq 0 ] && [ "${#emulators[@]}" -eq 1 ]; then
                SERIAL="${emulators[0]}"
            else
                printf '%s\n' "${online[@]}" | sed 's/^/    /' >&2
                die "有 ${#online[@]} 台设备同时在线，用 -s <设备号> 指定一台"
            fi
            ;;
    esac
fi

MODEL=$("$ADB" -s "$SERIAL" shell getprop ro.product.model 2>/dev/null | tr -d '\r')
say "目标设备: $SERIAL${MODEL:+ ($MODEL)}"

# ---------- 4. 安装 ----------
# Git Bash 里的 /d/... 路径 adb 不认，转成 D:/... 这种 Windows 风格
APK_PATH="$ROOT/$APK_REL"
if command -v cygpath >/dev/null 2>&1; then
    APK_PATH="$(cygpath -m "$APK_PATH")"
fi

if [ "$DO_LOG" -eq 1 ]; then
    "$ADB" -s "$SERIAL" logcat -c >/dev/null 2>&1 || true
fi

say "安装中…"
# -r 覆盖安装；-d 允许降级（本地反复出包时版本号可能没涨）
INSTALL_OUT=$("$ADB" -s "$SERIAL" install -r -d "$APK_PATH" 2>&1) || true
case "$INSTALL_OUT" in
    *Success*) say "安装成功" ;;
    *)         printf '%s\n' "$INSTALL_OUT" >&2
               die "安装失败（若提示签名不一致，先卸载旧包再装）" ;;
esac

if [ "$DO_LAUNCH" -eq 1 ]; then
    say "拉起 App…"
    "$ADB" -s "$SERIAL" shell am start -n "$LAUNCHER" >/dev/null 2>&1 \
        || warn "自动拉起失败，手动点开吧"
fi

if [ "$DO_LOG" -eq 1 ]; then
    say "跟随日志（Ctrl-C 退出）…"
    pid=""
    for _ in 1 2 3 4 5; do
        pid=$("$ADB" -s "$SERIAL" shell pidof -s "$PKG" 2>/dev/null | tr -d '\r\n')
        [ -n "$pid" ] && break
        sleep 0.4
    done
    if [ -n "$pid" ]; then
        "$ADB" -s "$SERIAL" logcat -v time --pid="$pid"
    else
        warn "拿不到进程号，退化为按包名过滤"
        "$ADB" -s "$SERIAL" logcat -v time | grep --line-buffered "$PKG"
    fi
fi

say "全部完成。"
