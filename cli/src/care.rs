//! 「减少关心频率」：统计本段对话里助手已经关心 / 叮嘱过对方多少次，并渲染成动态区提示块。
//!
//! 只进动态区（不稳定区，`<system-reminder>` 快照），每轮随对话变化，绝不进稳定 system。
//! 开关 `settings.reduce_care_frequency` 默认开启；关闭时返回空串，提示词与旧版一致。
//! 统计口径是启发式的：只看最近 [WINDOW_MESSAGES] 条里的 assistant 消息，一条命中任一
//! 关心类别算一次；与 App 端 `CareFrequency.kt` 保持同一份类别表和窗口，两边不要单独改。

use crate::ai::{Message, Role};

/// 达到这个次数后提示词直接告诉模型「已经够多了」。
pub const ENOUGH_COUNT: usize = 3;

/// 统计窗口与 App 端一致（最近 160 条消息，与上下文拉取上限对齐）。
pub const WINDOW_MESSAGES: usize = 160;

/// 「最近提过」最多保留几个类别。
pub const MAX_RECENT: usize = 3;

/// 关心类别 → 触发词；类别名直接写进提示词，触发词不要收太宽的词（如裸「记得」）。
const CATEGORIES: &[(&str, &[&str])] = &[
    ("睡觉休息", &[
        "早点睡", "早点休息", "早睡", "别熬夜", "少熬夜", "别太晚睡", "别熬太晚",
        "好好休息", "多休息", "注意休息", "别太累", "别累着", "休息好", "睡个好觉",
    ]),
    ("喝水吃饭", &[
        "多喝水", "多喝热水", "记得喝水", "按时吃饭", "好好吃饭", "记得吃饭",
        "别饿着", "别空腹", "多吃点", "少吃点", "少喝点", "少喝酒", "少抽烟", "少抽点", "别抽烟",
    ]),
    ("天气穿衣", &[
        "记得带伞", "带把伞", "带伞", "记得加衣", "多穿点", "多穿", "注意保暖",
        "别着凉", "别感冒", "防暑", "防晒", "降温了",
    ]),
    ("身体吃药", &[
        "按时吃药", "记得吃药", "吃药", "注意身体", "保重身体", "照顾好自己",
        "照顾自己", "别硬撑", "多注意身体", "注意饮食",
    ]),
    ("出行安全", &[
        "注意安全", "路上小心", "小心点", "慢点走", "慢点开", "开车小心",
        "早点回家", "注意看路", "注意车",
    ]),
    ("反复叮嘱", &[
        "记得早点", "记得要", "记得别", "记得多", "记得吃", "记得喝", "记得睡",
        "记得休息", "记得穿", "记得带", "记得安全", "记得吃药", "记得回", "记得给",
        "记得关", "记得锁", "别忘", "别忘了", "提醒你", "提醒一下", "叮嘱你",
    ]),
];

/// 一次统计结果：关心次数 + 最近提过的类别（按最近出现排序）。
#[derive(Debug, Clone, Default, PartialEq, Eq)]
pub struct CareStats {
    pub count: usize,
    pub recent: Vec<String>,
}

/// 一条助手消息命中的第一个关心类别；没命中返回 None。
pub fn category_of(text: &str) -> Option<&'static str> {
    if text.trim().is_empty() { return None; }
    CATEGORIES.iter()
        .find(|(_, words)| words.iter().any(|w| text.contains(w)))
        .map(|(label, _)| *label)
}

/// 从历史消息统计关心次数与最近类别（只看最近 [WINDOW_MESSAGES] 条里的 assistant 消息）。
/// 与 App 端 `CareFrequency.stats` 口径一致。
pub fn stats_from_messages(messages: &[Message]) -> CareStats {
    let start = messages.len().saturating_sub(WINDOW_MESSAGES);
    let mut count = 0usize;
    // 记录每个类别最近一次出现的序号；按最近出现顺序重排后取最后 MAX_RECENT 个。
    let mut last_seen: Vec<(String, usize)> = Vec::new();
    for (offset, msg) in messages[start..].iter().enumerate() {
        if msg.role != Role::Assistant { continue; }
        let Some(category) = category_of(msg.text()) else { continue; };
        count += 1;
        last_seen.retain(|(c, _)| c != category);
        last_seen.push((category.to_string(), offset));
    }
    last_seen.sort_by_key(|(_, i)| *i);
    let recent: Vec<String> = last_seen.into_iter().map(|(c, _)| c)
        .rev().take(MAX_RECENT).collect::<Vec<_>>().into_iter().rev().collect();
    CareStats { count, recent }
}

/// 渲染动态区的「关心次数」块（带前后换行）；开关关闭返回空串，不占提示词。
pub fn note(stats: &CareStats, enabled: bool) -> String {
    if !enabled { return String::new(); }
    let rendered = crate::template::render("care_note", &serde_json::json!({
        "count": stats.count,
        "recent": stats.recent.join("、"),
        "over": stats.count >= ENOUGH_COUNT,
    }));
    let text = rendered.trim();
    if text.is_empty() { String::new() } else { format!("\n{text}\n") }
}

#[cfg(test)]
mod tests {
    use super::*;

    /// 构造一条测试用助手消息。
    fn assistant(text: &str) -> Message { Message::assistant(text) }

    /// 数出关心消息次数、类别去重与最近排序。
    #[test]
    fn counts_care_messages_and_recent_categories() {
        let msgs = vec![
            Message::user("好累啊"),
            assistant("今天辛苦了，早点睡吧。"),
            Message::user("嗯"),
            assistant("记得多喝水。"),
            assistant("路上小心，到家说一声。"),
            assistant("这个方案我觉得可以。"),
            assistant("别熬夜了，早点休息。"),
        ];
        let s = stats_from_messages(&msgs);
        // 4 条命中：睡觉休息、喝水吃饭、出行安全、睡觉休息
        assert_eq!(s.count, 4);
        // 最近去重排序：喝水吃饭、出行安全、睡觉休息
        assert_eq!(s.recent, vec!["喝水吃饭".to_string(), "出行安全".to_string(), "睡觉休息".to_string()]);
    }

    /// 用户消息不计数，普通助手消息不计数。
    #[test]
    fn ignores_user_and_plain_messages() {
        let msgs = vec![Message::user("早点睡"), assistant("好的。")];
        let s = stats_from_messages(&msgs);
        assert_eq!(s.count, 0);
        assert!(s.recent.is_empty());
    }

    /// 渲染包含次数与「已经够多了」的分支；关闭开关返回空串。
    #[test]
    fn note_renders_count_and_toggle() {
        let stats = CareStats { count: 3, recent: vec!["睡觉休息".into(), "喝水吃饭".into()] };
        let on = note(&stats, true);
        assert!(on.contains("3 次"));
        assert!(on.contains("睡觉休息、喝水吃饭"));
        assert!(on.contains("已经够多了"));
        assert!(note(&stats, false).is_empty());

        let low = note(&CareStats { count: 1, recent: vec!["出行安全".into()] }, true);
        assert!(low.contains("1 次"));
        assert!(!low.contains("已经够多了"));
    }
}
