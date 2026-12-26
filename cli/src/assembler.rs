//! 提示词组装：移植自手机端 `core/prompt/PromptAssembler`。
//!
//! 核心口径与手机端逐字一致：
//! - **稳定区**（每次请求都相同，命中前缀缓存）：身份 → 关系分寸 → 四类标签 → 强度滑块
//!   → 自定义标签解释 → 表达规范 → 去模板化 → 画图 → 图片 → 边界 → 工具失败规则 → 工具目录 → JSON 输出规范；
//!   角色定位为 `ADVISOR` 时改走 `system_advisor.tmpl`，换用军师边界与 `rules_advisor_json` 输出契约；
//! - **动态区**（排在历史之后、当前消息之前，用 `<system-reminder>` 包住）：
//!   军师背景资料 → 扮演资料 → 称呼 → 位置 → 天气 → relation 字段说明 → 情绪 → 聊天摘要 → 关心次数 → 语音。
//!
//! 会变的（军师资料、情绪、摘要、昵称、扮演资料）一律不进稳定区，避免打穿缓存前缀；
//! 角色级 `moodEnabled` / `relationEnabled` 同时控制稳定区 JSON 契约与动态区段，
//! 关闭后不注入关系档案、relation 指令、情绪块与关心次数块。

use crate::companion::{
    self, personality_to_prompt, CustomTraitDef, MoodProfile, Personality, RelationProfile,
};
use crate::mood::{self, MoodState};
use crate::persona::PersonaKind;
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
    /// 角色级情绪开关（缺省 true；与旧全局 settings.mood_enabled 收敛后由 chat.rs 传入）
    pub mood_enabled: bool,
    /// 角色级角色定位：决定稳定区模板与 JSON 输出契约
    pub persona_kind: PersonaKind,
    /// 角色级关系开关（缺省 true）：关闭后不注入关系档案、relation 指令与关心次数
    pub relation_enabled: bool,
    /// 军师场景（仅 ADVISOR 进稳定区，空则模板略过该行）
    pub advisor_scene: String,
    /// 军师语气（仅 ADVISOR 进稳定区，空则模板略过该行）
    pub advisor_tone: String,
    /// 军师常驻背景资料（只进动态区，绝不进稳定 system，避免改资料打穿前缀缓存）
    pub advisor_profile: String,
    /// 陪伴模式是否生效：仅陪伴类型 + 开关开，开启时禁止责怪久未回复
    pub companion_mode: bool,
    pub voice_enabled: bool,
    /// 动态区的「关心次数」块（由 `care::note` 渲染）；空 = 关闭该功能。
    pub care: String,
}

// ---- 稳定区：按角色定位选模板 ----

