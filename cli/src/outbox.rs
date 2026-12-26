//! 限流 / 风控时的持久化待发队列（QQ 与微信通道共用）。
//!
//! 依据 QQ 开放平台《API 调用指南》与 iLink 实测行为：
//! - **只暂存服务端限流 / 风控错误**，不暂存参数错误、鉴权失败、用户拒收、每日上限等永久错误；
//! - 队列分通道落盘到 `data_dir/outbox_qq.json` / `outbox_weixin.json`，进程重启后自动继续补发，不会因限流丢消息；
//! - 指数退避 + 随机抖动 + 最大尝试次数 / 最大存活时间，避免 QQ「无限重试」触发接口能力暂停；
//! - QQ 重试复用同一 `msg_id + msg_seq`（平台按该组合去重），被动回复受 60 分钟有效期约束；
//! - 微信 `ret=-2` 每回合 10 条上限、新入站消息刷新 `context_token` 才恢复；`ret=0` 无 `message_id`
//!   是下行静默丢弃，按更长冷却挂起，收到新入站消息时刷新 token 并立即尝试补发。

use anyhow::Result;
use serde::{Deserialize, Serialize};
use serde_json::Value;
use std::future::Future;
use std::path::PathBuf;
use std::sync::{Arc, Mutex as StdMutex};
use std::time::{Duration, SystemTime, UNIX_EPOCH};

// ---- 时间基准与错误分类 ----

/// Unix 时间戳（秒）；队列的入队、退避与过期判定统一以它为基准，便于落盘后跨重启比较。
pub fn now_secs() -> i64 {
    SystemTime::now().duration_since(UNIX_EPOCH).unwrap_or_default().as_secs() as i64
}

