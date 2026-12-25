//! 情绪动力学：移植自手机端 `core/mood`。
//!
//! 两套系统彼此独立：情绪（本模块，v/a/tension 二维 + 张力隐变量）、关系类型。
//! 情绪事件只存"变化"，衰减在读取时惰性算、不写回；评价理由会过期，
//! 避免几小时前的旧评价一直进 prompt 让角色情绪僵住。

use crate::companion::{Attachment, MoodProfile};
use serde::{Deserialize, Serialize};
use serde_json::json;

/// 记录情绪变化的最小幅度，小于此值视为无变化。
pub const MIN_RECORDED_DELTA: f64 = 0.15;
/// 单次情绪变化的步长上限，防止一次跳变过大。
pub const MAX_STEP: f64 = 0.5;
/// 相同评价的重复检测窗口：6 小时。
pub const REPEAT_WINDOW_MS: i64 = 6 * 60 * 60 * 1000;
/// 沉默结束后的恢复窗口：30 分钟。
pub const RECOVERY_WINDOW_MS: i64 = 30 * 60 * 1000;
/// 两次沉默之间的冷却时间：24 小时。
pub const COOLDOWN_MS: i64 = 24 * 60 * 60 * 1000;
/// 沉默已读占位（手机端 MoodDirective.SILENCE_MARKER），不进模型上下文。
pub const SILENCE_MARKER: &str = "[[SILENCE]]";

/// 事件类型：情绪评价。
pub const KIND_APPRAISAL: &str = "appraisal";
/// 事件类型：沉默。
pub const KIND_SILENCE: &str = "silence";
/// 事件类型：安抚。
pub const KIND_SOOTHE: &str = "soothe";

/// 一条情绪事件（手机端 MoodEventEntity 的精简，去掉 Android Room 字段）。
#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(default)]
pub struct MoodEvent {
    pub at: i64,
    pub v: f64,
    pub a: f64,
    pub tension: f64,
    #[serde(default)]
    pub why: String,
    #[serde(default)]
    pub cause: String,
    #[serde(default = "default_kind")]
    pub kind: String,
    #[serde(default)]
    pub duration_min: i32,
    #[serde(default)]
    pub soothe_count: i32,
}

/// serde 默认值：事件类型缺省为情绪评价。
fn default_kind() -> String { KIND_APPRAISAL.into() }

/// 情绪事件的默认值实现。
impl Default for MoodEvent {
    /// 用零值与空串构造一条默认事件。
    fn default() -> Self {
        Self { at: 0, v: 0.0, a: 0.0, tension: 0.0, why: String::new(), cause: String::new(), kind: default_kind(), duration_min: 0, soothe_count: 0 }
    }
}

/// 沉默状态：是否生效、起止时间、安抚次数、严重程度与是否处于恢复期。
#[derive(Debug, Clone)]
pub struct SilenceState {
    pub active: bool,
    pub started_at: i64,
    pub ends_at: i64,
    pub soothe_count: i32,
    pub severity: f64,
    pub recovering: bool,
}

/// 读取时算出的当前情绪（数字只在代码里，不注入 prompt、不显示给用户）。
#[derive(Debug, Clone)]
pub struct MoodState {
    pub at: i64,
    pub v: f64,
    pub a: f64,
    pub tension: f64,
    pub why: String,
    pub cause: String,
    pub silence: Option<SilenceState>,
}

/// v 分五档、a 分三档，15 个可命名格子（手机端 MoodLabels）。
/// `v` 效价、`a` 唤醒度、`tension` 张力；返回对应的中文情绪标签。
pub fn mood_label(v: f64, a: f64, tension: f64) -> &'static str {
    if tension >= 0.7 && v < 0.0 { return "闷住了"; }
    let v_level = if v <= -0.6 { 0 } else if v <= -0.2 { 1 } else if v < 0.2 { 2 } else if v < 0.6 { 3 } else { 4 };
    let a_level = if a < 0.34 { 0 } else if a < 0.67 { 1 } else { 2 };
    const LABELS: [&[&str]; 5] = [
        &["低落", "委屈", "恼火"],
        &["闷", "不太舒服", "烦躁"],
        &["安静", "平静", "有点在意"],
        &["安心", "轻松", "雀跃"],
        &["满足", "高兴", "兴奋"],
    ];
    LABELS[v_level][a_level]
}

