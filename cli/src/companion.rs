//! 角色设定数据模型：人格标签 / 强度滑块 / 自定义标签 / 性别 / 关系档案 / 情绪档案 / 角色定位开关。
//!
//! 移植自手机端 `core/companion` + `core/relation` + `core/mood/MoodProfile`。
//! 关键设计：**所有设定都折叠进一个 personalityJson 对象**（与手机端 CompanionEntity 一致），
//! 读取时按"读 → 改 → 写回"保留未知字段，避免版本升级时把用户其它设定弄丢。
//! 这样 CLI 与手机端的角色档案是同一套 schema，可以互相搬运。

use serde::{Deserialize, Serialize};
use serde_json::{json, Map, Value};

// ---- 角色定位与角色级开关：复用 persona.rs 纯函数 ----

/// 角色定位解析入口：与手机端 `PersonaSettings` 同键同默认值。
/// 重新导出方便调用方从角色设定模块统一取用，避免两处 schema 漂移。
pub use crate::persona::{parse_persona, PersonaKind, PersonaSettings};

/// 默认角色名：没指定角色 / 首次创建的 QQ、微信模板都用这个名字。
pub const DEFAULT_NAME: &str = "糖糖";

/// 默认角色人格（糖糖，取自手机端备份角色「糖果」）：
/// 标签 / 滑块 / 关系初始值，用作 CLI 新建角色、QQ/微信默认模板的人物设置，不含任何会话记忆。
/// 末尾用 `persona::fill_defaults` 补齐 6 个角色定位/开关键；
/// `personaKind` 显式留空表示新建角色尚未选择类型（首次 `/persona` 选一次后锁定），
/// 不填则退出后自动补陪伴；其余默认「情绪开 + 关系开」，行为与老角色一致。
pub fn default_personality_json() -> Map<String, Value> {
    let mut obj = json!({
        "styles": ["黏人", "傲娇", "慢热"],
        "dynamics": ["保护欲", "恋人式陪伴"],
        "emotions": ["乐观"],
        "expressions": ["偶尔暧昧", "轻松玩笑", "短句"],
        "sliders": {"主动程度": 100, "黏人程度": 100, "占有强度": 75, "毒舌程度": 0, "服从倾向": 0},
        "relationKind": "LOVER",
        "companionGender": "FEMALE"
    }).as_object().cloned().unwrap_or_default();
    crate::persona::fill_defaults(&mut obj);
    // 新建角色尚未选择类型：留空，首次 /persona 可选一次；不选则按陪伴处理。
    obj.insert(crate::persona::KEY_PERSONA_KIND.into(), Value::String(String::new()));
    obj
}

// ---------- 人格：四类多选标签 + 强度滑块 ----------

/// 人格设定。四类标签 + 五个强度滑块 + 文字扮演资料。
/// 对应手机端 PromptAssembler.Personality。
#[derive(Debug, Clone, Default, Serialize, Deserialize)]
#[serde(default)]
pub struct Personality {
    pub styles: Vec<String>,
    pub dynamics: Vec<String>,
    pub emotions: Vec<String>,
    pub expressions: Vec<String>,
    /// 滑块名 → 0..100。键用中文（与手机端一致）：主动程度/黏人程度/占有强度/毒舌程度/服从倾向。
    pub sliders: BTreeMapCompat,
    /// 人格类型 MBTI：空 =「无」不注入；标准型 / CUSTOM:xxx 进稳定区。
    pub mbti: String,
    /// 文字扮演资料（`longDoc`），原「补充设定」与旧 `roleplay` 也迁移到这里。
    pub long_doc: String,
}

// ---------- 人格类型 MBTI（手机端 core/companion/Mbti） ----------

/// 角色的人格类型（MBTI）：16 型预置 +「自定义」+「无」（默认）。
///
/// 移植自手机端 `Mbti`。「无」用空串存储且不注入 prompt——人格类型猜错一次，
/// 之后每句都会被带偏，默认不设让模型按对话内容自然表现。
/// 「自定义」存 `CUSTOM:文字`（同性别口径），支持 `3w5`、`INTP 5w4` 这类写法，
/// 所以档案只是多带一个字符串，不必改 schema。纯函数、不依赖任何运行时。
pub mod mbti {
    /// 「无」的存储值：空串，prompt 整段跳过。
    pub const NONE: &str = "";
    /// 自定义值前缀，用来和标准型区分。
    pub const CUSTOM_PREFIX: &str = "CUSTOM:";
    /// 自定义最多几个字（这句进稳定区按 token 计费，限制长度防止念句子）。
    pub const CUSTOM_MAX: usize = 24;

    /// 16 型，枚举芯片与输入校验共用同一份，避免两处列表对不上。
    pub const TYPES: &[&str] = &[
        "INTJ", "INTP", "ENTJ", "ENTP",
        "INFJ", "INFP", "ENFJ", "ENFP",
        "ISTJ", "ISFJ", "ESTJ", "ESFJ",
        "ISTP", "ISFP", "ESTP", "ESFP",
    ];

    /// 是不是「无」：空串、纯空白一律算没设。
    pub fn is_none(raw: &str) -> bool { raw.trim().is_empty() }

