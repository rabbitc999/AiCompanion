//! 单聊滚动摘要：移植自手机端 `core/summary/SingleChatSummarizer`。
//!
//! 上下文只带最近 20 轮；更早的内容压成 ≤1200 Token 的摘要，作为动态上下文注入。
//! 每溢出 8 轮更新一次；摘要强制收成一行（当前仍成立 / 过往 / 核心信息点），
//! 避免动态区被撑开，也避免角色照着重演摘要里的场景。

use crate::ai::{estimate_tokens, Message, Role};
use crate::context::{complete_turns, MAX_TURNS};
use crate::template;
use serde_json::{json, Map, Value};

/// 摘要 Token 上限。
pub const SUMMARY_LIMIT: usize = 1200;
/// 超过该 Token 数触发压缩（上限的 80%）。
pub const COMPRESS_TRIGGER: usize = SUMMARY_LIMIT * 80 / 100;
/// 建议的滚动步长：每溢出 8 轮更新一次摘要。
pub const RECOMMENDED_STEP: usize = 8;
/// 摘要中「核心信息点」固定标签。
pub const CORE_LABEL: &str = "核心信息点：";
/// 角色档案 `personality` 里的「压缩时开启思考」键，与手机端 `ChatSummarySettings.JSON_KEY_THINKING` 一致。
pub const JSON_KEY_THINKING: &str = "summaryThinking";
/// 默认关闭：压缩是把旧事压短，不需要思维链，开着更慢更费。
pub const DEFAULT_THINKING: bool = false;
/// 压缩用转录文本的总字符上限。
const TRANSCRIPT_LIMIT: usize = 6000;
/// 单条消息进入转录时的字符上限。
const PER_MESSAGE_LIMIT: usize = 200;

/// 从角色档案读取「压缩时开启思考」；旧角色缺键或字段类型不对时按默认关闭。
/// 参数 `personality` 为角色人格 JSON 对象；返回该角色自己的压缩思考开关。
pub fn thinking_of(personality: &Map<String, Value>) -> bool {
    personality.get(JSON_KEY_THINKING).and_then(Value::as_bool).unwrap_or(DEFAULT_THINKING)
}

/// 把开关翻译成服务端 `thinkingMode`：1 = 显式关闭，2 = 开启（与手机端一致）。
pub fn thinking_mode(enabled: bool) -> i32 { if enabled { 2 } else { 1 } }

/// 估算文本的 Token 数（复用 ai 模块的粗估口径）。
pub fn token_count(text: &str) -> usize { estimate_tokens(text) }

/// 是否该滚动：只统计已经掉出最近窗口的用户发言（手机端 shouldRoll）。
pub fn should_roll(user_count: usize, cursor: usize, step: usize) -> bool {
    let cutoff = user_count.saturating_sub(MAX_TURNS);
    cutoff > cursor && cutoff - cursor >= step
}

/// 把原文压成一段摘要（手机端 sanitize）：去换行、去列表、去前缀、按 Token 截断。
/// 参数 `raw` 为模型返回的原始摘要；返回单行的规范化摘要。
pub fn sanitize(raw: &str) -> String {
    let mut text = raw.trim().to_string();
    for prefix in ["摘要：", "摘要:"] {
        if text.starts_with(prefix) { text = text[prefix.len()..].to_string(); }
    }
    text = text.replace(['\r', '\n'], " ");
    // 行首的列表符号收掉
    let mut out = String::new();
    let mut prev_space = true;
    for ch in text.chars() {
        if prev_space && matches!(ch, '-' | '*' | '#' | '>' | '=') { continue; }
        out.push(ch);
        prev_space = ch.is_whitespace();
    }
    text = out.split_whitespace().collect::<Vec<_>>().join(" ");
    truncate(&text, SUMMARY_LIMIT)
}

/// 按 Token 预算截断（中文 1 字 ≈ 1 token 的粗估，与 ai::estimate_tokens 同口径）。
/// `text` 为待截断文本，`max_tokens` 为 Token 预算；返回截断后的字符串。
pub fn truncate(text: &str, max_tokens: usize) -> String {
    let budget = max_tokens.max(1) * 2; // 中文为主时字符数约为 token 的 1~2 倍，保守截断
    if text.chars().count() <= budget { return text.to_string(); }
    text.chars().take(budget).collect()
}

/// 把整轮消息拼成 "Ta：… / 你：…"（手机端 transcript）。
/// 参数 `messages` 为消息列表；返回拼接后的转录文本。
pub fn transcript(messages: &[Message]) -> String {
    let mut sb = String::new();
    for msg in messages {
        if msg.role != Role::User && msg.role != Role::Assistant { continue; }
        let text: String = msg.text().split_whitespace().collect::<Vec<_>>().join(" ");
        let clean: String = text.chars().take(PER_MESSAGE_LIMIT).collect();
        if clean.is_empty() { continue; }
        let who = if msg.role == Role::User { "Ta" } else { "你" };
        let line = format!("{who}：{clean}\n");
        if sb.chars().count() + line.chars().count() > TRANSCRIPT_LIMIT { continue; }
        sb.push_str(&line);
    }
    sb.trim().to_string()
}

/// 窗口内最近 N 个完整轮的纯文本（压缩判据）。
/// `messages` 为消息列表，`turns` 为取的轮数；返回最近轮的转录。
pub fn recent_transcript(messages: &[Message], turns: usize) -> String {
    let turns_vec = complete_turns(messages);
    let recent: Vec<Message> = turns_vec.iter().rev().take(turns).flat_map(|t| {
        let mut v = vec![t.user_msg.clone()];
        v.extend(t.replies.iter().cloned());
        v
    }).collect();
    transcript(&recent)
}

