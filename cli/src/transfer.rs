//! 角色导入 / 导出（统一 JSON 文件，App 与 CLI 互通）。
//!
//! 文件格式（camelCase，与 App `core/export/CharacterTransfer.kt` 逐字段一致）：
//! ```json
//! {
//!   "format": "aicompanion.character",
//!   "version": 1,
//!   "exportedAt": 179...,
//!   "options": { "includeMemory": false, "includeRelation": true, "includeName": true },
//!   "character": { "name": "糖糖", "personality": { ... }, ... },
//!   "customTraits": [ { "category": "style", "label": "咸鱼", "explanation": "...", "examples": "...", "conflicts": [...] } ],
//!   "memory": { "summary": "...", "summaryCursor": 0, "messages": [...], "moodEvents": [...] }
//! }
//! ```
//!
//! 自定义性格标签规则：导入时逐条比对系统内置定义 / 本机已有自定义定义（类别、描述、示例、矛盾）。
//! 已有同名但定义不一致时，自动创建带序号的新标签（咸鱼2、咸鱼3…）并把角色里选中的名字改成新名字；
//! 本机没有定义的标签自动创建到全局目录后照常导入。

use crate::builtin_traits;
use crate::companion::{self, CustomTraitConflict, CustomTraitDef};
use crate::storage::{CompanionProfile, GlobalSettings, Store};
use crate::mood::MoodEvent;
use anyhow::{anyhow, bail, Context, Result};
use serde::{Deserialize, Serialize};
use serde_json::{json, Map, Value};
use std::collections::{HashMap, HashSet};

/// 统一文件格式标识。
pub const FORMAT: &str = "aicompanion.character";
/// 当前格式版本。
pub const VERSION: u32 = 1;
/// 自定义标签最大长度（与 App CustomTraits.LABEL_MAX 一致）。
pub const TRAIT_LABEL_MAX: usize = 12;

/// 导出选项（也会写进文件 `options`，导入端据此决定是否继承记忆 / 关系 / 名字）。
#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(default, rename_all = "camelCase")]
pub struct ExportOptions {
    /// 是否导出聊天记忆（摘要 / 消息 / 情绪事件）。
    pub include_memory: bool,
    /// 是否保留原来的关系类型。
    pub include_relation: bool,
    /// 是否继承原角色名；关掉时导出文件不带名字，导入用默认名。
    pub include_name: bool,
}

impl Default for ExportOptions {
    fn default() -> Self {
        Self { include_memory: false, include_relation: true, include_name: true }
    }
}

/// 导出文件里的角色基础信息。
#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(default, rename_all = "camelCase")]
pub struct ExportCharacter {
    pub name: String,
    pub personality: Map<String, Value>,
    pub ai_override_enabled: bool,
    pub ai_temperature: f64,
    pub ai_thinking_mode: i32,
    pub ai_file_parsing_override: i32,
}

impl Default for ExportCharacter {
    fn default() -> Self {
        Self {
            name: String::new(),
            personality: Map::new(),
            ai_override_enabled: false,
            ai_temperature: -1.0,
            ai_thinking_mode: -1,
            ai_file_parsing_override: -1,
        }
    }
}

/// 一条性格标签的完整定义（内置与自定义都按这个形状导出）。
#[derive(Debug, Clone, Serialize, Deserialize, Default, PartialEq, Eq)]
#[serde(default, rename_all = "camelCase")]
pub struct ExportTrait {
    pub category: String,
    pub label: String,
    pub explanation: String,
    pub examples: String,
    pub conflicts: Vec<CustomTraitConflict>,
}

/// 记忆里的一条消息（统一最小字段）。
#[derive(Debug, Clone, Serialize, Deserialize, Default)]
#[serde(default)]
pub struct ExportMessage {
    pub role: String,
    pub content: String,
    pub at: i64,
}

/// 情绪事件。
#[derive(Debug, Clone, Serialize, Deserialize, Default)]
#[serde(default, rename_all = "camelCase")]
pub struct ExportMoodEvent {
    pub at: i64,
    pub v: f64,
    pub a: f64,
    pub tension: f64,
    pub why: String,
    pub cause: String,
    pub kind: String,
    pub duration_min: i32,
    pub soothe_count: i32,
}

