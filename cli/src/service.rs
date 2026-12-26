//! CompanionService — 配置 / 存储 / 实例表 / 并发 / 事件广播的统一入口。
//!
//! 三种外壳（REPL、QQ 机器人、本地 HTTP/WS API）都只依赖这里，不各自拼装引擎：
//! - 每个角色实例一个 [`PeerRuntime`]（独立 `CompanionEngine` + 独立 Lua `PluginManager`）；
//! - 同实例的 turn 由引擎互斥锁串行，不同实例可并发；
//! - 所有轮次 / 会话 / 配置变化都经 `broadcast` 发出，WS、QQ 出站各取所需；
//! - 闲置实例按配置回收，数据在磁盘，下次访问自动重建。

use crate::ai::AiClient;
use crate::cancel::{CancelToken, CancelledError};
use crate::chat::{CompanionEngine, TurnInput, TurnOutcome};
use crate::config::{Config, QqConfig};
use crate::plugin::PluginManager;
use crate::reply::ReplyFile;
use crate::storage::{is_special_character_dir, ChatSession, CompanionProfile, GlobalSettings, Store};
use anyhow::{anyhow, Context, Result};
use serde_json::{json, Value};
use sha2::{Digest, Sha256};
use std::collections::{HashMap, HashSet};
use std::path::{Path, PathBuf};
use std::sync::atomic::{AtomicU64, Ordering};
use std::sync::{Arc, Mutex as StdMutex, RwLock};
use std::time::{Duration, Instant};
use tokio::sync::{broadcast, mpsc, Mutex as AsyncMutex};

/// 一次轮次 / 系统状态事件的广播载荷。
#[derive(Debug, Clone)]
pub enum ServiceEvent {
    TurnStarted { conversation: String, turn_id: String },
    TurnDelta { conversation: String, turn_id: String, text: String },
    TurnFinal { conversation: String, turn_id: String, outcome: TurnOutcome },
    TurnError { conversation: String, turn_id: String, code: String, retryable: bool, message: String },
    ConversationReset { conversation: String },
    CharacterChanged { name: String },
    SettingsChanged { keys: Vec<String> },
    QqConfigChanged { config: crate::config::QqDisplayConfig },
    QqStatus { connected: bool, last_error: Option<String>, app_id_masked: String },
    PluginsChanged { id: String, enabled: bool },
}

impl ServiceEvent {
    /// 转成 WS / API 文档约定的 JSON 形状（`type` + 字段）。
    pub fn to_json(&self) -> Value {
        match self {
            ServiceEvent::TurnStarted { conversation, turn_id } => json!({
                "type": "turn.started", "conversation": conversation, "turn_id": turn_id
            }),
            ServiceEvent::TurnDelta { conversation, turn_id, text } => json!({
                "type": "turn.delta", "conversation": conversation, "turn_id": turn_id, "text": text
            }),
            ServiceEvent::TurnFinal { conversation, turn_id, outcome } => {
                let images: Vec<String> = outcome.image_paths.iter().map(|p| p.to_string_lossy().to_string()).collect();
                let files: Vec<String> = outcome.file_paths.iter().map(|p| p.to_string_lossy().to_string()).collect();
                json!({
                    "type": "turn.final", "conversation": conversation, "turn_id": turn_id,
                    "text": outcome.text, "bubbles": outcome.bubbles,
                    "images": images, "files": files,
                    "relation_note": outcome.relation_note, "mood_label": outcome.mood_label,
                    "tool_names": outcome.tool_names, "tool_rounds": outcome.tool_rounds,
                })
            }
            ServiceEvent::TurnError { conversation, turn_id, code, retryable, message } => json!({
                "type": "turn.error", "conversation": conversation, "turn_id": turn_id,
                "code": code, "retryable": retryable, "message": message
            }),
            ServiceEvent::ConversationReset { conversation } => json!({
                "type": "conversation.reset", "conversation": conversation
            }),
            ServiceEvent::CharacterChanged { name } => json!({
                "type": "character.changed", "name": name
            }),
            ServiceEvent::SettingsChanged { keys } => json!({
                "type": "settings.changed", "keys": keys
            }),
            ServiceEvent::QqConfigChanged { config } => json!({
                "type": "qq.config.changed", "config": config
            }),
            ServiceEvent::QqStatus { connected, last_error, app_id_masked } => json!({
                "type": "qq.status", "connected": connected, "last_error": last_error, "app_id_masked": app_id_masked
            }),
            ServiceEvent::PluginsChanged { id, enabled } => json!({
                "type": "plugins.changed", "id": id, "enabled": enabled
            }),
        }
    }

    /// 事件对应的 WS topic（用于订阅过滤）。
    pub fn topic(&self) -> String {
        match self {
            ServiceEvent::TurnStarted { conversation, .. }
            | ServiceEvent::TurnDelta { conversation, .. }
            | ServiceEvent::TurnFinal { conversation, .. }
            | ServiceEvent::TurnError { conversation, .. }
            | ServiceEvent::ConversationReset { conversation } => format!("conversation:{conversation}"),
            ServiceEvent::QqStatus { .. } => "qq.status".into(),
            ServiceEvent::CharacterChanged { .. } => "characters".into(),
            ServiceEvent::SettingsChanged { .. } => "settings".into(),
            ServiceEvent::QqConfigChanged { .. } => "qq.config".into(),
            ServiceEvent::PluginsChanged { .. } => "plugins".into(),
        }
    }
}

/// 单个角色实例的运行时：引擎互斥、当前取消令牌、最近活跃时间。
pub struct PeerRuntime {
    pub engine: AsyncMutex<CompanionEngine>,
    pub cancel: StdMutex<CancelToken>,
    pub turn_id: StdMutex<Option<String>>,
    pub last_active: StdMutex<Instant>,
}

impl PeerRuntime {
    fn touch(&self) {
        if let Ok(mut t) = self.last_active.lock() { *t = Instant::now(); }
    }
    fn current_cancel(&self) -> CancelToken {
        self.cancel.lock().map(|c| c.clone()).unwrap_or_default()
    }
}

/// 统一服务对象。
pub struct CompanionService {
    pub config: Config,
    pub ai: Arc<AiClient>,
    pub store: Arc<Store>,
    settings: RwLock<GlobalSettings>,
    runtimes: AsyncMutex<HashMap<String, Arc<PeerRuntime>>>,
    events: broadcast::Sender<ServiceEvent>,
    data_dir: PathBuf,
    turn_counter: AtomicU64,
    /// 管理台插件开关覆盖值（来自 `data_dir/plugin_ui_overrides.json`），
    /// 优先于 config.toml 与默认白名单，使页面开关重启后仍保留。
    plugin_overrides: RwLock<HashMap<String, bool>>,
    display: RwLock<crate::config::QqDisplayConfig>,
}

impl CompanionService {
    /// 从配置构造服务：解析数据目录、加载全局设置、构造 AI 客户端。
    /// API Key 缺失不在这里报错（本地 API / 同步等模式可能暂不聊天），等到 turn 再失败。
    pub fn new(mut config: Config) -> Result<Arc<Self>> {
        let data_dir = config.resolve_path(&config.app.data_dir);
        std::fs::create_dir_all(&data_dir).ok();
        // 扫码绑定写入的凭据文件只在环境变量 / config.toml 都没给 AppID / Secret 时兜底。
        if config.qq.app_id.trim().is_empty() || config.qq.app_secret.trim().is_empty() {
            if let Some((id, sec)) = crate::qqbot::bind::load_credentials(&data_dir) {
                if config.qq.app_id.trim().is_empty() { config.qq.app_id = id; }
                if config.qq.app_secret.trim().is_empty() { config.qq.app_secret = sec; }
            }
        }
        let store = Arc::new(Store::new(data_dir.clone()));
        let ai = Arc::new(AiClient::new(&config.api)?);
        let settings = store.load_settings().unwrap_or_default();
        // 出站显示配置：优先 data_dir/qq_config.json（GUI 改过的），否则取 config.toml [qq]。
        let display = std::fs::read_to_string(data_dir.join("qq_config.json"))
            .ok()
            .and_then(|t| serde_json::from_str::<crate::config::QqDisplayConfig>(&t).ok())
            .unwrap_or_else(|| crate::config::QqDisplayConfig::from_qq(&config.qq));
        // 管理台插件开关持久化：不改 config.toml，重启后照样记住用户在页面上的选择。
        let plugin_overrides = std::fs::read_to_string(data_dir.join("plugin_ui_overrides.json"))
            .ok()
            .and_then(|t| serde_json::from_str::<HashMap<String, bool>>(&t).ok())
            .unwrap_or_default();
        let (events, _) = broadcast::channel(1024);
        Ok(Arc::new(Self {
            config,
            ai,
            store,
            settings: RwLock::new(settings),
            runtimes: AsyncMutex::new(HashMap::new()),
            events,
            data_dir,
            turn_counter: AtomicU64::new(0),
            plugin_overrides: RwLock::new(plugin_overrides),
            display: RwLock::new(display),
        }))
    }

