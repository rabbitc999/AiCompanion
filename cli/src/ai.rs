//! OpenAI 兼容的 chat/completions 客户端。
//!
//! 只依赖标准协议字段（messages / tools / tool_calls / stream），
//! 因此 DeepSeek、OpenAI、通义、Ollama 等都能直接对接。
//! 流式用 SSE 解析 delta，工具调用走标准的 tool_calls 追加一轮。

use anyhow::{anyhow, Context, Result};
use futures::StreamExt;
use serde::{Deserialize, Serialize};
use std::time::Duration;

// ---------- 协议数据模型 ----------

/// 消息角色，序列化为小写以匹配 OpenAI 协议。
#[derive(Debug, Clone, Serialize, Deserialize, PartialEq)]
#[serde(rename_all = "lowercase")]
pub enum Role { System, User, Assistant, Tool }

/// 一条对话消息，字段与 OpenAI chat/completions 协议对齐。
#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct Message {
    pub role: Role,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub content: Option<String>,
    /// assistant 消息可能没有正文、只有工具调用。
    #[serde(skip_serializing_if = "Option::is_none")]
    pub tool_calls: Option<Vec<ToolCall>>,
    /// tool 消息要带对应的调用 id，服务端才知道对应哪次请求。
    #[serde(skip_serializing_if = "Option::is_none")]
    pub tool_call_id: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub name: Option<String>,
    /// 当前轮的多模态图片（`data:image/...;base64,...`）。
    /// 只在当轮请求里转成 `image_url` content parts；历史轮落库时保持为空（历史只留 `[图片]` 占位）。
    #[serde(default, skip_serializing_if = "Vec::is_empty")]
    pub images: Vec<String>,
    /// 用户发来的图片落盘路径（只用于消息记录展示 / 本地历史，不会发给模型）。
    #[serde(default, skip_serializing_if = "Vec::is_empty")]
    pub attachments: Vec<String>,
    /// 推理模型的思考正文（只用于识别「思考了但没产出正文」的空回复，绝不回传或落库）。
    #[serde(default, skip_serializing)]
    pub reasoning_content: Option<String>,
}

impl Message {
    /// 构造一条用户消息。参数 `text` 为用户输入正文。
    pub fn user(text: impl Into<String>) -> Self {
        Self { role: Role::User, content: Some(text.into()), tool_calls: None, tool_call_id: None, name: None, images: Vec::new(), attachments: Vec::new(), reasoning_content: None }
    }
    /// 构造一条带当前轮图片（data-url）的用户消息（仅用于当轮请求组装）。
    pub fn user_with_images(text: impl Into<String>, images: Vec<String>) -> Self {
        let mut m = Self::user(text);
        m.images = images;
        m
    }
    /// 构造一条系统消息，用于设定人格与规则。参数 `text` 为系统提示词。
    pub fn system(text: impl Into<String>) -> Self {
        Self { role: Role::System, content: Some(text.into()), tool_calls: None, tool_call_id: None, name: None, images: Vec::new(), attachments: Vec::new(), reasoning_content: None }
    }
    /// 构造一条助手消息。参数 `text` 为助手正文。
    pub fn assistant(text: impl Into<String>) -> Self {
        Self { role: Role::Assistant, content: Some(text.into()), tool_calls: None, tool_call_id: None, name: None, images: Vec::new(), attachments: Vec::new(), reasoning_content: None }
    }
    /// 构造一条工具结果消息，回传某次工具调用的输出。
    /// `call_id` 为对应 tool_call 的 id，`text` 为执行结果正文。
    pub fn tool(call_id: impl Into<String>, text: impl Into<String>) -> Self {
        Self { role: Role::Tool, content: Some(text.into()), tool_calls: None, tool_call_id: Some(call_id.into()), name: None, images: Vec::new(), attachments: Vec::new(), reasoning_content: None }
    }
    /// 正文（没有正文时为空串），便于展示与历史估算。
    pub fn text(&self) -> &str { self.content.as_deref().unwrap_or("") }
    /// 是否带有非空正文，用于判断消息是否只有工具调用。
    pub fn has_content(&self) -> bool { self.content.as_ref().map(|s| !s.is_empty()).unwrap_or(false) }
}

/// 模型发起的一次工具调用，含 id、类型和函数名/参数。
#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ToolCall {
    pub id: String,
    #[serde(rename = "type", default = "default_tool_type")]
    pub kind: String,
    pub function: FunctionCall,
}
/// serde 默认值：工具类型缺省为 "function"。
fn default_tool_type() -> String { "function".into() }

/// 工具调用的函数名与 JSON 字符串参数。
#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct FunctionCall {
    pub name: String,
    /// 模型给的参数，JSON 字符串（可能是非法 JSON，交给插件自己兜底）。
    pub arguments: String,
}

/// 给服务端的工具定义（function calling 协议）。
#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ToolDef {
    #[serde(rename = "type")]
    pub kind: String,
    pub function: FunctionDef,
}

/// 工具定义中的函数描述：名称、说明与参数 JSON Schema。
#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct FunctionDef {
    pub name: String,
    pub description: String,
    /// JSON Schema（parameters 对象）。
    pub parameters: serde_json::Value,
}

impl ToolDef {
    /// 构造一个 function 类型的工具定义。
    /// `name` 工具名，`description` 用途说明，`parameters` 为参数的 JSON Schema。
    pub fn new(name: impl Into<String>, description: impl Into<String>, parameters: serde_json::Value) -> Self {
        Self { kind: "function".into(), function: FunctionDef { name: name.into(), description: description.into(), parameters } }
    }
}

// ---------- 回复结果、本机策略与连续 user 合并（本机模型适配） ----------

/// 一次请求的结果：正文 + 工具调用 + 思考长度。
/// `reasoning` / `reasoning_chars` 只用于 JSON 存储与识别「推理模型思考了却没产出正文」，
/// 不参与提示词或聊天展示（无论远端还是本机模型）。
#[derive(Debug, Clone, Default)]
pub struct Reply {
    pub text: String,
    pub tool_calls: Vec<ToolCall>,
    pub finish_reason: Option<String>,
    pub reasoning: String,
    pub reasoning_chars: usize,
}