/// 角色记忆包。
#[derive(Debug, Clone, Serialize, Deserialize, Default)]
#[serde(default, rename_all = "camelCase")]
pub struct ExportMemory {
    pub summary: String,
    pub summary_cursor: usize,
    pub messages: Vec<ExportMessage>,
    pub mood_events: Vec<ExportMoodEvent>,
}

/// 导入导入文件的根结构。
#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(default, rename_all = "camelCase")]
pub struct CharacterFile {
    pub format: String,
    pub version: u32,
    pub exported_at: i64,
    pub options: ExportOptions,
    pub character: ExportCharacter,
    pub custom_traits: Vec<ExportTrait>,
    pub memory: Option<ExportMemory>,
}

impl Default for CharacterFile {
    fn default() -> Self {
        Self {
            format: FORMAT.into(),
            version: VERSION,
            exported_at: 0,
            options: ExportOptions::default(),
            character: ExportCharacter::default(),
            custom_traits: Vec::new(),
            memory: None,
        }
    }
}

/// 导入结果（给 REPL / API 回显）。
#[derive(Debug, Clone, Serialize)]
pub struct ImportResult {
    pub name: String,
    pub created_traits: Vec<String>,
    pub message_count: usize,
    pub has_memory: bool,
}

// ---------- 导出 ----------

/// 把角色导出成统一 JSON 结构。`name` 是角色目录 / 实例 id；`opts` 为导出选项。
pub fn export_file(store: &Store, settings: &GlobalSettings, name: &str, opts: &ExportOptions) -> Result<CharacterFile> {
    let profile = store.load_companion(name)?;
    let mut personality = profile.personality.clone();
    if !opts.include_relation {
        reset_relation(&mut personality);
    }
    let traits = collect_traits(&personality, settings);
    let memory = if opts.include_memory {
        let session = store.load_session(name).unwrap_or_default();
        let messages: Vec<ExportMessage> = session.messages.iter().filter_map(|v| {
            let role = v.get("role")?.as_str()?;
            if role != "user" && role != "assistant" { return None; }
            let content = v.get("content")?.as_str().unwrap_or("").to_string();
            let at = v.get("at").and_then(|x| x.as_i64()).unwrap_or(0);
            Some(ExportMessage { role: role.to_string(), content, at })
        }).collect();
        let mood_events: Vec<ExportMoodEvent> = store.load_mood_events(name).unwrap_or_default()
            .into_iter().map(|e| ExportMoodEvent {
                at: e.at, v: e.v, a: e.a, tension: e.tension, why: e.why, cause: e.cause,
                kind: e.kind, duration_min: e.duration_min, soothe_count: e.soothe_count,
            }).collect();
        Some(ExportMemory {
            summary: session.summary.clone(),
            summary_cursor: session.summary_cursor,
            messages,
            mood_events,
        })
    } else {
        None
    };
    Ok(CharacterFile {
        format: FORMAT.into(),
        version: VERSION,
        exported_at: chrono::Local::now().timestamp_millis(),
        options: opts.clone(),
        character: ExportCharacter {
            name: if opts.include_name { profile.name.clone() } else { String::new() },
            personality,
            ai_override_enabled: profile.ai_override_enabled,
            ai_temperature: profile.ai_temperature,
            ai_thinking_mode: -1,
            ai_file_parsing_override: -1,
        },
        custom_traits: traits,
        memory,
    })
}

/// 把导出结构序列化成带缩进的 JSON 字符串。
pub fn to_json_string(file: &CharacterFile) -> Result<String> {
    serde_json::to_string_pretty(file).context("序列化角色文件失败")
}

/// 解析并校验导入文件文本。
pub fn parse_file(text: &str) -> Result<CharacterFile> {
    let file: CharacterFile = serde_json::from_str(text).context("不是有效的角色 JSON 文件")?;
    if file.format != FORMAT {
        bail!("不是陪伴Ta角色文件（format={}）", file.format);
    }
    if file.version == 0 || file.version > VERSION {
        bail!("不支持的角色文件版本：{}", file.version);
    }
    Ok(file)
}

// ---------- 导入 ----------