    /// 自定义类型的正文；不是自定义就是空串。
    /// 参数 `raw` 为存储值；返回去掉 CUSTOM: 前缀后的文本。
    pub fn custom_text(raw: &str) -> String {
        let t = raw.trim();
        if let Some(rest) = t.strip_prefix(CUSTOM_PREFIX) {
            rest.trim().to_string()
        } else {
            String::new()
        }
    }

    /// 是不是自定义类型。
    pub fn is_custom(raw: &str) -> bool { !custom_text(raw).is_empty() }

    /// 落在哪一档。未知字符串当自定义处理，不吞掉用户数据。
    /// 人格类型档位：无、标准型、自定义。未知字符串当自定义处理，不吞掉用户数据。
    #[derive(Debug, Clone, Copy, PartialEq, Eq)]
    pub enum Kind { None, Standard, Custom }

    /// 判定存储值落在哪一档。
    pub fn kind_of(raw: &str) -> Kind {
        if is_none(raw) { Kind::None }
        else if is_custom(raw) { Kind::Custom }
        else { Kind::Standard }
    }

    /// 芯片/展示用的字：自定义显示正文（空则「自定义」），没设显示「无」，标准型原样大写。
    pub fn label_of(raw: &str) -> String {
        let c = custom_text(raw);
        if !c.is_empty() { c }
        else if is_none(raw) { "无".into() }
        else { raw.trim().to_uppercase() }
    }

    /// 「选项 + 自定义文本」→ 要落库的那串值。
    /// 命中 16 型存标准大写；空 / "无" 清空；其余（含 3w5 / INTP 5w4）加前缀并截断。
    /// 把用户输入编码为存储值：16 型存标准大写，"无"清空，其余加前缀并截断。
    pub fn encode(input: &str) -> String {
        let value = input.trim();
        if value.is_empty() || value == "无" { return NONE.into(); }
        if TYPES.iter().any(|t| t.eq_ignore_ascii_case(value)) {
            return value.to_uppercase();
        }
        let truncated: String = value.chars().take(CUSTOM_MAX).collect();
        format!("{CUSTOM_PREFIX}{truncated}")
    }

    /// prompt 稳定区的值：无 → 空串（模板据此整行略过）；其余 → 可直接读的标签。
    /// 参数 `raw` 为存储值；返回注入提示词的文本。
    pub fn prompt_value(raw: &str) -> String {
        let c = custom_text(raw);
        if !c.is_empty() { c }
        else if is_none(raw) { String::new() }
        else { raw.trim().to_uppercase() }
    }
}

/// 滑块 map 的小包装：让 serde 把 Map<String,i32> 编成 JSON 对象，同时避免暴露 BTreeMap 细节。
pub type BTreeMapCompat = std::collections::BTreeMap<String, i32>;

/// 五个内置滑块的展示档位（与手机端 sliderLabel 一致）。
pub fn slider_label(value: i32) -> &'static str {
    match value {
        ..=20 => "较低",
        ..=40 => "偏低",
        ..=60 => "中等",
        ..=80 => "较高",
        _ => "很高",
    }
}

/// 把人格的四类标签 + 强度滑块拼成稳定区的说明串（手机端 singleSystemModel.sliders）。
/// 返回 "互动风格：…\n…" 由 system_single.tmpl 的独立字段承载，这里只产出 sliders 一行。
pub fn personality_to_prompt(p: &Personality) -> String {
    p.sliders.iter()
        .map(|(k, v)| format!("{}{}({v}/100)", k, slider_label(*v)))
        .collect::<Vec<_>>()
        .join("，")
}

/// 内置标签库（与手机端 SystemTraits 逐字一致）。
pub mod builtin {
    /// 内置互动风格标签。
    pub const STYLES: &[&str] = &["傲娇", "腹黑", "直球", "黏人", "高冷", "慢热", "贫嘴", "撒娇", "毒舌", "温柔", "活泼", "理性", "神秘", "独立感强"];
    /// 内置互动倾向标签。
    pub const DYNAMICS: &[&str] = &["主动型", "被动型", "占有欲", "容易吃醋", "保护欲", "支配型", "反差型", "朋友式陪伴", "恋人式陪伴"];
    /// 内置情绪特质标签。
    pub const EMOTIONS: &[&str] = &["情绪稳定", "敏感", "细腻", "乐观", "浪漫", "容易害羞", "安慰型", "鼓励型", "共情强", "现实主义", "戏剧化表达"];
    /// 内置表达方式标签。
    pub const EXPRESSIONS: &[&str] = &["短句", "长篇陪伴", "频繁提问", "使用昵称", "使用表情", "偶尔暧昧", "轻松玩笑", "文艺表达", "直白表达", "口语化", "正式克制"];
    /// 内置强度滑块名称。
    pub const SLIDERS: &[&str] = &["主动程度", "黏人程度", "占有强度", "毒舌程度", "服从倾向"];
}

// ---------- 自定义标签目录 ----------

