//! QQ 机器人运行时：`QqHandle`（对外句柄 / 状态 / 绑定查询）+ 入站链路 + 出站发送。
//!
//! 入站链路（对照 dsh-qqbot 的 gateway + transport）：
//! 去重 → 访问控制 → 群历史缓冲 → @门控 → 清洗 → 斜杠命令 → peer 串行 →
//! 组装（引用 / 发送者标签 / 群历史 / 群规）→ `CompanionService::turn` → 出站。
//!
//! 出站（对照 dsh-qqbot 的 reply-target + reply-limiter + chunker）：
//! 显示策略（末尾标点 / 双换行多气泡）→ 分片 → 被动回复三级降级 → 文本 / JPG 图片 / 文件。

pub mod bind;
pub mod bindings;
pub mod protocol;
pub mod reply;

use crate::cancel::CancelToken;
use crate::chat::TurnInput;
use crate::config::QqConfig;
use crate::outbox::{self, Outbox, Payload, QqPayload, QqPayloadKind};
use crate::service::CompanionService;
use anyhow::{anyhow, Result};
use bindings::{Binding, Bindings};
use protocol::{GatewayEvent, GatewayOptions, InboundEvent, QqApi, ScopeKind, SessionStore, TokenManager, DEFAULT_INTENTS};
use rand::Rng;
use reply::{chunk_text, file_ext_allowed, prepare_bubbles, resolve_reply, strip_trailing_punctuation, svg_to_jpg, C2cStream, MsgIdCache, RateLimiter, ReplyLimiter};
use serde_json::{json, Value};
use std::collections::{HashMap, VecDeque};
use std::path::Path;
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Mutex as StdMutex};
use std::time::{Duration, Instant};
use tokio::sync::Mutex as AsyncMutex;

// ---- 入站合并窗口与队列 ----

/// 群历史缓冲里的一条记录。
#[derive(Debug, Clone)]
pub struct HistoryLine {
    pub sender: String,
    pub content: String,
}

/// 同一 peer 的连续入站消息合并窗口：静默这么久就开一轮。
const BATCH_QUIET: Duration = Duration::from_millis(350);
/// 首条消息后最多等这么久，避免用户一直发消息导致迟迟不回复。
const BATCH_MAX_WAIT: Duration = Duration::from_millis(1200);
/// 一轮最多合并多少条私聊消息（群聊不合并，避免多人消息混成一轮）。
const BATCH_MAX_MESSAGES: usize = 8;

/// 排队等 worker 处理的一条入站消息（已完成门控 / 命令分流 / 实例解析 / 正文组装）。
struct QueuedInbound {
    instance: String,
    ev: InboundEvent,
    agent_text: String,
    received_at: Instant,
}

/// 每个 peer 的 FIFO 队列与 worker 标记；同一 peer 永远只有一个 worker 串行处理。
///
/// 同一 peer 串行是为了避免连发消息并发跑多轮 `turn` 造成答复交错、被动回复 msgId 争用
/// 与会话写入竞争；不同 peer 之间互不阻塞。
struct PeerInbox {
    queue: VecDeque<QueuedInbound>,
    /// 是否已有 worker 在消费该队列；为 false 时由入队方拉起新 worker。
    worker: bool,
    /// 最近一次入队时间，用来判定 350ms 静默窗口。
    last_push: Instant,
}

impl Default for PeerInbox {
    fn default() -> Self {
        Self { queue: VecDeque::new(), worker: false, last_push: Instant::now() }
    }
}

/// 一条入站消息下载/抽取出来的媒体（图片 data URL + 用户图片落盘路径 + 文件正文块）。
#[derive(Debug, Default)]
struct InboundMedia {
    images: Vec<String>,
    image_paths: Vec<String>,
    file_text: String,
    file_count: usize,
}

// ---- 运行时状态 ----

/// 机器人运行状态与共享依赖。
pub struct QqState {
    /// 对话内核（角色 / 会话 / 插件 / 显示策略）。
    pub service: Arc<CompanionService>,
    /// 生效中的 QQ 配置（含环境变量覆盖）。
    pub cfg: QqConfig,
    /// peer → 角色实例绑定与群设置。
    pub bindings: Arc<Bindings>,
    /// 最近入站 msgId / eventId 缓存，供被动回复降级选用。
    pub cache: MsgIdCache,
    /// 同一 msgId 的被动回复次数限额（QQ 平台 4 次）。
    pub limiter: ReplyLimiter,
    /// sender / peer / global 三层滑动窗口限流。
    pub ratelimit: RateLimiter,
    /// access_token 获取与刷新。
    pub tokens: Arc<TokenManager>,
    /// QQ 开放平台 HTTP 客户端。
    pub api: Arc<QqApi>,
    connected: AtomicBool,
    last_error: StdMutex<Option<String>>,
    /// 5 秒入站去重窗口。
    dedupe: StdMutex<HashMap<String, Instant>>,
    /// 每个群最近 10 条消息（@ 门控之前记录，供提示词组装）。
    group_history: StdMutex<HashMap<String, VecDeque<HistoryLine>>>,
    /// 每个 peer 的入站队列：连续消息合并成一轮模型请求，且同 peer 严格串行。
    inboxes: StdMutex<HashMap<String, PeerInbox>>,
    /// 限流 / 风控时的持久化待发队列（重启后自动补发）。
    outbox: Arc<Outbox>,
    outbox_notify: Arc<tokio::sync::Notify>,
}

impl QqState {
    fn new(
        service: Arc<CompanionService>, cfg: QqConfig, bindings: Arc<Bindings>,
        tokens: Arc<TokenManager>, api: Arc<QqApi>,
        outbox: Arc<Outbox>, outbox_notify: Arc<tokio::sync::Notify>,
    ) -> Self {
        Self {
            service,
            limiter: ReplyLimiter::new(4),
            ratelimit: RateLimiter::new(cfg.rate_per_sender, cfg.rate_per_group, cfg.rate_global),
            cache: MsgIdCache::new(),
            cfg,
            bindings,
            tokens,
            api,
            connected: AtomicBool::new(false),
            last_error: StdMutex::new(None),
            dedupe: StdMutex::new(HashMap::new()),
            group_history: StdMutex::new(HashMap::new()),
            inboxes: StdMutex::new(HashMap::new()),
            outbox,
            outbox_notify,
        }
    }

    fn set_connected(&self, v: bool) {
        self.connected.store(v, Ordering::SeqCst);
        if v { *self.last_error.lock().unwrap() = None; }
        self.service.emit(crate::service::ServiceEvent::QqStatus {
            connected: v,
            last_error: self.last_error.lock().unwrap().clone(),
            app_id_masked: mask_app_id(&self.cfg.app_id),
        });
    }

    fn set_error(&self, msg: Option<String>) {
        *self.last_error.lock().unwrap() = msg.clone();
        self.service.emit(crate::service::ServiceEvent::QqStatus {
            connected: self.connected.load(Ordering::SeqCst),
            last_error: msg,
            app_id_masked: mask_app_id(&self.cfg.app_id),
        });
    }

    // ---- 入站处理 ----

