//! 角色定位与角色级能力开关：与手机端 `core/companion/PersonaSettings.kt` 同键同默认值。
//!
//! 全部字段折叠在 `personalityJson`（camelCase）里，与老字段共用「读 → 改 → 写回」模式，
//! 因此不需要额外的存储迁移：老角色缺这些键时一律回落到「陪伴角色 + 情绪开 + 关系开」，
//! 行为与升级前逐字一致。
//!
//! 边界：
//! - `personaKind` 只决定稳定区模板与输出契约；性格仍由 styles / sliders / MBTI / longDoc 负责；
//! - `moodEnabled` / `relationEnabled` 是**角色级权限开关**，严格只认 JSON 布尔字面量，
//!   字符串 `"true"` 或数字 1 一律按默认开启处理（与 `summary::thinking_of` 同口径），
//!   避免脏数据误关掉情绪或关系；
//! - 三个军师参数仅 `ADVISOR` 生效；`advisorProfile` 只进动态区，绝不进稳定 system，
//!   避免用户改资料时打穿前缀缓存；
//! - `companionMode` / `relationLocked` 仅 `COMPANION` 生效，军师一律忽略；
//! - 本模块纯函数、不依赖 Store / 网络 / 运行时，便于单测与两端对齐。

use serde_json::{Map, Value};

// ---- 键名与默认值：与手机端 PersonaSettings 共用同一套 camelCase schema ----

/// 角色定位键名。
pub const KEY_PERSONA_KIND: &str = "personaKind";
/// 角色级情绪开关键名。
pub const KEY_MOOD_ENABLED: &str = "moodEnabled";
/// 角色级关系开关键名。
pub const KEY_RELATION_ENABLED: &str = "relationEnabled";
/// 军师场景键名。
pub const KEY_ADVISOR_SCENE: &str = "advisorScene";
/// 军师语气键名。
pub const KEY_ADVISOR_TONE: &str = "advisorTone";
/// 军师常驻背景资料键名。
pub const KEY_ADVISOR_PROFILE: &str = "advisorProfile";
/// 陪伴模式键名：默认开，开启后无论隔多久不联系都不责怪用户；仅陪伴类型生效。
pub const KEY_COMPANION_MODE: &str = "companionMode";
/// 不让 Ta 修改关系键名：角色级关系锁定，默认关；仅陪伴类型生效。
pub const KEY_RELATION_LOCKED: &str = "relationLocked";

/// 陪伴角色定位键（默认）。
pub const KIND_COMPANION: &str = "COMPANION";
/// 军师顾问定位键。
pub const KIND_ADVISOR: &str = "ADVISOR";

/// 默认角色定位：陪伴角色。
pub const DEFAULT_PERSONA_KIND: &str = KIND_COMPANION;
/// 默认角色级情绪开关：开启，与旧全局行为一致。
pub const DEFAULT_MOOD_ENABLED: bool = true;
/// 默认角色级关系开关：开启，与旧全局行为一致。
pub const DEFAULT_RELATION_ENABLED: bool = true;
/// 默认陪伴模式：开启，长期不联系也不责怪用户。
pub const DEFAULT_COMPANION_MODE: bool = true;
/// 默认关系锁定：关闭，与旧全局行为一致。
pub const DEFAULT_RELATION_LOCKED: bool = false;

/// 角色定位枚举：只接受 `COMPANION` / `ADVISOR`，未知值回落陪伴角色。
#[derive(Debug, Clone, Copy, PartialEq, Eq, Default)]
pub enum PersonaKind {
    /// 陪伴角色：走 `system_single.tmpl` 与陪伴 JSON 输出契约。
    #[default]
    Companion,
    /// 军师顾问：走 `system_advisor.tmpl` 与建议型 JSON 输出契约。
    Advisor,
}

impl PersonaKind {
    /// 从存储字符串解析**已明确选定**的角色定位；空串 / 未知值返回 None。
    /// 角色类型只允许选一次，选定后不可二次修改，因此必须能区分「未选择」与「已选陪伴」。
    pub fn from_key_opt(key: &str) -> Option<Self> {
        match key.trim() {
            KIND_COMPANION => Some(Self::Companion),
            KIND_ADVISOR => Some(Self::Advisor),
            _ => None,
        }
    }

    /// 从存储字符串解析角色定位；未知值（含空串、大小写不符）一律回落陪伴角色。
    /// 用字符串而非枚举反序列化，是为了遇到手改 JSON 时不会整份人格解析失败。
    pub fn from_key(key: &str) -> Self {
        Self::from_key_opt(key).unwrap_or(Self::Companion)
    }

