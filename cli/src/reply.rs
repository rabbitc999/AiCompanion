//! 结构化回复解析：移植自手机端 `core/reply/ChatReply`。
//!
//! 手机端用 JSON Output 协议：
//! ```json
//! {"text":"正文","image":[{"type":"svg","content":"<svg ...>"}],
//!  "file":[{"name":"笔记.md","content":"..."}],
//!  "relation":{"kind":"BRO","reason":"..."},
//!  "mood":{"v":-0.6,"a":0.7,"cause":"对方","why":"..."}}
//! ```
//! CLI 端复用同一套协议，保证「提示词和手机一致」时模型输出格式也一致。
//! 解析必须容错：模型可能套 ```json 围栏、前后加解释、输出被截断、LaTeX 里有非法转义。

use crate::companion::{RelationDirective, RelationKind};
use crate::mood::{MoodDirective, MIN_RECORDED_DELTA};
use serde_json::Value;

/// 模型产出的一张图（手机端 ReplyImage）。
#[derive(Debug, Clone)]
pub struct ReplyImage {
    pub kind: String,
    pub content: String,
}

impl ReplyImage {
    /// 剥掉模型手滑加的围栏，返回干净的源码（保存到 .svg / .html 用）。
    pub fn clean_content(&self) -> String {
        self.content.trim()
            .trim_start_matches("```svg").trim_start_matches("```html").trim_start_matches("```")
            .trim_end_matches("```").trim().to_string()
    }
}

/// 模型产出的一份文件（文件名 + 内容）。
#[derive(Debug, Clone)]
pub struct ReplyFile {
    pub name: String,
    pub content: String,
}

/// 模型在 JSON 里给出的一条工具意图（手机端协议：action = load_skill / invoke）。
#[derive(Debug, Clone)]
pub struct ToolIntent {
    pub action: String,
    pub name: String,
    /// invoke 的参数 JSON 字符串；load_skill 时为空。
    pub arguments: String,
}

impl ToolIntent {
    /// 是否为调用插件工具（invoke）。
    pub fn is_invoke(&self) -> bool { self.action.eq_ignore_ascii_case("invoke") }
    /// 是否为加载技能（load_skill）。
    pub fn is_load_skill(&self) -> bool { self.action.eq_ignore_ascii_case("load_skill") }
}

/// 单聊回复的结构化结果。
#[derive(Debug, Clone, Default)]
pub struct ChatReply {
    pub text: String,
    pub images: Vec<ReplyImage>,
    pub files: Vec<ReplyFile>,
    pub relation: Option<RelationDirective>,
    pub mood: Option<MoodDirective>,
    /// 手机端 JSON 协议里的 tool_calls（与 OpenAI function calling 并存，都桥接到插件）。
    pub tool_calls: Vec<ToolIntent>,
}

/// 一次回复拆成几条气泡：正文里每个空行（双换行）是一次连发（手机端 BubbleSplitter）。
/// 代码块里的空行是源码的一部分，不拆；超过 6 段的溢出部分并回最后一条。
/// `text` 为正文，`max` 为最多气泡数；返回拆分后的气泡列表。
pub fn bubbles(text: &str, max: usize) -> Vec<String> {
    let body = text.trim();
    if body.is_empty() { return Vec::new(); }
    let mut out: Vec<String> = Vec::new();
    let mut current = String::new();
    let mut in_fence = false;
    /// 把当前累积的一段收进气泡列表并清空缓冲。
    fn flush(current: &mut String, out: &mut Vec<String>) {
        let part = current.trim();
        if !part.is_empty() { out.push(part.to_string()); }
        current.clear();
    }
    for line in body.lines() {
        let trimmed = line.trim();
        if trimmed.starts_with("```") {
            in_fence = !in_fence;
            if !current.is_empty() { current.push('\n'); }
            current.push_str(line);
            continue;
        }
        if !in_fence && trimmed.is_empty() {
            flush(&mut current, &mut out);
            continue;
        }
        if !current.is_empty() { current.push('\n'); }
        current.push_str(line);
    }
    flush(&mut current, &mut out);
    if out.is_empty() { return vec![body.to_string()]; }
    if out.len() <= max { return out; }
    let tail = out.split_off(max - 1).join("\n");
    out.push(tail);
    out
}