    /// 数据目录（`[app].data_dir` 解析后的绝对路径）。
    pub fn data_dir(&self) -> &Path { &self.data_dir }

    /// 生效的 QQ 配置：配置 / 环境变量缺 AppID/Secret 时，读取扫码绑定写入的 `qq_credentials.json`。
    /// 浏览器完成扫码绑定后（不重启进程）热启动通道也走这里。
    pub fn effective_qq_config(&self) -> QqConfig {
        let mut cfg = self.config.qq.clone();
        if cfg.app_id.trim().is_empty() || cfg.app_secret.trim().is_empty() {
            if let Some((id, sec)) = crate::qqbot::bind::load_credentials(&self.data_dir) {
                if cfg.app_id.trim().is_empty() { cfg.app_id = id; }
                if cfg.app_secret.trim().is_empty() { cfg.app_secret = sec; }
            }
        }
        cfg
    }

    /// 订阅事件广播。
    pub fn subscribe(&self) -> broadcast::Receiver<ServiceEvent> { self.events.subscribe() }

    /// 发送一个事件（无订阅者时忽略错误）。
    pub fn emit(&self, ev: ServiceEvent) { let _ = self.events.send(ev); }

    /// 当前全局设置副本。
    pub fn settings(&self) -> GlobalSettings {
        self.settings.read().map(|s| s.clone()).unwrap_or_default()
    }

    /// 按配置与运行时开关构造一个独立的插件管理器（每实例一份 Lua state）。
    pub fn build_plugins(&self) -> Result<Arc<PluginManager>> {
        let roots = self.config.plugin_roots();
        let mut enabled = HashMap::new();
        let mut settings = HashMap::new();
        let overrides = self.plugin_overrides.read().map(|o| o.clone()).unwrap_or_default();
        for (id, pc) in &self.config.plugins {
            let mut e = pc.is_enabled(id);
            if let Some(o) = overrides.get(id) { e = *o; }
            enabled.insert(id.clone(), e);
            settings.insert(id.clone(), pc.settings.clone());
        }
        for (id, o) in &overrides {
            if !self.config.plugins.contains_key(id) { enabled.insert(id.clone(), *o); }
        }
        // 引擎只把 Some(false) 当禁用；为「默认白名单之外全部关闭」补齐每个已发现插件的显式开关。
        let mut seen = std::collections::HashSet::new();
        for root in &roots {
            if !root.exists() { continue; }
            if let Ok(entries) = std::fs::read_dir(root) {
                for entry in entries.flatten() {
                    let dir = entry.path();
                    if !dir.is_dir() { continue; }
                    if let Ok(m) = crate::plugin::Manifest::load(&dir) {
                        if seen.insert(m.id.clone()) {
                            enabled.entry(m.id.clone()).or_insert_with(|| {
                                crate::config::DEFAULT_ENABLED_PLUGINS.contains(&m.id.as_str())
                            });
                        }
                    }
                }
            }
        }
        let env = self.config.host.to_env();
        let pm = PluginManager::discover_many(&roots, &enabled, &settings, Some(&env), Some(&self.data_dir))
            .context("加载 Lua 插件失败")?;
        Ok(Arc::new(pm))
    }

    // ---------- 实例与模板 ----------

    /// 模板角色目录与默认人设（只读模板：`qqBot` 私聊形象 / `qqGroup` 群聊管理）。
    pub fn ensure_template(&self, template: &str) -> Result<()> {
        if template != "qqBot" && template != "qqGroup" && template != "wxBot" {
            anyhow::bail!("模板角色只能是 qqBot / qqGroup / wxBot");
        }
        let dir = self.store.char_dir(template);
        if dir.join("profile.json").exists() { return Ok(()); }
        // QQ 私聊 / 微信模板默认人物＝糖糖（标签/滑块/关系初始值，不含会话记忆）；群聊模板仍是群管。
        let (display, personality) = if template == "qqGroup" {
            ("群管", serde_json::Map::new())
        } else {
            (crate::companion::DEFAULT_NAME, crate::companion::default_personality_json())
        };
        let profile = CompanionProfile {
            name: display.to_string(),
            personality,
            ..CompanionProfile::default()
        };
        self.store.save_companion_at(template, &profile)?;
        Ok(())
    }

    /// 计算 peer 克隆的短 hash（含 appId，换机器人不撞）。
    pub fn peer_hash(app_id: &str, scope: &str, peer_id: &str) -> String {
        let mut h = Sha256::new();
        h.update(format!("qqbot:v1:{app_id}:{scope}:{peer_id}").as_bytes());
        let hex = format!("{:x}", h.finalize());
        hex[..8].to_string()
    }

    /// 确保某个 QQ peer 的克隆实例存在并返回实例 id（`<模板>@<hash8>`）。
    /// 首次创建只复制模板的 `profile.json`；会话 / 情绪 / 关系 / 图片 / 文件全部为空。
    pub fn ensure_qq_instance(&self, app_id: &str, scope: &str, peer_id: &str) -> Result<String> {
        let qq = &self.config.qq;
        let template = if scope == "group" { &qq.group_template } else { &qq.bot_template };
        self.ensure_template(template)?;
        let hash = Self::peer_hash(app_id, scope, peer_id);
        let instance = format!("{template}@{hash}");
        let dir = self.store.char_dir(&instance);
        if dir.join("profile.json").exists() {
            return Ok(instance);
        }
        let profile = self.store.load_companion(template)?;
        std::fs::create_dir_all(&dir)?;
        self.store.save_companion_at(&instance, &profile)?;
        let meta = json!({
            "template": template,
            "channel": if scope == "group" { "group" } else { "c2c" },
            "peer_hash": hash,
            "created_at": chrono::Local::now().to_rfc3339(),
        });
        std::fs::write(dir.join("meta.json"), serde_json::to_string_pretty(&meta)?)?;
        Ok(instance)
    }

    /// 确保某个微信用户的克隆实例存在并返回实例 id（`wxBot@<hash8>`）。
    /// 克隆源：`[weixin].default_character` 指定的本地角色（存在时），否则 `wxBot` 模板本身。
    /// 首次创建只复制 `profile.json`；会话 / 情绪 / 关系 / 图片 / 文件全空，会话间隔离。
    pub fn ensure_weixin_instance(&self, bot_id: &str, user_id: &str) -> Result<String> {
        let template = "wxBot";
        self.ensure_template(template)?;
        let mut h = Sha256::new();
        h.update(format!("weixin:v1:{bot_id}:{user_id}").as_bytes());
        let hash = format!("{:x}", h.finalize())[..8].to_string();
        let instance = format!("{template}@{hash}");
        let dir = self.store.char_dir(&instance);
        if dir.join("profile.json").exists() {
            return Ok(instance);
        }
        // 默认角色：配置了存在的本地角色就用它的人设，否则用 wxBot 模板。
        let default_char = self.config.weixin.default_character.trim();
        let source = if !default_char.is_empty()
            && !is_special_character_dir(default_char)
            && self.store.char_dir(default_char).join("profile.json").exists()
        {
            default_char
        } else {
            template
        };
        let mut profile = self.store.load_companion(source)?;
        // 副本的显示名保持源角色名；目录仍是 wxBot@hash（技术 id 不拼名字）。
        profile.name = if profile.name.trim().is_empty() { crate::companion::DEFAULT_NAME.to_string() } else { profile.name };
        std::fs::create_dir_all(&dir)?;
        self.store.save_companion_at(&instance, &profile)?;
        let meta = json!({
            "template": template,
            "channel": "weixin",
            "peer_hash": hash,
            "source_character": source,
            "created_at": chrono::Local::now().to_rfc3339(),
        });
        std::fs::write(dir.join("meta.json"), serde_json::to_string_pretty(&meta)?)?;
        Ok(instance)
    }

    /// 读实例的 meta.json（没有则返回 None）。
    pub fn instance_meta(&self, instance: &str) -> Option<Value> {
        let text = std::fs::read_to_string(self.store.char_dir(instance).join("meta.json")).ok()?;
        serde_json::from_str(&text).ok()
    }

    /// 是否群聊实例（meta.channel == group）。
    pub fn is_group_instance(&self, instance: &str) -> bool {
        self.instance_meta(instance)
            .and_then(|m| m.get("channel").and_then(|c| c.as_str()).map(|c| c == "group"))
            .unwrap_or(false)
    }