impl MoodState {
    /// 生成情绪的文字描述，带原因时附上「因为…」。
    pub fn describe(&self) -> String {
        let base = if self.tension >= 0.7 && self.v < 0.0 { "有点闷，暂时不想提这件事" } else { mood_label(self.v, self.a, self.tension) };
        if self.why.is_empty() { base.to_string() } else { format!("{base}，因为{}", self.why) }
    }
}

/// 三条档（好/平静/差），UI 与提示词共用（手机端 MoodBadge）。
/// 参数 `state` 为可选当前情绪；返回（档位，情绪标签）二元组。
pub fn badge(state: Option<&MoodState>) -> (&'static str, &'static str) {
    match state {
        None => ("平静", "平静"),
        Some(s) => {
            let grade = if s.tension >= 0.7 && s.v < 0.0 { "差" }
                else if s.v >= 0.2 { "好" }
                else if s.v <= -0.2 { "差" }
                else { "平静" };
            (grade, mood_label(s.v, s.a, s.tension))
        }
    }
}

/// 惰性算出当前情绪（手机端 MoodDynamics.at）。
/// `events` 为历史事件，`profile` 为情绪档案，`now` 为当前毫秒时间戳；返回衰减后的情绪状态。
pub fn state_at(events: &[MoodEvent], profile: &MoodProfile, now: i64) -> MoodState {
    let mut ordered = events.to_vec();
    ordered.sort_by_key(|e| e.at);
    let Some(latest) = ordered.last() else {
        return MoodState { at: now, v: profile.home_v, a: profile.home_a, tension: 0.0, why: String::new(), cause: String::new(), silence: None };
    };
    let minutes = (now - latest.at).max(0) as f64 / 60000.0;
    let factor = (-minutes / profile.tau_minutes).exp();
    let v = profile.home_v + (latest.v - profile.home_v) * factor;
    let a = profile.home_a + (latest.a - profile.home_a) * factor;
    let tension = latest.tension.clamp(0.0, 1.0) * (-minutes / (profile.tau_minutes * 3.0)).exp();
    let why = if minutes > profile.tau_minutes * 2.0 { String::new() } else { crate::intent::strip_evidence_prefix(&latest.why).to_string() };

    let last_silence = ordered.iter().rev().find(|e| e.kind == KIND_SILENCE && e.at <= now);
    let silence = last_silence.map(|s| {
        let ends_at = s.at + s.duration_min.clamp(3, 15) as i64 * 60_000;
        let after: Vec<&MoodEvent> = ordered.iter().filter(|e| {
            e.at > s.at && (e.kind == KIND_SOOTHE ||
                (e.kind == KIND_APPRAISAL && e.why.starts_with(crate::intent::EVIDENCE_PREFIX)))
        }).collect();
        let soothed = after.iter().any(|e| e.tension < 0.3);
        let active = !soothed && now < ends_at;
        let soothe_count = if soothed { 0 } else {
            s.soothe_count.max(after.iter().map(|e| e.soothe_count).max().unwrap_or(0))
        };
        SilenceState {
            active,
            started_at: s.at,
            ends_at,
            soothe_count,
            severity: s.v.abs().max(s.tension).clamp(0.0, 1.0),
            recovering: !active && (soothed || now - ends_at < RECOVERY_WINDOW_MS),
        }
    });
    MoodState {
        at: now,
        v: v.clamp(-1.0, 1.0),
        a: a.clamp(0.0, 1.0),
        tension: tension.clamp(0.0, 1.0),
        why,
        cause: latest.cause.clone(),
        silence,
    }
}

/// 模型给出的情绪声明（JSON mood 字段 / 旧哨兵解析）。
#[derive(Debug, Clone)]
pub struct MoodDirective {
    pub v: f64,
    pub a: f64,
    pub tension: Option<f64>,
    pub cause: String,
    pub why: String,
}

