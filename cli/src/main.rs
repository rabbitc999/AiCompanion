// 部分结构体字段 / 函数是刻意保留的公共 API：与手机端 schema 对齐（如 MoodState.at/cause、
// MoodEvent 的历史遗留字段）、供手动摘要改写等后续命令使用（build_rewrite_messages/soothe），
// 或被测试覆盖但生产路径暂不调用（stream_preview/plan_tokens）。统一在此收敛 dead_code 告警。
#![allow(dead_code)]

//! ai-reply-cli — 陪伴Ta 的命令行外壳（REPL / 单次问答 / QQ 机器人 / 本地 API / 桥接）。
//!
//! 内核逻辑在库 `companion_core` 里；本文件只做参数解析、REPL 交互与各模式分流：
//!   cargo run --                       进入当前角色的 REPL
//!   cargo run -- "你好"                 单次问答后退出
//!   cargo run -- --character 小雪      指定角色
//!   cargo run -- --new 小雪             新建角色
//!   cargo run -- --config my.toml      指定配置文件
//!   cargo run -- --serve               启动全量服务：本地 API / 管理台 + QQ + 微信 + 手机备份
//!   cargo run -- --serve --install-autostart   登记开机自启动后退出
//!   cargo run -- --bridge              stdio JSON 帧桥（给其它语言宿主）

use anyhow::{anyhow, Context, Result};
use clap::Parser;
use companion_core::ai::AiClient;
use companion_core::backup;
use companion_core::chat::CompanionEngine;
use companion_core::companion;
use companion_core::config::Config;
use companion_core::local_llm;
use companion_core::mood;
use companion_core::persona;
use companion_core::plugin::PluginManager;
use companion_core::service::CompanionService;
use companion_core::storage::{CompanionProfile, GlobalSettings, Store};
use companion_core::summary;
use companion_core::{ai, chat};
use rustyline::error::ReadlineError;
use rustyline::DefaultEditor;
use std::path::{Path, PathBuf};
use std::sync::Arc;

/// 命令行参数：配置文件、单次提问、模型、插件开关、角色操作与各运行模式。
#[derive(Parser, Debug)]
#[command(name = "ai-reply-cli", version, about = "陪伴Ta CLI — 单聊完整移植 + Lua 插件 + QQ / 微信机器人 + 本地服务")]
struct Cli {
    #[arg(long, default_value = "config.toml")]
    config: PathBuf,
    /// 单次提问；给了就答完退出，不进 REPL。
    prompt: Option<String>,
    #[arg(long)]
    model: Option<String>,
    #[arg(long)]
    no_plugins: bool,
    /// 要使用的角色名（不存在会提示先用 --new 创建）。
    #[arg(long, short = 'c')]
    character: Option<String>,
    /// 新建一个角色后进入 REPL。
    #[arg(long)]
    new: Option<String>,
    /// 启动手机备份同步服务（局域网 TCP，接收/下发加密 .bak），不进入聊天。
    #[arg(long)]
    sync: bool,
    /// 同步服务监听端口，覆盖 config 的 [sync].port。
    #[arg(long)]
    sync_port: Option<u16>,
    /// 同步服务监听地址，覆盖 config 的 [sync].bind。
    #[arg(long)]
    sync_bind: Option<String>,
    /// 同步服务备份目录，覆盖 config 的 [sync].dir。
    #[arg(long)]
    sync_dir: Option<PathBuf>,
    /// 启动全量服务：本地 HTTP/WS API、浏览器管理台、QQ 机器人、微信 ClawBot 与手机备份同步。
    #[arg(long)]
    serve: bool,
    /// 启动 stdio JSON 帧桥（给非 Rust 宿主）。
    #[arg(long)]
    bridge: bool,
    /// 发起 QQ 机器人扫码绑定（终端二维码 / 链接），成功后写入 data_dir/qq_credentials.json。
    #[arg(long)]
    qq_bind: bool,
    /// 发起微信 ClawBot 扫码登录，凭据写入 data_dir/weixin/credentials.json。
    #[arg(long)]
    wx_bind: bool,
    /// 覆盖本地 API 端口。
    #[arg(long)]
    port: Option<u16>,
    /// 覆盖本地 API 绑定地址。
    #[arg(long)]
    bind: Option<String>,
    /// 安装开机（登录）自启动：按 --serve 全量服务登记，完成后退出。
    #[arg(long, visible_alias = "autostart")]
    install_autostart: bool,
    /// 卸载开机（登录）自启动：删除系统登记项与启动脚本，完成后退出。
    #[arg(long)]
    uninstall_autostart: bool,
    /// Windows 下隐藏控制台窗口（仅在进程独占控制台时生效，从终端启动不会隐藏终端）。
    #[arg(long)]
    hide_console: bool,
    /// 本机模型部署向导：探测显卡 → 选模型与量化 → 下载校验 → 写配置 → 试跑。
    #[arg(long)]
    local_setup: bool,
    /// 打印本机模型环境诊断（llama-server 后端、显卡、显存与配置）。
    #[arg(long)]
    local_status: bool,
    /// 前台启动本机 llama-server（Ctrl-C 停止，供其它程序复用）。
    #[arg(long)]
    local_start: bool,
    /// 停止本机 llama-server（按 pid 文件）后退出。
    #[arg(long)]
    local_stop: bool,
    /// 直接指定本机 GGUF 权重路径（覆盖 [local].model_path）。
    #[arg(long)]
    local_model: Option<PathBuf>,
}

/// 程序入口：运行主流程，出错时打印并退出码 1。
#[tokio::main]
async fn main() {
    if let Err(e) = run().await {
        eprintln!("错误：{e:#}");
        std::process::exit(1);
    }
}

/// 挑一个默认角色：优先 --character；否则用已有角色里的第一个；否则默认「糖糖」。
/// 只从本地基础角色里挑，排除 QQ 模板 / 克隆目录。
fn pick_character(store: &Store, _settings: &GlobalSettings, cli: &Cli) -> Result<String> {
    let existing = store.list_local_characters()?;
    if let Some(name) = &cli.character {
        if !existing.iter().any(|n| n == name) {
            anyhow::bail!("角色「{name}」不存在，已有角色：{}", existing.join("、"));
        }
        return Ok(name.clone());
    }
    if !existing.is_empty() {
        return Ok(existing[0].clone());
    }
    Ok(companion::DEFAULT_NAME.to_string())
}

/// 构造手机备份同步配置：命令行 `--sync-*` 优先，其次 config.toml 的 `[sync]`。
fn backup_config(cli: &Cli, cfg: &Config) -> backup::BackupConfig {
    backup::BackupConfig {
        bind: cli.sync_bind.clone().unwrap_or_else(|| cfg.sync.bind.clone()),
        port: cli.sync_port.unwrap_or(cfg.sync.port),
        dir: cli.sync_dir.clone().unwrap_or_else(|| cfg.resolve_path(&cfg.sync.dir)),
    }
}

/// 计算开机自启动的启动命令：以当前 exe / 工作目录 / 配置路径为基准，
/// 统一登记 `--serve` 全量服务（API / 管理台 + QQ + 微信 + 手机备份）。
fn auto_launch_spec(cli: &Cli, cfg: &Config) -> Result<companion_core::autostart::LaunchSpec> {
    let cwd = std::env::current_dir()?;
    let exe = std::env::current_exe()?;
    let config_abs = if cli.config.is_absolute() { cli.config.clone() } else { cwd.join(&cli.config) };
    let mut args: Vec<String> = vec!["--serve".into()];
    if cli.hide_console { args.push("--hide-console".into()); }
    if let Some(port) = cli.port {
        args.push("--port".into());
        args.push(port.to_string());
    }
    if let Some(bind) = &cli.bind {
        args.push("--bind".into());
        args.push(bind.clone());
    }
    if cli.no_plugins { args.push("--no-plugins".into()); }
    args.push("--config".into());
    args.push(config_abs.to_string_lossy().to_string());
    let data_dir = cfg.resolve_path(&cfg.app.data_dir);
    let launcher = companion_core::autostart::LaunchSpec::default_launcher(&data_dir);
    Ok(companion_core::autostart::LaunchSpec { workdir: cwd, program: exe, args, launcher })
}