    /// 归一化后的存储键，写回 `personaKind` 时使用。
    pub fn as_key(self) -> &'static str {
        match self {
            Self::Companion => KIND_COMPANION,
            Self::Advisor => KIND_ADVISOR,
        }
    }

    /// 是否为军师顾问角色。
    pub fn is_advisor(self) -> bool { self == Self::Advisor }
}

/// 一次性解析出的角色级定位、开关与军师参数（纯值对象，可直接喂给 PromptInput）。
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct PersonaSettings {
    /// 角色定位（COMPANION / ADVISOR）。
    pub kind: PersonaKind,
    /// 角色级情绪系统开关：关闭后不注入情绪 prompt、不演化、不保存情绪事件。
    pub mood_enabled: bool,
    /// 角色级关系系统开关：关闭后不注入关系档案/指令与关心次数、不演化关系。
    pub relation_enabled: bool,
    /// 军师场景（回老板 / 回情侣 / 回 HR / 自定义文本）。
    pub advisor_scene: String,
    /// 军师语气（稳妥 / 高情商 / 直率 / 有边界感）。
    pub advisor_tone: String,
    /// 军师常驻背景资料（简历要点 / 求职状态 / 对方偏好等），只进动态区。
    pub advisor_profile: String,
    /// 陪伴模式存储值（默认开，仅陪伴类型生效，见 `companion_mode_applies`）。
    pub companion_mode: bool,
    /// 关系锁定存储值（默认关，仅陪伴类型生效，见 `relation_lock_applies`）。
    pub relation_locked: bool,
}

impl Default for PersonaSettings {
    fn default() -> Self {
        Self {
            kind: PersonaKind::Companion,
            mood_enabled: DEFAULT_MOOD_ENABLED,
            relation_enabled: DEFAULT_RELATION_ENABLED,
            advisor_scene: String::new(),
            advisor_tone: String::new(),
            advisor_profile: String::new(),
            companion_mode: DEFAULT_COMPANION_MODE,
            relation_locked: DEFAULT_RELATION_LOCKED,
        }
    }
}

impl PersonaSettings {
    /// 陪伴模式是否真正生效：只有陪伴类型 + 开关打开才为真。
    pub fn companion_mode_applies(&self) -> bool {
        !self.kind.is_advisor() && self.companion_mode
    }

    /// 关系锁定是否真正生效：只有陪伴类型 + 开关打开才为真。
    pub fn relation_lock_applies(&self) -> bool {
        !self.kind.is_advisor() && self.relation_locked
    }
}

// ---- 纯函数读取器：非对象 / 缺键 / 脏类型一律回落默认 ----

/// 严格读取 JSON 布尔字面量：`"true"`、1 等非 bool 值一律按默认值处理。
/// 与 `crate::summary::thinking_of` 同口径，防止字符串/数字脏数据误关开关。
fn strict_bool(obj: &Map<String, Value>, key: &str, default: bool) -> bool {
    obj.get(key).and_then(Value::as_bool).unwrap_or(default)
}

/// 读取字符串字段并 trim；非字符串或空串返回空串。
fn trimmed_string(obj: &Map<String, Value>, key: &str) -> String {
    obj.get(key).and_then(Value::as_str).unwrap_or("").trim().to_string()
}

/// 读取角色定位：只认 `ADVISOR`，其余一律回落 `COMPANION`。
/// 参数 `obj` 为 personalityJson 对象；返回归一化角色定位。
pub fn kind_of(obj: &Map<String, Value>) -> PersonaKind {
    PersonaKind::from_key(&trimmed_string(obj, KEY_PERSONA_KIND))
}

/// 读取**已明确选定**的角色定位；空串 / 缺键 / 未知值返回 None（尚未选择，可选一次）。
/// 与手机端 `PersonaSettings.selectedKindOf` 同口径：角色类型选定后锁定，不可二次修改。
/// 参数 `obj` 为 personalityJson 对象。
pub fn selected_kind_of(obj: &Map<String, Value>) -> Option<PersonaKind> {
    PersonaKind::from_key_opt(&trimmed_string(obj, KEY_PERSONA_KIND))
}

/// 是否为军师顾问角色；决定稳定区模板与输出契约。
/// 参数 `obj` 为 personalityJson 对象。
pub fn is_advisor(obj: &Map<String, Value>) -> bool {
    kind_of(obj).is_advisor()
}