/// 导入一个角色：处理自定义性格冲突、写出档案与会话记忆，返回实际名字与新建标签。
/// `name_override` 非空时忽略文件里的名字（导入前手动改名）。
pub fn import_file(store: &Store, settings: &mut GlobalSettings, file: &CharacterFile, name_override: Option<&str>) -> Result<ImportResult> {
    if file.format != FORMAT {
        bail!("不是陪伴Ta角色文件（format={}）", file.format);
    }
    if file.version == 0 || file.version > VERSION {
        bail!("不支持的角色文件版本：{}", file.version);
    }
    let mut personality = file.character.personality.clone();
    // 老文件里的补充设定 / 好感度字段统一迁移，与手机端导入口径一致
    let stage = personality.get("relationshipStage")
        .and_then(|v| v.as_str()).unwrap_or("").to_string();
    companion::migrate_legacy_personality(&mut personality, &stage);
    personality.remove("relationshipStage");
    if !file.options.include_relation {
        reset_relation(&mut personality);
    }
    let reconciled = reconcile_traits(&personality, &file.custom_traits, &settings.custom_traits);
    // 落地新建的自定义性格（同名已存在的不重复写）
    for t in &reconciled.new_traits {
        if !settings.custom_traits.iter().any(|c| c.label == t.label) {
            settings.custom_traits.push(t.clone());
        }
    }
    let base_name = match name_override.map(str::trim).filter(|s| !s.is_empty()) {
        Some(n) => n.to_string(),
        None => {
            let candidate = if file.options.include_name { file.character.name.trim() } else { "" };
            if candidate.is_empty() { companion::DEFAULT_NAME.to_string() } else { candidate.to_string() }
        }
    };
    let name = unique_character_name(store, &base_name)?;
    let profile = CompanionProfile {
        name: name.clone(),
        personality: reconciled.personality,
        ai_override_enabled: file.character.ai_override_enabled,
        ai_temperature: file.character.ai_temperature,
        ..CompanionProfile::default()
    };
    store.save_companion_at(&name, &profile)?;

    let mut message_count = 0usize;
    let has_memory = file.memory.is_some();
    if let Some(mem) = &file.memory {
        let messages: Vec<Value> = mem.messages.iter()
            .filter(|m| (m.role == "user" || m.role == "assistant") && !m.content.trim().is_empty())
            .map(|m| json!({ "role": m.role, "content": m.content, "at": m.at }))
            .collect();
        message_count = messages.len();
        let session = crate::storage::ChatSession {
            version: 1,
            model: String::new(),
            messages,
            summary: mem.summary.clone(),
            summary_cursor: mem.summary_cursor,
            created_at: chrono::Local::now().to_rfc3339(),
        };
        store.save_session(&name, &session)?;
        if !mem.mood_events.is_empty() {
            let events: Vec<MoodEvent> = mem.mood_events.iter().map(|e| MoodEvent {
                at: e.at, v: e.v, a: e.a, tension: e.tension, why: e.why.clone(), cause: e.cause.clone(),
                kind: if e.kind.trim().is_empty() { "appraisal".into() } else { e.kind.clone() },
                duration_min: e.duration_min, soothe_count: e.soothe_count,
            }).collect();
            store.save_mood_events(&name, &events)?;
        }
    } else {
        store.save_session(&name, &crate::storage::ChatSession::default())?;
    }
    Ok(ImportResult { name, created_traits: reconciled.created, message_count, has_memory })
}

/// 重命名结果：改写后的性格对象 + 新建的自定义标签。
struct Reconcile {
    personality: Map<String, Value>,
    new_traits: Vec<CustomTraitDef>,
    created: Vec<String>,
}

