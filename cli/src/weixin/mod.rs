//! 微信 ClawBot（iLink）通道运行时：长轮询收消息 → `CompanionService::turn` → `sendmessage` 回发。
//!
//! 与 QQ 通道共用同一个 `CompanionService` 与本地 API；差别：
//! - 传输是 HTTP 长轮询（`getupdates`）而不是 WebSocket；
//! - 只支持单聊，每条回复要带入站的 `context_token`；
//! - 发送有节流（默认两次间隔 ≥2s）+ 按 1500 字分块；`ret=-2` 指数退避；
//! - 每个微信用户首次发消息时克隆 `wxBot` 模板（或 `[weixin].default_character` 指定角色）
//!   到 `wxBot@<hash8>`，会话 / 记忆 / 关系/情绪完全隔离。

pub mod bind;
pub mod protocol;

use crate::cancel::CancelToken;
use crate::chat::TurnInput;
use crate::config::WeixinConfig;
use crate::outbox::{self, Outbox, Payload, WxPayload};
use crate::service::CompanionService;
use anyhow::{anyhow, Result};
use bind::WxCredentials;
use protocol::{normalize_inbound, WxApi, WxImageRef, WxInbound};
use serde_json::{json, Value};
use std::collections::HashMap;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Mutex as StdMutex};
use std::time::{Duration, Instant};
use tokio::sync::Mutex as AsyncMutex;

// ---- 通道状态与发送节流 ----

/// 微信通道状态与共享依赖。
pub struct WxState {
    /// 与 QQ 通道共用的对话内核。
    pub service: Arc<CompanionService>,
    /// 生效中的微信通道配置。
    pub cfg: WeixinConfig,
    /// 扫码登录凭据（含 bot_token，绝不进入状态 API）。
    pub creds: WxCredentials,
    /// iLink HTTP 客户端。
    pub api: WxApi,
    /// 数据目录（凭据、长轮询游标、待发队列均落在这里）。
    pub data_dir: std::path::PathBuf,
    buf: StdMutex<String>,
    /// 全局发送节流：任意两次 sendmessage 至少间隔 `send_interval_ms`（跨用户串行）。
    last_send: AsyncMutex<Option<Instant>>,
    connected: AtomicBool,
    last_error: StdMutex<Option<String>>,
    last_event_at: StdMutex<Option<i64>>,
    peer_locks: StdMutex<HashMap<String, Arc<AsyncMutex<()>>>>,
    /// 限流 / 风控时的持久化待发队列（重启后自动补发）。
    outbox: Arc<Outbox>,
    outbox_notify: Arc<tokio::sync::Notify>,
}

impl WxState {
    fn bot_id(&self) -> String {
        let id = self.creds.ilink_bot_id.trim();
        if id.is_empty() { "weixin".to_string() } else { id.to_string() }
    }

    fn peer_lock(&self, key: &str) -> Arc<AsyncMutex<()>> {
        let mut map = crate::lock_or_recover(&self.peer_locks);
        map.entry(key.to_string()).or_insert_with(|| Arc::new(AsyncMutex::new(()))).clone()
    }

    fn set_error(&self, msg: Option<String>) {
        *crate::lock_or_recover(&self.last_error) = msg;
    }

    /// 发送节流：在锁内等到距上次发送 ≥ `send_interval_ms` 再放行，保证全局发送间隔。
    async fn pace_send(&self) {
        let interval = Duration::from_millis(self.cfg.send_interval_ms);
        let mut guard = self.last_send.lock().await;
        if let Some(last) = *guard {
            let elapsed = last.elapsed();
            if elapsed < interval {
                tokio::time::sleep(interval - elapsed).await;
            }
        }
        *guard = Some(Instant::now());
    }