/// 本机模型下发到 OpenAI 兼容协议的策略，由 `local_llm::policy_for` 生成。
///
/// 云端服务商保持全默认（不注入任何本机专属字段），避免影响既有线上链路。
#[derive(Debug, Clone)]
pub struct LocalPolicy {
    /// 是否处于本机模型模式。
    pub enabled: bool,
    /// 是否允许 `response_format=json_object`（超小模型自动降级为文本容错）。
    pub allow_json_mode: bool,
    /// 是否允许暴露插件工具定义。
    pub allow_tools: bool,
    /// 是否把稳定区 system 消息并入首条用户消息（仅用于模板不支持 system 角色的模型）。
    pub fold_system_into_user: bool,
    /// 是否合并相邻 user 消息（DeepSeek-R1-Distill 等模板不插轮次分隔符，连续 user 会导致提示词回显）。
    pub merge_consecutive_user_messages: bool,
    /// 是否开启思考；关闭时通过 `chat_template_kwargs` 通知支持该变量的模板。
    pub thinking: bool,
    /// 推理 token 预算；0=关闭思考，-1=不限。
    pub reasoning_budget: i64,
}

impl Default for LocalPolicy {
    fn default() -> Self {
        Self {
            enabled: false, allow_json_mode: true, allow_tools: true,
            fold_system_into_user: false, merge_consecutive_user_messages: false,
            thinking: true, reasoning_budget: -1,
        }
    }
}

/// 把开头的 system 消息并入首条用户消息，供不使用 system prompt 的模型家族使用。
pub fn fold_system_into_user(messages: &[Message]) -> Vec<Message> {
    let mut systems = Vec::new();
    let mut rest = Vec::new();
    for m in messages {
        match m.role {
            Role::System => systems.push(m.text().to_string()),
            _ => rest.push(m.clone()),
        }
    }
    if systems.is_empty() { return messages.to_vec(); }
    let block = format!("[角色与对话规则]\n{}\n\n[本轮消息]\n", systems.join("\n\n"));
    if let Some(first_user) = rest.iter_mut().find(|m| m.role == Role::User) {
        let old = first_user.content.clone().unwrap_or_default();
        first_user.content = Some(format!("{block}{old}"));
    } else {
        rest.insert(0, Message::user(block));
    }
    rest
}

/// 合并相邻 user 消息为单条，避免提示词回显。
///
/// DeepSeek-R1-Distill-Qwen 的 GGUF chat template 对每条 user 直接输出
/// `<｜User｜>` + content、中间不插 `<｜end▁of▁sentence｜>`；动态快照、时间块、
/// 当前消息若拆成三条连续 user，模型会把 `<system-reminder>` 当成待续写的提示词，
/// 把整段规则原样吐回来（实测被拆成多条 QQ 气泡）。合并后每轮只有一条 user，
/// 与手机端 `DshContext.completeTurns` 的连续 user 合并口径一致。
pub fn merge_consecutive_user_messages(messages: &[Message]) -> Vec<Message> {
    let mut out: Vec<Message> = Vec::with_capacity(messages.len());
    for m in messages {
        if m.role == Role::User {
            if let Some(last) = out.last_mut() {
                if last.role == Role::User {
                    let prev = last.text().to_string();
                    let next = m.text();
                    last.content = Some(if prev.trim().is_empty() {
                        next.to_string()
                    } else if next.trim().is_empty() {
                        prev
                    } else {
                        format!("{prev}\n\n{next}")
                    });
                    last.images.extend(m.images.iter().cloned());
                    continue;
                }
            }
        }
        out.push(m.clone());
    }
    out
}

// ---------- 请求体 ----------

/// 发往 chat/completions 的请求体，按协议字段序列化。
/// `messages` 先转成 OpenAI 兼容 JSON：有 `images` 的消息转 `content` 分段数组（text + image_url），
/// 无图片的保持字符串 content；`attachments`（本地落盘路径）绝不发给模型。
#[derive(Serialize)]
struct ChatRequest<'a> {
    model: String,
    messages: Vec<serde_json::Value>,
    #[serde(skip_serializing_if = "Option::is_none")]
    tools: Option<&'a [ToolDef]>,
    /// 主聊天永远带 JSON 输出约束（对齐手机端；画图 / 工具 / 关系字段都靠它稳定成 JSON）。
    #[serde(skip_serializing_if = "Option::is_none")]
    response_format: Option<serde_json::Value>,
    temperature: f32,
    #[serde(skip_serializing_if = "Option::is_none")]
    max_tokens: Option<u32>,
    stream: bool,
    /// 本机思考模型的模板变量（如 Qwen3 的 `enable_thinking`）。
    #[serde(skip_serializing_if = "Option::is_none")]
    chat_template_kwargs: Option<serde_json::Value>,
    /// 本机推理预算（llama-server 支持时按请求下发）。
    #[serde(skip_serializing_if = "Option::is_none")]
    reasoning_budget: Option<i64>,
}

/// 把内部消息转成请求 JSON（有图 → 多模态 content parts）。
pub fn message_to_request_json(m: &Message) -> serde_json::Value {
    let role = match m.role {
        Role::System => "system",
        Role::User => "user",
        Role::Assistant => "assistant",
        Role::Tool => "tool",
    };
    if m.images.is_empty() {
        let mut obj = serde_json::Map::new();
        obj.insert("role".into(), serde_json::json!(role));
        if let Some(c) = &m.content { obj.insert("content".into(), serde_json::json!(c)); }
        if let Some(tc) = &m.tool_calls {
            if let Ok(v) = serde_json::to_value(tc) { obj.insert("tool_calls".into(), v); }
        }
        if let Some(id) = &m.tool_call_id { obj.insert("tool_call_id".into(), serde_json::json!(id)); }
        if let Some(n) = &m.name { obj.insert("name".into(), serde_json::json!(n)); }
        return serde_json::Value::Object(obj);
    }
    let mut parts: Vec<serde_json::Value> = Vec::new();
    if let Some(c) = m.content.as_ref().filter(|c| !c.is_empty()) {
        parts.push(serde_json::json!({ "type": "text", "text": c }));
    }
    for url in &m.images {
        parts.push(serde_json::json!({ "type": "image_url", "image_url": { "url": url } }));
    }
    serde_json::json!({ "role": role, "content": parts })
}