    /// 处理一条归一化入站消息（去重 → 门控 → 命令 → 串行 → turn → 出站）。
    pub async fn handle_inbound(self: &Arc<Self>, ev: InboundEvent) {
        let received_at = Instant::now();
        // 1. 去重（5 秒窗口）
        {
            let mut d = self.dedupe.lock().unwrap();
            let now = Instant::now();
            d.retain(|_, t| now.duration_since(*t) < Duration::from_secs(5));
            if d.contains_key(&ev.message_id) { return; }
            if d.len() > 1000 { d.clear(); }
            d.insert(ev.message_id.clone(), now);
        }
        // 忽略 bot 自己 / 其它机器人的消息
        if ev.raw.pointer("/author/bot").and_then(|v| v.as_bool()).unwrap_or(false) { return; }
        if ev.message_id.is_empty() { return; }

        let scope = ev.kind;
        let peer_key = Bindings::peer_key(&ev.app_id, scope.as_str(), &ev.peer_id);
        // 记录 msgId 供被动回复候选
        self.cache.push_msg(scope, &ev.peer_id, &ev.message_id);

        // 2. 绑定与访问控制
        let binding = self.bindings.get(&peer_key);
        if let Some(b) = &binding {
            if !b.enabled { return; }
        }
        if !self.access_allowed(scope, &ev) {
            // 首次接入时白名单为空会静默拒绝：把 openid 打到日志方便配 c2c_allow / group_allow。
            if self.cfg.debug || self.cfg.c2c_allow.is_empty() {
                eprintln!("[qq] 访问被拒（scope={} sender={} peer={}）—— 配白名单或先临时设 c2c_mode=\"open\"",
                    scope.as_str(), short_id(&ev.sender_id), short_id(&ev.peer_id));
            }
            return;
        }
        // 3. 群历史缓冲（在门控之前记录所有 @ 消息）
        let content = ev.content.trim().to_string();
        if scope == ScopeKind::Group {
            let sender = display_sender(&ev);
            let entry = HistoryLine {
                sender: sender.clone(),
                content: content.clone(),
            };
            let mut hist = self.group_history.lock().unwrap();
            let dq = hist.entry(ev.peer_id.clone()).or_default();
            dq.push_back(entry);
            while dq.len() > 10 { dq.pop_front(); }
        }

        // 4. 群 @ 门控 & 静默
        let group_settings = if scope == ScopeKind::Group { self.bindings.group(&ev.peer_id) } else { Default::default() };
        if scope == ScopeKind::Group {
            if self.cfg.require_mention && !ev.mention_me { return; }
            if group_settings.muted {
                // 静默：仍记录群历史，不回复（命令也忽略，除了 /unmute 由管理员发的要放行见下）
            }
        }

        // 5. 内容清洗：空消息直接忽略（没有附件时）
        if content.is_empty() && ev.attachments.is_empty() { return; }

        // 6. 斜杠命令（不进 turn 队列）
        if content.starts_with('/') {
            if let Some(reply_text) = self.handle_command(&ev, &content).await {
                // 静默状态下仅允许管理员命令回复；其余命令在静默时直接不回应。
                if scope == ScopeKind::Group && group_settings.muted && !self.is_group_admin(&ev.peer_id, &ev.sender_id) {
                    return;
                }
                self.send_simple(scope, &ev.peer_id, &ev.message_id, &reply_text).await;
                return;
            }
        }
        if scope == ScopeKind::Group && group_settings.muted {
            return; // 静默：已记录群历史，不生成回复
        }

        // 7. 解析 / 创建实例
        let instance = match &binding {
            Some(b) => {
                // 目录万一被删：按同 hash 重建
                if !self.service.store.char_dir(&b.instance_id).join("profile.json").exists() {
                    match self.service.ensure_qq_instance(&ev.app_id, scope.as_str(), &ev.peer_id) {
                        Ok(id) => id,
                        Err(e) => { eprintln!("[qq] 创建实例失败：{e:#}"); return; }
                    }
                } else {
                    b.instance_id.clone()
                }
            }
            None => match self.service.ensure_qq_instance(&ev.app_id, scope.as_str(), &ev.peer_id) {
                Ok(id) => {
                    let template = if scope == ScopeKind::Group { self.cfg.group_template.clone() } else { self.cfg.bot_template.clone() };
                    self.bindings.insert(&peer_key, Binding {
                        instance_id: id.clone(),
                        template_character: template,
                        alias: None,
                        enabled: true,
                        created_at: chrono::Local::now().to_rfc3339(),
                    });
                    id
                }
                Err(e) => { eprintln!("[qq] 创建实例失败：{e:#}"); return; }
            },
        };

        // 8. 组装给模型看的正文（发送者标签 / 群历史 / 群规 / 附件提示 / 语音 ASR）
        let text = self.build_agent_text(&ev, &content, &group_settings);
        if text.trim().is_empty() { return; }

        // 9. 入队：同一 peer 用一个 FIFO worker 串行处理；连续消息在窗口内合并成一批，
        // 只发起一轮模型请求、只回复一次，历史里仍逐条记录用户消息（stored_texts）。
        // 不再为每条消息独立阻塞 peer 锁，避免两条消息同时到达时互相等待/打断。
        let queue_key = peer_key.clone();
        let start_worker = {
            let mut map = self.inboxes.lock().unwrap();
            let inbox = map.entry(queue_key.clone()).or_default();
            if inbox.queue.len() >= self.cfg.max_queue.max(1) {
                eprintln!("[qq] 排队消息过多（peer={}），丢弃新消息", short_id(&ev.peer_id));
                return;
            }
            inbox.queue.push_back(QueuedInbound {
                instance,
                ev,
                agent_text: text,
                received_at,
            });
            inbox.last_push = Instant::now();
            if inbox.worker {
                false
            } else {
                inbox.worker = true;
                true
            }
        };
        if start_worker {
            let st = self.clone();
            tokio::spawn(async move { st.run_peer_worker(queue_key).await; });
        }
    }

    /// 单 peer worker：等短暂静默后取出一批连续消息，合并跑一轮；处理完继续看队列。
    ///
    /// 合并边界：350ms 静默或首条起 1200ms（取先到者）；私聊一轮最多 8 条，
    /// 群聊固定每次 1 条（多人消息不能混成同一轮）。队列清空后回收 worker 标记。
    async fn run_peer_worker(self: Arc<Self>, key: String) {
        loop {
            let wait_start = Instant::now();
            loop {
                let (empty, quiet, elapsed) = {
                    let map = self.inboxes.lock().unwrap();
                    match map.get(&key) {
                        Some(inbox) => (inbox.queue.is_empty(), inbox.last_push.elapsed(), wait_start.elapsed()),
                        None => (true, Duration::ZERO, wait_start.elapsed()),
                    }
                };
                if empty || quiet >= BATCH_QUIET || elapsed >= BATCH_MAX_WAIT { break; }
                tokio::time::sleep(Duration::from_millis(40)).await;
            }
            let batch: Vec<QueuedInbound> = {
                let mut map = self.inboxes.lock().unwrap();
                let Some(inbox) = map.get_mut(&key) else { return; };
                let limit = match inbox.queue.front() {
                    Some(item) if item.ev.kind != ScopeKind::C2c => 1,
                    _ => BATCH_MAX_MESSAGES,
                };
                let mut items = Vec::new();
                while items.len() < limit {
                    match inbox.queue.pop_front() {
                        Some(item) => items.push(item),
                        None => break,
                    }
                }
                if items.is_empty() {
                    inbox.worker = false;
                    map.remove(&key);
                    return;
                }
                items
            };
            self.process_batch(batch).await;
        }
    }

    /// 受限流时排队等待额度（不再静默丢弃消息），拿到额度才继续跑本轮。
    ///
    /// 每 200ms 重试一次三层限流检查；因为同一 peer 串行，等待期间阻塞的是本 peer 的 worker，
    /// 不会并发堆积请求。
    async fn wait_rate_limit(&self, sender_id: &str, peer_id: &str) {
        if self.ratelimit.allow(sender_id, peer_id) { return; }
        eprintln!(
            "[qq] 达到限流（sender={}，{} 条/分钟），消息排队等待额度…",
            short_id(sender_id), self.cfg.rate_per_sender
        );
        loop {
            tokio::time::sleep(Duration::from_millis(200)).await;
            if self.ratelimit.allow(sender_id, peer_id) { return; }
        }
    }

