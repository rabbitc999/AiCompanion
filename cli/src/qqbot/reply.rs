//! QQ 出站辅助：显示策略（末尾标点 / 双换行多气泡）、分片、被动回复限额、msgId 缓存、
//! C2C 流式发送与 SVG → JPG 栅格化（含标签配对修复）。
//! 除流式发送器外都是纯逻辑或只依赖进程内状态，方便单测。

use super::protocol::{ReplyRef, ScopeKind};
use crate::outbox::{Outbox, Payload, QqPayload, QqPayloadKind};
use anyhow::{anyhow, Result};
use std::collections::{HashMap, VecDeque};
use std::sync::{Arc, Mutex};
use std::time::{Duration, Instant};

// ---- 显示策略与分片 ----

/// 被剥离的句末标点：与手机端 `ChatDisplayPolicy.TRAILING_MARKS` 完全一致。
pub const TRAILING_MARKS: &[char] = &[
    '。', '．', '.', '！', '!', '？', '?', '…', '～', '~',
    '，', ',', '、', '；', ';', '：', ':',
];

/// 去掉正文末尾的空白与连续句末标点（只在发送前对每条气泡做，不改库里的原文）。
/// 「好的。！ 」→「好的」；正文中间与代码块里的标点不动。
pub fn strip_trailing_punctuation(text: &str) -> String {
    let mut chars: Vec<char> = text.chars().collect();
    while let Some(&c) = chars.last() {
        if c.is_whitespace() || TRAILING_MARKS.contains(&c) {
            chars.pop();
        } else {
            break;
        }
    }
    chars.into_iter().collect()
}

/// 按显示策略把模型正文变成待发送气泡：
/// - `split=true`：空行（双换行）拆成多条气泡（围栏代码块内不拆，溢出并回最后一条，对齐 `BubbleSplitter`）；
/// - `strip=true`：每条气泡去掉末尾标点；若整条只有标点则保留原样避免发空消息。
pub fn prepare_bubbles(text: &str, strip: bool, split: bool, max_bubbles: usize) -> Vec<String> {
    let trimmed = text.trim();
    if trimmed.is_empty() { return Vec::new(); }
    let parts: Vec<String> = if split {
        crate::reply::bubbles(trimmed, max_bubbles.max(1))
    } else {
        vec![trimmed.to_string()]
    };
    parts.into_iter().filter_map(|p| {
        let p = p.trim().to_string();
        if p.is_empty() { return None; }
        if strip {
            let s = strip_trailing_punctuation(&p);
            if s.trim().is_empty() { Some(p) } else { Some(s) }
        } else {
            Some(p)
        }
    }).collect()
}

/// 把单条气泡按字符上限切分成多段；优先在换行处切，围栏代码块内不拦腰截断；
/// 超长单行按字符硬切。
pub fn chunk_text(text: &str, limit: usize) -> Vec<String> {
    let limit = limit.max(50);
    if text.chars().count() <= limit { return vec![text.to_string()]; }
    let mut out = Vec::new();
    let mut cur = String::new();
    let mut cur_len = 0usize;
    let mut in_fence = false;

    fn flush(cur: &mut String, cur_len: &mut usize, out: &mut Vec<String>) {
        let t = cur.trim_end().to_string();
        if !t.is_empty() { out.push(t); }
        cur.clear();
        *cur_len = 0;
    }

    for line in text.lines() {
        let trimmed = line.trim_start();
        if trimmed.starts_with("```") { in_fence = !in_fence; }
        let line_chars = line.chars().count();
        let need_nl = if cur.is_empty() { 0 } else { 1 };
        if cur_len + need_nl + line_chars > limit && !cur.is_empty() {
            // 在代码块里也允许按行切（否则单个代码块超过上限无法发送）。
            flush(&mut cur, &mut cur_len, &mut out);
        }
        if line_chars > limit {
            // 超长单行：按字符硬切。
            if !cur.is_empty() { flush(&mut cur, &mut cur_len, &mut out); }
            let mut buf = String::new();
            let mut n = 0;
            for ch in line.chars() {
                buf.push(ch);
                n += 1;
                if n >= limit {
                    out.push(std::mem::take(&mut buf));
                    n = 0;
                }
            }
            if !buf.is_empty() { cur = buf; cur_len = n; }
            continue;
        }
        if !cur.is_empty() { cur.push('\n'); cur_len += 1; }
        cur.push_str(line);
        cur_len += line_chars;
    }
    flush(&mut cur, &mut cur_len, &mut out);
    if out.is_empty() { vec![text.to_string()] } else { out }
}

// ---- 限流与被动回复配额 ----

/// 滑动窗口限流器：sender / group(peer) / global 三层，默认每分钟各自上限。
/// 三层在同一个锁内原子检查，全部通过才记账（任一层超限不会占用其它层的额度）。
pub struct RateLimiter {
    max_sender: usize,
    max_group: usize,
    max_global: usize,
    per: Duration,
    state: Mutex<RateState>,
}

#[derive(Default)]
struct RateState {
    sender: HashMap<String, VecDeque<Instant>>,
    group: HashMap<String, VecDeque<Instant>>,
    global: VecDeque<Instant>,
}