/// 响应体：只取 choices，其余字段忽略。
#[derive(Deserialize)]
struct ChatResponse {
    choices: Vec<Choice>,
}
/// 单个候选结果，含消息与结束原因。
#[derive(Deserialize)]
struct Choice {
    message: Option<Message>,
    finish_reason: Option<String>,
}

// ---------- 客户端 ----------

/// OpenAI 兼容的异步 AI 客户端，持有 HTTP 连接与可热切换的模型配置。
pub struct AiClient {
    http: reqwest::Client,
    base_url: String,
    api_key: String,
    /// 用 RwLock 是为了 /model 命令能在持有 &AiClient（engine 借着它）时切换模型，
    /// 不必重建整个 engine 和运行中的会话。
    model: std::sync::RwLock<String>,
    temperature: f32,
    max_tokens: u32,
    stream: bool,
    /// 在 `response_format=json_object` 下空产出过的模型名集合。
    /// 推理模型（如 deepseek-flash）常把 token 全花在 reasoning_content 上、正文只回空白，
    /// 每轮都重试会白等一两倍时间；命中一次就在本进程内对该模型关闭 JSON 模式。
    json_mode_blocked: std::sync::RwLock<std::collections::HashSet<String>>,
    /// 本机模型策略（云端模式下为默认值，不注入任何本机字段）。
    local: std::sync::RwLock<LocalPolicy>,
    /// 本机回环端点允许空 api_key（llama-server 默认无需鉴权）。
    allow_empty_key: bool,
}

impl AiClient {
    /// 由 API 配置构造客户端，超时至少 1 秒并对 temperature 做区间约束。
    /// 失败原因：HTTP 客户端构建失败。
    pub fn new(cfg: &crate::config::ApiConfig) -> Result<Self> {
        let timeout = Duration::from_secs(cfg.timeout_secs.max(1));
        let base_url = cfg.base_url.trim_end_matches('/').trim_end_matches("/chat/completions").to_string();
        let allow_empty_key = is_loopback_url(&base_url);
        Ok(Self {
            http: reqwest::Client::builder().timeout(timeout).build()?,
            base_url,
            api_key: cfg.api_key.clone(),
            model: std::sync::RwLock::new(cfg.model.clone()),
            temperature: cfg.temperature.clamp(0.0, 2.0),
            max_tokens: cfg.max_tokens,
            stream: cfg.stream,
            json_mode_blocked: std::sync::RwLock::new(std::collections::HashSet::new()),
            local: std::sync::RwLock::new(LocalPolicy::default()),
            allow_empty_key,
        })
    }

    /// 下发本机模型策略（由 `/local use` 或启动时的 `[local]` 配置调用）。
    pub fn set_local_policy(&self, policy: LocalPolicy) {
        if let Ok(mut p) = self.local.write() { *p = policy; }
    }

    /// 读取当前本机策略的快照。
    pub fn local_policy(&self) -> LocalPolicy {
        self.local.read().map(|p| p.clone()).unwrap_or_default()
    }

    /// 读取当前模型名；锁被占用时返回空串。
    pub fn model(&self) -> String {
        self.model.read().map(|m| m.clone()).unwrap_or_default()
    }
    /// 热切换模型名（运行中会话无需重建 engine）。参数 `model` 为新模型名。
    pub fn set_model(&self, model: impl Into<String>) {
        if let Ok(mut m) = self.model.write() { *m = model.into(); }
    }

    /// 发一次 chat 请求。`on_delta` 在流式模式下每收到一段文本就回调一次，
    /// 让调用方边生成边打印；非流式下一次性回调完整正文。
    pub async fn chat<F>(
        &self,
        messages: &[Message],
        tools: &[ToolDef],
        mut on_delta: F,
    ) -> Result<Reply>
    where
        F: FnMut(&str),
    {
        self.chat_inner(messages, tools, &mut on_delta, None).await
    }

    /// 带取消令牌的 chat：`/stop`、本地 API abort、QQ idle 回收都走这里。
    /// 取消时返回 [`CancelledError`]，流式失败**不再**回退非流式。
    pub async fn chat_cancellable<F>(
        &self,
        messages: &[Message],
        tools: &[ToolDef],
        mut on_delta: F,
        cancel: &crate::cancel::CancelToken,
    ) -> Result<Reply>
    where
        F: FnMut(&str),
    {
        self.chat_inner(messages, tools, &mut on_delta, Some(cancel)).await
    }

