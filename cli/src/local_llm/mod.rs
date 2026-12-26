//! 本机模型部署（llama.cpp / llama-server）。
//!
//! P0：显卡与后端探测、模型目录、GGUF 头解析、进程托管、`[local]` 配置；
//! P1：Hugging Face 权重下载、断点续传、SHA-256 校验与 `--local-setup` 向导；
//! P2：思考模式与降级策略由 [`crate::ai::LocalPolicy`] 下发给现有 AiClient。

pub mod catalog;
pub mod download;
pub mod gguf;
pub mod gpu;
pub mod runtime;
pub mod supervisor;

use anyhow::{anyhow, Context, Result};
use catalog::{infer_family, Capability, ModelEntry, ModelFamily};
use crate::config::{ApiConfig, Config, LocalConfig};
use runtime::RuntimeInfo;
use std::io::{BufRead, Write};
use std::path::{Path, PathBuf};
use supervisor::LocalServer;

// ---- 模型选择 ----

/// 一份已就绪的本机模型配置，供启动与下发策略使用。
#[derive(Debug, Clone)]
pub struct LocalSelection {
    /// GGUF 权重路径。
    pub model_path: PathBuf,
    /// API 模型别名（与 `[api].model` 一致）。
    pub alias: String,
    /// 模型家族（决定 system prompt 兼容策略）。
    pub family: ModelFamily,
    /// 能力等级（决定 JSON / 工具降级）。
    pub capability: Capability,
    /// 建议上下文长度。
    pub ctx_size: u32,
    /// 模板是否支持 `enable_thinking`。
    pub template_supports_thinking: bool,
    /// 模板是否声明 system 角色；为真时保留 Role::System，不折叠进 user。
    pub template_has_system_role: bool,
    /// 是否支持思考（内置目录均为 true；自带文件按模板保守判断）。
    pub thinking: bool,
}

/// 解析一个本地 GGUF 文件，补齐别名、家族、能力与上下文建议。
pub fn inspect_selection(path: &Path) -> Result<LocalSelection> {
    let info = gguf::inspect(path)?;
    let name = path.file_stem().and_then(|s| s.to_str()).unwrap_or("local");
    let alias = name.to_ascii_lowercase();
    let (family, capability) = infer_family(name);
    let matched = catalog::CATALOG.iter().find(|m| {
        name.to_ascii_lowercase().starts_with(&m.id.replace('-', "")) || info.name.to_ascii_lowercase().contains(&m.id.replace('-', ""))
    });
    let (family, capability) = match matched {
        Some(m) => (m.family, m.capability),
        None => (family, capability),
    };
    // 名字里含 r1-distill 的 Qwen3 衍生权重（如 Qwen3-4B-Open-R1-Distill_1）
    // 架构仍是 qwen3：以 GGUF 架构为准，避免误判成 Qwen2.5 的 R1-Distill 家族。
    let (family, capability) = if info.architecture.eq_ignore_ascii_case("qwen3") {
        (ModelFamily::Qwen3, capability)
    } else {
        (family, capability)
    };
    let ctx_size = if info.context_length >= 8192 { 8192 } else { info.context_length.max(2048) };
    Ok(LocalSelection {
        model_path: path.to_path_buf(),
        alias,
        family,
        capability,
        ctx_size,
        template_supports_thinking: info.template_has_thinking || family == ModelFamily::Qwen3,
        template_has_system_role: info.template_has_system_role || family == ModelFamily::Qwen3,
        thinking: info.template_has_thinking || family != ModelFamily::Custom,
    })
}

/// 把内置目录项与落盘路径组装成 `LocalSelection`。
pub fn selection_for_entry(entry: &ModelEntry, path: PathBuf) -> LocalSelection {
    LocalSelection {
        model_path: path,
        alias: entry.alias(),
        family: entry.family,
        capability: entry.capability,
        ctx_size: entry.ctx_recommended,
        template_supports_thinking: entry.family == ModelFamily::Qwen3,
        template_has_system_role: entry.family.supports_system_prompt(),
        thinking: entry.thinking,
    }
}

/// 由模型选择生成下发到 AiClient 的本地策略。
pub fn policy_for(selection: &LocalSelection, cfg: &LocalConfig) -> crate::ai::LocalPolicy {
    crate::ai::LocalPolicy {
        enabled: true,
        allow_json_mode: selection.capability.allow_json_mode(),
        allow_tools: selection.capability.allow_tools(),
        fold_system_into_user: !selection.family.supports_system_prompt()
            && !selection.template_has_system_role,
        merge_consecutive_user_messages: true,
        thinking: cfg.thinking,
        reasoning_budget: cfg.reasoning_budget,
    }
}

// ---- 诊断 ----