    /// 取得或创建实例运行时（每实例独立插件管理器与引擎）。
    pub async fn runtime(self: &Arc<Self>, instance: &str) -> Result<Arc<PeerRuntime>> {
        {
            let map = self.runtimes.lock().await;
            if let Some(rt) = map.get(instance) {
                rt.touch();
                return Ok(rt.clone());
            }
        }
        let companion = self.store.load_companion(instance)
            .with_context(|| format!("实例「{instance}」不存在"))?;
        let plugins = self.build_plugins()?;
        let settings = self.settings();
        let engine = CompanionEngine::open(
            instance.to_string(), self.ai.clone(), plugins, self.store.clone(), &settings, companion,
        );
        let rt = Arc::new(PeerRuntime {
            engine: AsyncMutex::new(engine),
            cancel: StdMutex::new(CancelToken::new()),
            turn_id: StdMutex::new(None),
            last_active: StdMutex::new(Instant::now()),
        });
        let mut map = self.runtimes.lock().await;
        if let Some(existing) = map.get(instance) {
            existing.touch();
            return Ok(existing.clone());
        }
        map.insert(instance.to_string(), rt.clone());
        Ok(rt)
    }

    /// 回收闲置实例：取消进行中的 turn 并从内存移除（数据在磁盘，下次重建）。
    pub async fn evict_idle(&self) -> usize {
        let timeout = Duration::from_secs(self.config.qq.session_idle_timeout.max(30));
        let now = Instant::now();
        let mut map = self.runtimes.lock().await;
        let mut removed = 0;
        let keys: Vec<String> = map.iter()
            .filter(|(_, rt)| rt.last_active.lock().map(|t| now.duration_since(*t) > timeout).unwrap_or(false))
            .map(|(k, _)| k.clone())
            .collect();
        for k in keys {
            if let Some(rt) = map.remove(&k) {
                rt.current_cancel().cancel();
                removed += 1;
            }
        }
        removed
    }

    /// 后台循环：每 60 秒回收一次闲置实例。
    pub fn spawn_evictor(self: Arc<Self>) -> tokio::task::JoinHandle<()> {
        tokio::spawn(async move {
            let mut tick = tokio::time::interval(Duration::from_secs(60));
            loop {
                tick.tick().await;
                self.evict_idle().await;
            }
        })
    }

    /// 当前出站显示配置副本（QQ 出站每轮读取，改完下一个 turn 生效）。
    pub fn display(&self) -> crate::config::QqDisplayConfig {
        self.display.read().map(|d| d.clone()).unwrap_or_default()
    }

    /// 合并式修改出站显示配置：校验枚举 / 上限，落 `data_dir/qq_config.json`，广播事件。
    pub fn patch_display(&self, patch: &Value) -> Result<crate::config::QqDisplayConfig> {
        let mut cfg = self.display();
        if let Some(p) = patch.as_object() {
            if let Some(v) = p.get("strip_trailing_punctuation").and_then(|v| v.as_bool()) {
                cfg.strip_trailing_punctuation = v;
            }
            if let Some(v) = p.get("split_double_newline").and_then(|v| v.as_bool()) {
                cfg.split_double_newline = v;
            }
            if let Some(v) = p.get("max_bubbles").and_then(|v| v.as_u64()) {
                let n = v as usize;
                if !(1..=20).contains(&n) { anyhow::bail!("max_bubbles 必须在 1..=20"); }
                cfg.max_bubbles = n;
            }
            if let Some(v) = p.get("image_resolution").and_then(|v| v.as_str()) {
                let norm = normalize_resolution(v).ok_or_else(|| anyhow!("image_resolution 只能是 720p / 1080p / 2K / 4K"))?;
                cfg.image_resolution = norm.to_string();
            }
            if let Some(arr) = p.get("file_ext_whitelist") {
                let list: Vec<String> = arr.as_array().map(|a| a.iter()
                    .filter_map(|x| x.as_str().map(|s| s.trim().trim_start_matches('.').to_lowercase()))
                    .filter(|s| !s.is_empty()).collect()).unwrap_or_default();
                cfg.file_ext_whitelist = list;
            }
        }
        let text = serde_json::to_string_pretty(&cfg)?;
        let path = self.data_dir.join("qq_config.json");
        let tmp = self.data_dir.join("qq_config.json.tmp");
        std::fs::write(&tmp, text)?;
        std::fs::rename(&tmp, &path)?;
        *crate::write_or_recover(&self.display) = cfg.clone();
        self.emit(ServiceEvent::QqConfigChanged { config: cfg.clone() });
        Ok(cfg)
    }

    // ---------- 轮次 ----------

    fn next_turn_id(&self) -> String {
        format!("t-{}", self.turn_counter.fetch_add(1, Ordering::SeqCst) + 1)
    }

    /// 为 HTTP / QQ 异步启动一轮：返回预分配的 turn_id（事件里同一 id），实际执行在后台任务。
    pub async fn start_turn(self: &Arc<Self>, instance: &str, text: String) -> Result<String> {
        self.start_turn_input(instance, TurnInput::from_text(text)).await
    }

    /// 同 [`Self::start_turn`]，但允许带当前轮图片 / 文件正文（OpenAI 兼容接口用）。
    pub async fn start_turn_input(self: &Arc<Self>, instance: &str, input: TurnInput) -> Result<String> {
        if !self.store.char_dir(instance).join("profile.json").exists() {
            anyhow::bail!("实例「{instance}」不存在");
        }
        let turn_id = self.next_turn_id();
        let svc = self.clone();
        let id = turn_id.clone();
        let inst = instance.to_string();
        tokio::spawn(async move {
            if let Err(e) = svc.turn_named_input(&inst, input, id).await {
                eprintln!("[turn] {inst} 失败：{e:#}");
            }
        });
        Ok(turn_id)
    }

    /// 执行一轮对话（自动分配 turn_id）。
    pub async fn turn(self: &Arc<Self>, instance: &str, text: &str) -> Result<TurnOutcome> {
        self.turn_input(instance, TurnInput::from_text(text)).await
    }

    /// 带附件（当前轮文件正文 / 图片 data URL / 用户图片落盘路径）执行一轮。
    pub async fn turn_input(self: &Arc<Self>, instance: &str, input: TurnInput) -> Result<TurnOutcome> {
        let id = self.next_turn_id();
        self.turn_named_input(instance, input, id).await
    }

    /// 执行一轮对话并指定 turn_id：同实例串行、跨实例并发；全过程通过广播发出 started / delta / final / error。
    /// 失败时既发出 `turn.error` 也把错误返回给调用方（QQ 用来发失败提示）。
    pub async fn turn_named(self: &Arc<Self>, instance: &str, text: &str, turn_id: String) -> Result<TurnOutcome> {
        self.turn_named_input(instance, TurnInput::from_text(text), turn_id).await
    }

    /// 同 [`Self::turn_input`]，但指定 turn_id（HTTP / QQ 异步启动用）。
    pub async fn turn_named_input(self: &Arc<Self>, instance: &str, input: TurnInput, turn_id: String) -> Result<TurnOutcome> {
        let rt = self.runtime(instance).await?;
        let cancel = CancelToken::new();
        if let Ok(mut c) = rt.cancel.lock() { *c = cancel.clone(); }
        if let Ok(mut t) = rt.turn_id.lock() { *t = Some(turn_id.clone()); }
        rt.touch();
        self.emit(ServiceEvent::TurnStarted { conversation: instance.to_string(), turn_id: turn_id.clone() });

        let mut engine = rt.engine.lock().await;
        engine.set_cancel(cancel.clone());
        // 每轮开始刷新档案与全局设置：GUI 改人设 / 设置后下一轮生效。
        if let Ok(profile) = self.store.load_companion(instance) {
            engine.companion = profile;
        }
        let mut settings = self.settings();
        // 群聊默认不演化关系（除非配置打开）：关系锁定已改为角色级，
        // 这里用全局 allow_kind_change 兜住群聊，避免 AI 在群里改关系类型。
        if self.is_group_instance(instance) && !self.config.qq.group_relation_evolve {
            settings.allow_kind_change = false;
        }
        engine.settings = settings;

        let ev_tx = self.events.clone();
        let conv = instance.to_string();
        let tid = turn_id.clone();
        // 把模型原始流转换成"解析后的干净正文预览"（完整文本，不是 delta）：
        // - 工具循环每轮开始由引擎回调 STREAM_ROUND_RESET，清空原始缓冲；
        // - JSON 协议只取 text 字段（stream_preview 能处理半截 JSON）；纯文本原样 trim；
        // - 只在预览变化时广播 TurnDelta{text: 完整预览}，WS 与 QQ C2C 流式都按全文使用。
        let mut raw_stream = String::new();
        let mut last_preview = String::new();
        let outcome = engine
            .turn_input_with_cancel(&input, |delta| {
                if delta == crate::chat::STREAM_ROUND_RESET {
                    raw_stream.clear();
                    last_preview.clear();
                    return;
                }
                if delta.is_empty() {
                    // 流式失败回退非流式时 AiClient 会先回调一个空串；丢弃已累积的半截流，从完整回复重新提取。
                    raw_stream.clear();
                    last_preview.clear();
                    return;
                }
                raw_stream.push_str(delta);
                let preview = crate::reply::stream_preview(&raw_stream);
                if preview != last_preview {
                    last_preview = preview.clone();
                    let _ = ev_tx.send(ServiceEvent::TurnDelta {
                        conversation: conv.clone(), turn_id: tid.clone(), text: preview,
                    });
                }
            }, cancel.clone())
            .await;
        drop(engine);
        if let Ok(mut t) = rt.turn_id.lock() { *t = None; }
        rt.touch();
        match outcome {
            Ok(out) => {
                self.emit(ServiceEvent::TurnFinal {
                    conversation: instance.to_string(), turn_id, outcome: out.clone(),
                });
                Ok(out)
            }
            Err(e) => {
                let (code, retryable) = classify_error(&e);
                let message = e.to_string();
                self.emit(ServiceEvent::TurnError {
                    conversation: instance.to_string(), turn_id, code: code.to_string(), retryable, message: message.clone(),
                });
                Err(e)
            }
        }
    }

