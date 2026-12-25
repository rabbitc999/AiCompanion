//! 用户意图评价层：手机端 `core/intent/IntentAppraisal.kt` 的 Rust 等价实现。
//!
//! 关系降格与情绪评价原先各维护一份关键词表，导致「我和前女友分手了」被误判、
//! 三句「对不起」凑够计数就自动哄好、沉默期连发的主动靠近被当作空气。
//! 本模块只做纯函数判定，不依赖外部 regex crate，用 `contains` 对齐手机端词表与优先级。

/// 事件 `why` 字段的内部证据前缀；进 prompt 前会被剥离。
pub const EVIDENCE_PREFIX: &str = "[INTENT:";
/// 近期表态窗口上限：10 分钟。
pub const RECENT_WINDOW_MS: i64 = 10 * 60 * 1000;
/// 近期表态最多回看的用户消息条数。
pub const RECENT_MAX: usize = 5;
/// 有效主动回合的最小时间间隔：更密的连发折叠为一回合。
pub const MIN_ROUND_GAP_MS: i64 = 60 * 1000;
/// 强修复生效所需的最小沉默时长。
pub const MIN_REPAIR_AFTER_SILENCE_MS: i64 = 60 * 1000;

/// 用户意图。
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Intent { Breakup, Hurtful, Repair, Approach, Neutral }

/// 话语指向：当前关系 / 第三人称 / 引用。
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Target { Self_, ThirdParty, Quoted }

/// 信号强度。
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Strength { Strong, Weak }

/// 主动靠近的内容类别，用于内容多样性判定。
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Category { Apology, Explain, Care, Share, None }

impl Category {
    /// 事件证据中使用的类别名，与手机端枚举名一致。
    pub fn as_str(self) -> &'static str {
        match self {
            Category::Apology => "APOLOGY",
            Category::Explain => "EXPLAIN",
            Category::Care => "CARE",
            Category::Share => "SHARE",
            Category::None => "NONE",
        }
    }
}

/// 单条意图判定结果；`reason` 只进测试与日志，绝不进 prompt。
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct IntentVerdict {
    pub intent: Intent,
    pub target: Target,
    pub strength: Strength,
    pub category: Category,
    pub reason: &'static str,
}

// ---- 词表（与手机端 IntentAppraisal 对齐） ----

const BREAKUP: &[&str] = &[
    "分手", "绝交", "分开吧", "不想做朋友", "不当朋友", "别联系了", "以后当陌生人",
    "当仇人", "拉黑你", "把你拉黑", "删除好友", "删了你", "我们算了", "就这么算了",
    "到此为止", "再也不见", "离我远点",
];
const HURTFUL_INSULT: &[&str] = &[
    "傻逼", "傻叉", "蠢货", "烦死", "怎么这么烦", "真烦", "好烦", "滚开", "闭嘴",
    "讨厌你", "不要你了", "不在乎你", "随你便", "你根本", "你就是个", "谁理你",
    "别烦我", "关你什么事",
];
const APOLOGY: &[&str] = &[
    "对不起", "抱歉", "我错了", "原谅我", "别生气", "别不理我", "不要不理我",
    "我哄你", "我来哄你", "我们和好吧",
];
const SUBSTANTIVE: &[&str] = &["不该", "以后", "刚才", "因为", "我明白", "当时", "我没想到", "下次不会", "不是故意"];
const EXPLAIN: &[&str] = &["因为", "当时", "其实", "不是", "我以为", "解释", "我没想", "我不是故意"];
const CARE: &[&str] = &["我担心你", "我很在意你", "我还在乎你", "你还好吗", "吃饭", "休息", "注意身体", "还生气吗", "怎么了"];
const THIRD_PARTY: &[&str] = &[
    "前女友", "前男友", "前任", "我兄弟", "我朋友", "我闺蜜", "我同事", "我爸妈",
    "我家人", "他", "她", "他们", "别人", "听说", "当年", "以前", "上次", "有人", "某人",
];
const SELF_STRONG: &[&str] = &["我们", "咱俩", "和你", "跟你", "与你", "拉黑你", "把你拉黑", "别再找我", "对你"];
const MY_THIRD_PARTY_OBJECT: &[&str] = &["前女友", "前男友", "前任", "兄弟", "朋友", "闺蜜", "同事", "他", "她", "他们", "别人", "家人"];
const META_QUOTE: &[&str] = &["这句话", "那句话", "说过", "原文是", "引用"];
const FILLER_CHARS: &[char] = &['嗯', '哦', '啊', '好', '呀', '吧'];

