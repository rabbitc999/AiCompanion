//! 显卡与推理后端探测。
//!
//! 权威口径是 `llama-server --list-devices`：它反映的是当前二进制实际编入的后端、
//! 驱动是否可用以及设备显存；`nvidia-smi` 等系统命令只能证明硬件存在，
//! 不能证明 llama.cpp 用得上它（Windows/Linux 默认构建可能只有 CPU 后端）。
//! 系统命令仅用于 `/local doctor` 给出「该装哪个构建」的建议。

use std::process::Command;

// ---- 数据结构 ----

/// 一个 llama.cpp 可见的加速设备（来自 `--list-devices`）。
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct GpuDevice {
    /// 传给 `--device` 的设备名，如 `CUDA0`、`Metal0`、`Vulkan1`。
    pub id: String,
    /// 后端大类：CUDA / Metal / ROCm / Vulkan / SYCL / CPU。
    pub backend: String,
    /// 设备型号描述，如 `NVIDIA GeForce RTX 4060`。
    pub name: String,
    /// 可用显存（MiB）；CPU 设备为 0。
    pub vram_mib: u64,
}

impl GpuDevice {
    /// 把设备展示成一行可读文本。
    pub fn display(&self) -> String {
        if self.vram_mib > 0 {
            format!("{} — {} ({:.1} GiB)", self.id, self.name, self.vram_mib as f64 / 1024.0)
        } else {
            format!("{} — {}", self.id, self.name)
        }
    }
}

// ---- 解析 ----

/// 解析 `llama-server --list-devices` 的输出。
///
/// 兼容常见格式：
/// `  CUDA0: NVIDIA GeForce RTX 4060 (8172 MiB), compute capability 8.9`
/// `  Metal0: Apple M3 Max (36864 MiB)`
/// `  Vulkan0: AMD Radeon RX 7800 XT (16384 MiB)`
/// 以及 `No usable GPU devices found` / `Found 0 devices` 等无设备提示。
pub fn parse_list_devices(output: &str) -> Vec<GpuDevice> {
    let mut devices = Vec::new();
    for raw in output.lines() {
        let line = raw.trim();
        // 设备行必须以 "后端名 + 数字" 开头，后跟冒号，排除标题与说明行。
        let Some((left, right)) = line.split_once(':') else { continue };
        let id = left.trim();
        if !is_device_id(id) { continue; }
        let backend = backend_of(id).to_string();
        if backend.eq_ignore_ascii_case("CPU") { continue; }
        let vram_mib = parse_vram_mib(right);
        let name = parse_device_name(right);
        devices.push(GpuDevice { id: id.to_string(), backend, name, vram_mib });
    }
    devices
}

/// 判断形如 `CUDA0` / `Vulkan12` / `ROCm1` 的设备标识。
fn is_device_id(s: &str) -> bool {
    let idx = s.find(|c: char| c.is_ascii_digit());
    match idx {
        Some(i) if i > 0 && i < s.len() => s[..i].chars().all(|c| c.is_ascii_alphabetic()),
        _ => false,
    }
}

/// 提取设备 ID 里的后端前缀。
fn backend_of(id: &str) -> &str {
    let i = id.find(|c: char| c.is_ascii_digit()).unwrap_or(id.len());
    &id[..i]
}

/// 从设备描述里解析显存（MiB / GiB / GB），解析不到返回 0。
fn parse_vram_mib(desc: &str) -> u64 {
    let lower = desc.to_lowercase();
    // 逐个数字片段检查其后紧跟的单位，优先取 MiB / GiB，避免把型号里的数字当显存。
    let mut rest = lower.as_str();
    while let Some(pos) = rest.find(|c: char| c.is_ascii_digit()) {
        rest = &rest[pos..];
        let end = rest.find(|c: char| !c.is_ascii_digit() && c != '.').unwrap_or(rest.len());
        let token = &rest[..end];
        let after = rest[end..].trim_start();
        if let Ok(val) = token.parse::<f64>() {
            if after.starts_with("mib") { return val.round() as u64; }
            if after.starts_with("gib") || after.starts_with("gb") {
                return (val * 1024.0).round() as u64;
            }
        }
        rest = &rest[end.max(1)..];
    }
    0
}

/// 取括号内的设备型号名；没有括号时取逗号前的描述。
fn parse_device_name(desc: &str) -> String {
    let head = desc.split(',').next().unwrap_or(desc).trim();
    if let Some(start) = head.find('(') {
        let before = head[..start].trim();
        if !before.is_empty() { return before.to_string(); }
    }
    head.to_string()
}

// ---- 推荐 ----

/// 后端优先级：CUDA > Metal > ROCm > SYCL > Vulkan。
/// Vulkan 兼容性最好但部分算子较慢，有原生后端时优先原生。
fn backend_priority(backend: &str) -> u8 {
    match backend.to_ascii_uppercase().as_str() {
        "CUDA" => 0,
        "METAL" => 1,
        "ROCM" => 2,
        "SYCL" => 3,
        "VULKAN" => 4,
        _ => 9,
    }
}