    /// 取消某实例进行中的 turn；没有运行时或没有在跑返回 false。
    pub async fn abort(&self, instance: &str) -> bool {
        let rt = { self.runtimes.lock().await.get(instance).cloned() };
        match rt {
            Some(rt) => {
                let busy = rt.turn_id.lock().map(|t| t.is_some()).unwrap_or(false);
                rt.current_cancel().cancel();
                busy
            }
            None => false,
        }
    }

    /// 等价 `/new`：清消息 + 摘要 + 游标 + 情绪事件，保留人设与关系；丢弃内存运行时。
    pub async fn reset(&self, instance: &str) -> Result<()> {
        if !self.store.char_dir(instance).join("profile.json").exists() {
            anyhow::bail!("实例「{instance}」不存在");
        }
        // 先取消进行中的 turn 并等它释放引擎锁，再清盘，避免旧 turn 事后把会话写回来。
        if let Some(rt) = self.runtimes.lock().await.remove(instance) {
            rt.current_cancel().cancel();
            let _guard = rt.engine.lock().await;
        }
        self.store.save_session(instance, &ChatSession::default())?;
        self.store.save_mood_events(instance, &[])?;
        self.emit(ServiceEvent::ConversationReset { conversation: instance.to_string() });
        Ok(())
    }

    /// 实例状态（`/status` 与 API 共用）。
    pub async fn status(&self, instance: &str) -> Result<Value> {
        let profile = self.store.load_companion(instance)?;
        let session = self.store.load_session(instance)?;
        let active = self.runtimes.lock().await.contains_key(instance);
        Ok(json!({
            "instance": instance,
            "character": profile.name,
            "messages": session.messages.len(),
            "model": self.ai.model(),
            "runtime_active": active,
        }))
    }

    /// 本地 / 实例简单 ping。
    pub async fn ping(&self, instance: &str) -> Value {
        let started = Instant::now();
        let active = self.runtimes.lock().await.contains_key(instance);
        json!({ "pong": true, "conversation": instance, "active": active, "elapsed_us": started.elapsed().as_micros() as u64 })
    }

    // ---------- 全局设置 ----------

    /// 合并式更新全局设置：只接受已知字段，写盘并广播。
    pub async fn patch_settings(self: &Arc<Self>, patch: &Value) -> Result<GlobalSettings> {
        let current = self.settings();
        let mut value = serde_json::to_value(&current)?;
        let obj = value.as_object_mut().ok_or_else(|| anyhow!("设置不是对象"))?;
        let mut keys = Vec::new();
        if let Some(p) = patch.as_object() {
            for k in [
                "user_nickname", "user_gender", "allow_kind_change",
                "mood_enabled", "voice_enabled",
                "reduce_care_frequency", "user_location", "weather_context", "custom_traits",
            ] {
                if let Some(v) = p.get(k) {
                    obj.insert(k.to_string(), v.clone());
                    keys.push(k.to_string());
                }
            }
        }
        let updated: GlobalSettings = serde_json::from_value(value).context("设置字段类型不合法")?;
        self.store.save_settings(&updated)?;
        *crate::write_or_recover(&self.settings) = updated.clone();
        self.emit(ServiceEvent::SettingsChanged { keys });
        Ok(updated)
    }

    // ---------- 角色管理（本地 + 实例） ----------

    /// 角色 / 实例列表。默认只返回本地基础角色；`include_qq=true` 连 QQ 克隆与模板一起返回。
    pub fn list_characters(&self, include_qq: bool) -> Result<Vec<Value>> {
        let mut out = Vec::new();
        for id in self.store.list_characters()? {
            let special = is_special_character_dir(&id);
            let meta = self.instance_meta(&id);
            let channel = if let Some(m) = &meta {
                m.get("channel").and_then(|c| c.as_str()).unwrap_or("qq").to_string()
            } else if id == "qqBot" || id == "qqGroup" || id == "wxBot" {
                "template".to_string()
            } else {
                "local".to_string()
            };
            if special && !include_qq { continue; }
            let profile = self.store.load_companion(&id)?;
            let session = self.store.load_session(&id).unwrap_or_default();
            out.push(json!({
                "id": id,
                "name": profile.name,
                "channel": channel,
                "template": meta.as_ref().and_then(|m| m.get("template")).and_then(|t| t.as_str()),
                "peer_hash": meta.as_ref().and_then(|m| m.get("peer_hash")).and_then(|t| t.as_str()),
                "message_count": session.messages.len(),
                "created_at": profile.created_at,
            }));
        }
        Ok(out)
    }

    /// 本地角色名合法性：非空、≤32 字符、不含 `@ / \ :` 等路径字符、不是保留模板名。
    pub fn validate_character_name(name: &str) -> Result<()> {
        let n = name.trim();
        if n.is_empty() || n.chars().count() > 32 {
            anyhow::bail!("角色名长度必须在 1..=32 个字符");
        }
        if n.chars().any(|c| "/\\:@*?\"<>|".contains(c) || c.is_control()) {
            anyhow::bail!("角色名不能包含 / \\ : @ * ? \" < > | 等字符");
        }
        if n.starts_with('.') || n.ends_with('.') {
            anyhow::bail!("角色名不能以点开头或结尾");
        }
        if n == "qqBot" || n == "qqGroup" || n == "wxBot" || n.contains("@qq") || n.starts_with("wxBot@") {
            anyhow::bail!("角色名与系统保留名冲突");
        }
        Ok(())
    }

    /// 新建本地角色（基础角色目录）。`personality` 可选，缺省用默认人格兜底。
    /// 传入自定义 personality 时只补 8 个角色定位/开关键，不注入默认标签，
    /// 保持 API 原有「自定义人格不夹带糖糖预设」的口径，且显式 `false` 不被覆盖。
    pub fn create_character(&self, name: &str, personality: Option<Map<String, Value>>) -> Result<Value> {
        Self::validate_character_name(name)?;
        let dir = self.store.char_dir(name);
        if dir.join("profile.json").exists() {
            anyhow::bail!("角色「{name}」已存在");
        }
        let mut merged = personality.unwrap_or_else(crate::companion::default_personality_json);
        let had_persona_kind = merged.contains_key(crate::persona::KEY_PERSONA_KIND);
        crate::persona::fill_defaults(&mut merged);
        // API 新建角色若未显式指定类型，留空等待首次选择（不选则自动陪伴）。
        if !had_persona_kind {
            merged.insert(crate::persona::KEY_PERSONA_KIND.into(), Value::String(String::new()));
        }
        let profile = CompanionProfile {
            name: name.to_string(),
            personality: merged,
            ..CompanionProfile::default()
        };
        self.store.save_companion_at(name, &profile)?;
        self.emit(ServiceEvent::CharacterChanged { name: name.to_string() });
        Ok(json!({ "id": name, "name": profile.name, "channel": "local" }))
    }

    /// 角色档案详情（含关系 / 情绪摘要由前端按需再加）。
    pub fn get_character(&self, id: &str) -> Result<Value> {
        let profile = self.store.load_companion(id)?;
        let meta = self.instance_meta(id);
        let session = self.store.load_session(id).unwrap_or_default();
        Ok(json!({
            "id": id,
            "name": profile.name,
            "personality": profile.personality,
            "ai_override_enabled": profile.ai_override_enabled,
            "ai_temperature": profile.ai_temperature,
            "created_at": profile.created_at,
            "meta": meta,
            "message_count": session.messages.len(),
            "channel": meta.as_ref().and_then(|m| m.get("channel")).cloned().unwrap_or_else(|| json!("local")),
        }))
    }

