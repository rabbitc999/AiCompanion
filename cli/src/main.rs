// 部分结构体字段 / 函数是刻意保留的公共 API：与手机端 schema 对齐（如 MoodState.at/cause、
// SilenceState 的时长字段）、供手动摘要改写等后续命令使用（build_rewrite_messages/soothe），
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
//!   cargo run -- --serve               启动本地 HTTP/WS API（给 GUI）
//!   cargo run -- --qq                  启动 QQ 机器人（可与 --serve 同开）
//!   cargo run -- --robot               同时启动 QQ + 微信机器人通道（等价 --qq --weixin）
//!   cargo run -- --serve --robot       本地 API + QQ + 微信同开
//!   cargo run -- --serve --robot --install-autostart   登记开机自启动后退出
//!   cargo run -- --bridge              stdio JSON 帧桥（给其它语言宿主）

use anyhow::{anyhow, Result};
use clap::Parser;
use companion_core::ai::AiClient;
use companion_core::backup;
use companion_core::chat::CompanionEngine;
use companion_core::companion;
use companion_core::config::Config;
use companion_core::mood;
use companion_core::plugin::PluginManager;
use companion_core::service::CompanionService;
use companion_core::storage::{CompanionProfile, GlobalSettings, Store};
use companion_core::{ai, chat};
use rustyline::error::ReadlineError;
use rustyline::DefaultEditor;
use std::path::PathBuf;
use std::sync::Arc;