/// 生成 `/local doctor` 与 `--local-status` 的只读诊断文本。
pub fn doctor(cfg: &Config) -> String {
    let mut out = Vec::new();
    out.push("== 本机模型环境 ==".to_string());
    match runtime::find_runtime(&cfg.local.runtime) {
        Ok(path) => {
            out.push(format!("运行时：{}", path.display()));
            match runtime::probe(&path) {
                Ok(info) => {
                    out.push(format!("版本：{}", if info.version.is_empty() { "未知" } else { &info.version }));
                    if info.devices.is_empty() {
                        out.push("加速设备：无（当前二进制可能未编入 GPU 后端，或缺少驱动）".into());
                        out.push("建议：安装含 CUDA / Metal / Vulkan 后端的 llama.cpp 构建；纯 CPU 仍可运行但较慢".into());
                    } else {
                        out.push("加速设备：".into());
                        for d in &info.devices { out.push(format!("  {}", d.display())); }
                        let rec = gpu::recommend_devices(&info.devices);
                        out.push(format!("推荐 --device：{}", rec.join(",")));
                        out.push(format!("单卡最大显存：{:.1} GiB", gpu::max_vram_mib(&info.devices) as f64 / 1024.0));
                    }
                    for n in gpu::system_hardware_notes() { out.push(format!("系统：{n}")); }
                }
                Err(e) => out.push(format!("探测失败：{e:#}")),
            }
        }
        Err(e) => out.push(format!("运行时：{e}")),
    }
    out.push(format!("配置模型：{}", if cfg.local.model_path.is_empty() { "（未设置）" } else { &cfg.local.model_path }));
    if !cfg.local.model_path.is_empty() {
        let p = std::path::PathBuf::from(&cfg.local.model_path);
        if p.is_file() {
            match inspect_selection(&p) {
                Ok(sel) => out.push(format!("权重识别：{} ｜ 建议上下文 {} ｜ 模板思考={}",
                    sel.alias, sel.ctx_size, sel.thinking)),
                Err(e) => out.push(format!("权重解析失败：{e:#}")),
            }
        }
    }
    out.push(format!("端点：{}  ｜  API 模型：{}", cfg.api.base_url, cfg.api.model));
    out.push(format!("GPU 层数：{}  ｜  上下文：{}  ｜  端口：{}  ｜  思考：{}  ｜  推理预算：{}",
        cfg.local.n_gpu_layers, cfg.local.ctx_size, cfg.local.port, cfg.local.thinking, cfg.local.reasoning_budget));
    out.join("\n")
}

// ---- 进程门面 ----

/// 本机模型运行时门面：持有探测结果与被托管的 llama-server 进程。
pub struct LocalRuntime {
    /// 当前 `[local]` 配置。
    pub cfg: LocalConfig,
    /// 运行时探测结果（找不到二进制时为 None）。
    pub info: Option<RuntimeInfo>,
    /// 当前托管的服务（未启动时为 None）。
    pub server: Option<LocalServer>,
}

impl LocalRuntime {
    /// 按配置探测运行时，不触发子进程启动。
    pub fn new(cfg: LocalConfig) -> Self {
        let info = runtime::find_runtime(&cfg.runtime).ok().and_then(|p| runtime::probe(&p).ok());
        Self { cfg, info, server: None }
    }

    /// 启动并持有真实子进程句柄。
    pub async fn start_server(&mut self, selection: &LocalSelection, data_dir: &Path) -> Result<u16> {
        let info = self.info.clone().ok_or_else(|| anyhow!("未找到 llama-server，请先执行 /local doctor 查看诊断"))?;
        let mut opts = supervisor::StartOptions::from_config(
            &self.cfg, selection.model_path.clone(), selection.alias.clone(), selection.template_supports_thinking,
        );
        opts.ctx_size = selection.ctx_size.min(self.cfg.ctx_size.max(1024));
        let log_dir = data_dir.join("logs");
        let server = supervisor::start(&opts, &info, &log_dir, self.cfg.startup_timeout_secs).await?;
        let port = server.port;
        self.server = Some(server);
        Ok(port)
    }

    /// 停止托管服务。
    pub async fn stop(&mut self) -> Result<()> {
        if let Some(s) = self.server.as_mut() { s.stop().await?; }
        self.server = None;
        Ok(())
    }
}

// ---- 配置落盘 ----