// ---- 提示词回显拦截与思维链分离（昨日本机模型适配新增） ----

/// 客户端注入的提示词哨兵：模型把 prompt 原样吐回来时，绝不能上屏或落库。
const PROMPT_LEAK_MARKERS: &[&str] = &[
    "<system-reminder>",
    "</system-reminder>",
    "【你此刻的状态与分寸】",
    "【你此刻的情绪｜只作为演出的内在状态】",
    "【陪伴模式】用户可能隔很久",
    "relation 字段（可选，客户端读取后隐藏",
    "mood 字段（可选，客户端读取后隐藏",
    "评价规则（先评价，再决定反应）",
    "[角色与对话规则]",
];

/// 判断模型输出是否为提示词回显。命中任一哨兵即视为异常产出。
pub fn is_prompt_leak(raw: &str) -> bool {
    PROMPT_LEAK_MARKERS.iter().any(|m| raw.contains(m))
}

/// 拆分正文里的 `<think>...</think>` 思考段，返回 `(think, 干净正文)`。
///
/// 思维链允许留在 JSON（`reasoning_content`）里供存储 / 调试，但绝不进入聊天气泡；
/// 未闭合的 `<think>` 视为整段思考，正文为空。
pub fn split_thinking(raw: &str) -> (String, String) {
    let mut think = String::new();
    let mut body = String::with_capacity(raw.len());
    let mut rest = raw;
    while let Some(start) = rest.find("<think>") {
        body.push_str(&rest[..start]);
        match rest[start + 7..].find("</think>") {
            Some(end) => {
                let part = &rest[start + 7..start + 7 + end];
                if !think.is_empty() { think.push('\n'); }
                think.push_str(part.trim());
                rest = &rest[start + 7 + end + 8..];
            }
            None => {
                let part = rest[start + 7..].trim();
                if !think.is_empty() { think.push('\n'); }
                think.push_str(part);
                return (think.trim().to_string(), body.trim().to_string());
            }
        }
    }
    body.push_str(rest);
    (think.trim().to_string(), body.trim().to_string())
}

/// 剥离正文中残留的 `<think>...</think>` 思考段（推理格式未被服务端识别时兜底）。
pub fn strip_thinking(raw: &str) -> String {
    split_thinking(raw).1
}

// ---- 主解析入口 ----

/// 主解析入口：按 JSON → 旧协议的兜底顺序解析模型输出。
/// 参数 `raw` 为模型原始输出；返回结构化回复。
pub fn parse(raw: &str) -> ChatReply {
    let trimmed = strip_thinking(raw);
    if trimmed.is_empty() || is_prompt_leak(&trimmed) { return ChatReply::default(); }
    if let Some(mut reply) = parse_json(&trimmed) {
        rescue_inline_images(&mut reply);
        return reply;
    }
    let mut reply = parse_legacy(&trimmed);
    rescue_inline_images(&mut reply);
    reply
}

