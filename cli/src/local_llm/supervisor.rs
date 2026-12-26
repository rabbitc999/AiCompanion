//! llama-server 子进程托管。
//!
//! 负责参数拼装、端口探测、健康检查、日志重定向与优雅退出；
//! 显式传 `--host 127.0.0.1 --port <port>`，不依赖不同 llama.cpp 版本的默认端口。

use super::runtime::RuntimeInfo;
use anyhow::{anyhow, Context, Result};
use std::path::{Path, PathBuf};
use std::process::Stdio;
use std::time::{Duration, Instant};
use tokio::process::{Child, Command};

// ---- 启动参数 ----

/// 拉起一次 llama-server 所需的全部参数。
#[derive(Debug, Clone)]
pub struct StartOptions {
    /// GGUF 权重绝对路径。
    pub model_path: PathBuf,
    /// OpenAI 响应里返回的模型别名（同时用于能力分级匹配）。
    pub alias: String,
    /// `--device` 列表；空表示自动；`["none"]` 表示强制纯 CPU。
    pub devices: Vec<String>,
    /// GPU 卸载层数：-1=all，0=CPU，N=指定。
    pub n_gpu_layers: i32,
    /// 上下文长度。
    pub ctx_size: u32,
    /// 是否启用 Flash Attention。
    pub flash_attn: bool,
    /// 监听端口（被占用时自动顺延）。
    pub port: u16,
    /// 默认是否开启思考。
    pub thinking: bool,
    /// 推理预算：0=关闭思考，-1=不限，>0=上限 token。
    pub reasoning_budget: i64,
    /// 模板是否支持 `enable_thinking`（Qwen3）。
    pub template_supports_thinking: bool,
}

impl StartOptions {
    /// 由配置与解析后的模型能力构造默认参数。
    pub fn from_config(
        cfg: &crate::config::LocalConfig,
        model_path: PathBuf,
        alias: String,
        template_supports_thinking: bool,
    ) -> Self {
        Self {
            model_path,
            alias,
            devices: cfg.devices.clone(),
            n_gpu_layers: cfg.n_gpu_layers,
            ctx_size: cfg.ctx_size,
            flash_attn: cfg.flash_attn,
            port: cfg.port,
            thinking: cfg.thinking,
            reasoning_budget: cfg.reasoning_budget,
            template_supports_thinking,
        }
    }
}