fn prune(q: &mut VecDeque<Instant>, now: Instant, per: Duration) {
    while let Some(front) = q.front() {
        if now.duration_since(*front) >= per { q.pop_front(); } else { break; }
    }
}

impl RateLimiter {
    /// `per_sender` / `per_group` / `global` 均为「每分钟次数」；≤0 按 1 处理。
    pub fn new(per_sender: usize, per_group: usize, global: usize) -> Self {
        Self {
            max_sender: per_sender.max(1),
            max_group: per_group.max(1),
            max_global: global.max(1),
            per: Duration::from_secs(60),
            state: Mutex::new(RateState::default()),
        }
    }

    /// 三层同时检查；全部未超限才记录并放行，任一超限返回 false（不占其它层额度）。
    pub fn allow(&self, sender_id: &str, group_or_peer: &str) -> bool {
        let now = Instant::now();
        let per = self.per;
        let Ok(mut st) = self.state.lock() else { return true };
        if st.sender.len() > 2000 { st.sender.retain(|_, q| q.back().map(|t| now.duration_since(*t) < per).unwrap_or(false)); }
        if st.group.len() > 2000 { st.group.retain(|_, q| q.back().map(|t| now.duration_since(*t) < per).unwrap_or(false)); }
        prune(&mut st.global, now, per);
        if let Some(q) = st.sender.get_mut(sender_id) { prune(q, now, per); }
        if let Some(q) = st.group.get_mut(group_or_peer) { prune(q, now, per); }
        let sender_len = st.sender.get(sender_id).map(|q| q.len()).unwrap_or(0);
        let group_len = st.group.get(group_or_peer).map(|q| q.len()).unwrap_or(0);
        if st.global.len() >= self.max_global
            || group_len >= self.max_group
            || sender_len >= self.max_sender
        {
            return false;
        }
        st.global.push_back(now);
        st.sender.entry(sender_id.to_string()).or_default().push_back(now);
        st.group.entry(group_or_peer.to_string()).or_default().push_back(now);
        true
    }
}

// ---- C2C 流式发送与限流补发 ----

/// C2C 流式发送器（QQ `stream_messages`）：
/// - 更新必须传**截至当前的全文**（`input_mode=replace`）；
/// - 节流 ≥ 300ms（两次 GENERATING 帧之间）；最终 DONE 帧总是立即发送；
/// - 同一流会话共享 `msg_seq`，`index` 从 0 递增，首帧响应 `id` 作为后续 `stream_msg_id`。
pub struct C2cStream {
    api: Arc<super::protocol::QqApi>,
    openid: String,
    msg_id: String,
    msg_seq: u32,
    index: u32,
    stream_msg_id: Option<String>,
    /// 已成功提交给 QQ 的全文；replace 模式下后续帧必须以此为首前缀（平台「只长不改」）。
    sent_text: String,
    /// 节流窗口内缓存的最新预览，待下个窗口或 DONE 帧发出。
    pending_text: String,
    last_sent_at: Option<Instant>,
    /// 是否至少成功发出过一帧；决定调用方是否需要收尾关闭流。
    pub started: bool,
    /// 是否发送失败；为 true 时调用方应回退静态文本发送，避免重复刷帧。
    pub failed: bool,
    /// 限流时把最终 DONE 全文交给持久化补发队列，避免流式中断丢消息。
    outbox: Option<(Arc<Outbox>, Arc<tokio::sync::Notify>, ScopeKind)>,
}

/// 流式帧最小间隔（QQ 平台建议 ≥300ms）。
pub const STREAM_MIN_INTERVAL: Duration = Duration::from_millis(300);

impl C2cStream {
    /// 为一条入站私聊消息创建流式发送器（`msg_id` 必须是 5 分钟内的入站消息）。
    pub fn new(api: Arc<super::protocol::QqApi>, openid: impl Into<String>, msg_id: impl Into<String>) -> Self {
        use rand::Rng;
        Self {
            api,
            openid: openid.into(),
            msg_id: msg_id.into(),
            msg_seq: rand::thread_rng().gen_range(0..65536u32),
            index: 0,
            stream_msg_id: None,
            sent_text: String::new(),
            pending_text: String::new(),
            last_sent_at: None,
            started: false,
            failed: false,
            outbox: None,
        }
    }

    /// 绑定限流补发队列；流式帧被风控时只把最终全文入队一次（复用同一 `msg_seq` 幂等）。
    pub fn with_outbox(
        mut self,
        outbox: Arc<Outbox>,
        notify: Arc<tokio::sync::Notify>,
        scope: ScopeKind,
    ) -> Self {
        self.outbox = Some((outbox, notify, scope));
        self
    }

    /// 收到新的全文预览：距上次发送 ≥300ms 才发 GENERATING 帧；节流窗口内的更新只记下，
    /// 由下一次更新或最终 DONE 帧带上（DONE 总发全文）。
    ///
    /// 预览若不是已发内容的续写（工具轮次重置 / 空回复重试会清空缓冲），本帧直接跳过，
    /// 不硬发给 QQ（平台会返回 40007「消息内容不可修改」并留下半截流）。
    pub async fn update(&mut self, full_text: &str) {
        if self.failed || full_text.is_empty() || full_text == self.pending_text { return; }
        if !full_text.starts_with(&self.sent_text) { return; }
        self.pending_text = full_text.to_string();
        let due = self.last_sent_at.map(|t| t.elapsed() >= STREAM_MIN_INTERVAL).unwrap_or(true);
        if !due { return; }
        self.flush(&self.pending_text.clone(), 1).await;
    }