    /// 把文本按 `max_chunk` 切块逐条发送（带 context_token，节流；任一块失败返回 false 并记日志）。
    ///
    /// 失败时先由 [`Outbox::enqueue`] 分类：仅限流 / 风控错误入队等待补发，
    /// 永久错误（鉴权失败 / 参数错等）直接丢弃，避免无意义重试。
    async fn send_reply(&self, to: &str, context_token: Option<&str>, text: &str) -> bool {
        let text = text.trim();
        if text.is_empty() { return true; }
        for piece in protocol::chunk_text(text, self.cfg.max_chunk.max(50)) {
            self.pace_send().await;
            if let Err(e) = self.api.send_message(to, &piece, context_token).await {
                let err = format!("{e:#}");
                eprintln!("[weixin] 发送失败：{err}");
                let queued = self.outbox.enqueue(Payload::Wx(WxPayload {
                    to_user_id: to.to_string(),
                    context_token: context_token.map(|s| s.to_string()),
                    text: piece,
                }), &err);
                if queued {
                    eprintln!("[weixin] 已暂存待风控过后补发（队列 {} 条）", self.outbox.pending_count(Some("weixin")));
                    self.outbox_notify.notify_one();
                }
                return false;
            }
        }
        true
    }

    // ---- 入站处理与命令 ----

    /// 处理一条归一化入站消息。
    ///
    /// 边界：只处理 `to_user_id` 以 `@im.bot` 结尾的消息，并受 `allow_users` 白名单约束；
    /// 每个用户通过 `peer_locks` 串行（不同用户可并发），避免同一会话的多条回复交错。
    pub async fn handle_inbound(self: &Arc<Self>, msg: WxInbound) {
        // 只处理发给机器人的消息（官方通道 to_user_id 以 @im.bot 结尾）
        if !msg.to_user_id.ends_with("@im.bot") { return; }
        let from = msg.from_user_id.clone();
        if !self.cfg.allow_users.is_empty() && !self.cfg.allow_users.iter().any(|u| u == &from) {
            if self.cfg.debug { eprintln!("[weixin] 访问被拒 from={}", mask_id(&from)); }
            return;
        }
        let ctx = msg.context_token.clone();
        // 新入站消息刷新 context_token 并重置 iLink 每回合 10 条额度：
        // 旧 token 光靠等待不会恢复，所以必须在拿 peer 锁之前就刷新并唤醒补发队列，
        // 把之前因风控暂存的消息送出去，避免被慢速 turn 阻塞。
        if self.outbox.refresh_wx_token(&from, ctx.as_deref()) > 0 {
            eprintln!("[weixin] 收到新消息，已刷新待补发条目的 context_token");
            self.outbox_notify.notify_one();
        }
        let body = msg.body_text();

        // 解析 / 克隆该用户的独立角色实例（每个微信用户一份记忆）
        let instance = match self.service.ensure_weixin_instance(&self.bot_id(), &from) {
            Ok(i) => i,
            Err(e) => {
                eprintln!("[weixin] 创建角色实例失败：{e:#}");
                self.send_reply(&from, ctx.as_deref(), "⚠️ 会话准备失败，请稍后重试。").await;
                return;
            }
        };

        // 同用户串行（不同用户可并发）
        let lock = self.peer_lock(&from);
        let _guard = lock.lock().await;

        // 斜杠命令（不进入模型）
        if body.starts_with('/') {
            if let Some(reply) = self.handle_command(&instance, &from, &body).await {
                self.send_reply(&from, ctx.as_deref(), &reply).await;
                return;
            }
        }

        // 不支持的类型（非文字 / 语音 / 图片）：给出明确提示
        if body.is_empty() && msg.image.is_none() {
            self.send_reply(&from, ctx.as_deref(), "这个格式暂不支持（目前支持文字 / 图片 / 语音）🙏").await;
            return;
        }

        // 入站图片：CDN 下载 → AES-128-ECB 解密（如有 key）→ 数据 URL 给视觉模型 + 落盘记入消息记录
        let mut images: Vec<String> = Vec::new();
        let mut image_paths: Vec<String> = Vec::new();
        let mut stored_text = body.clone();
        if let Some(img) = &msg.image {
            match download_image_bytes(img).await {
                Ok(bytes) => {
                    images.push(crate::attachments::image_data_url(&bytes));
                    let ext = crate::attachments::image_ext(&bytes).to_string();
                    if let Ok(paths) = self.service.store.save_user_images(&instance, &[(ext, bytes)]) {
                        image_paths = paths.into_iter().map(|p| p.to_string_lossy().to_string()).collect();
                    }
                    if stored_text.trim().is_empty() {
                        stored_text = "[图片]".to_string();
                    } else {
                        stored_text.push_str("\n[图片]");
                    }
                }
                Err(e) => {
                    eprintln!("[weixin] 图片下载/解密失败：{e:#}");
                    if body.is_empty() {
                        self.send_reply(&from, ctx.as_deref(), "收到图片了，但下载/解密失败，请重新发送或直接文字描述 🙏").await;
                        return;
                    }
                    stored_text.push_str("\n[图片]");
                }
            }
        }

        if self.cfg.debug {
            let shown = if body.is_empty() { stored_text.as_str() } else { body.as_str() };
            eprintln!("[weixin] 收：{} {}", mask_id(&from), shown.chars().take(60).collect::<String>());
        }
        let input = TurnInput {
            text: body.clone(),
            file_text: String::new(),
            images,
            image_paths,
            stored_text,
            stored_texts: Vec::new(),
        };
        match self.service.turn_input(&instance, input).await {
            Ok(out) => {
                let mut reply = out.text.trim().to_string();
                // 微信通道当前只发文本（iLink 发图/文件协议未接）：明确告知用户结果在本地
                if !out.image_paths.is_empty() || !out.file_paths.is_empty() {
                    let note = "（微信通道暂不支持发送图片/文件，已生成在本地）";
                    if reply.is_empty() { reply = note.to_string(); } else { reply.push('\n'); reply.push_str(note); }
                }
                if !reply.is_empty() {
                    self.send_reply(&from, ctx.as_deref(), &reply).await;
                }
            }
            Err(e) => {
                if e.downcast_ref::<crate::cancel::CancelledError>().is_none() {
                    eprintln!("[weixin] 本轮失败：{e:#}");
                    self.send_reply(&from, ctx.as_deref(), "⚠️ 处理消息时出现异常，请稍后重试。").await;
                }
            }
        }
    }