/// 读取 pid 文件并停止 CLI 托管的 llama-server（外部接管的进程不碰）。
fn stop_local_pid(cfg: &Config) -> Result<()> {
    let pid_file = cfg.resolve_path(&cfg.app.data_dir).join("logs").join("llama-server.pid");
    if !pid_file.is_file() {
        println!("未找到本机模型进程记录：{}", pid_file.display());
        return Ok(());
    }
    let content = std::fs::read_to_string(&pid_file)?.trim().to_string();
    if content == "adopted" {
        let _ = std::fs::remove_file(&pid_file);
        println!("当前服务由外部程序启动，CLI 不停止它");
        return Ok(());
    }
    let pid: u32 = content.parse().context("pid 文件内容非法")?;
    #[cfg(windows)]
    {
        let status = std::process::Command::new("taskkill").args(["/PID", &pid.to_string(), "/F"]).status()?;
        println!("停止 llama-server（PID {pid}）：{status}");
    }
    #[cfg(not(windows))]
    {
        let status = std::process::Command::new("kill").arg(pid.to_string()).status()?;
        println!("停止 llama-server（PID {pid}）：{status}");
    }
    let _ = std::fs::remove_file(&pid_file);
    Ok(())
}

/// 若启用了本机模型，按当前配置拉起服务并把本地策略下发给 AiClient。
/// 返回的 `LocalRuntime` 必须由调用方持有到进程退出，Drop 时会自动清理子进程。
async fn prepare_local_runtime(cfg: &mut Config, ai: &AiClient) -> Result<local_llm::LocalRuntime> {
    let mut rt = local_llm::LocalRuntime::new(cfg.local.clone());
    if !cfg.local.enabled || cfg.local.model_path.trim().is_empty() {
        return Ok(rt);
    }
    let path = PathBuf::from(&cfg.local.model_path);
    if !path.is_file() {
        eprintln!("[local] 权重不存在：{}（跳过自动启动）", path.display());
        return Ok(rt);
    }
    let selection = local_llm::inspect_selection(&path)?;
    ai.set_local_policy(local_llm::policy_for(&selection, &cfg.local));
    if cfg.local.auto_start {
        let data_dir = cfg.resolve_path(&cfg.app.data_dir);
        let port = rt.start_server(&selection, &data_dir).await?;
        if port != cfg.local.port {
            anyhow::bail!("本机服务端口由 {} 变为 {}，请重启 CLI 以重建客户端端点", cfg.local.port, port);
        }
        cfg.api.base_url = format!("http://127.0.0.1:{port}/v1");
        cfg.api.model = selection.alias.clone();
        ai.set_model(selection.alias.clone());
        println!("[local] llama-server 已就绪：{}（{}）", cfg.api.base_url, selection.alias);
    }
    Ok(rt)
}