    async fn flush(&mut self, text: &str, state: u32) -> bool {
        if self.failed { return false; }
        let idx = self.index;
        match self.api.send_c2c_stream(
            &self.openid, &self.msg_id, self.msg_seq, idx, state, text, self.stream_msg_id.as_deref(),
        ).await {
            Ok(resp) => {
                self.index = idx + 1;
                self.started = true;
                if self.stream_msg_id.is_none() {
                    if let Some(id) = resp.get("id").and_then(|v| v.as_str()) {
                        if !id.is_empty() { self.stream_msg_id = Some(id.to_string()); }
                    }
                }
                self.last_sent_at = Some(Instant::now());
                self.sent_text = text.to_string();
                true
            }
            Err(e) => {
                let err = format!("{e:#}");
                eprintln!("[qq] C2C 流式发送失败：{err}");
                // 只在最终 DONE 帧（state=10）限流时入队完整全文：
                // 中间 GENERATING 帧是增量预览，入队会产生半截消息；最终帧复用同一 msg_seq 幂等补发。
                if state == 10 {
                    if let Some((outbox, notify, scope)) = &self.outbox {
                        let queued = outbox.enqueue(Payload::Qq(QqPayload {
                            scope: scope.as_str().into(),
                            target_id: self.openid.clone(),
                            msg_id: Some(self.msg_id.clone()),
                            event_id: None,
                            msg_seq: self.msg_seq,
                            kind: QqPayloadKind::Text { content: text.to_string() },
                        }), &err);
                        if queued {
                            eprintln!("[qq] 流式最终帧被限流，已暂存待补发");
                            notify.notify_one();
                        }
                    }
                }
                self.failed = true;
                false
            }
        }
    }

    /// 发送最终 DONE 帧（带完整正文）。返回 true 表示文本已经通过流式送达，调用方不必再静态发送正文。
    pub async fn finish(&mut self, final_text: &str) -> bool {
        if self.failed { return false; }
        let text = if final_text.trim().is_empty() { self.pending_text.clone() } else { final_text.to_string() };
        if text.trim().is_empty() && !self.started { return false; }
        if !text.starts_with(&self.sent_text) {
            // 最终正文与已发流前缀不一致：用已发内容安全收尾，再让调用方静态发送完整正文，
            // 避免 QQ 返回 40007 后留下一直闪动的半截流。
            if self.started {
                let close_text = self.sent_text.clone();
                let outbox = self.outbox.take();
                self.flush(&close_text, 10).await;
                self.outbox = outbox;
            }
            return false;
        }
        if !self.flush(&text, 10).await { return false; }
        self.started
    }

    /// 异常结束时把已发出的流关闭为 DONE，避免消息一直停在输入态。
    pub async fn close_partial(&mut self) {
        if self.started && !self.failed {
            let text = self.sent_text.clone();
            self.flush(&text, 10).await;
        }
    }
}

/// 被动回复限额：同一 `msg_id` 最多 `limit` 次（QQ 平台限制 4 次）。
pub struct ReplyLimiter {
    limit: usize,
    ttl: Duration,
    entries: Mutex<HashMap<String, (usize, Instant)>>,
}

impl ReplyLimiter {
    /// 新建限额器：默认 4 次 / 1 小时跟踪窗口。
    pub fn new(limit: usize) -> Self {
        Self { limit: limit.max(1), ttl: Duration::from_secs(3600), entries: Mutex::new(HashMap::new()) }
    }

    /// 尝试占用一次被动回复额度；超限或过期窗口外返回 false。
    pub fn try_acquire(&self, key: &str) -> bool {
        let now = Instant::now();
        let Ok(mut map) = self.entries.lock() else { return false };
        if map.len() > 10_000 {
            map.retain(|_, (_, t)| now.duration_since(*t) < self.ttl);
        }
        match map.get_mut(key) {
            None => { map.insert(key.to_string(), (1, now)); true }
            Some((count, touched)) => {
                if now.duration_since(*touched) > self.ttl {
                    *count = 1; *touched = now; true
                } else if *count >= self.limit {
                    false
                } else {
                    *count += 1; *touched = now; true
                }
            }
        }
    }
}

/// 缓存的目标类型。
#[derive(Debug, Clone, PartialEq, Eq)]
pub enum CachedTarget {
    /// 普通入站消息的 msg_id。
    Msg(String),
    /// 互动事件的 event_id（仅允许事件回复的发送场景使用）。
    Event(String),
}

/// 每个 peer 最近的 msgId / eventId（群 5 分钟、私聊 30 分钟窗口，各保留最近 10 条）。
pub struct MsgIdCache {
    inner: Mutex<HashMap<String, VecDeque<(CachedTarget, Instant)>>>,
}

