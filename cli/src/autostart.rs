//! 开机（登录）自启动：把当前 CLI 的启动命令登记到系统。
//!
//! - Windows：在当前用户注册表 `HKCU\Software\Microsoft\Windows\CurrentVersion\Run`
//!   写入 `AiCompanionBot`，指向 data_dir 下生成的 `autostart.vbs`（WScript 隐藏启动 exe，
//!   不显示控制台；先切到安装时目录并输出日志到 `.data/bot.log`，保证相对路径解析正确）。
//! - Linux：写入 `~/.config/autostart/aicompanion-bot.desktop`，调用 data_dir 下的 `autostart.sh`。
//! - macOS：写入 `~/Library/LaunchAgents/com.aicompanion.bot.plist`。
//!
//! 自启动启动的是「后台服务」形态（`--serve` 全量服务），不会进入 REPL。
//! 卸载时同时删除系统登记项和生成在 data_dir 里的启动脚本。

use anyhow::{Context, Result};
use std::path::{Path, PathBuf};
use std::process::Command;

/// Windows 注册表 Run 项名称 / macOS LaunchAgent label。
pub const AUTOSTART_ID: &str = "AiCompanionBot";
/// macOS LaunchAgent 文件名。
#[cfg(target_os = "macos")]
const LAUNCH_AGENT_FILE: &str = "com.aicompanion.bot.plist";

/// 启动描述：安装时由当前命令行与配置计算，写入启动脚本 / 系统自启动项。
#[derive(Debug, Clone)]
pub struct LaunchSpec {
    /// 启动时的工作目录（决定 config 里相对路径的解析）。
    pub workdir: PathBuf,
    /// 可执行文件绝对路径。
    pub program: PathBuf,
    /// 传给可执行文件的参数（不含程序名；`--config` 已用绝对路径）。
    pub args: Vec<String>,
    /// 生成在 data_dir 里的启动脚本路径（Windows `.vbs` / 其它 `sh`）。
    pub launcher: PathBuf,
}

impl LaunchSpec {
    /// 按当前操作系统选默认启动脚本路径：`<data_dir>/autostart.vbs`（Windows）或 `autostart.sh`。
    pub fn default_launcher(data_dir: &Path) -> PathBuf {
        if cfg!(target_os = "windows") {
            data_dir.join("autostart.vbs")
        } else {
            data_dir.join("autostart.sh")
        }
    }

    /// 拼出带引号的可执行文件 + 参数命令行（供启动脚本 / 测试复用）。
    pub fn command_line(&self) -> String {
        let mut parts = vec![quote_arg(&self.program.to_string_lossy())];
        parts.extend(self.args.iter().map(|a| quote_arg(a)));
        parts.join(" ")
    }
}

/// 参数含空白或引号时加双引号（Windows 命令行约定，内部双引号转义为 `\"`）。
pub fn quote_arg(raw: &str) -> String {
    if raw.is_empty() {
        return "\"\"".to_string();
    }
    if raw.chars().any(|c| c.is_whitespace() || c == '"') {
        format!("\"{}\"", raw.replace('"', "\\\""))
    } else {
        raw.to_string()
    }
}

/// VBScript 字符串字面量（双引号转成两个双引号）。
fn vbs_string(s: &str) -> String {
    format!("\"{}\"", s.replace('"', "\"\""))
}

// ---- 启动脚本渲染 ----