    /// 处理一批合并后的入站消息：下载媒体 → 合并 TurnInput → 只跑一轮 → 只回复一次。
    async fn process_batch(self: &Arc<Self>, batch: Vec<QueuedInbound>) {
        let Some(last) = batch.last() else { return; };
        let scope = last.ev.kind;
        let instance = last.instance.clone();
        let peer_id = last.ev.peer_id.clone();
        let reply_msg_id = last.ev.message_id.clone();
        let sender_id = last.ev.sender_id.clone();
        let received_at = last.received_at;

        // 限流按「批」算：一批连续消息合成一轮只占一次额度；超限排队等窗口，绝不静默吞消息。
        self.wait_rate_limit(&sender_id, &peer_id).await;

        // 私聊先亮「正在输入」：推理模型思考 / 空回复重试可能耗十几秒，
        // 此时流式正文还没开始，先给对端可见的反馈；不占用正文文本，也不破坏流式前缀。
        if scope == ScopeKind::C2c {
            if let Err(e) = self.api.send_input_notify(&peer_id, &reply_msg_id, Self::next_seq(), 60).await {
                eprintln!("[qq] 输入中状态发送失败：{e:#}");
            }
        }

        let mut images = Vec::new();
        let mut image_paths = Vec::new();
        let mut file_texts = Vec::new();
        let mut text_parts = Vec::with_capacity(batch.len());
        let mut stored_texts = Vec::with_capacity(batch.len());
        for item in &batch {
            let media = self.collect_inbound_media(&item.ev, &item.instance).await;
            images.extend(media.images);
            image_paths.extend(media.image_paths);
            if !media.file_text.is_empty() { file_texts.push(media.file_text); }
            text_parts.push(item.agent_text.clone());
            stored_texts.push(item.agent_text.clone());
        }
        if batch.len() > 1 {
            eprintln!("[qq] 合并 {} 条连续消息为一轮（逐条写入历史，只请求/回复一次）", batch.len());
        }
        // 合并后只给模型一次请求（combined_text），但历史按条落库（stored_texts），
        // 保证日后回看会话时仍能看到用户连发的每一条原文。
        let combined_text = text_parts.join("\n");
        let stored_text = stored_texts.join("\n");
        let input = TurnInput {
            text: combined_text,
            file_text: file_texts.join("\n\n"),
            images,
            image_paths,
            stored_text,
            stored_texts,
        };

        // C2C 流式：仅私聊 + 配置开启 + 最新一条入站 5 分钟内；群聊始终静态分片。
        let stream_enabled = scope == ScopeKind::C2c
            && self.cfg.streaming
            && received_at.elapsed() < Duration::from_secs(5 * 60);
        let display_cfg = self.service.display();
        let mut rx = self.service.subscribe();
        let mut stream = if stream_enabled {
            Some(C2cStream::new(self.api.clone(), peer_id.clone(), reply_msg_id.clone())
                .with_outbox(self.outbox.clone(), self.outbox_notify.clone(), scope))
        } else {
            None
        };
        let mut stream_ok = false;
        let outcome = {
            let turn_fut = self.service.turn_input(&instance, input);
            tokio::pin!(turn_fut);
            if stream.is_some() {
                loop {
                    tokio::select! {
                        res = &mut turn_fut => break res,
                        ev_ev = rx.recv() => {
                            match ev_ev {
                                Ok(crate::service::ServiceEvent::TurnDelta { conversation, text: clean, .. })
                                    if conversation == instance => {
                                    // 流式只发一条消息：末尾标点按显示策略处理，不拆多气泡。
                                    let shown = if display_cfg.strip_trailing_punctuation {
                                        strip_trailing_punctuation(&clean)
                                    } else { clean };
                                    if let Some(s) = stream.as_mut() { s.update(&shown).await; }
                                }
                                Ok(_) => {}
                                Err(tokio::sync::broadcast::error::RecvError::Lagged(_)) => {}
                                Err(_) => {}
                            }
                        }
                    }
                }
            } else {
                turn_fut.await
            }
        };

        if scope == ScopeKind::Group {
            self.group_history.lock().unwrap().remove(&peer_id);
        }

        match outcome {
            Ok(out) => {
                if let Some(s) = stream.as_mut() {
                    if out.silent {
                        s.close_partial().await;
                        stream_ok = s.started;
                    } else {
                        let final_shown = if display_cfg.strip_trailing_punctuation {
                            strip_trailing_punctuation(&out.text)
                        } else { out.text.clone() };
                        stream_ok = s.finish(&final_shown).await;
                    }
                    if !stream_ok && s.failed {
                        eprintln!("[qq] 流式失败，回退静态文本发送");
                    }
                }
                if let Err(e) = self.send_outcome(scope, &peer_id, &reply_msg_id, &out, stream_ok).await {
                    eprintln!("[qq] 出站失败：{e:#}");
                }
            }
            Err(e) => {
                if let Some(s) = stream.as_mut() { s.close_partial().await; }
                if e.downcast_ref::<crate::cancel::CancelledError>().is_none() {
                    eprintln!("[qq] 本轮失败：{e:#}");
                    self.send_simple(scope, &peer_id, &reply_msg_id, "⚠️ 处理消息时出现异常，请稍后重试。").await;
                }
            }
        }
    }

    /// 下载入站图片（转 data URL + 落盘到实例 attachments/）与文件（抽正文块）。
    /// 失败不阻断本轮：图片失败只记日志；文件失败/格式不支持会写一段说明进正文。
    async fn collect_inbound_media(&self, ev: &InboundEvent, instance: &str) -> InboundMedia {
        let mut m = InboundMedia::default();
        if ev.attachments.is_empty() { return m; }
        let mut image_bytes: Vec<(String, Vec<u8>)> = Vec::new();
        for att in &ev.attachments {
            let ct = att.content_type.to_ascii_lowercase();
            if ct.contains("voice") || ct.contains("audio") { continue; } // 语音走 ASR 文本
            let url = att.url.trim();
            if url.is_empty() { continue; }
            if ct.starts_with("image") || ct == "image" {
                if m.images.len() >= 4 { continue; }
                match crate::attachments::download_url(url, crate::attachments::MAX_IMAGE_BYTES, false).await {
                    Ok(bytes) => {
                        let ext = crate::attachments::image_ext(&bytes).to_string();
                        m.images.push(crate::attachments::image_data_url(&bytes));
                        image_bytes.push((ext, bytes));
                    }
                    Err(e) => eprintln!("[qq] 图片下载失败：{e:#}"),
                }
            } else {
                if m.file_count >= 3 { continue; }
                let name = att.filename.clone().filter(|s| !s.trim().is_empty())
                    .unwrap_or_else(|| url.rsplit('/').next().unwrap_or("file").split('?').next().unwrap_or("file").to_string());
                if !m.file_text.is_empty() { m.file_text.push_str("\n\n"); }
                if !crate::files::is_supported(&name) {
                    m.file_text.push_str(&format!("【文件: {name}】（格式暂不支持本地读取）"));
                    continue;
                }
                m.file_count += 1;
                match crate::attachments::download_url(url, crate::attachments::MAX_FILE_BYTES, false).await {
                    Ok(bytes) => {
                        let doc = crate::files::extract(&name, &bytes, crate::files::TEXT_LIMIT);
                        m.file_text.push_str(&doc.block());
                    }
                    Err(e) => {
                        eprintln!("[qq] 文件下载失败 {name}：{e:#}");
                        m.file_text.push_str(&format!("【文件: {name}】\n（下载失败：{e}）"));
                    }
                }
            }
        }
        if !image_bytes.is_empty() {
            match self.service.store.save_user_images(instance, &image_bytes) {
                Ok(paths) => m.image_paths = paths.into_iter().map(|p| p.to_string_lossy().to_string()).collect(),
                Err(e) => eprintln!("[qq] 保存用户图片失败：{e:#}"),
            }
        }
        m
    }