    /// 内部统一实现：`cancel` 为 `None` 时与旧行为一致。
    async fn chat_inner<F>(
        &self,
        messages: &[Message],
        tools: &[ToolDef],
        on_delta: &mut F,
        cancel: Option<&crate::cancel::CancelToken>,
    ) -> Result<Reply>
    where
        F: FnMut(&str),
    {
        if self.api_key.trim().is_empty() && !self.allow_empty_key {
            return Err(anyhow!("未配置 API Key：在 config.toml 里填 api.api_key，或设 AI_REPLY_API_KEY"));
        }
        if let Some(c) = cancel {
            if c.is_cancelled() { return Err(crate::cancel::CancelledError.into()); }
        }
        let policy = self.local_policy();
        // 稳定区并入首条用户消息（仅模板不支持 system 角色时）；
        // 本机链路统一合并相邻 user 消息，避免 R1-Distill 模板把连续 user 拼成一段待续写提示词。
        let prepared;
        let merged;
        let messages: &[Message] = if policy.fold_system_into_user {
            prepared = fold_system_into_user(messages);
            if policy.merge_consecutive_user_messages {
                merged = merge_consecutive_user_messages(&prepared);
                &merged
            } else {
                &prepared
            }
        } else if policy.merge_consecutive_user_messages {
            merged = merge_consecutive_user_messages(messages);
            &merged
        } else {
            messages
        };
        let json_mode = policy.allow_json_mode
            && std::env::var("AI_REPLY_NO_JSON_MODE").map(|v| v != "1").unwrap_or(true)
            && std::env::var("AI_REPLY_JSON_MODE").map(|v| v != "0").unwrap_or(true)
            && self.json_mode_allowed();
        let mut result = match self.round_once(messages, tools, on_delta, cancel, json_mode).await {
            Ok(reply) => Ok(reply),
            // 当前模型不支持图片输入（400 image/vision 相关）：去掉图片重试一次，
            // 并在用户文字后补一句说明，让模型知道「对方发了图但这边看不到」，而不是整轮报错。
            Err(e) if messages.iter().any(|m| !m.images.is_empty()) && e.to_string().contains("400") => {
                eprintln!("[warn] 带图请求被拒，回退纯文本重试：{e}");
                let stripped: Vec<Message> = messages.iter().map(strip_images_from_message).collect();
                on_delta("");
                self.round_once(&stripped, tools, on_delta, cancel, json_mode).await
            }
            Err(e) => Err(e),
        };
        // 服务商不支持 response_format：去掉该字段重试一次
        if json_mode && matches!(&result, Err(e) if is_json_mode_error(e)) {
            if let Err(e) = &result {
                eprintln!("[warn] 服务商拒绝 response_format，关闭 JSON 模式重试：{e}");
            }
            on_delta("");
            result = self.finish_with_empty_fallback(messages, tools, on_delta, cancel, false, false).await;
            return result;
        }
        // 推理模型在 JSON 模式下「思考很久 + 正文只有空白」：不再同模式重试，
        // 直接关 JSON 模式补一次，并把该模型记入黑名单，避免后续每轮都白等一遍。
        if json_mode && matches!(&result, Ok(r) if is_empty_reply(r) && r.reasoning_chars > 0) {
            self.block_json_mode();
            eprintln!("[warn] 推理模型在 response_format=json_object 下未产出正文，已关闭本模型 JSON 模式重试");
            on_delta("");
            return self.round_once(messages, tools, on_delta, cancel, false).await;
        }
        // 空内容重试一次（部分模型偶发空回复 / 仅空白，且未观测到推理正文）
        if matches!(&result, Ok(r) if is_empty_reply(r)) {
            eprintln!("[warn] 模型返回空内容，重试一次");
            on_delta("");
            result = self.round_once(messages, tools, on_delta, cancel, json_mode).await;
        }
        // 仍为空且开启了 response_format：按手机端口径退一步关掉 JSON 模式重试
        if json_mode && matches!(&result, Ok(r) if is_empty_reply(r)) {
            eprintln!("[warn] response_format=json_object 下持续空内容，关闭 JSON 模式重试");
            on_delta("");
            result = self.round_once(messages, tools, on_delta, cancel, false).await;
        }
        // 模型把 `<system-reminder>` / 关系与情绪规则原样吐回：先关 JSON 模式重试一次，
        // 仍回显则丢弃本轮产出，避免提示词泄漏到 QQ / 微信并被写进历史。
        if matches!(&result, Ok(r) if crate::reply::is_prompt_leak(&r.text)) {
            eprintln!("[warn] 检测到模型回显提示词，关闭 JSON 模式重试一次");
            on_delta("");
            result = self.round_once(messages, tools, on_delta, cancel, false).await;
            if matches!(&result, Ok(r) if crate::reply::is_prompt_leak(&r.text)) {
                eprintln!("[warn] 模型仍回显提示词，本轮不发送任何内容");
                result = Ok(Reply::default());
            }
        }
        result
    }

    /// 当前模型是否允许带 `response_format=json_object`（命中过空正文则本进程内禁用）。
    fn json_mode_allowed(&self) -> bool {
        let model = self.model();
        self.json_mode_blocked.read().map(|s| !s.contains(&model)).unwrap_or(true)
    }

    /// 记录当前模型在 JSON 模式下空产出，后续轮次直接跳过 `response_format`。
    fn block_json_mode(&self) {
        let model = self.model();
        if let Ok(mut set) = self.json_mode_blocked.write() {
            if set.insert(model.clone()) {
                eprintln!("[warn] 模型「{model}」后续轮次关闭 response_format=json_object");
            }
        }
    }

    /// 在已尝试过当前 json_mode 后，若仍为空/出错，按「空重试 → 关 JSON 模式」兜底。
    async fn finish_with_empty_fallback<F>(
        &self,
        messages: &[Message],
        tools: &[ToolDef],
        on_delta: &mut F,
        cancel: Option<&crate::cancel::CancelToken>,
        json_mode: bool,
        _retry_done: bool,
    ) -> Result<Reply>
    where
        F: FnMut(&str),
    {
        let mut result = self.round_once(messages, tools, on_delta, cancel, json_mode).await;
        if matches!(&result, Ok(r) if is_empty_reply(r)) {
            eprintln!("[warn] 模型返回空内容，重试一次");
            on_delta("");
            result = self.round_once(messages, tools, on_delta, cancel, json_mode).await;
        }
        if json_mode && matches!(&result, Ok(r) if is_empty_reply(r)) {
            eprintln!("[warn] response_format=json_object 下持续空内容，关闭 JSON 模式重试");
            on_delta("");
            result = self.round_once(messages, tools, on_delta, cancel, false).await;
        }
        result
    }

    /// 单轮请求：流式（失败回退非流式）或直接非流式；`json_mode` 控制 response_format。
    async fn round_once<F>(
        &self,
        messages: &[Message],
        tools: &[ToolDef],
        on_delta: &mut F,
        cancel: Option<&crate::cancel::CancelToken>,
        json_mode: bool,
    ) -> Result<Reply>
    where
        F: FnMut(&str),
    {
        if self.stream {
            match self.chat_stream(messages, tools, on_delta, cancel, json_mode).await {
                Ok(reply) => return Ok(reply),
                Err(e) if e.downcast_ref::<crate::cancel::CancelledError>().is_some() => return Err(e),
                // 流式失败（部分服务商 SSE 实现不标准）自动回退一次非流式。
                Err(e) => {
                    eprintln!("[warn] 流式请求失败，回退非流式：{e}");
                    on_delta("");
                }
            }
        }
        self.chat_once(messages, tools, on_delta, cancel, json_mode).await
    }