/// 按显存与后端优先级排序，返回推荐使用的设备 ID 列表（同型号去重）。
pub fn recommend_devices(devices: &[GpuDevice]) -> Vec<String> {
    let mut sorted: Vec<&GpuDevice> = devices.iter().collect();
    sorted.sort_by(|a, b| {
        backend_priority(&a.backend).cmp(&backend_priority(&b.backend))
            .then_with(|| b.vram_mib.cmp(&a.vram_mib))
            .then_with(|| a.id.cmp(&b.id))
    });
    // 同一张物理显卡可能同时暴露 CUDA/Vulkan/Metal 多个设备，按型号去重，只留优先级最高的后端。
    let mut seen_names = std::collections::HashSet::new();
    let mut out = Vec::new();
    for d in sorted {
        if d.vram_mib == 0 { continue; }
        if seen_names.insert(d.name.to_ascii_lowercase()) {
            out.push(d.id.clone());
        }
    }
    out
}

/// 返回可用于单卡估算的最大显存（MiB）。
pub fn max_vram_mib(devices: &[GpuDevice]) -> u64 {
    devices.iter().map(|d| d.vram_mib).max().unwrap_or(0)
}

/// 多卡总显存（MiB），用于多卡切分场景的粗估。
pub fn total_vram_mib(devices: &[GpuDevice]) -> u64 {
    devices.iter().map(|d| d.vram_mib).sum()
}

// ---- 系统硬件兜底 ----

/// 尽力收集系统显卡信息，仅用于诊断与「安装哪个构建」的建议。
/// 任何命令失败都静默忽略，不影响主流程。
pub fn system_hardware_notes() -> Vec<String> {
    let mut out = Vec::new();
    #[cfg(target_os = "windows")]
    {
        if let Ok(o) = Command::new("nvidia-smi")
            .args(["--query-gpu=name,memory.total", "--format=csv,noheader,nounits"])
            .output()
        {
            if o.status.success() {
                for line in String::from_utf8_lossy(&o.stdout).lines() {
                    let line = line.trim();
                    if !line.is_empty() { out.push(format!("nvidia-smi: {line} MiB")); }
                }
            }
        }
        if let Ok(o) = Command::new("powershell")
            .args(["-NoProfile", "-Command", "Get-CimInstance Win32_VideoController | Select-Object -ExpandProperty Name"])
            .output()
        {
            if o.status.success() {
                for line in String::from_utf8_lossy(&o.stdout).lines() {
                    let line = line.trim();
                    if !line.is_empty() { out.push(format!("系统显卡: {line}")); }
                }
            }
        }
    }
    #[cfg(target_os = "linux")]
    {
        if let Ok(o) = Command::new("nvidia-smi")
            .args(["--query-gpu=name,memory.total", "--format=csv,noheader,nounits"])
            .output()
        {
            if o.status.success() {
                for line in String::from_utf8_lossy(&o.stdout).lines() {
                    let line = line.trim();
                    if !line.is_empty() { out.push(format!("nvidia-smi: {line} MiB")); }
                }
            }
        }
        if let Ok(o) = Command::new("rocm-smi").args(["--showmeminfo", "vram"]).output() {
            if o.status.success() {
                out.push("rocm-smi: 检测到 ROCm 设备".into());
            }
        }
    }
    #[cfg(target_os = "macos")]
    {
        if let Ok(o) = Command::new("system_profiler").args(["SPDisplaysDataType"]).output() {
            if o.status.success() {
                for line in String::from_utf8_lossy(&o.stdout).lines() {
                    let line = line.trim();
                    if line.starts_with("Chipset:") || line.starts_with("VRAM:") || line.contains("Metal") {
                        out.push(format!("system_profiler: {line}"));
                    }
                }
            }
        }
    }
    out
}

// ---- 单元测试 ----

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn parse_list_devices_reads_cuda_and_metal() {
        let text = "Available devices:\n  CUDA0: NVIDIA GeForce RTX 4060 (8172 MiB), compute capability 8.9\n  Vulkan0: NVIDIA GeForce RTX 4060 (8172 MiB)\n";
        let list = parse_list_devices(text);
        assert_eq!(list.len(), 2);
        assert_eq!(list[0].id, "CUDA0");
        assert_eq!(list[0].backend, "CUDA");
        assert_eq!(list[0].name, "NVIDIA GeForce RTX 4060");
        assert_eq!(list[0].vram_mib, 8172);
        assert_eq!(recommend_devices(&list), vec!["CUDA0"]);
    }

    #[test]
    fn parse_list_devices_handles_metal_and_gib() {
        let text = "  Metal0: Apple M3 Max (36 GiB)\n  CPU0: Apple M3 Max\n";
        let list = parse_list_devices(text);
        assert_eq!(list.len(), 1);
        assert_eq!(list[0].id, "Metal0");
        assert_eq!(list[0].vram_mib, 36864);
    }

    #[test]
    fn parse_list_devices_empty_on_no_gpu() {
        assert!(parse_list_devices("No usable GPU devices found").is_empty());
        assert!(parse_list_devices("Found 0 devices").is_empty());
        assert_eq!(max_vram_mib(&[]), 0);
    }

    #[test]
    fn recommend_prefers_native_backend_and_larger_vram() {
        let list = vec![
            GpuDevice { id: "Vulkan0".into(), backend: "Vulkan".into(), name: "A".into(), vram_mib: 24576 },
            GpuDevice { id: "CUDA0".into(), backend: "CUDA".into(), name: "B".into(), vram_mib: 8192 },
            GpuDevice { id: "CUDA1".into(), backend: "CUDA".into(), name: "B".into(), vram_mib: 8192 },
        ];
        // CUDA0 与 CUDA1 是同型号卡，去重后只留一张；Vulkan0 是另一张卡。
        assert_eq!(recommend_devices(&list), vec!["CUDA0", "Vulkan0"]);
        assert_eq!(total_vram_mib(&list), 40960);
    }
}