/// 渲染 Windows 隐藏启动脚本（VBScript）：WScript 以窗口样式 0 运行隐藏的 cmd，
/// 由 cmd 重定向输出到 `.data/bot.log`，因此不会出现控制台窗口。
///
/// 为什么用 VBS + 窗口样式 0（`SW_HIDE`）而不是 `.cmd`：`.cmd` 在用户登录自启动时
/// 会先闪出并长期保留一个黑色控制台窗口；`sh.Run ..., 0, False` 连同 `wscript.exe //B`
/// 的无弹窗模式可彻底隐藏窗口，同时把 stdout/stderr 追加到 `bot.log` 便于排障。
/// `sh.CurrentDirectory` 切到安装时目录，保证 `.data` / `plugins` 等相对路径解析正确。
pub fn render_windows_launcher(spec: &LaunchSpec) -> String {
    let log = spec.launcher.with_file_name("bot.log");
    // 可执行路径始终加引号；cmd /c 外层再包一对引号，兼容带空格路径与日志重定向
    let program = format!("\"{}\"", spec.program.to_string_lossy().replace('"', "\\\""));
    let mut parts = vec![program];
    parts.extend(spec.args.iter().map(|a| quote_arg(a)));
    let inner = format!("{} >> \"{}\" 2>&1", parts.join(" "), log.display());
    let cmd = format!("cmd /c \"{}\"", inner);
    format!(
        "Set sh = CreateObject(\"WScript.Shell\")\r\nsh.CurrentDirectory = {}\r\nsh.Run {}, 0, False\r\n",
        vbs_string(&spec.workdir.to_string_lossy()),
        vbs_string(&cmd),
    )
}

/// 渲染 Linux 自启动 shell 脚本。
pub fn render_unix_launcher(spec: &LaunchSpec) -> String {
    format!(
        "#!/bin/sh\ncd \"{}\" || exit 1\nexec {}\n",
        spec.workdir.display(),
        spec.command_line(),
    )
}

// ---- 安装与卸载 ----

/// 安装自启动：写启动脚本并登记系统自启动项。返回启动脚本路径。
///
/// Windows 下若注册表写入被策略 / 权限拦截，会降级写入当前用户的「启动」文件夹；
/// 两处都失败才回滚启动脚本并返回错误。
pub fn install(spec: &LaunchSpec) -> Result<PathBuf> {
    if let Some(parent) = spec.launcher.parent() {
        std::fs::create_dir_all(parent)
            .with_context(|| format!("无法创建自启动脚本目录：{}", parent.display()))?;
    }
    #[cfg(target_os = "windows")]
    {
        let script = render_windows_launcher(spec);
        std::fs::write(&spec.launcher, script.as_bytes())
            .with_context(|| format!("写入启动脚本失败：{}", spec.launcher.display()))?;
        let value = format!("wscript.exe //B \"{}\"", spec.launcher.display());
        let status = Command::new("reg")
            .args([
                "add",
                r"HKCU\Software\Microsoft\Windows\CurrentVersion\Run",
                "/v",
                AUTOSTART_ID,
                "/t",
                "REG_SZ",
                "/d",
                &value,
                "/f",
            ])
            .status()
            .context("调用 reg.exe 写入自启动项失败")?;
        if status.success() {
            return Ok(spec.launcher.clone());
        }
        // 注册表被策略/权限拦住时退回「启动」文件夹（当前用户可写，同样登录后自动运行）
        if let Some(startup) = startup_script_path() {
            if let Some(dir) = startup.parent() {
                let _ = std::fs::create_dir_all(dir);
            }
            std::fs::write(&startup, script.as_bytes())
                .with_context(|| format!("写入启动文件夹自启动脚本失败：{}", startup.display()))?;
            return Ok(spec.launcher.clone());
        }
        let _ = std::fs::remove_file(&spec.launcher);
        anyhow::bail!("写入自启动失败：注册表被拒绝（reg.exe 退出码 {:?}），启动文件夹也不可用", status.code());
    }
    #[cfg(target_os = "linux")]
    {
        let script = render_unix_launcher(spec);
        std::fs::write(&spec.launcher, script.as_bytes())
            .with_context(|| format!("写入启动脚本失败：{}", spec.launcher.display()))?;
        set_executable(&spec.launcher);
        let desktop_dir = home_dir().join(".config/autostart");
        std::fs::create_dir_all(&desktop_dir)
            .with_context(|| format!("无法创建自启动目录：{}", desktop_dir.display()))?;
        let desktop = desktop_dir.join("aicompanion-bot.desktop");
        let body = format!(
            "[Desktop Entry]\nType=Application\nName=AiCompanion Bot\nExec=\"{}\"\nX-GNOME-Autostart-enabled=true\n",
            spec.launcher.display(),
        );
        std::fs::write(&desktop, body)
            .with_context(|| format!("写入桌面自启动项失败：{}", desktop.display()))?;
        return Ok(spec.launcher.clone());
    }
    #[cfg(target_os = "macos")]
    {
        let script = render_unix_launcher(spec);
        std::fs::write(&spec.launcher, script.as_bytes())
            .with_context(|| format!("写入启动脚本失败：{}", spec.launcher.display()))?;
        set_executable(&spec.launcher);
        let dir = home_dir().join("Library/LaunchAgents");
        std::fs::create_dir_all(&dir)
            .with_context(|| format!("无法创建 LaunchAgents 目录：{}", dir.display()))?;
        let plist = dir.join(LAUNCH_AGENT_FILE);
        let mut args_xml = String::new();
        args_xml.push_str(&format!("        <string>{}</string>\n", xml_escape(&spec.program.to_string_lossy())));
        for a in &spec.args {
            args_xml.push_str(&format!("        <string>{}</string>\n", xml_escape(a)));
        }
        let body = format!(
            "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<!DOCTYPE plist PUBLIC \"-//Apple//DTD PLIST 1.0//EN\" \"http://www.apple.com/DTDs/PropertyList-1.0.dtd\">\n<plist version=\"1.0\">\n<dict>\n    <key>Label</key>\n    <string>{AUTOSTART_ID}</string>\n    <key>ProgramArguments</key>\n    <array>\n{args_xml}    </array>\n    <key>WorkingDirectory</key>\n    <string>{}</string>\n    <key>RunAtLoad</key>\n    <true/>\n</dict>\n</plist>\n",
            xml_escape(&spec.workdir.to_string_lossy()),
        );
        std::fs::write(&plist, body)
            .with_context(|| format!("写入 LaunchAgent 失败：{}", plist.display()))?;
        return Ok(spec.launcher.clone());
    }
    #[allow(unreachable_code)]
    anyhow::bail!("当前系统暂不支持自启动设置")
}

