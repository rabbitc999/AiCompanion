//! QQ 开放平台协议层（对照官方 `@tencent-connect/qqbot-nodejs` 源码逐模块移植的最小实现）。
//!
//! - [`TokenManager`]：`bots.qq.com/app/getAppAccessToken`，缓存 + 提前刷新 + 失效重取；
//! - [`QqApi`]：`api.sgroup.qq.com` 的文本 / 媒体上传 / 媒体消息 / 网关地址；
//! - [`InboundEvent`] + [`parse_dispatch`]：把 op 0 事件归一到统一结构；
//! - [`run_gateway`]：WebSocket 生命周期（HELLO / 心跳 / IDENTIFY / RESUME / 重连退避 / 终态关闭码）。

use crate::cancel::CancelToken;
use anyhow::{anyhow, Context, Result};
use base64::Engine as _;
use futures::{SinkExt, StreamExt};
use serde::{Deserialize, Serialize};
use serde_json::{json, Value};
use std::sync::{Arc, Mutex as StdMutex};
use std::time::{Duration, Instant};
use tokio::sync::{mpsc, Mutex as AsyncMutex};
use tokio_tungstenite::tungstenite::Message as WsMessage;

/// 跨重启的网关会话持久化：`session_id + last_seq` 落 `data_dir/qqbot_session.json`，
/// 重启后先 RESUME 补发断线期间的事件；会话失效（op 9 / 4006 / 4007）时清空。
#[derive(Clone)]
pub struct SessionStore {
    path: Option<std::path::PathBuf>,
    app_id: String,
    inner: Arc<StdMutex<Option<(String, String, u64)>>>, // (app_id, session_id, seq)
}

impl SessionStore {
    /// 纯内存版（测试 / 不落盘）。
    pub fn memory() -> Self { Self { path: None, app_id: String::new(), inner: Arc::new(StdMutex::new(None)) } }

    /// 文件版：按 app_id 隔离，启动时读取上次保存的会话。
    pub fn file(path: impl Into<std::path::PathBuf>, app_id: &str) -> Self {
        let path = path.into();
        let loaded = std::fs::read_to_string(&path).ok()
            .and_then(|t| serde_json::from_str::<Value>(&t).ok())
            .and_then(|v| {
                let id = v.get("app_id").and_then(|x| x.as_str()).unwrap_or("");
                if id != app_id { return None; }
                let sid = v.get("session_id").and_then(|x| x.as_str()).unwrap_or("").to_string();
                let seq = v.get("seq").and_then(|x| x.as_u64()).unwrap_or(0);
                if sid.is_empty() { None } else { Some((app_id.to_string(), sid, seq)) }
            });
        Self { path: Some(path), app_id: app_id.to_string(), inner: Arc::new(StdMutex::new(loaded)) }
    }

    /// 读取上次保存的 `(session_id, seq)`。
    pub fn load(&self) -> Option<(String, u64)> {
        self.inner.lock().ok().and_then(|g| g.as_ref().map(|(_, s, q)| (s.clone(), *q)))
    }

    /// 保存会话与当前 seq。
    pub fn save(&self, session_id: &str, seq: u64) {
        if let Ok(mut g) = self.inner.lock() {
            *g = Some((self.app_id.clone(), session_id.to_string(), seq));
        }
        self.persist();
    }

    /// 已有会话只更新 seq（事件流每来一条调用）。
    pub fn update_seq(&self, seq: u64) {
        if let Ok(mut g) = self.inner.lock() {
            if let Some((_, _, s)) = g.as_mut() { *s = seq; }
        }
        self.persist();
    }

    /// 清空会话（会话失效 / 重连 IDENTIFY）。
    pub fn clear(&self) {
        if let Ok(mut g) = self.inner.lock() { *g = None; }
        if let Some(p) = &self.path { let _ = std::fs::remove_file(p); }
    }

    fn persist(&self) {
        let Some(path) = &self.path else { return };
        let Some((app_id, sid, seq)) = self.inner.lock().ok().and_then(|g| g.clone()) else { return };
        if app_id.is_empty() || sid.is_empty() { return; }
        if let Some(parent) = path.parent() { let _ = std::fs::create_dir_all(parent); }
        let body = json!({ "app_id": app_id, "session_id": sid, "seq": seq });
        let tmp = path.with_extension("json.tmp");
        if std::fs::write(&tmp, serde_json::to_string_pretty(&body).unwrap_or_default()).is_ok() {
            let _ = std::fs::rename(&tmp, path);
        }
    }
}

impl std::fmt::Debug for SessionStore {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        f.debug_struct("SessionStore").field("path", &self.path).finish()
    }
}

/// 群与 C2C 的 intents 位（不订阅频道 / 频道私信）。
pub const INTENTS_GROUP_AND_C2C: u64 = 1 << 25;
pub const INTENTS_INTERACTION: u64 = 1 << 26;
pub const DEFAULT_INTENTS: u64 = INTENTS_GROUP_AND_C2C | INTENTS_INTERACTION;

/// 重连退避（秒），对齐 SDK `RECONNECT_DELAYS`。
pub const RECONNECT_DELAYS: [u64; 6] = [1, 2, 5, 10, 30, 60];
/// WS 握手超时。
pub const HANDSHAKE_TIMEOUT: Duration = Duration::from_secs(30);

// ---------------- token ----------------

/// access_token 管理器：按 appId 缓存，提前刷新，并发 singleflight。
pub struct TokenManager {
    client: reqwest::Client,
    base_url: String,
    app_id: String,
    app_secret: String,
    cache: AsyncMutex<Option<(String, Instant)>>,
}

impl TokenManager {
    /// 构造：`base_url` 默认 `https://bots.qq.com`。
    pub fn new(app_id: impl Into<String>, app_secret: impl Into<String>, base_url: impl Into<String>) -> Self {
        let client = reqwest::Client::builder()
            .timeout(Duration::from_secs(15))
            .build()
            .unwrap_or_else(|_| reqwest::Client::new());
        Self {
            client,
            base_url: base_url.into().trim_end_matches('/').to_string(),
            app_id: app_id.into(),
            app_secret: app_secret.into(),
            cache: AsyncMutex::new(None),
        }
    }