/// 把角色里选中的标签逐个与系统内置 / 本机自定义目录比对：
/// 缺失的创建，同名但定义不符的自动创建 `label2` / `label3`… 并改写角色里的选择。
fn reconcile_traits(personality: &Map<String, Value>, imported: &[ExportTrait], catalog: &[CustomTraitDef]) -> Reconcile {
    let mut used: HashSet<String> = HashSet::new();
    for b in builtin_traits::BUILTIN_TRAITS { used.insert(b.label.to_string()); }
    for c in catalog { used.insert(c.label.clone()); }
    let mut next_catalog: Vec<CustomTraitDef> = catalog.to_vec();
    let mut new_traits: Vec<CustomTraitDef> = Vec::new();
    let mut created: Vec<String> = Vec::new();
    let mut mapping: HashMap<String, String> = HashMap::new();

    for (label, inferred_cat) in selected_labels(personality) {
        let imported_def = imported.iter().find(|t| t.label.trim() == label);
        if let Some(b) = builtin_traits::builtin_def(&label) {
            if let Some(d) = imported_def {
                if !trait_matches_builtin(d, b) {
                    let new_label = unique_trait_label(&label, &used);
                    let nd = def_from_export(d, &new_label, &inferred_cat);
                    used.insert(new_label.clone());
                    mapping.insert(label.clone(), new_label.clone());
                    created.push(new_label.clone());
                    next_catalog.push(nd.clone());
                    new_traits.push(nd);
                }
            }
            continue;
        }
        if let Some(local) = next_catalog.iter().find(|c| c.label == label).cloned() {
            if let Some(d) = imported_def {
                if !trait_matches_custom(d, &local) {
                    let new_label = unique_trait_label(&label, &used);
                    let nd = def_from_export(d, &new_label, &inferred_cat);
                    used.insert(new_label.clone());
                    mapping.insert(label.clone(), new_label.clone());
                    created.push(new_label.clone());
                    next_catalog.push(nd.clone());
                    new_traits.push(nd);
                }
            }
            continue;
        }
        // 本机完全没有定义：自动创建同名标签后导入（定义取导出文件里的，缺省只带类别）
        let nd = match imported_def {
            Some(d) => def_from_export(d, &label, &inferred_cat),
            None => CustomTraitDef { label: label.clone(), category: inferred_cat.clone(), ..Default::default() },
        };
        used.insert(label.clone());
        created.push(label.clone());
        next_catalog.push(nd.clone());
        new_traits.push(nd);
    }

    // 新建标签里矛盾指向被改名的标签时，一并改写为新名字
    if !mapping.is_empty() {
        for t in &mut new_traits {
            for c in &mut t.conflicts {
                if let Some(n) = mapping.get(&c.other) { c.other = n.clone(); }
            }
        }
    }

    let personality = rewrite_personality(personality, &mapping);
    Reconcile { personality, new_traits, created }
}

/// 按导出/导入时的选中顺序列出标签与推断类别（style / dynamics / emotion / expression / slider）。
fn selected_labels(personality: &Map<String, Value>) -> Vec<(String, String)> {
    let mut out = Vec::new();
    let mut seen = HashSet::new();
    for (key, cat) in [("styles", "style"), ("dynamics", "dynamics"), ("emotions", "emotion"), ("expressions", "expression")] {
        if let Some(arr) = personality.get(key).and_then(|v| v.as_array()) {
            for item in arr {
                if let Some(s) = item.as_str() {
                    let label = s.trim();
                    if !label.is_empty() && seen.insert(label.to_string()) {
                        out.push((label.to_string(), cat.to_string()));
                    }
                }
            }
        }
    }
    if let Some(obj) = personality.get("sliders").and_then(|v| v.as_object()) {
        for k in obj.keys() {
            let label = k.trim();
            if !label.is_empty() && seen.insert(label.to_string()) {
                out.push((label.to_string(), "slider".to_string()));
            }
        }
    }
    out
}

/// 把角色选中标签里的旧名字替换成新名字（数组元素 + sliders 的 key）。
fn rewrite_personality(personality: &Map<String, Value>, mapping: &HashMap<String, String>) -> Map<String, Value> {
    if mapping.is_empty() { return personality.clone(); }
    let mut out = personality.clone();
    for key in ["styles", "dynamics", "emotions", "expressions"] {
        if let Some(arr) = out.get(key).and_then(|v| v.as_array()) {
            let replaced: Vec<Value> = arr.iter().map(|v| {
                match v.as_str() {
                    Some(s) => Value::String(mapping.get(s).cloned().unwrap_or_else(|| s.to_string())),
                    None => v.clone(),
                }
            }).collect();
            out.insert(key.into(), Value::Array(replaced));
        }
    }
    if let Some(obj) = out.get("sliders").and_then(|v| v.as_object()) {
        let mut new_obj = Map::new();
        for (k, v) in obj {
            let nk = mapping.get(k).cloned().unwrap_or_else(|| k.clone());
            new_obj.insert(nk, v.clone());
        }
        out.insert("sliders".into(), Value::Object(new_obj));
    }
    out
}

