//! DSH 上下文组装：移植自手机端 `core/context/DshContext` + `RuntimeTimeContext`。
//!
//! 几条硬约束（与手机端逐条对齐）：
//! 1. 稳定前缀：system 只放角色稳定设定，情绪/记忆不混进去；
//! 2. 上下文快照：动态内容用 `<system-reminder>` 包住，放历史之后、当前消息之前；
//! 3. turn enclosure：只发完整 user→assistant 轮，半截轮丢弃；
//! 4. 图片 spill：历史图片只留 `[图片]` 占位（CLI 里图片已落文件，正文留路径占位）；
//! 5. 压缩按轮：超预算整轮淘汰，绝不拆轮；
//! 6. 时间块：当前消息前单独注入一条运行时信息，紧挨当前消息。
//!
//! CLI 与手机端的差异：手机端工具调用走 JSON `tool_calls` 字段（由 ChatViewModel 拦截），
//! CLI 保留 OpenAI 标准 function calling（AiClient 的 tools 参数），工具目录简表的注入
//! 方式在 assembler 里对齐手机端口径；正文图片在 CLI 里落盘成文件（见 storage.save_images）。

use crate::ai::{estimate_tokens, Message};
use chrono::Local;

/// 默认最多保留的完整对话轮数。
pub const MAX_TURNS: usize = 20;
/// 默认上下文字符预算，与手机端 24k 对齐。
pub const MAX_CONTEXT_CHARS: usize = 24_000;

/// 动态上下文快照的起始标记，提示模型这不是用户新消息。
pub const CONTEXT_HEADER: &str = "<system-reminder>\n以下是客户端注入的上下文，不是用户新消息，仅用于理解对方。";
/// 动态上下文快照的结束标记。
pub const CONTEXT_FOOTER: &str = "</system-reminder>";

/// 一轮完整对话。
#[derive(Debug, Clone)]
pub struct Turn {
    pub user_msg: Message,
    pub replies: Vec<Message>,
}

/// 一次请求的组装结果。
#[derive(Debug)]
pub struct Plan {
    pub messages: Vec<Message>,
    pub dynamic_context: String,
    pub time_context: String,
    pub included_turns: usize,
    pub dropped_turns: usize,
}

/// 组装参数。把手机端 assemble 的十几个参数收进一个结构。
#[derive(Debug, Default)]
pub struct AssembleInput<'a> {
    pub system: String,
    /// 动态区（volatile_single 渲染结果，已含关系/情绪/记忆/称呼）
    pub volatile: String,
    /// 插件注入片段（只进动态快照，不进稳定 system）
    pub plugin_context: String,
    pub user_nickname: String,
    /// 历史消息（时间正序，含 assistant）
    pub history: &'a [Message],
    pub current: &'a str,
    /// 当前轮用户图片（data URL）：只挂到当前消息，历史里只留 `[图片]` 占位。
    pub current_images: &'a [String],
    pub max_turns: usize,
    pub max_context_chars: usize,
}

/// 组装一次请求（手机端 DshContext.assemble 的 CLI 等价）。
/// 参数 `input` 含系统提示、动态区、历史与当前消息；返回组装后的 Plan。
pub fn assemble(input: &AssembleInput<'_>) -> Plan {
    let max_turns = if input.max_turns == 0 { MAX_TURNS } else { input.max_turns };
    let max_chars = if input.max_context_chars == 0 { MAX_CONTEXT_CHARS } else { input.max_context_chars };

    // 动态快照 = 手机端 volatile（关系/情绪/摘要/称呼）+ 插件片段
    let mut all_volatile = vec![input.volatile.trim().to_string(), input.plugin_context.trim().to_string()];
    all_volatile.retain(|s| !s.is_empty());
    let dynamic = if all_volatile.is_empty() {
        String::new()
    } else {
        format!("{}\n{}\n{}", CONTEXT_HEADER, all_volatile.join("\n"), CONTEXT_FOOTER)
    };
    // 称呼也进动态快照（手机端 nickname 在 volatile_single 里，这里允许外部再补一句）
    let dynamic = if input.user_nickname.trim().is_empty() {
        dynamic
    } else if dynamic.is_empty() {
        format!("{}\n用户昵称：{}\n{}", CONTEXT_HEADER, input.user_nickname.trim(), CONTEXT_FOOTER)
    } else {
        dynamic.replace(CONTEXT_FOOTER, &format!("用户昵称：{}\n{}", input.user_nickname.trim(), CONTEXT_FOOTER))
    };

    let turns = complete_turns(input.history);
    let time = render_time();
    let limited = fit_budget(&turns, max_turns, max_chars, dynamic.chars().count() + time.chars().count() + input.current.chars().count());

    let mut messages = Vec::with_capacity(limited.len() * 2 + 4);
    messages.push(Message::system(&input.system));
    for turn in &limited {
        messages.push(turn.user_msg.clone());
        for reply in &turn.replies { messages.push(reply.clone()); }
    }
    if !dynamic.is_empty() { messages.push(Message::user(&dynamic)); }
    if !time.is_empty() { messages.push(Message::user(&time)); }
    let mut current_msg = Message::user(input.current);
    current_msg.images = input.current_images.to_vec();
    messages.push(current_msg);

    Plan {
        messages,
        dynamic_context: dynamic,
        time_context: time,
        included_turns: limited.len(),
        dropped_turns: turns.len() - limited.len(),
    }
}