/// 发送失败分类：决定是暂存等风控过去，还是直接丢弃。
#[derive(Debug, Clone, PartialEq, Eq)]
pub enum FailureKind {
    /// 可等待后补发；`cooldown_secs` 是退避基数（秒）。
    RateLimited { cooldown_secs: u64, reason: &'static str },
    /// 不可重试：参数 / 鉴权 / 用户拒收 / 每日上限 / 内容拦截等。
    Permanent,
}

/// QQ 永久错误码：这些错误重试无意义且可能招致处罚。
const QQ_PERMANENT_CODES: &[&str] = &[
    "40034145", "40034146", // 单用户 / 单群每日主动消息 1000 条上限
    "40054013", "40034102", "40034035", // 用户拒收 / 关闭主动消息推送
    "40034105", // 群聊主动消息开关未开
    "40034111", "40034022", // 主动消息推送时间限制
    "40054002", "40054008", // 机器人被禁言 / 群禁言
    "40054017", // 消息内容被拦截
    "40034036", // 回复的 msg_id 已过期
    "40034128", "40034129", // 被动回复时间 / 次数超限
    "40034136", "40054005", // 重复消息 / 消息去重
    "40054003", "40054004", "40054016", // 非群成员 / 无好友关系 / 机器人下线
    "401", "11254", // 认证失败 / 接口被封禁
];

/// QQ 频控 / 风控错误码（可等待后补发）。
const QQ_RATE_CODES: &[&str] = &[
    "20028", "40034100", "40034130", "40034131", "40034133", "40034140",
];

/// 分类 QQ 出站错误。先判永久错误，避免每日上限被误当成频控无限重试。
///
/// 永久错误（参数错 / 鉴权失败 / 用户拒收 / 每日上限 / 内容拦截等）重试不会成功，
/// 反复请求还可能触发平台「无限重试」处罚，因此一律不入队、直接丢弃。
pub fn classify_qq_error(err: &str) -> FailureKind {
    let s = err.to_lowercase();
    for code in QQ_PERMANENT_CODES {
        if s.contains(code) {
            return FailureKind::Permanent;
        }
    }
    for code in QQ_RATE_CODES {
        if s.contains(code) {
            return FailureKind::RateLimited { cooldown_secs: 30, reason: "qq频控" };
        }
    }
    // 5040xx 为 QQ 消息频率相关错误段。
    if s.contains("5040") {
        return FailureKind::RateLimited { cooldown_secs: 30, reason: "qq消息频率" };
    }
    if s.contains("http 429") || s.contains("too many requests") || s.contains("rate limit")
        || s.contains("限频") || s.contains("限流") || s.contains("频控") || s.contains("风控")
    {
        return FailureKind::RateLimited { cooldown_secs: 30, reason: "qq限流" };
    }
    FailureKind::Permanent
}

/// 分类微信 iLink 出站错误。
///
/// 实测：`ret=-2` 是每回合 10 条上限或坏 token（等 5 分钟仍拒，新入站刷新 token 才恢复）；
/// `ret=0` 但无 `message_id` 是下行静默丢弃（风控，数小时后可自恢复）；`ret=-14` 是鉴权失败。
pub fn classify_wx_error(err: &str) -> FailureKind {
    let s = err.to_lowercase();
    if s.contains("ret=-14") || s.contains("session timeout") || s.contains("http 401")
        || s.contains("http 403")
    {
        return FailureKind::Permanent;
    }
    if s.contains("无 message_id") || s.contains("静默丢弃") {
        return FailureKind::RateLimited { cooldown_secs: 600, reason: "wx下行静默丢弃" };
    }
    if s.contains("ret=-2") || s.contains("rate=true") || s.contains("prepare failed")
        || s.contains("http 429") || s.contains("too many requests") || s.contains("限流")
        || s.contains("风控")
    {
        return FailureKind::RateLimited { cooldown_secs: 60, reason: "wx频控" };
    }
    FailureKind::Permanent
}

/// 退避时间：指数增长 + 25% 以内抖动，上限 1 小时；`attempts` 从 0 起。
///
/// 抖动让多条同时被限流的消息错峰重试，避免恢复瞬间再次打满平台频控。
pub fn backoff_secs(base: u64, attempts: u32) -> u64 {
    let shift = attempts.min(5);
    let scaled = base.saturating_mul(1u64 << shift).min(3600);
    let jitter = (now_secs() as u64 ^ (attempts as u64).wrapping_mul(2654435761)) % (scaled / 4 + 1);
    scaled.saturating_add(jitter).min(3600)
}

// ---- 队列载荷与配置 ----

/// QQ 发送载荷（重试复用同一 `msg_id + msg_seq` 保证幂等）。
///
/// 被动回复的 `msg_id` / `event_id` 受 60 分钟有效期约束，入队时据此收紧 TTL；
/// `event_id` 与 `msg_id` 二选一用于指定回复引用。
#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct QqPayload {
    /// 通道作用域：`c2c` 或 `group`。
    pub scope: String,
    /// 目标 openid（私聊为用户、群聊为群）。
    pub target_id: String,
    /// 被动回复引用的入站 msg_id（可选）。
    pub msg_id: Option<String>,
    /// 互动事件引用的 event_id（可选，与 msg_id 互斥使用）。
    pub event_id: Option<String>,
    /// 发送序号；QQ 按 `msg_id + msg_seq` 去重，补发必须沿用原值。
    pub msg_seq: u32,
    pub kind: QqPayloadKind,
}

/// QQ 出站内容类型；图片 / 文件以本地路径持久化，避免把二进制塞进队列文件。
#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub enum QqPayloadKind {
    Text { content: String },
    Image { path: String },
    File { path: String, name: String },
}

/// 微信发送载荷（重试用最新 `context_token`）。
///
/// `context_token` 来自入站消息，iLink 需要新入站消息才会刷新该回合的发送额度与令牌。
#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub struct WxPayload {
    pub to_user_id: String,
    pub context_token: Option<String>,
    pub text: String,
}

/// 双通道载荷枚举；落盘时连同 `OutboxItem` 一起序列化。
#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
pub enum Payload {
    Qq(QqPayload),
    Wx(WxPayload),
}