    /// 修改角色档案的 `personality` 字段（顶层 key 合并写回，保留未提字段）。
    /// 模板（qqBot/qqGroup）也允许改：只影响之后新建的克隆，已有克隆不变。
    /// `personaKind` 与手机端一致：首次可写，选定后拒绝二次修改。
    pub fn patch_character(&self, id: &str, patch: &Value) -> Result<Value> {
        let mut profile = self.store.load_companion(id)?;
        let incoming_kind = patch.get("personality").and_then(|v| v.get(crate::persona::KEY_PERSONA_KIND))
            .or_else(|| patch.get(crate::persona::KEY_PERSONA_KIND))
            .and_then(Value::as_str)
            .and_then(|s| crate::persona::PersonaKind::from_key_opt(s));
        if let (Some(existing), Some(requested)) = (
            crate::persona::selected_kind_of(&profile.personality), incoming_kind,
        ) {
            if existing != requested {
                anyhow::bail!("角色类型已选定为 {}，不可二次修改", existing.as_key());
            }
        }
        // 军师定位下禁用情绪 / 关系系统，陪伴模式与关系锁定也仅陪伴类型有效：
        // API 同样不允许为军师打开这些能力。
        let effective_kind = incoming_kind.unwrap_or_else(|| crate::persona::kind_of(&profile.personality));
        if effective_kind.is_advisor() {
            for key in [
                crate::persona::KEY_MOOD_ENABLED, crate::persona::KEY_RELATION_ENABLED,
                crate::persona::KEY_RELATION_LOCKED,
            ] {
                let forced = patch.get("personality").and_then(|v| v.get(key))
                    .or_else(|| patch.get(key))
                    .and_then(Value::as_bool)
                    .unwrap_or(false);
                if forced {
                    anyhow::bail!("军师角色已禁用情绪系统和关系系统，不可开启 {key}");
                }
            }
        }
        if let Some(p) = patch.get("personality").and_then(|v| v.as_object()) {
            for (k, v) in p { profile.personality.insert(k.clone(), v.clone()); }
        } else if let Some(p) = patch.as_object() {
            // 允许直接传 personality 字段（不含包装）；白名单含 8 个角色定位/开关与军师参数，
            // 便于管理台/API 直接 PATCH，未列入的键不会误写进人格档案。
            for k in [
                "styles", "dynamics", "emotions", "expressions", "sliders", "longDoc", "mbti",
                "personaKind", "moodEnabled", "relationEnabled",
                "advisorScene", "advisorTone", "advisorProfile",
                "companionMode", "relationLocked",
            ] {
                if let Some(v) = p.get(k) { profile.personality.insert(k.to_string(), v.clone()); }
            }
        }
        self.store.save_companion_at(id, &profile)?;
        self.emit(ServiceEvent::CharacterChanged { name: id.to_string() });
        self.get_character(id)
    }

    /// 删除角色或 QQ 克隆目录（模板禁止删除）；先取消运行时。
    pub fn delete_character(&self, id: &str) -> Result<()> {
        if (id == "qqBot" || id == "qqGroup") || id.contains('/') || id.contains('\\') || id.contains("..") {
            anyhow::bail!("该角色不可删除");
        }
        if !self.store.char_dir(id).join("profile.json").exists() {
            anyhow::bail!("角色「{id}」不存在");
        }
        if let Ok(map) = self.runtimes.try_lock() {
            if let Some(rt) = map.get(id) { rt.current_cancel().cancel(); }
        }
        self.store.delete_character(id)?;
        self.emit(ServiceEvent::CharacterChanged { name: id.to_string() });
        Ok(())
    }

    /// 复制角色：人设照搬；消息不复制；摘要与游标保留（对齐手机端复制角色口径）。
    pub fn duplicate_character(&self, source: &str, new_name: &str) -> Result<Value> {
        Self::validate_character_name(new_name)?;
        if self.store.char_dir(new_name).join("profile.json").exists() {
            anyhow::bail!("角色「{new_name}」已存在");
        }
        let mut profile = self.store.load_companion(source)?;
        profile.name = new_name.to_string();
        self.store.save_companion_at(new_name, &profile)?;
        let session = self.store.load_session(source).unwrap_or_default();
        let seeded = ChatSession {
            messages: Vec::new(),
            summary: session.summary,
            summary_cursor: session.summary_cursor,
            ..ChatSession::default()
        };
        self.store.save_session(new_name, &seeded)?;
        self.emit(ServiceEvent::CharacterChanged { name: new_name.to_string() });
        Ok(json!({ "id": new_name, "name": new_name, "channel": "local" }))
    }

    /// 导出角色为统一 JSON 文本（可选带记忆 / 继承关系 / 继承名字）。
    pub fn export_character(&self, id: &str, opts: &crate::transfer::ExportOptions) -> Result<String> {
        let settings = self.settings();
        crate::transfer::export_json(&self.store, &settings, id, opts)
    }

    /// 导入统一角色 JSON：自动解决自定义性格冲突并落盘；返回 `{name, created_traits, ...}`。
    pub fn import_character(&self, json_text: &str, name_override: Option<&str>) -> Result<Value> {
        let mut settings = self.settings();
        let res = crate::transfer::import_json(&self.store, &mut settings, json_text, name_override)?;
        self.store.save_settings(&settings)?;
        if let Ok(mut guard) = self.settings.write() { *guard = settings; }
        self.emit(ServiceEvent::SettingsChanged { keys: vec!["custom_traits".into()] });
        self.emit(ServiceEvent::CharacterChanged { name: res.name.clone() });
        Ok(json!(res))
    }

    /// 消息分页：`before` 为不含的结束下标；返回 `{messages(新→旧), next_cursor}`。
    pub fn messages_page(&self, id: &str, before: Option<usize>, limit: usize) -> Result<Value> {
        let session = self.store.load_session(id)?;
        let total = session.messages.len();
        let limit = limit.clamp(1, 200);
        let end = before.unwrap_or(total).min(total);
        let start = end.saturating_sub(limit);
        let slice: Vec<Value> = session.messages[start..end].iter().rev().cloned().collect();
        let next_cursor = if start > 0 { json!(start) } else { Value::Null };
        Ok(json!({
            "messages": slice,
            "next_cursor": next_cursor,
            "total": total,
            "summary": session.summary,
            "summary_cursor": session.summary_cursor,
        }))
    }

    // ---------- 插件 ----------

    /// 插件列表（id / 名称 / 工具数量 / 是否启用）。
    /// 包含已发现但未启用的插件，方便管理台从界面打开。
    pub fn list_plugins(&self) -> Result<Vec<Value>> {
        let pm = self.build_plugins()?;
        let overrides = self.plugin_overrides.read().map(|o| o.clone()).unwrap_or_default();
        let enabled_of = |id: &str| overrides.get(id).copied()
            .unwrap_or_else(|| self.config.plugin_enabled(id));
        let mut out: Vec<Value> = pm.list().into_iter().map(|(id, name, tools)| {
            json!({ "id": id, "name": name, "tools": tools, "enabled": enabled_of(&id) })
        }).collect();
        let mut seen: HashSet<String> = out.iter()
            .filter_map(|v| v["id"].as_str().map(|s| s.to_string())).collect();
        for root in self.config.plugin_roots() {
            if !root.exists() { continue; }
            if let Ok(entries) = std::fs::read_dir(root) {
                for entry in entries.flatten() {
                    let dir = entry.path();
                    if !dir.is_dir() { continue; }
                    if let Ok(m) = crate::plugin::Manifest::load(&dir) {
                        if seen.insert(m.id.clone()) {
                            out.push(json!({
                                "id": m.id, "name": m.name, "tools": [],
                                "enabled": enabled_of(&m.id),
                            }));
                        }
                    }
                }
            }
        }
        out.sort_by(|a, b| a["id"].as_str().cmp(&b["id"].as_str()));
        Ok(out)
    }

    /// 运行时启停插件（覆盖值落 data_dir，重启后仍保留；下次新建实例生效）。
    pub fn set_plugin_enabled(&self, id: &str, enabled: bool) -> Result<()> {
        let snapshot = {
            let mut g = crate::write_or_recover(&self.plugin_overrides);
            g.insert(id.to_string(), enabled);
            g.clone()
        };
        let _ = std::fs::write(
            self.data_dir.join("plugin_ui_overrides.json"),
            serde_json::to_string_pretty(&snapshot).unwrap_or_default(),
        );
        // 丢弃现有运行时，让新插件配置在下次访问时生效。
        if let Ok(mut map) = self.runtimes.try_lock() {
            for (_, rt) in map.drain() { rt.current_cancel().cancel(); }
        }
        self.emit(ServiceEvent::PluginsChanged { id: id.to_string(), enabled });
        Ok(())
    }
}

/// 把任意大小写分辨率名归一成 720p / 1080p / 2K / 4K。
pub fn normalize_resolution(raw: &str) -> Option<&'static str> {
    match raw.trim().to_ascii_lowercase().as_str() {
        "720p" | "720" | "hd" => Some("720p"),
        "1080p" | "1080" | "fhd" => Some("1080p"),
        "2k" | "1440p" | "2560x1440" => Some("2K"),
        "4k" | "2160p" | "3840x2160" => Some("4K"),
        _ => None,
    }
}