/// 比较来自文件的定义与系统内置定义（描述 / 示例 / 矛盾逐项比对）。
fn trait_matches_builtin(t: &ExportTrait, b: &companion::BuiltinTraitDef) -> bool {
    if norm_cat(&t.category) != norm_cat(b.category) { return false; }
    if t.explanation.trim() != b.explanation.trim() { return false; }
    if t.examples.trim() != b.examples.trim() { return false; }
    let a = norm_conflicts(&t.conflicts);
    let bb: Vec<(String, String)> = b.conflicts.iter().map(|c| (c.other.trim().to_string(), c.reason.trim().to_string())).collect();
    let bb = norm_conflict_pairs(bb);
    a == bb
}

/// 比较来自文件的定义与本机已有自定义定义。
fn trait_matches_custom(t: &ExportTrait, c: &CustomTraitDef) -> bool {
    if norm_cat(&t.category) != norm_cat(&c.category) { return false; }
    if t.explanation.trim() != c.explanation.trim() { return false; }
    if t.examples.trim() != c.examples.trim() { return false; }
    norm_conflicts(&t.conflicts) == norm_conflicts(&c.conflicts)
}

fn norm_cat(c: &str) -> String { c.trim().to_ascii_lowercase() }

fn norm_conflict_pairs(mut pairs: Vec<(String, String)>) -> Vec<(String, String)> {
    pairs.sort();
    pairs.dedup();
    pairs
}

fn norm_conflicts(list: &[CustomTraitConflict]) -> Vec<(String, String)> {
    norm_conflict_pairs(list.iter().map(|c| (c.other.trim().to_string(), c.reason.trim().to_string())).collect())
}

fn def_from_export(d: &ExportTrait, label: &str, inferred_cat: &str) -> CustomTraitDef {
    let category = if d.category.trim().is_empty() { inferred_cat.to_string() } else { norm_cat(&d.category) };
    CustomTraitDef {
        label: label.to_string(),
        category,
        explanation: d.explanation.trim().to_string(),
        examples: d.examples.trim().to_string(),
        conflicts: d.conflicts.iter()
            .filter(|c| !c.other.trim().is_empty())
            .map(|c| CustomTraitConflict { other: c.other.trim().to_string(), reason: c.reason.trim().to_string() })
            .collect(),
    }
}

/// 生成不冲突的序号标签：base2、base3…（长度受 App LABEL_MAX=12 限制）。
fn unique_trait_label(base: &str, used: &HashSet<String>) -> String {
    let mut n = 2usize;
    loop {
        let suffix = n.to_string();
        let max_base = TRAIT_LABEL_MAX.saturating_sub(suffix.chars().count()).max(1);
        let truncated: String = base.chars().take(max_base).collect();
        let candidate = format!("{truncated}{suffix}");
        if !used.contains(&candidate) { return candidate; }
        n += 1;
    }
}

/// 生成不冲突的角色名：已存在同名目录时追加 2、3…
fn unique_character_name(store: &Store, base: &str) -> Result<String> {
    let base = base.trim();
    crate::service::CompanionService::validate_character_name(base)?;
    let mut n = 1usize;
    loop {
        let candidate = if n == 1 { base.to_string() } else { format!("{base}{n}") };
        // 追加数字后长度也不能超过 32
        if candidate.chars().count() > 32 {
            bail!("角色名过长");
        }
        crate::service::CompanionService::validate_character_name(&candidate)?;
        if !store.char_dir(&candidate).join("profile.json").exists() {
            return Ok(candidate);
        }
        n += 1;
    }
}

/// 重置关系字段为默认（陌生人），并清理老版本残留键，用于「不继承关系」。
fn reset_relation(personality: &mut Map<String, Value>) {
    companion::migrate_legacy_personality(personality, "");
    personality.insert("relationKind".into(), json!("STRANGER"));
}

/// 收集角色选中标签的完整定义（内置 + 本机自定义 + 无定义的占位）。
fn collect_traits(personality: &Map<String, Value>, settings: &GlobalSettings) -> Vec<ExportTrait> {
    let mut out = Vec::new();
    for (label, inferred_cat) in selected_labels(personality) {
        if let Some(b) = builtin_traits::builtin_def(&label) {
            out.push(ExportTrait {
                category: b.category.to_string(),
                label: label.clone(),
                explanation: b.explanation.to_string(),
                examples: b.examples.to_string(),
                conflicts: b.conflicts.iter().map(|c| CustomTraitConflict { other: c.other.to_string(), reason: c.reason.to_string() }).collect(),
            });
            continue;
        }
        if let Some(c) = settings.custom_traits.iter().find(|c| c.label == label) {
            out.push(ExportTrait {
                category: c.category.clone(),
                label: label.clone(),
                explanation: c.explanation.clone(),
                examples: c.examples.clone(),
                conflicts: c.conflicts.clone(),
            });
            continue;
        }
        out.push(ExportTrait { category: inferred_cat, label, explanation: String::new(), examples: String::new(), conflicts: Vec::new() });
    }
    out
}