    /// 取有效 token；缓存未过期直接返回，否则请求（持锁实现 singleflight）。
    pub async fn token(&self) -> Result<String> {
        let mut guard = self.cache.lock().await;
        if let Some((tok, expires_at)) = guard.as_ref() {
            if Instant::now() + Duration::from_secs(60) < *expires_at {
                return Ok(tok.clone());
            }
        }
        let (token, expires_in) = self.fetch().await?;
        let ttl = expires_in.max(120);
        // 提前到 80% 过期，或最多提前 5 分钟。
        let lead = (ttl / 5).min(300);
        let expires_at = Instant::now() + Duration::from_secs(ttl.saturating_sub(lead));
        *guard = Some((token.clone(), expires_at));
        Ok(token)
    }

    /// 让缓存失效（收到 4004 / 401 时调用）。
    pub async fn invalidate(&self) {
        *self.cache.lock().await = None;
    }

    async fn fetch(&self) -> Result<(String, u64)> {
        let url = format!("{}/app/getAppAccessToken", self.base_url);
        let resp = self.client.post(&url)
            .json(&json!({ "appId": self.app_id, "clientSecret": self.app_secret }))
            .send().await.context("请求 QQ access_token 失败")?;
        let status = resp.status();
        let text = resp.text().await.unwrap_or_default();
        if !status.is_success() {
            anyhow::bail!("获取 access_token 失败：HTTP {status}");
        }
        let v: Value = serde_json::from_str(&text).context("解析 access_token 响应失败")?;
        let token = v.get("access_token").and_then(|t| t.as_str()).unwrap_or("").to_string();
        if token.is_empty() {
            anyhow::bail!("access_token 响应缺少 access_token");
        }
        let expires_in = match v.get("expires_in") {
            Some(Value::Number(n)) => n.as_u64().unwrap_or(7200),
            Some(Value::String(s)) => s.trim().parse().unwrap_or(7200),
            _ => 7200,
        };
        Ok((token, expires_in))
    }
}

// ---------------- 入站事件 ----------------

/// 会话类型。
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize)]
#[serde(rename_all = "lowercase")]
pub enum ScopeKind { C2c, Group }

impl ScopeKind {
    pub fn as_str(&self) -> &'static str { match self { ScopeKind::C2c => "c2c", ScopeKind::Group => "group" } }
    pub fn from_scope(scope: &str) -> Self { if scope == "group" { ScopeKind::Group } else { ScopeKind::C2c } }
}

/// 入站附件。
#[derive(Debug, Clone, Serialize, Deserialize, Default)]
pub struct InboundAttachment {
    #[serde(default)]
    pub content_type: String,
    #[serde(default)]
    pub url: String,
    #[serde(default)]
    pub filename: Option<String>,
    #[serde(default)]
    pub size: Option<u64>,
    #[serde(default)]
    pub asr_refer_text: Option<String>,
}

/// 归一化后的 QQ 入站消息。
#[derive(Debug, Clone, Serialize)]
pub struct InboundEvent {
    pub kind: ScopeKind,
    pub app_id: String,
    /// 发送者：私聊为 user_openid，群聊为 member_openid。
    pub sender_id: String,
    pub sender_name: Option<String>,
    /// 会话对端：私聊为 user_openid，群聊为 group_openid。
    pub peer_id: String,
    pub message_id: String,
    pub content: String,
    pub attachments: Vec<InboundAttachment>,
    pub timestamp: String,
    pub seq: Option<u64>,
    pub mention_me: bool,
    pub mention_all: bool,
    pub raw: Value,
}

/// 解析 op 0 事件。返回 `None` 表示此事件类型不处理。
/// 只看 `C2C_MESSAGE_CREATE`、`GROUP_AT_MESSAGE_CREATE`、`GROUP_MESSAGE_CREATE`。
/// `seq` 由调用方从 payload 的 `s` 传入。
pub fn parse_dispatch(app_id: &str, event_type: &str, data: &Value, seq: Option<u64>) -> Option<InboundEvent> {
    match event_type {
        "C2C_MESSAGE_CREATE" => {
            let sender_id = data.pointer("/author/user_openid").and_then(|v| v.as_str())?.to_string();
            let content = data.get("content").and_then(|v| v.as_str()).unwrap_or("").trim().to_string();
            let message_id = data.get("id").and_then(|v| v.as_str()).unwrap_or("").to_string();
            let attachments = parse_attachments(data.get("attachments"));
            Some(InboundEvent {
                kind: ScopeKind::C2c,
                app_id: app_id.to_string(),
                sender_id: sender_id.clone(),
                sender_name: data.pointer("/author/username").and_then(|v| v.as_str()).map(|s| s.to_string()),
                peer_id: sender_id,
                message_id,
                content,
                attachments,
                timestamp: data.get("timestamp").and_then(|v| v.as_str()).unwrap_or("").to_string(),
                seq,
                mention_me: true,
                mention_all: false,
                raw: data.clone(),
            })
        }
        "GROUP_AT_MESSAGE_CREATE" | "GROUP_MESSAGE_CREATE" => {
            let sender_id = data.pointer("/author/member_openid").and_then(|v| v.as_str())?.to_string();
            let group_openid = data.get("group_openid").and_then(|v| v.as_str())?.to_string();
            let content = data.get("content").and_then(|v| v.as_str()).unwrap_or("").trim().to_string();
            let message_id = data.get("id").and_then(|v| v.as_str()).unwrap_or("").to_string();
            let attachments = parse_attachments(data.get("attachments"));
            let mut mention_me = event_type == "GROUP_AT_MESSAGE_CREATE";
            let mut mention_all = false;
            if let Some(arr) = data.get("mentions").and_then(|v| v.as_array()) {
                for m in arr {
                    if m.get("is_you").and_then(|v| v.as_bool()).unwrap_or(false) { mention_me = true; }
                    if m.get("scope").and_then(|v| v.as_str()) == Some("all") { mention_all = true; }
                }
            }
            Some(InboundEvent {
                kind: ScopeKind::Group,
                app_id: app_id.to_string(),
                sender_id,
                sender_name: data.pointer("/author/username").and_then(|v| v.as_str()).map(|s| s.to_string()),
                peer_id: group_openid,
                message_id,
                content,
                attachments,
                timestamp: data.get("timestamp").and_then(|v| v.as_str()).unwrap_or("").to_string(),
                seq,
                mention_me,
                mention_all,
                raw: data.clone(),
            })
        }
        _ => None,
    }
}

fn parse_attachments(v: Option<&Value>) -> Vec<InboundAttachment> {
    let Some(arr) = v.and_then(|x| x.as_array()) else { return Vec::new() };
    arr.iter().filter_map(|a| serde_json::from_value::<InboundAttachment>(a.clone()).ok()).collect()
}