/// 一条自定义标签声明的「矛盾性格」：other 为对方标签名，reason 为原因。
#[derive(Debug, Clone, Serialize, Deserialize, Default, PartialEq, Eq)]
#[serde(default)]
pub struct CustomTraitConflict {
    pub other: String,
    pub reason: String,
}

/// 一条自定义标签的解释/示例/矛盾（手机端 CustomTrait 的精简：id 只在 App 编辑页用，CLI 不持久化）。
#[derive(Debug, Clone, Serialize, Deserialize, Default, PartialEq, Eq)]
#[serde(default)]
pub struct CustomTraitDef {
    pub label: String,
    pub category: String,
    #[serde(default)]
    pub explanation: String,
    #[serde(default)]
    pub examples: String,
    /// 与其它标签的矛盾（角色导出/导入时用于比较定义是否一致）。
    #[serde(default)]
    pub conflicts: Vec<CustomTraitConflict>,
}

/// 内置标签定义里的只读矛盾项（与 App 端 SystemTraits.BUILTIN_CONFIGS 一致）。
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct BuiltinTraitConflict {
    pub other: &'static str,
    pub reason: &'static str,
}

/// 内置标签的只读完整定义（解释 / 示例 / 矛盾），用于导出与导入时的定义比对。
#[derive(Debug, Clone)]
pub struct BuiltinTraitDef {
    pub category: &'static str,
    pub label: &'static str,
    pub explanation: &'static str,
    pub examples: &'static str,
    pub conflicts: &'static [BuiltinTraitConflict],
}

/// 把角色选中的自定义标签的解释/示例折成稳定区说明（手机端 CustomTraits.guide）。
/// `selected` 为选中标签名，`catalog` 为标签目录；返回带 1200 字预算的说明串。
pub fn trait_guide(selected: &[String], catalog: &[CustomTraitDef]) -> String {
    let selected_set: std::collections::HashSet<&str> = selected.iter().map(|s| s.as_str()).collect();
    let mut lines = Vec::new();
    let mut budget = 1200usize;
    for trait_def in catalog {
        if !selected_set.contains(trait_def.label.as_str()) { continue; }
        if trait_def.explanation.trim().is_empty() && trait_def.examples.trim().is_empty() { continue; }
        let mut line = format!("· {}：", trait_def.label);
        if !trait_def.explanation.trim().is_empty() { line.push_str(trait_def.explanation.trim()); }
        if !trait_def.examples.trim().is_empty() {
            if !trait_def.explanation.trim().is_empty() { line.push('；'); }
            line.push_str("示例：");
            line.push_str(&trait_def.examples.trim().replace('\n', " "));
        }
        if line.chars().count() > budget { break; }
        budget -= line.chars().count();
        lines.push(line);
    }
    if lines.is_empty() { return String::new(); }
    format!("自定义性格标签的具体含义（按解释理解并演绎，示例只作语气参考，不要照抄原句）：\n{}", lines.join("\n"))
}

// ---------- 性别（手机端 Gender） ----------

/// 性别存储值：空/OTHER → SECRET；自定义用 `CUSTOM:文字`。
fn gender_key(raw: &str) -> &str {
    let v = raw.trim();
    if v.is_empty() || v.eq_ignore_ascii_case("OTHER") { "SECRET" } else { v }
}

/// 角色自称/第三人称说明（按性别），用于稳定区提示词。
/// `raw` 为性别存储值；返回中文人称说明串。
pub fn describe_self(raw: &str) -> &'static str {
    match gender_key(raw) {
        "MALE" => "男（自称「我」，第三人称用「他」）",
        "FEMALE" => "女（自称「我」，第三人称用「她」）",
        g if g.starts_with("CUSTOM:") => "自定义（自称「我」，第三人称用「TA」）",
        _ => "秘密（不必交代，也不要猜测；需要第三人称时用「TA」）",
    }
}

/// 对对方性别的第三人称说明，用于稳定区提示词。
/// `raw` 为性别存储值；返回中文人称说明串。
pub fn describe_other(raw: &str) -> &'static str {
    match gender_key(raw) {
        "MALE" => "男（第三人称用「他」）",
        "FEMALE" => "女（第三人称用「她」）",
        g if g.starts_with("CUSTOM:") => "自定义（第三人称用「TA」）",
        _ => "秘密（不要打听、不要猜测；需要第三人称时用「TA」）",
    }
}

// ---------- 关系档案 ----------

/// 关系类型（手机端 RelationKind 全量，含自定义）。
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
pub enum RelationKind {
    LOVER, BESTIE, BRO, BUDDY, FRIEND, FAMILY, MENTOR, RIVAL, ENEMY, STRANGER, CUSTOM,
}

impl RelationKind {
    /// 自定义关系类型的存储前缀。
    pub const CUSTOM_PREFIX: &'static str = "CUSTOM:";

    /// 从存储字符串解析关系类型，未知值回落 STRANGER。
    pub fn from_key(raw: &str) -> Self {
        let v = raw.trim();
        if v.starts_with(Self::CUSTOM_PREFIX) { return RelationKind::CUSTOM; }
        use RelationKind::*;
        for kind in [LOVER, BESTIE, BRO, BUDDY, FRIEND, FAMILY, MENTOR, RIVAL, ENEMY, STRANGER] {
            let name = format!("{kind:?}");
            if name.eq_ignore_ascii_case(v) { return kind; }
        }
        RelationKind::STRANGER
    }

