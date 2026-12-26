//! 提示词模板引擎：移植自手机端 `core/prompt/template/TemplateEngine.kt`。
//!
//! 只实现提示词够用的一小套语法，行为与 Kotlin 版逐字对齐：
//! - `{{ path.to.value }}` 变量替换；缺失输出空串，不抛错；
//! - `{% if cond %}…{% else %}…{% endif %}` 真值判断；
//! - `{% for item in list %}…{% endfor %}`，循环内可用 loop_index/loop_first/loop_last/loop_count；
//! - `{% include "名字" %}` 插入另一段模板（可继续 include）；
//! - `{# 注释 #}` 解析时丢掉。
//!
//! 模板原文在编译期由 `include_str!` 嵌进二进制（见 TEMPLATES），
//! 和手机端把 .tmpl 随 APK 打进包的口径一致：运行时不依赖外部文件，
//! 也保证 CLI 与手机的提示词是同一份文件、不会各自漂移。

use serde_json::Value;

/// 全部模板在编译期嵌入。新增模板时在这里加一行即可。
/// 军师角色新增 4 个模板与手机端 `app/src/main/resources/prompts/` 逐字同步：
/// `system_advisor` / `rules_advisor_boundary` / `rules_advisor_json` / `advisor_profile`。
static TEMPLATES: &[(&str, &str)] = &[
    ("advisor_profile", include_str!("../prompts/advisor_profile.tmpl")),
    ("care_note", include_str!("../prompts/care_note.tmpl")),
    ("custom_traits", include_str!("../prompts/custom_traits.tmpl")),
    ("mood_volatile", include_str!("../prompts/mood_volatile.tmpl")),
    ("nickname", include_str!("../prompts/nickname.tmpl")),
    ("relation_directive", include_str!("../prompts/relation_directive.tmpl")),
    ("relation_stable", include_str!("../prompts/relation_stable.tmpl")),
    ("roleplay_block", include_str!("../prompts/roleplay_block.tmpl")),
    ("rules_advisor_boundary", include_str!("../prompts/rules_advisor_boundary.tmpl")),
    ("rules_advisor_json", include_str!("../prompts/rules_advisor_json.tmpl")),
    ("rules_boundary", include_str!("../prompts/rules_boundary.tmpl")),
    ("rules_deai", include_str!("../prompts/rules_deai.tmpl")),
    ("rules_drawing", include_str!("../prompts/rules_drawing.tmpl")),
    ("rules_expression", include_str!("../prompts/rules_expression.tmpl")),
    ("rules_image", include_str!("../prompts/rules_image.tmpl")),
    ("rules_json", include_str!("../prompts/rules_json.tmpl")),
    ("rules_tool_catalog", include_str!("../prompts/rules_tool_catalog.tmpl")),
    ("rules_tool_failure", include_str!("../prompts/rules_tool_failure.tmpl")),
    ("runtime_time", include_str!("../prompts/runtime_time.tmpl")),
    ("summary_abstraction", include_str!("../prompts/summary_abstraction.tmpl")),
    ("summary_compress_system", include_str!("../prompts/summary_compress_system.tmpl")),
    ("summary_compress_user", include_str!("../prompts/summary_compress_user.tmpl")),
    ("summary_rewrite_system", include_str!("../prompts/summary_rewrite_system.tmpl")),
    ("summary_rewrite_user", include_str!("../prompts/summary_rewrite_user.tmpl")),
    ("summary_roll_system", include_str!("../prompts/summary_roll_system.tmpl")),
    ("summary_roll_user", include_str!("../prompts/summary_roll_user.tmpl")),
    ("summary_shape", include_str!("../prompts/summary_shape.tmpl")),
    ("system_advisor", include_str!("../prompts/system_advisor.tmpl")),
    ("system_single", include_str!("../prompts/system_single.tmpl")),
    ("volatile_single", include_str!("../prompts/volatile_single.tmpl")),
    ("weather_block", include_str!("../prompts/weather_block.tmpl")),
    ("weather_unknown", include_str!("../prompts/weather_unknown.tmpl")),
    ("placeholder_retry", include_str!("../prompts/placeholder_retry.tmpl")),
];

/// 按名字取嵌入的模板源码，找不到返回空串。
fn source(name: &str) -> &'static str {
    TEMPLATES.iter().find(|(n, _)| *n == name).map(|(_, s)| *s).unwrap_or("")
}

/// 词法分析产出的 token：文本、变量或标签（名称+参数）。
#[derive(Debug, Clone)]
enum Token {
    Text(String),
    Var(String),
    Tag(String, String),
}