/// 卸载自启动：删除系统登记项与启动脚本。返回系统里原本是否存在登记项。
pub fn uninstall(launcher: &Path) -> Result<bool> {
    let existed;
    #[cfg(target_os = "windows")]
    {
        let query = Command::new("reg")
            .args([
                "query",
                r"HKCU\Software\Microsoft\Windows\CurrentVersion\Run",
                "/v",
                AUTOSTART_ID,
            ])
            .output();
        let reg_existed = query.map(|o| o.status.success()).unwrap_or(false);
        let status = Command::new("reg")
            .args([
                "delete",
                r"HKCU\Software\Microsoft\Windows\CurrentVersion\Run",
                "/v",
                AUTOSTART_ID,
                "/f",
            ])
            .status();
        if let Ok(st) = &status {
            if !st.success() && reg_existed {
                anyhow::bail!("删除注册表自启动项失败（reg.exe 退出码 {:?}）", st.code());
            }
        }
        let startup = startup_script_path();
        let startup_existed = startup.as_ref().map(|p| p.exists()).unwrap_or(false);
        if let Some(p) = startup {
            if startup_existed {
                let _ = std::fs::remove_file(&p);
            }
            // 清理旧版本 .cmd 兜底脚本
            if let Some(legacy) = p.parent().map(|d| d.join("AiCompanionBot.cmd")) {
                let _ = std::fs::remove_file(legacy);
            }
        }
        existed = reg_existed || startup_existed;
    }
    #[cfg(target_os = "linux")]
    {
        let desktop = home_dir().join(".config/autostart/aicompanion-bot.desktop");
        existed = desktop.exists();
        if existed {
            let _ = std::fs::remove_file(&desktop);
        }
    }
    #[cfg(target_os = "macos")]
    {
        let plist = home_dir().join("Library/LaunchAgents").join(LAUNCH_AGENT_FILE);
        existed = plist.exists();
        if existed {
            let _ = std::fs::remove_file(&plist);
        }
    }
    #[cfg(not(any(target_os = "windows", target_os = "linux", target_os = "macos")))]
    {
        existed = false;
        let _ = launcher;
    }
    if launcher.exists() {
        let _ = std::fs::remove_file(launcher);
    }
    // 清理旧版本 .cmd 启动脚本
    let legacy = launcher.with_file_name("autostart.cmd");
    if legacy.exists() {
        let _ = std::fs::remove_file(legacy);
    }
    Ok(existed)
}