/// 渲染稳定 system prompt（陪伴角色与 `system_single.tmpl` 逐字一致，军师角色走 `system_advisor.tmpl`）。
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
    // 角色定位是稳定设定：军师走独立模板与输出契约，陪伴角色保持原模板逐字节不变。
    let advisor = input.persona_kind.is_advisor();
    let template_name = if advisor { "system_advisor" } else { "system_single" };
    // 关系关闭时连稳定区的关系档案也不注入，避免给军师/无关系角色塞入亲密分寸。
    let relation_stable = if input.relation_enabled {
        companion::relation_stable_prompt(input.relation)
    } else {
        String::new()
    };
    let model = json!({
        "companion": {"name": input.name},
        // 模板引擎只支持真值判断，不支持字符串 == 比较，因此显式传 advisor 布尔。
        "advisor": advisor,
        "advisorScene": input.advisor_scene,
        "advisorTone": input.advisor_tone,
        "moodEnabled": input.mood_enabled,
        "relationEnabled": input.relation_enabled,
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
    template::render(template_name, &model).trim().to_string()
}

// ---- 动态区：军师资料与角色级开关门控 ----

/// 渲染动态上下文（与手机端 `volatile_single.tmpl` 逐字一致）。
/// 参数 `input` 为组装入参集合；返回关系、情绪、摘要等动态片段拼接结果。
pub fn volatile_context(input: &PromptInput<'_>) -> String {
    let p = input.personality;
    // 军师背景资料单独成块放在动态区最前；空白不渲染，避免多余空行。
    let advisor_profile = if input.advisor_profile.trim().is_empty() {
        String::new()
    } else {
        format!("\n{}", template::render("advisor_profile", &json!({
            "advisor_profile": input.advisor_profile.trim(),
        })))
    };
    // 文字扮演资料统一放在人格的 longDoc（原补充设定 / 旧 roleplay 已迁移进来）
    let roleplay_block = if p.long_doc.trim().is_empty() {
        String::new()
    } else {
        template::render("roleplay_block", &json!({"roleplay": p.long_doc}))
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
    // 关系系统关闭时 relation_directive 与 care 一并置空；情绪由 mood::volatile_prompt 按 mood_enabled 置空。
    let relation_directive = if input.relation_enabled {
        companion::relation_directive_prompt(input.relation, input.relation_locked)
    } else {
        String::new()
    };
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
        "advisor_profile": advisor_profile,
        "roleplay": roleplay_block,
        "nickname": nickname,
        "location": location,
        "weather": weather,
        "moodEnabled": input.mood_enabled,
        "relationEnabled": input.relation_enabled,
        // 陪伴模式仅对陪伴类型有效：即使调用方误传 true，军师也不渲染该规则
        "companionMode": input.companion_mode && !input.persona_kind.is_advisor(),
        "relation_directive": relation_directive,
        "mood": mood,
        "summary": summary,
        "care": if input.relation_enabled { input.care.clone() } else { String::new() },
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
            mood_state: None, mood_profile: None, mood_enabled: true,
            persona_kind: PersonaKind::Companion, relation_enabled: true,
            advisor_scene: String::new(), advisor_tone: String::new(), advisor_profile: String::new(),
            companion_mode: false, voice_enabled: false,
            care: String::new(),
        }
    }

    /// 验证稳定提示词不含扮演资料等动态内容。
    #[test]
    fn stable_has_no_volatile_data() {
        let mut p = Personality::default();
        p.long_doc = "老朋友设定".into();
        let r = RelationProfile::default();
        let system = stable_system(&input(&p, &r));
        assert!(system.starts_with("你是「小雪」"));
        assert!(!system.contains("老朋友设定"));
        assert!(system.contains("输出格式（必须是合法 json）"));
    }

    /// 验证动态上下文包含扮演资料、relation 字段说明与情绪。
    #[test]
    fn volatile_has_roleplay_directive_and_mood() {
        let mut p = Personality::default();
        p.long_doc = "老朋友设定".into();
        let r = RelationProfile::default();
        let volatile = volatile_context(&input(&p, &r));
        assert!(volatile.contains("老朋友设定"));
        assert!(volatile.contains("此刻心情："));
        assert!(volatile.contains("relation 字段"));
        assert!(!volatile.contains("好感度"));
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
        let r = RelationProfile { kind: companion::RelationKind::CUSTOM, custom_label: "师徒".into(), ..Default::default() };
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

    // ---- 军师角色定位与角色级开关测试 ----

    /// 验证军师稳定区走独立模板与 JSON 输出契约，场景/语气进稳定区、背景资料不进。
    #[test]
    fn advisor_stable_uses_own_template_and_volatile_holds_profile() {
        let p = Personality::default();
        let r = RelationProfile::default();
        let mut i = input(&p, &r);
        i.persona_kind = PersonaKind::Advisor;
        i.advisor_scene = "回老板".into();
        i.advisor_tone = "稳妥".into();
        i.advisor_profile = "简历要点：三年经验".into();
        let system = stable_system(&i);
        assert!(system.starts_with("你是「小雪」，用户的私人沟通策略顾问（军师）"));
        assert!(system.contains("当前场景：回老板。"));
        assert!(system.contains("建议语气：稳妥。"));
        assert!(system.contains("只提供沟通策略与措辞建议"));
        assert!(system.contains("不要输出 relation / mood / silent 字段"));
        assert!(!system.contains("简历要点：三年经验"), "背景资料只进动态区，避免打穿前缀缓存");
        assert!(volatile_context(&i).contains("简历要点：三年经验"));
    }

    /// 验证角色级情绪/关系开关关闭后，稳定区 JSON 契约与动态区对应段同步收起。
    #[test]
    fn persona_switches_gate_stable_and_volatile() {
        let p = Personality::default();
        let r = RelationProfile::default();
        let mut i = input(&p, &r);
        i.mood_enabled = false;
        i.relation_enabled = false;
        i.care = "\n【关心次数】3 次\n".into();
        let system = stable_system(&i);
        assert!(!system.contains("\"relation\""));
        assert!(!system.contains("\"mood\""));
        let volatile = volatile_context(&i);
        assert!(!volatile.contains("【你此刻的状态与分寸】"));
        assert!(!volatile.contains("此刻心情："));
        assert!(!volatile.contains("relation 字段"));
        assert!(!volatile.contains("【关心次数】"));
    }

    /// 验证陪伴模式规则只在陪伴模式开启时注入动态区，军师即使传 true 也不注入。
    #[test]
    fn companion_mode_rule_only_for_companion() {
        let p = Personality::default();
        let r = RelationProfile::default();
        let mut i = input(&p, &r);
        i.companion_mode = true;
        assert!(volatile_context(&i).contains("【陪伴模式】"));
        assert!(volatile_context(&i).contains("不要提起隔了多久"));

        i.companion_mode = false;
        assert!(!volatile_context(&i).contains("【陪伴模式】"));

        i.persona_kind = PersonaKind::Advisor;
        i.companion_mode = true;
        assert!(!volatile_context(&i).contains("【陪伴模式】"));
    }

    /// 验证角色级关系锁定禁止模型改关系；仅陪伴类型生效。
    #[test]
    fn relation_lock_is_character_scoped() {
        let p = Personality::default();
        let r = RelationProfile::default();
        let mut i = input(&p, &r);
        i.relation_locked = true;
        let volatile = volatile_context(&i);
        assert!(volatile.contains("relation 一律填 null"));
        assert!(!volatile.contains("\"kind\""));

        i.relation_locked = false;
        assert!(volatile_context(&i).contains("\"kind\""));
    }
}