/// 主流程：解析参数与配置 → 同步服务分流 → 初始化服务 → 全量服务 / 桥 / 单次问答 / REPL。
async fn run() -> Result<()> {
    let cli = Cli::parse();
    let headless = cli.sync || cli.serve || cli.bridge || cli.qq_bind || cli.wx_bind
        || cli.install_autostart || cli.uninstall_autostart
        || cli.local_setup || cli.local_status || cli.local_start || cli.local_stop;
    // 无头模式只解析配置、不校验 API Key（GUI 可能只是来看设置；QQ 缺 Key 时 turn 会报 AUTH）。
    let mut cfg = if headless { Config::parse(&cli.config)? } else { Config::load(&cli.config)? };
    // --serve 启动全量服务；[server].enabled = true 等价。
    let serve_mode = cli.serve || cfg.server.enabled;

    // ---- 纯备份同步模式（--sync）：不加载 AI / 插件 / 角色，只做 TCP 备份中转 ----
    if cli.sync {
        return backup::run(&backup_config(&cli, &cfg));
    }

    // ---- 本机模型独立命令（--local-*）：不进入聊天，直接管理 llama-server ----
    if cli.local_status {
        println!("{}", local_llm::doctor(&cfg));
        return Ok(());
    }
    if cli.local_stop {
        return stop_local_pid(&cfg);
    }
    if cli.local_setup {
        return local_llm::setup_wizard(&cli.config, &mut cfg).await;
    }
    if cli.local_start {
        let path = cli.local_model.clone()
            .map(|p| p.to_string_lossy().to_string())
            .unwrap_or_else(|| cfg.local.model_path.clone());
        if path.trim().is_empty() {
            anyhow::bail!("未配置本机权重：先用 --local-setup 或在 [local].model_path 指定 .gguf");
        }
        let selection = local_llm::inspect_selection(std::path::Path::new(&path))?;
        let mut rt = local_llm::LocalRuntime::new(cfg.local.clone());
        let data_dir = cfg.resolve_path(&cfg.app.data_dir);
        let port = rt.start_server(&selection, &data_dir).await?;
        println!("本机模型已启动：http://127.0.0.1:{port}/v1（{}），按 Ctrl-C 停止", selection.alias);
        let _ = tokio::signal::ctrl_c().await;
        rt.stop().await?;
        return Ok(());
    }

    // ---- 命令行覆盖配置（模型 / 端口 / 绑定地址 / 禁用插件）----
    if let Some(model) = &cli.model {
        cfg.api.model = model.clone();
    }
    if let Some(path) = &cli.local_model {
        cfg.local.model_path = path.to_string_lossy().to_string();
        cfg.local.enabled = true;
    }
    // 本机模型模式下先探测端口并校正 [api] 端点，再构造 AiClient（其 base_url 构造后不可变）。
    if cfg.local.enabled && !cfg.local.model_path.trim().is_empty() {
        if !ai::is_loopback_url(&cfg.api.base_url) {
            cfg.api.base_url = format!("http://127.0.0.1:{}/v1", cfg.local.port);
        }
        if cfg.api.api_key.trim().is_empty() { cfg.api.api_key = "local".into(); }
        let resolved = local_llm::supervisor::resolve_port(cfg.local.port).await;
        if resolved != cfg.local.port {
            eprintln!("[local] 端口 {} 已被占用，顺延到 {}", cfg.local.port, resolved);
            cfg.local.port = resolved;
            cfg.api.base_url = format!("http://127.0.0.1:{resolved}/v1");
        }
    }
    if let Some(port) = cli.port { cfg.server.port = port; }
    if let Some(bind) = &cli.bind { cfg.server.bind = bind.clone(); }
    if cli.no_plugins {
        // 与旧行为一致：指向不存在的目录等价于禁用全部插件。
        cfg.app.plugins_dir = "__no_plugins__".into();
        cfg.app.plugin_paths = vec!["__no_plugins__".into()];
        cfg.plugins.clear();
        eprintln!("[plugins] 已通过 --no-plugins 禁用");
    }

    // ---- 开机自启动：安装 / 卸载（独立命令，处理完退出）----
    if cli.uninstall_autostart {
        let data_dir = cfg.resolve_path(&cfg.app.data_dir);
        let launcher = companion_core::autostart::LaunchSpec::default_launcher(&data_dir);
        let existed = companion_core::autostart::uninstall(&launcher)?;
        if existed {
            println!("已移除开机自启动（{}）", launcher.display());
        } else {
            println!("开机自启动原本未设置，已确认清理（{}）", launcher.display());
        }
        return Ok(());
    }
    if cli.install_autostart {
        let spec = auto_launch_spec(&cli, &cfg)?;
        let launcher = companion_core::autostart::install(&spec)?;
        println!("已设置开机自启动：{}", spec.command_line());
        println!("启动脚本：{}", launcher.display());
        println!("如需取消：ai-reply-cli --uninstall-autostart --config {}", cli.config.display());
        return Ok(());
    }

    // 隐藏控制台窗口（Windows）：--hide-console 或 [server].hide_console = true
    if cli.hide_console || cfg.server.hide_console {
        if !companion_core::autostart::hide_own_console() {
            eprintln!("[console] 当前控制台由父终端共享，未隐藏（请在独立进程/无控制台方式启动）");
        }
    }

    // 任意模式启动前先建服务；各无头模式按需取用。
    let service = CompanionService::new(cfg.clone())?;
    let store = service.store.clone();
    let ai = service.ai.clone();
    // 本机模型：拉起 llama-server 并下发能力策略（--serve / REPL / 单次问答共享）。
    let mut local_rt = prepare_local_runtime(&mut cfg, &ai).await?;

    // ---- QQ 扫码绑定（独立命令，绑定完退出）----
    if cli.qq_bind {
        let data_dir = service.data_dir().to_path_buf();
        companion_core::qqbot::bind::run_bind(&data_dir, "AiCompanion").await?;
        return Ok(());
    }

    // ---- 微信 ClawBot 扫码登录（独立命令，登录完退出）----
    if cli.wx_bind {
        let data_dir = service.data_dir().to_path_buf();
        companion_core::weixin::bind::run_bind(&data_dir, &cfg.weixin.base_url).await?;
        return Ok(());
    }

    // ---- stdio 桥（独立模式，不启动任何通道）----
    if cli.bridge {
        return companion_core::bridge::run(service.clone()).await;
    }

    // ---- 全量服务（--serve）：本地 API / 管理台 + QQ + 微信 + 手机备份 ----
    // 任一通道启动失败都不退出，浏览器「机器人管理」里可重新扫码登录。
    if serve_mode {
        // [server].autostart = true：每次启动时自动确保自启动项已登记（失败只告警，不影响本次启动）
        if cfg.server.autostart {
            match auto_launch_spec(&cli, &cfg) {
                Ok(spec) => match companion_core::autostart::install(&spec) {
                    Ok(_) => eprintln!("[autostart] 已按 [server].autostart=true 登记开机自启动"),
                    Err(e) => eprintln!("[autostart] 登记失败（继续启动）：{e:#}"),
                },
                Err(e) => eprintln!("[autostart] 生成自启动命令失败（继续启动）：{e:#}"),
            }
        }

        // 手机备份同步：手机「备份到电脑 / 从电脑加载」直接连上来
        if let Err(e) = backup::start(&backup_config(&cli, &cfg)) {
            eprintln!("[backup] 手机备份服务未启动（继续提供本地 API）：{e:#}");
        }

        // QQ 机器人：旧配置 [qq].enabled 仅作兼容保留，--serve 下始终尝试启动；
        // 未扫码 / 凭证失效时只告警，浏览器管理台「机器人管理」里可随时扫码热启动。
        let qq_handle = match companion_core::qqbot::start(service.clone()).await {
            Ok(h) => Some(h),
            Err(e) => {
                eprintln!("[qq] 启动失败（继续提供本地 API/管理台）：{e:#}");
                None
            }
        };

        // 微信 ClawBot 通道：同 QQ，启动失败不阻断管理台与另一路通道。
        let weixin_handle = match companion_core::weixin::start(service.clone()).await {
            Ok(h) => Some(h),
            Err(e) => {
                eprintln!("[weixin] 启动失败（继续提供本地 API/管理台）：{e:#}");
                None
            }
        };

        let config_abs = if cli.config.is_absolute() { cli.config.clone() }
            else { std::env::current_dir()?.join(&cli.config) };
        return companion_core::api::serve(
            service.clone(), cfg.server.clone(), cfg.openai.clone(),
            qq_handle.clone(), weixin_handle.clone(), config_abs,
        ).await;
    }

    // ---- REPL / 单次问答 ----
    let plugins: Arc<PluginManager> = service.build_plugins()?;
    let mut settings = store.load_settings()?;

    // 新建角色：用一套合理的内置默认人格，之后可用 /tag /slider /note 定制。
    if let Some(name) = &cli.new {
        if store.list_local_characters()?.iter().any(|n| n == name) {
            anyhow::bail!("角色「{name}」已存在");
        }
        let profile = default_companion(name);
        store.save_companion(&profile)?;
        println!("已创建角色「{name}」。用 /help 查看人格定制命令。");
    }

    let name = pick_character(&store, &settings, &cli)?;
    let profile = match store.load_companion(&name) {
        Ok(p) => p,
        Err(_) => {
            let p = default_companion(&name);
            store.save_companion(&p)?;
            p
        }
    };
    let mut companion = profile;

    println!("角色：{}  ｜  插件 {} 个  ｜  工具 {} 个  ｜  输入 /help 查看命令",
        companion.name, plugins.list().len(), plugins.tool_defs().len());

    // 单次问答模式
    if let Some(question) = &cli.prompt {
        let mut engine = CompanionEngine::new(ai.clone(), plugins.clone(), store.clone(), &settings, companion.clone());
        let outcome = engine.turn(question, |_| {}).await?;
        println!("{}", outcome.text);
        if !outcome.image_paths.is_empty() {
            println!("[已保存 {} 张图片]", outcome.image_paths.len());
        }
        if !outcome.file_paths.is_empty() {
            println!("[已保存 {} 个文件]", outcome.file_paths.len());
        }
        return Ok(());
    }

    // REPL：多行输入——普通行（含空行）累积，只有单独一行 "." 才发送。
    // 这样整段粘贴聊天记录不会被每个换行拆成多次请求（军师角色尤其需要）。
    let mut editor = DefaultEditor::new()?;
    let mut buffer: Vec<String> = Vec::new();
    loop {
        let prompt = if buffer.is_empty() {
            format!("{}> ", companion.name)
        } else {
            "...> ".to_string()
        };
        let line = match editor.readline(&prompt) {
            Ok(line) => line,
            Err(ReadlineError::Interrupted) => {
                if buffer.is_empty() {
                    println!("(Ctrl-C) 已取消本行");
                } else {
                    println!("(Ctrl-C) 已清空未发送内容");
                    buffer.clear();
                }
                continue;
            }
            Err(ReadlineError::Eof) => { println!("再见"); break; }
            Err(e) => return Err(anyhow!("读取输入失败：{e}")),
        };
        let trimmed = line.trim();

        // 命令只在缓冲区为空时立即执行；多行正文里的 "/xxx" 不当命令
        if buffer.is_empty() && trimmed.starts_with('/') {
            let _ = editor.add_history_entry(trimmed);
            let quit = handle_command(
                trimmed, &mut companion, &store, &mut settings, &ai, &plugins,
                &mut cfg, &cli.config, &mut local_rt,
            ).await?;
            if quit { break; }
            continue;
        }

        // 唯一发送触发：单独一行 "."（空行只作为正文的一部分，不再自动发送）。
        let mut to_send: Option<String> = None;
        if trimmed == "." {
            if !buffer.is_empty() {
                let text = buffer.join("\n");
                buffer.clear();
                let text = text.trim_end().to_string();
                if !text.is_empty() { to_send = Some(text); }
            }
        } else {
            buffer.push(line);
        }

        if let Some(input) = to_send {
            // 全是换行/制表符/空格的内容不算消息，直接丢弃。
            if input.trim().is_empty() { continue; }
            let _ = editor.add_history_entry(&input);
            let mut engine = CompanionEngine::new(ai.clone(), plugins.clone(), store.clone(), &settings, companion.clone());
            // 模型按 JSON 协议回复时，原始流是 JSON 文本：不实时打印，解析后只打印正文。
            // 纯文本回复保留流式体验，避免把 {"text":...} 整坨甩给用户。
            let mut raw = String::new();
            let mut is_json = false;
            let mut streamed = false;
            match engine.turn(&input, |delta| {
                // 工具循环新一轮开始：清空原始缓冲，避免上一轮的工具 JSON 污染本轮判断。
                if delta == chat::STREAM_ROUND_RESET {
                    raw.clear();
                    is_json = false;
                    streamed = false;
                    return;
                }
                if raw.is_empty() { is_json = delta.trim_start().starts_with('{'); }
                raw.push_str(delta);
                if !is_json && !delta.is_empty() {
                    print!("{delta}");
                    let _ = std::io::Write::flush(&mut std::io::stdout());
                    streamed = true;
                }
            }).await {
                Ok(outcome) => {
                    if is_json || !streamed { println!("{}", outcome.text); }
                    else { println!(); }
                    if engine_should_report(&outcome) {
                        let mut notes = Vec::new();
                        if !outcome.relation_note.is_empty() { notes.push(format!("关系：{}", outcome.relation_note)); }
                        if !outcome.mood_label.is_empty() { notes.push(format!("心情：{}", outcome.mood_label)); }
                        if outcome.summary_updated { notes.push("记忆已更新".into()); }
                        if !outcome.image_paths.is_empty() { notes.push(format!("图片已保存 {} 张", outcome.image_paths.len())); }
                        if !notes.is_empty() { println!("  · {}", notes.join("  ｜  ")); }
                    }
                    companion = engine.companion;
                }
                Err(e) => eprintln!("[error] {e:#}"),
            }
        }
    }
    Ok(())
}