// ---- 状态查询（管理台只读） ----

/// 当前是否已设置开机自启动（管理台开关回显用，不修改系统状态）。
///
/// 任一登记位置（注册表 / 启动文件夹 / `.desktop` / LaunchAgent）或启动脚本存在即视为已安装，
/// 兼容旧版本残留；调用方据此回显开关，真正的安装 / 卸载仍走 [`install`] / [`uninstall`]。
pub fn installed(data_dir: &Path) -> bool {
    let launcher = LaunchSpec::default_launcher(data_dir);
    #[cfg(target_os = "windows")]
    {
        let reg = Command::new("reg")
            .args(["query", r"HKCU\Software\Microsoft\Windows\CurrentVersion\Run", "/v", AUTOSTART_ID])
            .output().map(|o| o.status.success()).unwrap_or(false);
        return reg || startup_script_path().map(|p| p.exists()).unwrap_or(false) || launcher.exists();
    }
    #[cfg(target_os = "linux")]
    {
        return home_dir().join(".config/autostart/aicompanion-bot.desktop").exists() || launcher.exists();
    }
    #[cfg(target_os = "macos")]
    {
        return home_dir().join("Library/LaunchAgents").join(LAUNCH_AGENT_FILE).exists() || launcher.exists();
    }
    #[allow(unreachable_code)]
    { let _ = launcher; false }
}

/// Windows「启动」文件夹里的自启动脚本路径（注册表不可用时的回退方案）。
#[cfg(target_os = "windows")]
fn startup_script_path() -> Option<PathBuf> {
    std::env::var_os("APPDATA").map(|appdata| {
        PathBuf::from(appdata)
            .join("Microsoft")
            .join("Windows")
            .join("Start Menu")
            .join("Programs")
            .join("Startup")
            .join("AiCompanionBot.vbs")
    })
}

// ---- 隐藏控制台（--hide-console / [server].hide_console） ----

/// 隐藏当前进程的控制台窗口（Windows）；仅当这个控制台窗口只属于当前进程时隐藏，
/// 避免在用户自己的终端里运行 `--serve` 时把整个终端窗口藏掉。
/// 返回 true 表示已隐藏或本来就没有控制台窗口；非 Windows 恒为 true（无控制台概念）。
#[cfg(target_os = "windows")]
pub fn hide_own_console() -> bool {
    use std::ffi::c_void;
    #[link(name = "kernel32")]
    extern "system" {
        fn GetConsoleWindow() -> *mut c_void;
        fn GetConsoleProcessList(list: *mut u32, count: u32) -> u32;
    }
    #[link(name = "user32")]
    extern "system" {
        fn ShowWindow(hwnd: *mut c_void, cmd: i32) -> i32;
        fn IsWindowVisible(hwnd: *mut c_void) -> i32;
    }
    unsafe {
        let hwnd = GetConsoleWindow();
        if hwnd.is_null() { return true; }
        // 已经是隐藏窗口（例如 VBS 隐藏拉起）就不算失败
        if IsWindowVisible(hwnd) == 0 { return true; }
        let mut list = [0u32; 4];
        // 控制台附着进程数 > 1 说明用户是从自己的终端启动的，不能把整个终端藏掉
        let count = GetConsoleProcessList(list.as_mut_ptr(), 4);
        if count <= 1 {
            ShowWindow(hwnd, 0); // SW_HIDE
            true
        } else {
            false
        }
    }
}