    fn access_allowed(&self, scope: ScopeKind, ev: &InboundEvent) -> bool {
        match scope {
            ScopeKind::C2c => match self.cfg.c2c_mode.as_str() {
                "disabled" => false,
                "open" => true,
                // 默认 / allowlist：fail-closed，空名单拒绝所有人
                _ => self.cfg.c2c_allow.iter().any(|x| x == &ev.sender_id),
            },
            ScopeKind::Group => match self.cfg.group_mode.as_str() {
                "disabled" => false,
                "allowlist" => self.cfg.group_allow.iter().any(|x| x == &ev.peer_id),
                _ => true,
            },
        }
    }

    fn is_group_admin(&self, group_id: &str, sender_id: &str) -> bool {
        self.cfg.group_admins.get(group_id).map(|list| list.iter().any(|x| x == sender_id)).unwrap_or(false)
    }

    fn build_agent_text(&self, ev: &InboundEvent, content: &str, group_settings: &bindings::GroupSettings) -> String {
        let mut parts: Vec<String> = Vec::new();
        // 语音 ASR 文本与附件类型标签
        for att in &ev.attachments {
            let ct = att.content_type.to_lowercase();
            if ct.contains("voice") || ct.contains("audio") || ct.contains("silk") {
                if let Some(asr) = att.asr_refer_text.as_ref().filter(|s| !s.trim().is_empty()) {
                    parts.push(format!("[语音] {}", asr.trim()));
                } else {
                    parts.push("[语音]".to_string());
                }
            } else if ct.starts_with("image") {
                parts.push("[图片]".to_string());
            } else {
                parts.push(format!("[文件] {}", att.filename.clone().unwrap_or_default()));
            }
        }
        let mut body = content.trim().to_string();
        if !parts.is_empty() {
            if !body.is_empty() { body.push('\n'); }
            body.push_str(&parts.join(" "));
        }
        if ev.kind == ScopeKind::C2c {
            return body;
        }
        // 群聊：群规 + 群历史 + 发送者标签
        let mut out = String::new();
        if !group_settings.rules.trim().is_empty() {
            out.push_str("[Group rules]\n");
            out.push_str(group_settings.rules.trim());
            out.push_str("\n\n");
        }
        let history = self.group_history.lock().unwrap().get(&ev.peer_id).cloned().unwrap_or_default();
        if history.len() > 1 {
            out.push_str("[Chat history begins]\n");
            for h in history.iter().take(history.len() - 1) {
                out.push_str(&format!("[{}] {}\n", h.sender, h.content));
            }
            out.push_str("[Chat history ends]\n[Current message]\n");
        }
        out.push_str(&format!("[{}] {}", display_sender(ev), body));
        out
    }

    // ---- 出站发送与限流补发 ----

    fn next_seq() -> u32 {
        rand::thread_rng().gen_range(0..65536u32)
    }

    fn message_ref(&self, scope: ScopeKind, peer_id: &str, explicit_msg_id: Option<&str>, allow_event: bool) -> protocol::ReplyRef {
        resolve_reply(scope, peer_id, explicit_msg_id, &self.cache, &self.limiter, allow_event)
    }

    /// 限流 / 风控时把出站消息暂存进持久化队列；永久错误直接丢弃，不排队。
    ///
    /// 入队后唤醒补发任务；`QqPayload` 保存原 `msg_id + msg_seq`，
    /// 补发时沿用该组合，平台据此去重，避免「实际已送达但返回限流」造成重复消息。
    fn enqueue_on_rate_limit(&self, payload: QqPayload, err: &str) {
        if self.outbox.enqueue(Payload::Qq(payload), err) {
            eprintln!("[qq] 已暂存待风控过后补发（队列 {} 条）", self.outbox.pending_count(Some("qq")));
            self.outbox_notify.notify_one();
        }
    }

    /// 简单直发一段文本（斜杠命令 / 错误提示用）。仍走被动回复限额与降级。
    async fn send_simple(&self, scope: ScopeKind, peer_id: &str, msg_id: &str, text: &str) {
        let r = self.message_ref(scope, peer_id, Some(msg_id), true);
        let seq = Self::next_seq();
        if let Err(e) = self.api.send_text(scope, peer_id, text, &r, seq).await {
            let err = format!("{e:#}");
            eprintln!("[qq] 发送失败：{err}");
            self.enqueue_on_rate_limit(QqPayload {
                scope: scope.as_str().into(),
                target_id: peer_id.to_string(),
                msg_id: r.msg_id.clone(),
                event_id: r.event_id.clone(),
                msg_seq: seq,
                kind: QqPayloadKind::Text { content: text.to_string() },
            }, &err);
        }
    }

    /// 发送一轮结果：文本气泡 → 图片 → 文件。`skip_text` 为 true 表示文本已通过 C2C 流式送达。
    async fn send_outcome(&self, scope: ScopeKind, peer_id: &str, msg_id: &str, out: &crate::chat::TurnOutcome, skip_text: bool) -> Result<()> {
        if out.silent { return Ok(()); }
        let display = self.service.display();
        let bubbles = if skip_text {
            Vec::new()
        } else {
            prepare_bubbles(&out.text, display.strip_trailing_punctuation, display.split_double_newline, display.max_bubbles)
        };

        // 1) 文本气泡（每条再按字符上限分片）
        for bubble in bubbles {
            for chunk in chunk_text(&bubble, self.cfg.text_chunk_limit.max(100)) {
                if chunk.trim().is_empty() { continue; }
                let r = self.message_ref(scope, peer_id, Some(msg_id), true);
                let seq = Self::next_seq();
                if let Err(e) = self.api.send_text(scope, peer_id, &chunk, &r, seq).await {
                    let err = format!("{e:#}");
                    eprintln!("[qq] 文本发送失败：{err}");
                    self.enqueue_on_rate_limit(QqPayload {
                        scope: scope.as_str().into(),
                        target_id: peer_id.to_string(),
                        msg_id: r.msg_id.clone(),
                        event_id: r.event_id.clone(),
                        msg_seq: seq,
                        kind: QqPayloadKind::Text { content: chunk },
                    }, &err);
                }
            }
        }

        // 2) 图片：SVG 栅格化成 JPG（按分辨率 + 缓存），其它图片直接发
        let mut sent_images = 0usize;
        for path in &out.image_paths {
            if sent_images >= 4 { break; }
            let ext = reply::ext_lower(path);
            let bytes: Vec<u8> = if ext == "svg" {
                match self.render_svg_file(path, &display.image_resolution).await {
                    Ok(b) => b,
                    Err(e) => {
                        eprintln!("[qq] SVG 渲染失败 {}：{e:#}", path.display());
                        self.send_fallback_text(scope, peer_id, msg_id, &format!("图片生成了但渲染失败：{}", file_name_of(path))).await;
                        continue;
                    }
                }
            } else if ext == "html" {
                // 历史路径：若 image_paths 里出现 html，按文件发送
                match self.send_file_path(scope, peer_id, msg_id, path, &display.file_ext_whitelist).await {
                    Ok(_) => { sent_images += 1; }
                    Err(e) => eprintln!("[qq] HTML 文件发送失败：{e:#}"),
                }
                continue;
            } else {
                match tokio::fs::read(path).await {
                    Ok(b) => b,
                    Err(e) => { eprintln!("[qq] 读取图片失败 {}：{e}", path.display()); continue; }
                }
            };
            let r = self.message_ref(scope, peer_id, Some(msg_id), false);
            let seq = Self::next_seq();
            match self.api.send_image(scope, peer_id, &bytes, &r, seq).await {
                Ok(_) => { sent_images += 1; }
                Err(e) => {
                    let err = format!("{e:#}");
                    eprintln!("[qq] 图片发送失败 {}：{err}", path.display());
                    self.enqueue_on_rate_limit(QqPayload {
                        scope: scope.as_str().into(),
                        target_id: peer_id.to_string(),
                        msg_id: r.msg_id.clone(),
                        event_id: r.event_id.clone(),
                        msg_seq: seq,
                        kind: QqPayloadKind::Image { path: path.to_string_lossy().to_string() },
                    }, &err);
                }
            }
        }

        // 3) 文件：file[] 与 image[type=html]
        let mut sent_files = 0usize;
        for path in &out.file_paths {
            if sent_files >= self.cfg.file_max_per_turn.max(1) { break; }
            match self.send_file_path(scope, peer_id, msg_id, path, &display.file_ext_whitelist).await {
                Ok(()) => { sent_files += 1; }
                Err(e) => {
                    eprintln!("[qq] 文件发送失败 {}：{e:#}", path.display());
                    self.send_fallback_text(scope, peer_id, msg_id, &format!("文件已生成：{}（发送失败）", file_name_of(path))).await;
                }
            }
        }
        Ok(())
    }