/// 是否需要在正文之外附加一行状态播报（关系/心情/记忆/图片任一有更新）。
fn engine_should_report(o: &chat::TurnOutcome) -> bool {
    !o.relation_note.is_empty() || !o.mood_label.is_empty() || o.summary_updated || !o.image_paths.is_empty()
}

/// 构造默认人格（糖糖）：标签 / 滑块 / 关系初始值来自手机端备份，
/// 供新建角色与未配置角色时使用；传什么名字就叫什么。
pub(crate) fn default_companion(name: &str) -> CompanionProfile {
    CompanionProfile {
        name: name.to_string(),
        personality: companion::default_personality_json(),
        ..Default::default()
    }
}

/// 处理 REPL 中的一条斜杠命令，按命令名分派到角色/人格/关系/状态等处理分支。
/// 参数 `input` 为整行命令；返回是否应退出 REPL。
async fn handle_command(
    input: &str,
    companion: &mut CompanionProfile,
    store: &Store,
    settings: &mut GlobalSettings,
    ai: &AiClient,
    plugins: &PluginManager,
    cfg: &mut Config,
    config_path: &Path,
    local_rt: &mut local_llm::LocalRuntime,
) -> Result<bool> {
    // 命令分派：拆出命令名与参数，下面按 cmd 匹配到各子命令。
    let mut it = input.split_whitespace();
    let cmd = it.next().unwrap_or("");
    let rest = it.collect::<Vec<_>>().join(" ");
    match cmd {
        "/help" | "/?" => {
            println!("对话：输入内容后回车换行，单独输入 . 才发送（可整段粘贴聊天记录）\n\
       Ctrl-D 退出；Ctrl-C 清空未发送内容\n\
角色：\n\
  /new <名字>              新建角色\n\
  /use <名字>              切换角色\n\
  /list                    列出角色\n\
  /del <名字>              删除角色\n\
  /show                    查看当前角色人格/关系\n\
人格定制：\n\
  /tag <类别> +<标签>      添加标签（style/dynamics/emotion/expression）\n\
  /tag <类别> -<标签>      删除标签\n\
  /tags                    查看各类可选标签\n\
  /slider <名称> <0-100>   设置性格强度\n\
  /mbti [类型]             人格类型：16型/无/自定义（无参=列出候选与当前值）\n\
  /roleplay <文本>         设置文字扮演资料（空=清除）\n\
  /gender self|other <男|女|自定义:…|秘密>\n\
角色定位与军师（角色级，与 App 端同 schema）：\n\
  /persona [companion|advisor]       查看/首次选择角色定位（选定后不可更改）\n\
  /persona mood|relation [on|off]    角色级情绪/关系开关（无参查看，默认开）\n\
  /persona companion-mode [on|off]   陪伴模式（仅陪伴类型：默认开，久未回复不责怪）\n\
  /persona relation-lock [on|off]    不让 Ta 修改关系（仅陪伴类型：角色级锁定）\n\
  /persona scene|tone|profile [值]   军师场景/语气/常驻背景资料（无参查看）\n\
关系：\n\
  /relation <类型> [自定义文字]   设置关系（LOVER/BESTIE/…/CUSTOM）\n\
  /ai-kind on|off          是否允许 AI 改关系类型\n\
状态：\n\
  /mood                    查看当前心情与情绪状态\n\
  /summary [show|edit]     查看/改写聊天记忆\n\
  /summary-thinking [on|off]  角色专属「压缩时开启思考」（默认关）\n\
  /images                  列出已保存的图片\n\
本机模型（llama.cpp）：\n\
  /local doctor|devices|models|status      查看显卡/后端/适配模型/服务状态\n\
  /local use <id|路径.gguf>                选择或下载模型并启动本机服务\n\
  /local think on|off|budget <N>           思考开关与推理预算\n\
  /local start|stop                        启动 / 停止本机服务\n\
其它：\n\
  /plugins  列出插件   /model <名字>  切换模型   /tokens  估算 token\n\
  /export [角色] [--memory] [--no-relation] [--no-name] [--out 文件]  导出角色 JSON\n\
  /import <文件>           导入角色 JSON（自动处理自定义性格冲突）\n\
  /settings 查看全局开关   /set <键> <值>  改开关（/set mood 仅全局兼容，角色级 /persona mood 优先）\n\
  /clear    清空会话   /exit  退出");
        }
        "/new" => {
            let name = rest.trim();
            if name.is_empty() { anyhow::bail!("用法：/new <名字>"); }
            if store.list_local_characters()?.iter().any(|n| n == name) { anyhow::bail!("角色已存在：{name}"); }
            store.save_companion(&default_companion(name))?;
            *companion = default_companion(name);
            println!("已创建并切换到角色「{name}」");
        }
        "/use" => {
            let name = rest.trim();
            let list = store.list_local_characters()?;
            if !list.iter().any(|n| n == name) { anyhow::bail!("没有角色「{name}」；已有：{}", list.join("、")); }
            *companion = store.load_companion(name)?;
            println!("已切换到角色「{name}」");
        }
        "/list" => {
            let list = store.list_local_characters()?;
            if list.is_empty() { println!("(还没有角色)"); }
            for n in list { println!("  {}{}", n, if n == companion.name { "  ← 当前" } else { "" }); }
        }
        "/del" => {
            let name = rest.trim();
            if name == companion.name { anyhow::bail!("不能删除当前角色，请先 /use 其它角色"); }
            store.delete_character(name)?;
            println!("已删除角色「{name}」");
        }
        "/show" => show_companion(companion, settings)?,
        "/tags" => show_available_tags(),
        "/tag" => {
            let parts: Vec<&str> = rest.split_whitespace().collect();
            if parts.len() != 2 { anyhow::bail!("用法：/tag <类别> +标签 或 -标签"); }
            let key = parts[0];
            let op = parts[1];
            let (field, add) = (op.chars().next().unwrap_or('+'), &op[1..]);
            let field_name = match key {
                "style" | "styles" => "styles",
                "dynamics" | "dynamic" => "dynamics",
                "emotion" | "emotions" => "emotions",
                "expression" | "expressions" => "expressions",
                _ => anyhow::bail!("类别只能是 style/dynamics/emotion/expression"),
            };
            let updated = {
                let list = companion.personality.entry(field_name).or_insert(serde_json::json!([]));
                let arr = list.as_array_mut().ok_or_else(|| anyhow!("标签字段损坏"))?;
                if field == '+' {
                    let tag = serde_json::Value::String(add.to_string());
                    if !arr.contains(&tag) { arr.push(tag); }
                } else if field == '-' {
                    arr.retain(|v| v.as_str() != Some(add));
                } else { anyhow::bail!("用法：/tag <类别> +标签 或 -标签"); }
                list.clone()
            };
            store.save_companion(companion)?;
            println!("已更新标签：{} = {}", field_name, updated);
        }
        "/slider" => {
            let parts: Vec<&str> = rest.split_whitespace().collect();
            if parts.len() != 2 { anyhow::bail!("用法：/slider <名称> <0-100>"); }
            let value: i32 = parts[1].parse().map_err(|_| anyhow!("数值必须是整数"))?;
            if !(0..=100).contains(&value) { anyhow::bail!("数值必须在 0..100"); }
            let sliders = companion.personality.entry("sliders").or_insert(serde_json::json!({}));
            sliders[parts[0]] = serde_json::json!(value);
            store.save_companion(companion)?;
            println!("已设置 {} = {}", parts[0], value);
        }
        "/mbti" => {
            let current = companion.personality.get("mbti").and_then(|v| v.as_str()).unwrap_or("");
            if rest.trim().is_empty() {
                println!("人格类型（当前：{}）", companion::mbti::label_of(current));
                println!("  可选：无、{}、或自定义文字（如 3w5 / INTP 5w4）", companion::mbti::TYPES.join(" / "));
                println!("  用法：/mbti INTJ  |  /mbti 无  |  /mbti 3w5");
                return Ok(true);
            }
            let encoded = companion::mbti::encode(&rest);
            companion.personality.insert("mbti".into(), serde_json::json!(encoded));
            store.save_companion(companion)?;
            println!("人格类型已设为 {}", companion::mbti::label_of(&encoded));
        }
        "/roleplay" => {
            if rest.trim().is_empty() { companion.personality.remove("longDoc"); }
            else { companion.personality.insert("longDoc".into(), serde_json::json!(rest.trim())); }
            store.save_companion(companion)?;
            println!("文字扮演资料已更新");
        }
        "/persona" => handle_persona(&rest, companion, store)?,
        "/gender" => {
            let parts: Vec<&str> = rest.splitn(2, ' ').collect();
            if parts.len() != 2 || !matches!(parts[0], "self" | "other") {
                anyhow::bail!("用法：/gender self|other <男|女|自定义:…|秘密>");
            }
            let value = normalize_gender(parts[1]);
            let key = if parts[0] == "self" { "companionGender" } else { "userGender" };
            companion.personality.insert(key.into(), serde_json::json!(value));
            store.save_companion(companion)?;
            println!("已设置 {key} = {value}");
        }
        "/relation" => {
            let parts: Vec<&str> = rest.splitn(2, ' ').collect();
            let kind_name = parts[0];
            let kind = companion::RelationKind::from_key(kind_name);
            let label = parts.get(1).copied().unwrap_or("");
            let encoded = companion::RelationKind::encode(kind, label);
            companion.personality.insert("relationKind".into(), serde_json::json!(encoded));
            store.save_companion(companion)?;
            println!("关系已设为 {}", companion::RelationKind::from_key(&encoded).label());
        }
        "/lock" => {
            anyhow::bail!("「不让 Ta 修改关系」已改为角色级设置：/persona relation-lock [on|off]（仅陪伴类型）");
        }
        "/ai-kind" => {
            settings.allow_kind_change = parse_bool(&rest)?;
            store.save_settings(settings)?;
            println!("AI 改关系类型：{}", if settings.allow_kind_change { "允许" } else { "禁止" });
        }
        "/mood" => {
            let events = store.load_mood_events(&companion.name)?;
            let p = companion::parse_personality(&companion.personality);
            let profile = companion::MoodProfile::from_personality(&p);
            let state = mood::state_at(&events, &profile, chrono::Local::now().timestamp_millis());
            let (grade, _) = mood::badge(Some(&state));
            println!("此刻心情：{grade}（{state_label}）", state_label = mood::mood_label(state.v, state.a, state.tension));
            println!("  v={:.2}  a={:.2}  张力={:.2}  事件数={}", state.v, state.a, state.tension, events.len());
        }
        "/summary" => {
            let session = store.load_session(&companion.name)?;
            match rest.trim().split_whitespace().next().unwrap_or("show") {
                "show" => {
                    if session.summary.is_empty() { println!("(还没有聊天记忆)"); }
                    else { println!("{}", session.summary); println!("  [游标 {}]", session.summary_cursor); }
                }
                "edit" => {
                    println!("当前记忆：{}", session.summary);
                    println!("（CLI 里可直接编辑 .data/characters/{}/session.json 的 summary 字段）", companion.name);
                }
                _ => anyhow::bail!("用法：/summary [show|edit]"),
            }
        }
        "/summary-thinking" => {
            // 角色专属的「压缩时开启思考」：只影响本角色摘要归纳，默认关
            let arg = rest.trim();
            if arg.is_empty() {
                println!("压缩时开启思考（角色专属，当前：{}）",
                    if summary::thinking_of(&companion.personality) { "开" } else { "关" });
                println!("  用法：/summary-thinking on|off");
                return Ok(true);
            }
            let b = parse_bool(arg)?;
            companion.personality.insert(summary::JSON_KEY_THINKING.into(), serde_json::json!(b));
            store.save_companion(companion)?;
            println!("压缩时开启思考已设为 {}", if b { "开" } else { "关" });
        }
        "/images" => {
            let dir = store.image_dir(&companion.name);
            if !dir.exists() { println!("(还没有图片)"); }
            else {
                let mut n = 0;
                for e in std::fs::read_dir(&dir)? {
                    let e = e?;
                    println!("  {}", e.path().display());
                    n += 1;
                }
                if n == 0 { println!("(还没有图片)"); }
            }
        }
        "/plugins" => {
            let list = plugins.list();
            if list.is_empty() { println!("(没有启用任何插件)"); }
            for (id, name, tools) in list {
                println!("  {id} — {}{}", name, if tools.is_empty() { String::new() } else { format!("  工具: {}", tools.join(", ")) });
            }
        }
        // ---- /local：本机模型显卡/模型/服务/思考预算管理 ----
        "/local" => {
            let parts: Vec<&str> = rest.split_whitespace().collect();
            let sub = parts.first().copied().unwrap_or("status");
            let arg = parts.get(1).copied().unwrap_or("");
            match sub {
                "doctor" => println!("{}", local_llm::doctor(cfg)),
                "devices" => {
                    let info = local_rt.info.as_ref()
                        .ok_or_else(|| anyhow!("未找到 llama-server，请先执行 /local doctor"))?;
                    if info.devices.is_empty() { println!("(无可用加速设备，仅 CPU)"); }
                    for d in &info.devices { println!("  {}", d.display()); }
                    println!("推荐 --device：{}", local_llm::gpu::recommend_devices(&info.devices).join(","));
                }
                "models" => {
                    let vram = local_rt.info.as_ref()
                        .map(|i| local_llm::gpu::max_vram_mib(&i.devices)).unwrap_or(0);
                    println!("当前显存：{:.1} GiB", vram as f64 / 1024.0);
                    for (m, fit) in local_llm::catalog::recommended_for_vram(vram) {
                        println!("  {:<22} {:.1}B  {:<7}  {:<14} {}",
                            m.id, m.params_b, m.quant, fit.label(), m.note);
                    }
                }
                "status" => {
                    let port = local_rt.server.as_ref().map(|s| s.port).unwrap_or(cfg.local.port);
                    println!("本机服务端口：{port}  ｜  /health={}",
                        if local_llm::supervisor::health(port).await { "ok" } else { "未启动" });
                    println!("{}", local_llm::doctor(cfg));
                }
                "start" => {
                    let selection = local_llm::inspect_selection(Path::new(&cfg.local.model_path))?;
                    let data_dir = cfg.resolve_path(&cfg.app.data_dir);
                    let port = local_rt.start_server(&selection, &data_dir).await?;
                    cfg.local.port = port;
                    cfg.api.base_url = format!("http://127.0.0.1:{port}/v1");
                    cfg.api.model = selection.alias.clone();
                    ai.set_model(selection.alias.clone());
                    ai.set_local_policy(local_llm::policy_for(&selection, &cfg.local));
                    println!("本机模型已启动：{}（{}）", cfg.api.base_url, selection.alias);
                }
                "stop" => {
                    local_rt.stop().await?;
                    println!("本机模型已停止");
                }
                "use" => {
                    if arg.is_empty() { anyhow::bail!("用法：/local use <模型id|路径.gguf>"); }
                    let data_dir = cfg.resolve_path(&cfg.app.data_dir);
                    let selection = if Path::new(arg).is_file() {
                        local_llm::inspect_selection(Path::new(arg))?
                    } else if let Some(entry) = local_llm::catalog::by_id(arg) {
                        let dest_dir = data_dir.join("models").join(entry.repo.replace('/', "__"));
                        let cached = dest_dir.join(entry.file);
                        let path = if cached.is_file() {
                            cached
                        } else {
                            println!("目录中没有该模型，开始下载 {}…", entry.id);
                            local_llm::deploy_entry(entry, &data_dir, None).await?
                        };
                        local_llm::selection_for_entry(entry, path)
                    } else {
                        anyhow::bail!("未知模型 id 或文件不存在：{arg}（用 /local models 查看候选）");
                    };
                    // 先停旧服务再拉新模型，避免两份权重同时占显存。
                    local_rt.stop().await?;
                    cfg.local.enabled = true;
                    cfg.local.model_path = selection.model_path.to_string_lossy().to_string();
                    cfg.local.ctx_size = selection.ctx_size;
                    cfg.api.api_key = "local".into();
                    cfg.api.timeout_secs = cfg.api.timeout_secs.max(600);
                    cfg.api.model = selection.alias.clone();
                    ai.set_model(selection.alias.clone());
                    ai.set_local_policy(local_llm::policy_for(&selection, &cfg.local));
                    let port = local_rt.start_server(&selection, &data_dir).await?;
                    cfg.local.port = port;
                    cfg.api.base_url = format!("http://127.0.0.1:{port}/v1");
                    local_llm::save_config(config_path, &cfg.api, &cfg.local)?;
                    println!("已切换到本机模型：{}（{}，思考={}，工具={}）",
                        selection.alias, cfg.api.base_url, cfg.local.thinking,
                        selection.capability.allow_tools());
                }
                "think" => {
                    let mode = parts.get(1).copied().unwrap_or("");
                    match mode {
                        "on" => { cfg.local.thinking = true; }
                        "off" => {
                            cfg.local.thinking = false;
                            if cfg.local.reasoning_budget < 0 { cfg.local.reasoning_budget = 0; }
                        }
                        "budget" => {
                            let n = parts.get(2).ok_or_else(|| anyhow!("用法：/local think budget <N|0|-1>"))?;
                            cfg.local.reasoning_budget = n.parse::<i64>().context("推理预算必须是整数")?;
                        }
                        "" => {}
                        _ => anyhow::bail!("用法：/local think on|off|budget <N>"),
                    }
                    local_llm::save_config(config_path, &cfg.api, &cfg.local)?;
                    if Path::new(&cfg.local.model_path).is_file() {
                        let selection = local_llm::inspect_selection(Path::new(&cfg.local.model_path))?;
                        ai.set_local_policy(local_llm::policy_for(&selection, &cfg.local));
                    }
                    println!("思考={}  推理预算={}（重启服务或 /local start 后命令行参数完全生效）",
                        cfg.local.thinking, cfg.local.reasoning_budget);
                }
                _ => anyhow::bail!("未知 /local 子命令：{sub}（用 /help 查看）"),
            }
        }
        "/model" => {
            let name = rest.trim();
            if name.is_empty() { anyhow::bail!("用法：/model <名字>"); }
            ai.set_model(name);
            println!("模型已切换为 {name}");
        }
        "/tokens" => {
            let session = store.load_session(&companion.name)?;
            let count: usize = session.messages.iter()
                .filter_map(|v| v.get("content").and_then(|c| c.as_str()))
                .map(ai::estimate_tokens).sum();
            println!("当前会话约 {count} tokens / {} 条消息", session.messages.len());
        }
        "/settings" => {
            println!("AI改类型={}  情绪={}  语音={}  减少关心={}",
                settings.allow_kind_change, settings.mood_enabled,
                settings.voice_enabled, settings.reduce_care_frequency);
            println!("用户昵称={}  性别={}  位置={}", settings.user_nickname, settings.user_gender, settings.user_location);
            println!("（关系锁定已改为角色级，见 /persona relation-lock；情绪聊天以角色级 /persona mood 优先）");
        }
        "/set" => {
            let parts: Vec<&str> = rest.split_whitespace().collect();
            if parts.len() != 2 { anyhow::bail!("用法：/set <键> <值>"); }
            let b = parse_bool(parts[1])?;
            match parts[0] {
                "mood" => settings.mood_enabled = b,
                "voice" => settings.voice_enabled = b,
                "care" => settings.reduce_care_frequency = b,
                "lock" => anyhow::bail!("「不让 Ta 修改关系」已改为角色级：/persona relation-lock [on|off]（仅陪伴类型）"),
                "ai-kind" => settings.allow_kind_change = b,
                _ => anyhow::bail!("未知开关：{}", parts[0]),
            }
            store.save_settings(settings)?;
            println!("已设置 {} = {}", parts[0], b);
            if parts[0] == "mood" {
                println!("提示：仅全局兼容开关，聊天情绪由角色级 /persona mood 决定（缺省开）");
            }
        }
        "/export" => {
            // /export [角色] [--memory] [--no-relation] [--no-name] [--out 文件]
            let tokens: Vec<&str> = rest.split_whitespace().collect();
            let mut name = companion.name.clone();
            let mut opts = companion_core::transfer::ExportOptions::default();
            let mut out: Option<PathBuf> = None;
            let mut i = 0usize;
            while i < tokens.len() {
                match tokens[i] {
                    "--memory" | "--with-memory" => opts.include_memory = true,
                    "--no-relation" => opts.include_relation = false,
                    "--no-name" => opts.include_name = false,
                    "--out" | "-o" => {
                        i += 1;
                        out = tokens.get(i).map(PathBuf::from);
                    }
                    other if other.starts_with("--") => anyhow::bail!("未知参数：{other}"),
                    other => name = other.to_string(),
                }
                i += 1;
            }
            let text = companion_core::transfer::export_json(&store, settings, &name, &opts)?;
            let path = out.unwrap_or_else(|| PathBuf::from(format!("{}.character.json", name.replace('@', "_"))));
            std::fs::write(&path, text)?;
            println!(
                "已导出角色「{name}」→ {}（{}，关系{}，名字{}）",
                path.display(),
                if opts.include_memory { "含记忆" } else { "仅人设" },
                if opts.include_relation { "继承" } else { "重置" },
                if opts.include_name { "继承" } else { "不继承" },
            );
        }
        "/import" => {
            let path = rest.trim();
            if path.is_empty() { anyhow::bail!("用法：/import <角色.json>"); }
            let text = std::fs::read_to_string(path).map_err(|e| anyhow!("读取文件失败：{e}"))?;
            let res = companion_core::transfer::import_json(&store, settings, &text, None)?;
            println!(
                "已导入角色「{}」{}（{} 条消息）",
                res.name,
                if res.created_traits.is_empty() { String::new() } else { format!("，新建性格标签：{}", res.created_traits.join("、")) },
                res.message_count,
            );
            if !res.has_memory { println!("（该文件未包含记忆，仅导入了性格）"); }
        }
        "/clear" => {
            let mut session = store.load_session(&companion.name)?;
            session.messages.clear();
            store.save_session(&companion.name, &session)?;
            println!("会话已清空（人格/关系/记忆保留）");
        }
        "/exit" | "/quit" => return Ok(true),
        other => println!("未知命令：{other}（/help 查看帮助）"),
    }
    Ok(false)
}