impl Payload {
    /// 通道名（`qq` / `weixin`）。
    pub fn channel(&self) -> &'static str {
        match self { Payload::Qq(_) => "qq", Payload::Wx(_) => "weixin" }
    }

    /// 面向用户的消息摘要（管理台展示用，不含目标 ID / 文件路径等细节）。
    pub fn text_preview(&self) -> String {
        let text = match self {
            Payload::Qq(p) => match &p.kind {
                QqPayloadKind::Text { content } => content.as_str(),
                QqPayloadKind::Image { .. } => "[图片]",
                QqPayloadKind::File { name, .. } => name.as_str(),
            },
            Payload::Wx(p) => p.text.as_str(),
        };
        text.chars().take(60).collect()
    }
    /// 按通道选择对应的错误分类器。
    fn classify(&self, err: &str) -> FailureKind {
        match self {
            Payload::Qq(_) => classify_qq_error(err),
            Payload::Wx(_) => classify_wx_error(err),
        }
    }

    /// 同一条消息重复入队时的去重键：QQ 必须含 `msg_id + msg_seq`（幂等组合），微信按用户 + 正文。
    fn dedupe_key(&self) -> String {
        match self {
            Payload::Qq(p) => {
                let kind = match &p.kind {
                    QqPayloadKind::Text { content } => format!("t:{content}"),
                    QqPayloadKind::Image { path } => format!("i:{path}"),
                    QqPayloadKind::File { path, name } => format!("f:{path}:{name}"),
                };
                format!("qq|{}|{}|{}|{}|{}|{}", p.scope, p.target_id,
                    p.msg_id.as_deref().unwrap_or(""), p.event_id.as_deref().unwrap_or(""), p.msg_seq, kind)
            }
            Payload::Wx(p) => format!("wx|{}|{}", p.to_user_id, p.text),
        }
    }
}

/// 一条持久化的待补发消息。
#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct OutboxItem {
    /// 随机条目 id，管理台手动重试 / 清空时定位用。
    pub id: String,
    /// 首次入队时间（秒），容量满时按它淘汰最旧条目。
    pub created_at: i64,
    /// 下次允许补发的时间（秒）；手动重试与微信 token 刷新会把它拉回当前时间。
    pub next_try_at: i64,
    /// 已补发失败次数，达到 `max_attempts` 后丢弃。
    pub attempts: u32,
    /// 绝对过期时间（秒），避免风控数小时不解除时消息永久滞留。
    pub expire_at: i64,
    /// 最近一次失败原因摘要（截断保存，用于排障与管理台展示）。
    pub last_error: String,
    pub payload: Payload,
}

/// 队列配置（可选；不写时走默认值，老 config.toml 无需改动）。
#[derive(Debug, Clone, Deserialize)]
pub struct OutboxConfig {
    #[serde(default = "default_true")]
    pub enabled: bool,
    /// 补发轮询间隔（秒）。
    #[serde(default = "default_poll_secs")]
    pub poll_secs: u64,
    /// 单条消息最长存活时间（秒），默认 6 小时。
    #[serde(default = "default_max_age_secs")]
    pub max_age_secs: u64,
    /// 单条消息最多尝试次数，超限丢弃（防 QQ 无限重试处罚）。
    #[serde(default = "default_max_attempts")]
    pub max_attempts: u32,
    /// 队列容量上限，超出丢最旧的一条（防磁盘无限增长）。
    #[serde(default = "default_max_items")]
    pub max_items: usize,
}

fn default_true() -> bool { true }
fn default_poll_secs() -> u64 { 10 }
fn default_max_age_secs() -> u64 { 6 * 3600 }
fn default_max_attempts() -> u32 { 12 }
fn default_max_items() -> usize { 256 }

impl Default for OutboxConfig {
    fn default() -> Self {
        Self { enabled: true, poll_secs: 10, max_age_secs: 21600, max_attempts: 12, max_items: 256 }
    }
}

// ---- 队列存取与落盘 ----

/// 持久化补发队列。写操作先改内存再原子落盘（tmp + rename），失败不阻塞主流程。
///
/// 内存锁为 `std::sync::Mutex`，只在同步临界区内使用，绝不跨 `.await` 持有；
/// 落盘失败仅忽略，避免磁盘异常导致机器人主链路中断。
#[derive(Clone)]
pub struct Outbox {
    /// `None` 表示纯内存队列（单测）；`Some` 指向 `data_dir/outbox_qq.json` 或 `outbox_weixin.json`。
    path: Option<PathBuf>,
    cfg: OutboxConfig,
    items: Arc<StdMutex<Vec<OutboxItem>>>,
}

impl std::fmt::Debug for Outbox {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        f.debug_struct("Outbox").field("path", &self.path).field("cfg", &self.cfg).finish()
    }
}

impl Outbox {
    /// 纯内存版（单测）。
    pub fn memory(cfg: OutboxConfig) -> Self {
        Self { path: None, cfg, items: Arc::new(StdMutex::new(Vec::new())) }
    }