    async fn send_fallback_text(&self, scope: ScopeKind, peer_id: &str, msg_id: &str, text: &str) {
        self.send_simple(scope, peer_id, msg_id, text).await;
    }

    async fn send_file_path(&self, scope: ScopeKind, peer_id: &str, msg_id: &str, path: &Path, whitelist: &[String]) -> Result<()> {
        let ext = reply::ext_lower(path);
        if !file_ext_allowed(&ext, whitelist) {
            anyhow::bail!("扩展名 .{ext} 不在发送白名单内");
        }
        let meta = tokio::fs::metadata(path).await.map_err(|e| anyhow!("读取文件失败：{e}"))?;
        if meta.len() > 20 * 1024 * 1024 {
            anyhow::bail!("文件超过 20MB 上传上限");
        }
        let bytes = tokio::fs::read(path).await.map_err(|e| anyhow!("读取文件失败：{e}"))?;
        let name = file_name_of(path);
        let r = self.message_ref(scope, peer_id, Some(msg_id), false);
        let seq = Self::next_seq();
        if let Err(e) = self.api.send_file(scope, peer_id, &bytes, &name, &r, seq).await {
            let err = format!("{e:#}");
            self.enqueue_on_rate_limit(QqPayload {
                scope: scope.as_str().into(),
                target_id: peer_id.to_string(),
                msg_id: r.msg_id.clone(),
                event_id: r.event_id.clone(),
                msg_seq: seq,
                kind: QqPayloadKind::File { path: path.to_string_lossy().to_string(), name },
            }, &err);
            return Err(e);
        }
        Ok(())
    }

    /// 渲染 SVG 文件为 JPG：带 `images/jpg/<hash>-<res>.jpg` 缓存；4K 图过大时自动降档。
    async fn render_svg_file(&self, svg_path: &Path, resolution: &str) -> Result<Vec<u8>> {
        use sha2::{Digest, Sha256};
        let svg = tokio::fs::read_to_string(svg_path).await.map_err(|e| anyhow!("读取 SVG 失败：{e}"))?;
        let mut hasher = Sha256::new();
        hasher.update(svg.as_bytes());
        let hash = format!("{:x}", hasher.finalize());
        let hash12 = &hash[..12];
        let images_dir = svg_path.parent().ok_or_else(|| anyhow!("SVG 路径异常"))?;
        let cache_dir = images_dir.join("jpg");
        let font_path = if self.cfg.font_path.trim().is_empty() { None } else { Some(self.cfg.font_path.as_str()) };
        let mut res = crate::service::normalize_resolution(resolution).unwrap_or("1080p").to_string();
        loop {
            // 文件名带 -w：按宽度+原比例输出，与旧版 16:9 居中画布的缓存区分开。
            let cache_path = cache_dir.join(format!("{hash12}-{res}-w.jpg"));
            if let Ok(bytes) = tokio::fs::read(&cache_path).await {
                if !bytes.is_empty() { return Ok(bytes); }
            }
            // resvg 是 CPU 密集的同步操作，放到阻塞线程避免卡住运行时。
            let svg2 = svg.clone();
            let res2 = res.clone();
            let fp = font_path.map(|s| s.to_string());
            let jpg = tokio::task::spawn_blocking(move || svg_to_jpg(&svg2, &res2, fp.as_deref())).await
                .map_err(|e| anyhow!("渲染任务失败：{e}"))??;
            if jpg.len() > 5 * 1024 * 1024 && res != "1080p" {
                // 超大 JPG：降一档重渲染（4K→2K→1080p）。
                res = match res.as_str() { "4K" => "2K".into(), "2K" => "1080p".into(), _ => "1080p".into() };
                continue;
            }
            let _ = tokio::fs::create_dir_all(&cache_dir).await;
            let tmp = cache_dir.join(format!("{hash12}-{res}-w.tmp"));
            if tokio::fs::write(&tmp, &jpg).await.is_ok() {
                let _ = tokio::fs::rename(&tmp, &cache_path).await;
            }
            return Ok(jpg);
        }
    }

    // ---- 斜杠命令 ----

    /// 处理已知斜杠命令，返回要直发回 QQ 的文本；未知命令返回 None（交给模型）。
    async fn handle_command(self: &Arc<Self>, ev: &InboundEvent, content: &str) -> Option<String> {
        let mut it = content.split_whitespace();
        let cmd = it.next().unwrap_or("");
        let rest = it.collect::<Vec<_>>().join(" ");
        let scope = ev.kind;
        let peer_key = Bindings::peer_key(&ev.app_id, scope.as_str(), &ev.peer_id);
        let instance = self.bindings.get(&peer_key).map(|b| b.instance_id)
            .unwrap_or_else(|| format!("{}@{}", if scope == ScopeKind::Group { &self.cfg.group_template } else { &self.cfg.bot_template }, CompanionService::peer_hash(&ev.app_id, scope.as_str(), &ev.peer_id)));
        match cmd {
            "/help" => Some(
                "可用命令：\n/new 清空当前会话记忆\n/stop 停止当前生成\n/status 查看状态\n/whoami 查看 openid\n/bot-ping 延迟检测\n\n群管理（管理员）：/mute /unmute /rule [群规]".to_string()
            ),
            "/new" | "/reset" | "/clear" => {
                if let Err(e) = self.service.reset(&instance).await {
                    return Some(format!("重置失败：{e}"));
                }
                Some("好的，当前会话的记忆已经清空，我们重新开始聊吧。".to_string())
            }
            "/stop" => {
                let busy = self.service.abort(&instance).await;
                Some(if busy { "已停止当前生成。".to_string() } else { "当前没有正在生成的内容。".to_string() })
            }
            "/status" => match self.service.status(&instance).await {
                Ok(st) => Some(format!(
                    "角色：{}\n会话消息：{} 条\n模型：{}\n实例：{}",
                    st.get("character").and_then(|v| v.as_str()).unwrap_or(""),
                    st.get("messages").and_then(|v| v.as_u64()).unwrap_or(0),
                    st.get("model").and_then(|v| v.as_str()).unwrap_or(""),
                    instance,
                )),
                Err(e) => Some(format!("查询失败：{e}")),
            },
            "/whoami" | "/bot-me" => Some(if scope == ScopeKind::Group {
                format!("你的 member_openid：{}\n本群 group_openid：{}\n\n把这两串 ID 交给管理员可配置白名单 / 群管理员。", ev.sender_id, ev.peer_id)
            } else {
                format!("你的 user_openid：{}\n\n把这串 ID 交给管理员可加入私聊白名单。", ev.sender_id)
            }),
            "/bot-ping" => Some(format!("pong\n传输：QQ 网关正常\n实例：{instance}")),
            "/mute" | "/unmute" => {
                if scope != ScopeKind::Group {
                    return Some("该命令只能在群聊中使用。".to_string());
                }
                if !self.is_group_admin(&ev.peer_id, &ev.sender_id) {
                    return Some("只有本群管理员可以使用这个命令。".to_string());
                }
                let muted = cmd == "/mute";
                self.bindings.set_group_muted(&ev.peer_id, muted);
                Some(if muted { "好的，本群已静默（仍会记录群历史，/unmute 恢复）。".to_string() } else { "好的，本群已恢复回复。".to_string() })
            }
            "/rule" => {
                if scope != ScopeKind::Group {
                    return Some("该命令只能在群聊中使用。".to_string());
                }
                if !self.is_group_admin(&ev.peer_id, &ev.sender_id) {
                    return Some("只有本群管理员可以使用这个命令。".to_string());
                }
                if rest.trim().is_empty() {
                    let cur = self.bindings.group(&ev.peer_id).rules;
                    return Some(if cur.trim().is_empty() { "当前还没有设置群规。用法：/rule 群规内容".to_string() } else { format!("当前群规：\n{cur}") });
                }
                self.bindings.set_group_rules(&ev.peer_id, rest.trim());
                Some("群规已更新，之后的群聊会按新群规执行。".to_string())
            }
            _ => None,
        }
    }
}