/// 由种子生成稳定的 0..1 扰动值（FNV-1a 64 位取低 48 位）。
///
/// 与手机端 `IntentAppraisal.jitter` 同算法：Kotlin `Long` 乘法溢出与 Rust `wrapping_mul`
/// 等价，故同一 UTF-8 种子在两端必得相同结果。用哈希代替真随机，让「发满 N 条」配方失效，
/// 同时保持纯函数可测、双端行为一致。
pub fn jitter(seed: &str) -> f64 {
    let mut hash: u64 = 0xcbf29ce484222325;
    for byte in seed.as_bytes() {
        hash ^= *byte as u64;
        hash = hash.wrapping_mul(0x100000001b3);
    }
    let low48 = hash & 0x0000_FFFF_FFFF_FFFF;
    low48 as f64 / 0x0000_FFFF_FFFF_FFFFu64 as f64
}

/// 任一关键词命中即 true。
fn contains_any(text: &str, words: &[&str]) -> bool {
    words.iter().any(|w| text.contains(w))
}

/// 统一引号与首尾空白，保留全角句读供拆句。
fn normalize(text: &str) -> String {
    text.replace('「', "\"").replace('」', "\"")
        .replace('『', "\"").replace('』', "\"")
        .replace('“', "\"").replace('”', "\"")
        .replace('‘', "\'").replace('’', "\'")
        .trim().to_string()
}

/// 剥离引号内的转述片段。
fn strip_quoted(text: &str) -> String {
    let mut out = String::with_capacity(text.len());
    let mut inside = false;
    for ch in text.chars() {
        if ch == '"' { inside = !inside; out.push(' '); } else if !inside { out.push(ch); }
    }
    out
}

/// 按句末标点与逗号拆成候选分句。
fn split_clauses(text: &str) -> Vec<String> {
    let mut parts = Vec::new();
    let mut buf = String::new();
    for ch in text.chars() {
        if matches!(ch, '。' | '！' | '？' | '；' | '!' | '?' | ';' | '\n' | ',' | '，') {
            let trimmed = buf.trim();
            if !trimmed.is_empty() { parts.push(trimmed.to_string()); }
            buf.clear();
        } else {
            buf.push(ch);
        }
    }
    let trimmed = buf.trim();
    if !trimmed.is_empty() { parts.push(trimmed.to_string()); }
    parts
}

/// 纯表情 / 单字敷衍 / 标点：不构成主动靠近。
fn no_substance(text: &str) -> bool {
    !text.chars().any(|c| c.is_alphanumeric() && !FILLER_CHARS.contains(&c))
}

/// 「我（和|跟|与|的）?第三人称对象」结构：恒定视为第三方事件。
fn is_my_third_party(sentence: &str) -> bool {
    for obj in MY_THIRD_PARTY_OBJECT {
        for prefix in ["", "和", "跟", "与", "的"] {
            if sentence.contains(&format!("我{prefix}{obj}")) { return true; }
        }
    }
    false
}