fn classify_error(e: &anyhow::Error) -> (&'static str, bool) {
    if e.downcast_ref::<CancelledError>().is_some() {
        return ("CANCELLED", false);
    }
    let msg = e.to_string();
    let lower = msg.to_lowercase();
    if lower.contains("未配置 api key") || lower.contains("http 401") || lower.contains("http 403") || msg.contains("401") {
        return ("AUTH", false);
    }
    if msg.contains("402") || msg.contains("余额") {
        return ("BALANCE", false);
    }
    if lower.contains("429") || msg.contains("限流") || lower.contains("rate limit") {
        return ("RATE_LIMIT", true);
    }
    if lower.contains("http 400") || lower.contains("http 404") || lower.contains("http 422") {
        return ("INVALID", false);
    }
    if lower.contains("请求") || lower.contains("流式") || lower.contains("timeout") || lower.contains("timed out")
        || lower.contains("connect") || lower.contains("network") || lower.contains("dns") || lower.contains("sse")
    {
        return ("NETWORK", true);
    }
    if lower.contains("解析") || lower.contains("json") {
        return ("PARSE", true);
    }
    ("INTERNAL", false)
}

/// 便捷：把 `Map<String, Value>` 引入作用域别名，避免 API 层重复路径。
pub type Map<K, V> = serde_json::Map<K, V>;

// 保留一个按实例发事件的辅助入口（QQ 等外部模块用）。
pub fn single_turn_channel() -> (mpsc::Sender<TurnOutcome>, mpsc::Receiver<TurnOutcome>) {
    mpsc::channel(1)
}

#[allow(dead_code)]
fn _touch_unused(_: &PathBuf, _: &ReplyFile, _: &QqConfig) {}

#[cfg(test)]
mod tests {
    use super::*;
    use axum::{extract::State, routing::post, Json, Router};

    async fn mock_chat(State(seen): State<Arc<StdMutex<Vec<Value>>>>, Json(body): Json<Value>) -> Json<Value> {
        seen.lock().unwrap().push(body);
        let reply = json!({
            "text": "你好呀。\n\n第二句！",
            "image": [
                { "type": "svg", "content": "<svg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 10 10'><rect width='10' height='10' fill='red'/></svg>" },
                { "type": "html", "content": "<html><body>你好</body></html>" }
            ],
            "file": [{ "name": "../escape/笔记.md", "content": "# 标题\n正文" }]
        });
        Json(json!({
            "choices": [{
                "message": { "role": "assistant", "content": reply.to_string() },
                "finish_reason": "stop"
            }]
        }))
    }

    async fn spawn_mock_llm() -> (String, Arc<StdMutex<Vec<Value>>>) {
        let seen = Arc::new(StdMutex::new(Vec::new()));
        let app = Router::new()
            .route("/v1/chat/completions", post(mock_chat))
            .with_state(seen.clone());
        let listener = tokio::net::TcpListener::bind("127.0.0.1:0").await.unwrap();
        let addr = listener.local_addr().unwrap();
        tokio::spawn(async move { let _ = axum::serve(listener, app).await; });
        (format!("http://{addr}/v1"), seen)
    }

    async fn test_service_with_mock() -> (Arc<CompanionService>, tempfile::TempDir, Arc<StdMutex<Vec<Value>>>) {
        let (base, seen) = spawn_mock_llm().await;
        let dir = tempfile::tempdir().unwrap();
        let mut cfg = Config::default();
        cfg.app.data_dir = dir.path().join("data").to_string_lossy().to_string();
        cfg.app.plugins_dir = dir.path().join("no-plugins").to_string_lossy().to_string();
        cfg.app.plugin_paths = vec![dir.path().join("no-plugins").to_string_lossy().to_string()];
        cfg.api.base_url = base;
        cfg.api.api_key = "sk-test".into();
        cfg.api.model = "mock-model".into();
        cfg.api.stream = false;
        let svc = CompanionService::new(cfg).unwrap();
        (svc, dir, seen)
    }

    #[tokio::test]
    async fn turn_broadcasts_events_and_persists_svg_html_and_files() {
        let (svc, _dir, seen) = test_service_with_mock().await;
        svc.create_character("测试角色", None).unwrap();
        let mut rx = svc.subscribe();
        let out = svc.turn("测试角色", "你好").await.unwrap();

        assert_eq!(out.text, "你好呀。\n\n第二句！");
        assert_eq!(out.bubbles.len(), 2);
        // svg 进 images，html 图像与 file[] 进 files
        assert_eq!(out.image_paths.len(), 1);
        assert!(out.image_paths[0].parent().unwrap().ends_with("images"));
        assert_eq!(out.image_paths[0].extension().and_then(|e| e.to_str()), Some("svg"));
        assert_eq!(out.file_paths.len(), 2);
        let names: Vec<String> = out.file_paths.iter().map(|p| p.file_name().unwrap().to_string_lossy().to_string()).collect();
        assert!(names.iter().any(|n| n.ends_with(".html")), "html 图应落成 html 文件：{names:?}");
        assert!(names.iter().any(|n| n == "笔记.md"), "file[] 应落盘且去路径：{names:?}");
        for p in out.file_paths.iter().chain(out.image_paths.iter()) {
            assert!(p.exists(), "落盘文件应存在：{}", p.display());
        }
        // 落盘不越出角色目录
        let root = svc.store.char_dir("测试角色");
        for p in &out.file_paths { assert!(p.starts_with(&root), "文件越界：{}", p.display()); }

        // 事件广播
        let mut events = Vec::new();
        while let Ok(ev) = rx.try_recv() { events.push(ev); }
        assert!(events.iter().any(|e| matches!(e, ServiceEvent::TurnStarted { conversation, .. } if conversation == "测试角色")));
        let final_ev = events.iter().find_map(|e| match e {
            ServiceEvent::TurnFinal { outcome, .. } => Some(outcome),
            _ => None,
        }).expect("应有 TurnFinal 事件");
        assert_eq!(final_ev.text, out.text);
        // TurnDelta 已是解析后的干净正文预览（不是模型原始 JSON）
        let first_delta = events.iter().find_map(|e| match e {
            ServiceEvent::TurnDelta { text, .. } => Some(text.clone()),
            _ => None,
        }).expect("应有 TurnDelta 事件");
        assert!(first_delta.starts_with("你好呀"), "TurnDelta 应为干净正文：{first_delta}");
        assert!(!first_delta.contains("\"text\""), "TurnDelta 不应暴露 JSON 键");

        // 会话已落库（user + 2 bubbles）
        let session = svc.store.load_session("测试角色").unwrap();
        assert_eq!(session.messages.len(), 3);
        assert!(seen.lock().unwrap().len() >= 1, "mock LLM 应收到请求");
    }

    #[tokio::test]
    async fn qq_clone_is_isolated_from_template_and_other_peers() {
        let (svc, _dir, _seen) = test_service_with_mock().await;
        let a = svc.ensure_qq_instance("app1", "c2c", "USER-A").unwrap();
        let b = svc.ensure_qq_instance("app1", "c2c", "USER-B").unwrap();
        let g = svc.ensure_qq_instance("app1", "group", "GROUP-A").unwrap();
        assert_ne!(a, b);
        assert!(a.starts_with("qqBot@") && a.len() == "qqBot@".len() + 8);
        assert!(g.starts_with("qqGroup@"));

        // 模板：存在、默认显示名、目录里只有 profile（无 session/mood）
        let tmpl = svc.store.load_companion("qqBot").unwrap();
        assert_eq!(tmpl.name, "糖糖");
        assert_eq!(tmpl.personality.get("styles").and_then(|v| v.as_array()).map(|a| a.len()), Some(3));
        assert!(!svc.store.char_dir("qqBot").join("session.json").exists());
        assert!(!svc.store.char_dir("qqBot").join("mood_events.json").exists());

        // 克隆：只复制 profile；显示名保持模板原名（不拼 @hash）；无会话 / 情绪 / 图片 / 文件
        let cloned = svc.store.load_companion(&a).unwrap();
        assert_eq!(cloned.name, "糖糖", "显示名不应包含技术后缀");
        let dir = svc.store.char_dir(&a);
        assert!(dir.join("meta.json").exists());
        for f in ["session.json", "mood_events.json"] {
            assert!(!dir.join(f).exists(), "新克隆不应带 {f}");
        }
        assert!(!dir.join("images").exists() && !dir.join("files").exists());

        // 本地列表看不到模板与克隆；include_qq 才可见
        let local = svc.list_characters(false).unwrap();
        assert!(local.is_empty(), "本地角色列表不应包含模板/克隆：{local:?}");
        let all = svc.list_characters(true).unwrap();
        assert!(all.iter().any(|c| c["id"] == a && c["channel"] == "c2c"));
        assert!(all.iter().any(|c| c["id"] == g && c["channel"] == "group"));
        assert!(all.iter().any(|c| c["id"] == "qqBot" && c["channel"] == "template"));

        // 在 A 上聊一轮，不污染 B / 模板 / 群
        let out = svc.turn(&a, "你好").await.unwrap();
        assert!(out.text.contains("你好呀"));
        assert_eq!(svc.store.load_session(&a).unwrap().messages.len(), 3);
        assert!(svc.store.load_session(&b).unwrap().messages.is_empty());
        assert!(svc.store.load_session(&g).unwrap().messages.is_empty());
        assert!(svc.store.load_session("qqBot").unwrap().messages.is_empty());

        // 模板改人设：只影响之后的新克隆，已有 A 不变
        svc.patch_character("qqBot", &json!({"personality": {"longDoc": "新模板设定"}})).unwrap();
        let c = svc.ensure_qq_instance("app1", "c2c", "USER-C").unwrap();
        assert_eq!(svc.store.load_companion(&c).unwrap().personality.get("longDoc").and_then(|v| v.as_str()), Some("新模板设定"));
        assert!(svc.store.load_companion(&a).unwrap().personality.get("longDoc").is_none());

        // 群标记
        assert!(svc.is_group_instance(&g));
        assert!(!svc.is_group_instance(&a));
    }