    /// 组装请求体：工具为空时省略 tools 字段，max_tokens 为 0 时省略。
    /// 本机模式下按能力等级裁剪工具 / JSON 约束，并附加思考与推理预算字段。
    fn request_body<'a>(&'a self, messages: &'a [Message], tools: &'a [ToolDef], stream: bool, json_mode: bool) -> ChatRequest<'a> {
        let policy = self.local_policy();
        let (chat_template_kwargs, reasoning_budget) = if policy.enabled {
            let kwargs = if !policy.thinking {
                Some(serde_json::json!({ "enable_thinking": false }))
            } else { None };
            // R1-Distill 模板没有 enable_thinking 变量：关思考时同时按请求把预算压到 0。
            let effective_budget = if !policy.thinking && policy.fold_system_into_user {
                0
            } else {
                policy.reasoning_budget
            };
            let budget = if effective_budget >= 0 { Some(effective_budget) } else { None };
            (kwargs, budget)
        } else {
            (None, None)
        };
        // llama.cpp 不允许 response_format 与 tools 同时出现（400: Cannot use
        // response_format or json_schema with tools）。本机模式下同时启用两者时
        // 优先保留插件工具，JSON 输出约束由提示词与文本容错解析兜底。
        let tools_value = if tools.is_empty() || !policy.allow_tools { None } else { Some(tools) };
        let want_json = json_mode && policy.allow_json_mode
            && !(policy.enabled && tools_value.is_some());
        ChatRequest {
            model: self.model(),
            messages: messages.iter().map(message_to_request_json).collect(),
            tools: tools_value,
            response_format: if want_json { Some(serde_json::json!({ "type": "json_object" })) } else { None },
            temperature: self.temperature,
            max_tokens: if self.max_tokens > 0 { Some(self.max_tokens) } else { None },
            stream,
            chat_template_kwargs,
            reasoning_budget,
        }
    }

    /// 一次性补全（非流式、无工具），用于滚动摘要等后台任务。
    /// 摘要属于这段关系，用当前模型即可；max_tokens 由调用方按目标 Token 给。
    /// `thinking_mode`：1 = 显式关思考，2 = 开思考，0 = 不发送该字段（与手机端一致）。
    pub async fn complete(&self, messages: &[Message], max_tokens: u32, thinking_mode: i32) -> Result<String> {
        if self.api_key.trim().is_empty() && !self.allow_empty_key {
            return Err(anyhow!("未配置 API Key：无法调用摘要"));
        }
        let policy = self.local_policy();
        let effective_messages = if policy.fold_system_into_user {
            fold_system_into_user(messages)
        } else {
            messages.to_vec()
        };
        let mut body = serde_json::json!({
            "model": self.model(),
            "messages": effective_messages,
            "temperature": 0.3,
            "max_tokens": max_tokens,
            "stream": false,
        });
        if policy.enabled {
            // 摘要压缩是角色级开关：thinking_mode 1=关思考，2=开思考，0=跟随服务端默认。
            if thinking_mode == 1 {
                body["chat_template_kwargs"] = serde_json::json!({ "enable_thinking": false });
                body["reasoning_budget"] = serde_json::json!(0);
            } else if policy.reasoning_budget >= 0 && thinking_mode == 2 {
                body["reasoning_budget"] = serde_json::json!(policy.reasoning_budget);
            }
        } else {
            match thinking_mode {
                1 => { body["thinking"] = serde_json::json!({ "type": "disabled" }); }
                2 => { body["thinking"] = serde_json::json!({ "type": "enabled" }); }
                _ => {}
            }
        }
        let resp = self.http.post(self.url()).bearer_auth(&self.api_key).json(&body).send().await
            .context("摘要请求失败")?;
        let resp = check_status(resp).await?;
        let parsed: ChatResponse = resp.json().await.context("解析摘要响应失败")?;
        let choice = parsed.choices.into_iter().next().ok_or_else(|| anyhow!("摘要响应没有 choices"))?;
        Ok(choice.message.map(|m| m.content.unwrap_or_default()).unwrap_or_default())
    }

    /// 拼出 chat/completions 完整端点地址。
    fn url(&self) -> String { format!("{}/chat/completions", self.base_url) }

    /// 一次性（非流式）补全请求，成功后一次性回调完整正文。
    /// 失败原因：网络错误、HTTP 非 2xx、响应无 choices 或 JSON 解析失败。
    async fn chat_once<F>(
        &self,
        messages: &[Message],
        tools: &[ToolDef],
        on_delta: &mut F,
        cancel: Option<&crate::cancel::CancelToken>,
        json_mode: bool,
    ) -> Result<Reply>
    where F: FnMut(&str) {
        let req = self.http.post(self.url())
            .bearer_auth(&self.api_key)
            .json(&self.request_body(messages, tools, false, json_mode));
        let resp = send_cancellable(req, cancel, "请求 chat/completions 失败").await?;
        let resp = check_status(resp).await?;
        let body: ChatResponse = resp.json().await.context("解析响应 JSON 失败")?;
        let choice = body.choices.into_iter().next().ok_or_else(|| anyhow!("响应里没有 choices"))?;
        let mut reply = Reply { finish_reason: choice.finish_reason, ..Default::default() };
        if let Some(msg) = choice.message {
            let (inline_think, clean) = crate::reply::split_thinking(&msg.content.unwrap_or_default());
            reply.text = clean;
            reply.tool_calls = msg.tool_calls.unwrap_or_default();
            let mut reasoning = msg.reasoning_content.unwrap_or_default();
            if !inline_think.is_empty() {
                if !reasoning.is_empty() { reasoning.push('\n'); }
                reasoning.push_str(&inline_think);
            }
            reply.reasoning_chars = reasoning.chars().count();
            reply.reasoning = reasoning;
        }
        on_delta(&reply.text);
        Ok(reply)
    }

    /// 流式（SSE）补全请求：逐段回调正文并按 index 累积工具调用分片。
    /// 失败原因：网络错误、HTTP 非 2xx、读取流失败。
    async fn chat_stream<F>(
        &self,
        messages: &[Message],
        tools: &[ToolDef],
        on_delta: &mut F,
        cancel: Option<&crate::cancel::CancelToken>,
        json_mode: bool,
    ) -> Result<Reply>
    where F: FnMut(&str) {
        let req = self.http.post(self.url())
            .bearer_auth(&self.api_key)
            .json(&self.request_body(messages, tools, true, json_mode));
        let resp = send_cancellable(req, cancel, "流式请求失败").await?;
        let resp = check_status(resp).await?;

        let mut stream = resp.bytes_stream();
        // 字节缓冲：多字节 UTF-8 字符可能被 TCP 分片截断，先按字节找 SSE 空行边界再解码，
        // 避免 from_utf8_lossy 把半截字符替换成 U+FFFD 导致整帧 JSON 解析失败。
        let mut buf: Vec<u8> = Vec::new();
        let mut text = String::new();
        let mut tool_calls: Vec<ToolCall> = Vec::new();
        let mut finish_reason = None;
        let mut reasoning_chars = 0usize;

        loop {
            let next = match cancel {
                Some(c) => tokio::select! {
                    biased;
                    _ = c.cancelled() => return Err(crate::cancel::CancelledError.into()),
                    n = stream.next() => n,
                },
                None => stream.next().await,
            };
            let Some(chunk) = next else { break };
            if let Some(c) = cancel {
                if c.is_cancelled() { return Err(crate::cancel::CancelledError.into()); }
            }
            let chunk = chunk.context("读取流式数据失败")?;
            buf.extend_from_slice(&chunk);
            drain_sse_frames(&mut buf, |payload| {
                apply_stream_payload(payload, on_delta, &mut text, &mut tool_calls, &mut finish_reason, &mut reasoning_chars);
            });
        }
        // 少数服务端结束时不补空行：把末尾残留的 data: 行也处理掉。
        let tail = String::from_utf8_lossy(&buf);
        for line in tail.lines() {
            if let Some(payload) = line.trim().strip_prefix("data:") {
                let payload = payload.trim();
                if payload != "[DONE]" {
                    apply_stream_payload(payload, on_delta, &mut text, &mut tool_calls, &mut finish_reason, &mut reasoning_chars);
                }
            }
        }
        Ok(Reply { text, tool_calls, finish_reason, reasoning: String::new(), reasoning_chars })
    }
}