// ---------------- REST API ----------------

/// 回复引用方式：被动回复的 `msg_id` 或互动事件的 `event_id`。
#[derive(Debug, Clone, Default)]
pub struct ReplyRef {
    pub msg_id: Option<String>,
    pub event_id: Option<String>,
}

/// QQ 开放平台 REST 客户端。
pub struct QqApi {
    pub client: reqwest::Client,
    pub base_url: String,
    pub app_id: String,
    pub tokens: Arc<TokenManager>,
    pub markdown_support: bool,
}

impl QqApi {
    /// 构造 REST 客户端。
    pub fn new(app_id: impl Into<String>, base_url: impl Into<String>, tokens: Arc<TokenManager>, markdown_support: bool) -> Self {
        let client = reqwest::Client::builder()
            .timeout(Duration::from_secs(30))
            .build()
            .unwrap_or_else(|_| reqwest::Client::new());
        Self {
            client,
            base_url: base_url.into().trim_end_matches('/').to_string(),
            app_id: app_id.into(),
            tokens,
            markdown_support,
        }
    }

    /// 消息 / 文件路径：`/v2/users/{openid}/...` 或 `/v2/groups/{group_openid}/...`。
    pub fn target_path(scope: ScopeKind, target_id: &str, suffix: &str) -> String {
        match scope {
            ScopeKind::C2c => format!("/v2/users/{target_id}/{suffix}"),
            ScopeKind::Group => format!("/v2/groups/{target_id}/{suffix}"),
        }
    }

    async fn request(&self, method: reqwest::Method, path: &str, body: Option<&Value>) -> Result<Value> {
        for attempt in 0..2 {
            let token = self.tokens.token().await?;
            let url = format!("{}{}", self.base_url, path);
            let mut req = self.client.request(method.clone(), &url)
                .header("Authorization", format!("QQBot {token}"));
            if let Some(b) = body { req = req.json(b); }
            let resp = req.send().await.context("请求 QQ API 失败")?;
            let status = resp.status();
            if status.as_u16() == 401 && attempt == 0 {
                self.tokens.invalidate().await;
                continue;
            }
            let text = resp.text().await.unwrap_or_default();
            if !status.is_success() {
                let snippet = if text.len() > 300 { &text[..300] } else { &text };
                anyhow::bail!("QQ API {method} {path} 失败：HTTP {status} {snippet}");
            }
            if text.trim().is_empty() { return Ok(Value::Null); }
            return Ok(serde_json::from_str(&text).unwrap_or(Value::Null));
        }
        anyhow::bail!("QQ API 认证失败（401）")
    }

    /// 取 WebSocket 网关地址。
    pub async fn gateway_url(&self) -> Result<String> {
        let data = self.request(reqwest::Method::GET, "/gateway", None).await?;
        data.get("url").and_then(|u| u.as_str()).map(|s| s.to_string())
            .ok_or_else(|| anyhow!("网关响应缺少 url"))
    }

    /// 发文本 / markdown 消息。`msg_seq` 在同一 `msg_id` 下递增（防重）。
    pub async fn send_text(
        &self,
        scope: ScopeKind,
        target_id: &str,
        content: &str,
        reply: &ReplyRef,
        msg_seq: u32,
    ) -> Result<Value> {
        let mut body = if self.markdown_support {
            json!({ "markdown": { "content": content }, "msg_type": 2, "msg_seq": msg_seq })
        } else {
            json!({ "content": content, "msg_type": 0, "msg_seq": msg_seq })
        };
        if let Some(id) = &reply.msg_id { body["msg_id"] = json!(id); }
        if let Some(id) = &reply.event_id { body["event_id"] = json!(id); }
        self.request(reqwest::Method::POST, &Self::target_path(scope, target_id, "messages"), Some(&body)).await
    }

    /// 上传媒体（小文件 base64）。`file_type`：1 图片 / 2 视频 / 3 语音 / 4 文件。
    pub async fn upload_media(
        &self,
        scope: ScopeKind,
        target_id: &str,
        file_type: u32,
        bytes: &[u8],
        file_name: Option<&str>,
    ) -> Result<String> {
        if bytes.len() > 20 * 1024 * 1024 {
            anyhow::bail!("文件超过 QQ 单次上传上限 20MB");
        }
        let data = base64::engine::general_purpose::STANDARD.encode(bytes);
        let mut body = json!({ "file_type": file_type, "srv_send_msg": false, "file_data": data });
        if let Some(name) = file_name { body["file_name"] = json!(name); }
        let resp = self.request(reqwest::Method::POST, &Self::target_path(scope, target_id, "files"), Some(&body)).await?;
        resp.get("file_info").and_then(|v| v.as_str()).map(|s| s.to_string())
            .ok_or_else(|| anyhow!("上传响应缺少 file_info"))
    }

    /// 发媒体消息（先上传拿 `file_info`，再 `msg_type: 7`）。
    pub async fn send_media_message(
        &self,
        scope: ScopeKind,
        target_id: &str,
        file_info: &str,
        reply: &ReplyRef,
        msg_seq: u32,
    ) -> Result<Value> {
        let mut body = json!({
            "msg_type": 7,
            "media": { "file_info": file_info },
            "msg_seq": msg_seq,
        });
        if let Some(id) = &reply.msg_id { body["msg_id"] = json!(id); }
        if let Some(id) = &reply.event_id { body["event_id"] = json!(id); }
        self.request(reqwest::Method::POST, &Self::target_path(scope, target_id, "messages"), Some(&body)).await
    }

    /// C2C 流式消息（`/v2/users/{openid}/stream_messages`）：
    /// `input_mode=replace`，`content_raw` 必须是截至当前的全文；`input_state` 1=生成中、10=DONE。
    /// 同一流会话共享 `msg_seq`，`index` 从 0 递增；首帧响应里的 `id` 作为后续 `stream_msg_id`。
    pub async fn send_c2c_stream(
        &self,
        openid: &str,
        msg_id: &str,
        msg_seq: u32,
        index: u32,
        input_state: u32,
        content: &str,
        stream_msg_id: Option<&str>,
    ) -> Result<Value> {
        let mut body = json!({
            "input_mode": "replace",
            "input_state": input_state,
            "content_type": "markdown",
            "content_raw": content,
            "event_id": msg_id,
            "msg_id": msg_id,
            "msg_seq": msg_seq,
            "index": index,
        });
        if let Some(id) = stream_msg_id { body["stream_msg_id"] = json!(id); }
        self.request(reqwest::Method::POST, &format!("/v2/users/{openid}/stream_messages"), Some(&body)).await
    }