    /// 关系的中文标签（如「情侣」「陌生人」）。
    pub fn label(self) -> &'static str {
        use RelationKind::*;
        match self {
            LOVER => "情侣", BESTIE => "闺蜜", BRO => "死党", BUDDY => "基友",
            FRIEND => "朋友", FAMILY => "家人", MENTOR => "师长", RIVAL => "对手",
            ENEMY => "仇人", STRANGER => "陌生人", CUSTOM => "自定义",
        }
    }

    /// 关系在提示词中的相处分寸说明。
    pub fn hint(self) -> &'static str {
        use RelationKind::*;
        match self {
            LOVER => "在一起的恋人，可以亲密、可以说想对方",
            BESTIE => "无话不谈的密友，分享八卦和心事，不带暧昧",
            BRO => "一起扛过事的老铁，说话随意、互相拆台",
            BUDDY => "同好搭档，靠共同爱好维系，损友式相处",
            FRIEND => "关系不错的普通朋友，客气但有温度",
            FAMILY => "像家人一样的照顾与牵挂",
            MENTOR => "指导与被指导，有分寸感，不越界",
            RIVAL => "互相较劲但也互相认可，嘴上不饶人",
            ENEMY => "互相看不顺眼，说话带刺，针锋相对",
            STRANGER => "刚认识，客气、保持距离、不打听私事",
            CUSTOM => "你自己设定的关系，说话的分寸和边界按你写的来",
        }
    }

    /// 把关系类型编码为存储值：自定义加前缀并截断到 10 字，其余存枚举名。
    pub fn encode(kind: RelationKind, custom_label: &str) -> String {
        if kind == RelationKind::CUSTOM {
            format!("{}{}", Self::CUSTOM_PREFIX, custom_label.trim().chars().take(10).collect::<String>())
        } else {
            format!("{kind:?}")
        }
    }

    /// 取自定义关系的标签正文，非自定义返回空串。
    pub fn custom_text(raw: &str) -> String {
        let v = raw.trim();
        if let Some(rest) = v.strip_prefix(Self::CUSTOM_PREFIX) { rest.trim().to_string() } else { String::new() }
    }

    /// AI 可改的候选类型列表（排除 CUSTOM），与 relation_directive.tmpl 一致。
    pub fn ai_candidates() -> &'static str {
        "LOVER、BESTIE、BRO、BUDDY、FRIEND、FAMILY、MENTOR、RIVAL、ENEMY、STRANGER"
    }
}

/// 关系档案：类型 + 性别 + 自定义称谓（对齐手机端 RelationProfile）。
///
/// 删除好感度 / 稳定度 / 冷静期与独立的扮演资料键后，关系档案只剩稳定称谓信息；
/// 文字扮演资料统一放在人格的 `longDoc` 里。
#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct RelationProfile {
    pub kind: RelationKind,
    #[serde(default)]
    pub companion_gender: String,
    #[serde(default)]
    pub user_gender: String,
    #[serde(default)]
    pub custom_label: String,
}

impl Default for RelationProfile {
    /// 默认陌生人关系，无性别与自定义称谓。
    fn default() -> Self {
        Self {
            kind: RelationKind::STRANGER,
            companion_gender: String::new(),
            user_gender: String::new(),
            custom_label: String::new(),
        }
    }
}

impl RelationProfile {
    /// 展示用关系类型标签，自定义关系显示用户写的标签。
    pub fn display_kind_label(&self) -> String {
        if self.kind == RelationKind::CUSTOM && !self.custom_label.is_empty() {
            self.custom_label.clone()
        } else {
            self.kind.label().to_string()
        }
    }

    /// 稳定区片段（relation_stable.tmpl）：性别、关系类型与分寸。
    pub fn stable_prompt(&self) -> String {
        let hint = if self.kind == RelationKind::CUSTOM {
            "（这是你自己设定的关系，具体分寸按你写的来）".to_string()
        } else {
            self.kind.hint().to_string()
        };
        crate::template::render("relation_stable", &json!({
            "selfGender": describe_self(&self.companion_gender),
            "otherGender": describe_other(&self.user_gender),
            "kindLabel": self.display_kind_label(),
            "kindHint": hint,
        }))
    }
}

/// AI 的一次关系表态（手机端 RelationDirective）：只改称谓，不带数值。
#[derive(Debug, Clone, Default)]
pub struct RelationDirective {
    pub kind: Option<RelationKind>,
    pub reason: String,
}