const MAX_PER_TARGET: usize = 10;
const MAX_TARGETS: usize = 200;
const TTL_GROUP: Duration = Duration::from_secs(5 * 60);
const TTL_C2C: Duration = Duration::from_secs(30 * 60);

impl MsgIdCache {
    pub fn new() -> Self { Self { inner: Mutex::new(HashMap::new()) } }

    fn key(scope: ScopeKind, target_id: &str) -> String { format!("{}:{target_id}", scope.as_str()) }

    fn ttl(scope: ScopeKind) -> Duration { if scope == ScopeKind::Group { TTL_GROUP } else { TTL_C2C } }

    fn push(&self, scope: ScopeKind, target_id: &str, target: CachedTarget) {
        let Ok(mut map) = self.inner.lock() else { return };
        let k = Self::key(scope, target_id);
        if !map.contains_key(&k) && map.len() >= MAX_TARGETS {
            if let Some(first) = map.keys().next().cloned() { map.remove(&first); }
        }
        let dq = map.entry(k).or_default();
        dq.push_back((target, Instant::now()));
        while dq.len() > MAX_PER_TARGET { dq.pop_front(); }
    }

    /// 记录普通消息的 msgId。
    pub fn push_msg(&self, scope: ScopeKind, target_id: &str, msg_id: &str) {
        if !msg_id.is_empty() { self.push(scope, target_id, CachedTarget::Msg(msg_id.to_string())); }
    }

    /// 记录互动事件的 eventId。
    pub fn push_event(&self, scope: ScopeKind, target_id: &str, event_id: &str) {
        if !event_id.is_empty() { self.push(scope, target_id, CachedTarget::Event(event_id.to_string())); }
    }

    /// 返回未过期的候选（最新在前）。
    pub fn candidates(&self, scope: ScopeKind, target_id: &str) -> Vec<CachedTarget> {
        let Ok(map) = self.inner.lock() else { return Vec::new() };
        let now = Instant::now();
        let ttl = Self::ttl(scope);
        let Some(dq) = map.get(&Self::key(scope, target_id)) else { return Vec::new() };
        dq.iter().rev().filter(|(_, t)| now.duration_since(*t) < ttl).map(|(c, _)| c.clone()).collect()
    }
}

impl Default for MsgIdCache {
    fn default() -> Self { Self::new() }
}

/// 解析本次发送可用的被动回复目标：
/// 显式 msgId（且未过期 / 未超限）→ 缓存里最近一条未超限的 msgId / eventId → 都没有则主动推送。
pub fn resolve_reply(
    scope: ScopeKind,
    target_id: &str,
    explicit_msg_id: Option<&str>,
    cache: &MsgIdCache,
    limiter: &ReplyLimiter,
    allow_event: bool,
) -> ReplyRef {
    let cached = cache.candidates(scope, target_id);
    let mut candidates: Vec<CachedTarget> = Vec::new();
    if let Some(id) = explicit_msg_id {
        if !id.is_empty() && cached.contains(&CachedTarget::Msg(id.to_string())) {
            candidates.push(CachedTarget::Msg(id.to_string()));
        }
    }
    for c in &cached {
        if !candidates.contains(c) { candidates.push(c.clone()); }
    }
    // 防御：缓存里没有显式 msgId（例如调用方没先 push）时也把它当候选。
    if let Some(id) = explicit_msg_id {
        if !id.is_empty() && !candidates.contains(&CachedTarget::Msg(id.to_string())) {
            candidates.insert(0, CachedTarget::Msg(id.to_string()));
        }
    }
    for c in candidates {
        match c {
            CachedTarget::Msg(id) => {
                if limiter.try_acquire(&format!("m:{id}")) {
                    return ReplyRef { msg_id: Some(id), event_id: None };
                }
            }
            CachedTarget::Event(id) => {
                if !allow_event { continue; }
                if limiter.try_acquire(&format!("e:{id}")) {
                    return ReplyRef { msg_id: None, event_id: Some(id) };
                }
            }
        }
    }
    ReplyRef::default()
}

// ---- SVG 尺寸计算 ----

/// 分辨率档位对应的输出**宽度**（高度按 SVG 原比例换算）：
/// 720p=宽 720、1080p=宽 1080、2K=宽 2560、4K=宽 3840。
pub fn resolution_width(res: &str) -> Option<u32> {
    match crate::service::normalize_resolution(res)? {
        "720p" => Some(720),
        "1080p" => Some(1080),
        "2K" => Some(2560),
        "4K" => Some(3840),
        _ => None,
    }
}

/// 极端长图的输出高度上限，超过时等比缩宽，避免一张长图把内存撑爆。
pub const MAX_OUTPUT_HEIGHT: u32 = 8192;

/// 按 SVG 原始宽高比 + 档位宽度计算输出尺寸：宽度取档位值，高度 = 宽 ÷ 原图宽高比，
/// 不补白边也不裁剪（极端长图在高度上限内等比缩小）。
pub fn target_size(sw: f32, sh: f32, target_w: u32) -> (u32, u32) {
    let mut w = target_w as f32;
    let mut h = sh / sw * w;
    if h > MAX_OUTPUT_HEIGHT as f32 {
        h = MAX_OUTPUT_HEIGHT as f32;
        w = sw / sh * h;
    }
    let ow = (w.round() as i64).clamp(1, target_w as i64) as u32;
    let oh = (h.round() as i64).clamp(1, MAX_OUTPUT_HEIGHT as i64) as u32;
    (ow, oh)
}