    /// 文件版：启动时读回上次未发完的消息。
    pub fn file(path: impl Into<PathBuf>, cfg: OutboxConfig) -> Self {
        let path = path.into();
        let items = std::fs::read_to_string(&path).ok()
            .and_then(|t| serde_json::from_str::<Vec<OutboxItem>>(&t).ok())
            .unwrap_or_default();
        let now = now_secs();
        let items: Vec<OutboxItem> = items.into_iter()
            .filter(|it| it.expire_at > now && it.attempts < cfg.max_attempts)
            .collect();
        let out = Self { path: Some(path), cfg, items: Arc::new(StdMutex::new(items)) };
        out.persist();
        out
    }

    /// 是否启用。
    pub fn enabled(&self) -> bool { self.cfg.enabled }

    /// 当前排队条数（可按通道过滤）。
    pub fn pending_count(&self, channel: Option<&str>) -> usize {
        crate::lock_or_recover(&self.items).iter()
            .filter(|it| channel.map(|c| it.payload.channel() == c).unwrap_or(true))
            .count()
    }

    /// 待发快照（本地 API / 排障用，不含密钥）。
    pub fn snapshot(&self) -> Vec<Value> {
        crate::lock_or_recover(&self.items).iter().map(|it| serde_json::json!({
            "id": it.id,
            "channel": it.payload.channel(),
            "attempts": it.attempts,
            "next_try_at": it.next_try_at,
            "expire_at": it.expire_at,
            "last_error": it.last_error,
        })).collect()
    }

    // ---- 管理台只读视图 ----

    /// 管理台用的待发快照：附带消息摘要（仍不含密钥 / 目标 ID / 文件路径）。
    pub fn snapshot_full(&self) -> Vec<Value> {
        crate::lock_or_recover(&self.items).iter().map(|it| serde_json::json!({
            "id": it.id,
            "channel": it.payload.channel(),
            "attempts": it.attempts,
            "next_try_at": it.next_try_at,
            "expire_at": it.expire_at,
            "last_error": it.last_error,
            "text": it.payload.text_preview(),
        })).collect()
    }

    /// 当前补发配置（管理台展示用）。
    pub fn config_json(&self) -> Value {
        serde_json::json!({
            "enabled": self.cfg.enabled,
            "poll_secs": self.cfg.poll_secs,
            "max_age_secs": self.cfg.max_age_secs,
            "max_attempts": self.cfg.max_attempts,
            "max_items": self.cfg.max_items,
        })
    }

    /// 手动触发全部待发条目立即重试，返回条目数。
    pub fn retry_all(&self) -> usize {
        let now = now_secs();
        let mut items = crate::lock_or_recover(&self.items);
        let n = items.len();
        for it in items.iter_mut() { it.next_try_at = now; }
        drop(items);
        if n > 0 { self.persist(); }
        n
    }

    /// 手动触发单条待发消息立即重试。
    pub fn retry_one(&self, id: &str) -> bool {
        let now = now_secs();
        let mut items = crate::lock_or_recover(&self.items);
        let Some(it) = items.iter_mut().find(|it| it.id == id) else { return false };
        it.next_try_at = now;
        drop(items);
        self.persist();
        true
    }

    /// 清空待发队列（用户主动放弃补发），返回清除条数。
    pub fn clear(&self) -> usize {
        let mut items = crate::lock_or_recover(&self.items);
        let n = items.len();
        if n > 0 { items.clear(); }
        drop(items);
        if n > 0 { self.persist(); }
        n
    }

    // ---- 入队、刷新与补发调度 ----

    /// 暂存一条限流 / 风控失败的消息；永久错误直接返回 false，不入队。
    ///
    /// 永久错误（参数错 / 鉴权失败 / 用户拒收 / 每日上限等）重试无意义且可能招致平台处罚；
    /// 这里只收可等待恢复的频控 / 风控错误，并按 `dedupe_key` 覆盖同消息的旧条目。
    pub fn enqueue(&self, payload: Payload, err: &str) -> bool {
        if !self.cfg.enabled { return false; }
        let FailureKind::RateLimited { cooldown_secs, .. } = payload.classify(err) else {
            return false;
        };
        let now = now_secs();
        let key = payload.dedupe_key();
        // QQ 被动回复 msg_id 有效期 60 分钟，带回复引用的条目不超过 55 分钟。
        let ttl = match &payload {
            Payload::Qq(p) if p.msg_id.is_some() || p.event_id.is_some() => (self.cfg.max_age_secs).min(3300),
            _ => self.cfg.max_age_secs,
        };
        let mut items = crate::lock_or_recover(&self.items);
        // 顺手清理过期条目，并去掉同一条消息的旧记录，避免重复补发。
        items.retain(|it| it.expire_at > now && it.dedupe_key() != key);
        // 容量满时淘汰最旧的一条，防止队列文件无限增长。
        while items.len() >= self.cfg.max_items {
            let oldest = items.iter().enumerate().min_by_key(|(_, it)| it.created_at).map(|(i, _)| i);
            let Some(idx) = oldest else { break };
            items.remove(idx);
        }
        let item = OutboxItem {
            id: format!("{:x}-{:x}", now, rand::random::<u64>()),
            created_at: now,
            next_try_at: now + backoff_secs(cooldown_secs, 0) as i64,
            attempts: 0,
            expire_at: now + ttl as i64,
            last_error: err.chars().take(240).collect(),
            payload,
        };
        items.push(item);
        drop(items);
        self.persist();
        true
    }