/// 命令行参数：配置文件、单次提问、模型、插件开关、角色操作与各运行模式。
#[derive(Parser, Debug)]
#[command(name = "ai-reply-cli", version, about = "陪伴Ta CLI — 单聊完整移植 + Lua 插件 + QQ 机器人")]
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
    /// 启动本地 HTTP/WS API（给本地 GUI 对接）；可与 --qq 同开。
    #[arg(long)]
    serve: bool,
    /// 启动 QQ 机器人（使用 [qq] 配置与 QQBOT_APP_ID/QQBOT_APP_SECRET）。
    #[arg(long)]
    qq: bool,
    /// 同时启动 QQ 与微信机器人通道（等价于 --qq --weixin，可与 --serve 同开）。
    #[arg(long)]
    robot: bool,
    /// 启动 stdio JSON 帧桥（给非 Rust 宿主）。
    #[arg(long)]
    bridge: bool,
    /// 发起 QQ 机器人扫码绑定（终端二维码 / 链接），成功后写入 data_dir/qq_credentials.json。
    #[arg(long)]
    qq_bind: bool,
    /// 启动微信 ClawBot（iLink）通道（可与 --serve / --qq 同开）。
    #[arg(long)]
    weixin: bool,
    /// 发起微信 ClawBot 扫码登录，凭据写入 data_dir/weixin/credentials.json。
    #[arg(long)]
    wx_bind: bool,
    /// 覆盖本地 API 端口。
    #[arg(long)]
    port: Option<u16>,
    /// 覆盖本地 API 绑定地址。
    #[arg(long)]
    bind: Option<String>,
    /// 安装开机（登录）自启动：按当前 --serve / --robot / --config 等参数登记，完成后退出。
    #[arg(long, visible_alias = "autostart")]
    install_autostart: bool,
    /// 卸载开机（登录）自启动：删除系统登记项与启动脚本，完成后退出。
    #[arg(long)]
    uninstall_autostart: bool,
    /// Windows 下隐藏控制台窗口（仅在进程独占控制台时生效，从终端启动不会隐藏终端）。
    #[arg(long)]
    hide_console: bool,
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
/// 保留本次生效的 --serve 与通道参数（未指定任何模式时默认 --serve --robot）。
fn auto_launch_spec(cli: &Cli, cfg: &Config, serve_mode: bool, want_qq: bool, want_weixin: bool) -> Result<companion_core::autostart::LaunchSpec> {
    let cwd = std::env::current_dir()?;
    let exe = std::env::current_exe()?;
    let config_abs = if cli.config.is_absolute() { cli.config.clone() } else { cwd.join(&cli.config) };
    let mut serve = serve_mode;
    let mut qq = want_qq || cfg.qq.enabled;
    let mut wx = want_weixin || cfg.weixin.enabled;
    if !serve && !qq && !wx {
        // 单独 --install-autostart：默认按完整机器人服务登记
        serve = true;
        qq = true;
        wx = true;
    }
    let mut args: Vec<String> = Vec::new();
    if serve { args.push("--serve".into()); }
    if qq && wx {
        args.push("--robot".into());
    } else if qq {
        args.push("--qq".into());
    } else if wx {
        args.push("--weixin".into());
    }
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

/// 主流程：解析参数与配置 → 同步服务分流 → 初始化服务 → API / QQ / 桥 / 单次问答 / REPL。
async fn run() -> Result<()> {
    let cli = Cli::parse();
    let want_qq = cli.qq || cli.robot;
    let want_weixin = cli.weixin || cli.robot;
    let headless = cli.sync || cli.serve || want_qq || want_weixin || cli.bridge || cli.qq_bind || cli.wx_bind
        || cli.install_autostart || cli.uninstall_autostart;
    // 无头模式只解析配置、不校验 API Key（GUI 可能只是来看设置；QQ 缺 Key 时 turn 会报 AUTH）。
    let mut cfg = if headless { Config::parse(&cli.config)? } else { Config::load(&cli.config)? };

    // 同步服务独立分流：不加载 AI / 插件 / 角色，纯 TCP 备份中转。
    if cli.sync {
        return backup::run(&backup_config(&cli, &cfg));
    }

    if let Some(model) = &cli.model {
        cfg.api.model = model.clone();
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
        let serve_early = cli.serve || cfg.server.enabled;
        let spec = auto_launch_spec(&cli, &cfg, serve_early, want_qq, want_weixin)?;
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

    // serve 模式下通道启动失败不退出：浏览器登录页（/qq、/weixin）可用于重新扫码/绑定。
    let serve_mode = cli.serve || cfg.server.enabled;

    // [server].autostart = true：每次按服务形态启动时自动确保自启动项已登记（失败只告警，不影响本次启动）
    if cfg.server.autostart && (serve_mode || want_qq || want_weixin || cfg.qq.enabled || cfg.weixin.enabled) {
        match auto_launch_spec(&cli, &cfg, serve_mode, want_qq, want_weixin) {
            Ok(spec) => match companion_core::autostart::install(&spec) {
                Ok(_) => eprintln!("[autostart] 已按 [server].autostart=true 登记开机自启动"),
                Err(e) => eprintln!("[autostart] 登记失败（继续启动）：{e:#}"),
            },
            Err(e) => eprintln!("[autostart] 生成自启动命令失败（继续启动）：{e:#}"),
        }
    }

    // ---- 手机备份同步（--serve 同开：手机「备份到电脑 / 从电脑加载」直接连上来）----
    if serve_mode {
        if let Err(e) = backup::start(&backup_config(&cli, &cfg)) {
            eprintln!("[backup] 手机备份服务未启动（继续提供本地 API）：{e:#}");
        }
    }

    // ---- QQ 机器人（可选与 --serve 同开）----
    let qq_handle = if want_qq || cfg.qq.enabled {
        match companion_core::qqbot::start(service.clone()).await {
            Ok(h) => Some(h),
            Err(e) => {
                if want_qq && !serve_mode {
                    return Err(e);
                }
                eprintln!("[qq] 启动失败（继续提供本地 API/登录页）：{e:#}");
                None
            }
        }
    } else {
        None
    };

    // ---- 微信 ClawBot 通道（可选与 --serve / --qq 同开）----
    let weixin_handle = if want_weixin || cfg.weixin.enabled {
        match companion_core::weixin::start(service.clone()).await {
            Ok(h) => Some(h),
            Err(e) => {
                if want_weixin && !serve_mode {
                    return Err(e);
                }
                eprintln!("[weixin] 启动失败（继续提供本地 API/登录页）：{e:#}");
                None
            }
        }
    } else {
        None
    };

    // ---- 本地 API（给 GUI）----
    if cli.serve || cfg.server.enabled {
        return companion_core::api::serve(
            service.clone(), cfg.server.clone(), qq_handle.clone(), weixin_handle.clone(),
        ).await;
    }

    // ---- 仅通道模式（未开 --serve）：挂住直到 Ctrl-C ----
    if want_qq || want_weixin || qq_handle.is_some() || weixin_handle.is_some() {
        if qq_handle.is_none() && weixin_handle.is_none() {
            anyhow::bail!("没有可启动的通道：请检查 --qq / --weixin / --robot 或配置");
        }
        eprintln!("[channel] 通道已启动，Ctrl-C 退出");
        let _ = tokio::signal::ctrl_c().await;
        if let Some(h) = qq_handle { h.shutdown().await; }
        if let Some(h) = weixin_handle { h.shutdown().await; }
        return Ok(());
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
            )?;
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
fn handle_command(
    input: &str,
    companion: &mut CompanionProfile,
    store: &Store,
    settings: &mut GlobalSettings,
    ai: &AiClient,
    plugins: &PluginManager,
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
  /show                    查看当前角色人格/关系/数值\n\
人格定制：\n\
  /tag <类别> +<标签>      添加标签（style/dynamics/emotion/expression）\n\
  /tag <类别> -<标签>      删除标签\n\
  /tags                    查看各类可选标签\n\
  /slider <名称> <0-100>   设置性格强度\n\
  /mbti [类型]             人格类型：16型/无/自定义（无参=列出候选与当前值）\n\
  /note <文本>             设置补充设定（空=清除）\n\
  /roleplay <文本>         设置文字扮演资料（空=清除）\n\
  /gender self|other <男|女|自定义:…|秘密>\n\
关系与数值：\n\
  /relation <类型> [自定义文字]   设置关系（LOVER/BESTIE/…/CUSTOM）\n\
  /aff <数值>              直接设置好感度（-100..100）\n\
  /stable <数值>           直接设置稳定度（0..100）\n\
  /lock on|off             锁定关系（连数值都不动）\n\
  /ai-kind on|off          是否允许 AI 改关系类型\n\
状态：\n\
  /mood                    查看当前心情与情绪状态\n\
  /summary [show|edit]     查看/改写聊天记忆\n\
  /images                  列出已保存的图片\n\
其它：\n\
  /plugins  列出插件   /model <名字>  切换模型   /tokens  估算 token\n\
  /export [角色] [--memory] [--no-relation] [--no-name] [--out 文件]  导出角色 JSON\n\
  /import <文件>           导入角色 JSON（自动处理自定义性格冲突）\n\
  /settings 查看全局开关   /set <键> <值>  改开关\n\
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
        "/show" => show_companion(companion, settings, store)?,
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
        "/note" => {
            if rest.trim().is_empty() { companion.personality.remove("customNote"); }
            else { companion.personality.insert("customNote".into(), serde_json::json!(rest.trim())); }
            store.save_companion(companion)?;
            println!("补充设定已更新");
        }
        "/roleplay" => {
            if rest.trim().is_empty() { companion.personality.remove("roleplay"); }
            else { companion.personality.insert("roleplay".into(), serde_json::json!(rest.trim())); }
            store.save_companion(companion)?;
            println!("文字扮演资料已更新");
        }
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
        "/aff" => {
            let value: i32 = rest.trim().parse().map_err(|_| anyhow!("用法：/aff <数值>"))?;
            if !(-100..=100).contains(&value) { anyhow::bail!("好感度必须在 -100..100"); }
            companion.personality.insert("affinity".into(), serde_json::json!(value));
            store.save_companion(companion)?;
            println!("好感度已设为 {value}");
        }
        "/stable" => {
            let value: i32 = rest.trim().parse().map_err(|_| anyhow!("用法：/stable <数值>"))?;
            if !(0..=100).contains(&value) { anyhow::bail!("稳定度必须在 0..100"); }
            companion.personality.insert("relationStability".into(), serde_json::json!(value));
            store.save_companion(companion)?;
            println!("稳定度已设为 {value}");
        }
        "/lock" => {
            settings.relation_locked = parse_bool(&rest)?;
            store.save_settings(settings)?;
            println!("关系锁定：{}", if settings.relation_locked { "开" } else { "关" });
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
            if let Some(s) = &state.silence { println!("  沉默中：{}（严重度 {:.2}）", s.active, s.severity); }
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
            println!("关系锁定={}  AI改类型={}  情绪={}  沉默={}  记忆={}  语音={}  减少关心={}",
                settings.relation_locked, settings.allow_kind_change, settings.mood_enabled,
                settings.silence_enabled, settings.summary_enabled, settings.voice_enabled,
                settings.reduce_care_frequency);
            println!("用户昵称={}  性别={}  位置={}", settings.user_nickname, settings.user_gender, settings.user_location);
        }
        "/set" => {
            let parts: Vec<&str> = rest.split_whitespace().collect();
            if parts.len() != 2 { anyhow::bail!("用法：/set <键> <值>"); }
            let b = parse_bool(parts[1])?;
            match parts[0] {
                "mood" => settings.mood_enabled = b,
                "silence" => settings.silence_enabled = b,
                "summary" => settings.summary_enabled = b,
                "voice" => settings.voice_enabled = b,
                "care" => settings.reduce_care_frequency = b,
                "lock" => settings.relation_locked = b,
                "ai-kind" => settings.allow_kind_change = b,
                _ => anyhow::bail!("未知开关：{}", parts[0]),
            }
            store.save_settings(settings)?;
            println!("已设置 {} = {}", parts[0], b);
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

/// 打印当前角色的人格、关系、数值与好感度变化概览。
fn show_companion(
    companion: &CompanionProfile,
    settings: &GlobalSettings,
    store: &Store,
) -> Result<()> {
    let p = companion::parse_personality(&companion.personality);
    let r = companion::parse_relation(&companion.personality);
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
    if !p.custom_note.is_empty() { println!("  补充设定：{}", p.custom_note); }
    if !r.roleplay.is_empty() { println!("  扮演资料：{}", r.roleplay); }
    println!("  关系：{} · {} {}  稳定度 {}", r.display_kind_label(), r.display_tier_label(), r.affinity, r.stability);
    println!("  性别：角色={}  对方={}", if r.companion_gender.is_empty() { "秘密" } else { &r.companion_gender }, if r.user_gender.is_empty() { "秘密" } else { &r.user_gender });
    println!("  关系锁定：{}  AI改类型：{}", settings.relation_locked, settings.allow_kind_change);
    let history = store.load_relation_history(&companion.name)?;
    if !history.is_empty() {
        println!("  好感度变化：{} → {}", history.first().unwrap().value, history.last().unwrap().value);
    }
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