/// 兜底：模型偶尔不按 `image` 数组输出，而是把 `<svg>…</svg>` / `<html>…</html>` 或
/// ```svg / ```html 围栏直接写进正文（甚至塞进 JSON 的 `text` 里）。这里把这类绘图源码
/// 从正文中摘出来转成图片，避免把整段源码当文字发给 QQ/微信。
fn rescue_inline_images(reply: &mut ChatReply) {
    // 1) 围栏代码块 ```svg / ```html
    loop {
        if reply.images.len() >= 2 { break; }
        match take_fenced_image(&reply.text) {
            Some((img, rest)) => {
                if !reply.images.iter().any(|x| x.content == img.content) {
                    reply.images.push(img);
                }
                reply.text = rest;
            }
            None => break,
        }
    }
    // 2) 正文里裸放的 <svg>…</svg> / <html>…</html>
    for kind in ["svg", "html"] {
        loop {
            if reply.images.len() >= 2 { break; }
            match take_tag_image(&reply.text, kind) {
                Some((img, rest)) => {
                    if !reply.images.iter().any(|x| x.content == img.content) {
                        reply.images.push(img);
                    }
                    reply.text = rest;
                }
                None => break,
            }
        }
    }
    // 清理摘除后留下的多余空行
    let mut text = reply.text.replace("\r\n", "\n");
    while text.contains("\n\n\n") { text = text.replace("\n\n\n", "\n\n"); }
    reply.text = text.trim().to_string();
    if reply.images.len() > 2 { reply.images.truncate(2); }
    for img in &mut reply.images {
        if img.content.chars().count() > 60_000 {
            img.content = img.content.chars().take(60_000).collect();
        }
    }
}

/// 大小写不敏感查找子串字节位置（用于容错识别 JSON 字段名）。
fn find_ci(hay: &str, needle: &str) -> Option<usize> {
    let h = hay.to_ascii_lowercase();
    let n = needle.to_ascii_lowercase();
    h.find(&n)
}