/// 判断这句话指向当前关系还是第三个人的事。
fn target_of(sentence: &str) -> Target {
    if sentence.starts_with('"') && sentence.ends_with('"') && sentence.len() >= 2 {
        return Target::Quoted;
    }
    if is_my_third_party(sentence) {
        return Target::ThirdParty;
    }
    let has_self = contains_any(sentence, SELF_STRONG) || sentence.contains('你') || sentence.contains('我');
    let has_third = contains_any(sentence, THIRD_PARTY);
    if has_third && !has_self { Target::ThirdParty } else { Target::Self_ }
}

/// 归类主动靠近的内容。
fn category_of(sentence: &str, apologetic: bool) -> Category {
    if apologetic { Category::Apology }
    else if contains_any(sentence, EXPLAIN) { Category::Explain }
    else if contains_any(sentence, CARE) { Category::Care }
    else { Category::Share }
}

fn neutral(reason: &'static str) -> IntentVerdict {
    IntentVerdict { intent: Intent::Neutral, target: Target::ThirdParty, strength: Strength::Weak, category: Category::None, reason }
}

fn rank(intent: Intent) -> u8 {
    match intent {
        Intent::Hurtful => 4,
        Intent::Breakup => 3,
        Intent::Repair => 2,
        Intent::Approach => 1,
        Intent::Neutral => 0,
    }
}

/// 单句裁决，固定优先级与出现顺序无关。
fn evaluate_sentence(sentence: &str) -> IntentVerdict {
    let target = target_of(sentence);
    if target == Target::Quoted { return neutral("引用"); }
    if contains_any(sentence, HURTFUL_INSULT) {
        return IntentVerdict { intent: Intent::Hurtful, target, strength: Strength::Strong, category: Category::None, reason: "明确伤害" };
    }
    if target != Target::Self_ { return neutral("第三人称或转述"); }
    if contains_any(sentence, BREAKUP) {
        return IntentVerdict { intent: Intent::Breakup, target, strength: Strength::Strong, category: Category::None, reason: "明确结束当前关系" };
    }
    let apologetic = contains_any(sentence, APOLOGY);
    let category = category_of(sentence, apologetic);
    let substantive = sentence.chars().count() >= 10 || contains_any(sentence, SUBSTANTIVE);
    if apologetic && substantive {
        return IntentVerdict { intent: Intent::Repair, target, strength: Strength::Strong, category: Category::Apology, reason: "有内容的道歉" };
    }
    if no_substance(sentence) { return neutral("无实质内容"); }
    let dialogue = contains_any(sentence, SELF_STRONG) || sentence.contains('你')
        || sentence.contains('我') || category != Category::Share;
    if !dialogue { return neutral("无对话指向的普通闲聊"); }
    IntentVerdict { intent: Intent::Approach, target, strength: Strength::Weak, category, reason: "主动靠近" }
}

/// 评价整段用户输入：按句拆分后取最高优先级意图。
///
/// 整段先判强修复与明确伤害（跨逗号才构成有内容的道歉），其余按分句取最高优先级，
/// 避免「我和前女友分手了，我们别联系了」被前句带偏。
pub fn evaluate(text: &str) -> IntentVerdict {
    let unified = normalize(text);
    let normalized = strip_quoted(&unified);
    let trimmed = normalized.trim();
    if trimmed.is_empty() || (unified.contains('"') && contains_any(trimmed, META_QUOTE)) {
        return neutral("引用或空输入");
    }
    let whole = evaluate_sentence(trimmed);
    if whole.intent == Intent::Repair || whole.intent == Intent::Hurtful { return whole; }
    split_clauses(trimmed).into_iter().map(|s| evaluate_sentence(&s))
        .max_by_key(|v| rank(v.intent)).unwrap_or_else(|| neutral("空输入"))
}

/// 判断用户是否明确对当前角色提出结束关系。
pub fn wants_breakup(text: &str) -> bool {
    evaluate(text).intent == Intent::Breakup
}

