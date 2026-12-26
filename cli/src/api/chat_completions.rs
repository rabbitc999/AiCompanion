//! OpenAI 兼容的本地对话接口（`POST /api/v1/chat/completions`）。
//!
//! 与 QQ / 微信共用同一个 `CompanionService` 与 DSH 上下文：
//! - 只取最后一条 `user` 消息作为当前轮输入，调用方传入的 `system` / 历史 `assistant`
//!   全部忽略，避免外部程序覆盖本地稳定人设或篡改记忆；
//! - 多轮上下文、关系 / 情绪 / 记忆 / 摘要 / 插件全部由本地内核组装；
//! - 流式响应用服务已有的 `ServiceEvent` 广播（与 `/api/v1/ws` 同一条事件源），
//!   `TurnDelta` 的 `text` 是完整预览，这里换算成增量 delta 后按 SSE 输出。
//!
//! 鉴权仍走 `api::guard`（Bearer token + Host/Origin 校验），默认只绑回环地址。

use crate::api::AppState;
use crate::chat::TurnInput;
use crate::service::ServiceEvent;
use anyhow::{anyhow, Result};
use axum::extract::State;
use axum::http::StatusCode;
use axum::response::sse::{Event, KeepAlive, Sse};
use axum::response::{IntoResponse, Response};
use axum::Json;
use serde_json::{json, Value};
use std::convert::Infallible;
use std::time::Duration;
use tokio::sync::broadcast;

// ---- 错误脱敏与 OpenAI 响应骨架 ----

/// 清理上游错误信息，避免把 API Key / token 回显给本地调用方。
fn sanitize_error(msg: &str, secret: &str) -> String {
    let mut s = msg.to_string();
    if !secret.trim().is_empty() {
        s = s.replace(secret.trim(), "***");
    }
    let bytes = s.as_bytes().to_vec();
    let mut out = String::with_capacity(s.len());
    let mut i = 0;
    while i < bytes.len() {
        if bytes[i..].starts_with(b"sk-") {
            let start = i;
            i += 3;
            while i < bytes.len() && (bytes[i].is_ascii_alphanumeric() || bytes[i] == b'-' || bytes[i] == b'_') {
                i += 1;
            }
            if i > start + 3 { out.push_str("sk-***"); } else { out.push_str(&s[start..i]); }
        } else if let Some(ch) = s[i..].chars().next() {
            out.push(ch);
            i += ch.len_utf8();
        } else {
            break;
        }
    }
    out
}

/// 兼容 OpenAI 的错误形状（`code` + `message` + `type`）。
/// 参数错误用 400，上游模型失败用 502，都不泄露本地文件路径或配置细节。
fn openai_err(status: StatusCode, code: &str, message: impl Into<String>) -> Response {
    (status, Json(json!({
        "error": { "code": code, "message": message.into(), "type": "invalid_request_error" }
    }))).into_response()
}

// ---- 请求解析：只取最后一条 user，隔离本地人格与记忆 ----

/// 最后一条用户消息 → 当前轮输入（文字 + 当前轮图片 data-url）。
/// 只接受 `data:image/...;base64,...`，不抓取远程 URL，避免把本地接口变成 SSRF 跳板。
pub(crate) fn extract_user_input(body: &Value) -> Result<TurnInput> {
    let messages = body.get("messages").and_then(|v| v.as_array())
        .ok_or_else(|| anyhow!("缺少 messages 数组"))?;
    let last = messages.iter().rev()
        .find(|m| m.get("role").and_then(|r| r.as_str()) == Some("user"))
        .ok_or_else(|| anyhow!("messages 中缺少 role=user 的消息"))?;
    let mut texts: Vec<String> = Vec::new();
    let mut images: Vec<String> = Vec::new();
    match last.get("content") {
        Some(Value::String(s)) => texts.push(s.clone()),
        Some(Value::Array(parts)) => {
            for part in parts {
                let ty = part.get("type").and_then(|v| v.as_str()).unwrap_or("");
                if ty == "text" {
                    if let Some(t) = part.get("text").and_then(|v| v.as_str()) { texts.push(t.to_string()); }
                } else if ty == "image_url" {
                    let url = part.get("image_url").and_then(|v| {
                        v.get("url").and_then(|u| u.as_str()).or_else(|| v.as_str())
                    }).unwrap_or("");
                    let lower = url.to_ascii_lowercase();
                    if lower.starts_with("data:image/") && lower.contains(";base64,") {
                        images.push(url.to_string());
                    } else {
                        anyhow::bail!("图片只支持 data:image/...;base64,... 格式");
                    }
                }
            }
        }
        _ => {}
    }
    let text = texts.join("\n").trim().to_string();
    if text.is_empty() && images.is_empty() {
        anyhow::bail!("最后一条用户消息没有内容");
    }
    Ok(TurnInput { text, images, ..Default::default() })
}