/// 解析 on/off 等布尔开关文本，兼容 true/false、1/0、开/关。
fn parse_bool(s: &str) -> Result<bool> {
    match s.trim().to_lowercase().as_str() {
        "on" | "true" | "1" | "yes" | "开" => Ok(true),
        "off" | "false" | "0" | "no" | "关" => Ok(false),
        _ => Err(anyhow!("值只能是 on/off（或 true/false）")),
    }
}

/// 把中文/自定义性别输入归一成存储值（MALE/FEMALE/SECRET/CUSTOM:…）。
fn normalize_gender(raw: &str) -> String {
    match raw.trim() {
        "男" => "MALE".into(),
        "女" => "FEMALE".into(),
        "秘密" => "SECRET".into(),
        other if other.starts_with("自定义:") || other.starts_with("CUSTOM:") => {
            format!("CUSTOM:{}", other.split(':').nth(1).unwrap_or(""))
        }
        other => other.to_string(),
    }
}

// ---- 角色定位与军师参数 REPL 命令 ----

/// 处理 `/persona` 子命令：查看/首次选择角色定位、角色级情绪/关系开关、陪伴模式与军师参数。
///
/// 与手机端 `PersonaSettings` 同键同默认值：所有写入都落在 `personalityJson`，
/// 保留未知键，并立即 `store.save_companion` 落盘；无参只读不写。
/// 角色类型只允许选择一次，选定后再执行 `/persona companion|advisor` 一律拒绝。
/// 参数 `rest` 为 `/persona` 后的参数串，`companion` 为当前角色档案，`store` 为存储。
fn handle_persona(rest: &str, companion: &mut CompanionProfile, store: &Store) -> Result<()> {
    let mut split = rest.splitn(2, char::is_whitespace);
    let sub = split.next().unwrap_or("").trim();
    let value = split.next().unwrap_or("").trim();
    match sub {
        // 无参：打印角色定位与全部角色级开关/军师参数，不写盘
        "" => show_persona(companion),
        "companion" | "advisor" => {
            let kind = if sub == "advisor" { persona::PersonaKind::Advisor } else { persona::PersonaKind::Companion };
            if let Some(existing) = persona::selected_kind_of(&companion.personality) {
                if existing != kind {
                    anyhow::bail!("角色类型已选定为 {}，不可二次修改", existing.as_key());
                }
                println!("角色类型已是 {}，不可二次修改", existing.as_key());
                return Ok(());
            }
            companion.personality.insert(persona::KEY_PERSONA_KIND.into(), serde_json::json!(kind.as_key()));
            // 与手机端一致：首次选军师即关闭并禁用情绪 / 关系两项能力
            if kind.is_advisor() {
                companion.personality.insert(persona::KEY_MOOD_ENABLED.into(), serde_json::json!(false));
                companion.personality.insert(persona::KEY_RELATION_ENABLED.into(), serde_json::json!(false));
            }
            store.save_companion(companion)?;
            println!("角色定位已设为 {}（{}），选定后不可更改", kind.as_key(), if kind.is_advisor() { "沟通策略顾问" } else { "陪伴角色" });
        }
        // 角色级权限开关：写入严格 JSON bool（parse_bool 只用于解析终端输入，不落字符串）
        "mood" | "relation" => {
            let key = if sub == "mood" { persona::KEY_MOOD_ENABLED } else { persona::KEY_RELATION_ENABLED };
            if value.is_empty() {
                let enabled = if sub == "mood" {
                    persona::mood_enabled_of(&companion.personality)
                } else {
                    persona::relation_enabled_of(&companion.personality)
                };
                println!("{key} = {}（缺省 true，严格只认 JSON bool）", enabled);
            } else {
                if persona::is_advisor(&companion.personality) {
                    anyhow::bail!("军师角色已禁用情绪系统和关系系统，不可开启 {key}");
                }
                let b = parse_bool(value)?;
                companion.personality.insert(key.into(), serde_json::json!(b));
                store.save_companion(companion)?;
                println!("已设置 {key} = {b}");
            }
        }
        // 陪伴模式与关系锁定：仅陪伴类型有效，军师一律拒绝写入
        "companion-mode" | "relation-lock" => {
            let key = if sub == "companion-mode" {
                persona::KEY_COMPANION_MODE
            } else {
                persona::KEY_RELATION_LOCKED
            };
            let default = if sub == "companion-mode" {
                persona::DEFAULT_COMPANION_MODE
            } else {
                persona::DEFAULT_RELATION_LOCKED
            };
            if value.is_empty() {
                let stored = companion.personality.get(key)
                    .and_then(serde_json::Value::as_bool).unwrap_or(default);
                println!("{key} = {}（仅陪伴类型有效，当前角色：{}）", stored, persona::kind_of(&companion.personality).as_key());
            } else {
                if persona::is_advisor(&companion.personality) {
                    anyhow::bail!("{key} 仅对陪伴类型有效，军师角色不可设置");
                }
                let b = parse_bool(value)?;
                companion.personality.insert(key.into(), serde_json::json!(b));
                store.save_companion(companion)?;
                println!("已设置 {key} = {b}");
            }
        }
        // 军师场景 / 语气 / 常驻背景资料：值可含空格，空参查看，写入时 trim
        "scene" | "tone" | "profile" => {
            let (key, label) = match sub {
                "scene" => (persona::KEY_ADVISOR_SCENE, "军师场景"),
                "tone" => (persona::KEY_ADVISOR_TONE, "军师语气"),
                _ => (persona::KEY_ADVISOR_PROFILE, "军师常驻背景资料"),
            };
            if value.is_empty() {
                let current = companion.personality.get(key).and_then(|v| v.as_str()).unwrap_or("").trim();
                println!("{label}（{key}）：{}", if current.is_empty() { "（未设置）" } else { current });
            } else {
                companion.personality.insert(key.into(), serde_json::json!(value));
                store.save_companion(companion)?;
                println!("已设置 {label} = {value}");
            }
        }
        other => anyhow::bail!("未知 /persona 子命令：{other}；用法见 /help"),
    }
    Ok(())
}