/// 按运行时能力拼装 argv（纯函数，便于单测）。
pub fn build_args(opts: &StartOptions, runtime: &RuntimeInfo) -> Vec<String> {
    let mut args = vec![
        "-m".into(), opts.model_path.to_string_lossy().to_string(),
        "--alias".into(), opts.alias.clone(),
        "--host".into(), "127.0.0.1".into(),
        "--port".into(), opts.port.to_string(),
        "-c".into(), opts.ctx_size.to_string(),
        "-ngl".into(), ngl_value(opts.n_gpu_layers),
    ];
    if !opts.devices.is_empty() {
        args.push("-dev".into());
        args.push(opts.devices.join(","));
    }
    if opts.flash_attn { args.push("-fa".into()); args.push("on".into()); }
    if runtime.supports("jinja") { args.push("--jinja".into()); }
    if runtime.supports("reasoning-format") {
        args.push("--reasoning-format".into());
        args.push("deepseek".into());
    }
    // 不传 `--fit on`：它会覆盖显式 `-c`，把配置上下文悄悄压缩到 2048，
    // 导致较长的角色系统提示词直接超上下文报错；上下文完全由配置 ctx_size 决定。
    // 思考预算：0 = 立即结束思考，-1 = 不限，N = 硬上限。
    // 模板不支持 enable_thinking 时（如 R1-Distill），关思考必须靠预算 0 生效。
    let effective_budget = if !opts.thinking && !opts.template_supports_thinking {
        0
    } else {
        opts.reasoning_budget
    };
    if effective_budget >= 0 && runtime.supports("reasoning-budget") {
        args.push("--reasoning-budget".into());
        args.push(effective_budget.to_string());
    }
    // 关闭思考时优先走 Qwen3 官方模板变量；R1-Distill 没有该变量，
    // 靠上面的 --reasoning-budget 0 生效。
    if !opts.thinking && opts.template_supports_thinking && runtime.supports("chat-template-kwargs") {
        args.push("--chat-template-kwargs".into());
        args.push(r#"{"enable_thinking": false}"#.into());
    }
    args
}

/// 把 -1 映射为 `all`（旧构建可回退 `99`）。
fn ngl_value(n: i32) -> String {
    if n < 0 { "all".into() } else { n.to_string() }
}

// ---- 服务管理 ----

/// 一个被 CLI 托管的 llama-server 进程。
pub struct LocalServer {
    child: Option<Child>,
    /// 实际监听端口（可能与配置端口不同，若原端口被占用则顺延）。
    pub port: u16,
    /// 模型别名。
    pub alias: String,
    /// 日志文件路径。
    pub log_file: PathBuf,
    /// pid 文件路径。
    pub pid_file: PathBuf,
    /// 是否为接管已有进程（true 时不拥有 child，停止时只删 pid 文件）。
    pub adopted: bool,
}

impl LocalServer {
    /// 停止托管进程并清理 pid 文件。
    pub async fn stop(&mut self) -> Result<()> {
        if let Some(mut child) = self.child.take() {
            let _ = child.start_kill();
            let _ = child.wait().await;
        }
        if self.pid_file.exists() { let _ = std::fs::remove_file(&self.pid_file); }
        Ok(())
    }
}

impl Drop for LocalServer {
    /// 进程退出时尽力杀掉子进程，避免孤儿进程长期占用显存。
    fn drop(&mut self) {
        if let Some(child) = self.child.as_mut() {
            let _ = child.start_kill();
        }
        if self.pid_file.exists() { let _ = std::fs::remove_file(&self.pid_file); }
    }
}

/// 探测本机 llama-server 的 `/health` 是否返回 200。
pub async fn health(port: u16) -> bool {
    let Ok(client) = reqwest::Client::builder().timeout(Duration::from_millis(800)).build() else {
        return false;
    };
    let Ok(resp) = client.get(format!("http://127.0.0.1:{port}/health")).send().await else {
        return false;
    };
    resp.status().is_success()
}

/// 在 `port..port+20` 里找一个没有服务占用的端口。
/// 配置端口本身空闲时直接返回它；被别的模型占用时才顺延。
pub async fn resolve_port(port: u16) -> u16 {
    if !health(port).await { return port; }
    for delta in 1..=20u16 {
        let candidate = port.saturating_add(delta);
        if !health(candidate).await { return candidate; }
    }
    port
}

/// 若目标端口已有健康服务且模型别名匹配，直接接管，不重复占显存。
pub async fn adopt(port: u16, alias: &str) -> Option<u16> {
    if !health(port).await { return None; }
    let Ok(client) = reqwest::Client::builder().timeout(Duration::from_secs(2)).build() else {
        return None;
    };
    let Ok(resp) = client.get(format!("http://127.0.0.1:{port}/v1/models")).send().await else {
        return Some(port);
    };
    if !resp.status().is_success() { return Some(port); }
    let Ok(json) = resp.json::<serde_json::Value>().await else { return Some(port); };
    let ids = json.get("data").and_then(|d| d.as_array()).cloned().unwrap_or_default();
    if ids.is_empty() { return Some(port); }
    let matched = ids.iter().any(|m| {
        m.get("id").and_then(|v| v.as_str()).map(|id| id == alias).unwrap_or(false)
    });
    if matched { Some(port) } else { None }
}

/// 启动或接管 llama-server，并等待 `/health` 就绪。
///
/// `log_dir` 通常是 `<data_dir>/logs`。等待超时后返回带日志路径的错误，方便定位 OOM 或后端问题。
pub async fn start(
    opts: &StartOptions,
    runtime: &RuntimeInfo,
    log_dir: &Path,
    timeout_secs: u64,
) -> Result<LocalServer> {
    std::fs::create_dir_all(log_dir)
        .with_context(|| format!("创建日志目录失败：{}", log_dir.display()))?;
    let log_file = log_dir.join("llama-server.log");
    let pid_file = log_dir.join("llama-server.pid");

    // 已有同模型服务：直接接管。
    if let Some(port) = adopt(opts.port, &opts.alias).await {
        let _ = std::fs::write(&pid_file, "adopted");
        return Ok(LocalServer {
            child: None, port, alias: opts.alias.clone(), log_file, pid_file, adopted: true,
        });
    }
    if !opts.model_path.is_file() {
        return Err(anyhow!("权重文件不存在：{}", opts.model_path.display()));
    }
    let mut opts = opts.clone();
    opts.port = resolve_port(opts.port).await;

    let args = build_args(&opts, runtime);
    let log = std::fs::OpenOptions::new().create(true).append(true).open(&log_file)
        .with_context(|| format!("打开日志失败：{}", log_file.display()))?;
    let err_log = log.try_clone()?;
    let mut child = Command::new(&runtime.path)
        .args(&args)
        .stdout(Stdio::from(log))
        .stderr(Stdio::from(err_log))
        .kill_on_drop(true)
        .spawn()
        .with_context(|| format!("启动 llama-server 失败：{}", runtime.path.display()))?;
    if let Some(pid) = child.id() {
        let _ = std::fs::write(&pid_file, pid.to_string());
    }

    let deadline = Instant::now() + Duration::from_secs(timeout_secs.max(5));
    while Instant::now() < deadline {
        if let Ok(Some(status)) = child.try_wait() {
            return Err(anyhow!(
                "llama-server 提前退出（{status}），请查看日志：{}",
                log_file.display()
            ));
        }
        if health(opts.port).await {
            return Ok(LocalServer {
                child: Some(child), port: opts.port, alias: opts.alias.clone(),
                log_file, pid_file, adopted: false,
            });
        }
        tokio::time::sleep(Duration::from_millis(500)).await;
    }
    let _ = child.start_kill();
    Err(anyhow!(
        "等待 llama-server 就绪超时（{} 秒），请查看日志：{}",
        timeout_secs, log_file.display()
    ))
}

// ---- 单元测试 ----

#[cfg(test)]
mod tests {
    use super::*;
    use std::collections::HashSet;

    fn runtime(flags: &[&str]) -> RuntimeInfo {
        RuntimeInfo {
            path: PathBuf::from("llama-server"),
            version: "b7000".into(),
            flags: flags.iter().map(|s| s.to_string()).collect::<HashSet<_>>(),
            devices: vec![],
        }
    }

    fn opts() -> StartOptions {
        StartOptions {
            model_path: PathBuf::from("Qwen3-4B-Q4_K_M.gguf"),
            alias: "qwen3-4b".into(),
            devices: vec!["CUDA0".into()],
            n_gpu_layers: -1,
            ctx_size: 8192,
            flash_attn: true,
            port: 8080,
            thinking: true,
            reasoning_budget: 4096,
            template_supports_thinking: true,
        }
    }

    #[test]
    fn build_args_uses_explicit_loopback_and_thinking_flags() {
        let rt = runtime(&["jinja", "reasoning-format", "reasoning-budget", "fit", "chat-template-kwargs"]);
        let args = build_args(&opts(), &rt);
        assert!(args.windows(2).any(|w| w == ["--host", "127.0.0.1"]));
        assert!(args.windows(2).any(|w| w == ["--port", "8080"]));
        assert!(args.windows(2).any(|w| w == ["-ngl", "all"]));
        assert!(args.windows(2).any(|w| w == ["-dev", "CUDA0"]));
        assert!(args.windows(2).any(|w| w == ["--reasoning-format", "deepseek"]));
        assert!(args.windows(2).any(|w| w == ["--reasoning-budget", "4096"]));
        assert!(args.windows(2).any(|w| w == ["-c", "8192"]));
        assert!(!args.contains(&"--fit".to_string()), "显式 -c 不应被 --fit 覆盖");
        assert!(args.contains(&"--jinja".to_string()));
    }

    #[test]
    fn build_args_disables_thinking_via_template_when_off() {
        let rt = runtime(&["jinja", "reasoning-format", "reasoning-budget", "chat-template-kwargs"]);
        let mut o = opts();
        o.thinking = false;
        o.reasoning_budget = 0;
        let args = build_args(&o, &rt);
        assert!(args.windows(2).any(|w| w == ["--reasoning-budget", "0"]));
        assert!(args.windows(2).any(|w| w == ["--chat-template-kwargs", r#"{"enable_thinking": false}"#]));
    }

    #[test]
    fn r1_distill_thinking_off_forces_zero_budget() {
        let rt = runtime(&["jinja", "reasoning-format", "reasoning-budget"]);
        let mut o = opts();
        o.thinking = false;
        o.reasoning_budget = 4096;
        o.template_supports_thinking = false;
        let args = build_args(&o, &rt);
        assert!(args.windows(2).any(|w| w == ["--reasoning-budget", "0"]));
    }

    #[test]
    fn older_runtime_degrades_gracefully() {
        let args = build_args(&opts(), &runtime(&[]));
        assert!(!args.contains(&"--jinja".to_string()));
        assert!(!args.contains(&"--reasoning-format".to_string()));
        assert!(!args.contains(&"--fit".to_string()));
        assert!(args.windows(2).any(|w| w == ["-c", "8192"]));
    }

    /// 用本机 mock 服务验证 /health 探测、端口复用与同模型接管。
    #[tokio::test]
    async fn health_and_adopt_against_mock_server() {
        use axum::{routing::get, Json, Router};
        let app = Router::new()
            .route("/health", get(|| async { Json(serde_json::json!({"status":"ok"})) }))
            .route("/v1/models", get(|| async {
                Json(serde_json::json!({"data":[{"id":"qwen3-4b"}]}))
            }));
        let listener = tokio::net::TcpListener::bind("127.0.0.1:0").await.unwrap();
        let port = listener.local_addr().unwrap().port();
        let handle = tokio::spawn(async move { axum::serve(listener, app).await.unwrap() });
        assert!(health(port).await);
        // 端口已被其它模型占用时会顺延到下一个空闲端口；空闲端口本身不跳过。
        assert_ne!(resolve_port(port).await, port);
        let idle = {
            let l = tokio::net::TcpListener::bind("127.0.0.1:0").await.unwrap();
            let p = l.local_addr().unwrap().port();
            drop(l);
            p
        };
        assert_eq!(resolve_port(idle).await, idle);
        assert_eq!(adopt(port, "qwen3-4b").await, Some(port));
        assert_eq!(adopt(port, "other-model").await, None);
        handle.abort();
    }
}