    /// 发送 C2C「输入中」状态（`msg_type=6` / `input_notify`）：
    /// 模型思考期间先让对方看到输入指示，不产生正文文本，也不会破坏流式 replace 模式的前缀一致规则。
    /// `seconds` 为状态持续时间，最长 60 秒。
    pub async fn send_input_notify(
        &self,
        openid: &str,
        msg_id: &str,
        msg_seq: u32,
        seconds: u32,
    ) -> Result<Value> {
        let body = json!({
            "msg_type": 6,
            "input_notify": { "input_type": 1, "input_second": seconds.clamp(1, 60) },
            "msg_id": msg_id,
            "msg_seq": msg_seq,
        });
        self.request(reqwest::Method::POST, &format!("/v2/users/{openid}/messages"), Some(&body)).await
    }

    /// 上传并发图片。
    pub async fn send_image(&self, scope: ScopeKind, target_id: &str, bytes: &[u8], reply: &ReplyRef, msg_seq: u32) -> Result<Value> {
        let file_info = self.upload_media(scope, target_id, 1, bytes, None).await?;
        self.send_media_message(scope, target_id, &file_info, reply, msg_seq).await
    }

    /// 上传并发文件。
    pub async fn send_file(&self, scope: ScopeKind, target_id: &str, bytes: &[u8], file_name: &str, reply: &ReplyRef, msg_seq: u32) -> Result<Value> {
        let file_info = self.upload_media(scope, target_id, 4, bytes, Some(file_name)).await?;
        self.send_media_message(scope, target_id, &file_info, reply, msg_seq).await
    }
}

// ---------------- 网关 ----------------

/// 网关向上层投递的事件。
#[derive(Debug)]
pub enum GatewayEvent {
    Ready,
    Resumed,
    Message(InboundEvent),
    Other(String, Value),
    Disconnected { code: u16, reason: String, fatal: bool },
}

/// 网关运行参数。
pub struct GatewayOptions {
    pub app_id: String,
    /// 测试用：直接指定 WS 地址，跳过 `/gateway` HTTP 请求。
    pub gateway_url_override: Option<String>,
    pub tokens: Arc<TokenManager>,
    pub api_base: String,
    pub intents: u64,
    pub tx: mpsc::UnboundedSender<GatewayEvent>,
    pub cancel: CancelToken,
    /// 跨重启 RESUME 的会话持久化；纯内存用 [`SessionStore::memory`]。
    pub session_store: SessionStore,
}

/// 终态关闭码：不重连，直接退出并报错。
pub fn is_fatal_close(code: u16) -> bool {
    matches!(code, 4004 | 4006 | 4007 | 4008 | 4009 | 4914 | 4915)
}

/// 构造 IDENTIFY payload（op 2）。
pub fn build_identify(token: &str, intents: u64) -> Value {
    json!({
        "op": 2,
        "d": { "token": format!("QQBot {token}"), "intents": intents, "shard": [0, 1] }
    })
}

/// 构造 RESUME payload（op 6）。
pub fn build_resume(token: &str, session_id: &str, seq: u64) -> Value {
    json!({
        "op": 6,
        "d": { "token": format!("QQBot {token}"), "session_id": session_id, "seq": seq }
    })
}

/// 运行网关主循环，直到 `cancel` 触发或遇到终态关闭码。
pub async fn run_gateway(opts: GatewayOptions) -> Result<()> {
    let http = reqwest::Client::builder().timeout(Duration::from_secs(20)).build().unwrap_or_else(|_| reqwest::Client::new());
    let mut session_id: Option<String> = None;
    let mut last_seq: u64 = 0;
    if let Some((sid, seq)) = opts.session_store.load() {
        session_id = Some(sid);
        last_seq = seq;
    }
    let mut failures = 0usize;
    let mut quick_disconnects = 0usize;

    loop {
        if opts.cancel.is_cancelled() { return Ok(()); }
        let started = Instant::now();
        let outcome = connect_once(&http, &opts, &mut session_id, &mut last_seq).await;
        let was_error = outcome.is_err();
        match outcome {
            Ok(ConnEnd::Cancelled) => return Ok(()),
            Ok(ConnEnd::Reconnect { invalid_session }) => {
                failures = 0;
                if invalid_session {
                    session_id = None;
                    last_seq = 0;
                    opts.session_store.clear();
                }
                if started.elapsed() < Duration::from_secs(5) { quick_disconnects += 1; } else { quick_disconnects = 0; }
                if quick_disconnects >= 3 {
                    let delay = Duration::from_secs(30);
                    tokio::select! { _ = opts.cancel.cancelled() => return Ok(()), _ = tokio::time::sleep(delay) => {} }
                    quick_disconnects = 0;
                }
            }
            Ok(ConnEnd::Fatal { code, reason }) => {
                let _ = opts.tx.send(GatewayEvent::Disconnected { code, reason: reason.clone(), fatal: true });
                anyhow::bail!("QQ 网关关闭码 {code}：{reason}");
            }
            Err(e) => {
                let msg = format!("{e:#}");
                let _ = opts.tx.send(GatewayEvent::Disconnected { code: 0, reason: msg.clone(), fatal: false });
                if msg.contains("401") || msg.contains("40001") || msg.contains("凭证") {
                    anyhow::bail!(msg);
                }
                failures += 1;
            }
        }
        let idx = failures.saturating_sub(1).min(RECONNECT_DELAYS.len() - 1);
        let mut delay = Duration::from_secs(RECONNECT_DELAYS[idx]);
        if !was_error { delay = Duration::from_millis(300); }
        if quick_disconnects >= 3 { delay = Duration::from_secs(30); }
        tokio::select! {
            _ = opts.cancel.cancelled() => return Ok(()),
            _ = tokio::time::sleep(delay) => {}
        }
    }
}

enum ConnEnd {
    Cancelled,
    Reconnect { invalid_session: bool },
    Fatal { code: u16, reason: String },
}

