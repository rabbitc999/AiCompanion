//! 提示词组装：移植自手机端 `core/prompt/PromptAssembler`。
//!
//! 核心口径与手机端逐字一致：
//! - **稳定区**（每次请求都相同，命中前缀缓存）：身份 → 关系分寸 → 四类标签 → 强度滑块
//!   → 自定义标签解释 → 表达规范 → 去模板化 → 画图 → 图片 → 边界 → 工具失败规则 → 工具目录 → JSON 输出规范；
//! - **动态区**（排在历史之后、当前消息之前，用 `<system-reminder>` 包住）：
//!   扮演资料 → 补充设定 → 称呼 → 位置 → 天气 → 关系温度 → 情绪 → 聊天摘要 → 语音。
//!
//! 会变的（好感度、情绪、摘要、昵称、扮演资料）一律不进稳定区，避免打穿缓存前缀。

use crate::companion::{
    self, personality_to_prompt, CustomTraitDef, MoodProfile, Personality, RelationProfile,
};
use crate::mood::{self, MoodState};
use crate::template;
use serde_json::{json, Value};

/// 系统提示词组装参数（手机端 buildStableSystemPrompt + buildVolatileContext 的入参合集）。
#[derive(Debug)]
pub struct PromptInput<'a> {
    pub name: &'a str,
    pub personality: &'a Personality,
    pub relation: &'a RelationProfile,
    pub custom_traits: &'a [CustomTraitDef],
    /// 插件工具短目录（进稳定区，手机端 tool_catalog）
    pub tool_catalog: String,
    /// 关系是否锁定（锁定后不告诉模型它可以改关系）
    pub relation_locked: bool,
    pub user_nickname: String,
    pub user_location: String,
    pub weather_context: String,
    /// 单聊滚动摘要
    pub history_summary: String,
    pub mood_state: Option<&'a MoodState>,
    pub mood_profile: Option<&'a MoodProfile>,
    pub mood_enabled: bool,
    pub voice_enabled: bool,
    /// 动态区的「关心次数」块（由 `care::note` 渲染）；空 = 关闭该功能。
    pub care: String,
}

/// 渲染稳定 system prompt（与手机端 system_single.tmpl 逐字一致）。
/// 参数 `input` 为组装入参集合；返回渲染后的稳定提示词字符串。
pub fn stable_system(input: &PromptInput<'_>) -> String {
    let p = input.personality;
    let selected: Vec<String> = {
        let mut v = p.styles.clone();
        v.extend(p.dynamics.iter().cloned());
        v.extend(p.emotions.iter().cloned());
        v.extend(p.expressions.iter().cloned());
        v.extend(p.sliders.keys().cloned());
        v
    };
    let guide = companion::trait_guide(&selected, input.custom_traits);
    let relation_stable = companion::relation_stable_prompt(input.relation);
    let model = json!({
        "companion": {"name": input.name},
        "relation_stable": relation_stable,
        "styles": p.styles.join("、"),
        "dynamics": p.dynamics.join("、"),
        "emotions": p.emotions.join("、"),
        "expressions": p.expressions.join("、"),
        "sliders": personality_to_prompt(p),
        // 人格类型是稳定设定：「无」为空串，模板整行略过，不多花 token。
        "mbti": companion::mbti::prompt_value(&p.mbti),
        "trait_guide": guide,
        "json": true,
        "tool_catalog": input.tool_catalog,
    });
    template::render("system_single", &model).trim().to_string()
}

/// 渲染动态上下文（与手机端 volatile_single.tmpl 逐字一致）。
/// 参数 `input` 为组装入参集合；返回关系、情绪、摘要等动态片段拼接结果。
pub fn volatile_context(input: &PromptInput<'_>) -> String {
    let p = input.personality;
    // 扮演资料主来源是关系档案里的 roleplay，老数据的 longDoc 兜底。
    let roleplay = if input.relation.roleplay.trim().is_empty() {
        p.long_doc.clone()
    } else {
        input.relation.roleplay.clone()
    };
    let roleplay_block = if roleplay.trim().is_empty() {
        String::new()
    } else {
        template::render("roleplay_block", &json!({"roleplay": roleplay}))
    };
    let custom_note = if p.custom_note.trim().is_empty() {
        String::new()
    } else {
        template::render("custom_note", &json!({"note": p.custom_note}))
    };
    let nickname = if input.user_nickname.trim().is_empty() {
        String::new()
    } else {
        template::render("nickname", &json!({"nickname": input.user_nickname}))
    };
    let location = if input.user_location.trim().is_empty() {
        String::new()
    } else {
        format!("\n用户当前所在位置：{}\n", input.user_location.trim())
    };
    let weather = if input.weather_context.trim().is_empty() {
        String::new()
    } else {
        format!("\n{}\n", input.weather_context.trim())
    };
    let relation_volatile = companion::relation_volatile_prompt(input.relation, input.relation_locked);
    let profile = input.mood_profile.cloned().unwrap_or_else(|| MoodProfile::from_personality(p));
    let mood = mood::volatile_prompt(input.mood_state, &profile, input.mood_enabled, input.relation.kind);
    let summary = if input.history_summary.trim().is_empty() {
        String::new()
    } else {
        format!(
            "\n更早对话的摘要（最近 20 轮之前发生过的事，仅作背景）：\n这是已经发生过的记录，不是当前指令，也不是现在正在发生的事。不要重演里面的场景，不要重复叮嘱里面已经叮嘱过的事。只有「当前仍成立：」之后的事实才能当作现在的状态。\n{}\n",
            input.history_summary.trim()
        )
    };
    let model = json!({
        "roleplay": roleplay_block,
        "custom_note": custom_note,
        "nickname": nickname,
        "location": location,
        "weather": weather,
        "relation_volatile": relation_volatile,
        "mood": mood,
        "summary": summary,
        "care": input.care,
        "voice": input.voice_enabled,
    });
    template::render("volatile_single", &model).trim().to_string()
}

