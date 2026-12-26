//! llama-server 运行时定位与能力探测。
//!
//! 只探测外部二进制，不编译、不下载 llama.cpp 本体；探测结果决定后续
//! 能否使用 GPU 卸载、思考模式与 JSON 约束等能力。

use super::gpu::{parse_list_devices, GpuDevice};
use anyhow::{anyhow, Context, Result};
use std::collections::HashSet;
use std::path::{Path, PathBuf};
use std::process::Command;

// ---- 数据结构 ----

/// 一次运行时探测的完整结果。
#[derive(Debug, Clone)]
pub struct RuntimeInfo {
    /// 实际使用的可执行文件绝对路径。
    pub path: PathBuf,
    /// `--version` 输出的首行。
    pub version: String,
    /// `--help` 里出现过的长参数名（不含前导 `--`），用于能力降级。
    pub flags: HashSet<String>,
    /// `--list-devices` 解析出的加速设备。
    pub devices: Vec<GpuDevice>,
}

impl RuntimeInfo {
    /// 是否支持指定长参数（如 `reasoning-format` / `fit` / `list-devices`）。
    pub fn supports(&self, flag: &str) -> bool {
        self.flags.contains(flag)
    }

    /// 是否检测到任何可用的 GPU 加速设备。
    pub fn has_gpu(&self) -> bool {
        !self.devices.is_empty()
    }
}

// ---- 查找 ----

/// 定位 llama-server 可执行文件。
///
/// 查找顺序：显式路径 → `AI_REPLY_LLAMA_SERVER` → `PATH` → 常见安装目录。
/// 参数 `explicit` 为配置 `[local].runtime`（`"auto"` 表示自动查找）。
pub fn find_runtime(explicit: &str) -> Result<PathBuf> {
    let exe_name = if cfg!(windows) { "llama-server.exe" } else { "llama-server" };
    let mut candidates: Vec<PathBuf> = Vec::new();
    let e = explicit.trim();
    if !e.is_empty() && !e.eq_ignore_ascii_case("auto") {
        candidates.push(PathBuf::from(e));
    }
    if let Ok(v) = std::env::var("AI_REPLY_LLAMA_SERVER") {
        if !v.trim().is_empty() { candidates.push(PathBuf::from(v.trim())); }
    }
    // PATH 查找：用 which（Unix）与 where（Windows）兜底，也可用命令直接试跑。
    if let Ok(paths) = std::env::var("PATH") {
        for dir in std::env::split_paths(&paths) {
            candidates.push(dir.join(exe_name));
        }
    }
    #[cfg(target_os = "macos")]
    {
        candidates.push(PathBuf::from("/opt/homebrew/bin").join(exe_name));
        candidates.push(PathBuf::from("/usr/local/bin").join(exe_name));
    }
    #[cfg(target_os = "linux")]
    {
        candidates.push(PathBuf::from("/usr/local/bin").join(exe_name));
        candidates.push(PathBuf::from("./llama.cpp/build/bin").join(exe_name));
    }
    #[cfg(target_os = "windows")]
    {
        if let Some(local) = std::env::var_os("LOCALAPPDATA") {
            candidates.push(PathBuf::from(local).join("Programs").join("llama.cpp").join(exe_name));
        }
        candidates.push(PathBuf::from("C:\\llama.cpp\\build\\bin\\Release").join(exe_name));
    }
    for p in candidates {
        if p.is_file() {
            return Ok(p.canonicalize().unwrap_or(p));
        }
    }
    Err(anyhow!(
        "未找到 llama-server：请在 [local].runtime 指定可执行文件路径，或设置 AI_REPLY_LLAMA_SERVER；\
         至少需要 llama.cpp 的 server 构建（CUDA / Metal / Vulkan 版视显卡而定）"
    ))
}

// ---- 探测 ----

/// 运行 `--version` / `--help` / `--list-devices`，汇总运行时能力。
pub fn probe(path: &Path) -> Result<RuntimeInfo> {
    let version = run_capture(path, &["--version"]).unwrap_or_default();
    let version = version.lines().next().unwrap_or("").trim().to_string();
    let help = run_capture(path, &["--help"]).unwrap_or_default();
    let flags = parse_help_flags(&help);
    let devices_output = run_capture(path, &["--list-devices"])
        .unwrap_or_else(|e| format!("[probe] --list-devices 失败：{e}"));
    let devices = parse_list_devices(&devices_output);
    Ok(RuntimeInfo { path: path.to_path_buf(), version, flags, devices })
}

/// 从 `--help` 文本中提取所有长参数名（忽略短参数与取值说明）。
pub fn parse_help_flags(help: &str) -> HashSet<String> {
    let mut flags = HashSet::new();
    for line in help.lines() {
        for token in line.split_whitespace() {
            if let Some(rest) = token.strip_prefix("--") {
                let name = rest.split(|c: char| c == '=' || c == ',' || c == '|' || c == '(')
                    .next().unwrap_or("");
                if !name.is_empty() && name.chars().all(|c| c.is_ascii_alphanumeric() || c == '-') {
                    flags.insert(name.to_string());
                }
            }
        }
    }
    flags
}

/// 执行一次只读命令并捕获 stdout+stderr。
fn run_capture(path: &Path, args: &[&str]) -> Result<String> {
    let out = Command::new(path).args(args).output()
        .with_context(|| format!("执行 {} 失败", path.display()))?;
    let mut s = String::from_utf8_lossy(&out.stdout).to_string();
    s.push_str(&String::from_utf8_lossy(&out.stderr));
    Ok(s)
}

// ---- 单元测试 ----

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn help_parser_extracts_long_flags() {
        let help = "  -m, --model FNAME       model path\n  --jinja                use jinja\n  --reasoning-format deepseek\n  -ngl, --n-gpu-layers N  layers\n";
        let flags = parse_help_flags(help);
        assert!(flags.contains("model"));
        assert!(flags.contains("jinja"));
        assert!(flags.contains("reasoning-format"));
        assert!(flags.contains("n-gpu-layers"));
    }

    #[test]
    fn find_runtime_rejects_missing_explicit_path() {
        assert!(find_runtime("__nonexistent_llama_server__").is_err());
    }
}