/// 供 API / REPL 使用：解析 JSON 并导入（会修改并保存全局自定义标签目录）。
pub fn import_json(store: &Store, settings: &mut GlobalSettings, json_text: &str, name_override: Option<&str>) -> Result<ImportResult> {
    let file = parse_file(json_text)?;
    let res = import_file(store, settings, &file, name_override)?;
    store.save_settings(settings)?;
    Ok(res)
}

/// 角色导出 JSON 文本的便捷封装。
pub fn export_json(store: &Store, settings: &GlobalSettings, name: &str, opts: &ExportOptions) -> Result<String> {
    let file = export_file(store, settings, name, opts)?;
    to_json_string(&file)
}

#[allow(dead_code)]
fn _json_unused(_: anyhow::Error) -> anyhow::Error { anyhow!("unused") }

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;

    fn trait_def(label: &str, expl: &str, examples: &str, conflicts: Vec<(&str, &str)>) -> ExportTrait {
        ExportTrait {
            category: "style".into(),
            label: label.into(),
            explanation: expl.into(),
            examples: examples.into(),
            conflicts: conflicts.into_iter().map(|(o, r)| CustomTraitConflict { other: o.into(), reason: r.into() }).collect(),
        }
    }

    fn base_catalog() -> Vec<CustomTraitDef> {
        vec![CustomTraitDef {
            label: "咸鱼".into(), category: "style".into(), explanation: "B 描述".into(),
            examples: "B 示例".into(), conflicts: vec![],
        }]
    }

    /// 本机已有同名自定义标签但描述不同 → 自动创建「咸鱼2」并改写角色选择。
    #[test]
    fn mismatch_creates_suffixed_custom_trait() {
        let personality = json!({"styles": ["咸鱼"]}).as_object().unwrap().clone();
        let imported = vec![trait_def("咸鱼", "A 描述", "A 示例", vec![])];
        let r = reconcile_traits(&personality, &imported, &base_catalog());
        assert_eq!(r.created, vec!["咸鱼2".to_string()]);
        assert_eq!(r.personality["styles"], json!(["咸鱼2"]));
        let new_t = r.new_traits.iter().find(|t| t.label == "咸鱼2").unwrap();
        assert_eq!(new_t.explanation, "A 描述");
        assert_eq!(new_t.examples, "A 示例");
    }

    /// 咸鱼2 已存在则继续递增到咸鱼3。
    #[test]
    fn suffix_skips_existing_numbers() {
        let mut catalog = base_catalog();
        catalog.push(CustomTraitDef { label: "咸鱼2".into(), category: "style".into(), ..Default::default() });
        let personality = json!({"styles": ["咸鱼"]}).as_object().unwrap().clone();
        let imported = vec![trait_def("咸鱼", "A 描述", "A 示例", vec![])];
        let r = reconcile_traits(&personality, &imported, &catalog);
        assert_eq!(r.created, vec!["咸鱼3".to_string()]);
        assert_eq!(r.personality["styles"], json!(["咸鱼3"]));
    }

    /// 示例回复 / 矛盾不同也算定义不符；完全一致则复用不新建。
    #[test]
    fn examples_and_conflicts_participate_in_matching() {
        let personality = json!({"styles": ["咸鱼"]}).as_object().unwrap().clone();
        let same = vec![trait_def("咸鱼", "B 描述", "B 示例", vec![])];
        let r = reconcile_traits(&personality, &same, &base_catalog());
        assert!(r.created.is_empty());
        assert_eq!(r.personality["styles"], json!(["咸鱼"]));

        let diff_examples = vec![trait_def("咸鱼", "B 描述", "别的示例", vec![])];
        let r = reconcile_traits(&personality, &diff_examples, &base_catalog());
        assert_eq!(r.created, vec!["咸鱼2".to_string()]);

        let diff_conflicts = vec![trait_def("咸鱼", "B 描述", "B 示例", vec![("高冷", "相反")])];
        let r = reconcile_traits(&personality, &diff_conflicts, &base_catalog());
        assert_eq!(r.created, vec!["咸鱼2".to_string()]);
    }

    /// 本机没有定义的自定义标签：自动创建同名标签并保留定义。
    #[test]
    fn unknown_custom_trait_is_created_as_is() {
        let personality = json!({"styles": ["佛系"]}).as_object().unwrap().clone();
        let imported = vec![trait_def("佛系", "不争不抢", "都行吧", vec![])];
        let r = reconcile_traits(&personality, &imported, &[]);
        assert_eq!(r.created, vec!["佛系".to_string()]);
        assert_eq!(r.personality["styles"], json!(["佛系"]));
        assert_eq!(r.new_traits[0].explanation, "不争不抢");
    }

    /// 内置标签定义一致则不新建；被改写过的内置定义会另建自定义标签并改名。
    #[test]
    fn builtin_definition_mismatch_creates_custom_clone() {
        let b = builtin_traits::builtin_def("黏人").unwrap();
        let equal = ExportTrait {
            category: b.category.into(), label: "黏人".into(), explanation: b.explanation.into(),
            examples: b.examples.into(),
            conflicts: b.conflicts.iter().map(|c| CustomTraitConflict { other: c.other.into(), reason: c.reason.into() }).collect(),
        };
        let personality = json!({"styles": ["黏人"]}).as_object().unwrap().clone();
        let r = reconcile_traits(&personality, &[equal], &[]);
        assert!(r.created.is_empty());
        assert_eq!(r.personality["styles"], json!(["黏人"]));

        let changed = trait_def("黏人", "寸步不离", "别走", vec![]);
        let r = reconcile_traits(&personality, &[changed], &[]);
        assert_eq!(r.created, vec!["黏人2".to_string()]);
        assert_eq!(r.personality["styles"], json!(["黏人2"]));
    }

    /// 导出 → 解析 → 导入往返：记忆、关系与自定义标签都保留；不继承名字时用默认名。
    #[test]
    fn export_parse_import_roundtrip() {
        let dir = tempfile::tempdir().unwrap();
        let store = Store::new(dir.path().to_path_buf());
        let mut settings = GlobalSettings::default();
        settings.custom_traits.push(CustomTraitDef {
            label: "佛系".into(), category: "style".into(), explanation: "不争不抢".into(),
            examples: "都行".into(), conflicts: vec![],
        });
        let mut personality = Map::new();
        personality.insert("styles".into(), json!(["佛系", "黏人"]));
        personality.insert("relationKind".into(), json!("LOVER"));
        let profile = CompanionProfile { name: "测试".into(), personality, ..Default::default() };
        store.save_companion(&profile).unwrap();
        let session = crate::storage::ChatSession {
            messages: vec![json!({"role":"user","content":"你好","at":1}), json!({"role":"assistant","content":"在呢","at":2})],
            summary: "核心信息点：测试".into(), summary_cursor: 1, ..Default::default()
        };
        store.save_session("测试", &session).unwrap();
        store.save_mood_events("测试", &[MoodEvent { at: 1, v: 0.2, a: 0.4, tension: 0.0, why: "开心".into(), cause: "对方".into(), kind: "appraisal".into(), duration_min: 0, soothe_count: 0 }]).unwrap();

        let opts = ExportOptions { include_memory: true, include_relation: true, include_name: true };
        let text = export_json(&store, &settings, "测试", &opts).unwrap();
        let file = parse_file(&text).unwrap();
        assert_eq!(file.character.name, "测试");
        assert!(file.custom_traits.iter().any(|t| t.label == "佛系"));
        assert!(file.memory.as_ref().unwrap().messages.len() == 2);

        // 导入到新的存储（空目录、空标签目录）
        let dir2 = tempfile::tempdir().unwrap();
        let store2 = Store::new(dir2.path().to_path_buf());
        let mut settings2 = GlobalSettings::default();
        let res = import_file(&store2, &mut settings2, &file, None).unwrap();
        assert_eq!(res.name, "测试");
        assert_eq!(res.message_count, 2);
        assert!(settings2.custom_traits.iter().any(|t| t.label == "佛系"));
        let p2 = store2.load_companion("测试").unwrap();
        assert_eq!(p2.personality["relationKind"], json!("LOVER"));
        assert_eq!(store2.load_session("测试").unwrap().summary, "核心信息点：测试");

        // 同名再导入 → 自动 测试2；关掉继承名字 → 默认名
        let res2 = import_file(&store2, &mut settings2, &file, None).unwrap();
        assert_eq!(res2.name, "测试2");
        let mut no_name = file.clone();
        no_name.options.include_name = false;
        no_name.character.name.clear();
        let res3 = import_file(&store2, &mut settings2, &no_name, None).unwrap();
        assert_eq!(res3.name, "糖糖");
    }

    /// 导出关闭「继承关系 / 名字 / 记忆」：文件不包含这些内容。
    #[test]
    fn export_options_strip_relation_memory_and_name() {
        let dir = tempfile::tempdir().unwrap();
        let store = Store::new(dir.path().to_path_buf());
        let mut personality = Map::new();
        personality.insert("relationKind".into(), json!("LOVER"));
        personality.insert("customNote".into(), json!("老补充设定"));
        store.save_companion(&CompanionProfile { name: "测试".into(), personality, ..Default::default() }).unwrap();
        store.save_session("测试", &crate::storage::ChatSession { summary: "记忆".into(), ..Default::default() }).unwrap();
        let opts = ExportOptions { include_memory: false, include_relation: false, include_name: false };
        let file = export_file(&store, &GlobalSettings::default(), "测试", &opts).unwrap();
        assert!(file.memory.is_none());
        assert_eq!(file.character.name, "");
        assert_eq!(file.character.personality["relationKind"], json!("STRANGER"));
        assert!(!file.character.personality.contains_key("affinity"));
        assert_eq!(file.character.personality["longDoc"], json!("老补充设定"));

        // 导入时不继承关系 → 使用默认陌生人
        let dir2 = tempfile::tempdir().unwrap();
        let store2 = Store::new(dir2.path().to_path_buf());
        let mut settings2 = GlobalSettings::default();
        let res = import_file(&store2, &mut settings2, &file, Some("新名字")).unwrap();
        assert_eq!(res.name, "新名字");
        let p = store2.load_companion("新名字").unwrap();
        assert_eq!(p.personality["relationKind"], json!("STRANGER"));
        assert!(store2.load_session("新名字").unwrap().messages.is_empty());
    }

    // ---- 角色定位与开关在导入 / 导出中的保真 ----

    /// 验证导出/导入不会丢掉 6 个角色定位/开关键，也不会把显式 false 改回默认 true。
    #[test]
    fn export_import_preserves_persona_settings() {
        let dir = tempfile::tempdir().unwrap();
        let store = Store::new(dir.path().to_path_buf());
        let mut personality = Map::new();
        personality.insert("personaKind".into(), json!("ADVISOR"));
        personality.insert("moodEnabled".into(), json!(false));
        personality.insert("relationEnabled".into(), json!(false));
        personality.insert("advisorScene".into(), json!("回老板"));
        personality.insert("advisorTone".into(), json!("稳妥"));
        personality.insert("advisorProfile".into(), json!("简历要点"));
        personality.insert("companionMode".into(), json!(false));
        personality.insert("relationLocked".into(), json!(true));
        store.save_companion(&CompanionProfile { name: "军师".into(), personality, ..Default::default() }).unwrap();

        let file = export_file(&store, &GlobalSettings::default(), "军师", &ExportOptions::default()).unwrap();
        let dir2 = tempfile::tempdir().unwrap();
        let store2 = Store::new(dir2.path().to_path_buf());
        let mut settings2 = GlobalSettings::default();
        import_file(&store2, &mut settings2, &file, None).unwrap();
        let p = store2.load_companion("军师").unwrap().personality;
        assert_eq!(p["personaKind"], json!("ADVISOR"));
        assert_eq!(p["moodEnabled"], json!(false));
        assert_eq!(p["relationEnabled"], json!(false));
        assert_eq!(p["advisorScene"], json!("回老板"));
        assert_eq!(p["advisorTone"], json!("稳妥"));
        assert_eq!(p["advisorProfile"], json!("简历要点"));
        assert_eq!(p["companionMode"], json!(false));
        assert_eq!(p["relationLocked"], json!(true));
    }
}