// ---- 辅助函数 ----

/// 群聊发送者标签：优先用昵称，附加 openid 前 8 位以便区分同名。
fn display_sender(ev: &InboundEvent) -> String {
    let name = ev.sender_name.clone().filter(|s| !s.trim().is_empty())
        .unwrap_or_else(|| short_id(&ev.sender_id));
    format!("{} ({})", name, short_id(&ev.sender_id))
}

/// 日志 / 提示词用的短 id（只取前 8 位，不输出完整 openid）。
fn short_id(id: &str) -> String {
    id.chars().take(8).collect()
}

/// 状态回显用的 AppID 掩码：只留首尾若干字符，避免泄露完整凭证标识。
fn mask_app_id(id: &str) -> String {
    let chars: Vec<char> = id.chars().collect();
    if chars.len() <= 6 { return "…".into(); }
    format!("{}…{}", chars[..3].iter().collect::<String>(), chars[chars.len() - 2..].iter().collect::<String>())
}

/// 取文件名（用于下载失败提示与文件发送名）。
fn file_name_of(path: &Path) -> String {
    path.file_name().and_then(|n| n.to_str()).unwrap_or("file").to_string()
}

// ---- 对外句柄 ----

/// 对外的机器人句柄：持有取消令牌与网关任务，供 API 查状态 / 绑定 / 关停。
pub struct QqHandle {
    /// 共享运行时状态（含队列、绑定、限流器）。
    pub state: Arc<QqState>,
    cancel: CancelToken,
    task: AsyncMutex<Option<tokio::task::JoinHandle<()>>>,
}

impl QqHandle {
    /// 网关是否处于已连接（READY / RESUMED）状态。
    pub fn is_connected(&self) -> bool { self.state.connected.load(Ordering::SeqCst) }

    /// 该句柄使用的 AppID（重新扫码换绑后据此判断是否需要重启通道）。
    pub fn app_id(&self) -> String { self.state.cfg.app_id.clone() }

    /// 状态 JSON（令牌 / 密钥绝不出现在这里）。
    pub fn status_json(&self) -> Value {
        let cfg = &self.state.cfg;
        json!({
            "enabled": true,
            "connected": self.is_connected(),
            "app_id_masked": mask_app_id(&cfg.app_id),
            "bindings": self.state.bindings.list_json().len(),
            "api_base": cfg.api_base,
            "c2c_mode": cfg.c2c_mode,
            "group_mode": cfg.group_mode,
            "require_mention": cfg.require_mention,
            "outbox_pending": self.state.outbox.pending_count(Some("qq")),
            "last_error": self.state.last_error.lock().unwrap().clone(),
        })
    }

    /// 待补发队列句柄（管理台查看 / 手动重试 / 清空）。
    pub fn outbox(&self) -> Arc<Outbox> { self.state.outbox.clone() }

    /// 待补发队列唤醒句柄（手动重试后立即触发补发）。
    pub fn outbox_notify(&self) -> Arc<tokio::sync::Notify> { self.state.outbox_notify.clone() }

    /// 绑定列表（openid 脱敏）。
    pub fn bindings_list(&self) -> Vec<Value> { self.state.bindings.list_json() }

    /// PATCH 绑定（别名 / 启用 / 模板说明）。
    pub fn bindings_update(&self, peer_key: &str, patch: &Value) -> Result<Value> {
        self.state.bindings.update(peer_key, patch).map_err(|e| e)
    }

    /// 关停网关并等待任务退出。
    pub async fn shutdown(&self) {
        self.cancel.cancel();
        if let Some(t) = self.task.lock().await.take() {
            let _ = tokio::time::timeout(Duration::from_secs(3), t).await;
        }
    }
}

// ---- 启动与生命周期 ----