    /// 微信收到新入站消息时刷新该用户的 `context_token` 并立即允许补发。
    /// 实测 iLink 每回合 10 条上限由新入站消息重置，旧 token 光靠等待不会恢复。
    pub fn refresh_wx_token(&self, to_user_id: &str, token: Option<&str>) -> usize {
        let now = now_secs();
        let mut items = crate::lock_or_recover(&self.items);
        let mut n = 0;
        for it in items.iter_mut() {
            if let Payload::Wx(p) = &mut it.payload {
                if p.to_user_id == to_user_id {
                    if let Some(t) = token.filter(|t| !t.is_empty()) { p.context_token = Some(t.to_string()); }
                    it.next_try_at = now;
                    n += 1;
                }
            }
        }
        drop(items);
        if n > 0 { self.persist(); }
        n
    }

    /// 取出到期的条目逐个补发；`deliver` 返回 Ok 即从队列移除，失败按分类退避或丢弃。
    ///
    /// 返回 `(成功数, 仍待补发数)`；调用方提供的 `deliver` 是异步回调，这里先克隆到期条目
    /// 再释放锁，避免网络 I/O 期间阻塞入队 / 管理台查询。
    pub async fn flush_due<F, Fut>(&self, deliver: F) -> (usize, usize)
    where
        F: Fn(&OutboxItem) -> Fut,
        Fut: Future<Output = Result<()>>,
    {
        if !self.cfg.enabled { return (0, 0); }
        let now = now_secs();
        let due: Vec<OutboxItem> = {
            let mut items = crate::lock_or_recover(&self.items);
            let mut expired = 0;
            items.retain(|it| {
                if it.expire_at <= now || it.attempts >= self.cfg.max_attempts {
                    expired += 1;
                    false
                } else { true }
            });
            if expired > 0 { self.persist(); }
            items.iter().filter(|it| it.next_try_at <= now).cloned().collect()
        };
        let mut delivered = 0;
        for item in &due {
            match deliver(item).await {
                Ok(()) => {
                    self.complete(&item.id, true, "");
                    delivered += 1;
                    eprintln!("[outbox] 补发成功 channel={} id={}", item.payload.channel(), item.id);
                }
                Err(e) => {
                    let err = format!("{e:#}");
                    let drop_it = self.complete(&item.id, false, &err);
                    eprintln!("[outbox] 补发{} channel={} id={} attempts={} err={}",
                        if drop_it { "放弃" } else { "失败等待下次" }, item.payload.channel(), item.id,
                        item.attempts + 1, err.chars().take(200).collect::<String>());
                }
            }
        }
        (delivered, due.len() - delivered)
    }

    /// 处理一条补发结果，返回 true 表示条目已出队（成功 / 永久错误 / 超限 / 过期）。
    ///
    /// 仍需等待时按新的分类退避基数与已尝试次数重算 `next_try_at`，并刷新 `last_error`。
    fn complete(&self, id: &str, ok: bool, err: &str) -> bool {
        let now = now_secs();
        let mut items = crate::lock_or_recover(&self.items);
        let Some(pos) = items.iter().position(|it| it.id == id) else { return true };
        let drop_it = ok
            || items[pos].attempts + 1 >= self.cfg.max_attempts
            || items[pos].expire_at <= now
            || items[pos].payload.classify(err) == FailureKind::Permanent;
        if drop_it {
            items.remove(pos);
        } else {
            let base = match items[pos].payload.classify(err) {
                FailureKind::RateLimited { cooldown_secs, .. } => cooldown_secs,
                FailureKind::Permanent => 30,
            };
            items[pos].attempts += 1;
            items[pos].next_try_at = now + backoff_secs(base, items[pos].attempts) as i64;
            items[pos].last_error = err.chars().take(240).collect();
        }
        drop(items);
        self.persist();
        drop_it
    }