// ---- SVG 标签配对修复 ----

/// 修复常见 SVG 标签配对错误，供 [`svg_to_jpg`] 解析失败时兜底重试。
///
/// 模型 / 插件生成的 SVG 偶有多余闭合标签或漏写闭合标签，`usvg` 会直接拒绝整张图；
/// 本函数用栈扫描标签：找不到开标签的孤立闭合标签直接丢弃，跨层闭合时先补齐中间未闭合标签，
/// 结尾补全仍开放的标签。注释 / CDATA / 处理指令整体保留，只改标签结构，不动文本与属性，
/// 因此正常 SVG 传入后原样返回。
pub fn repair_svg_tags(svg: &str) -> String {
    let mut out = String::with_capacity(svg.len() + 32);
    let mut stack: Vec<String> = Vec::new();
    let bytes = svg.as_bytes();
    let mut i = 0usize;
    while i < bytes.len() {
        if bytes[i] != b'<' {
            let next = svg[i..].find('<').map(|p| i + p).unwrap_or(svg.len());
            out.push_str(&svg[i..next]);
            i = next;
            continue;
        }
        let Some(rel_end) = svg[i..].find('>') else {
            out.push_str(&svg[i..]);
            break;
        };
        let end = i + rel_end;
        let tag = &svg[i..=end];
        // 注释 / CDATA / 处理指令整体保留，里面可能包含 '>' 或 '<'
        if tag.starts_with("<!--") {
            if let Some(pos) = svg[i + 4..].find("-->") {
                let stop = i + 4 + pos + 3;
                out.push_str(&svg[i..stop]);
                i = stop;
                continue;
            }
            out.push_str(tag);
            i = end + 1;
            continue;
        }
        if tag.starts_with("<![CDATA[") {
            if let Some(pos) = svg[i + 9..].find("]]>") {
                let stop = i + 9 + pos + 3;
                out.push_str(&svg[i..stop]);
                i = stop;
                continue;
            }
            out.push_str(tag);
            i = end + 1;
            continue;
        }
        if tag.starts_with("<!") || tag.starts_with("<?") {
            out.push_str(tag);
            i = end + 1;
            continue;
        }
        let inner = &tag[1..tag.len() - 1];
        if let Some(rest) = inner.strip_prefix('/') {
            let name = rest.split_whitespace().next().unwrap_or("").trim();
            if let Some(pos) = stack.iter().rposition(|n| n == name) {
                while stack.len() > pos + 1 {
                    if let Some(open) = stack.pop() {
                        out.push_str(&format!("</{open}>"));
                    }
                }
                stack.pop();
                out.push_str(tag);
            }
            // 找不到对应开标签的孤立闭合标签：直接丢弃
        } else {
            let self_closing = inner.trim_end().ends_with('/');
            let name = inner.split(|c: char| c.is_whitespace() || c == '/').next().unwrap_or("");
            out.push_str(tag);
            if !self_closing && !name.is_empty() {
                stack.push(name.to_string());
            }
        }
        i = end + 1;
    }
    while let Some(open) = stack.pop() {
        out.push_str(&format!("</{open}>"));
    }
    out
}

// ---- SVG → JPG 栅格化 ----