/// 取出要摘要的轮次（游标到 cutoff 的整轮，半截轮不算）。
/// `cursor` 为已摘要游标，`cutoff` 为截止用户发言序号；返回待摘要消息。
pub fn slice_turns(messages: &[Message], cursor: usize, cutoff: usize) -> Vec<Message> {
    if cutoff <= cursor { return Vec::new(); }
    let mut out = Vec::new();
    let mut user_index = 0usize;
    let mut include = false;
    for msg in messages {
        match msg.role {
            Role::User => {
                include = user_index >= cursor && user_index < cutoff;
                if include { out.push(msg.clone()); }
                user_index += 1;
            }
            Role::Assistant => if include { out.push(msg.clone()); },
            _ => {}
        }
    }
    out
}

/// 构建滚动摘要请求（手机端 buildMessages 的 CLI 等价）。
/// `existing` 为现有摘要，`transcript` 为待摘要转录，`recent` 为最近窗口；返回消息列表。
pub fn build_roll_messages(existing: &str, transcript: &str, recent: &str) -> Vec<Message> {
    let compress = needs_compression(existing);
    let target = compress_target(token_count(existing));
    let model = json!({
        "coreLabel": CORE_LABEL,
        "turns": MAX_TURNS,
        "hasRecent": !recent.trim().is_empty(),
        "compress": compress,
        "target": target,
        "trigger": COMPRESS_TRIGGER,
        "limit": SUMMARY_LIMIT,
    });
    let system = template::render("summary_roll_system", &model).trim().to_string();
    let user_model = json!({
        "coreLabel": CORE_LABEL,
        "turns": MAX_TURNS,
        "hasRecent": !recent.trim().is_empty(),
        "compress": compress,
        "target": target,
        "trigger": COMPRESS_TRIGGER,
        "limit": SUMMARY_LIMIT,
        "existing": if existing.trim().is_empty() { "（还没有）".into() } else { existing.trim().to_string() },
        "transcript": transcript,
        "recent": recent,
    });
    let user = template::render("summary_roll_user", &user_model).trim().to_string();
    vec![Message::system(&system), Message::user(&user)]
}

/// 判断摘要是否已达压缩触发阈值。
pub fn needs_compression(summary: &str) -> bool { token_count(summary) >= COMPRESS_TRIGGER }
/// 计算压缩目标 Token 数（当前的 3/5，最少 1）。
pub fn compress_target(tokens: usize) -> usize { (tokens * 3 / 5).max(1) }

/// 手动改写摘要的请求（手机端 buildRewriteMessages）。
/// `existing` 为现有摘要，`recent` 为最近窗口；返回消息列表。
pub fn build_rewrite_messages(existing: &str, recent: &str) -> Vec<Message> {
    let target = (token_count(existing) * 3 / 5).clamp(1, 600);
    let common = json!({"coreLabel": CORE_LABEL, "turns": MAX_TURNS, "hasRecent": !recent.trim().is_empty(), "target": target});
    let system = template::render("summary_rewrite_system", &common).trim().to_string();
    let mut user_model = common;
    user_model["existing"] = json!(existing);
    user_model["recent"] = json!(recent);
    let user = template::render("summary_rewrite_user", &user_model).trim().to_string();
    vec![Message::system(&system), Message::user(&user)]
}

#[cfg(test)]
mod tests {
    use super::*;

    /// 验证仅在溢出轮数达到步长时才滚动摘要。
    #[test]
    fn should_roll_only_after_overflow() {
        assert!(!should_roll(25, 0, 8)); // 溢出 5 轮 < 8
        assert!(should_roll(30, 0, 8));  // 溢出 10 轮 >= 8
        assert!(!should_roll(30, 25, 8)); // 游标已推进
    }

    /// 验证摘要会被规整成单行且去掉列表符号与前缀。
    #[test]
    fn sanitize_collapses_to_one_line() {
        let raw = "摘要：\n- 喜欢猫\n* 怕打雷\n\n核心信息点：猫、雷";
        let s = sanitize(raw);
        assert!(!s.contains('\n'));
        assert!(!s.starts_with("摘要"));
        assert!(s.contains("核心信息点"));
    }

    /// 验证转录使用 Ta/你 标注说话人。
    #[test]
    fn transcript_labels() {
        let mut messages = vec![Message::user("你好"), Message::assistant("你好呀")];
        messages.push(Message::user("今天冷"));
        assert!(transcript(&messages).starts_with("Ta：你好\n你：你好呀"));
    }

    /// 验证滚动摘要请求携带核心信息点标签与转录内容。
    #[test]
    fn roll_messages_carry_core_label() {
        let msgs = build_roll_messages("旧摘要", "Ta：聊了猫", "");
        assert_eq!(msgs.len(), 2);
        assert!(msgs[0].text().contains("核心信息点"));
        assert!(msgs[1].text().contains("聊了猫"));
    }

    /// 验证压缩思考是角色级字段：缺省 / 非布尔按默认关，开启映射到 thinkingMode 2。
    #[test]
    fn thinking_is_per_character() {
        let empty = Map::new();
        assert!(!thinking_of(&empty));
        assert_eq!(thinking_mode(thinking_of(&empty)), 1);
        let mut p = empty;
        p.insert(JSON_KEY_THINKING.into(), json!(true));
        assert!(thinking_of(&p));
        assert_eq!(thinking_mode(thinking_of(&p)), 2);
        p.insert(JSON_KEY_THINKING.into(), json!("true"));
        assert!(!thinking_of(&p)); // 类型不对不误当开启
    }
}