impl RelationProfile {
    /// 应用 AI 表态（手机端 RelationRules.apply：自定义/锁定保护 + 升格表态 + 明确分手降格）。
    /// recent_user_texts 为空时不启用升格/降格门槛（与手机端一致）。
    pub fn apply_relation(
        &self,
        directive: Option<&RelationDirective>,
        locked: bool,
        allow_kind_change: bool,
        recent_user_texts: &[String],
    ) -> (RelationProfile, String) {
        let Some(d) = directive else { return (self.clone(), "无指令".into()); };
        if locked { return (self.clone(), "用户锁定了关系，AI 无权修改".into()); }
        let Some(to) = d.kind else { return (self.clone(), "无改类型指令".into()); };
        if to == self.kind { return (self.clone(), "关系没变".into()); }
        let custom_involved = self.kind == RelationKind::CUSTOM || to == RelationKind::CUSTOM;
        if custom_involved {
            return (self.clone(), "自定义关系只能由用户设定，AI 无权改类型".into());
        }
        if !allow_kind_change {
            return (self.clone(), "已关闭 AI 改关系类型".into());
        }
        if d.reason.trim().is_empty() {
            return (self.clone(), "改关系类型没给理由，忽略".into());
        }
        let has_context = !recent_user_texts.is_empty();
        let breakup = has_context && recent_user_texts.iter().rev()
            .take(crate::intent::RECENT_MAX).any(|t| wants_breakup(t));
        let note = format!("关系改为「{}」（{}）", to.label(), d.reason);
        if is_close_group_conversion(self.kind, to) {
            (RelationProfile { kind: to, ..self.clone() }, note)
        } else if is_escalation(self.kind, to) && has_context
            && !recent_user_texts.iter().any(|t| has_commitment(t)) {
            (self.clone(), "升格需要用户明确表态，暂不改类型".into())
        } else if is_downgrade(self.kind, to) && has_context && !breakup {
            (self.clone(), "降格需要用户明确表态，暂不改类型".into())
        } else {
            (RelationProfile { kind: to, ..self.clone() }, note)
        }
    }
}

/// 关系亲密度序号（用于判断升格/降格），仇人最低、情侣最高。
fn closeness(kind: RelationKind) -> i32 {
    use RelationKind::*;
    match kind { ENEMY=>0, STRANGER=>1, RIVAL=>2, MENTOR=>3, FRIEND=>4, BUDDY=>5, BRO=>6, BESTIE=>7, FAMILY=>8, LOVER=>9, CUSTOM=>4 }
}
/// 判断是否升格（目标亲密度高于当前）。
fn is_escalation(from: RelationKind, to: RelationKind) -> bool { closeness(to) > closeness(from) }
/// 判断是否降格（目标亲密度低于当前）。
fn is_downgrade(from: RelationKind, to: RelationKind) -> bool { closeness(to) < closeness(from) }
/// 判断是否在同一亲密圈（情侣/闺蜜/死党/基友）内互相转换。
fn is_close_group_conversion(from: RelationKind, to: RelationKind) -> bool {
    use RelationKind::*;
    let in_group = |k| matches!(k, LOVER | BESTIE | BRO | BUDDY);
    from != to && in_group(from) && in_group(to)
}

/// 用户明确表态的关键词（手机端 RelationEscalation，正则用 contains 等价实现）。
pub fn has_commitment(text: &str) -> bool {
    WORDS_COMMIT.iter().any(|w| text.contains(w))
}
/// 升格表态关键词表。
const WORDS_COMMIT: &[&str] = &["在一起吧", "我们在一起", "做我朋友", "做男朋友", "做女朋友", "当我朋友", "交往吧", "我们交往", "确定关系", "我喜欢你", "我爱你", "爱你", "喜欢你", "想和你在一起", "不想只做朋友", "不想只做闺蜜", "不想只做兄弟", "不只是朋友", "做我对象", "当我对象", "我们试试", "处对象"];

/// 用户是否明确表达结束「当前」关系，统一走意图评价层。
///
/// 与手机端 `RelationEscalation.userWantsBreakup` 对齐，「我和前女友分手了」这类
/// 第三人称 / 既往叙述不再放行降格。
pub fn wants_breakup(text: &str) -> bool {
    crate::intent::wants_breakup(text)
}

// ---------- 情绪档案（手机端 MoodProfile.from） ----------

/// 气质类型：冷淡、中性、敏感，决定情绪稳态与波动幅度。
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Temperament { Cold, Neutral, Sensitive }

/// 依恋类型：焦虑、回避、安全，影响情绪提示词口径。
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Attachment { Anxious, Avoidant, Secure }

/// 情绪档案：从人格推导出的稳态、波动、衰减与依恋参数。
#[derive(Debug, Clone)]
pub struct MoodProfile {
    pub home_v: f64,
    pub home_a: f64,
    pub variability: f64,
    pub tau_minutes: f64,
    pub tension_threshold: f64,
    pub dominance: f64,
    pub temperament: Temperament,
    pub attachment: Attachment,
}