/// 按 SSE 空行（`\n\n` 或 `\r\n\r\n`）从字节缓冲切出完整事件帧并逐帧回调 `data:` 载荷。
/// 残留的半帧留在 `buf` 里等待下一块数据；UTF-8 解码只在完整帧上进行。
fn drain_sse_frames(buf: &mut Vec<u8>, mut on_event: impl FnMut(&str)) {
    loop {
        let lf = buf.windows(2).position(|w| w == b"\n\n");
        let crlf = buf.windows(4).position(|w| w == b"\r\n\r\n");
        let end = match (lf, crlf) {
            (Some(a), Some(b)) => Some((a.min(b), if a <= b { 2 } else { 4 })),
            (Some(a), None) => Some((a, 2)),
            (None, Some(b)) => Some((b, 4)),
            (None, None) => None,
        };
        let Some((pos, sep_len)) = end else { break };
        let frame = buf[..pos].to_vec();
        buf.drain(..pos + sep_len);
        let text = String::from_utf8_lossy(&frame);
        for line in text.lines() {
            if let Some(payload) = line.trim().strip_prefix("data:") {
                let payload = payload.trim();
                if payload != "[DONE]" { on_event(payload); }
            }
        }
    }
}

/// 解析一条 SSE `data:` 载荷并累积到本次回复：
/// 正文逐段回调 `on_delta`，工具调用按 index 累积，推理正文只累计长度（绝不混入正文）。
fn apply_stream_payload(
    payload: &str,
    on_delta: &mut impl FnMut(&str),
    text: &mut String,
    tool_calls: &mut Vec<ToolCall>,
    finish_reason: &mut Option<String>,
    reasoning_chars: &mut usize,
) {
    let Ok(ev) = serde_json::from_str::<StreamEvent>(payload) else { return };
    let Some(delta) = ev.choices.into_iter().next() else { return };
    if let Some(reason) = delta.finish_reason { *finish_reason = Some(reason); }
    let Some(d) = delta.delta else { return };
    if let Some(part) = d.content {
        if !part.is_empty() { text.push_str(&part); on_delta(&part); }
    }
    if let Some(part) = d.reasoning_content { *reasoning_chars += part.chars().count(); }
    // 工具调用是分片返回的：按 index 累积 id / name / arguments。
    if let Some(calls) = d.tool_calls {
        for c in calls {
            let idx = c.index.unwrap_or(0) as usize;
            while tool_calls.len() <= idx {
                tool_calls.push(ToolCall {
                    id: String::new(), kind: "function".into(),
                    function: FunctionCall { name: String::new(), arguments: String::new() },
                });
            }
            let slot = &mut tool_calls[idx];
            if let Some(id) = c.id { slot.id = id; }
            if let Some(f) = c.function {
                if let Some(name) = f.name { slot.function.name.push_str(&name); }
                if let Some(args) = f.arguments { slot.function.arguments.push_str(&args); }
            }
        }
    }
}

/// 判断一次上游回复既没有正文也没有工具调用（用于触发重试或降级）。
fn is_empty_reply(r: &Reply) -> bool {
    r.text.trim().is_empty() && r.tool_calls.is_empty()
}

/// 判断上游错误是否由 `response_format` / JSON 模式不受支持导致（用于关闭 JSON 约束重试）。
fn is_json_mode_error(e: &anyhow::Error) -> bool {
    let s = e.to_string().to_lowercase();
    s.contains("response_format") || s.contains("json_object") || s.contains("json mode") || s.contains("json_mode")
}

/// 去掉消息里的图片，并在正文后补一句「模型看不到图」的说明（仅用于不支持图片的服务端回退）。
fn strip_images_from_message(m: &Message) -> Message {
    if m.images.is_empty() { return m.clone(); }
    let mut out = m.clone();
    out.images.clear();
    let base = out.content.take().unwrap_or_default();
    let note = "[用户发来了一张图片，但当前模型服务不支持图片输入，未能看到图片内容]";
    out.content = Some(if base.trim().is_empty() { note.to_string() } else { format!("{base}\n{note}") });
    out
}

/// 携带取消令牌发送 HTTP 请求；无令牌时等价于直接 `send()`。
async fn send_cancellable(
    req: reqwest::RequestBuilder,
    cancel: Option<&crate::cancel::CancelToken>,
    context_msg: &'static str,
) -> Result<reqwest::Response> {
    match cancel {
        Some(c) => tokio::select! {
            biased;
            _ = c.cancelled() => Err(crate::cancel::CancelledError.into()),
            r = req.send() => r.context(context_msg),
        },
        None => req.send().await.context(context_msg),
    }
}