    #[tokio::test]
    async fn reset_clears_session_and_mood_but_keeps_profile_and_relation() {
        let (svc, _dir, _seen) = test_service_with_mock().await;
        let a = svc.ensure_qq_instance("app1", "c2c", "USER-R").unwrap();
        // 先写入人设标记与关系值
        svc.patch_character(&a, &json!({"personality": {"relationKind": "FRIEND", "longDoc": "保留我"}})).unwrap();
        svc.turn(&a, "你好").await.unwrap();
        assert!(!svc.store.load_session(&a).unwrap().messages.is_empty());

        svc.reset(&a).await.unwrap();
        let session = svc.store.load_session(&a).unwrap();
        assert!(session.messages.is_empty() && session.summary.is_empty() && session.summary_cursor == 0);
        assert!(svc.store.load_mood_events(&a).unwrap().is_empty());
        let profile = svc.store.load_companion(&a).unwrap();
        assert_eq!(profile.personality.get("longDoc").and_then(|v| v.as_str()), Some("保留我"));
    }

    // ---- 角色定位/开关在角色 CRUD 中的默认兜底与裸字段白名单 ----

    /// 验证 create_character 给新角色补齐 6 个默认键，patch_character 裸字段白名单可改定位与开关。
    #[tokio::test]
    async fn character_crud_supports_persona_keys() {
        let (svc, _dir, _seen) = test_service_with_mock().await;
        svc.create_character("军师甲", json!({"moodEnabled": false}).as_object().cloned()).unwrap();
        let p = svc.store.load_companion("军师甲").unwrap().personality;
        assert_eq!(p["personaKind"], json!(""), "新角色未选角色类型，留待首次选择");
        assert_eq!(p["moodEnabled"], json!(false), "显式 false 不应被默认兜底覆盖");
        assert_eq!(p["relationEnabled"], json!(true));
        assert_eq!(p["advisorScene"], json!(""));
        assert_eq!(p["companionMode"], json!(true));
        assert_eq!(p["relationLocked"], json!(false));

        // 裸字段白名单写入 8 个新键；未知键不写入
        svc.patch_character("军师甲", &json!({
            "personaKind": "ADVISOR",
            "relationEnabled": false,
            "advisorScene": "回老板",
            "advisorTone": "稳妥",
            "advisorProfile": "简历要点",
            "companionMode": false,
            "unknownKey": "不写入",
        })).unwrap();
        let p = svc.store.load_companion("军师甲").unwrap().personality;
        assert_eq!(p["personaKind"], json!("ADVISOR"));
        assert_eq!(p["moodEnabled"], json!(false));
        assert_eq!(p["relationEnabled"], json!(false));
        assert_eq!(p["advisorScene"], json!("回老板"));
        assert_eq!(p["advisorTone"], json!("稳妥"));
        assert_eq!(p["advisorProfile"], json!("简历要点"));
        assert_eq!(p["companionMode"], json!(false));
        assert_eq!(p["relationLocked"], json!(false), "军师不应写入关系锁定");
        assert!(p.get("unknownKey").is_none());
        // 角色类型选定后不可二次修改，API PATCH 同样拒绝
        assert!(svc.patch_character("军师甲", &json!({"personaKind": "COMPANION"})).is_err());
        assert!(svc.patch_character("军师甲", &json!({"moodEnabled": true})).is_err());
        assert!(svc.patch_character("军师甲", &json!({"relationEnabled": true})).is_err());
        assert!(svc.patch_character("军师甲", &json!({"relationLocked": true})).is_err());
        // 陪伴模式与关系锁定白名单可写，但仅陪伴类型有效
        svc.create_character("陪伴乙", json!({"companionMode": false, "relationLocked": true}).as_object().cloned()).unwrap();
        let p = svc.store.load_companion("陪伴乙").unwrap().personality;
        assert_eq!(p["companionMode"], json!(false));
        assert_eq!(p["relationLocked"], json!(true));
        assert_eq!(svc.store.load_companion("军师甲").unwrap().personality["personaKind"], json!("ADVISOR"));
    }

    #[tokio::test]
    async fn display_config_patch_persists_and_broadcasts() {
        let (svc, _dir, _seen) = test_service_with_mock().await;
        let mut rx = svc.subscribe();
        let cfg = svc.patch_display(&json!({
            "strip_trailing_punctuation": false,
            "split_double_newline": false,
            "max_bubbles": 6,
            "image_resolution": "2k",
            "file_ext_whitelist": [".md", "html", "EXE"]
        })).unwrap();
        assert!(!cfg.strip_trailing_punctuation && !cfg.split_double_newline);
        assert_eq!(cfg.max_bubbles, 6);
        assert_eq!(cfg.image_resolution, "2K");
        assert_eq!(cfg.file_ext_whitelist, vec!["md".to_string(), "html".to_string(), "exe".to_string()]);
        assert!(matches!(rx.try_recv(), Ok(ServiceEvent::QqConfigChanged { .. })));
        // 落盘到 qq_config.json
        let saved = std::fs::read_to_string(svc.data_dir().join("qq_config.json")).unwrap();
        assert!(saved.contains("\"max_bubbles\": 6"));
        // 越界校验
        assert!(svc.patch_display(&json!({"max_bubbles": 0})).is_err());
        assert!(svc.patch_display(&json!({"image_resolution": "8k"})).is_err());
    }

    #[tokio::test]
    async fn abort_cancels_inflight_turn_without_persisting() {
        async fn slow_chat() -> Json<Value> {
            tokio::time::sleep(Duration::from_secs(5)).await;
            Json(json!({"choices":[{"message":{"role":"assistant","content":"太慢了"},"finish_reason":"stop"}]}))
        }
        let app = Router::new().route("/v1/chat/completions", post(slow_chat));
        let listener = tokio::net::TcpListener::bind("127.0.0.1:0").await.unwrap();
        let addr = listener.local_addr().unwrap();
        tokio::spawn(async move { let _ = axum::serve(listener, app).await; });

        let dir = tempfile::tempdir().unwrap();
        let mut cfg = Config::default();
        cfg.app.data_dir = dir.path().join("data").to_string_lossy().to_string();
        cfg.app.plugins_dir = dir.path().join("no-plugins").to_string_lossy().to_string();
        cfg.app.plugin_paths = vec![dir.path().join("no-plugins").to_string_lossy().to_string()];
        cfg.api.base_url = format!("http://{addr}/v1");
        cfg.api.api_key = "sk-test".into();
        cfg.api.stream = false;
        let svc = CompanionService::new(cfg).unwrap();
        svc.create_character("取消测试", None).unwrap();
        let mut rx = svc.subscribe();
        let svc2 = svc.clone();
        let task = tokio::spawn(async move { svc2.turn("取消测试", "你好").await });
        tokio::time::sleep(Duration::from_millis(150)).await;
        assert!(svc.abort("取消测试").await, "进行中的 turn 应被标记为忙碌");
        let res = tokio::time::timeout(Duration::from_secs(2), task).await.expect("取消应很快返回").unwrap();
        assert!(res.is_err());
        assert!(res.unwrap_err().downcast_ref::<CancelledError>().is_some());
        // 取消后不应落库
        assert!(svc.store.load_session("取消测试").unwrap().messages.is_empty());
        // 广播里有 CANCELLED 错误事件
        let mut saw_cancelled = false;
        while let Ok(ev) = rx.try_recv() {
            if let ServiceEvent::TurnError { code, .. } = ev {
                if code == "CANCELLED" { saw_cancelled = true; }
            }
        }
        assert!(saw_cancelled, "应广播 CANCELLED 错误事件");
    }