/// 解析后的模板节点：文本、变量、条件、循环或包含。
#[derive(Debug, Clone)]
enum Node {
    Text(String),
    Var(String),
    If { cond: String, then: Vec<Node>, otherwise: Vec<Node> },
    For { item: String, list: String, body: Vec<Node> },
    Include(String),
}

/// 把模板源码切成 token 序列，遇未闭合的 {{ / {% / {# 时报错。
fn tokenize(input: &str) -> Result<Vec<Token>, String> {
    let mut out = Vec::new();
    let mut text = String::new();
    let mut i = 0usize;
    let bytes = input.as_bytes();
    while i < bytes.len() {
        let var_at = input[i..].find("{{").map(|p| i + p);
        let tag_at = input[i..].find("{%").map(|p| i + p);
        let comment_at = input[i..].find("{#").map(|p| i + p);
        let next = [var_at, tag_at, comment_at].into_iter().flatten().min();
        let Some(next) = next else {
            text.push_str(&input[i..]);
            break;
        };
        if next > i { text.push_str(&input[i..next]); }
        if !text.is_empty() {
            out.push(Token::Text(std::mem::take(&mut text)));
        }
        if next == var_at.unwrap_or(usize::MAX) {
            let end = input[next + 2..].find("}}").map(|p| next + 2 + p)
                .ok_or("模板里有没闭合的 {{")?;
            out.push(Token::Var(input[next + 2..end].trim().to_string()));
            i = end + 2;
        } else if next == tag_at.unwrap_or(usize::MAX) {
            let end = input[next + 2..].find("%}").map(|p| next + 2 + p)
                .ok_or("模板里有没闭合的 {%")?;
            let body = input[next + 2..end].trim();
            let space = body.find(char::is_whitespace);
            let tag = match space {
                Some(p) => Token::Tag(body[..p].to_string(), body[p..].trim().to_string()),
                None => Token::Tag(body.to_string(), String::new()),
            };
            out.push(tag);
            i = end + 2;
        } else {
            let end = input[next + 2..].find("#}").map(|p| next + 2 + p)
                .ok_or("模板里有没闭合的 {#")?;
            i = end + 2;
        }
    }
    if !text.is_empty() {
        out.push(Token::Text(text));
    }
    Ok(out)
}

/// 模板语法分析器，按 token 位置顺序构建节点树。
struct Parser {
    tokens: Vec<Token>,
    pos: usize,
}

impl Parser {
    /// 解析节点直到遇到 stops 中的任一结束标签，返回（节点列表，命中的结束标签）。
    fn parse_until(&mut self, stops: &[&str]) -> Result<(Vec<Node>, Option<String>), String> {
        let mut out = Vec::new();
        while self.pos < self.tokens.len() {
            let token = self.tokens[self.pos].clone();
            match token {
                Token::Text(t) => { out.push(Node::Text(t)); self.pos += 1; }
                Token::Var(p) => { out.push(Node::Var(p)); self.pos += 1; }
                Token::Tag(name, arg) => {
                    if stops.contains(&name.as_str()) {
                        return Ok((out, Some(name)));
                    }
                    match name.as_str() {
                        "if" => { self.pos += 1; out.push(self.parse_if(&arg)?); }
                        "for" => { self.pos += 1; out.push(self.parse_for(&arg)?); }
                        "include" => {
                            self.pos += 1;
                            out.push(Node::Include(unquote(&arg)));
                        }
                        other => return Err(format!("未知模板标签：{other}")),
                    }
                }
            }
        }
        Ok((out, None))
    }

    /// 解析全部 token 为节点列表（无结束标签）。
    fn parse_all(&mut self) -> Result<Vec<Node>, String> {
        self.parse_until(&[]).map(|(nodes, _)| nodes)
    }

    /// 解析 if/else/endif 块为条件节点。
    fn parse_if(&mut self, cond: &str) -> Result<Node, String> {
        let (then_nodes, stop) = self.parse_until(&["else", "endif"])?;
        let mut otherwise = Vec::new();
        let mut terminator = stop;
        if terminator.as_deref() == Some("else") {
            self.pos += 1;
            let (else_nodes, stop2) = self.parse_until(&["endif"])?;
            otherwise = else_nodes;
            terminator = stop2;
        }
        if terminator.as_deref() != Some("endif") {
            return Err("if 没有对应的 endif".into());
        }
        self.pos += 1;
        Ok(Node::If { cond: cond.to_string(), then: then_nodes, otherwise })
    }