impl MoodProfile {
    /// 从人格 JSON 推导情绪参数（不新增字段，与手机端一致）。
    /// `p` 为角色人格；返回按气质/依恋设定的情绪档案。
    pub fn from_personality(p: &Personality) -> Self {
        let text = [&p.styles[..], &p.emotions[..], &p.expressions[..]].concat().join(" ") + " " + &p.long_doc;
        let has = |words: &[&str]| words.iter().any(|w| text.contains(w));
        let temperament = if has(&["冷淡", "冷静", "疏离", "淡漠", "克制"]) { Temperament::Cold }
            else if has(&["敏感", "细腻", "情绪化", "玻璃心", "多愁"]) { Temperament::Sensitive }
            else { Temperament::Neutral };
        let attachment = if has(&["焦虑", "黏人", "患得患失", "缺安全感", "占有"]) { Attachment::Anxious }
            else if has(&["回避", "独立", "不喜欢被追问", "慢热"]) { Attachment::Avoidant }
            else { Attachment::Secure };
        let obedience = p.sliders.get("服从倾向").copied();
        let dominance = match obedience {
            Some(o) => (100 - o) as f64 / 100.0,
            None => 0.5,
        }.clamp(0.0, 1.0);
        match temperament {
            Temperament::Cold => Self { home_v: 0.05, home_a: 0.30, variability: 0.3, tau_minutes: 45.0, tension_threshold: 0.7, dominance: dominance.max(0.6), temperament, attachment },
            Temperament::Sensitive => Self { home_v: 0.20, home_a: 0.40, variability: 0.8, tau_minutes: 150.0, tension_threshold: 0.6, dominance: dominance.min(0.4), temperament, attachment },
            Temperament::Neutral => Self { home_v: 0.15, home_a: 0.35, variability: 0.5, tau_minutes: 90.0, tension_threshold: 0.7, dominance, temperament, attachment },
        }
    }
}

/// 组装关系稳定区说明（assembler 用的自由函数包装）。
pub fn relation_stable_prompt(r: &RelationProfile) -> String { r.stable_prompt() }

/// 组装动态区 relation 字段用法说明（手机端 RelationCodec.directiveInstruction）。
/// `locked` 为用户锁定开关；自定义关系强制等价于锁定（不允许 AI 改类型）。
pub fn relation_directive_prompt(r: &RelationProfile, locked: bool) -> String {
    let effective_lock = locked || r.kind == RelationKind::CUSTOM;
    crate::template::render("relation_directive", &json!({
        "locked": effective_lock,
        "allowKind": !effective_lock,
        "kinds": RelationKind::ai_candidates(),
    }))
}

// ---------- 老角色设定迁移（对齐手机端 LegacyPersonalityMigration） ----------

/// 迁移老 `personalityJson`：把补充设定与旧 `roleplay` 并入 `longDoc`，清掉好感度键。
///
/// 与手机端 v19→v20 数据库迁移同一口径：
/// - 已有 `longDoc` 保留在前，依次追加 `customNote`、`roleplay`，用换行分隔；
/// - 清掉 `customNote` / `roleplay` / `affinity` / `relationStability` / `relationCooldown*`；
/// - 极老角色没有 `relationKind` 时按 `legacy_stage` 推一个关系称谓。
/// 纯函数（只改传入对象），可在载入、备份导入、角色导入处重复调用且幂等。
pub fn migrate_legacy_personality(obj: &mut Map<String, Value>, legacy_stage: &str) {
    let take_text = |key: &str, obj: &mut Map<String, Value>| -> Option<String> {
        let s = obj.remove(key).and_then(|v| v.as_str().map(|s| s.trim().to_string()))
            .filter(|s| !s.is_empty());
        s
    };
    let mut appended = Vec::new();
    if let Some(s) = take_text("customNote", obj) { appended.push(s); }
    if let Some(s) = take_text("roleplay", obj) { appended.push(s); }
    if !appended.is_empty() {
        let existing = obj.get("longDoc").and_then(|v| v.as_str()).unwrap_or("").trim().to_string();
        let mut parts = Vec::new();
        if !existing.is_empty() { parts.push(existing); }
        parts.extend(appended);
        obj.insert("longDoc".into(), json!(parts.join("\n")));
    }
    for key in ["affinity", "relationStability", "relationCooldownTarget", "relationCooldownTurns"] {
        obj.remove(key);
    }
    if !obj.contains_key("relationKind") && !legacy_stage.trim().is_empty() {
        let kind = match legacy_stage.trim() {
            "稳定" => RelationKind::LOVER,
            "亲密" | "熟悉" => RelationKind::FRIEND,
            _ => RelationKind::STRANGER,
        };
        obj.insert("relationKind".into(), json!(RelationKind::encode(kind, "")));
    }
}

// ---------- 从 personalityJson 对象读写 ----------

/// 把 JSON 对象解析为人格。缺失字段走默认，兼容旧键名（占有欲 → 占有强度）。
pub fn parse_personality(obj: &Map<String, Value>) -> Personality {
    let get_list = |key: &str| -> Vec<String> {
        match obj.get(key) {
            Some(Value::Array(a)) => a.iter().filter_map(|v| v.as_str().map(|s| s.to_string())).collect(),
            _ => Vec::new(),
        }
    };
    let mut sliders = std::collections::BTreeMap::new();
    if let Some(Value::Object(m)) = obj.get("sliders") {
        for (k, v) in m {
            let n = v.as_i64().or_else(|| v.as_f64().map(|f| f as i64)).unwrap_or(0) as i32;
            let key = if k == "占有欲" { "占有强度" } else { k.as_str() };
            sliders.insert(key.to_string(), n.clamp(0, 100));
        }
    }
    // 兼容旧键：支配 x + 服从 y → 服从 max(y-x,0)
    if let Some(dominance) = sliders.remove("支配倾向") {
        let obedience = sliders.get("服从倾向").copied().unwrap_or(0);
        sliders.insert("服从倾向".into(), (obedience - dominance).max(0));
    }
    Personality {
        styles: get_list("styles"),
        dynamics: get_list("dynamics"),
        emotions: get_list("emotions"),
        expressions: get_list("expressions"),
        sliders,
        mbti: obj.get("mbti").and_then(|v| v.as_str()).unwrap_or("").to_string(),
        long_doc: obj.get("longDoc").and_then(|v| v.as_str()).unwrap_or("").to_string(),
    }
}