/// 启动 QQ 机器人：校验凭证、构建协议客户端、启动网关与事件消费任务。
///
/// `--serve` 全量服务下由入口直接调用，不再检查旧 `[qq].enabled`；缺少凭证时返回错误，
/// 由调用方记录告警并继续提供本地 API。启动时读回 `outbox_qq.json` 并拉起补发任务，
/// 与网关共用同一取消令牌，重启后自动续发上次未送达的消息。
pub async fn start(service: Arc<CompanionService>) -> Result<Arc<QqHandle>> {
    let cfg = service.effective_qq_config();
    if cfg.app_id.trim().is_empty() || cfg.app_secret.trim().is_empty() {
        anyhow::bail!("缺少 QQ 凭证：在 config.toml 的 [qq] 填 app_id/app_secret，或设置环境变量 QQBOT_APP_ID / QQBOT_APP_SECRET");
    }
    let tokens = Arc::new(TokenManager::new(&cfg.app_id, &cfg.app_secret, &cfg.token_base_url));
    let api = Arc::new(QqApi::new(&cfg.app_id, &cfg.api_base, tokens.clone(), cfg.markdown_support));
    let bindings = Bindings::load(service.data_dir().join("qq_bindings.json"));
    let outbox = Arc::new(Outbox::file(service.data_dir().join("outbox_qq.json"), service.config.outbox.clone()));
    let outbox_notify = Arc::new(tokio::sync::Notify::new());
    let pending = outbox.pending_count(Some("qq"));
    if pending > 0 {
        eprintln!("[qq] 恢复上次未补发的消息 {pending} 条");
    }
    let state = Arc::new(QqState::new(
        service.clone(), cfg.clone(), bindings, tokens.clone(), api,
        outbox, outbox_notify,
    ));

    // 预建两个模板角色（只读模板：qqBot 私聊形象 / qqGroup 群聊与群管理）
    if let Err(e) = service.ensure_template(&cfg.bot_template) {
        eprintln!("[qq] 创建模板角色失败：{e:#}");
    }
    if let Err(e) = service.ensure_template(&cfg.group_template) {
        eprintln!("[qq] 创建模板角色失败：{e:#}");
    }

    // 闲置实例回收后台任务
    service.clone().spawn_evictor();

    let cancel = CancelToken::new();
    // 限流 / 风控补发任务：与网关同生命周期，重启后自动续发 outbox.json 里的待发消息。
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
                let Payload::Qq(p) = item.payload else { anyhow::bail!("非 QQ 待发消息"); };
                let scope = if p.scope == "group" { ScopeKind::Group } else { ScopeKind::C2c };
                let reply = protocol::ReplyRef { msg_id: p.msg_id.clone(), event_id: p.event_id.clone() };
                // 补发严格复用入队时的 msg_id + msg_seq：QQ 按该组合去重，
                // 防止「网关已受理但响应超时/限流」导致用户收到重复消息。
                match &p.kind {
                    QqPayloadKind::Text { content } => {
                        st.api.send_text(scope, &p.target_id, content, &reply, p.msg_seq).await.map(|_| ())
                    }
                    QqPayloadKind::Image { path } => {
                        let bytes = tokio::fs::read(path).await?;
                        st.api.send_image(scope, &p.target_id, &bytes, &reply, p.msg_seq).await.map(|_| ())
                    }
                    QqPayloadKind::File { path, name } => {
                        let bytes = tokio::fs::read(path).await?;
                        st.api.send_file(scope, &p.target_id, &bytes, name, &reply, p.msg_seq).await.map(|_| ())
                    }
                }
            }
        },
    );
    let (tx, mut rx) = tokio::sync::mpsc::unbounded_channel();
    let gw_opts = GatewayOptions {
        app_id: cfg.app_id.clone(),
        gateway_url_override: None,
        tokens,
        api_base: cfg.api_base.clone(),
        intents: DEFAULT_INTENTS,
        tx,
        cancel: cancel.clone(),
        session_store: SessionStore::file(service.data_dir().join("qqbot_session.json"), &cfg.app_id),
    };
    let st_gw = state.clone();
    let gw_task = tokio::spawn(async move {
        if let Err(e) = protocol::run_gateway(gw_opts).await {
            let msg = format!("{e:#}");
            eprintln!("[qq] 网关退出：{msg}");
            st_gw.connected.store(false, Ordering::SeqCst);
            st_gw.set_error(Some(msg));
        }
    });

    let st_ev = state.clone();
    let cancel_ev = cancel.clone();
    tokio::spawn(async move {
        loop {
            tokio::select! {
                _ = cancel_ev.cancelled() => break,
                ev = rx.recv() => {
                    let Some(ev) = ev else { break };
                    match ev {
                        GatewayEvent::Ready | GatewayEvent::Resumed => { st_ev.set_connected(true); }
                        GatewayEvent::Disconnected { code, reason, fatal } => {
                            st_ev.connected.store(false, Ordering::SeqCst);
                            if fatal {
                                st_ev.set_error(Some(format!("关闭码 {code}：{reason}")));
                            } else {
                                st_ev.set_error(Some(format!("连接断开 {code}：{reason}")));
                            }
                        }
                        GatewayEvent::Message(ev) => {
                            let st = st_ev.clone();
                            tokio::spawn(async move { st.handle_inbound(ev).await; });
                        }
                        GatewayEvent::Other(t, d) => {
                            // 群生命周期事件（M4b）：只做记录与绑定状态维护。
                            match t.as_str() {
                                "GROUP_ADD_ROBOT" => {
                                    let gid = d.get("group_openid").and_then(|v| v.as_str()).unwrap_or("");
                                    eprintln!("[qq] 机器人被加入群 {}（等待首次 @ 消息创建会话实例）", short_id(gid));
                                }
                                "GROUP_DEL_ROBOT" => {
                                    let gid = d.get("group_openid").and_then(|v| v.as_str()).unwrap_or("");
                                    let n = st_ev.bindings.disable_group(gid);
                                    eprintln!("[qq] 机器人被移出群 {}，已停用 {} 条绑定", short_id(gid), n);
                                }
                                "GROUP_MSG_REJECT" | "C2C_MSG_REJECT" => {
                                    if st_ev.cfg.debug { eprintln!("[qq] 消息被平台拒收：{t}"); }
                                }
                                other => {
                                    if st_ev.cfg.debug { eprintln!("[qq] 网关事件 {other}"); }
                                }
                            }
                        }
                    }
                }
            }
        }
    });

    Ok(Arc::new(QqHandle {
        state,
        cancel,
        task: AsyncMutex::new(Some(gw_task)),
    }))
}

// ---- 单测 ----

#[cfg(test)]
mod tests {
    use super::*;
    use crate::config::Config;

    fn setup() -> (Arc<QqState>, tempfile::TempDir) {
        let dir = tempfile::tempdir().unwrap();
        let mut cfg = Config::default();
        cfg.app.data_dir = dir.path().join("data").to_string_lossy().to_string();
        cfg.app.plugins_dir = dir.path().join("no-plugins").to_string_lossy().to_string();
        cfg.app.plugin_paths = vec![dir.path().join("no-plugins").to_string_lossy().to_string()];
        cfg.api.api_key = "sk-test".into();
        cfg.qq.app_id = "app1".into();
        cfg.qq.group_admins.insert("G1".into(), vec!["ADMIN1".into()]);
        let service = CompanionService::new(cfg.clone()).unwrap();
        let bindings = Bindings::load(dir.path().join("qq_bindings.json"));
        let tokens = Arc::new(TokenManager::new("app1", "sec", "http://127.0.0.1:1"));
        let api = Arc::new(QqApi::new("app1", "http://127.0.0.1:1", tokens.clone(), false));
        let state = Arc::new(QqState::new(service, cfg.qq, bindings, tokens, api,
            Arc::new(Outbox::memory(crate::outbox::OutboxConfig::default())),
            Arc::new(tokio::sync::Notify::new())));
        (state, dir)
    }

    #[test]
    fn rate_limited_outbound_is_queued_permanently_dropped() {
        let (state, _dir) = setup();
        let mk = || QqPayload {
            scope: "c2c".into(), target_id: "U1".into(),
            msg_id: Some("M1".into()), event_id: None, msg_seq: 42,
            kind: QqPayloadKind::Text { content: "你好".into() },
        };
        state.enqueue_on_rate_limit(mk(), "QQ API POST /messages 失败：HTTP 429 {\"err_code\":40034100}");
        assert_eq!(state.outbox.pending_count(Some("qq")), 1);
        state.enqueue_on_rate_limit(mk(), "HTTP 400 {\"err_code\":40054013}");
        assert_eq!(state.outbox.pending_count(Some("qq")), 1, "永久错误不应入队");
    }

    fn group_event(sender: &str, name: &str, content: &str) -> InboundEvent {
        InboundEvent {
            kind: ScopeKind::Group,
            app_id: "app1".into(),
            sender_id: sender.into(),
            sender_name: Some(name.into()),
            peer_id: "G1".into(),
            message_id: "m1".into(),
            content: content.into(),
            attachments: Vec::new(),
            timestamp: String::new(),
            seq: None,
            mention_me: true,
            mention_all: false,
            raw: json!({ "author": { "member_openid": sender } }),
        }
    }