    #[tokio::test]
    async fn weixin_clone_uses_wxbot_and_optional_default_character() {
        let (svc, _dir, _seen) = test_service_with_mock().await;
        // 默认：克隆自 wxBot 模板，目录 wxBot@<hash8>，显示名保持模板的「糖糖」，meta.channel=weixin
        let a = svc.ensure_weixin_instance("bot-1", "wxid-user-a").unwrap();
        assert!(a.starts_with("wxBot@") && a.len() == "wxBot@".len() + 8);
        assert!(svc.store.char_dir("wxBot").join("profile.json").exists());
        assert_eq!(svc.store.load_companion(&a).unwrap().name, "糖糖");
        assert_eq!(svc.instance_meta(&a).unwrap()["channel"], "weixin");
        assert!(svc.store.load_session(&a).unwrap().messages.is_empty());
        // 同一用户多次调用稳定复用同一实例；不同用户不同实例
        assert_eq!(svc.ensure_weixin_instance("bot-1", "wxid-user-a").unwrap(), a);
        let b = svc.ensure_weixin_instance("bot-1", "wxid-user-b").unwrap();
        assert_ne!(a, b);
        // 本地角色列表隐藏 wxBot 模板与克隆；include_qq 可见且 channel=weixin
        assert!(svc.list_characters(false).unwrap().iter().all(|c| c["id"] != a.as_str() && c["id"] != "wxBot"));
        let all = svc.list_characters(true).unwrap();
        assert!(all.iter().any(|c| c["id"] == a && c["channel"] == "weixin"));
        assert!(all.iter().any(|c| c["id"] == "wxBot" && c["channel"] == "template"));
        // 保留名校验
        assert!(CompanionService::validate_character_name("wxBot").is_err());
        assert!(CompanionService::validate_character_name("wxBot@abc").is_err());

        // default_character：用已有本地角色的人设做克隆源（目录仍是 wxBot@hash）
        let dir = tempfile::tempdir().unwrap();
        let mut cfg = Config::default();
        cfg.app.data_dir = dir.path().join("data").to_string_lossy().to_string();
        cfg.app.plugins_dir = dir.path().join("no-plugins").to_string_lossy().to_string();
        cfg.app.plugin_paths = vec![dir.path().join("no-plugins").to_string_lossy().to_string()];
        cfg.api.api_key = "sk-test".into();
        let s0 = CompanionService::new(cfg.clone()).unwrap();
        s0.create_character("阿狸", Some(serde_json::from_value(json!({"longDoc":"狐狸"})).unwrap())).unwrap();
        drop(s0);
        cfg.weixin.default_character = "阿狸".into();
        let s1 = CompanionService::new(cfg.clone()).unwrap();
        let c = s1.ensure_weixin_instance("bot-1", "wxid-user-c").unwrap();
        assert!(c.starts_with("wxBot@"));
        let cp = s1.store.load_companion(&c).unwrap();
        assert_eq!(cp.name, "阿狸", "显示名取自默认角色");
        assert_eq!(cp.personality.get("longDoc").and_then(|v| v.as_str()), Some("狐狸"));
        // 复制后互不影响：改本地角色 / 新克隆拿新值，已有克隆不变
        s1.patch_character("阿狸", &json!({"personality": {"longDoc": "新狐狸"}})).unwrap();
        let d = s1.ensure_weixin_instance("bot-1", "wxid-user-d").unwrap();
        assert_eq!(s1.store.load_companion(&d).unwrap().personality.get("longDoc").and_then(|v| v.as_str()), Some("新狐狸"));
        assert_eq!(s1.store.load_companion(&c).unwrap().personality.get("longDoc").and_then(|v| v.as_str()), Some("狐狸"));
        // 配置了不存在的 default_character：回退 wxBot 模板
        cfg.weixin.default_character = "不存在的角色".into();
        let s2 = CompanionService::new(cfg).unwrap();
        let e = s2.ensure_weixin_instance("bot-1", "wxid-user-e").unwrap();
        assert_eq!(s2.store.load_companion(&e).unwrap().name, "糖糖");
    }

    #[tokio::test]
    async fn turn_input_sends_images_and_file_text_only_for_current_turn_and_records_attachments() {
        let (svc, _dir, seen) = test_service_with_mock().await;
        svc.create_character("看图测试", None).unwrap();
        // 模拟用户发来一张图（已由通道下载并落盘）
        let png = vec![0x89u8, b'P', b'N', b'G', 0x0D, 0x0A, 0x1A, 0x0A, 1, 2, 3];
        let saved = svc.store.save_user_images("看图测试", &[("png".into(), png)]).unwrap();
        assert_eq!(saved.len(), 1);
        let paths: Vec<String> = saved.iter().map(|p| p.to_string_lossy().to_string()).collect();

        let input = TurnInput {
            text: "这是什么？".into(),
            file_text: "【文件: note.txt（2 字）】\n你好\n【文件到此结束】".into(),
            images: vec!["data:image/png;base64,iVBORw0KGgo=".into()],
            image_paths: paths.clone(),
            stored_text: "这是什么？\n[图片]\n[文件] note.txt".into(),
            stored_texts: Vec::new(),
        };
        svc.turn_input("看图测试", input).await.unwrap();

        // 1) 发给模型的当前轮：content 为分段数组（text 含用户文字+文件正文，image_url 带 data URL）
        let req_messages = {
            let seen = seen.lock().unwrap();
            seen[0]["messages"].as_array().cloned().unwrap()
        };
        let last = req_messages.last().unwrap();
        let parts = last["content"].as_array().expect("带图当前轮 content 应为数组");
        let text_part = parts.iter().find(|p| p["type"] == "text").unwrap()["text"].as_str().unwrap().to_string();
        assert!(text_part.contains("这是什么？"), "{text_part}");
        assert!(text_part.contains("【文件: note.txt（2 字）】"), "{text_part}");
        assert!(text_part.contains("你好"), "{text_part}");
        let img_part = parts.iter().find(|p| p["type"] == "image_url").unwrap();
        assert_eq!(img_part["image_url"]["url"], "data:image/png;base64,iVBORw0KGgo=");

        // 2) 落库用户消息：正文为占位版（不含文件正文），attachments 记录图片落盘路径
        let session = svc.store.load_session("看图测试").unwrap();
        let stored_user = &session.messages[0];
        assert_eq!(stored_user["role"], "user");
        assert_eq!(stored_user["content"], "这是什么？\n[图片]\n[文件] note.txt");
        assert_eq!(stored_user["attachments"][0], paths[0]);
        assert!(stored_user.get("images").is_none(), "data URL 不应落进会话历史");

        // 3) 下一轮请求：历史里的上一轮只发占位文本（纯字符串），图片与文件正文不再重发
        svc.turn("看图测试", "继续").await.unwrap();
        let seen2 = seen.lock().unwrap();
        let msgs = seen2.last().unwrap()["messages"].as_array().unwrap();
        let hist_user = msgs.iter().find(|m| m["role"] == "user" && m["content"] == "这是什么？\n[图片]\n[文件] note.txt")
            .expect("历史里应能找到上一轮用户消息的占位文本");
        assert!(hist_user["content"].is_string(), "历史轮不应再带 image_url 分段");
        assert_eq!(msgs.iter().filter(|m| m["content"].as_array().map(|a| a.iter().any(|p| p["type"] == "image_url")).unwrap_or(false)).count(), 0, "第二轮请求不应再带任何图片（历史只留占位）");
    }

    /// 合并批处理的 stored_texts 会逐条落库为多条用户消息，助手只回一次。
    #[tokio::test]
    async fn batched_turn_persists_each_user_message_and_one_reply() {
        let (svc, _dir, _seen) = test_service_with_mock().await;
        svc.create_character("连发测试", None).unwrap();
        let input = TurnInput {
            text: "可以\n把你当猪脚饭卖了".into(),
            stored_text: "可以\n把你当猪脚饭卖了".into(),
            stored_texts: vec!["可以".into(), "把你当猪脚饭卖了".into()],
            ..Default::default()
        };
        svc.turn_input("连发测试", input).await.unwrap();
        let session = svc.store.load_session("连发测试").unwrap();
        let users: Vec<&str> = session.messages.iter()
            .filter(|m| m.get("role").and_then(|r| r.as_str()) == Some("user"))
            .filter_map(|m| m.get("content").and_then(|c| c.as_str()))
            .collect();
        assert_eq!(users, vec!["可以", "把你当猪脚饭卖了"]);
        let assistants = session.messages.iter()
            .filter(|m| m.get("role").and_then(|r| r.as_str()) == Some("assistant")).count();
        assert_eq!(assistants, 2, "mock 回复拆成两个气泡，但只有一轮助手回复");
    }

    #[test]
    fn character_name_validation() {
        assert!(CompanionService::validate_character_name("小雪").is_ok());
        assert!(CompanionService::validate_character_name("").is_err());
        assert!(CompanionService::validate_character_name("a/b").is_err());
        assert!(CompanionService::validate_character_name("qqBot").is_err());
        assert!(CompanionService::validate_character_name("a@b").is_err());
        assert!(CompanionService::validate_character_name(&"长".repeat(33)).is_err());
    }
}