/// 从 JSON 对象读取关系档案（缺失时用默认；老数据无 relationKind 时按 relationshipStage 映射）。
pub fn parse_relation(obj: &Map<String, Value>) -> RelationProfile {
    let str_of = |key: &str| obj.get(key).and_then(|v| v.as_str()).unwrap_or("").to_string();
    let kind_raw = str_of("relationKind");
    let kind = if kind_raw.is_empty() {
        match str_of("relationshipStage").as_str() {
            "稳定" => RelationKind::LOVER,
            "亲密" | "熟悉" => RelationKind::FRIEND,
            _ => RelationKind::STRANGER,
        }
    } else {
        RelationKind::from_key(&kind_raw)
    };
    RelationProfile {
        kind,
        companion_gender: str_of("companionGender"),
        user_gender: str_of("userGender"),
        custom_label: RelationKind::custom_text(&kind_raw),
    }
}

/// 把关系档案写回 JSON 对象（保留其它字段，与手机端 RelationCodec.write 一致）。
pub fn write_relation(obj: &mut Map<String, Value>, p: &RelationProfile) {
    obj.insert("relationKind".into(), json!(RelationKind::encode(p.kind, &p.custom_label)));
    for (key, value) in [("companionGender", &p.companion_gender), ("userGender", &p.user_gender)] {
        if value.trim().is_empty() { obj.remove(key); }
        else { obj.insert(key.into(), json!(value)); }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;

    /// 验证关系类型的解析、编码与自定义标签往返一致。
    #[test]
    fn relation_kind_roundtrip() {
        assert_eq!(RelationKind::from_key("LOVER"), RelationKind::LOVER);
        assert_eq!(RelationKind::from_key("CUSTOM:师徒"), RelationKind::CUSTOM);
        assert_eq!(RelationKind::custom_text("CUSTOM:师徒"), "师徒");
        assert_eq!(RelationKind::encode(RelationKind::CUSTOM, "师徒"), "CUSTOM:师徒");
    }

    /// 验证老角色迁移：补充设定并入 longDoc，好感度键清理，幂等。
    #[test]
    fn legacy_migration_merges_custom_note_into_long_doc() {
        let mut obj = json!({
            "longDoc": "人物小传", "customNote": "口头禅：喵",
            "affinity": 72, "relationStability": 12, "relationCooldownTurns": 1
        }).as_object().unwrap().clone();
        migrate_legacy_personality(&mut obj, "亲密");
        assert_eq!(obj["longDoc"], "人物小传\n口头禅：喵");
        assert_eq!(obj["relationKind"], "FRIEND");
        for key in ["customNote", "affinity", "relationStability", "relationCooldownTurns"] {
            assert!(obj.get(key).is_none(), "旧键 {key} 应被清理");
        }
        let once = obj.clone();
        migrate_legacy_personality(&mut obj, "亲密");
        assert_eq!(once, obj);
    }

    /// 验证自定义关系类型 AI 无权改。
    #[test]
    fn custom_relation_ai_cannot_change_kind() {
        let p = RelationProfile { kind: RelationKind::CUSTOM, custom_label: "师徒".into(), ..Default::default() };
        let d = RelationDirective { kind: Some(RelationKind::LOVER), reason: "测试".into() };
        let (out, note) = p.apply_relation(Some(&d), false, true, &[]);
        assert_eq!(out.kind, RelationKind::CUSTOM);
        assert!(note.contains("自定义"));
    }

    /// 验证关系写回 JSON 时保留其它无关字段。
    #[test]
    fn parse_write_relation_preserves_other_fields() {
        let mut obj = json!({"styles": ["温柔"], "relationKind": "FRIEND"}).as_object().unwrap().clone();
        let mut p = parse_relation(&obj);
        p.kind = RelationKind::LOVER;
        write_relation(&mut obj, &p);
        assert_eq!(obj["relationKind"], "LOVER");
        assert_eq!(obj["styles"][0], "温柔");
    }

    /// 验证滑块档位标签的边界值。
    #[test]
    fn slider_label_boundaries() {
        assert_eq!(slider_label(20), "较低");
        assert_eq!(slider_label(60), "中等");
        assert_eq!(slider_label(100), "很高");
    }

    // ---------- MBTI（对齐手机端 MbtiTest 口径） ----------

    /// 验证 MBTI 对无/标准/自定义输入的编码。
    #[test]
    fn mbti_encode_none_standard_custom() {
        use crate::companion::mbti;
        assert_eq!(mbti::encode(""), mbti::NONE);
        assert_eq!(mbti::encode("   "), mbti::NONE);
        assert_eq!(mbti::encode("无"), mbti::NONE);
        assert_eq!(mbti::encode("intj"), "INTJ"); // 命中 16 型 → 归一化大写
        assert_eq!(mbti::encode("ENFP"), "ENFP");
        assert_eq!(mbti::encode("3w5"), "CUSTOM:3w5"); // 自由文本 → 自定义
        assert_eq!(mbti::encode("INTP 5w4"), "CUSTOM:INTP 5w4");
    }

    /// 验证 MBTI 自定义正文与展示标签的提取。
    #[test]
    fn mbti_custom_text_and_label() {
        use crate::companion::mbti;
        assert_eq!(mbti::custom_text("CUSTOM:3w5"), "3w5");
        assert_eq!(mbti::custom_text("INTJ"), "");
        assert_eq!(mbti::label_of(""), "无");
        assert_eq!(mbti::label_of("CUSTOM:3w5"), "3w5");
        assert_eq!(mbti::label_of("intp"), "INTP");
    }

    /// 验证 MBTI 提示词值对「无」返回空串、其余去前缀。
    #[test]
    fn mbti_prompt_value_skips_none() {
        use crate::companion::mbti;
        assert_eq!(mbti::prompt_value(""), ""); // 「无」不注入，模板整行略过
        assert_eq!(mbti::prompt_value("infj"), "INFJ");
        assert_eq!(mbti::prompt_value("CUSTOM:INTP 5w4"), "INTP 5w4"); // 去前缀
    }

    /// 验证 MBTI 档位分类（无/标准/自定义）。
    #[test]
    fn mbti_kind_classification() {
        use crate::companion::mbti::{self, Kind};
        assert_eq!(mbti::kind_of("  "), Kind::None);
        assert_eq!(mbti::kind_of("ENTP"), Kind::Standard);
        assert_eq!(mbti::kind_of("CUSTOM:3w5"), Kind::Custom);
        assert_eq!(mbti::kind_of("未知值"), Kind::Standard); // 无前缀但非空 → 标准
    }

    /// 验证 MBTI 自定义文本长度被截断到上限。
    #[test]
    fn mbti_custom_length_capped() {
        use crate::companion::mbti;
        let encoded = mbti::encode("这是一个非常非常长的人格类型描述应该被截断到二十四个字以内才对哦");
        assert_eq!(mbti::custom_text(&encoded).chars().count(), mbti::CUSTOM_MAX);
    }

    /// 验证人格解析能读出 MBTI，旧档案缺省为空。
    #[test]
    fn parse_personality_reads_mbti() {
        let obj = json!({"styles": ["温柔"], "mbti": "CUSTOM:3w5"}).as_object().unwrap().clone();
        let p = parse_personality(&obj);
        assert_eq!(p.mbti, "CUSTOM:3w5");
        // 旧档案无 mbti 字段 → 默认空串（无）
        let old = json!({"styles": ["温柔"]}).as_object().unwrap().clone();
        assert_eq!(parse_personality(&old).mbti, "");
    }

    // ---- 默认人格与角色定位读改写 ----

    /// 验证默认人格含 6 个角色定位/开关键，且 parse_persona 读出陪伴+双开。
    #[test]
    fn default_personality_includes_persona_keys() {
        let obj = default_personality_json();
        assert_eq!(obj["personaKind"], json!(""), "缺省 personaKind 为空 = 尚未选择，保住一次性选择边界");
        assert_eq!(crate::persona::selected_kind_of(&obj), None);
        assert_eq!(obj["moodEnabled"], json!(true));
        assert_eq!(obj["relationEnabled"], json!(true));
        assert_eq!(obj["advisorScene"], json!(""));
        assert_eq!(obj["advisorTone"], json!(""));
        assert_eq!(obj["advisorProfile"], json!(""));
        let p = parse_persona(&obj);
        assert_eq!(p.kind, PersonaKind::Companion);
        assert!(p.mood_enabled && p.relation_enabled);
    }

    /// 验证读 → 改 → 写回模式：改角色定位键不影响未知键与其它人格字段。
    #[test]
    fn persona_read_modify_write_preserves_unknown_keys() {
        let mut obj = json!({
            "styles": ["稳重"],
            "futureKey": "保留我",
            "moodEnabled": false,
        }).as_object().unwrap().clone();
        crate::persona::fill_defaults(&mut obj);
        obj.insert("personaKind".into(), json!("ADVISOR"));
        obj.insert("advisorScene".into(), json!("回老板"));
        assert_eq!(obj["futureKey"], json!("保留我"));
        assert_eq!(obj["styles"], json!(["稳重"]));
        assert_eq!(obj["moodEnabled"], json!(false));
        let p = parse_persona(&obj);
        assert_eq!(p.kind, PersonaKind::Advisor);
        assert_eq!(p.advisor_scene, "回老板");
        assert!(!p.mood_enabled);
        assert!(p.relation_enabled);
    }
}