    /// 先写 `.json.tmp` 再 rename 覆盖，保证崩溃 / 掉电时不会留下半截 JSON 导致重启读回失败。
    fn persist(&self) {
        let Some(path) = &self.path else { return };
        let items = crate::lock_or_recover(&self.items);
        if let Some(parent) = path.parent() { let _ = std::fs::create_dir_all(parent); }
        let tmp = path.with_extension("json.tmp");
        if std::fs::write(&tmp, serde_json::to_string_pretty(&*items).unwrap_or_default()).is_ok() {
            let _ = std::fs::rename(&tmp, path);
        }
    }
}

impl OutboxItem {
    fn dedupe_key(&self) -> String { self.payload.dedupe_key() }
}

// ---- 后台补发调度 ----

/// 启动一个后台补发任务：定期 + 事件唤醒，直到 `cancel` 取消。
///
/// `notify` 用于新消息入队 / 手动重试 / 微信 token 刷新后的立即唤醒；
/// 没有待发条目时不做任何网络请求，仅等待下一次轮询或唤醒。
pub fn spawn_flusher<F, Fut>(
    outbox: Outbox,
    cancel: crate::cancel::CancelToken,
    notify: Arc<tokio::sync::Notify>,
    cfg: OutboxConfig,
    deliver: F,
) -> tokio::task::JoinHandle<()>
where
    F: Fn(OutboxItem) -> Fut + Send + Sync + 'static,
    Fut: Future<Output = Result<()>> + Send + 'static,
{
    tokio::spawn(async move {
        if !cfg.enabled { return; }
        let interval = Duration::from_secs(cfg.poll_secs.max(1));
        loop {
            tokio::select! {
                _ = cancel.cancelled() => break,
                _ = notify.notified() => {},
                _ = tokio::time::sleep(interval) => {},
            }
            if outbox.pending_count(None) == 0 { continue; }
            let _ = outbox.flush_due(|item| deliver(item.clone())).await;
        }
    })
}

// ---- 单测 ----

#[cfg(test)]
mod tests {
    use super::*;

    fn qq_text(seq: u32) -> Payload {
        Payload::Qq(QqPayload {
            scope: "c2c".into(), target_id: "U1".into(),
            msg_id: Some("M1".into()), event_id: None, msg_seq: seq,
            kind: QqPayloadKind::Text { content: "你好".into() },
        })
    }

    #[test]
    fn classify_errors_by_channel() {
        assert_eq!(classify_qq_error("QQ API POST /messages 失败：HTTP 429 {\"err_code\":40034100}"),
            FailureKind::RateLimited { cooldown_secs: 30, reason: "qq频控" });
        assert_eq!(classify_qq_error("HTTP 400 {\"err_code\":40034145}"), FailureKind::Permanent);
        assert_eq!(classify_qq_error("HTTP 400 {\"err_code\":40054013}"), FailureKind::Permanent);
        assert_eq!(classify_qq_error("HTTP 400 {\"err_code\":40034133}"),
            FailureKind::RateLimited { cooldown_secs: 30, reason: "qq频控" });
        assert_eq!(classify_wx_error("iLink sendmessage ret=-2 errmsg=prepare failed rate=true"),
            FailureKind::RateLimited { cooldown_secs: 60, reason: "wx频控" });
        assert_eq!(classify_wx_error("iLink sendmessage ret=0 无 message_id（下行静默丢弃）"),
            FailureKind::RateLimited { cooldown_secs: 600, reason: "wx下行静默丢弃" });
        assert_eq!(classify_wx_error("iLink sendmessage ret=-14 errmsg=session timeout"), FailureKind::Permanent);
    }

    #[test]
    fn enqueue_only_rate_limited_and_dedupe() {
        let outbox = Outbox::memory(OutboxConfig::default());
        assert!(!outbox.enqueue(qq_text(1), "HTTP 400 参数错误"));
        assert_eq!(outbox.pending_count(Some("qq")), 0);
        assert!(outbox.enqueue(qq_text(1), "HTTP 429 限流"));
        assert!(outbox.enqueue(qq_text(1), "HTTP 429 限流"));
        assert_eq!(outbox.pending_count(Some("qq")), 1, "同 msg_seq 的重复入队应去重");
        assert!(outbox.enqueue(qq_text(2), "HTTP 429 限流"));
        assert_eq!(outbox.pending_count(Some("qq")), 2);
    }

