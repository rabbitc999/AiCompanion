#!/usr/bin/env bash
# 一键编译 + 安装到手机（真机 / 模拟器都行）。
#
# 用法：
#   tools/install.sh                  # 编译 debug → 装到唯一在线设备 → 自动拉起
#   tools/install.sh -s 998f7aff      # 指定设备（同时连着模拟器和真机时必须指定）
#   tools/install.sh --no-launch      # 装完不拉起 App
#   tools/install.sh --no-build       # 跳过编译，直接装现有的 APK（改过 Java/Kotlin 别用）
#   tools/install.sh --log            # 装完清一次 logcat 并跟本应用进程的日志（Ctrl-C 退出）
#
# 这台机器上的两个坑，脚本已经替你处理：
# 1. 系统 JDK 22 不能用来跑 Gradle，必须用 Android Studio 自带的 jbr；
# 2. Git Bash 会把 adb 参数里的路径改写成 Windows 路径，所以全程 export MSYS_NO_PATHCONV=1。

set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"

PKG="com.rabbitc.aicompanion"
APK_REL="app/build/outputs/apk/debug/app-debug.apk"

# Git Bash 的路径自动转换会把 /data/local/tmp 这类参数变成 C:/Program Files/...，
# adb 全部命令都因此失败。这个开关必须最先设。
export MSYS_NO_PATHCONV=1

SERIAL=""
DO_BUILD=1
DO_LAUNCH=1
DO_LOG=0

usage() {
    sed -n '2,13p' "${BASH_SOURCE[0]}" | sed 's/^# \{0,1\}//'
}

while [ $# -gt 0 ]; do
    case "$1" in
        -s|--serial)   SERIAL="${2:-}"; [ -n "$SERIAL" ] || { echo "缺少设备号" >&2; exit 2; }; shift 2 ;;
        --no-build)    DO_BUILD=0; shift ;;
        --no-launch)   DO_LAUNCH=0; shift ;;
        --log)         DO_LOG=1; shift ;;
        -h|--help)     usage; exit 0 ;;
        *)             echo "未知参数：$1" >&2; usage; exit 2 ;;
    esac
done

say() { printf '\033[36m==>\033[0m %s\n' "$*"; }
warn() { printf '\033[33m!!\033[0m %s\n' "$*" >&2; }
die() { printf '\033[31mxx\033[0m %s\n' "$*" >&2; exit 1; }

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

    start=$(date +%s)
    say "编译 debug APK…"
    "$ROOT/gradlew" :app:assembleDebug --console=plain || die "编译失败（上面是 Gradle 的报错）"
    say "编译完成，用时 $(( $(date +%s) - start ))s"
fi

[ -f "$APK_REL" ] || die "找不到 $APK_REL：先跑一次不带 --no-build 的构建"
say "APK: $APK_REL ($(du -h "$APK_REL" | cut -f1))"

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

say "安装中…"
# -r 覆盖安装；-d 允许降级（本地反复出包时版本号可能没涨）
INSTALL_OUT=$("$ADB" -s "$SERIAL" install -r -d "$APK_PATH" 2>&1) || true
case "$INSTALL_OUT" in
    *Success*) say "安装成功" ;;
    *)         printf '%s\n' "$INSTALL_OUT" >&2; die "安装失败" ;;
esac

say "全部完成。"