/// 把模型声明变成一条事件；变化太小不记，同一评价 6 小时内重复则减半（防刷）。
/// `current` 当前情绪、`directive` 模型声明、`profile` 档案、`now` 时间戳、`history` 历史事件；
/// 返回应记录的事件，若变化不足则返回 None。
pub fn apply_directive(
    current: &MoodState,
    directive: &MoodDirective,
    profile: &MoodProfile,
    now: i64,
    history: &[MoodEvent],
) -> Option<MoodEvent> {
    let raw_delta = directive.v - current.v;
    if raw_delta.abs() < MIN_RECORDED_DELTA { return None; }
    let repeated = history.iter().any(|e| {
        e.kind == KIND_APPRAISAL && now - e.at >= 0 && now - e.at <= REPEAT_WINDOW_MS && similar_why(&e.why, &directive.why)
    });
    let delta = raw_delta.clamp(-MAX_STEP, MAX_STEP) * if repeated { 0.5 } else { 1.0 };
    let v = (current.v + delta).clamp(-1.0, 1.0);
    let mut tension = current.tension.max(directive.tension.unwrap_or(0.0));
    if delta < 0.0 {
        let weight = if directive.cause == "对方" { 1.2 } else { 0.6 };
        tension += delta.abs() * 0.9 * profile.variability * weight;
    }
    Some(MoodEvent {
        at: now, v, a: directive.a, tension: tension.clamp(0.0, 1.0),
        why: directive.why.clone(), cause: directive.cause.clone(), kind: KIND_APPRAISAL.into(), ..Default::default()
    })
}

/// 单轮有效主动靠近对张力的温和回落系数（手机端 MoodDynamics.APPROACH_TENSION_FACTOR）。
pub const APPROACH_TENSION_FACTOR: f64 = 0.88;

/// 沉默期间用户主动修复的证据，全部由事件流推导，不落新表、不进 prompt。
#[derive(Debug, Clone, Default)]
pub struct RepairEvidence {
    pub rounds: usize,
    pub spread_minutes: i64,
    pub categories: usize,
    pub has_strong_repair: bool,
    pub has_hurtful: bool,
}

/// 从情绪事件流推导沉默期的修复证据：相邻不足 60 秒的连续靠近折叠为一回合，
/// 中途出现明确伤害则清空累积。
pub fn repair_evidence(events: &[MoodEvent], silence_started_at: i64) -> RepairEvidence {
    let mut tail: Vec<&MoodEvent> = events.iter()
        .filter(|e| e.at > silence_started_at && e.why.starts_with(crate::intent::EVIDENCE_PREFIX))
        .collect();
    tail.sort_by_key(|e| e.at);
    let mut ev = RepairEvidence::default();
    let mut first_at: Option<i64> = None;
    let mut last_at = i64::MIN;
    let mut categories = std::collections::HashSet::new();
    for event in tail {
        let body = event.why.strip_prefix(crate::intent::EVIDENCE_PREFIX).unwrap_or("");
        let Some(closed) = body.find(']') else { continue };
        let parts: Vec<&str> = body[..closed].split(':').collect();
        if parts.len() < 2 { continue; }
        if parts[0] == "HURTFUL" {
            ev.has_hurtful = true;
            ev.rounds = 0;
            ev.has_strong_repair = false;
            categories.clear();
            continue;
        }
        if first_at.is_none() || event.at - last_at >= crate::intent::MIN_ROUND_GAP_MS {
            if first_at.is_none() { first_at = Some(event.at); }
            last_at = event.at;
            ev.rounds += 1;
        }
        if parts[0] == "STRONG" { ev.has_strong_repair = true; }
        categories.insert(parts[1]);
    }
    ev.spread_minutes = if ev.rounds <= 1 { 0 } else { (last_at - first_at.unwrap_or(last_at)) / 60_000 };
    ev.categories = categories.len();
    ev
}

/// 由确定性种子扰动算出的本轮修复门槛（手机端 SilenceController.RecoveryThreshold）。
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct RecoveryThreshold {
    pub need_rounds: i32,
    pub need_spread_minutes: i64,
    pub need_categories: usize,
    pub strong_min_gap_ms: i64,
}