    #[tokio::test]
    async fn group_admin_commands_respect_admins_mute_and_rules() {
        let (state, _dir) = setup();
        // 普通成员不能静默 / 改群规
        let r = state.handle_command(&group_event("USER1", "小明", "/mute"), "/mute").await.unwrap();
        assert!(r.contains("只有本群管理员"), "{r}");
        assert!(!state.bindings.group("G1").muted);
        let r = state.handle_command(&group_event("USER1", "小明", "/rule x"), "/rule x").await.unwrap();
        assert!(r.contains("只有本群管理员"), "{r}");
        assert!(state.bindings.group("G1").rules.is_empty());

        // 管理员 /mute → 静默；/rule 设置并回显；/unmute 恢复
        let admin = group_event("ADMIN1", "群主", "/mute");
        let r = state.handle_command(&admin, "/mute").await.unwrap();
        assert!(r.contains("静默"), "{r}");
        assert!(state.bindings.group("G1").muted);
        let r = state.handle_command(&admin, "/rule 不许刷屏 / 不吵架").await.unwrap();
        assert!(r.contains("群规已更新"), "{r}");
        assert_eq!(state.bindings.group("G1").rules, "不许刷屏 / 不吵架");
        let r = state.handle_command(&admin, "/rule").await.unwrap();
        assert!(r.contains("不许刷屏 / 不吵架"), "{r}");
        let r = state.handle_command(&admin, "/unmute").await.unwrap();
        assert!(r.contains("恢复"), "{r}");
        assert!(!state.bindings.group("G1").muted);

        // 公开命令：/whoami 返回 member_openid 与 group_openid
        let r = state.handle_command(&group_event("USER1", "小明", "/whoami"), "/whoami").await.unwrap();
        assert!(r.contains("USER1") && r.contains("G1"), "{r}");
        // 私聊不支持 /mute
        let mut c2c = group_event("U9", "小明", "/mute");
        c2c.kind = ScopeKind::C2c;
        c2c.peer_id = "U9".into();
        let r = state.handle_command(&c2c, "/mute").await.unwrap();
        assert!(r.contains("群聊"), "{r}");
        // 未知命令返回 None → 交给模型
        assert!(state.handle_command(&group_event("USER1", "小明", "/表情 你好"), "/表情 你好").await.is_none());
    }

    #[test]
    fn group_agent_text_carries_rules_history_and_sender_tag() {
        let (state, _dir) = setup();
        state.bindings.set_group_rules("G1", "不许剧透");
        {
            let mut hist = state.group_history.lock().unwrap();
            hist.insert("G1".into(), VecDeque::from([
                HistoryLine { sender: "小明 (USER1)".into(), content: "早安".into() },
                HistoryLine { sender: "小红 (USER2)".into(), content: "在吗".into() },
            ]));
        }
        let ev = group_event("USER2", "小红", "在吗");
        let settings = state.bindings.group("G1");
        let text = state.build_agent_text(&ev, "在吗", &settings);
        assert!(text.contains("[Group rules]\n不许剧透"), "{text}");
        assert!(text.contains("[Chat history begins]"), "{text}");
        assert!(text.contains("[小明 (USER1)] 早安"), "{text}");
        assert!(text.contains("[Current message]"), "{text}");
        assert!(text.contains("[小红 (USER2)] 在吗"), "当前消息应带发送者标签：{text}");
        assert_eq!(text.matches("在吗").count(), 1, "当前消息不应在历史里重复出现：{text}");
    }

    /// 连续两条私聊消息在合并窗口内只跑一轮模型、只回一次，历史里两条用户消息都保留。
    #[tokio::test]
    async fn consecutive_c2c_messages_merge_into_one_turn() {
        use axum::{extract::State, routing::post, Json, Router};
        let dir = tempfile::tempdir().unwrap();
        let seen = Arc::new(StdMutex::new(Vec::<Value>::new()));
        async fn mock_chat(State(seen): State<Arc<StdMutex<Vec<Value>>>>, Json(body): Json<Value>) -> Json<Value> {
            seen.lock().unwrap().push(body);
            Json(json!({
                "choices": [{ "message": { "role": "assistant", "content": "{\"text\":\"收到啦\",\"silent\":false}" }, "finish_reason": "stop" }]
            }))
        }
        let app = Router::new().route("/v1/chat/completions", post(mock_chat)).with_state(seen.clone());
        let listener = tokio::net::TcpListener::bind("127.0.0.1:0").await.unwrap();
        let addr = listener.local_addr().unwrap();
        tokio::spawn(async move { let _ = axum::serve(listener, app).await; });

        let mut cfg = Config::default();
        cfg.app.data_dir = dir.path().join("data").to_string_lossy().to_string();
        cfg.app.plugins_dir = dir.path().join("no-plugins").to_string_lossy().to_string();
        cfg.app.plugin_paths = vec![dir.path().join("no-plugins").to_string_lossy().to_string()];
        cfg.api.base_url = format!("http://{addr}/v1");
        cfg.api.api_key = "sk-test".into();
        cfg.api.model = "mock".into();
        cfg.api.stream = false;
        cfg.qq.streaming = false;
        cfg.qq.c2c_mode = "open".into();
        cfg.qq.rate_per_sender = 30;
        let service = CompanionService::new(cfg.clone()).unwrap();
        let bindings = Bindings::load(dir.path().join("qq_bindings.json"));
        let tokens = Arc::new(TokenManager::new("app1", "sec", "http://127.0.0.1:1"));
        let api = Arc::new(QqApi::new("app1", "http://127.0.0.1:1", tokens.clone(), false));
        let state = Arc::new(QqState::new(service.clone(), cfg.qq, bindings, tokens, api,
            Arc::new(Outbox::memory(crate::outbox::OutboxConfig::default())),
            Arc::new(tokio::sync::Notify::new())));

        let make = |id: &str, content: &str| {
            let mut ev = group_event("U1", "", content);
            ev.kind = ScopeKind::C2c;
            ev.peer_id = "U1".into();
            ev.message_id = id.into();
            ev
        };
        // 快速连发两条（间隔远小于 BATCH_QUIET）
        state.handle_inbound(make("m1", "可以")).await;
        state.handle_inbound(make("m2", "把你当猪脚饭卖了")).await;
        let instance = state.bindings.get(&Bindings::peer_key("app1", "c2c", "U1"))
            .expect("应已创建绑定").instance_id;

        let mut session = None;
        for _ in 0..100 {
            tokio::time::sleep(Duration::from_millis(50)).await;
            if let Ok(s) = service.store.load_session(&instance) {
                if s.messages.iter().any(|m| m.get("role").and_then(|r| r.as_str()) == Some("assistant")) {
                    session = Some(s);
                    break;
                }
            }
        }
        let session = session.expect("合并后应完成一轮回复");
        let users: Vec<&str> = session.messages.iter()
            .filter(|m| m.get("role").and_then(|r| r.as_str()) == Some("user"))
            .filter_map(|m| m.get("content").and_then(|c| c.as_str()))
            .collect();
        assert_eq!(users, vec!["可以", "把你当猪脚饭卖了"]);
        assert!(session.messages.iter().any(|m| m.get("role").and_then(|r| r.as_str()) == Some("assistant") && m.get("content").and_then(|c| c.as_str()) == Some("收到啦")));
        assert_eq!(seen.lock().unwrap().len(), 1, "两条连续消息只应发起一次模型请求");
    }

    #[test]
    fn c2c_agent_text_is_plain_and_includes_voice_asr() {
        let (state, _dir) = setup();
        let mut ev = group_event("U1", "", "");
        ev.kind = ScopeKind::C2c;
        ev.peer_id = "U1".into();
        ev.content = "听听这个".into();
        ev.attachments = vec![protocol::InboundAttachment {
            content_type: "voice".into(), asr_refer_text: Some("今天天气不错".into()), ..Default::default()
        }];
        let settings = Default::default();
        let text = state.build_agent_text(&ev, "听听这个", &settings);
        assert!(text.starts_with("听听这个"), "{text}");
        assert!(text.contains("[语音] 今天天气不错"), "{text}");
        assert!(!text.contains("[Chat history"), "私聊不应带群历史：{text}");
    }
}