/// 打印当前角色定位、角色级开关与军师参数（只读，供 `/persona` 无参使用）。
/// 参数 `companion` 为当前角色档案。
fn show_persona(companion: &CompanionProfile) {
    let p = persona::parse_persona(&companion.personality);
    println!("角色定位：{}（{}）", p.kind.as_key(), if p.kind.is_advisor() { "沟通策略顾问" } else { "陪伴角色" });
    println!("  {}={}  {}={}", persona::KEY_MOOD_ENABLED, p.mood_enabled, persona::KEY_RELATION_ENABLED, p.relation_enabled);
    println!("  {}={}  {}={}（均仅陪伴类型有效）",
        persona::KEY_COMPANION_MODE, p.companion_mode_applies(),
        persona::KEY_RELATION_LOCKED, p.relation_lock_applies());
    println!("  军师场景：{}", if p.advisor_scene.is_empty() { "（未设置）" } else { &p.advisor_scene });
    println!("  军师语气：{}", if p.advisor_tone.is_empty() { "（未设置）" } else { &p.advisor_tone });
    println!("  常驻背景资料：{}", if p.advisor_profile.is_empty() { "（未设置）" } else { &p.advisor_profile });
}

/// 打印当前角色的人格与关系概览。
fn show_companion(
    companion: &CompanionProfile,
    settings: &GlobalSettings,
) -> Result<()> {
    let p = companion::parse_personality(&companion.personality);
    let r = companion::parse_relation(&companion.personality);
    let ps = persona::parse_persona(&companion.personality);
    println!("角色：{}", companion.name);
    println!("  互动风格：{}", if p.styles.is_empty() { "（无）".into() } else { p.styles.join("、") });
    println!("  关系动态：{}", if p.dynamics.is_empty() { "（无）".into() } else { p.dynamics.join("、") });
    println!("  情绪特征：{}", if p.emotions.is_empty() { "（无）".into() } else { p.emotions.join("、") });
    println!("  对话表达：{}", if p.expressions.is_empty() { "（无）".into() } else { p.expressions.join("、") });
    if !p.sliders.is_empty() {
        let sliders = p.sliders.iter().map(|(k, v)| format!("{}{}", k, v)).collect::<Vec<_>>().join("，");
        println!("  性格强度：{sliders}");
    }
    if !p.mbti.is_empty() { println!("  人格类型：{}", companion::mbti::label_of(&p.mbti)); }
    if !p.long_doc.is_empty() { println!("  文字扮演资料：{}", p.long_doc); }
    println!("  关系：{}", r.display_kind_label());
    println!("  性别：角色={}  对方={}", if r.companion_gender.is_empty() { "秘密" } else { &r.companion_gender }, if r.user_gender.is_empty() { "秘密" } else { &r.user_gender });
    println!("  角色定位：{}  情绪={}  关系系统={}",
        ps.kind.as_key(), ps.mood_enabled, ps.relation_enabled);
    if !ps.advisor_scene.is_empty() { println!("  军师场景：{}", ps.advisor_scene); }
    if !ps.advisor_tone.is_empty() { println!("  军师语气：{}", ps.advisor_tone); }
    if !ps.advisor_profile.is_empty() { println!("  军师常驻背景资料：{}", ps.advisor_profile); }
    println!("  陪伴模式：{}  不让 Ta 修改关系：{}  AI改类型：{}",
        ps.companion_mode_applies(), ps.relation_lock_applies(), settings.allow_kind_change);
    Ok(())
}