/// 把 `[api]` 与 `[local]` 写回 TOML 配置，保留文件里其余段落。
/// 不依赖 Config 的 Serialize 实现，直接操作 `toml::Value` 表。
pub fn save_config(path: &Path, api: &ApiConfig, local: &LocalConfig) -> Result<()> {
    if let Some(parent) = path.parent() {
        if !parent.as_os_str().is_empty() { std::fs::create_dir_all(parent)?; }
    }
    let mut doc: toml::Value = if path.is_file() {
        let text = std::fs::read_to_string(path)
            .with_context(|| format!("读取配置失败：{}", path.display()))?;
        toml::from_str(&text).with_context(|| format!("解析配置失败：{}", path.display()))?
    } else {
        toml::Value::Table(toml::map::Map::new())
    };
    let root = doc.as_table_mut().ok_or_else(|| anyhow!("配置文件不是 TOML 表"))?;
    let mut api_tbl = toml::map::Map::new();
    api_tbl.insert("base_url".into(), toml::Value::String(api.base_url.clone()));
    api_tbl.insert("api_key".into(), toml::Value::String(api.api_key.clone()));
    api_tbl.insert("model".into(), toml::Value::String(api.model.clone()));
    api_tbl.insert("temperature".into(), toml::Value::Float(api.temperature as f64));
    api_tbl.insert("max_tokens".into(), toml::Value::Integer(api.max_tokens as i64));
    api_tbl.insert("stream".into(), toml::Value::Boolean(api.stream));
    api_tbl.insert("timeout_secs".into(), toml::Value::Integer(api.timeout_secs as i64));
    root.insert("api".into(), toml::Value::Table(api_tbl));

    let mut local_tbl = toml::map::Map::new();
    local_tbl.insert("enabled".into(), toml::Value::Boolean(local.enabled));
    local_tbl.insert("runtime".into(), toml::Value::String(local.runtime.clone()));
    local_tbl.insert("model_path".into(), toml::Value::String(local.model_path.clone()));
    local_tbl.insert("devices".into(), toml::Value::Array(local.devices.iter().cloned().map(toml::Value::String).collect()));
    local_tbl.insert("n_gpu_layers".into(), toml::Value::Integer(local.n_gpu_layers as i64));
    local_tbl.insert("ctx_size".into(), toml::Value::Integer(local.ctx_size as i64));
    local_tbl.insert("flash_attn".into(), toml::Value::Boolean(local.flash_attn));
    local_tbl.insert("thinking".into(), toml::Value::Boolean(local.thinking));
    local_tbl.insert("reasoning_budget".into(), toml::Value::Integer(local.reasoning_budget));
    local_tbl.insert("port".into(), toml::Value::Integer(local.port as i64));
    local_tbl.insert("auto_start".into(), toml::Value::Boolean(local.auto_start));
    local_tbl.insert("startup_timeout_secs".into(), toml::Value::Integer(local.startup_timeout_secs as i64));
    root.insert("local".into(), toml::Value::Table(local_tbl));

    let text = toml::to_string_pretty(&doc).context("序列化配置失败")?;
    std::fs::write(path, text).with_context(|| format!("写入配置失败：{}", path.display()))
}

// ---- 交互向导（P1） ----

/// 终端交互读取一行输入；空行或读取失败时返回默认值。
fn prompt_line(prompt: &str, default: &str) -> String {
    print!("{prompt}");
    let _ = std::io::stdout().flush();
    let mut line = String::new();
    let Ok(_) = std::io::stdin().lock().read_line(&mut line) else { return default.to_string() };
    let s = line.trim();
    if s.is_empty() { default.to_string() } else { s.to_string() }
}

/// 下载内置目录项（含分片）到 `<data_dir>/models/<repo>/`。
pub async fn deploy_entry(
    entry: &ModelEntry,
    data_dir: &Path,
    quant_override: Option<&str>,
) -> Result<PathBuf> {
    let quant = quant_override.unwrap_or(entry.quant);
    let file = download::resolve_remote_file(entry.repo, quant, entry.file).await?;
    let shards = download::shards_for_first(&file);
    let dest_dir = data_dir.join("models").join(entry.repo.replace('/', "__"));
    let mut first_path = None;
    for shard in &shards {
        let dest = dest_dir.join(shard.rsplit('/').next().unwrap_or(shard));
        println!("下载 {} / {} → {}", entry.id, shard, dest.display());
        let target = download::DownloadTarget {
            repo: entry.repo.to_string(), file: shard.clone(), dest: dest.clone(),
            expected_sha256: None,
        };
        let outcome = download::download(&target, |done, total| {
            if total > 0 {
                print!("\r  {:.1} / {:.1} MiB ({:.0}%)",
                    done as f64 / 1048576.0, total as f64 / 1048576.0, done as f64 * 100.0 / total as f64);
            } else {
                print!("\r  {:.1} MiB", done as f64 / 1048576.0);
            }
            let _ = std::io::stdout().flush();
        }).await?;
        println!("\n  SHA-256: {}{}", outcome.sha256, if outcome.reused { "（复用）" } else { "" });
        if first_path.is_none() { first_path = Some(outcome.path); }
    }
    first_path.ok_or_else(|| anyhow!("模型下载失败：没有产生权重文件"))
}