/// 只保留完整 user→assistant 轮；尾部的半截 user 轮丢弃（手机端 completeTurns）。
///
/// CLI 里 assistant 的 tool_calls 中间消息要跟着它的 user 一起保留，
/// 否则下一轮请求会出现没有 tool_call_id 的 tool 消息，服务端直接 400。
pub fn complete_turns(history: &[Message]) -> Vec<Turn> {
    use crate::ai::Role;
    let mut out = Vec::new();
    let mut user: Option<Message> = None;
    let mut replies: Vec<Message> = Vec::new();

    /// 把当前累积的 user 及其 replies 收成一个完整轮；半截轮（无回复）直接丢弃。
    fn flush(user: &mut Option<Message>, replies: &mut Vec<Message>, out: &mut Vec<Turn>) {
        if let Some(u) = user.take() {
            if !replies.is_empty() {
                out.push(Turn { user_msg: u, replies: std::mem::take(replies) });
            }
        } else {
            replies.clear();
        }
    }

    for msg in history {
        match msg.role {
            Role::User => {
                // 连发消息被同一轮合并处理时，历史里会有连续多条 user 消息：
                // 在模型上下文里并成同一条 user 轮（换行拼接），避免前一条被当半截轮丢弃。
                if user.is_some() && replies.is_empty() {
                    if let Some(merged) = user.take() {
                        let mut combined = merged.clone();
                        let prev = merged.text().trim();
                        let extra = msg.text().trim();
                        let content = match (prev.is_empty(), extra.is_empty()) {
                            (true, _) => extra.to_string(),
                            (false, true) => prev.to_string(),
                            (false, false) => format!("{prev}\n{extra}"),
                        };
                        combined.content = Some(content);
                        user = Some(combined);
                    }
                } else {
                    flush(&mut user, &mut replies, &mut out);
                    user = Some(msg.clone());
                }
            }
            Role::Assistant => {
                if user.is_some() { replies.push(msg.clone()); }
            }
            // tool 消息属于上一轮 assistant 的工具链，跟随当前 replies。
            Role::Tool | Role::System => { /* 不单独开轮 */ }
        }
    }
    // 尾部的半截 user 轮（只有 user 没有 assistant）在 flush 时自然被丢弃。
    if user.is_some() && !replies.is_empty() {
        if let Some(u) = user.take() {
            out.push(Turn { user_msg: u, replies });
        }
    }
    out
}

/// 从最新完整轮往前取，超预算整轮淘汰（手机端 fitBudget）。
/// `turns` 为时间正序的完整轮，`reserved` 为动态区/时间/当前消息已占用的字符数。
fn fit_budget(turns: &[Turn], max_turns: usize, max_chars: usize, reserved: usize) -> Vec<Turn> {
    if turns.is_empty() { return Vec::new(); }
    let mut picked: Vec<Turn> = Vec::new();
    let mut used = reserved;
    for turn in turns.iter().rev() {
        let size = turn.user_msg.text().chars().count() + 32
            + turn.replies.iter().map(|m| m.text().chars().count() + 32).sum::<usize>();
        if !picked.is_empty() && (picked.len() >= max_turns || used + size > max_chars) { break; }
        used += size;
        picked.push(turn.clone());
    }
    picked.reverse();
    picked
}

/// 当前时间块（手机端 RuntimeTimeContext.render）。
/// 当前时间块（手机端 RuntimeTimeContext.render），含 ISO 时间、时区和中文星期。
fn render_time() -> String {
    let now = Local::now();
    let iso = now.format("%Y-%m-%dT%H:%M:%S%:z").to_string();
    let weekday = format!("{}", now.format("%A"));
    let weekday_cn = match weekday.as_str() {
        "Monday" => "星期一", "Tuesday" => "星期二", "Wednesday" => "星期三",
        "Thursday" => "星期四", "Friday" => "星期五", "Saturday" => "星期六",
        "Sunday" => "星期日", _ => &weekday,
    };
    crate::template::render("runtime_time", &serde_json::json!({
        "iso": iso,
        "zone": "Local",
        "weekday": weekday_cn,
        "elapsed": "这是本次对话的第一条消息",
    })).trim().to_string()
}