/// 非 Windows 没有控制台窗口概念。
#[cfg(not(target_os = "windows"))]
pub fn hide_own_console() -> bool { true }

// ---- 平台辅助 ----

/// 当前用户主目录。
#[cfg(any(target_os = "linux", target_os = "macos"))]
fn home_dir() -> PathBuf {
    std::env::var_os("HOME").map(PathBuf::from).unwrap_or_else(|| PathBuf::from("."))
}

/// 给脚本加可执行位（Unix）。
#[cfg(any(target_os = "linux", target_os = "macos"))]
fn set_executable(path: &Path) {
    use std::os::unix::fs::PermissionsExt;
    if let Ok(meta) = std::fs::metadata(path) {
        let mut perm = meta.permissions();
        perm.set_mode(0o755);
        let _ = std::fs::set_permissions(path, perm);
    }
}

/// XML 转义（macOS plist）。
#[cfg(target_os = "macos")]
fn xml_escape(s: &str) -> String {
    s.replace('&', "&amp;").replace('<', "&lt;").replace('>', "&gt;")
}

// ---- 单测 ----

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn quote_arg_wraps_spaces_and_quotes() {
        assert_eq!(quote_arg("--serve"), "--serve");
        assert_eq!(quote_arg(r"C:\Program Files\x.exe"), "\"C:\\Program Files\\x.exe\"");
        assert_eq!(quote_arg(""), "\"\"");
        assert_eq!(quote_arg("a\"b"), "\"a\\\"b\"");
    }

    #[test]
    fn windows_launcher_has_workdir_and_command() {
        let spec = LaunchSpec {
            workdir: PathBuf::from(r"D:\bot dir"),
            program: PathBuf::from(r"D:\bot dir\ai-reply-cli.exe"),
            args: vec!["--serve".into(), "--config".into(), r"D:\bot dir\config.toml".into()],
            launcher: PathBuf::from(r"D:\bot dir\.data\autostart.vbs"),
        };
        let script = render_windows_launcher(&spec);
        assert!(script.contains("CreateObject(\"WScript.Shell\")"));
        assert!(script.contains("sh.CurrentDirectory = \"D:\\bot dir\""));
        assert!(script.contains("sh.Run "));
        assert!(script.contains("autostart.vbs") == false, "启动脚本本身不应写死自己的路径");
        assert!(script.contains("bot.log"));
        assert!(script.contains("D:\\bot dir\\ai-reply-cli.exe"));
        assert!(script.contains("--serve --config"));
        assert!(script.contains(", 0, False"), "窗口样式 0 隐藏控制台");
        assert!(spec.launcher.ends_with("autostart.vbs"));
        assert_eq!(LaunchSpec::default_launcher(Path::new("x")), PathBuf::from("x").join(if cfg!(target_os = "windows") { "autostart.vbs" } else { "autostart.sh" }));
    }

    #[test]
    fn unix_launcher_cds_and_execs() {
        let spec = LaunchSpec {
            workdir: PathBuf::from("/opt/bot"),
            program: PathBuf::from("/opt/bot/ai-reply-cli"),
            args: vec!["--serve".into()],
            launcher: PathBuf::from("/opt/bot/.data/autostart.sh"),
        };
        let script = render_unix_launcher(&spec);
        assert!(script.starts_with("#!/bin/sh\n"));
        assert!(script.contains("cd \"/opt/bot\" || exit 1\n"));
        assert!(script.contains("exec /opt/bot/ai-reply-cli --serve"));
    }
}