async fn connect_once(
    http: &reqwest::Client,
    opts: &GatewayOptions,
    session_id: &mut Option<String>,
    last_seq: &mut u64,
) -> Result<ConnEnd> {
    let token = opts.tokens.token().await?;
    let url = if let Some(u) = &opts.gateway_url_override {
        u.clone()
    } else {
        let resp = http.get(format!("{}/gateway", opts.api_base.trim_end_matches('/')))
            .header("Authorization", format!("QQBot {token}"))
            .send().await.context("请求网关地址失败")?;
        let status = resp.status();
        let v: Value = resp.json().await.context("解析网关地址响应失败")?;
        if !status.is_success() {
            anyhow::bail!("网关地址请求失败：HTTP {status}");
        }
        v.get("url").and_then(|u| u.as_str()).ok_or_else(|| anyhow!("网关响应缺少 url"))?.to_string()
    };

    let connect_fut = tokio_tungstenite::connect_async(&url);
    let (mut ws, _resp) = tokio::select! {
        _ = opts.cancel.cancelled() => return Ok(ConnEnd::Cancelled),
        r = tokio::time::timeout(HANDSHAKE_TIMEOUT, connect_fut) => {
            match r {
                Err(_) => anyhow::bail!("连接 QQ 网关超时"),
                Ok(Err(e)) => anyhow::bail!("连接 QQ 网关失败：{e}"),
                Ok(Ok(pair)) => pair,
            }
        }
    };

    let mut hb_tick: Option<tokio::time::Interval> = None;
    let mut awaiting_ack = false;
    let mut identified = false;

    loop {
        tokio::select! {
            _ = opts.cancel.cancelled() => {
                let _ = ws.close(None).await;
                return Ok(ConnEnd::Cancelled);
            }
            _ = async {
                match hb_tick.as_mut() {
                    Some(t) => { t.tick().await; }
                    None => std::future::pending::<()>().await,
                }
            } => {
                if identified {
                    if awaiting_ack {
                        // 上一次心跳没等到 ACK：僵尸连接，强制重连。
                        anyhow::bail!("QQ 网关心跳超时（未收到 ACK）");
                    }
                    let payload = json!({ "op": 1, "d": if *last_seq > 0 { json!(*last_seq) } else { Value::Null } });
                    ws.send(WsMessage::Text(payload.to_string())).await.context("发送心跳失败")?;
                    awaiting_ack = true;
                }
            }
            incoming = ws.next() => {
                let Some(msg) = incoming else {
                    anyhow::bail!("QQ 网关连接断开");
                };
                let msg = msg.context("读取网关消息失败")?;
                match msg {
                    WsMessage::Text(text) => {
                        let Ok(payload) = serde_json::from_str::<Value>(&text) else { continue };
                        let op = payload.get("op").and_then(|v| v.as_i64()).unwrap_or(-1);
                        match op {
                            10 => {
                                // HELLO：拿到心跳间隔，然后 IDENTIFY 或 RESUME。
                                let ms = payload.pointer("/d/heartbeat_interval").and_then(|v| v.as_u64()).unwrap_or(30000).max(3000);
                                let mut interval = tokio::time::interval(Duration::from_millis(ms));
                                interval.set_missed_tick_behavior(tokio::time::MissedTickBehavior::Delay);
                                interval.tick().await; // 立即消耗第一次
                                hb_tick = Some(interval);
                                let token = opts.tokens.token().await?;
                                let send = if identified {
                                    None
                                } else if let Some(sid) = session_id.clone() {
                                    Some(build_resume(&token, &sid, *last_seq).to_string())
                                } else {
                                    Some(build_identify(&token, opts.intents).to_string())
                                };
                                if let Some(s) = send {
                                    ws.send(WsMessage::Text(s)).await.context("发送 IDENTIFY/RESUME 失败")?;
                                    identified = true;
                                }
                            }
                            11 => { awaiting_ack = false; }
                            1 => {
                                // 服务端要求立即心跳。
                                let payload = json!({ "op": 1, "d": if *last_seq > 0 { json!(*last_seq) } else { Value::Null } });
                                ws.send(WsMessage::Text(payload.to_string())).await?;
                                awaiting_ack = true;
                            }
                            7 => {
                                let _ = ws.close(None).await;
                                return Ok(ConnEnd::Reconnect { invalid_session: false });
                            }
                            9 => {
                                let _ = ws.close(None).await;
                                return Ok(ConnEnd::Reconnect { invalid_session: true });
                            }
                            0 => {
                                if let Some(s) = payload.get("s").and_then(|v| v.as_u64()) {
                                    *last_seq = s;
                                    opts.session_store.update_seq(s);
                                }
                                let t = payload.get("t").and_then(|v| v.as_str()).unwrap_or("");
                                let d = payload.get("d").cloned().unwrap_or(Value::Null);
                                match t {
                                    "READY" => {
                                        if let Some(sid) = d.get("session_id").and_then(|v| v.as_str()) {
                                            *session_id = Some(sid.to_string());
                                            opts.session_store.save(sid, *last_seq);
                                        }
                                        let _ = opts.tx.send(GatewayEvent::Ready);
                                    }
                                    "RESUMED" => { let _ = opts.tx.send(GatewayEvent::Resumed); }
                                    "C2C_MESSAGE_CREATE" | "GROUP_AT_MESSAGE_CREATE" | "GROUP_MESSAGE_CREATE" => {
                                        if let Some(ev) = parse_dispatch(&opts.app_id, t, &d, Some(*last_seq)) {
                                            let _ = opts.tx.send(GatewayEvent::Message(ev));
                                        }
                                    }
                                    other => { let _ = opts.tx.send(GatewayEvent::Other(other.to_string(), d)); }
                                }
                            }
                            _ => {}
                        }
                    }
                    WsMessage::Close(frame) => {
                        let code = frame.as_ref().map(|f| u16::from(f.code)).unwrap_or(1000);
                        let reason = frame.as_ref().map(|f| f.reason.to_string()).unwrap_or_default();
                        let _ = opts.tx.send(GatewayEvent::Disconnected { code, reason: reason.clone(), fatal: is_fatal_close(code) });
                        if is_fatal_close(code) {
                            return Ok(ConnEnd::Fatal { code, reason });
                        }
                        return Ok(ConnEnd::Reconnect { invalid_session: code == 4006 || code == 4007 });
                    }
                    WsMessage::Ping(p) => { let _ = ws.send(WsMessage::Pong(p)).await; }
                    _ => {}
                }
            }
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn fatal_close_codes() {
        for c in [4004u16, 4006, 4007, 4008, 4009, 4914, 4915] {
            assert!(is_fatal_close(c), "{c} 应为终态关闭码");
        }
        assert!(!is_fatal_close(1000));
        assert!(!is_fatal_close(1001));
    }

    #[test]
    fn identify_and_resume_payload_shape() {
        let v = build_identify("tok", DEFAULT_INTENTS);
        assert_eq!(v["op"], 2);
        assert_eq!(v["d"]["token"], "QQBot tok");
        assert_eq!(v["d"]["intents"], DEFAULT_INTENTS);
        let r = build_resume("tok", "sid-1", 42);
        assert_eq!(r["op"], 6);
        assert_eq!(r["d"]["session_id"], "sid-1");
        assert_eq!(r["d"]["seq"], 42);
    }

    #[test]
    fn parse_c2c_and_group_events() {
        let c2c = json!({
            "id": "m1", "content": " 你好 ", "timestamp": "2026-01-01T00:00:00Z",
            "author": { "user_openid": "USER1" },
            "attachments": [{ "content_type": "image/png", "url": "https://x/a", "filename": "a.png" }]
        });
        let ev = parse_dispatch("app1", "C2C_MESSAGE_CREATE", &c2c, Some(7)).unwrap();
        assert_eq!(ev.kind, ScopeKind::C2c);
        assert_eq!(ev.sender_id, "USER1");
        assert_eq!(ev.peer_id, "USER1");
        assert_eq!(ev.content, "你好");
        assert_eq!(ev.attachments.len(), 1);
        assert_eq!(ev.seq, Some(7));

        let group = json!({
            "id": "m2", "content": " hi ", "group_openid": "G1",
            "author": { "member_openid": "M1" }
        });
        let ev = parse_dispatch("app1", "GROUP_AT_MESSAGE_CREATE", &group, None).unwrap();
        assert_eq!(ev.kind, ScopeKind::Group);
        assert_eq!(ev.sender_id, "M1");
        assert_eq!(ev.peer_id, "G1");
        assert!(ev.mention_me);
        assert!(parse_dispatch("app1", "READY", &json!({}), None).is_none());
    }

    #[test]
    fn target_paths() {
        assert_eq!(QqApi::target_path(ScopeKind::C2c, "U1", "messages"), "/v2/users/U1/messages");
        assert_eq!(QqApi::target_path(ScopeKind::Group, "G1", "files"), "/v2/groups/G1/files");
    }

    struct MockState {
        got_identify: std::sync::atomic::AtomicBool,
        got_heartbeat: std::sync::atomic::AtomicBool,
    }

    async fn mock_ws(
        axum::extract::State(state): axum::extract::State<Arc<MockState>>,
        ws: axum::extract::ws::WebSocketUpgrade,
    ) -> axum::response::Response {
        ws.on_upgrade(move |socket| async move {
            let (mut sink, mut stream) = socket.split();
            let _ = sink.send(axum::extract::ws::Message::Text(
                json!({ "op": 10, "d": { "heartbeat_interval": 5000 } }).to_string(),
            )).await;
            while let Some(Ok(msg)) = stream.next().await {
                let Ok(text) = msg.into_text() else { continue };
                let Ok(v) = serde_json::from_str::<Value>(&text) else { continue };
                match v.get("op").and_then(|x| x.as_i64()) {
                    Some(2) => {
                        state.got_identify.store(true, std::sync::atomic::Ordering::SeqCst);
                        let _ = sink.send(axum::extract::ws::Message::Text(json!({
                            "op": 0, "s": 1, "t": "READY", "d": { "session_id": "sid-mock" }
                        }).to_string())).await;
                        let _ = sink.send(axum::extract::ws::Message::Text(json!({
                            "op": 0, "s": 2, "t": "C2C_MESSAGE_CREATE",
                            "d": { "id": "m1", "content": "hey", "author": { "user_openid": "U1" } }
                        }).to_string())).await;
                    }
                    Some(1) => {
                        state.got_heartbeat.store(true, std::sync::atomic::Ordering::SeqCst);
                        let _ = sink.send(axum::extract::ws::Message::Text(json!({ "op": 11 }).to_string())).await;
                    }
                    _ => {}
                }
            }
        })
    }

    /// mock 服务：/app/getAppAccessToken、/ws（HELLO → 等 IDENTIFY → READY → 一条 C2C）
    #[tokio::test]
    async fn gateway_handshake_heartbeat_and_dispatch() {
        use axum::routing::{get, post};
        use axum::Router;
        use std::sync::atomic::{AtomicBool, Ordering};

        let state = Arc::new(MockState {
            got_identify: AtomicBool::new(false),
            got_heartbeat: AtomicBool::new(false),
        });

        let app = Router::new()
            .route("/app/getAppAccessToken", post(|| async {
                axum::Json(json!({ "access_token": "tok-mock", "expires_in": 7200 }))
            }))
            .route("/ws", get(mock_ws))
            .with_state(state.clone());

        let listener = tokio::net::TcpListener::bind("127.0.0.1:0").await.unwrap();
        let addr = listener.local_addr().unwrap();
        tokio::spawn(async move { let _ = axum::serve(listener, app).await; });

        let tokens = Arc::new(TokenManager::new("app1", "secret", format!("http://{addr}")));
        let (tx, mut rx) = mpsc::unbounded_channel();
        let cancel = CancelToken::new();
        let opts = GatewayOptions {
            app_id: "app1".into(),
            gateway_url_override: Some(format!("ws://{addr}/ws")),
            tokens,
            api_base: format!("http://{addr}"),
            intents: DEFAULT_INTENTS,
            tx,
            cancel: cancel.clone(),
            session_store: SessionStore::memory(),
        };
        let task = tokio::spawn(async move { run_gateway(opts).await });
        // 等 READY + Message
        let mut got_ready = false;
        let mut got_msg = false;
        let deadline = tokio::time::Instant::now() + Duration::from_secs(5);
        while !(got_ready && got_msg) {
            let ev = tokio::time::timeout_at(deadline, rx.recv()).await.expect("超时没收到事件").unwrap();
            match ev {
                GatewayEvent::Ready => got_ready = true,
                GatewayEvent::Message(m) => { assert_eq!(m.content, "hey"); got_msg = true; }
                _ => {}
            }
        }
        assert!(state.got_identify.load(Ordering::SeqCst), "应发送 IDENTIFY");
        cancel.cancel();
        let _ = tokio::time::timeout(Duration::from_secs(3), task).await;
    }

    async fn mock_api_handler(
        axum::extract::State(seen): axum::extract::State<Arc<std::sync::Mutex<Vec<(String, Value)>>>>,
        axum::extract::Path((kind, target, suffix)): axum::extract::Path<(String, String, String)>,
        axum::Json(body): axum::Json<Value>,
    ) -> axum::Json<Value> {
        seen.lock().unwrap().push((format!("/v2/{kind}/{target}/{suffix}"), body));
        if suffix == "files" {
            axum::Json(json!({ "file_info": "FILE-INFO-1", "ttl": 3600 }))
        } else {
            axum::Json(json!({ "id": "resp-1" }))
        }
    }

    #[test]
    fn session_store_persists_and_isolates_apps() {
        let dir = tempfile::tempdir().unwrap();
        let path = dir.path().join("qqbot_session.json");
        let s = SessionStore::file(&path, "app-A");
        assert!(s.load().is_none());
        s.save("sid-1", 42);
        assert_eq!(s.load(), Some(("sid-1".to_string(), 42)));
        // 重新加载（模拟进程重启）仍能 RESUME
        let s2 = SessionStore::file(&path, "app-A");
        assert_eq!(s2.load(), Some(("sid-1".to_string(), 42)));
        s2.update_seq(43);
        assert_eq!(SessionStore::file(&path, "app-A").load().unwrap().1, 43);
        // 另一个 appId 不共用
        assert!(SessionStore::file(&path, "app-B").load().is_none());
        s2.clear();
        assert!(SessionStore::file(&path, "app-A").load().is_none());
        assert!(!path.exists());
    }

    struct ResumeMock { got_resume: std::sync::atomic::AtomicBool }

    async fn mock_resume_ws(
        axum::extract::State(state): axum::extract::State<Arc<ResumeMock>>,
        ws: axum::extract::ws::WebSocketUpgrade,
    ) -> axum::response::Response {
        ws.on_upgrade(move |socket| async move {
            let (mut sink, mut stream) = socket.split();
            let _ = sink.send(axum::extract::ws::Message::Text(
                json!({ "op": 10, "d": { "heartbeat_interval": 5000 } }).to_string(),
            )).await;
            while let Some(Ok(msg)) = stream.next().await {
                let Ok(text) = msg.into_text() else { continue };
                let Ok(v) = serde_json::from_str::<Value>(&text) else { continue };
                if v.get("op").and_then(|x| x.as_i64()) == Some(6) {
                    let ok = v.pointer("/d/session_id").and_then(|x| x.as_str()) == Some("sid-prev")
                        && v.pointer("/d/seq").and_then(|x| x.as_u64()) == Some(42);
                    state.got_resume.store(ok, std::sync::atomic::Ordering::SeqCst);
                    let _ = sink.send(axum::extract::ws::Message::Text(json!({
                        "op": 0, "s": 43, "t": "RESUMED", "d": {}
                    }).to_string())).await;
                }
            }
        })
    }

    /// 持久化会话存在时，连接后应发 op 6 RESUME（带 session_id 与 seq），而不是重新 IDENTIFY。
    #[tokio::test]
    async fn gateway_resumes_persisted_session() {
        use axum::routing::{get, post};
        use axum::Router;
        use std::sync::atomic::{AtomicBool, Ordering};
        let state = Arc::new(ResumeMock { got_resume: AtomicBool::new(false) });
        let app = Router::new()
            .route("/app/getAppAccessToken", post(|| async {
                axum::Json(json!({ "access_token": "tok-resume", "expires_in": 7200 }))
            }))
            .route("/ws", get(mock_resume_ws))
            .with_state(state.clone());
        let listener = tokio::net::TcpListener::bind("127.0.0.1:0").await.unwrap();
        let addr = listener.local_addr().unwrap();
        tokio::spawn(async move { let _ = axum::serve(listener, app).await; });

        let tokens = Arc::new(TokenManager::new("app1", "secret", format!("http://{addr}")));
        let (tx, mut rx) = mpsc::unbounded_channel();
        let cancel = CancelToken::new();
        let store = SessionStore::memory();
        store.save("sid-prev", 42);
        let opts = GatewayOptions {
            app_id: "app1".into(),
            gateway_url_override: Some(format!("ws://{addr}/ws")),
            tokens,
            api_base: format!("http://{addr}"),
            intents: DEFAULT_INTENTS,
            tx,
            cancel: cancel.clone(),
            session_store: store.clone(),
        };
        let task = tokio::spawn(async move { run_gateway(opts).await });
        let ev = tokio::time::timeout(Duration::from_secs(5), rx.recv()).await.expect("超时没收到 RESUMED").unwrap();
        assert!(matches!(ev, GatewayEvent::Resumed));
        assert!(state.got_resume.load(Ordering::SeqCst), "应发送携带持久化 session_id/seq 的 RESUME");
        assert_eq!(store.load(), Some(("sid-prev".to_string(), 43)), "RESUMED 后 seq 应更新落盘");
        cancel.cancel();
        let _ = tokio::time::timeout(Duration::from_secs(3), task).await;
    }

    #[tokio::test]
    async fn rest_send_text_image_and_file_request_shapes() {
        use axum::{routing::post, Router};
        let seen: Arc<std::sync::Mutex<Vec<(String, Value)>>> = Arc::new(std::sync::Mutex::new(Vec::new()));
        let app = Router::new()
            .route("/app/getAppAccessToken", post(|| async {
                axum::Json(json!({ "access_token": "tok-rest", "expires_in": 7200 }))
            }))
            .route("/v2/:kind/:target/:suffix", post(mock_api_handler))
            .with_state(seen.clone());
        let listener = tokio::net::TcpListener::bind("127.0.0.1:0").await.unwrap();
        let addr = listener.local_addr().unwrap();
        tokio::spawn(async move { let _ = axum::serve(listener, app).await; });
        let base = format!("http://{addr}");
        let tokens = Arc::new(TokenManager::new("app-rest", "sec", base.clone()));
        let api = QqApi::new("app-rest", base, tokens, false);

        let r = ReplyRef { msg_id: Some("m1".into()), event_id: None };
        api.send_text(ScopeKind::C2c, "U1", "你好", &r, 7).await.unwrap();
        api.send_image(ScopeKind::C2c, "U1", b"PNGDATA", &r, 8).await.unwrap();
        api.send_file(ScopeKind::Group, "G1", b"hello", "note.md", &ReplyRef::default(), 9).await.unwrap();

        let seen = seen.lock().unwrap();
        // 文本：msg_type 0 + msg_id + msg_seq
        let (path, body) = seen.iter().find(|(p, b)| p == "/v2/users/U1/messages" && b.get("msg_type") == Some(&json!(0))).expect("文本请求");
        assert_eq!(path, "/v2/users/U1/messages");
        assert_eq!(body["content"], "你好");
        assert_eq!(body["msg_id"], "m1");
        assert_eq!(body["msg_seq"], 7);
        // 图片上传：file_type 1 + base64 file_data
        let (_, upload) = seen.iter().find(|(p, b)| p == "/v2/users/U1/files" && b.get("file_type") == Some(&json!(1))).expect("图片上传");
        assert_eq!(upload["srv_send_msg"], false);
        assert!(upload["file_data"].as_str().map(|s| !s.is_empty()).unwrap_or(false));
        // 图片消息：msg_type 7 + media.file_info
        let (_, img_msg) = seen.iter().find(|(p, b)| p == "/v2/users/U1/messages" && b.get("msg_type") == Some(&json!(7))).expect("图片消息");
        assert_eq!(img_msg["media"]["file_info"], "FILE-INFO-1");
        assert_eq!(img_msg["msg_seq"], 8);
        // 文件：群路径 + file_type 4 + file_name + 无 msg_id 即主动
        let (_, file_up) = seen.iter().find(|(p, _b)| p == "/v2/groups/G1/files").expect("群文件上传");
        assert_eq!(file_up["file_type"], 4);
        assert_eq!(file_up["file_name"], "note.md");
        let (_, file_msg) = seen.iter().find(|(p, _b)| p == "/v2/groups/G1/messages").expect("群文件消息");
        assert!(file_msg.get("msg_id").is_none());
    }

    /// C2C 流式：帧字段、节流 ≥300ms、单会话共享 msg_seq、index 递增、后续帧带 stream_msg_id。
    #[tokio::test]
    async fn c2c_stream_frame_shape_and_throttle() {
        use axum::{routing::post, Router};
        let seen: Arc<std::sync::Mutex<Vec<Value>>> = Arc::new(std::sync::Mutex::new(Vec::new()));
        async fn stream_handler(
            axum::extract::State(seen): axum::extract::State<Arc<std::sync::Mutex<Vec<Value>>>>,
            axum::Json(body): axum::Json<Value>,
        ) -> axum::Json<Value> {
            seen.lock().unwrap().push(body);
            axum::Json(json!({ "id": "stream-msg-1" }))
        }
        let app = Router::new()
            .route("/app/getAppAccessToken", post(|| async {
                axum::Json(json!({ "access_token": "tok-stream", "expires_in": 7200 }))
            }))
            .route("/v2/users/:openid/stream_messages", post(stream_handler))
            .with_state(seen.clone());
        let listener = tokio::net::TcpListener::bind("127.0.0.1:0").await.unwrap();
        let addr = listener.local_addr().unwrap();
        tokio::spawn(async move { let _ = axum::serve(listener, app).await; });
        let base = format!("http://{addr}");
        let tokens = Arc::new(TokenManager::new("app-s", "sec", base.clone()));
        let api = Arc::new(QqApi::new("app-s", base, tokens, false));

        let mut s = super::super::reply::C2cStream::new(api, "OPENID-1", "MSG-1");
        s.update("你").await;
        s.update("你好").await; // 距上一帧 <300ms：节流不发送
        {
            let captured = seen.lock().unwrap();
            assert_eq!(captured.len(), 1, "节流窗口内不应多发一帧");
            assert_eq!(captured[0]["content_raw"], "你");
            assert_eq!(captured[0]["input_mode"], "replace");
            assert_eq!(captured[0]["input_state"], 1);
            assert_eq!(captured[0]["index"], 0);
            assert_eq!(captured[0]["msg_id"], "MSG-1");
            assert_eq!(captured[0]["event_id"], "MSG-1");
            assert!(captured[0].get("stream_msg_id").is_none());
        }
        tokio::time::sleep(Duration::from_millis(320)).await;
        s.update("你好呀").await;
        let ok = s.finish("你好呀。").await;
        assert!(ok, "DONE 成功后应报告流式已送达");
        let captured = seen.lock().unwrap();
        assert_eq!(captured.len(), 3);
        // 同一流会话共享 msg_seq，index 递增
        let seq0 = captured[0]["msg_seq"].as_u64().unwrap();
        for (i, frame) in captured.iter().enumerate() {
            assert_eq!(frame["msg_seq"].as_u64().unwrap(), seq0);
            assert_eq!(frame["index"].as_u64().unwrap(), i as u64);
        }
        assert_eq!(captured[1]["content_raw"], "你好呀");
        assert_eq!(captured[2]["input_state"], 10);
        assert_eq!(captured[2]["content_raw"], "你好呀。");
        assert_eq!(captured[1]["stream_msg_id"], "stream-msg-1");
        assert_eq!(captured[2]["stream_msg_id"], "stream-msg-1");
    }

    /// 输入中状态请求体：msg_type=6 且 input_notify 字段正确，供推理等待期即时反馈。
    #[tokio::test]
    async fn c2c_input_notify_request_shape() {
        use axum::{routing::post, Router};
        let seen: Arc<std::sync::Mutex<Vec<Value>>> = Arc::new(std::sync::Mutex::new(Vec::new()));
        async fn notify_handler(
            axum::extract::State(seen): axum::extract::State<Arc<std::sync::Mutex<Vec<Value>>>>,
            axum::Json(body): axum::Json<Value>,
        ) -> axum::Json<Value> {
            seen.lock().unwrap().push(body);
            axum::Json(json!({ "id": "notify-1" }))
        }
        let app = Router::new()
            .route("/app/getAppAccessToken", post(|| async {
                axum::Json(json!({ "access_token": "tok-input", "expires_in": 7200 }))
            }))
            .route("/v2/users/:openid/messages", post(notify_handler))
            .with_state(seen.clone());
        let listener = tokio::net::TcpListener::bind("127.0.0.1:0").await.unwrap();
        let addr = listener.local_addr().unwrap();
        tokio::spawn(async move { let _ = axum::serve(listener, app).await; });
        let base = format!("http://{addr}");
        let tokens = Arc::new(TokenManager::new("app-i", "sec", base.clone()));
        let api = QqApi::new("app-i", base, tokens, false);
        api.send_input_notify("OPENID-1", "MSG-1", 12345, 60).await.unwrap();
        let captured = seen.lock().unwrap();
        assert_eq!(captured.len(), 1);
        assert_eq!(captured[0]["msg_type"], 6);
        assert_eq!(captured[0]["input_notify"]["input_type"], 1);
        assert_eq!(captured[0]["input_notify"]["input_second"], 60);
        assert_eq!(captured[0]["msg_id"], "MSG-1");
        assert_eq!(captured[0]["msg_seq"], 12345);
    }
}
