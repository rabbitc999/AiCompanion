//! `direct_reply.components` 富组件解析，与 Android 侧 core/tool/RichComponent.kt 同口径。
//!
//! CLI 只做解析与校验（供测试 / 工具结果展示），不负责渲染：进度条 / 倒计时 / 表单
//! 在手机端由原生 View / 自包含 SVG 呈现。这里严格限流，未知类型整条丢弃，避免脏数据。

use serde_json::Value;

/// 表单字段：choice 走单选，text 走输入；未知类型按文本兜底。
#[derive(Debug, Clone, PartialEq)]
pub struct FormField {
    pub key: String,
    pub label: String,
    pub kind: String,
    pub options: Vec<String>,
    pub default: String,
}

/// 富组件类型：进度条、倒计时、表单。与 Android RichComponent.kt 同口径。
#[derive(Debug, Clone, PartialEq)]
pub enum RichComponent {
    Progress { id: String, label: String, value: i64, max: i64, text: String },
    Countdown { id: String, label: String, deadline: String, text: String },
    Form {
        id: String,
        title: String,
        action: String,
        fields: Vec<FormField>,
        submit: String,
    },
}

/// 单条回复最多解析的组件数，防止脏数据撑爆上下文。
const MAX_COMPONENTS: usize = 8;
/// 表单最多字段数。
const MAX_FIELDS: usize = 6;
/// 单选字段最多选项数。
const MAX_OPTIONS: usize = 12;

/// 从对象取一个字符串字段：trim 后按字符截断到 cap，缺省为空串。
fn s(obj: &Value, key: &str, cap: usize) -> String {
    obj.get(key).and_then(|v| v.as_str()).unwrap_or("").trim().chars().take(cap).collect()
}

/// 解析一个表单字段；缺 key 或 choice 无选项时丢弃。
fn parse_field(obj: &Value) -> Option<FormField> {
    if !obj.is_object() { return None; }
    let key = s(obj, "key", 40);
    if key.is_empty() { return None; }
    let raw = s(obj, "type", 20).to_lowercase();
    let kind = if raw == "choice" { "choice" } else { "text" };
    let options: Vec<String> = obj.get("options").and_then(|v| v.as_array())
        .map(|a| a.iter().filter_map(|x| x.as_str())
            .map(|x| x.trim().chars().take(120).collect::<String>())
            .filter(|x| !x.is_empty()).take(MAX_OPTIONS).collect())
        .unwrap_or_default();
    if kind == "choice" && options.is_empty() { return None; }
    Some(FormField { key, label: s(obj, "label", 40), kind: kind.into(), options,
        default: s(obj, "default", 120) })
}

/// 解析单个组件：按 type 分派到 progress/countdown/form，未知类型返回 None。
fn parse_one(value: &Value) -> Option<RichComponent> {
    let obj = value;
    let kind = s(obj, "type", 20);
    let id = { let v = s(obj, "id", 40); if v.is_empty() { kind.clone() } else { v } };
    match kind.as_str() {
        "progress" => {
            let max = obj.get("max").and_then(|v| v.as_i64()).unwrap_or(100)
                .clamp(1, 1_000_000);
            let value = obj.get("value").and_then(|v| v.as_i64()).unwrap_or(0)
                .clamp(0, max);
            Some(RichComponent::Progress { id, label: s(obj, "label", 120), value, max,
                text: s(obj, "text", 120) })
        }
        "countdown" => Some(RichComponent::Countdown { id, label: s(obj, "label", 120),
            deadline: s(obj, "deadline", 40), text: s(obj, "text", 120) }),
        "form" => {
            let action = s(obj, "action", 40);
            if action.is_empty() { return None; }
            let fields: Vec<FormField> = obj.get("fields").and_then(|v| v.as_array())
                .map(|a| a.iter().filter_map(parse_field).take(MAX_FIELDS).collect())
                .unwrap_or_default();
            if fields.is_empty() { return None; }
            let submit = { let v = s(obj, "submit", 20); if v.is_empty() { "提交".into() } else { v } };
            Some(RichComponent::Form { id, title: s(obj, "title", 120), action, fields, submit })
        }
        _ => None,
    }
}

/// 从 union JSON（`{"components":[...]}` 或直接数组）解析组件列表。
/// `content` 为工具结果 JSON 文本；返回最多 8 个合法组件，解析失败为空。
pub fn parse_components(content: &str) -> Vec<RichComponent> {
    let v: Value = match serde_json::from_str(content) { Ok(v) => v, Err(_) => return vec![] };
    let arr = v.get("components").and_then(|x| x.as_array())
        .or_else(|| v.as_array())
        .or_else(|| v.get("direct_reply").and_then(|d| d.get("components")).and_then(|x| x.as_array()));
    match arr {
        Some(a) => a.iter().filter_map(parse_one).take(MAX_COMPONENTS).collect(),
        None => vec![],
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    /// 验证三种组件类型都能被解析。
    #[test]
    fn parses_all_three_types() {
        let raw = r#"{"components":[
            {"type":"progress","label":"进度","value":7,"max":10,"text":"7/10"},
            {"type":"countdown","label":"距离","deadline":"2026-12-20","text":"还有2天"},
            {"type":"form","title":"点单","action":"order","submit":"下单","fields":[
                {"key":"drink","label":"饮品","type":"choice","options":["咖啡","茶"]},
                {"key":"note","label":"备注","type":"text"}
            ]}
        ]}"#;
        let list = parse_components(raw);
        assert_eq!(list.len(), 3);
        match &list[0] { RichComponent::Progress { value, max, .. } => { assert_eq!(*value, 7); assert_eq!(*max, 10); }, _ => panic!() }
        match &list[2] { RichComponent::Form { fields, submit, .. } => { assert_eq!(fields.len(), 2); assert_eq!(submit, "下单"); }, _ => panic!() }
    }

    /// 验证非法数据被安全丢弃、组件数被限制在 8 个。
    #[test]
    fn degrades_safely_and_caps() {
        assert!(parse_components("not json").is_empty());
        assert!(parse_components(r#"{"components":"nope"}"#).is_empty());
        // 无 action 表单 / 空 options 的 choice / 未知类型都丢弃
        let raw = r#"{"components":[
            {"type":"form","fields":[{"key":"a","type":"text"}]},
            {"type":"form","action":"go","fields":[{"key":"a","type":"choice"}]},
            {"type":"unknown"}
        ]}"#;
        assert!(parse_components(raw).is_empty());
        let many = (1..=20).map(|i| format!(r#"{{"type":"progress","id":"p{}"}}"#, i))
            .collect::<Vec<_>>().join(",");
        assert_eq!(parse_components(&format!(r#"{{"components":[{}]}}"#, many)).len(), 8);
    }

    /// 验证进度值被 clamp 到 max、选项数被限制在 12 个。
    #[test]
    fn clamps_progress_and_caps_options() {
        let raw = r#"{"components":[{"type":"progress","value":150,"max":100}]}"#;
        match &parse_components(raw)[0] { RichComponent::Progress { value, max, .. } => { assert_eq!(*value, 100); assert_eq!(*max, 100); }, _ => panic!() }
        let opts = (1..=30).map(|i| format!("\"o{}\"", i)).collect::<Vec<_>>().join(",");
        let raw = format!(r#"{{"components":[{{"type":"form","action":"go","fields":[{{"key":"k","type":"choice","options":[{}]}}]}}]}}"#, opts);
        match &parse_components(&raw)[0] { RichComponent::Form { fields, .. } => assert_eq!(fields[0].options.len(), 12), _ => panic!() }
    }
}