/// 检查 HTTP 响应状态：非 2xx 时读取最多 800 字节错误体并报错。
async fn check_status(resp: reqwest::Response) -> Result<reqwest::Response> {
    let status = resp.status();
    if status.is_success() { return Ok(resp); }
    let body = resp.text().await.unwrap_or_default();
    let body = if body.len() > 800 { &body[..800] } else { &body };
    anyhow::bail!("服务端返回 HTTP {status}：{body}")
}

// ---------- 流式事件（只解析需要的字段，多余字段忽略） ----------

/// 流式 SSE 事件：只解析 choices，多余字段忽略。
#[derive(Deserialize)]
struct StreamEvent { choices: Vec<StreamChoice> }
/// 流式单个候选：增量 delta 与结束原因。
#[derive(Deserialize)]
struct StreamChoice {
    delta: Option<StreamDelta>,
    finish_reason: Option<String>,
}
/// 增量内容：正文片段、工具调用分片或推理模型的思考片段。
#[derive(Deserialize)]
struct StreamDelta {
    content: Option<String>,
    reasoning_content: Option<String>,
    tool_calls: Option<Vec<StreamToolCall>>,
}
/// 工具调用分片：用 index 对齐同一调用的多次增量。
#[derive(Deserialize)]
struct StreamToolCall {
    index: Option<u32>,
    id: Option<String>,
    function: Option<StreamFunction>,
}
/// 工具调用分片的函数名片段与参数片段。
#[derive(Deserialize)]
struct StreamFunction {
    name: Option<String>,
    arguments: Option<String>,
}

/// 判断端点是否为本机回环地址（本机模型无需真实 API Key）。
pub fn is_loopback_url(base_url: &str) -> bool {
    let s = base_url.trim().to_ascii_lowercase();
    s.starts_with("http://127.0.0.1") || s.starts_with("http://localhost") || s.starts_with("http://[::1]")
}

/// 粗略 Token 估算：中文约 1 字 1 token，英文约 4 字符 1 token。
/// CLI 只用来提示上下文长度，不用于计费。
pub fn estimate_tokens(text: &str) -> usize {
    let mut n = 0usize;
    let mut ascii_run = 0usize;
    for ch in text.chars() {
        if ch.is_ascii() {
            ascii_run += 1;
        } else {
            n += (ascii_run + 3) / 4 + 1;
            ascii_run = 0;
        }
    }
    n + (ascii_run + 3) / 4
}

#[cfg(test)]
mod tests {
    use super::*;

    /// 验证各消息构造助手与正文读取符合预期。
    #[test]
    fn message_helpers() {
        assert_eq!(Message::user("hi").role, Role::User);
        assert_eq!(Message::system("sys").text(), "sys");
        assert!(Message::tool("id", "out").tool_call_id.is_some());
        assert!(!Message::assistant("").has_content());
    }

    /// 验证工具定义序列化后符合 OpenAI function 协议形状。
    #[test]
    fn tool_def_serializes_to_openai_shape() {
        let t = ToolDef::new("clock", "现在几点", serde_json::json!({"type":"object"}));
        let v = serde_json::to_value(&t).unwrap();
        assert_eq!(v["type"], "function");
        assert_eq!(v["function"]["name"], "clock");
        assert_eq!(v["function"]["parameters"]["type"], "object");
    }

    /// 验证非流式响应能被正确解析出助手正文。
    #[test]
    fn parse_non_stream_response() {
        let raw = r#"{"choices":[{"message":{"role":"assistant","content":"你好"},"finish_reason":"stop"}]}"#;
        let body: ChatResponse = serde_json::from_str(raw).unwrap();
        assert_eq!(body.choices[0].message.as_ref().unwrap().text(), "你好");
    }

    /// 验证带工具调用的响应能被正确解析出函数名与调用 id。
    #[test]
    fn parse_tool_call_response() {
        let raw = r#"{"choices":[{"message":{"role":"assistant","content":null,"tool_calls":[{"id":"call_1","type":"function","function":{"name":"clock","arguments":"{}"}}]},"finish_reason":"tool_calls"}]}"#;
        let body: ChatResponse = serde_json::from_str(raw).unwrap();
        let calls = body.choices[0].message.as_ref().unwrap().tool_calls.as_ref().unwrap();
        assert_eq!(calls[0].function.name, "clock");
        assert_eq!(calls[0].id, "call_1");
    }

    /// 验证 base_url 末尾的 chat/completions 与斜杠被正确归一。
    #[test]
    fn base_url_normalization() {
        let cfg = crate::config::ApiConfig { base_url: "https://x.com/v1/chat/completions/".into(), api_key: "k".into(), ..Default::default() };
        let c = AiClient::new(&cfg).unwrap();
        assert_eq!(c.url(), "https://x.com/v1/chat/completions");
    }

    /// 验证 Token 估算对中文、英文与空串均返回合理值。
    #[test]
    fn estimate_tokens_basic() {
        assert!(estimate_tokens("你好世界") > 0);
        assert!(estimate_tokens("hello world") > 0);
        assert_eq!(estimate_tokens(""), 0);
    }

    /// 验证 SSE 解析兼容 CRLF、UTF-8 跨块截断、推理正文与末尾无空行的 data 帧。
    #[test]
    fn sse_drain_handles_crlf_split_utf8_reasoning_and_tail() {
        let mut buf = Vec::new();
        let mut text = String::new();
        let mut calls = Vec::new();
        let mut finish = None;
        let mut reasoning = 0usize;
        let mut deltas = Vec::new();
        let mut feed = |chunk: &[u8]| {
            buf.extend_from_slice(chunk);
            drain_sse_frames(&mut buf, |payload| {
                apply_stream_payload(payload, &mut |d: &str| deltas.push(d.to_string()),
                    &mut text, &mut calls, &mut finish, &mut reasoning);
            });
        };

        // 第一帧：只有 reasoning_content，正文为 null（推理模型典型行为）。
        feed(b"data: {\"choices\":[{\"delta\":{\"content\":null,\"reasoning_content\":\"\xe6\x83\xb3\"}}]}\r\n\r\n");
        // 第二帧：中文 "嗯" 的 UTF-8 字节被 TCP 切成两块，前半截先到。
        let frame = b"data: {\"choices\":[{\"delta\":{\"content\":\"\xe5\x97\xaf\"}}]}\n\n";
        feed(&frame[..frame.len() - 8]); // 故意把「嗯」的 UTF-8 字节切在两块中间
        feed(&frame[frame.len() - 8..]);
        // 末尾帧无空行分隔，收尾时也应被处理。
        feed(b"data: {\"choices\":[{\"delta\":{\"content\":\"\xe5\xa5\xbd\"},\"finish_reason\":\"stop\"}]}");
        {
            let tail = String::from_utf8_lossy(&buf);
            for line in tail.lines() {
                if let Some(payload) = line.trim().strip_prefix("data:") {
                    let payload = payload.trim();
                    if payload != "[DONE]" {
                        apply_stream_payload(payload, &mut |d: &str| deltas.push(d.to_string()),
                            &mut text, &mut calls, &mut finish, &mut reasoning);
                    }
                }
            }
        }
        assert_eq!(text, "嗯好");
        assert_eq!(deltas, vec!["嗯", "好"]);
        assert_eq!(reasoning, 1);
        assert_eq!(finish.as_deref(), Some("stop"));
    }