/// 本角色是否启用情绪系统；严格只认 JSON bool，缺省 true。
/// 参数 `obj` 为 personalityJson 对象。
pub fn mood_enabled_of(obj: &Map<String, Value>) -> bool {
    strict_bool(obj, KEY_MOOD_ENABLED, DEFAULT_MOOD_ENABLED)
}

/// 本角色是否启用关系系统；严格只认 JSON bool，缺省 true。
/// 参数 `obj` 为 personalityJson 对象。
pub fn relation_enabled_of(obj: &Map<String, Value>) -> bool {
    strict_bool(obj, KEY_RELATION_ENABLED, DEFAULT_RELATION_ENABLED)
}

/// 军师场景（回老板 / 回情侣 / 回 HR / 自定义文本）；空 = 未设置。
/// 参数 `obj` 为 personalityJson 对象。
pub fn advisor_scene_of(obj: &Map<String, Value>) -> String {
    trimmed_string(obj, KEY_ADVISOR_SCENE)
}

/// 军师语气（稳妥 / 高情商 / 直率 / 有边界感）；空 = 未设置。
/// 参数 `obj` 为 personalityJson 对象。
pub fn advisor_tone_of(obj: &Map<String, Value>) -> String {
    trimmed_string(obj, KEY_ADVISOR_TONE)
}

/// 军师常驻背景资料；只进动态区，绝不进稳定 system。
/// 参数 `obj` 为 personalityJson 对象。
pub fn advisor_profile_of(obj: &Map<String, Value>) -> String {
    trimmed_string(obj, KEY_ADVISOR_PROFILE)
}

/// 陪伴模式存储值：严格只认 JSON bool，缺省开；实际是否生效见 `companion_mode_applies_of`。
/// 参数 `obj` 为 personalityJson 对象。
pub fn companion_mode_of(obj: &Map<String, Value>) -> bool {
    strict_bool(obj, KEY_COMPANION_MODE, DEFAULT_COMPANION_MODE)
}

/// 陪伴模式是否真正生效：只有陪伴类型 + 开关打开才为真。
/// 参数 `obj` 为 personalityJson 对象。
pub fn companion_mode_applies_of(obj: &Map<String, Value>) -> bool {
    !is_advisor(obj) && companion_mode_of(obj)
}

/// 关系锁定存储值：严格只认 JSON bool，缺省关；实际是否生效见 `relation_lock_applies_of`。
/// 参数 `obj` 为 personalityJson 对象。
pub fn relation_locked_of(obj: &Map<String, Value>) -> bool {
    strict_bool(obj, KEY_RELATION_LOCKED, DEFAULT_RELATION_LOCKED)
}

/// 关系锁定是否真正生效：只有陪伴类型 + 开关打开才为真。
/// 参数 `obj` 为 personalityJson 对象。
pub fn relation_lock_applies_of(obj: &Map<String, Value>) -> bool {
    !is_advisor(obj) && relation_locked_of(obj)
}

/// 从 personalityJson 对象一次性解析全部角色级设置；供 PromptInput 与 afterReply 共用。
/// 参数 `obj` 为 personalityJson 对象；返回角色级设置值对象。
pub fn parse_persona(obj: &Map<String, Value>) -> PersonaSettings {
    PersonaSettings {
        kind: kind_of(obj),
        mood_enabled: mood_enabled_of(obj),
        relation_enabled: relation_enabled_of(obj),
        advisor_scene: advisor_scene_of(obj),
        advisor_tone: advisor_tone_of(obj),
        advisor_profile: advisor_profile_of(obj),
        companion_mode: companion_mode_of(obj),
        relation_locked: relation_locked_of(obj),
    }
}

// ---- 幂等补默认键：只补缺失键，绝不覆盖显式 false ----