    /// 微信侧斜杠命令：返回 Some(文本) 直接回复；None 表示交给模型。
    async fn handle_command(&self, instance: &str, from: &str, content: &str) -> Option<String> {
        let cmd = content.split_whitespace().next().unwrap_or("");
        match cmd {
            "/help" => Some("可用命令：\n/new 清空当前会话记忆\n/stop 停止当前生成\n/status 查看状态\n/whoami 查看你的微信 id".to_string()),
            "/new" | "/reset" | "/clear" => match self.service.reset(instance).await {
                Ok(()) => Some("好的，当前会话的记忆已经清空，我们重新开始聊吧。".to_string()),
                Err(e) => Some(format!("重置失败：{e}")),
            },
            "/stop" => {
                let busy = self.service.abort(instance).await;
                Some(if busy { "已停止当前生成。".to_string() } else { "当前没有正在生成的内容。".to_string() })
            }
            "/status" => match self.service.status(instance).await {
                Ok(st) => Some(format!(
                    "角色：{}\n会话消息：{} 条\n模型：{}\n实例：{}",
                    st.get("character").and_then(|v| v.as_str()).unwrap_or(""),
                    st.get("messages").and_then(|v| v.as_u64()).unwrap_or(0),
                    st.get("model").and_then(|v| v.as_str()).unwrap_or(""),
                    instance,
                )),
                Err(e) => Some(format!("查询失败：{e}")),
            },
            "/whoami" => Some(format!("你的微信 id：{}\n机器人 id：{}", from, self.bot_id())),
            _ => None,
        }
    }

    /// 给本地 API 的状态 JSON（不泄露 bot_token）。
    pub fn status_json(&self) -> Value {
        let user_count = self.service.list_characters(true).ok()
            .map(|list| list.iter().filter(|c| c.get("channel").and_then(|v| v.as_str()) == Some("weixin")).count())
            .unwrap_or(0);
        json!({
            "enabled": true,
            "connected": self.connected.load(Ordering::SeqCst),
            "bot_id_masked": mask_id(self.bot_id().as_str()),
            "base_url": self.api.base_url,
            "users": user_count,
            "default_character": self.cfg.default_character,
            "last_event_at": *crate::lock_or_recover(&self.last_event_at),
            "outbox_pending": self.outbox.pending_count(Some("weixin")),
            "last_error": crate::lock_or_recover(&self.last_error).clone(),
        })
    }
}