    #[test]
    fn persist_and_reload_across_restart() {
        let dir = std::env::temp_dir().join(format!("ai-reply-outbox-{}", rand::random::<u64>()));
        let path = dir.join("outbox.json");
        let cfg = OutboxConfig::default();
        {
            let ob = Outbox::file(&path, cfg.clone());
            assert!(ob.enqueue(qq_text(7), "HTTP 429 限流"));
        }
        let reloaded = Outbox::file(&path, cfg);
        assert_eq!(reloaded.pending_count(Some("qq")), 1, "重启后待补发消息应仍在");
        let _ = std::fs::remove_dir_all(dir);
    }

    #[test]
    fn wx_token_refresh_makes_item_due() {
        let ob = Outbox::memory(OutboxConfig::default());
        let p = Payload::Wx(WxPayload {
            to_user_id: "wx1@im.wechat".into(), context_token: Some("OLD".into()), text: "你好".into(),
        });
        assert!(ob.enqueue(p, "iLink sendmessage ret=-2 rate=true"));
        let item = ob.items.lock().unwrap()[0].clone();
        assert!(item.next_try_at > now_secs(), "限流后应退避等待");
        assert_eq!(ob.refresh_wx_token("wx1@im.wechat", Some("NEW")), 1);
        let refreshed = ob.items.lock().unwrap()[0].clone();
        assert!(refreshed.next_try_at <= now_secs());
        assert_eq!(match refreshed.payload { Payload::Wx(p) => p.context_token, _ => None }, Some("NEW".into()));
    }

    #[test]
    fn admin_snapshot_retry_and_clear() {
        let ob = Outbox::memory(OutboxConfig::default());
        assert!(ob.enqueue(qq_text(1), "HTTP 429 限流"));
        assert!(ob.enqueue(Payload::Wx(WxPayload {
            to_user_id: "wx1".into(), context_token: None, text: "记得吃饭".into(),
        }), "iLink sendmessage ret=-2 rate=true"));
        let snap = ob.snapshot_full();
        assert_eq!(snap.len(), 2);
        assert!(snap.iter().any(|it| it["text"] == "你好" && it["channel"] == "qq"));
        assert!(snap.iter().any(|it| it["text"] == "记得吃饭" && it["channel"] == "weixin"));
        // 手动重试：把退避时间拉回到期
        ob.items.lock().unwrap()[0].next_try_at = now_secs() + 3600;
        let id = snap[0]["id"].as_str().unwrap();
        assert!(ob.retry_one(id));
        assert!(ob.items.lock().unwrap()[0].next_try_at <= now_secs());
        assert_eq!(ob.retry_all(), 2);
        assert_eq!(ob.clear(), 2);
        assert_eq!(ob.pending_count(None), 0);
    }

    #[tokio::test]
    async fn flush_due_retries_and_completes() {
        use std::sync::atomic::{AtomicUsize, Ordering};
        let ob = Outbox::memory(OutboxConfig::default());
        assert!(ob.enqueue(qq_text(3), "HTTP 429 限流"));
        // 立即到期，第一次仍限流 → 条目保留并增加 attempts
        ob.items.lock().unwrap()[0].next_try_at = now_secs() - 1;
        let calls = Arc::new(AtomicUsize::new(0));
        let c1 = calls.clone();
        let (ok, retry) = ob.flush_due(|_| {
            let c = c1.clone();
            async move {
                c.fetch_add(1, Ordering::SeqCst);
                Err(anyhow::anyhow!("HTTP 429 限流"))
            }
        }).await;
        assert_eq!((ok, retry), (0, 1));
        assert_eq!(ob.items.lock().unwrap()[0].attempts, 1);

        ob.items.lock().unwrap()[0].next_try_at = now_secs() - 1;
        let c2 = calls.clone();
        let (ok, retry) = ob.flush_due(|_| {
            let c = c2.clone();
            async move {
                c.fetch_add(1, Ordering::SeqCst);
                Ok(())
            }
        }).await;
        assert_eq!((ok, retry), (1, 0));
        assert_eq!(ob.pending_count(None), 0);
        assert_eq!(calls.load(Ordering::SeqCst), 2);
    }
}