/// 给 personalityJson 对象幂等补齐 8 个角色定位/开关键。
///
/// 为什么用 `entry(...).or_insert(...)` 而不是整对象覆盖：
/// - 老角色/手改 JSON 可能显式写了 `false` 或自定义字符串，必须原样保留；
/// - 调用方（load_companion / default_personality_json / create_character）可重复调用，
///   结果与调用一次完全相同；
/// - 未知键完全不动，遵守「读 → 改 → 写回」的兼容边界。
/// 参数 `obj` 为待补齐的 personalityJson 对象。
pub fn fill_defaults(obj: &mut Map<String, Value>) {
    // 老角色 / 类型为空时自动选陪伴并锁定；新建角色路径显式写空串表示「尚未选择，可选一次」。
    obj.entry(String::from(KEY_PERSONA_KIND)).or_insert(Value::String(DEFAULT_PERSONA_KIND.into()));
    obj.entry(String::from(KEY_MOOD_ENABLED)).or_insert(Value::Bool(DEFAULT_MOOD_ENABLED));
    obj.entry(String::from(KEY_RELATION_ENABLED)).or_insert(Value::Bool(DEFAULT_RELATION_ENABLED));
    obj.entry(String::from(KEY_ADVISOR_SCENE)).or_insert(Value::String(String::new()));
    obj.entry(String::from(KEY_ADVISOR_TONE)).or_insert(Value::String(String::new()));
    obj.entry(String::from(KEY_ADVISOR_PROFILE)).or_insert(Value::String(String::new()));
    obj.entry(String::from(KEY_COMPANION_MODE)).or_insert(Value::Bool(DEFAULT_COMPANION_MODE));
    obj.entry(String::from(KEY_RELATION_LOCKED)).or_insert(Value::Bool(DEFAULT_RELATION_LOCKED));
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;

    // ---- 默认值与严格布尔解析 ----

    /// 验证老角色（缺键）全部回落到「陪伴 + 情绪开 + 关系开 + 军师参数空」。
    #[test]
    fn defaults_for_legacy_empty_object() {
        let obj = Map::new();
        let p = parse_persona(&obj);
        assert_eq!(p.kind, PersonaKind::Companion);
        assert!(p.mood_enabled);
        assert!(p.relation_enabled);
        assert!(p.advisor_scene.is_empty());
        assert!(p.advisor_tone.is_empty());
        assert!(p.advisor_profile.is_empty());
        assert!(p.companion_mode);
        assert!(p.companion_mode_applies());
        assert!(!p.relation_locked);
        assert!(!p.relation_lock_applies());
        assert!(!is_advisor(&obj));
    }

    /// 验证字符串 `"true"` / `"false"` 与数字 1 / 0 都不当布尔，回落默认 true。
    #[test]
    fn booleans_accept_only_json_literals() {
        for dirty in [json!("true"), json!("false"), json!(1), json!(0), json!(null), json!({})] {
            let obj = json!({"moodEnabled": dirty, "relationEnabled": dirty})
                .as_object().cloned().unwrap();
            assert!(mood_enabled_of(&obj), "脏值 {dirty} 不应关掉情绪");
            assert!(relation_enabled_of(&obj), "脏值 {dirty} 不应关掉关系");
        }
        let on = json!({"moodEnabled": true, "relationEnabled": true}).as_object().unwrap().clone();
        assert!(mood_enabled_of(&on));
        assert!(relation_enabled_of(&on));
        let off = json!({"moodEnabled": false, "relationEnabled": false}).as_object().unwrap().clone();
        assert!(!mood_enabled_of(&off));
        assert!(!relation_enabled_of(&off));

        // 陪伴模式默认开、关系锁定默认关，同样只认 JSON bool 字面量
        for dirty in [json!("false"), json!("true"), json!(1), json!(0), json!(null)] {
            let obj = json!({"companionMode": dirty, "relationLocked": dirty})
                .as_object().cloned().unwrap();
            assert!(companion_mode_of(&obj), "脏值 {dirty} 不应关掉陪伴模式");
            assert!(!relation_locked_of(&obj), "脏值 {dirty} 不应打开关系锁定");
        }
        let explicit = json!({"companionMode": false, "relationLocked": true})
            .as_object().unwrap().clone();
        assert!(!companion_mode_applies_of(&explicit));
        assert!(relation_lock_applies_of(&explicit));
    }

    // ---- 角色定位与军师参数 ----

    /// 验证未知 personaKind 回落陪伴角色，ADVISOR 严格匹配并 trim。
    #[test]
    fn persona_kind_fallback_and_normalization() {
        for unknown in ["", "advisor", "Advisor", "COMPANION", "OTHER", "军师"] {
            let obj = json!({"personaKind": unknown}).as_object().unwrap().clone();
            assert_eq!(kind_of(&obj), PersonaKind::Companion, "{unknown} 应回落陪伴角色");
        }
        let obj = json!({"personaKind": "  ADVISOR  "}).as_object().unwrap().clone();
        assert_eq!(kind_of(&obj), PersonaKind::Advisor);
        assert!(is_advisor(&obj));
        assert_eq!(PersonaKind::Advisor.as_key(), KIND_ADVISOR);
        assert_eq!(PersonaKind::Companion.as_key(), KIND_COMPANION);
    }

    /// 验证军师三个字符串字段 trim 且非字符串回落空串。
    #[test]
    fn advisor_strings_trim_and_ignore_non_strings() {
        let obj = json!({
            "advisorScene": "  回老板  ",
            "advisorTone": " 稳妥 ",
            "advisorProfile": " 简历要点 ",
        }).as_object().unwrap().clone();
        assert_eq!(advisor_scene_of(&obj), "回老板");
        assert_eq!(advisor_tone_of(&obj), "稳妥");
        assert_eq!(advisor_profile_of(&obj), "简历要点");

        let bad = json!({"advisorScene": 1, "advisorTone": true, "advisorProfile": ["a"]})
            .as_object().unwrap().clone();
        assert!(advisor_scene_of(&bad).is_empty());
        assert!(advisor_tone_of(&bad).is_empty());
        assert!(advisor_profile_of(&bad).is_empty());
    }

    // ---- 角色类型一次性选择：未选与已选分离 ----

    /// 验证只有显式 COMPANION / ADVISOR 才算已选定，空串 / 缺键 / 未知值仍可选一次。
    #[test]
    fn selected_kind_distinguishes_unset_from_companion() {
        assert_eq!(selected_kind_of(&Map::new()), None);
        for unset in ["", "  ", "advisor", "ASSISTANT", "军师"] {
            let obj = json!({"personaKind": unset}).as_object().unwrap().clone();
            assert_eq!(selected_kind_of(&obj), None, "{unset} 应视为尚未选择");
            assert_eq!(kind_of(&obj), PersonaKind::Companion, "行为仍回落陪伴角色");
        }
        let companion = json!({"personaKind": "COMPANION"}).as_object().unwrap().clone();
        assert_eq!(selected_kind_of(&companion), Some(PersonaKind::Companion));
        let advisor = json!({"personaKind": "  ADVISOR  "}).as_object().unwrap().clone();
        assert_eq!(selected_kind_of(&advisor), Some(PersonaKind::Advisor));
    }

    // ---- 幂等补默认键 ----

    /// 验证补默认键幂等，且不覆盖显式 false / ADVISOR / 未知键。
    #[test]
    fn fill_defaults_is_idempotent_and_preserves_explicit_values() {
        let mut obj = json!({
            "moodEnabled": false,
            "relationEnabled": false,
            "personaKind": "ADVISOR",
            "advisorScene": "回 HR",
            "unknownFutureKey": {"keep": true},
        }).as_object().cloned().unwrap();
        fill_defaults(&mut obj);
        let once = obj.clone();
        fill_defaults(&mut obj);
        assert_eq!(obj, once, "重复补齐应完全幂等");
        assert_eq!(obj["moodEnabled"], json!(false));
        assert_eq!(obj["relationEnabled"], json!(false));
        assert_eq!(obj["personaKind"], json!("ADVISOR"));
        assert_eq!(obj["advisorScene"], json!("回 HR"));
        assert_eq!(obj["advisorTone"], json!(""));
        assert_eq!(obj["advisorProfile"], json!(""));
        assert_eq!(obj["companionMode"], json!(true));
        assert_eq!(obj["relationLocked"], json!(false));
        assert_eq!(obj["unknownFutureKey"], json!({"keep": true}));
        assert_eq!(parse_persona(&obj).kind, PersonaKind::Advisor);
        assert!(!parse_persona(&obj).mood_enabled);

        // 老角色缺 personaKind 时自动选陪伴并视为已选定，不可再改成军师
        let mut legacy = json!({"styles": ["温柔"]}).as_object().cloned().unwrap();
        fill_defaults(&mut legacy);
        assert_eq!(legacy["personaKind"], json!("COMPANION"));
        assert_eq!(selected_kind_of(&legacy), Some(PersonaKind::Companion));
    }

    /// 验证陪伴模式与关系锁定仅对陪伴类型生效，且 fill_defaults 不覆盖显式 false/true。
    #[test]
    fn companion_only_switches_gate_on_persona_kind() {
        let mut obj = json!({
            "personaKind": "ADVISOR",
            "companionMode": true,
            "relationLocked": true,
        }).as_object().cloned().unwrap();
        fill_defaults(&mut obj);
        assert_eq!(obj["companionMode"], json!(true));
        assert_eq!(obj["relationLocked"], json!(true));
        let p = parse_persona(&obj);
        assert!(!p.companion_mode_applies());
        assert!(!p.relation_lock_applies());

        let mut companion = json!({"companionMode": false, "relationLocked": true})
            .as_object().cloned().unwrap();
        fill_defaults(&mut companion);
        assert_eq!(companion["companionMode"], json!(false));
        assert_eq!(companion["relationLocked"], json!(true));
        let p = parse_persona(&companion);
        assert!(!p.companion_mode_applies());
        assert!(p.relation_lock_applies());
    }
}