    /// 验证本机策略：折叠 system、裁剪工具与思考预算。
    #[test]
    fn local_policy_gates_request_body() {
        let cfg = crate::config::ApiConfig {
            base_url: "http://127.0.0.1:8080/v1".into(),
            api_key: String::new(),
            model: "qwen3-4b".into(),
            temperature: 0.6, max_tokens: 1024, stream: false, timeout_secs: 30,
        };
        let client = AiClient::new(&cfg).unwrap();
        assert!(client.allow_empty_key);
        client.set_local_policy(LocalPolicy {
            enabled: true, allow_json_mode: false, allow_tools: false,
            fold_system_into_user: true, merge_consecutive_user_messages: true,
            thinking: false, reasoning_budget: 0,
        });
        let msgs = vec![Message::system("你是军师"), Message::user("怎么回老板")];
        let tools = vec![ToolDef::new("clock", "时间", serde_json::json!({}))];
        let folded = fold_system_into_user(&msgs);
        let body = client.request_body(&folded, &tools, false, true);
        let json = serde_json::to_value(&body).unwrap();
        assert!(json.get("tools").is_none());
        assert!(json.get("response_format").is_none());
        assert_eq!(json["chat_template_kwargs"]["enable_thinking"], false);
        assert_eq!(json["reasoning_budget"], 0);
        assert!(json["messages"][0]["content"].as_str().unwrap().contains("你是军师"));
        assert_eq!(json["messages"].as_array().unwrap().len(), 1);
    }

    /// 验证本机模型同时允许工具与 JSON 时，不会同时发送两者（llama.cpp 限制）。
    #[test]
    fn local_policy_drops_json_format_when_tools_present() {
        let cfg = crate::config::ApiConfig {
            base_url: "http://127.0.0.1:8080/v1".into(),
            api_key: String::new(),
            model: "deepseek-r1-distill-qwen-7b-q4_k_m".into(),
            temperature: 0.6, max_tokens: 0, stream: false, timeout_secs: 30,
        };
        let client = AiClient::new(&cfg).unwrap();
        client.set_local_policy(LocalPolicy {
            enabled: true, allow_json_mode: true, allow_tools: true,
            fold_system_into_user: true, merge_consecutive_user_messages: true,
            thinking: true, reasoning_budget: 4096,
        });
        let msgs = vec![Message::user("怎么回老板")];
        let tools = vec![ToolDef::new("clock", "时间", serde_json::json!({}))];
        let with_tools = serde_json::to_value(client.request_body(&msgs, &tools, false, true)).unwrap();
        assert!(with_tools.get("tools").is_some());
        assert!(with_tools.get("response_format").is_none());
        let without_tools = serde_json::to_value(client.request_body(&msgs, &[], false, true)).unwrap();
        assert_eq!(without_tools["response_format"]["type"], "json_object");
    }

    /// 验证相邻 user 消息合并，避免 R1-Distill 模板把动态快照拼成待续写提示词。
    #[test]
    fn merge_consecutive_user_messages_keeps_single_turn() {
        let msgs = vec![
            Message::system("稳定设定"),
            Message::user("上一轮"),
            Message::assistant("上一答"),
            Message::user("<system-reminder>动态上下文</system-reminder>"),
            Message::user("<system-reminder>时间块</system-reminder>"),
            Message::user("嘿嘿"),
        ];
        let merged = merge_consecutive_user_messages(&msgs);
        assert_eq!(merged.len(), 4);
        assert_eq!(merged[0].role, Role::System);
        assert_eq!(merged[3].role, Role::User);
        let content = merged[3].text();
        assert!(content.contains("动态上下文"));
        assert!(content.contains("时间块"));
        assert!(content.ends_with("嘿嘿"));
    }

    /// 验证云端默认策略不注入本机专属字段。
    #[test]
    fn cloud_policy_keeps_wire_shape_unchanged() {
        let cfg = crate::config::ApiConfig {
            base_url: "https://api.example.com/v1".into(),
            api_key: "sk-test".into(),
            model: "gpt-4o-mini".into(),
            temperature: 0.7, max_tokens: 0, stream: false, timeout_secs: 30,
        };
        let client = AiClient::new(&cfg).unwrap();
        assert!(!client.allow_empty_key);
        let msgs = vec![Message::system("sys"), Message::user("hi")];
        let tools = vec![ToolDef::new("clock", "时间", serde_json::json!({}))];
        let json = serde_json::to_value(client.request_body(&msgs, &tools, false, true)).unwrap();
        assert!(json.get("chat_template_kwargs").is_none());
        assert!(json.get("reasoning_budget").is_none());
        assert!(json.get("tools").is_some());
        assert_eq!(json["response_format"]["type"], "json_object");
        assert_eq!(json["messages"].as_array().unwrap().len(), 2);
    }

    /// 验证回环地址识别。
    #[test]
    fn loopback_url_detection() {
        assert!(is_loopback_url("http://127.0.0.1:8080/v1"));
        assert!(is_loopback_url("http://localhost:8080/v1"));
        assert!(!is_loopback_url("https://127.0.0.1/v1"));
        assert!(!is_loopback_url("https://api.openai.com/v1"));
    }
}
