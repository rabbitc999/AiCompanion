#!/usr/bin/env python3
"""Android 插件系统验收工具。

用法：
    python tools/device_test.py activities          # 列出所有可跳转 Activity
    python tools/device_test.py open PluginActivity # 直接跳到某 Activity
    python tools/device_test.py tap 540 1200        # 点击固定坐标
    python tools/device_test.py taps                # 打印已固化的坐标预设
    python tools/device_test.py tap-key settings    # 点预设坐标
    python tools/device_test.py screenshot out.png  # 截图
    python tools/device_test.py text                # 当前界面文字（uiautomator）
    python tools/device_test.py install             # 安装 debug 包
    python tools/device_test.py logcat-plugin       # 只看插件相关日志

坐标预设由用户实测后维护在 COORDS 里；adb 只走 shell input，不做任何业务判断。
"""
import subprocess
import sys
import time

PKG = "com.rabbitc.aicompanion"
APK = "app/build/outputs/apk/debug/app-debug.apk"

ACTIVITIES = [
    "ui.chat.MainActivity", "ui.chat.ChatActivity", "ui.chat.ContactsActivity",
    "ui.favorites.FavoritesActivity", "ui.settings.SettingsActivity",
    "ui.data.DataCenterActivity", "ui.provider.ProvidersActivity",
    "ui.provider.ProviderEditActivity", "ui.chat.ChatSettingsActivity",
    "ui.chat.ChatHistorySearchActivity", "ui.chat.ChatSummaryActivity",
    "ui.chat.ChatBackgroundActivity", "ui.memory.MemoryActivity",
    "ui.soul.SoulActivity", "ui.soul.SoulEvidenceActivity",
    "ui.about.AboutActivity", "ui.about.AboutStoryActivity",
    "ui.share.ShareActivity", "ui.plugin.PluginListActivity",
    "ui.plugin.PluginSettingsActivity", "ui.plugin.PluginDetailActivity",
]

# 固定坐标预设（模拟器实际分辨率 1080x2400，2026-12-08 uiautomator 实测）。
# 截图预览会缩放成 720x1600，点击必须用这里的原始坐标。
COORDS = {
    # 内置插件按 id 排序：language-boost / navigation-service / table-view / web-search
    # metro-planner 已并入 navigation-service；这组坐标是旧实测值，插件列表变化后要重新实测。
    "plugin_language_toggle": (864, 497),
    "plugin_navigation_toggle": (864, 675),
    "plugin_table_toggle": (864, 853),
    "plugin_web_toggle": (864, 1031),
    "plugin_import": (963, 135),           # 右上角导入
    "plugin_back": (97, 135),              # 返回
    "settings_save": (970, 135),           # 插件设置页保存
}


def adb(*args: str, check: bool = True) -> subprocess.CompletedProcess:
    """执行一条 adb 命令并返回结果；check 为 True 时非零退出码抛异常。"""
    return subprocess.run(["adb", *args], capture_output=True, text=True, check=check)


def open_activity(name: str) -> None:
    """通过 debug receiver 广播打开指定 Activity（含未导出的），并打印返回信息。"""
    # 未导出的 Activity 用 debug receiver 打开（只在 debug 包生效）
    cls = name if name.startswith(PKG) else f"{PKG}.{name.lstrip('.')}"
    result = adb(
        "shell", "am", "broadcast",
        "-n", f"{PKG}/.ui.group.DebugCommandReceiver",
        "-a", f"{PKG}.action.DEBUG_OPEN_ACTIVITY",
        "--es", "class", cls,
        check=False,
    )
    print((result.stdout or result.stderr).strip())


def tap(x: int, y: int) -> None:
    """用 adb shell input 点击屏幕绝对坐标 (x, y)。"""
    adb("shell", "input", "tap", str(x), str(y))
    print(f"tapped {x},{y}")


def usage() -> None:
    """打印模块文档字符串作为命令行用法说明。"""
    print(__doc__)


def main() -> None:
    """按 sys.argv[1] 分派到各验收子命令（open/tap/screenshot/text/install 等）。"""
    if len(sys.argv) < 2:
        usage()
        return
    cmd = sys.argv[1]
    if cmd == "activities":
        print("\n".join(ACTIVITIES))
    elif cmd == "open":
        open_activity(sys.argv[2])
    elif cmd == "tap":
        tap(int(sys.argv[2]), int(sys.argv[3]))
    elif cmd == "taps":
        for k, v in COORDS.items():
            print(f"{k}: {v}")
    elif cmd == "tap-key":
        x, y = COORDS[sys.argv[2]]
        tap(x, y)
    elif cmd == "screenshot":
        adb("shell", "screencap", "-p", "/sdcard/wb-shot.png")
        adb("pull", "/sdcard/wb-shot.png", sys.argv[2] if len(sys.argv) > 2 else "shot.png")
    elif cmd == "text":
        out = adb("shell", "uiautomator", "dump", "/sdcard/wb.xml", check=False)
        if out.returncode != 0:
            print(out.stderr.strip())
            return
        xml = adb("shell", "cat", "/sdcard/wb.xml").stdout
        import re
        for line in xml.splitlines():
            for t in re.findall(r'text="([^"]+)"', line):
                if t:
                    print(t)
    elif cmd == "install":
        print(adb("install", "-r", APK).stdout.strip())
    elif cmd == "probe-plugin":
        text = sys.argv[2] if len(sys.argv) > 2 else "你好"
        adb("logcat", "-c", check=False)
        print(adb(
            "shell", "am", "broadcast",
            "-n", f"{PKG}/.ui.group.DebugCommandReceiver",
            "-a", f"{PKG}.action.DEBUG_PLUGIN_PROBE",
            "--es", "text", text,
        ).stdout.strip())
        import time as _t
        _t.sleep(2)
        out = adb("logcat", "-d", check=False).stdout
        for line in out.splitlines():
            if "DebugCommand" in line or "PluginManager" in line:
                print(line)
    elif cmd == "logcat-plugin":
        p = subprocess.Popen(["adb", "logcat", "-s", "PluginManager:D", "PluginRuntime:D",
                              "HostApi:D", "LuaJsonLib:D"], text=True)
        try:
            p.wait()
        except KeyboardInterrupt:
            p.terminate()
    elif cmd == "wait":
        adb("wait-for-device")
        for _ in range(60):
            r = adb("shell", "getprop", "sys.boot_completed", check=False)
            if r.stdout.strip() == "1":
                print("booted")
                return
            time.sleep(1)
        print("boot timeout", file=sys.stderr)
    else:
        usage()


if __name__ == "__main__":
    main()