// ---- 媒体下载与辅助函数 ----

/// 微信 CDN 图片下载 + 解密：优先 `full_url`，否则拼 `novac2c.cdn.weixin.qq.com/c2c/download`。
async fn download_image_bytes(img: &WxImageRef) -> Result<Vec<u8>> {
    let url = if !img.full_url.trim().is_empty() {
        crate::attachments::normalize_url(&img.full_url)
    } else if !img.encrypt_query_param.trim().is_empty() {
        format!(
            "https://novac2c.cdn.weixin.qq.com/c2c/download?encrypted_query_param={}",
            percent_encode(img.encrypt_query_param.trim())
        )
    } else {
        anyhow::bail!("图片缺少下载地址（full_url / encrypt_query_param 都为空）");
    };
    let raw = crate::attachments::download_url(&url, crate::attachments::MAX_IMAGE_BYTES, false).await?;
    if img.aes_key.trim().is_empty() {
        Ok(raw)
    } else {
        crate::attachments::decrypt_wx_image(&raw, &img.aes_key)
    }
}

/// 对 `encrypt_query_param` 做 URL 百分号编码（保留 RFC 3986 unreserved 字符）。
fn percent_encode(s: &str) -> String {
    let mut out = String::new();
    for b in s.bytes() {
        if b.is_ascii_alphanumeric() || matches!(b, b'-' | b'_' | b'.' | b'~') {
            out.push(b as char);
        } else {
            out.push_str(&format!("%{b:02X}"));
        }
    }
    out
}

/// 日志 / 状态回显用的 id 掩码，只保留首尾各 4 位。
fn mask_id(id: &str) -> String {
    let chars: Vec<char> = id.chars().collect();
    if chars.len() <= 8 { return "…".into(); }
    format!("{}…{}", chars[..4].iter().collect::<String>(), chars[chars.len() - 4..].iter().collect::<String>())
}

// ---- 对外句柄 ----

/// 对外句柄：状态查询与关停。
pub struct WxHandle {
    /// 共享运行时状态（含队列、节流器与长轮询游标）。
    pub state: Arc<WxState>,
    cancel: CancelToken,
    task: AsyncMutex<Option<tokio::task::JoinHandle<()>>>,
}

impl WxHandle {
    /// 长轮询循环是否在跑。
    pub fn is_connected(&self) -> bool { self.state.connected.load(Ordering::SeqCst) }

    /// 该句柄是否使用给定的 bot_token（重新登录换号后据此判断是否需要重启通道）。
    pub fn uses_token(&self, token: &str) -> bool { self.state.creds.bot_token.trim() == token.trim() }

    /// 状态 JSON（给本地 API `/api/v1/weixin/status`）。
    pub fn status_json(&self) -> Value { self.state.status_json() }

    /// 待补发队列句柄（管理台查看 / 手动重试 / 清空）。
    pub fn outbox(&self) -> Arc<crate::outbox::Outbox> { self.state.outbox.clone() }

    /// 待补发队列唤醒句柄（手动重试后立即触发补发）。
    pub fn outbox_notify(&self) -> Arc<tokio::sync::Notify> { self.state.outbox_notify.clone() }

    /// 关停：取消长轮询并尽力发 notifystop。
    pub async fn shutdown(&self) {
        self.cancel.cancel();
        if let Some(t) = self.task.lock().await.take() {
            let _ = tokio::time::timeout(Duration::from_secs(3), t).await;
        }
        self.state.connected.store(false, Ordering::SeqCst);
    }
}

// ---- 启动与长轮询 ----