/// 把 SVG 栅格化成指定分辨率档位的 **JPG**：宽度取档位值，高度按 SVG 原比例换算
/// （不留白边、不拉伸、不裁剪）；透明底压平白底，避免 QQ / 微信发图出现黑块。
///
/// 失败原因：SVG 超过 512KB / 解析失败（已先尝试 [`repair_svg_tags`] 修复）/ JPG 编码失败。
/// 外部资源不加载（不设 `resources_dir`），防止 SSRF 或随意外链读取。
pub fn svg_to_jpg(svg: &str, resolution: &str, font_path: Option<&str>) -> Result<Vec<u8>> {
    if svg.len() > 512 * 1024 {
        anyhow::bail!("SVG 超过 512KB 上限");
    }
    let target_w = resolution_width(resolution)
        .ok_or_else(|| anyhow!("未知分辨率：{resolution}（可选 720p / 1080p / 2K / 4K）"))?;

    let mut fontdb = resvg::usvg::fontdb::Database::new();
    fontdb.load_system_fonts();
    if let Some(p) = font_path.filter(|p| !p.trim().is_empty()) {
        if let Err(e) = fontdb.load_font_file(p) {
            eprintln!("[svg] 加载字体失败 {p}: {e}");
        }
    }
    // 选一个带 CJK 的无衬线族作为 sans-serif 兜底。
    const CJK_HINTS: &[&str] = &["Microsoft YaHei", "微软雅黑", "PingFang SC", "Noto Sans CJK", "Noto Sans SC", "Source Han Sans", "SimHei", "WenQuanYi", "Droid Sans Fallback"];
    let mut picked: Option<String> = None;
    for face in fontdb.faces() {
        for family in &face.families {
            if CJK_HINTS.iter().any(|h| family.0.to_lowercase().contains(&h.to_lowercase())) {
                picked = Some(family.0.clone());
                break;
            }
        }
        if picked.is_some() { break; }
    }
    if let Some(f) = picked { fontdb.set_sans_serif_family(f); }

    let mut opt = resvg::usvg::Options::default();
    opt.fontdb = Arc::new(fontdb);
    opt.resources_dir = None;
    // 插件/模型常见的小笔误（多余闭合标签、漏闭合标签）会让 usvg 直接拒绝整个 SVG；
    // 解析失败时先做一次标签配对修复再试，避免已经画好的图因为一个 </tspan> 发不出去。
    let tree = match resvg::usvg::Tree::from_str(svg, &opt) {
        Ok(tree) => tree,
        Err(first) => {
            let repaired = repair_svg_tags(svg);
            if repaired != svg {
                resvg::usvg::Tree::from_str(&repaired, &opt)
                    .map_err(|e| anyhow!("解析 SVG 失败：{e}（原始错误：{first}）"))?
            } else {
                return Err(anyhow!("解析 SVG 失败：{first}"));
            }
        }
    };
    let size = tree.size();
    let (sw, sh) = (size.width(), size.height());
    if !(sw.is_finite() && sh.is_finite()) || sw <= 0.0 || sh <= 0.0 {
        anyhow::bail!("SVG 尺寸无效");
    }
    // 宽度按档位、高度按原比例：正方形就输出正方形，竖图就输出竖图，不补白边。
    let (ow, oh) = target_size(sw, sh, target_w);
    let mut pixmap = resvg::tiny_skia::Pixmap::new(ow, oh)
        .ok_or_else(|| anyhow!("无法创建 {ow}x{oh} 画布"))?;
    let transform = resvg::tiny_skia::Transform::from_scale(ow as f32 / sw, oh as f32 / sh);
    resvg::render(&tree, transform, &mut pixmap.as_mut());
    // 透明通道压平到白底后编码 JPEG（QQ/微信发图统一 JPG；纯透明区域不会变成黑块）。
    let rgba = pixmap.data();
    let mut rgb = Vec::with_capacity((ow * oh * 3) as usize);
    for px in rgba.chunks_exact(4) {
        let a = px[3] as u32;
        let blend = |c: u8| (((c as u32) * a + 255 * (255 - a)) / 255) as u8;
        rgb.push(blend(px[0]));
        rgb.push(blend(px[1]));
        rgb.push(blend(px[2]));
    }
    let mut out: Vec<u8> = Vec::new();
    jpeg_encoder::Encoder::new(&mut out, 88)
        .encode(&rgb, ow as u16, oh as u16, jpeg_encoder::ColorType::Rgb)
        .map_err(|e| anyhow!("JPG 编码失败：{e}"))?;
    Ok(out)
}

// ---- 文件扩展名白名单 ----

/// 读文件后缀（小写，不含点）。
pub fn ext_lower(path: &std::path::Path) -> String {
    path.extension().and_then(|e| e.to_str()).unwrap_or("").to_ascii_lowercase()
}

/// 默认允许以文件发送的扩展名。
pub const DEFAULT_FILE_EXT: &[&str] = &[
    "md", "txt", "html", "htm", "json", "csv", "xml", "yaml", "yml", "svg", "png", "jpg", "jpeg", "gif", "pdf", "zip",
];

/// 扩展名是否在白名单内（空列表用默认集）。
pub fn file_ext_allowed(ext: &str, whitelist: &[String]) -> bool {
    let ext = ext.trim_start_matches('.').to_ascii_lowercase();
    if ext.is_empty() { return false; }
    if whitelist.is_empty() {
        return DEFAULT_FILE_EXT.contains(&ext.as_str());
    }
    whitelist.iter().any(|w| w.trim_start_matches('.').eq_ignore_ascii_case(&ext))
}