/// 带确定性种子扰动的单轮张力回落系数（手机端 MoodDynamics.approachTensionFactor）。
pub fn approach_tension_factor(profile: &MoodProfile, seed: &str) -> f64 {
    let j = crate::intent::jitter(seed);
    let amp = 0.02 + 0.05 * profile.variability;
    (APPROACH_TENSION_FACTOR + (j - 0.5) * 2.0 * amp).clamp(0.78, 0.96)
}

/// 计算本轮修复门槛，用确定性种子扰动代替固定次数（手机端 SilenceController.recoveryThreshold）。
pub fn recovery_threshold(profile: &MoodProfile, seed: &str) -> RecoveryThreshold {
    let j = crate::intent::jitter(seed);
    let amp = 0.35 + 0.65 * profile.variability;
    let shift = (j - 0.5) * 2.0 * amp;
    let (base_rounds, base_spread): (i32, i64) = match profile.attachment {
        crate::companion::Attachment::Avoidant => (4, 3),
        crate::companion::Attachment::Anxious => (2, 1),
        crate::companion::Attachment::Secure => (3, 2),
    };
    RecoveryThreshold {
        need_rounds: ((base_rounds as f64 + shift) as i32).clamp(2, 5),
        need_spread_minutes: ((base_spread as f64 + shift * 2.0) as i64).clamp(1, 4),
        need_categories: if profile.attachment == crate::companion::Attachment::Avoidant { 3 } else { 2 },
        strong_min_gap_ms: ((crate::intent::MIN_REPAIR_AFTER_SILENCE_MS as f64 * (1.0 + shift * 0.4)) as i64)
            .clamp(30_000, 120_000),
    }
}

/// 沉默是否可被修复行为提前结束（手机端 SilenceController.canRecover）。
pub fn can_recover(
    evidence: &RepairEvidence,
    profile: &MoodProfile,
    silence_started_at: i64,
    now: i64,
    seed: &str,
) -> bool {
    if evidence.has_hurtful { return false; }
    let threshold = recovery_threshold(profile, seed);
    if evidence.has_strong_repair && now - silence_started_at >= threshold.strong_min_gap_ms {
        return true;
    }
    evidence.rounds >= threshold.need_rounds as usize
        && evidence.spread_minutes >= threshold.need_spread_minutes
        && evidence.categories >= threshold.need_categories
}

/// 客户端对"用户这句话"的评价兜底：明确伤害/强修复/主动靠近时直接记事件，
/// 不等模型自愿填 mood（实测模型 246 轮只填 1 次）。命中则跳过 directive 避免双计。
/// `seed` 为确定性扰动种子，与手机端 `MoodDynamics.appraiseInput` 对齐；命中返回事件否则 None。
pub fn appraise_input(
    current: &MoodState,
    user_input: &str,
    profile: &MoodProfile,
    now: i64,
    seed: &str,
) -> Option<MoodEvent> {
    use crate::intent::{Category, Intent, Strength};
    let verdict = crate::intent::evaluate(user_input);
    let effective_seed = if seed.is_empty() { format!("{user_input}|{now}") } else { seed.to_string() };
    match verdict.intent {
        Intent::Hurtful => Some(MoodEvent {
            at: now,
            v: (current.v - 0.35 * profile.variability - 0.1).clamp(-1.0, 1.0),
            a: (current.a + 0.15).clamp(0.0, 1.0),
            tension: (current.tension + 0.35 * profile.variability + 0.2).clamp(0.0, 1.0),
            why: crate::intent::evidence_why(Strength::Strong, Category::None, "对方刚才的话让我难受"),
            cause: "对方".into(), kind: KIND_APPRAISAL.into(), ..Default::default()
        }),
        Intent::Repair | Intent::Approach => Some(MoodEvent {
            at: now,
            v: (current.v + 0.2).clamp(-1.0, 1.0),
            a: (current.a * 0.85).clamp(0.0, 1.0),
            tension: (current.tension * approach_tension_factor(profile, &effective_seed)).clamp(0.0, 1.0),
            why: crate::intent::evidence_why(verdict.strength, verdict.category, "对方在主动靠近，我愿意缓下来"),
            cause: "对方".into(), kind: KIND_APPRAISAL.into(), ..Default::default()
        }),
        Intent::Breakup | Intent::Neutral => None,
    }
}