/// 启动微信通道：读凭据 → 启动长轮询循环（消息逐条 spawn 处理）。
///
/// `--serve` 全量服务下由入口直接调用，不再检查旧 `[weixin].enabled`；未登录时返回错误，
/// 由调用方告警并继续提供本地 API。启动时读回 `outbox_weixin.json` 并拉起补发任务：
/// 补发同样经过 `pace_send` 全局节流与分块，使用队列里最新的 `context_token`；
/// 与长轮询共用取消令牌，重启后自动续发。
pub async fn start(service: Arc<CompanionService>) -> Result<Arc<WxHandle>> {
    let cfg = service.config.weixin.clone();
    let data_dir = service.data_dir().to_path_buf();

    // 凭据：优先环境变量 WEIXIN_BOT_TOKEN（便于临时覆盖），否则读 data_dir/weixin/credentials.json。
    let mut creds = bind::load_credentials(&data_dir);
    if let Ok(tok) = std::env::var("WEIXIN_BOT_TOKEN") {
        let tok = tok.trim().to_string();
        if !tok.is_empty() {
            let base = std::env::var("WEIXIN_BASE_URL").ok().filter(|s| !s.trim().is_empty())
                .unwrap_or_else(|| cfg.base_url.clone());
            creds = Some(WxCredentials { bot_token: tok, baseurl: base, ilink_bot_id: String::new(), ilink_user_id: String::new(), logged_in_at: 0 });
        }
    }
    let creds = creds.ok_or_else(|| anyhow!("未登录微信通道：先运行 `ai-reply-cli --wx-bind` 扫码登录（凭据写入 data_dir/weixin/credentials.json）"))?;
    let mut baseurl = if creds.baseurl.trim().is_empty() { cfg.base_url.clone() } else { creds.baseurl.clone() };
    if let Ok(v) = std::env::var("WEIXIN_BASE_URL") {
        if !v.trim().is_empty() { baseurl = v.trim().to_string(); }
    }

    // 模板角色 wxBot；若配置了 default_character 但角色不存在，提示并回退 wxBot。
    service.ensure_template("wxBot")?;
    if !cfg.default_character.trim().is_empty() {
        let dc = cfg.default_character.trim();
        if !service.store.char_dir(dc).join("profile.json").exists() {
            eprintln!("[weixin] default_character「{dc}」不存在，回退到 wxBot 模板");
        }
    }

    let api = WxApi::new(baseurl, creds.bot_token.clone(), protocol::DEFAULT_BOT_AGENT)
        .with_poll_client(cfg.poll_timeout_ms);
    let buf = bind::load_buf(&data_dir);
    let outbox = Arc::new(Outbox::file(data_dir.join("outbox_weixin.json"), service.config.outbox.clone()));
    let outbox_notify = Arc::new(tokio::sync::Notify::new());
    let pending = outbox.pending_count(Some("weixin"));
    if pending > 0 {
        eprintln!("[weixin] 恢复上次未补发的消息 {pending} 条");
    }
    let state = Arc::new(WxState {
        service: service.clone(),
        cfg: cfg.clone(),
        creds,
        api,
        data_dir: data_dir.clone(),
        buf: StdMutex::new(buf),
        last_send: AsyncMutex::new(None),
        connected: AtomicBool::new(false),
        last_error: StdMutex::new(None),
        last_event_at: StdMutex::new(None),
        peer_locks: StdMutex::new(HashMap::new()),
        outbox,
        outbox_notify,
    });

    let cancel = CancelToken::new();
    let flusher_state = state.clone();
    let flusher_outbox = state.outbox.clone();
    let flusher_notify = state.outbox_notify.clone();
    let flusher_cancel = cancel.clone();
    let flusher_cfg = service.config.outbox.clone();
    outbox::spawn_flusher(
        (*flusher_outbox).clone(), flusher_cancel, flusher_notify, flusher_cfg,
        move |item| {
            let st = flusher_state.clone();
            async move {
                let Payload::Wx(p) = item.payload else { anyhow::bail!("非微信待发消息"); };
                for piece in protocol::chunk_text(&p.text, st.cfg.max_chunk.max(50)) {
                    st.pace_send().await;
                    st.api.send_message(&p.to_user_id, &piece, p.context_token.as_deref()).await?;
                }
                Ok(())
            }
        },
    );
    let st = state.clone();
    let cancel_task = cancel.clone();
    let task = tokio::spawn(async move {
        // 上线通知（失败不阻塞）
        let _ = tokio::time::timeout(Duration::from_secs(5), st.api.notify_start()).await;
        let mut failures = 0usize;
        loop {
            if cancel_task.is_cancelled() { break; }
            let current_buf = crate::lock_or_recover(&st.buf).clone();
            let res = tokio::select! {
                _ = cancel_task.cancelled() => break,
                r = st.api.get_updates(&current_buf, st.cfg.poll_timeout_ms) => r,
            };
            match res {
                Ok(resp) => {
                    failures = 0;
                    st.connected.store(true, Ordering::SeqCst);
                    st.set_error(None);
                    *crate::lock_or_recover(&st.last_event_at) = Some(chrono::Local::now().timestamp_millis());
                    if let Some(nb) = resp.get("get_updates_buf").and_then(|v| v.as_str()) {
                        if !nb.is_empty() {
                            *crate::lock_or_recover(&st.buf) = nb.to_string();
                            bind::save_buf(&st.data_dir, nb);
                        }
                    }
                    for msg in normalize_inbound(&resp) {
                        let s = st.clone();
                        tokio::spawn(async move { s.handle_inbound(msg).await; });
                    }
                }
                Err(e) => {
                    failures += 1;
                    st.connected.store(false, Ordering::SeqCst);
                    let text = format!("{e:#}");
                    eprintln!("[weixin] 长轮询异常（{failures}）：{text}");
                    st.set_error(Some(text));
                    let wait = (1000u64 * failures as u64).min(15_000);
                    tokio::select! {
                        _ = cancel_task.cancelled() => break,
                        _ = tokio::time::sleep(Duration::from_millis(wait)) => {}
                    }
                }
            }
        }
        let _ = tokio::time::timeout(Duration::from_secs(3), st.api.notify_stop()).await;
        st.connected.store(false, Ordering::SeqCst);
    });

    Ok(Arc::new(WxHandle { state, cancel, task: AsyncMutex::new(Some(task)) }))
}