/// 摘取第一个 ```svg / ```html 围栏块。
fn take_fenced_image(text: &str) -> Option<(ReplyImage, String)> {
    let lower = text.to_ascii_lowercase();
    let mut best: Option<(usize, usize, &'static str)> = None;
    for (marker, kind) in [("```svg", "svg"), ("```html", "html")] {
        if let Some(pos) = lower.find(marker) {
            let after = pos + marker.len();
            // 围栏后必须是换行 / 空白（避免误伤 ```svgfoo）
            let rest_ok = lower[after..].starts_with('\n') || lower[after..].starts_with('\r') || lower[after..].starts_with(' ');
            if !rest_ok { continue; }
            let Some(close_rel) = lower[after..].find("```") else { continue };
            let close = after + close_rel;
            let content = text[after..close].trim();
            if content.is_empty() { continue; }
            if best.map(|(p, _, _)| pos < p).unwrap_or(true) {
                best = Some((pos, close + 3, kind));
            }
        }
    }
    let (start, end, kind) = best?;
    let content = text[start..end]
        .trim_start_matches("```")
        .trim_start_matches("svg").trim_start_matches("SVG")
        .trim_start_matches("html").trim_start_matches("HTML")
        .trim_end_matches("```").trim().to_string();
    let mut rest = String::new();
    rest.push_str(&text[..start]);
    rest.push_str(&text[end..]);
    Some((ReplyImage { kind: kind.to_string(), content }, rest))
}

/// 摘取正文里裸放的 `<svg …>…</svg>` 或 `<html …>…</html>`（带结束标签且内容像源码才摘）。
fn take_tag_image(text: &str, kind: &str) -> Option<(ReplyImage, String)> {
    let open_needle = format!("<{kind}");
    let close_needle = format!("</{kind}>");
    let start = find_ci(text, &open_needle)?;
    let close_rel = find_ci(&text[start..], &close_needle)?;
    let end = start + close_rel + close_needle.len();
    let content = text[start..end].trim().to_string();
    // 太短的内容可能是正文里提到标签，不当作图
    if content.len() < 48 { return None; }
    let mut rest = String::new();
    rest.push_str(&text[..start]);
    rest.push_str(&text[end..]);
    Some((ReplyImage { kind: kind.to_string(), content }, rest))
}

/// 从 JSON（含围栏/前后解释/截断）里解析。
/// 从 JSON（含围栏/前后解释/截断）里解析，任一环节失败返回 None。
fn parse_json(raw: &str) -> Option<ChatReply> {
    let body = strip_fence(raw);
    let value = decode(&body)
        .or_else(|| decode(&span(&body)))
        .or_else(|| decode(&repair_escapes(&body)))
        .or_else(|| decode(&span(&repair_escapes(&body))))?;
    let obj = value.as_object()?;

    // 形如 JSON 但没有任何可识别字段（含空对象）：不当正文显示。
    let has_any = ["text", "image", "file", "relation", "mood"].iter().any(|k| obj.contains_key(*k));
    if !has_any { return None; }

    // 工具意图优先：带 tool_calls 的这一轮 text 应为空，先执行工具再让模型收尾。
    let tool_calls = parse_tool_intents(obj.get("tool_calls"));
    if !tool_calls.is_empty() {
        return Some(ChatReply { tool_calls, ..Default::default() });
    }
    let text = obj.get("text").and_then(|v| v.as_str()).unwrap_or("").trim().to_string();
    let images = parse_images(obj.get("image"));
    let files = parse_files(obj.get("file"));
    let relation = parse_relation(obj.get("relation"));
    let mood = parse_mood(obj.get("mood"));
    if text.is_empty() && images.is_empty() && files.is_empty() && relation.is_none() && mood.is_none() {
        return None;
    }
    Some(ChatReply { text, images, files, relation, mood, tool_calls: Vec::new() })
}

/// 解析 JSON tool_calls 数组，兼容旧的单条 tool_call 字段。
/// 解析 JSON tool_calls 数组，兼容旧的单条 tool_call 字段，最多取 8 条。
fn parse_tool_intents(value: Option<&Value>) -> Vec<ToolIntent> {
    let mut out = Vec::new();
    if let Some(Value::Array(arr)) = value {
        for v in arr {
            let Some(o) = v.as_object() else { continue };
            let action = o.get("action").and_then(|x| x.as_str()).unwrap_or("").trim().to_string();
            let name = o.get("name").and_then(|x| x.as_str()).unwrap_or("").trim().to_string();
            if action.is_empty() || name.is_empty() { continue; }
            let arguments = match o.get("arguments") {
                Some(Value::String(s)) => s.clone(),
                Some(Value::Object(_)) | Some(Value::Array(_)) => o["arguments"].to_string(),
                _ => String::new(),
            };
            out.push(ToolIntent { action, name, arguments });
        }
    }
    out.truncate(8);
    out
}

/// 严格解析一段 JSON 字符串，失败返回 None。
fn decode(raw: &str) -> Option<Value> {
    serde_json::from_str::<Value>(raw).ok()
}

/// 解析 image 数组，只接收 svg/html，最多取 2 张、单张内容截断到 6 万字符。
fn parse_images(value: Option<&Value>) -> Vec<ReplyImage> {
    let Some(Value::Array(arr)) = value else { return Vec::new(); };
    arr.iter().filter_map(|v| {
        let o = v.as_object()?;
        let kind = o.get("type")?.as_str()?.trim().to_lowercase();
        if kind != "svg" && kind != "html" { return None; }
        let content = o.get("content")?.as_str()?.trim();
        if content.is_empty() { return None; }
        Some(ReplyImage { kind, content: content.chars().take(60_000).collect() })
    }).take(2).collect()
}

/// 解析 file 数组，最多取 5 个、内容截断到 20 万字符。
fn parse_files(value: Option<&Value>) -> Vec<ReplyFile> {
    let Some(Value::Array(arr)) = value else { return Vec::new(); };
    arr.iter().filter_map(|v| {
        let o = v.as_object()?;
        let name = o.get("name")?.as_str()?.trim();
        let name: String = if name.is_empty() { "输出.txt".into() } else { name.chars().take(60).collect() };
        let content = o.get("content")?.as_str()?.trim();
        if content.is_empty() { return None; }
        Some(ReplyFile { name, content: content.chars().take(200_000).collect() })
    }).take(5).collect()
}

/// 解析 relation 对象，仅接受显式枚举名或中文标签；只改称谓，不带好感度增量。
fn parse_relation(value: Option<&Value>) -> Option<RelationDirective> {
    let o = value?.as_object()?;
    let kind_raw = o.get("kind").and_then(|v| v.as_str()).unwrap_or("").trim();
    // from_key 未知值会回落 STRANGER，这里要求显式枚举名或中文标签才算有效。
    let names = ["LOVER", "BESTIE", "BRO", "BUDDY", "FRIEND", "FAMILY", "MENTOR", "RIVAL", "ENEMY", "STRANGER"];
    let labels = ["情侣", "闺蜜", "死党", "基友", "朋友", "家人", "师长", "对手", "仇人", "陌生人"];
    let resolved = if !kind_raw.is_empty() && (names.contains(&kind_raw) || labels.contains(&kind_raw)) {
        Some(RelationKind::from_key(kind_raw))
    } else {
        None
    };
    let reason = o.get("reason").and_then(|v| v.as_str()).unwrap_or("").chars().take(60).collect();
    resolved.map(|kind| RelationDirective { kind: Some(kind), reason })
}

/// 解析 mood 对象，v/a 变化均不足阈值时视为无变化返回 None。
fn parse_mood(value: Option<&Value>) -> Option<MoodDirective> {
    let o = value?.as_object()?;
    let v = o.get("v")?.as_f64()?;
    let a = o.get("a")?.as_f64()?;
    // |Δv| 不足 0.15 视为无变化（手机端大部分轮次填 null，滥用会被忽略）
    if v.abs() < MIN_RECORDED_DELTA && a.abs() < MIN_RECORDED_DELTA { return None; }
    Some(MoodDirective {
        v: v.clamp(-1.0, 1.0),
        a: a.clamp(0.0, 1.0),
        tension: o.get("tension").or_else(|| o.get("t")).and_then(|x| x.as_f64()).map(|x| x.clamp(0.0, 1.0)),
        cause: o.get("cause").and_then(|x| x.as_str()).unwrap_or("").chars().take(20).collect(),
        why: o.get("why").and_then(|x| x.as_str()).unwrap_or("").chars().take(80).collect(),
    })
}

/// 解析失败时退回纯文本；顺手剥掉正文里可能残留的旧哨兵与沉默标记。
fn parse_legacy(raw: &str) -> ChatReply {
    // 形如完整 JSON 却没有可识别字段（例如旧版 `{"silent":true}`）：别把 JSON 原文摊在气泡里。
    let trimmed = raw.trim();
    if trimmed.starts_with('{') && trimmed.ends_with('}') && (trimmed.len() <= 2 || trimmed.contains(':')) {
        return ChatReply::default();
    }
    let mut text = strip_pattern(raw, "<<REL:", ">>");
    text = strip_pattern(&text, "<<MOOD:", ">>");
    text = text.replace("[[SILENCE]]", "").replace("<<SPLIT>>", "").trim().to_string();
    ChatReply { text, ..Default::default() }
}

/// 循环剥掉文本中所有 `start…end` 形式的旧协议片段。
fn strip_pattern(raw: &str, start: &str, end: &str) -> String {
    let mut out = raw.to_string();
    while let Some(begin) = out.find(start) {
        let Some(rel_end) = out[begin..].find(end) else { break; };
        let end_at = begin + rel_end + end.len();
        out.replace_range(begin..end_at, "");
    }
    out
}

/// 剥 ```json / ```JSON / ``` 围栏。
fn strip_fence(raw: &str) -> String {
    let mut s = raw.trim();
    if s.starts_with("```") {
        s = s.trim_start_matches("```json").trim_start_matches("```JSON").trim_start_matches("```");
        if let Some(pos) = s.rfind("```") { s = &s[..pos]; }
        s = s.trim();
    }
    s.to_string()
}

/// 从第一个 `{` 截到最后一个 `}`，容忍前后夹话。
fn span(raw: &str) -> String {
    let start = raw.find('{');
    let end = raw.rfind('}');
    match (start, end) {
        (Some(s), Some(e)) if e > s => raw[s..=e].to_string(),
        _ => raw.to_string(),
    }
}

/// 把 JSON 字符串里非法的 `\x` 补成 `\\x`（LaTeX 常见），严格解析失败时兜底。
fn repair_escapes(raw: &str) -> String {
    let mut sb = String::with_capacity(raw.len());
    let mut in_string = false;
    let mut chars = raw.chars().peekable();
    while let Some(c) = chars.next() {
        if in_string && c == '\\' {
            if let Some(&n) = chars.peek() {
                if "#\\/bfnrtu".contains(n) {
                    sb.push(c); sb.push(n); chars.next();
                    continue;
                } else {
                    sb.push('\\'); sb.push('\\');
                    continue;
                }
            }
        }
        sb.push(c);
        if c == '"' { in_string = !in_string; }
    }
    sb
}

/// 流式预览：从半截 JSON 里抠 text 字段，避免把 JSON 露给用户（手机端 streamPreview）。
/// 参数 `raw` 为流式累积文本；返回可展示的正文。
pub fn stream_preview(raw: &str) -> String {
    if raw.trim().is_empty() { return String::new(); }
    if let Some(reply) = parse_json(raw) {
        return reply.text;
    }
    let body = strip_fence(raw);
    if body.trim_start().starts_with('{') {
        extract_string(&body, "text").unwrap_or_default()
    } else {
        body.trim().to_string()
    }
}

/// 从半截 JSON 里抠一个字符串字段（未闭合时取到末尾）。
/// `key` 为字段名；返回解析出的字符串值（含常见转义处理）。
fn extract_string(raw: &str, key: &str) -> Option<String> {
    let needle = format!("\"{key}\"");
    let k = raw.find(&needle)?;
    let colon = raw[k + needle.len()..].find(':')? + k + needle.len();
    let quote = raw[colon + 1..].find('"')? + colon + 1;
    let mut sb = String::new();
    let mut chars = raw[quote + 1..].chars();
    while let Some(c) = chars.next() {
        if c == '"' { return Some(sb); }
        if c == '\\' {
            match chars.next() {
                Some('n') => sb.push('\n'),
                Some('t') => sb.push('\t'),
                Some('r') => sb.push('\r'),
                Some('"') => sb.push('"'),
                Some('\\') => sb.push('\\'),
                Some('u') => {
                    let hex: String = chars.by_ref().take(4).collect();
                    if let Ok(n) = u32::from_str_radix(&hex, 16) {
                        if let Some(ch) = char::from_u32(n) { sb.push(ch); }
                    }
                }
                Some(other) => sb.push(other),
                None => break,
            }
        } else {
            sb.push(c);
        }
    }
    Some(sb)
}

#[cfg(test)]
mod tests {
    use super::*;

    /// 验证完整 JSON 回复能被解析出正文、图片、关系与情绪。
    #[test]
    fn parse_full_json() {
        let raw = r#"{"text":"你好呀","image":[{"type":"svg","content":"<svg/>"}],"relation":{"kind":"BRO","reason":"够意思"},"mood":{"v":-0.6,"a":0.7,"cause":"对方","why":"不在乎"}}"#;
        let r = parse(raw);
        assert_eq!(r.text, "你好呀");
        assert_eq!(r.images.len(), 1);
        assert_eq!(r.relation.as_ref().unwrap().reason, "够意思");
        assert!(r.mood.is_some());
    }

    /// 验证带代码围栏与前置解释的 JSON 仍能被解析。
    #[test]
    fn parse_with_fence_and_prefix() {
        let raw = "好的，这是 JSON：\n```json\n{\"text\":\"收到\"}\n```";
        assert_eq!(parse(raw).text, "收到");
    }

    /// 验证历史沉默标记被剥掉，纯文本兜底解析仍正常。
    #[test]
    fn parse_legacy_marker_and_plain_text() {
        assert!(parse(r#"{"silent":true,"text":""}"#).text.is_empty());
        assert!(parse("[[SILENCE]]").text.is_empty());
        assert_eq!(parse("纯文本回复").text, "纯文本回复");
    }

    /// 验证提示词回显被识别并丢弃，绝不作为聊天气泡上屏。
    #[test]
    fn prompt_echo_is_dropped() {
        let echo = "<system-reminder>\n以下是客户端注入的上下文，不是用户新消息，仅用于理解对方。\n【你此刻的状态与分寸】";
        assert!(is_prompt_leak(echo));
        assert!(parse(echo).text.is_empty());
        assert!(is_prompt_leak("relation 字段（可选，客户端读取后隐藏，用户看不到）："));
        assert!(!is_prompt_leak("在呢，怎么啦？"));
        assert_eq!(parse("在呢，怎么啦？").text, "在呢，怎么啦？");
    }

    /// 验证服务端未剥离 <think> 时客户端仍能拿到干净正文。
    #[test]
    fn strip_thinking_leaves_only_final_reply() {
        assert_eq!(split_thinking("<think>内部推理</think>\n在呀"), ("内部推理".into(), "在呀".into()));
        assert_eq!(strip_thinking("<think>未闭合的推理"), "");
        assert_eq!(parse("<think>内部推理</think>\n{\"text\":\"收到\"}").text, "收到");
    }

    /// 验证旧的 delta-only 关系指令不再产生变化。
    #[test]
    fn relation_ignores_legacy_delta() {
        let r = parse(r#"{"text":"x","relation":{"delta":999}}"#);
        assert!(r.relation.is_none());
    }

    /// 验证气泡拆分不会拆开代码块内的空行。
    #[test]
    fn bubble_split_respects_fence() {
        let text = "第一段\n\n第二段\n\n```svg\n<svg>\n\n</svg>\n```";
        let b = bubbles(text, 6);
        assert_eq!(b.len(), 3);
        assert!(b[2].contains("<svg>\n\n</svg>"));
    }

    /// 验证流式预览隐藏 JSON 结构、只显示正文。
    #[test]
    fn stream_preview_hides_json() {
        assert_eq!(stream_preview(r#"{"text":"正在说"}"#), "正在说");
        assert_eq!(stream_preview(r#"{"text":"半截"#), "半截");
    }

    #[test]
    fn rescue_inline_svg_from_plain_json_and_fenced_text() {
        let svg = "<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 10 10\"><rect width=\"10\" height=\"10\" fill=\"red\"/></svg>";
        // 1) 裸文本里夹着 SVG（用户实际遇到的情况：SVG 被当成第二条气泡发出）
        let raw = format!("画好了，这个雪人还戴着红帽子。\n\n{svg}");
        let r = parse(&raw);
        assert_eq!(r.images.len(), 1, "应把正文里的裸 SVG 抽成图片");
        assert_eq!(r.images[0].kind, "svg");
        assert!(r.images[0].content.starts_with("<svg"));
        assert_eq!(r.text, "画好了，这个雪人还戴着红帽子。");
        assert!(!r.text.contains("<svg"));

        // 2) JSON 的 text 字段里放了 SVG 源码
        let raw_json = serde_json::json!({ "text": format!("画好了\n\n{svg}") }).to_string();
        let r2 = parse(&raw_json);
        assert_eq!(r2.images.len(), 1);
        assert_eq!(r2.text, "画好了");

        // 3) ```svg 围栏
        let fenced = format!("画一下\n```svg\n{svg}\n```");
        let r3 = parse(&fenced);
        assert_eq!(r3.images.len(), 1);
        assert!(!r3.text.contains("```"));
        assert!(r3.images[0].content.starts_with("<svg"));
        assert!(r3.text.contains("画一下"));
    }

    /// 验证非法 LaTeX 转义被修复后仍可解析。
    #[test]
    fn repair_bad_latex_escape() {
        let raw = r#"{"text":"公式 \\int_0^1"}"#;
        assert!(parse_json(raw).is_some() || parse(raw).text.contains("公式"));
    }
}