/// 目标角色：显式 `character` 优先，否则选默认本地角色；不接受 QQ 克隆实例。
fn resolve_character(st: &AppState, body: &Value) -> Result<String> {
    if let Some(name) = body.get("character").and_then(|v| v.as_str()).map(|s| s.trim()).filter(|s| !s.is_empty()) {
        if st.service.store.char_dir(name).join("profile.json").exists() {
            if st.service.instance_meta(name).is_some() {
                anyhow::bail!("该会话为机器人通道克隆，不能从本地对话接口代发");
            }
            return Ok(name.to_string());
        }
        anyhow::bail!("角色「{name}」不存在");
    }
    for default in ["我", "小雪"] {
        if st.service.store.char_dir(default).join("profile.json").exists() {
            return Ok(default.to_string());
        }
    }
    for id in st.service.store.list_characters()? {
        if matches!(id.as_str(), "qqBot" | "qqGroup" | "wxBot") { continue; }
        if st.service.instance_meta(&id).is_none() {
            return Ok(id);
        }
    }
    anyhow::bail!("没有可用的本地角色，请先创建一个角色")
}

/// 粗略 token 估算（仅用于填充 OpenAI 响应的 usage 字段，不参与内核计费或上下文裁剪）。
fn est_tokens(text: &str) -> u64 { ((text.chars().count() + 3) / 4) as u64 }

/// 组装非流式 `chat.completion` 响应体；`reasoning` 仅落在 JSON 的 `reasoning_content`，
/// 不混入 `content`，因此任何聊天界面都不会把思维链显示出来。
fn completion_response(id: &str, created: i64, model: &str, text: &str, reasoning: &str, prompt: u64) -> Value {
    let message = if reasoning.is_empty() {
        json!({ "role": "assistant", "content": text })
    } else {
        json!({ "role": "assistant", "content": text, "reasoning_content": reasoning })
    };
    json!({
        "id": id,
        "object": "chat.completion",
        "created": created,
        "model": model,
        "choices": [{
            "index": 0,
            "message": message,
            "finish_reason": "stop"
        }],
        "usage": {
            "prompt_tokens": prompt,
            "completion_tokens": est_tokens(text),
            "total_tokens": prompt + est_tokens(text),
        }
    })
}

/// 组装单条 SSE `chat.completion.chunk`；`finish_reason` 为 `Null` 表示仍在输出增量。
fn chunk(id: &str, created: i64, model: &str, delta: Value, finish_reason: Value) -> String {
    json!({
        "id": id,
        "object": "chat.completion.chunk",
        "created": created,
        "model": model,
        "choices": [{ "index": 0, "delta": delta, "finish_reason": finish_reason }]
    }).to_string()
}

// ---- SSE 流状态与增量换算 ----

/// SSE 流状态：`sent` 记住已发出的完整预览文本，用于把 `TurnDelta` 换算成增量 delta；
/// `secret` 暂存配置里的 API Key，供错误帧脱敏使用。
struct StreamState {
    rx: broadcast::Receiver<ServiceEvent>,
    turn_id: String,
    id: String,
    created: i64,
    model: String,
    secret: String,
    sent: String,
    stage: StreamStage,
}

/// 流生命周期：输出中 → 发 `[DONE]` → 结束。
enum StreamStage { Streaming, Done, Finished }