/// 沉默是一条显式事件，时长 3–15 分钟封顶（手机端 startSilence）。
/// `severity` 决定时长（≥0.5 取 10 分钟否则 4 分钟）；返回沉默事件。
pub fn start_silence(current: &MoodState, now: i64, severity: f64) -> MoodEvent {
    let minutes = if severity >= 0.5 { 10 } else { 4 };
    MoodEvent {
        at: now,
        v: (current.v - 0.05).clamp(-1.0, 1.0),
        a: (current.a + 0.1).clamp(0.0, 1.0),
        tension: current.tension.max(0.85).clamp(0.0, 1.0),
        why: "不想说话，先缓一缓".into(), cause: "对方".into(), kind: KIND_SILENCE.into(),
        duration_min: minutes.clamp(3, 15), ..Default::default()
    }
}

/// 哄成功：张力清零、情绪往回走；失败只记次数（手机端 soothe）。
/// `success` 表示是否哄成功，`soothe_count` 为累计安抚次数；返回安抚事件。
pub fn soothe(current: &MoodState, now: i64, success: bool, soothe_count: i32) -> MoodEvent {
    if success {
        MoodEvent { at: now, v: (current.v + 0.25).clamp(-1.0, 1.0), a: (current.a * 0.8).clamp(0.0, 1.0), tension: 0.1, why: "对方主动靠近了，我愿意缓下来".into(), cause: "对方".into(), kind: KIND_SOOTHE.into(), ..Default::default() }
    } else {
        MoodEvent { at: now, v: current.v, a: current.a, tension: current.tension, why: "还没缓过来".into(), cause: "对方".into(), kind: KIND_SOOTHE.into(), soothe_count, ..Default::default() }
    }
}

/// 是否开始沉默：责任在对方 + 明显负向 + 有理由 + 张力过阈值，且 24h 内没沉默过。
/// `enabled` 为功能开关，`events` 用于冷却检查；返回是否触发沉默。
pub fn should_start_silence(state: &MoodState, directive: &MoodDirective, profile: &MoodProfile, events: &[MoodEvent], now: i64, enabled: bool) -> bool {
    if !enabled { return false; }
    if directive.cause != "对方" || directive.why.is_empty() { return false; }
    if directive.v > -0.3 { return false; }
    if state.tension < profile.tension_threshold { return false; }
    let last = events.iter().filter(|e| e.kind == KIND_SILENCE).map(|e| e.at).max();
    last.map(|at| now - at >= COOLDOWN_MS).unwrap_or(true)
}

/// 计算沉默严重程度：取负效价与张力的较大者，限制在 0..1。
pub fn silence_severity(state: &MoodState) -> f64 { (-state.v).max(state.tension).clamp(0.0, 1.0) }

/// 情绪的动态区提示词（mood_volatile.tmpl）。只进动态区，绝不进稳定 system。
/// `state` 为当前情绪、`profile` 档案、`enabled` 开关、`kind` 关系类型；返回渲染后的提示词。
pub fn volatile_prompt(state: Option<&MoodState>, profile: &MoodProfile, enabled: bool, kind: crate::companion::RelationKind) -> String {
    if !enabled { return String::new(); }
    let (badge_label, _) = badge(state);
    let close = matches!(kind, crate::companion::RelationKind::LOVER | crate::companion::RelationKind::FAMILY | crate::companion::RelationKind::BESTIE | crate::companion::RelationKind::BRO);
    let unfamiliar = matches!(kind, crate::companion::RelationKind::STRANGER | crate::companion::RelationKind::MENTOR);
    let rival = matches!(kind, crate::companion::RelationKind::RIVAL | crate::companion::RelationKind::ENEMY);
    crate::template::render("mood_volatile", &json!({
        "hasState": state.is_some(),
        "noState": state.is_none(),
        "badge": badge_label,
        "stateText": state.map(|s| s.describe()).unwrap_or_default(),
        "recovering": state.and_then(|s| s.silence.as_ref()).map(|s| s.recovering).unwrap_or(false),
        "displayClose": close,
        "displayUnfamiliar": unfamiliar,
        "displayRival": rival,
        "displayDefault": !close && !unfamiliar && !rival,
        "attachAnxious": profile.attachment == Attachment::Anxious,
        "attachAvoidant": profile.attachment == Attachment::Avoidant,
        "attachSecure": profile.attachment == Attachment::Secure,
    }))
}