// ---- 单测 ----

#[cfg(test)]
mod tests {
    use super::*;

    /// mock iLink 恒返 ret=-2：send_reply 应把文本暂存进 outbox，而不是直接丢掉。
    #[tokio::test]
    async fn rate_limited_reply_is_queued() {
        use axum::{routing::post, Json, Router};
        let app = Router::new().route("/ilink/bot/sendmessage", post(|| async {
            Json(json!({ "ret": -2, "errmsg": "prepare failed" }))
        }));
        let listener = tokio::net::TcpListener::bind("127.0.0.1:0").await.unwrap();
        let addr = listener.local_addr().unwrap();
        tokio::spawn(async move { let _ = axum::serve(listener, app).await; });

        let mut cfg = WeixinConfig::default();
        cfg.send_interval_ms = 0;
        let state = Arc::new(WxState {
            service: CompanionService::new(crate::config::Config::default()).unwrap(),
            cfg,
            creds: WxCredentials { bot_token: "tok".into(), baseurl: String::new(), ilink_bot_id: String::new(), ilink_user_id: String::new(), logged_in_at: 0 },
            api: WxApi::new(format!("http://{addr}"), "tok", protocol::DEFAULT_BOT_AGENT),
            data_dir: std::env::temp_dir(),
            buf: StdMutex::new(String::new()),
            last_send: AsyncMutex::new(None),
            connected: AtomicBool::new(false),
            last_error: StdMutex::new(None),
            last_event_at: StdMutex::new(None),
            peer_locks: StdMutex::new(HashMap::new()),
            outbox: Arc::new(Outbox::memory(crate::outbox::OutboxConfig::default())),
            outbox_notify: Arc::new(tokio::sync::Notify::new()),
        });
        assert!(!state.send_reply("wx1@im.wechat", Some("CTX"), "你好呀").await);
        assert_eq!(state.outbox.pending_count(Some("weixin")), 1);
        assert_eq!(state.outbox.refresh_wx_token("wx1@im.wechat", Some("NEW-CTX")), 1);
    }
}