    /// 解析 for/endfor 块为循环节点，`arg` 形如 "item in list"。
    fn parse_for(&mut self, arg: &str) -> Result<Node, String> {
        let parts: Vec<&str> = arg.splitn(2, " in ").collect();
        if parts.len() != 2 {
            return Err(format!("for 语法应为：for item in list（当前：{arg}）"));
        }
        let item = parts[0].trim().to_string();
        let list = parts[1].trim().to_string();
        let (body, stop) = self.parse_until(&["endfor"])?;
        if stop.as_deref() != Some("endfor") {
            return Err("for 没有对应的 endfor".into());
        }
        self.pos += 1;
        Ok(Node::For { item, list, body })
    }
}

/// 去掉字符串首尾的引号与空白。
fn unquote(value: &str) -> String {
    value.trim().trim_start_matches(['"', '\'']).trim_end_matches(['"', '\'']).to_string()
}

/// 在 model 与 locals（循环变量作用域）里按点路径查值。
/// 第一级先查 locals（循环变量），再查 model；后续级在当前值上继续下钻。
fn lookup_scoped<'a>(model: &'a Value, locals: &'a serde_json::Map<String, Value>, path: &str) -> Option<&'a Value> {
    let mut parts = path.split('.');
    let first = parts.next()?;
    let mut current = locals.get(first).or_else(|| model.get(first))?;
    for part in parts {
        current = current.get(part)?;
    }
    Some(current)
}

/// 按模板真值规则判断 Value：非 null/false/0/空串/空集合为真。
fn truthy(value: Option<&Value>) -> bool {
    match value {
        None | Some(Value::Null) => false,
        Some(Value::Bool(b)) => *b,
        Some(Value::String(s)) => !s.trim().is_empty(),
        Some(Value::Number(n)) => n.as_f64().map(|v| v != 0.0).unwrap_or(false),
        Some(Value::Array(a)) => !a.is_empty(),
        Some(Value::Object(o)) => !o.is_empty(),
    }
}

/// 把 Value 转成模板输出文本；数组/对象防御性输出空串。
fn as_text(value: Option<&Value>) -> String {
    match value {
        None | Some(Value::Null) => String::new(),
        Some(Value::String(s)) => s.clone(),
        Some(Value::Bool(b)) => b.to_string(),
        Some(Value::Number(n)) => n.to_string(),
        // 数组/对象不该直接出现在 {{ }} 里，防御性输出空串，避免把 JSON 结构吐给模型。
        Some(Value::Array(_)) | Some(Value::Object(_)) => String::new(),
    }
}

/// 递归渲染节点列表到 `out`；`depth` 用于限制 include 嵌套层数（最多 8 层）。
fn render_nodes(
    nodes: &[Node],
    model: &Value,
    locals: &serde_json::Map<String, Value>,
    out: &mut String,
    depth: usize,
) -> Result<(), String> {
    if depth > 8 {
        return Err("模板 include 层数过深".into());
    }
    for node in nodes {
        match node {
            Node::Text(t) => out.push_str(t),
            Node::Var(path) => {
                let value = lookup_scoped(model, locals, path);
                out.push_str(&as_text(value));
            }
            Node::If { cond, then, otherwise } => {
                let value = lookup_scoped(model, locals, cond);
                let branch = if truthy(value) { then } else { otherwise };
                render_nodes(branch, model, locals, out, depth)?;
            }
            Node::For { item, list: list_path, body } => {
                let value = lookup_scoped(model, locals, list_path);
                let list = match value { Some(Value::Array(a)) => a.as_slice(), _ => &[] };
                for (index, entry) in list.iter().enumerate() {
                    let mut scope = locals.clone();
                    scope.insert(item.clone(), entry.clone());
                    scope.insert("loop_index".into(), Value::from(index as u64));
                    scope.insert("loop_first".into(), Value::Bool(index == 0));
                    scope.insert("loop_last".into(), Value::Bool(index + 1 == list.len()));
                    scope.insert("loop_count".into(), Value::from(list.len() as u64));
                    render_nodes(body, model, &scope, out, depth)?;
                }
            }
            Node::Include(name) => {
                let nodes = parse(name)?;
                render_nodes(&nodes, model, locals, out, depth + 1)?;
            }
        }
    }
    Ok(())
}

/// 解析一个模板（含其 include 链）为节点。include 的内容在渲染阶段按名字解析。
fn parse(name: &str) -> Result<Vec<Node>, String> {
    let tokens = tokenize(source(name))?;
    Parser { tokens, pos: 0 }.parse_all()
}