/// 字符二元组 Jaccard，重复评价判定（与手机端 similarWhy 一致）。
fn similar_why(a: &str, b: &str) -> bool {
    let sa: String = a.chars().filter(|c| !c.is_whitespace()).collect();
    let sb: String = b.chars().filter(|c| !c.is_whitespace()).collect();
    if sa == sb { return true; }
    if sa.chars().count() < 2 || sb.chars().count() < 2 { return false; }
    let ga: std::collections::HashSet<String> = sa.chars().collect::<Vec<_>>().windows(2).map(|w| w.iter().collect()).collect();
    let gb: std::collections::HashSet<String> = sb.chars().collect::<Vec<_>>().windows(2).map(|w| w.iter().collect()).collect();
    let inter = ga.intersection(&gb).count();
    let union = ga.len() + gb.len() - inter;
    union > 0 && inter as f64 / union as f64 >= 0.55
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::companion::{Personality, RelationKind};

    /// 用默认人格构造一份测试用情绪档案。
    fn profile() -> MoodProfile { MoodProfile::from_personality(&Personality::default()) }

    /// 验证情绪随时间衰减回稳态值。
    #[test]
    fn decay_toward_home() {
        let p = profile();
        let events = vec![MoodEvent { at: 0, v: -0.8, a: 0.9, tension: 0.5, ..Default::default() }];
        let s = state_at(&events, &p, 90 * 60_000); // 一个 τ 后
        assert!(s.v > -0.8 && s.v < p.home_v);
        assert!(s.tension < 0.5);
    }

    /// 验证情绪档位分为好/平静/差三级。
    #[test]
    fn badge_three_grades() {
        assert_eq!(badge(None).0, "平静");
        let good = MoodState { at: 0, v: 0.5, a: 0.3, tension: 0.0, why: String::new(), cause: String::new(), silence: None };
        assert_eq!(badge(Some(&good)).0, "好");
        let bad = MoodState { at: 0, v: -0.5, a: 0.3, tension: 0.9, why: String::new(), cause: String::new(), silence: None };
        assert_eq!(badge(Some(&bad)).0, "差");
    }

    /// 验证伤害/道歉语句能触发兜底评价，中性语句不触发。
    #[test]
    fn appraise_hurtful_and_soothing() {
        let s = state_at(&[], &profile(), 1000);
        assert!(appraise_input(&s, "你根本不在乎我，滚开", &profile(), 1000, "").is_some());
        assert!(appraise_input(&s, "对不起，我错了，别生气", &profile(), 1000, "").is_some());
        assert!(appraise_input(&s, "今天天气不错", &profile(), 1000, "").is_none());
    }

    /// 验证动态提示词含档位，且关闭时为空。
    #[test]
    fn volatile_prompt_has_badge() {
        let out = volatile_prompt(None, &profile(), true, RelationKind::STRANGER);
        assert!(out.contains("此刻心情："));
        assert!(volatile_prompt(None, &profile(), false, RelationKind::STRANGER).is_empty());
    }

    /// 验证确定性种子扰动让门槛与回落系数随种子变化、同种子可复现且与手机端同值。
    #[test]
    fn deterministic_seed_changes_threshold_and_tension_factor() {
        let p = profile();
        let a = "1|0|1000|我错了";
        let b = "1|0|2000|怎么了";
        let t1 = recovery_threshold(&p, a);
        let t2 = recovery_threshold(&p, b);
        assert_eq!(t1, recovery_threshold(&p, a));
        assert_ne!(t1, t2);
        assert!((2..=5).contains(&t1.need_rounds));
        assert!((1..=4).contains(&t1.need_spread_minutes));
        assert!((30_000..=120_000).contains(&t1.strong_min_gap_ms));
        let f1 = approach_tension_factor(&p, a);
        let f2 = approach_tension_factor(&p, b);
        assert_eq!(f1, approach_tension_factor(&p, a));
        assert!((f1 - f2).abs() > 0.001);
        assert!((0.78..=0.96).contains(&f1));
    }
}