// ---- 单测 ----

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn strip_punctuation_matches_phone_policy() {
        assert_eq!(strip_trailing_punctuation("好的。！  "), "好的");
        assert_eq!(strip_trailing_punctuation("今天天气不错..."), "今天天气不错");
        assert_eq!(strip_trailing_punctuation("真的吗？"), "真的吗");
        assert_eq!(strip_trailing_punctuation("中间，不动。"), "中间，不动");
        // 中间标点不动
        assert_eq!(strip_trailing_punctuation("a，b，c。"), "a，b，c");
        assert_eq!(strip_trailing_punctuation("说……"), "说");
        // 英文句点
        assert_eq!(strip_trailing_punctuation("hello!"), "hello");
    }

    #[test]
    fn double_newline_splits_bubbles_and_respects_fence() {
        let text = "第一句。\n\n第二句！\n\n```svg\n<svg>\n\n<rect/>\n</svg>\n```\n\n第四句";
        let bubbles = prepare_bubbles(text, true, true, 6);
        assert_eq!(bubbles.len(), 4);
        assert_eq!(bubbles[0], "第一句");
        assert_eq!(bubbles[1], "第二句");
        assert!(bubbles[2].contains("<rect/>"), "代码块内空行不能拆");
        assert!(bubbles[2].starts_with("```svg"));
        assert_eq!(bubbles[3], "第四句");
    }

    #[test]
    fn switches_control_split_and_strip() {
        let text = "第一句。\n\n第二句！";
        // 关拆分：保持一整条气泡；末尾标点仍可剥
        let one = prepare_bubbles(text, true, false, 4);
        assert_eq!(one, vec!["第一句。\n\n第二句".to_string()]);
        // 关剥离：原文标点保留
        let two = prepare_bubbles(text, false, true, 4);
        assert_eq!(two, vec!["第一句。".to_string(), "第二句！".to_string()]);
        // 都关：单条原文
        let raw = prepare_bubbles(text, false, false, 4);
        assert_eq!(raw, vec![text.to_string()]);
    }

    #[test]
    fn bubble_overflow_merges_into_last() {
        let text = "1\n\n2\n\n3\n\n4\n\n5\n\n6";
        let b = prepare_bubbles(text, false, true, 4);
        assert_eq!(b.len(), 4);
        assert!(b[3].contains("4") && b[3].contains("5") && b[3].contains("6"));
    }

    #[test]
    fn only_punctuation_bubble_is_kept() {
        let b = prepare_bubbles("……", true, false, 4);
        assert_eq!(b, vec!["……".to_string()]);
    }

    #[test]
    fn chunk_respects_limit_and_fences() {
        let long_line = "字".repeat(120);
        let text = format!("开头\n```\n{long_line}\n```\n结尾");
        let chunks = chunk_text(&text, 50);
        assert!(chunks.len() >= 3);
        for c in &chunks { assert!(c.chars().count() <= 50, "分片超限：{}", c.chars().count()); }
        assert!(chunks.concat().contains("结尾"));
    }

    #[test]
    fn reply_limiter_caps_at_four_per_msg_id() {
        let limiter = ReplyLimiter::new(4);
        for i in 0..4 { assert!(limiter.try_acquire("m:abc"), "第 {} 次应允许", i + 1); }
        assert!(!limiter.try_acquire("m:abc"), "第 5 次应拒绝");
        assert!(limiter.try_acquire("m:other"));
    }

    #[test]
    fn resolve_reply_falls_back_to_cache_then_proactive() {
        let cache = MsgIdCache::new();
        let limiter = ReplyLimiter::new(4);
        let scope = ScopeKind::C2c;
        cache.push_msg(scope, "U1", "m1");
        cache.push_msg(scope, "U1", "m2");
        // 显式 m1，连续发 4 次后换到 m2（新的在前），再耗尽则主动
        for _ in 0..4 {
            let r = resolve_reply(scope, "U1", Some("m1"), &cache, &limiter, true);
            assert_eq!(r.msg_id.as_deref(), Some("m1"));
        }
        for _ in 0..4 {
            let r = resolve_reply(scope, "U1", Some("m1"), &cache, &limiter, true);
            assert_eq!(r.msg_id.as_deref(), Some("m2"));
        }
        let r = resolve_reply(scope, "U1", Some("m1"), &cache, &limiter, true);
        assert!(r.msg_id.is_none() && r.event_id.is_none(), "全部耗尽应降级主动推送");
    }

    #[test]
    fn resolve_reply_prefers_event_when_allowed() {
        let cache = MsgIdCache::new();
        let limiter = ReplyLimiter::new(1);
        cache.push_event(ScopeKind::C2c, "U1", "ev1");
        let r = resolve_reply(ScopeKind::C2c, "U1", None, &cache, &limiter, true);
        assert_eq!(r.event_id.as_deref(), Some("ev1"));
        // 文件发送 allow_event=false 时跳过 event 候选
        let cache2 = MsgIdCache::new();
        let limiter2 = ReplyLimiter::new(1);
        cache2.push_event(ScopeKind::C2c, "U1", "ev1");
        let r = resolve_reply(ScopeKind::C2c, "U1", None, &cache2, &limiter2, false);
        assert!(r.msg_id.is_none() && r.event_id.is_none());
    }

    #[test]
    fn file_ext_whitelist_defaults_and_override() {
        assert!(file_ext_allowed("md", &[]));
        assert!(file_ext_allowed(".html", &[]));
        assert!(!file_ext_allowed("exe", &[]));
        let wl = vec!["MD".to_string(), "pdf".to_string()];
        assert!(file_ext_allowed("pdf", &wl));
        assert!(!file_ext_allowed("txt", &wl));
    }

    #[test]
    fn rate_limiter_three_tiers() {
        // sender 每 2 次、peer(群) 每 3 次、global 每 5 次
        let rl = RateLimiter::new(2, 3, 5);
        assert!(rl.allow("U1", "G1"));
        assert!(rl.allow("U1", "G1"));
        assert!(!rl.allow("U1", "G1"), "同一发送者第 3 条应被 sender 层拒绝");
        // U2 不受 U1 限制，但同群第 3 次后会被 group 层拒绝
        assert!(rl.allow("U2", "G1"));
        assert!(!rl.allow("U3", "G1"), "同群第 4 条应被 group 层拒绝");
        // 另一个群仍可用（global 已用 3/5）
        assert!(rl.allow("U4", "G2"));
        assert!(rl.allow("U5", "G2"));
        assert!(!rl.allow("U6", "G2"), "global 第 6 条应被全局层拒绝");
    }

    #[test]
    fn resolution_widths() {
        assert_eq!(resolution_width("720p"), Some(720));
        assert_eq!(resolution_width("1080p"), Some(1080));
        assert_eq!(resolution_width("2k"), Some(2560));
        assert_eq!(resolution_width("4K"), Some(3840));
        assert_eq!(resolution_width("8k"), None);
    }

    /// 从 JPEG 字节里的 SOF 段读宽高，用于校验输出尺寸确实按原比例。
    fn jpeg_size(jpg: &[u8]) -> (u32, u32) {
        let mut i = 2;
        while i + 9 < jpg.len() {
            if jpg[i] != 0xFF { i += 1; continue; }
            let marker = jpg[i + 1];
            if marker == 0xD8 || marker == 0xD9 { i += 2; continue; }
            let len = u16::from_be_bytes([jpg[i + 2], jpg[i + 3]]) as usize;
            if matches!(marker, 0xC0..=0xC3 | 0xC5..=0xC7 | 0xC9..=0xCB | 0xCD..=0xCF) {
                let h = u16::from_be_bytes([jpg[i + 5], jpg[i + 6]]) as u32;
                let w = u16::from_be_bytes([jpg[i + 7], jpg[i + 8]]) as u32;
                return (w, h);
            }
            i += 2 + len;
        }
        panic!("没找到 JPEG SOF 段");
    }

    #[test]
    fn svg_renders_to_jpg_by_default_and_keeps_original_aspect_ratio() {
        let svg = r##"<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 100 100"><rect x="0" y="0" width="100" height="100" fill="#ff0000"/></svg>"##;
        let jpg = svg_to_jpg(svg, "720p", None).unwrap();
        // JPEG SOI / EOI 标记
        assert!(jpg.starts_with(&[0xFF, 0xD8, 0xFF]), "应为 JPEG（SOI+APP0）");
        assert!(jpg.ends_with(&[0xFF, 0xD9]), "应以 EOI 结尾");
        assert!(jpg.len() > 1000, "720p JPG 不应为空图");
        // 正方形 SVG，720p（宽 720）→ 720×720，不能补成 16:9 白边图
        assert_eq!(jpeg_size(&jpg), (720, 720));

        // 竖图 1:2，1080p（宽 1080）→ 1080×2160，比例保持
        let portrait = r##"<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 100 200"><rect x="0" y="0" width="100" height="200" fill="#00ff00"/></svg>"##;
        assert_eq!(jpeg_size(&svg_to_jpg(portrait, "1080p", None).unwrap()), (1080, 2160));
        // 16:9 原图，1080p（宽 1080）→ 1080×608（高度四舍五入）
        let wide = r##"<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 160 90"><rect x="0" y="0" width="160" height="90" fill="#0000ff"/></svg>"##;
        assert_eq!(jpeg_size(&svg_to_jpg(wide, "1080p", None).unwrap()), (1080, 608));
    }

    #[test]
    fn target_size_uses_tier_as_width_and_keeps_source_ratio() {
        assert_eq!(target_size(100.0, 100.0, 720), (720, 720));
        assert_eq!(target_size(400.0, 300.0, 3840), (3840, 2880));
        assert_eq!(target_size(100.0, 200.0, 1080), (1080, 2160));
        assert_eq!(target_size(160.0, 90.0, 2560), (2560, 1440));
        assert_eq!(target_size(200.0, 100.0, 720), (720, 360));
        // 极端竖图触发高度上限：等比缩宽，比例不变
        assert_eq!(target_size(100.0, 100_000.0, 1080), (8, 8192));
    }

    #[test]
    fn stray_closing_tag_is_repaired_and_rendered() {
        // dice 插件旧版多写了一个 </tspan>，usvg 会拒绝整个 SVG；修复后应正常出图
        let bad = r##"<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 240 132" width="100%"><text x="12" y="122" font-size="18" fill="#C0562E">+2</tspan></text></svg>"##;
        let repaired = repair_svg_tags(bad);
        assert!(!repaired.contains("</tspan>"));
        assert!(repaired.contains(">+2</text>"));
        let jpg = svg_to_jpg(bad, "720p", None).unwrap();
        assert!(jpg.starts_with(&[0xFF, 0xD8, 0xFF]));
    }

    #[test]
    fn unclosed_tags_are_balanced_by_repair() {
        let bad = "<svg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 10 10'><g><rect width='5' height='5'/></svg>";
        let repaired = repair_svg_tags(bad);
        assert!(repaired.ends_with("</g></svg>"));
    }

    #[test]
    fn svg_rejects_oversize_and_bad_svg() {
        assert!(svg_to_jpg(&"x".repeat(600 * 1024), "1080p", None).is_err());
        assert!(svg_to_jpg("<not-svg", "1080p", None).is_err());
        assert!(svg_to_jpg("<svg xmlns='http://www.w3.org/2000/svg'/>", "8K", None).is_err());
    }
}