/// 打印各类可选的内置标签与滑块，供 /tag /slider 命令参考。
fn show_available_tags() {
    use companion::builtin::*;
    println!("互动风格(style)：{}", STYLES.join("、"));
    println!("关系动态(dynamics)：{}", DYNAMICS.join("、"));
    println!("情绪特征(emotion)：{}", EMOTIONS.join("、"));
    println!("对话表达(expression)：{}", EXPRESSIONS.join("、"));
    println!("性格强度滑块：{}", SLIDERS.join("、"));
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn serve_starts_full_service_without_channel_flags() {
        let cli = Cli::try_parse_from(["ai-reply-cli", "--serve", "--config", "my.toml"]).unwrap();
        assert!(cli.serve);
        assert_eq!(cli.config, PathBuf::from("my.toml"));

        for flag in ["--qq", "--robot", "--weixin"] {
            assert!(Cli::try_parse_from(["ai-reply-cli", flag]).is_err(), "{flag} 应已移除");
            assert!(Cli::try_parse_from(["ai-reply-cli", "--serve", flag]).is_err(), "{flag} 应已移除");
        }
    }

    // ---- /persona 命令的读写与持久化 ----

    /// 验证 /persona 首次选择定位、角色级开关与军师参数，写入立即落盘且保留未知键。
    #[test]
    fn persona_command_reads_and_persists_role_settings() {
        let dir = tempfile::tempdir().unwrap();
        let store = Store::new(dir.path().to_path_buf());
        let mut profile = CompanionProfile::default();
        profile.name = "小雪".into();
        profile.personality.insert("futureKey".into(), serde_json::json!("保留我"));
        store.save_companion(&profile).unwrap();

        handle_persona("", &mut profile, &store).unwrap();
        handle_persona("mood off", &mut profile, &store).unwrap();
        handle_persona("relation off", &mut profile, &store).unwrap();
        handle_persona("companion-mode off", &mut profile, &store).unwrap();
        handle_persona("relation-lock on", &mut profile, &store).unwrap();
        handle_persona("advisor", &mut profile, &store).unwrap();
        // 选定后不可二次修改：改回陪伴必须被拒绝，且磁盘记录不变
        assert!(handle_persona("companion", &mut profile, &store).is_err());
        handle_persona("advisor", &mut profile, &store).unwrap();
        // 军师定位下两项能力禁用，不可再开启
        assert!(handle_persona("mood on", &mut profile, &store).is_err());
        assert!(handle_persona("relation on", &mut profile, &store).is_err());
        assert!(handle_persona("companion-mode on", &mut profile, &store).is_err());
        assert!(handle_persona("relation-lock on", &mut profile, &store).is_err());
        handle_persona("scene 回老板 谈加薪", &mut profile, &store).unwrap();
        handle_persona("tone 稳妥", &mut profile, &store).unwrap();
        handle_persona("profile 三年经验", &mut profile, &store).unwrap();
        handle_persona("scene", &mut profile, &store).unwrap();
        assert!(handle_persona("unknown", &mut profile, &store).is_err());

        let loaded = store.load_companion("小雪").unwrap();
        assert_eq!(loaded.personality["personaKind"], serde_json::json!("ADVISOR"));
        assert_eq!(loaded.personality["moodEnabled"], serde_json::json!(false));
        assert_eq!(loaded.personality["relationEnabled"], serde_json::json!(false));
        assert_eq!(loaded.personality["advisorScene"], serde_json::json!("回老板 谈加薪"));
        assert_eq!(loaded.personality["advisorTone"], serde_json::json!("稳妥"));
        assert_eq!(loaded.personality["advisorProfile"], serde_json::json!("三年经验"));
        assert_eq!(loaded.personality["companionMode"], serde_json::json!(false));
        assert_eq!(loaded.personality["relationLocked"], serde_json::json!(true));
        assert_eq!(loaded.personality["futureKey"], serde_json::json!("保留我"));
        // 存储值保留，但军师定位下两项一律不生效
        let p = persona::parse_persona(&loaded.personality);
        assert!(!p.companion_mode_applies());
        assert!(!p.relation_lock_applies());

        // 另一个尚未选择类型的角色，首次选陪伴可成功，随后 locked
        let mut other = CompanionProfile::default();
        other.name = "小满".into();
        store.save_companion(&other).unwrap();
        handle_persona("companion", &mut other, &store).unwrap();
        assert_eq!(store.load_companion("小满").unwrap().personality["personaKind"], serde_json::json!("COMPANION"));
        assert!(handle_persona("advisor", &mut other, &store).is_err());
        handle_persona("companion-mode", &mut other, &store).unwrap();
        handle_persona("relation-lock on", &mut other, &store).unwrap();
        let other_loaded = store.load_companion("小满").unwrap();
        let other_p = persona::parse_persona(&other_loaded.personality);
        assert!(other_p.companion_mode_applies());
        assert!(other_p.relation_lock_applies());
    }
}