/// 渲染一个模板；model 用 serde_json::Value 对象承载（等价于 Kotlin 的 Map<String, Any?>）。
/// `name` 为模板名，`model` 为变量对象；返回渲染文本，失败时打印错误并返回空串。
pub fn render(name: &str, model: &Value) -> String {
    let mut out = String::new();
    match parse(name).and_then(|nodes| render_nodes(&nodes, model, &serde_json::Map::new(), &mut out, 0)) {
        Ok(()) => out,
        Err(e) => {
            eprintln!("[template] 渲染 {name} 失败：{e}");
            String::new()
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;

    /// 验证变量替换与空值处理。
    #[test]
    fn variable_and_if() {
        let out = render("nickname", &json!({"nickname": "小雪"}));
        assert!(out.contains("小雪"));
        // 模板本身无 if，判空在调用方（assembler::volatile_context）完成，与手机端一致。
        assert!(!render("nickname", &json!({})).contains("{{"));
    }

    /// 验证 include 链完整展开且与手机端一致。
    #[test]
    fn include_chain_matches_phone() {
        // system_single 里 include 了 custom_traits / rules_expression / rules_json 等，
        // 保证 include 链能完整展开、不漏段。
        let out = render("system_single", &json!({
            "companion": {"name": "小雪"},
            "relation_stable": "【关系档案】",
            "styles": "温柔",
            "json": true,
            "tool_catalog": "",
        }));
        assert!(out.starts_with("你是「小雪」"));
        assert!(out.contains("表达规范"));
        assert!(out.contains("输出格式（必须是合法 json）"));
        assert!(!out.contains("{{"));
    }

    /// 验证关系指令模板渲染出可选关系类型、理由要求，且不含 delta。
    #[test]
    fn volatile_relation_directive() {
        let out = render("relation_directive", &json!({
            "locked": false, "allowKind": true, "kinds": "LOVER、FRIEND",
        }));
        assert!(out.contains("LOVER"));
        assert!(out.contains("reason"));
        assert!(!out.contains("delta"));
    }

    /// 验证 for 循环渲染多天天气。
    #[test]
    fn for_loop_weather_days() {
        let out = render("weather_block", &json!({
            "city": "北京", "fetchedAt": "10:00", "source": "测试", "nowLine": "晴 20 度",
            "days": [{"label": "明天", "parts": "多云"}, {"label": "后天", "parts": "小雨"}],
        }));
        assert!(out.contains("明天：多云"));
        assert!(out.contains("后天：小雨"));
    }

    // ---- 军师模板与角色级开关条件渲染 ----

    /// 验证军师稳定区走独立边界/JSON 契约，不 include 陪伴角色的 rules_json。
    #[test]
    fn advisor_system_uses_own_contract() {
        let out = render("system_advisor", &json!({
            "companion": {"name": "阿策"},
            "advisor": true,
            "advisorScene": "回老板",
            "advisorTone": "稳妥",
            "json": true,
            "moodEnabled": false,
            "relationEnabled": false,
        }));
        assert!(out.starts_with("你是「阿策」，用户的私人沟通策略顾问（军师）"));
        assert!(out.contains("当前场景：回老板。"));
        assert!(out.contains("建议语气：稳妥。"));
        assert!(out.contains("只提供沟通策略与措辞建议"));
        assert!(out.contains("不要输出 relation / mood / silent 字段"));
        assert!(!out.contains("只放要说的话"));
        assert!(!out.contains("{{"));
    }

    /// 验证角色级开关关闭时，rules_json 与 volatile_single 的条件段整块略过。
    #[test]
    fn persona_switches_gate_json_and_volatile_sections() {
        let off = render("rules_json", &json!({"moodEnabled": false, "relationEnabled": false}));
        assert!(!off.contains("\"relation\""));
        assert!(!off.contains("\"mood\""));
        assert!(!off.contains("- relation 可选"));
        assert!(!off.contains("- mood 可选"));
        let on = render("rules_json", &json!({"moodEnabled": true, "relationEnabled": true}));
        assert!(on.contains("\"relation\": null"));
        assert!(on.contains("\"mood\": null"));

        let volatile = render("volatile_single", &json!({
            "advisor_profile": "\n我的背景资料（分析回复时作为事实依据，不要逐字照搬进建议）：\n简历要点",
            "moodEnabled": false, "relationEnabled": false,
        }));
        assert!(volatile.contains("简历要点"));
        assert!(!volatile.contains("【你此刻的状态与分寸】"));
    }
}