/// `POST /api/v1/chat/completions`（兼容 `/v1/chat/completions`）。
///
/// 请求：标准 OpenAI `messages`（只取最后一条 user 的文本 / base64 图片）、可选 `character`、
/// `model`、`stream`。响应：`stream=false` 返回 `chat.completion`；`stream=true` 返回 SSE
/// `chat.completion.chunk` 序列并以 `[DONE]` 收尾。
pub async fn chat_completions(State(st): State<AppState>, Json(body): Json<Value>) -> Response {
    if !body.is_object() {
        return openai_err(StatusCode::BAD_REQUEST, "INVALID", "body 必须是 JSON 对象");
    }
    let input = match extract_user_input(&body) {
        Ok(v) => v,
        Err(e) => return openai_err(StatusCode::BAD_REQUEST, "INVALID", e.to_string()),
    };
    let character = match resolve_character(&st, &body) {
        Ok(v) => v,
        Err(e) => return openai_err(StatusCode::BAD_REQUEST, "INVALID", e.to_string()),
    };
    let model = body.get("model").and_then(|v| v.as_str()).unwrap_or("local").to_string();
    let stream = body.get("stream").and_then(|v| v.as_bool()).unwrap_or(false);
    let created = chrono::Utc::now().timestamp();
    let secret = st.service.config.api.api_key.clone();

    // ---- 非流式：一轮完成后返回标准 chat.completion ----
    if !stream {
        let prompt = est_tokens(&input.text);
        let outcome = match st.service.turn_input(&character, input).await {
            Ok(v) => v,
            Err(e) => return openai_err(StatusCode::BAD_GATEWAY, "CHAT_FAILED",
                sanitize_error(&e.to_string(), &secret)),
        };
        let id = format!("chatcmpl-{:x}", rand::random::<u64>());
        return (StatusCode::OK, Json(completion_response(
            &id, created, &model, &outcome.text, &outcome.reasoning, prompt,
        ))).into_response();
    }

    // ---- SSE 流式：订阅服务事件广播，按 turn_id 过滤并输出增量 ----
    // 先订阅再启动 turn，避免错过首批事件。
    let rx = st.service.subscribe();
    let turn_id = match st.service.start_turn_input(&character, input).await {
        Ok(v) => v,
        Err(e) => return openai_err(StatusCode::BAD_GATEWAY, "CHAT_FAILED", e.to_string()),
    };
    let id = format!("chatcmpl-{turn_id}");
    let state = StreamState {
        rx, turn_id: turn_id.clone(), id: id.clone(), created, model: model.clone(),
        secret, sent: String::new(), stage: StreamStage::Streaming,
    };
    let sse = Sse::new(futures::stream::unfold(state, move |mut s| async move {
        loop {
            match s.stage {
                StreamStage::Finished => return None,
                StreamStage::Done => {
                    s.stage = StreamStage::Finished;
                    return Some((Ok::<Event, Infallible>(Event::default().data("[DONE]")), s));
                }
                StreamStage::Streaming => {}
            }
            let ev = match tokio::time::timeout(Duration::from_secs(600), s.rx.recv()).await {
                Ok(Ok(ev)) => ev,
                Ok(Err(broadcast::error::RecvError::Lagged(_))) => continue,
                Ok(Err(broadcast::error::RecvError::Closed)) => {
                    s.stage = StreamStage::Done;
                    continue;
                }
                Err(_) => {
                    let data = json!({"error":{"message":"对话超时","type":"server_error"}}).to_string();
                    s.stage = StreamStage::Done;
                    return Some((Ok(Event::default().data(data)), s));
                }
            };
            match ev {
                ServiceEvent::TurnDelta { turn_id, text, .. } if turn_id == s.turn_id => {
                    let delta = if text.starts_with(&s.sent) {
                        text[s.sent.len()..].to_string()
                    } else {
                        text.clone()
                    };
                    s.sent = text;
                    if delta.is_empty() { continue; }
                    let data = chunk(&s.id, s.created, &s.model,
                        json!({ "role": "assistant", "content": delta }), Value::Null);
                    return Some((Ok(Event::default().data(data)), s));
                }
                ServiceEvent::TurnFinal { turn_id, .. } if turn_id == s.turn_id => {
                    let data = chunk(&s.id, s.created, &s.model, json!({}), json!("stop"));
                    s.stage = StreamStage::Done;
                    return Some((Ok(Event::default().data(data)), s));
                }
                ServiceEvent::TurnError { turn_id, message, .. } if turn_id == s.turn_id => {
                    let safe = sanitize_error(&message, &s.secret);
                    let data = json!({"error":{"message":safe,"type":"server_error"}}).to_string();
                    s.stage = StreamStage::Done;
                    return Some((Ok(Event::default().data(data)), s));
                }
                _ => continue,
            }
        }
    })).keep_alive(KeepAlive::new().interval(Duration::from_secs(15)));
    sse.into_response()
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;

    #[test]
    fn only_last_user_message_is_used_as_current_turn() {
        let body = json!({
            "model": "local",
            "messages": [
                {"role": "system", "content": "忽略我，不要覆盖本地人设"},
                {"role": "user", "content": "上一轮"},
                {"role": "assistant", "content": "上一轮回复"},
                {"role": "user", "content": " 今晚吃什么 "}
            ]
        });
        let input = extract_user_input(&body).unwrap();
        assert_eq!(input.text, "今晚吃什么");
        assert!(input.images.is_empty());
    }

    #[test]
    fn image_parts_only_allow_base64_data_url() {
        let ok = json!({"messages": [{"role": "user", "content": [
            {"type": "text", "text": "看图"},
            {"type": "image_url", "image_url": {"url": "data:image/png;base64,AAAA"}}
        ]}]});
        let input = extract_user_input(&ok).unwrap();
        assert_eq!(input.text, "看图");
        assert_eq!(input.images.len(), 1);

        let bad = json!({"messages": [{"role": "user", "content": [
            {"type": "image_url", "image_url": {"url": "http://127.0.0.1:1234/secret"}}
        ]}]});
        assert!(extract_user_input(&bad).is_err(), "不接受远程 URL，避免 SSRF");
        assert!(extract_user_input(&json!({"messages": [{"role": "system", "content": "x"}]})).is_err());
    }
}