/// `--local-setup` 交互式向导：探测 → 选型 → 下载 → 写配置 → 试跑。
pub async fn setup_wizard(config_path: &Path, cfg: &mut Config) -> Result<()> {
    println!("{}", doctor(cfg));
    let info = runtime::find_runtime(&cfg.local.runtime)
        .ok().and_then(|p| runtime::probe(&p).ok())
        .ok_or_else(|| anyhow!("请先安装并配置 llama-server，再运行 --local-setup"))?;
    let vram = gpu::max_vram_mib(&info.devices);
    println!("\n== 可选模型（按当前显存适配排序）==");
    let rows = catalog::recommended_for_vram(vram);
    for (i, (m, fit)) in rows.iter().enumerate() {
        println!("  {}. {:<22} {:.1}B  {:<7}  {:<14} {}",
            i + 1, m.id, m.params_b, m.quant, fit.label(), m.note);
    }
    let choice = prompt_line("\n选择模型编号（回车=1）：", "1");
    let idx: usize = choice.parse().context("请输入有效编号")?;
    let (entry, _) = rows.get(idx.saturating_sub(1)).ok_or_else(|| anyhow!("编号超出范围"))?;
    let data_dir = cfg.resolve_path(&cfg.app.data_dir);
    let path = deploy_entry(entry, &data_dir, None).await?;
    let selection = selection_for_entry(entry, path);

    cfg.local.enabled = true;
    cfg.local.model_path = selection.model_path.to_string_lossy().to_string();
    cfg.local.ctx_size = selection.ctx_size;
    cfg.local.devices = gpu::recommend_devices(&info.devices);
    cfg.local.n_gpu_layers = if info.has_gpu() { -1 } else { 0 };
    let port = supervisor::resolve_port(cfg.local.port).await;
    cfg.local.port = port;
    cfg.api.base_url = format!("http://127.0.0.1:{port}/v1");
    cfg.api.model = selection.alias.clone();
    cfg.api.api_key = "local".into();
    cfg.api.timeout_secs = cfg.api.timeout_secs.max(600);
    // 温度贴近 Qwen3 / R1-Distill 官方推荐（思考模式 0.6，禁贪心）。
    cfg.api.temperature = 0.6;
    save_config(config_path, &cfg.api, &cfg.local)?;
    println!("\n已写入配置：{}", config_path.display());

    // 试跑：拉起服务并打印 /health 状态。
    let mut rt = LocalRuntime::new(cfg.local.clone());
    let p = rt.start_server(&selection, &data_dir).await?;
    println!("本机模型已就绪：http://127.0.0.1:{p}/v1（模型 {}）", selection.alias);
    println!("直接运行 `ai-reply-cli --config {}` 即可开始对话", config_path.display());
    rt.stop().await?;
    Ok(())
}

// ---- 单元测试 ----

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn selection_for_entry_maps_family_and_capability() {
        let m = catalog::by_id("r1-distill-qwen-7b").unwrap();
        let s = selection_for_entry(m, PathBuf::from("r1.gguf"));
        assert_eq!(s.alias, "r1-distill-qwen-7b");
        assert_eq!(s.family, ModelFamily::R1DistillQwen);
        assert!(s.capability.allow_tools());
        assert_eq!(s.template_supports_thinking, false);
        let p = policy_for(&s, &LocalConfig::default());
        assert!(p.fold_system_into_user);
        assert!(p.allow_json_mode);
    }

    #[test]
    fn small_model_policy_disables_json_and_tools() {
        let m = catalog::by_id("qwen3-1.7b").unwrap();
        let s = selection_for_entry(m, PathBuf::from("small.gguf"));
        let p = policy_for(&s, &LocalConfig::default());
        assert!(!p.allow_json_mode);
        assert!(!p.allow_tools);
        assert!(!p.fold_system_into_user);
    }

    #[test]
    fn save_config_preserves_other_sections() {
        let dir = tempfile::tempdir().unwrap();
        let path = dir.path().join("config.toml");
        std::fs::write(&path, "[server]\nport = 8787\n").unwrap();
        let mut cfg = Config::default();
        cfg.api.base_url = "http://127.0.0.1:8080/v1".into();
        cfg.api.model = "qwen3-4b".into();
        cfg.local.enabled = true;
        save_config(&path, &cfg.api, &cfg.local).unwrap();
        let text = std::fs::read_to_string(&path).unwrap();
        assert!(text.contains("[server]"));
        assert!(text.contains("[local]"));
        assert!(text.contains("model = \"qwen3-4b\""));
        let reloaded = Config::parse(&path).unwrap();
        assert!(reloaded.local.enabled);
        assert_eq!(reloaded.local.port, 8080);
    }
}