/// 估算一次组装后大约多少 token（仅提示用，与手机端 24k 字符预算互补）。
/// 参数 `plan` 为组装结果；返回各消息 token 估算值之和。
pub fn plan_tokens(plan: &Plan) -> usize {
    plan.messages.iter().map(|m| estimate_tokens(m.text())).sum()
}

#[cfg(test)]
mod tests {
    use super::*;

    /// 构造 n 个完整 user→assistant 轮作为测试历史。
    fn history(n: usize) -> Vec<Message> {
        let mut out = Vec::new();
        for i in 0..n {
            out.push(Message::user(format!("用户{i}")));
            out.push(Message::assistant(format!("回复{i}")));
        }
        out
    }

    /// 验证尾部只有 user 的半截轮被丢弃。
    #[test]
    fn drops_half_turn() {
        let mut h = history(3);
        h.push(Message::user("半截问题")); // 没有回复，应被丢弃
        let plan = assemble(&AssembleInput {
            system: "sys".into(), volatile: "dynamic".into(), plugin_context: String::new(),
            user_nickname: String::new(), history: &h, current: "现在", ..Default::default()
        });
        let user_count = plan.messages.iter().filter(|m| m.role == crate::ai::Role::User).count();
        // 3 个完整轮 + dynamic + time + current = 6 条 user；半截轮被丢
        assert_eq!(user_count, 6);
        assert_eq!(plan.dropped_turns, 0);
    }

    /// 验证超预算时按整轮淘汰且保留最近的轮次。
    #[test]
    fn budget_drops_whole_turns() {
        let h = {
            let mut v = Vec::new();
            for i in 0..30 {
                v.push(Message::user(format!("问题 {i}")));
                v.push(Message::assistant(format!("回答 {i}")));
            }
            v
        };
        let plan = assemble(&AssembleInput {
            system: "s".into(), volatile: String::new(), plugin_context: String::new(),
            user_nickname: String::new(), history: &h, current: "x", current_images: &[],
            max_turns: 5, max_context_chars: 24_000,
        });
        assert_eq!(plan.included_turns, 5);
        assert_eq!(plan.dropped_turns, 25);
        // 保留的是最近的 5 轮
        assert!(plan.messages.iter().any(|m| m.text() == "问题 29"));
        assert!(!plan.messages.iter().any(|m| m.text() == "问题 0"));
    }

    /// 连续多条 user 消息（同一轮合并处理的历史）在上下文里并成同一条 user，不丢前一条。
    #[test]
    fn consecutive_user_messages_merge_in_history() {
        let h = vec![
            Message::user("可以"),
            Message::user("把你当猪脚饭卖了"),
            Message::assistant("好啊"),
        ];
        let turns = complete_turns(&h);
        assert_eq!(turns.len(), 1);
        assert_eq!(turns[0].user_msg.text(), "可以\n把你当猪脚饭卖了");
        assert_eq!(turns[0].replies.len(), 1);
        let plan = assemble(&AssembleInput {
            system: "s".into(), volatile: String::new(), plugin_context: String::new(),
            user_nickname: String::new(), history: &h, current: "再说一句", current_images: &[],
            max_turns: 10, max_context_chars: 24_000,
        });
        let joined: String = plan.messages.iter().filter(|m| m.role == crate::ai::Role::User).map(|m| m.text()).collect::<Vec<_>>().join("|");
        assert!(joined.contains("可以\n把你当猪脚饭卖了"), "{joined}");
        assert!(joined.contains("再说一句"));
    }

    /// 验证动态上下文被 system-reminder 包裹且含昵称、插件片段。
    #[test]
    fn dynamic_wrapped_in_system_reminder() {
        let plan = assemble(&AssembleInput {
            system: "s".into(), volatile: "【关系】亲近".into(), plugin_context: "插件说明".into(),
            user_nickname: "小月".into(), history: &[], current: "hi", ..Default::default()
        });
        let dynamic = plan.dynamic_context.clone();
        assert!(dynamic.starts_with(CONTEXT_HEADER));
        assert!(dynamic.ends_with(CONTEXT_FOOTER));
        assert!(dynamic.contains("【关系】亲近"));
        assert!(dynamic.contains("插件说明"));
        assert!(dynamic.contains("用户昵称：小月"));
    }
}