/// 近期表态受条数（[RECENT_MAX]）与时长（[RECENT_WINDOW_MS]）约束。
pub fn recent_has_breakup(recent_user_texts: &[(String, i64)], now: i64) -> bool {
    recent_user_texts.iter().rev().take(RECENT_MAX).any(|(text, at)| {
        *at >= now - RECENT_WINDOW_MS && *at <= now && wants_breakup(text)
    })
}

/// 给评价理由加内部证据前缀；进 prompt 前由 `mood::strip_evidence_prefix` 剥离。
pub fn evidence_why(strength: Strength, category: Category, text: &str) -> String {
    if strength == Strength::Strong && category == Category::None {
        format!("{EVIDENCE_PREFIX}HURTFUL:NONE]{text}")
    } else {
        let s = if strength == Strength::Strong { "STRONG" } else { "WEAK" };
        format!("{EVIDENCE_PREFIX}{s}:{}]{text}", category.as_str())
    }
}

/// 剥离内部证据前缀，只保留自然评价文字。
pub fn strip_evidence_prefix(why: &str) -> &str {
    if let Some(rest) = why.strip_prefix(EVIDENCE_PREFIX) {
        if let Some(idx) = rest.find(']') { return rest[idx + 1..].trim_start(); }
    }
    why
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn third_party_and_quotes_do_not_breakup() {
        for text in ["我和前女友分手了", "我兄弟分手了", "听说他俩绝交了", "我前任把我拉黑了", "「我们分手吧」这句话我说过"] {
            assert_eq!(Intent::Neutral, evaluate(text).intent, "{text}");
        }
    }

    #[test]
    fn explicit_breakup_and_injury_priority() {
        for text in ["我和你分手吧", "我们绝交吧，以后别联系了", "我拉黑你了", "我们算了"] {
            assert_eq!(Intent::Breakup, evaluate(text).intent, "{text}");
        }
        assert_eq!(Intent::Breakup, evaluate("我和前女友分手了，我们别联系了").intent);
        assert_eq!(Intent::Hurtful, evaluate("对不起，但你怎么这么烦").intent);
        assert_eq!(Intent::Hurtful, evaluate("你根本不在乎我，随你便").intent);
        assert_eq!(Intent::Neutral, evaluate("今天天气不错").intent);
    }

    #[test]
    fn repair_requires_substance() {
        let bare = evaluate("对不起");
        assert_eq!(Intent::Approach, bare.intent);
        assert_eq!(Strength::Weak, bare.strength);
        assert_eq!(Category::Apology, bare.category);
        let real = evaluate("我错了，刚才不该那样说，以后不会了");
        assert_eq!(Intent::Repair, real.intent);
        assert_eq!(Strength::Strong, real.strength);
        assert_eq!(Category::Care, evaluate("怎么了？").category);
    }

    #[test]
    fn deterministic_jitter_matches_mobile_golden_values() {
        assert!((jitter("1|0|1000|我错了") - 0.5235297535685836).abs() < 1e-12);
        assert!((jitter("1|0|2000|怎么了") - 0.05987359383195589).abs() < 1e-12);
        assert_eq!(jitter("1|0|1000|我错了"), jitter("1|0|1000|我错了"));
        assert_ne!(jitter("1|0|1000|我错了"), jitter("1|0|2000|怎么了"));
        assert!((0.0..=1.0).contains(&jitter("seed-spam")));
    }

    #[test]
    fn recent_window_limits_breakup() {
        let now = 1_000_000;
        assert!(!recent_has_breakup(&[("我们分手吧".into(), now - RECENT_WINDOW_MS - 1)], now));
        assert!(recent_has_breakup(&[("我们分手吧".into(), now - 1000)], now));
        let recent: Vec<(String, i64)> = (0..RECENT_MAX).map(|_| ("在吗".into(), now - 1000)).collect();
        let mut old = vec![("我们算了".into(), now - 1000)];
        old.extend(recent);
        assert!(!recent_has_breakup(&old, now));
    }
}