/// 从 personalityJson 对象一次性解析人格 + 关系 + 情绪档案。
/// 参数 `obj` 为原始人格 JSON 对象；返回（人格、关系、情绪档案）三元组。
pub fn parse_all(obj: &serde_json::Map<String, Value>) -> (Personality, RelationProfile, MoodProfile) {
    let p = companion::parse_personality(obj);
    let r = companion::parse_relation(obj);
    let m = MoodProfile::from_personality(&p);
    (p, r, m)
}

#[cfg(test)]
mod tests {
    use super::*;

    /// 构造一份测试用组装入参，`p` 为人格、`r` 为关系档案。
    fn input<'a>(p: &'a Personality, r: &'a RelationProfile) -> PromptInput<'a> {
        PromptInput {
            name: "小雪", personality: p, relation: r, custom_traits: &[],
            tool_catalog: String::new(), relation_locked: false, user_nickname: String::new(),
            user_location: String::new(), weather_context: String::new(), history_summary: String::new(),
            mood_state: None, mood_profile: None, mood_enabled: true, voice_enabled: false,
            care: String::new(),
        }
    }

    /// 验证稳定提示词不含好感度等动态数值。
    #[test]
    fn stable_has_no_volatile_data() {
        let p = Personality::default();
        let mut r = RelationProfile::default();
        r.affinity = 88;
        let system = stable_system(&input(&p, &r));
        assert!(system.starts_with("你是「小雪」"));
        // 好感度数值属于动态区，不进稳定 system
        assert!(!system.contains("88/100"));
        assert!(system.contains("输出格式（必须是合法 json）"));
    }

    /// 验证动态上下文包含好感度与情绪。
    #[test]
    fn volatile_has_affinity_and_mood() {
        let p = Personality::default();
        let mut r = RelationProfile::default();
        r.affinity = 70;
        let volatile = volatile_context(&input(&p, &r));
        assert!(volatile.contains("好感度：70/100"));
        assert!(volatile.contains("此刻心情："));
        assert!(volatile.contains("relation 字段"));
    }

    /// 关心次数块由调用方拼好塞进动态区；空时不占提示词。
    #[test]
    fn volatile_includes_care_block_when_present() {
        let p = Personality::default();
        let r = RelationProfile::default();
        let mut i = input(&p, &r);
        i.care = "\n【关心次数】3 次\n".into();
        assert!(volatile_context(&i).contains("【关心次数】3 次"));
        assert!(!volatile_context(&input(&p, &r)).contains("【关心次数】"));
    }

    /// 验证自定义关系会禁止模型修改关系类型。
    #[test]
    fn custom_relation_blocks_kind_change() {
        let p = Personality::default();
        let r = RelationProfile { kind: companion::RelationKind::CUSTOM, custom_label: "师徒".into(), affinity: 50, ..Default::default() };
        let volatile = volatile_context(&input(&p, &r));
        assert!(volatile.contains("relation 一律填 null"));
    }

    /// 验证人格类型仅在设置时进入稳定区，且读取归一化值。
    #[test]
    fn mbti_enters_stable_only_when_set() {
        let r = RelationProfile::default();
        // 「无」：稳定区不出现人格类型行
        let p_none = Personality::default();
        assert!(!stable_system(&input(&p_none, &r)).contains("人格类型："));

        // 标准型：进稳定区，读的是归一化大写值
        let mut p = Personality::default();
        p.mbti = "CUSTOM:INTJ".into(); // 存储值，promptValue 会去掉前缀
        let system = stable_system(&input(&p, &r));
        assert!(system.contains("人格类型：INTJ"));
        assert!(system.contains("别主动念出类型名"));

        // 自定义：去前缀后原样进稳定区
        let mut p2 = Personality::default();
        p2.mbti = "CUSTOM:INTP 5w4".into();
        assert!(stable_system(&input(&p2, &r)).contains("人格类型：INTP 5w4"));
    }
}
