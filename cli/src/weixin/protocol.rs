//! 微信 ClawBot（iLink）协议层：纯 HTTP/JSON 客户端。
//!
//! 对照 `dsh-weixin` 的 `src/ilink.mjs`（腾讯 ClawBot 官方通道，服务端 `https://ilinkai.weixin.qq.com`）：
//! - 头：`AuthorizationType: ilink_bot_token`、`X-WECHAT-UIN`（随机 uint32 十进制串的 base64）、
//!   `iLink-App-Id: bot`、`iLink-App-ClientVersion`、登录后 `Authorization: Bearer <bot_token>`；
//! - `getupdates` 长轮询收消息（游标 `get_updates_buf` 落盘）；
//! - `sendmessage` 发文本（带 `context_token`；`ret=-2` 指数退避重试）；
//! - 其它：`getconfig` / `sendtyping` / `msg/notifystart` / `msg/notifystop`；
//! - 登录：`get_bot_qrcode` + `get_qrcode_status`（见 [`super::bind`]）。

use anyhow::{anyhow, Context, Result};
use base64::Engine as _;
use rand::RngCore;
use serde::{Deserialize, Serialize};
use serde_json::{json, Value};
use std::time::Duration;

// ---- 协议常量与请求头 ----

/// iLink 默认服务端。
pub const DEFAULT_BASE_URL: &str = "https://ilinkai.weixin.qq.com";
/// 应用 id（固定 `bot`）。
pub const ILINK_APP_ID: &str = "bot";
/// 客户端版本：2.4.6 → `(2 << 16) | (4 << 8) | 6 = 132102`。
pub const ILINK_APP_CLIENT_VERSION: u32 = (2 << 16) | (4 << 8) | 6;
/// 通道版本字符串。
pub const CHANNEL_VERSION: &str = "2.4.6";
/// 长轮询默认超时。
pub const LONG_POLL_TIMEOUT_MS: u64 = 35_000;
/// 普通接口超时。
pub const API_TIMEOUT_MS: u64 = 15_000;
/// 默认 bot_agent 标识。
pub const DEFAULT_BOT_AGENT: &str = "AiCompanion Weixin Channel";

/// 随机 `X-WECHAT-UIN`：随机 uint32 的十进制字符串再 base64（对齐官方客户端）。
pub fn random_wechat_uin() -> String {
    let n = rand::thread_rng().next_u32();
    base64::engine::general_purpose::STANDARD.encode(n.to_string().as_bytes())
}

/// 生成随机 UUID（v4 形式，给 `sendmessage` 的 `client_id` 用）。
pub fn random_uuid() -> String {
    let mut b = [0u8; 16];
    rand::thread_rng().fill_bytes(&mut b);
    b[6] = (b[6] & 0x0f) | 0x40;
    b[8] = (b[8] & 0x3f) | 0x80;
    format!(
        "{:02x}{:02x}{:02x}{:02x}-{:02x}{:02x}-{:02x}{:02x}-{:02x}{:02x}-{:02x}{:02x}{:02x}{:02x}{:02x}{:02x}",
        b[0], b[1], b[2], b[3], b[4], b[5], b[6], b[7],
        b[8], b[9], b[10], b[11], b[12], b[13], b[14], b[15]
    )
}

/// 公共请求头。`token` 为空时不带 Authorization（登录接口用）。
pub fn build_headers(token: Option<&str>) -> Vec<(&'static str, String)> {
    let mut h = vec![
        ("Content-Type", "application/json".to_string()),
        ("AuthorizationType", "ilink_bot_token".to_string()),
        ("X-WECHAT-UIN", random_wechat_uin()),
        ("iLink-App-Id", ILINK_APP_ID.to_string()),
        ("iLink-App-ClientVersion", ILINK_APP_CLIENT_VERSION.to_string()),
    ];
    if let Some(t) = token.map(str::trim).filter(|t| !t.is_empty()) {
        h.push(("Authorization", format!("Bearer {t}")));
    }
    h
}

/// body 里的 `base_info`。
pub fn build_base_info(bot_agent: &str) -> Value {
    let agent: String = if bot_agent.trim().is_empty() { DEFAULT_BOT_AGENT } else { bot_agent }.chars().take(200).collect();
    json!({ "channel_version": CHANNEL_VERSION, "bot_agent": agent })
}

fn endpoint_url(base_url: &str, endpoint: &str) -> String {
    let base = base_url.trim_end_matches('/');
    format!("{base}/{endpoint}")
}

// ---- 入站消息归一化 ----

/// 微信图片引用（CDN 下载所需信息；`aes_key` 统一成 base64 形式，空=明文 CDN）。
#[derive(Debug, Clone, Serialize, Deserialize, Default)]
pub struct WxImageRef {
    #[serde(default)]
    pub encrypt_query_param: String,
    #[serde(default)]
    pub full_url: String,
    /// base64(16 字节 AES key) 或 base64(32 位 hex)；空串表示不加密。
    #[serde(default)]
    pub aes_key: String,
}

/// 归一化后的入站消息。
#[derive(Debug, Clone, Serialize, Deserialize, Default)]
pub struct WxInbound {
    pub from_user_id: String,
    pub to_user_id: String,
    pub context_token: Option<String>,
    pub text: String,
    pub voice_text: String,
    pub has_image: bool,
    /// 首张图片的下载信息（对齐 dsh-weixin `normalizeInboundMessages` 的 `image`）。
    #[serde(default)]
    pub image: Option<WxImageRef>,
    pub non_text_types: Vec<i64>,
}

impl WxInbound {
    /// 有效正文：文本优先，否则取语音转写。
    pub fn body_text(&self) -> String {
        let t = self.text.trim();
        if !t.is_empty() { t.to_string() } else { self.voice_text.trim().to_string() }
    }
}

/// 把 `getupdates` 响应归一化成简化的入站消息（对齐 dsh-weixin `normalizeInboundMessages`）。
pub fn normalize_inbound(resp: &Value) -> Vec<WxInbound> {
    let mut out = Vec::new();
    let Some(msgs) = resp.get("msgs").and_then(|m| m.as_array()) else { return out };
    for raw in msgs {
        let from = raw.get("from_user_id").and_then(|v| v.as_str()).unwrap_or("").to_string();
        let to = raw.get("to_user_id").and_then(|v| v.as_str()).unwrap_or("").to_string();
        let context_token = raw.get("context_token").and_then(|v| v.as_str()).filter(|s| !s.is_empty()).map(|s| s.to_string());
        let items = raw.get("item_list").and_then(|v| v.as_array()).cloned().unwrap_or_default();
        let mut texts = Vec::new();
        let mut voices = Vec::new();
        let mut non_text_types = Vec::new();
        let mut has_image = false;
        let mut image: Option<WxImageRef> = None;
        for it in &items {
            let ty = it.get("type").and_then(|v| v.as_i64()).unwrap_or(0);
            match ty {
                1 => {
                    if let Some(t) = it.pointer("/text_item/text").and_then(|v| v.as_str()) {
                        texts.push(t.to_string());
                    }
                }
                3 => {
                    if let Some(t) = it.pointer("/voice_item/text").and_then(|v| v.as_str()) {
                        if !t.trim().is_empty() { voices.push(t.to_string()); }
                    } else {
                        non_text_types.push(ty);
                    }
                }
                2 => {
                    has_image = true;
                    non_text_types.push(2);
                    // 只取首张图片的下载信息：media.encrypt_query_param / full_url / aes_key，
                    // aeskey（hex）优先级高于 media.aes_key（base64 或 base64(hex)）。
                    if image.is_none() {
                        if let Some(ii) = it.get("image_item") {
                            let media = ii.get("media").cloned().unwrap_or(Value::Null);
                            let enc = media.get("encrypt_query_param").and_then(|v| v.as_str()).unwrap_or("").to_string();
                            let full = media.get("full_url").and_then(|v| v.as_str()).unwrap_or("").to_string();
                            let hex_key = ii.get("aeskey").and_then(|v| v.as_str()).unwrap_or("").trim().to_string();
                            let aes_key = if !hex_key.is_empty() {
                                hex_to_base64(&hex_key).unwrap_or_default()
                            } else {
                                media.get("aes_key").and_then(|v| v.as_str()).unwrap_or("").to_string()
                            };
                            if !enc.is_empty() || !full.is_empty() {
                                image = Some(WxImageRef { encrypt_query_param: enc, full_url: full, aes_key });
                            }
                        }
                    }
                }
                other => { non_text_types.push(other); }
            }
        }
        if from.is_empty() { continue; }
        if texts.is_empty() && voices.is_empty() && non_text_types.is_empty() { continue; }
        out.push(WxInbound {
            from_user_id: from,
            to_user_id: to,
            context_token,
            text: texts.join("\n"),
            voice_text: voices.join("\n"),
            has_image,
            image,
            non_text_types,
        });
    }
    out
}

/// 16 进制字符串 → 字节 → base64（微信 `image_item.aeskey` 是 hex，统一转成 media.aes_key 的 base64 形式）。
fn hex_to_base64(hex: &str) -> Option<String> {
    let h = hex.trim();
    if h.len() % 2 != 0 || h.is_empty() || !h.bytes().all(|b| b.is_ascii_hexdigit()) { return None; }
    let mut bytes = Vec::with_capacity(h.len() / 2);
    for i in (0..h.len()).step_by(2) {
        bytes.push(u8::from_str_radix(&h[i..i + 2], 16).ok()?);
    }
    Some(base64::engine::general_purpose::STANDARD.encode(bytes))
}

// ---- 文本切分与登录凭据解析 ----

/// 按字符上限切分文本（优先在换行处切，切点不落在块首 1/4 内就硬切）。
pub fn chunk_text(text: &str, max: usize) -> Vec<String> {
    let limit = max.max(1);
    let mut out = Vec::new();
    let mut rest: Vec<char> = text.chars().collect();
    while rest.len() > limit {
        let window = &rest[..limit];
        let mut cut = window.iter().rposition(|&c| c == '\n').map(|i| i + 1).unwrap_or(limit);
        if cut < limit / 4 || cut == 0 { cut = limit; }
        out.push(rest[..cut].iter().collect());
        rest = rest[cut..].to_vec();
    }
    if !rest.is_empty() { out.push(rest.into_iter().collect()); }
    out
}

/// 登录/绑定响应解析：兼容 `bot_token` 与旧字段 `token`。
pub fn extract_token(status: &Value) -> Option<String> {
    status.get("bot_token").and_then(|v| v.as_str())
        .or_else(|| status.get("token").and_then(|v| v.as_str()))
        .map(|s| s.trim().to_string())
        .filter(|s| !s.is_empty())
}

// ---- iLink HTTP 客户端 ----

/// iLink HTTP 客户端（已登录态）。
#[derive(Clone)]
pub struct WxApi {
    /// HTTP 客户端；长轮询场景用 [`WxApi::with_poll_client`] 换更长超时。
    pub client: reqwest::Client,
    /// 服务端基址（登录返回的 `baseurl` 可覆盖默认值）。
    pub base_url: String,
    /// 登录凭据 `bot_token`，仅用于 `Authorization` 头（不进日志）。
    pub token: String,
    /// 客户端标识，写入 `base_info.bot_agent`。
    pub bot_agent: String,
}

impl WxApi {
    /// 构造已登录客户端；`client` 可注入（测试里用短超时）。
    pub fn new(base_url: impl Into<String>, token: impl Into<String>, bot_agent: impl Into<String>) -> Self {
        let client = reqwest::Client::builder()
            .timeout(Duration::from_millis(API_TIMEOUT_MS))
            .build()
            .unwrap_or_else(|_| reqwest::Client::new());
        Self { client, base_url: base_url.into(), token: token.into(), bot_agent: bot_agent.into() }
    }

    /// 带长轮询超时的客户端（`getupdates` 35 秒 + 5 秒余量）。
    pub fn with_poll_client(mut self, poll_timeout_ms: u64) -> Self {
        if let Ok(c) = reqwest::Client::builder()
            .timeout(Duration::from_millis(poll_timeout_ms + 5000))
            .build()
        {
            self.client = c;
        }
        self
    }

    async fn post(&self, endpoint: &str, body: &Value, timeout: Duration) -> Result<Value> {
        let url = endpoint_url(&self.base_url, endpoint);
        let mut req = self.client.post(&url).timeout(timeout);
        for (k, v) in build_headers(Some(&self.token)) { req = req.header(k, v); }
        let resp = req.json(body).send().await.context("请求 iLink 失败")?;
        let status = resp.status();
        let raw = resp.text().await.unwrap_or_default();
        if !status.is_success() {
            anyhow::bail!("iLink {endpoint} HTTP {status}: {}", raw.chars().take(200).collect::<String>());
        }
        serde_json::from_str(&raw).with_context(|| format!("解析 iLink {endpoint} 响应失败"))
    }

    /// `getupdates` 长轮询收消息。超时视为「本次无新消息」，返回空 `msgs` 与回传游标。
    pub async fn get_updates(&self, buf: &str, poll_timeout_ms: u64) -> Result<Value> {
        let timeout = Duration::from_millis(poll_timeout_ms + 5000);
        let url = endpoint_url(&self.base_url, "ilink/bot/getupdates");
        let body = json!({ "get_updates_buf": buf, "base_info": build_base_info(&self.bot_agent) });
        let mut req = self.client.post(&url).timeout(timeout);
        for (k, v) in build_headers(Some(&self.token)) { req = req.header(k, v); }
        match req.json(&body).send().await {
            Ok(resp) => {
                let status = resp.status();
                let raw = resp.text().await.unwrap_or_default();
                if !status.is_success() {
                    anyhow::bail!("iLink getupdates HTTP {status}: {}", raw.chars().take(200).collect::<String>());
                }
                Ok(serde_json::from_str(&raw).context("解析 getupdates 响应失败")?)
            }
            Err(e) if e.is_timeout() => {
                // 长轮询 35s 没新消息是正常超时。
                Ok(json!({ "ret": 0, "msgs": [], "get_updates_buf": buf }))
            }
            Err(e) => Err(e).context("iLink getupdates 网络失败"),
        }
    }

    /// 发送文本消息（带 `context_token`）。
    ///
    /// 限流（`ret=-2`）与下行静默丢弃（`ret=0` 但无 `message_id`）**不再原地退避硬重试**：
    /// 实测同一 token 等 5 分钟仍会被拒，只有新入站消息刷新 token / 风控解除后才恢复。
    /// 这里直接返回错误，由调用方交给 [crate::outbox::Outbox] 持久化暂存并按退避补发。
    /// 仅网络抖动做最多 2 次短重试。
    pub async fn send_message(&self, to_user_id: &str, text: &str, context_token: Option<&str>) -> Result<()> {
        let mut msg = json!({
            "from_user_id": "",
            "to_user_id": to_user_id,
            "client_id": random_uuid(),
            "message_type": 2,
            "message_state": 2,
            "item_list": if text.is_empty() { json!([]) } else { json!([{ "type": 1, "text_item": { "text": text } }]) },
        });
        if let Some(t) = context_token.filter(|t| !t.is_empty()) {
            msg["context_token"] = json!(t);
        }
        let body = json!({ "msg": msg, "base_info": build_base_info(&self.bot_agent) });
        let url = endpoint_url(&self.base_url, "ilink/bot/sendmessage");
        let mut last_err: Option<anyhow::Error> = None;
        for attempt in 1..=3 {
            let mut req = self.client.post(&url).timeout(Duration::from_millis(API_TIMEOUT_MS));
            for (k, v) in build_headers(Some(&self.token)) { req = req.header(k, v); }
            let result = match req.json(&body).send().await {
                Ok(resp) => {
                    let status = resp.status();
                    let raw = resp.text().await.unwrap_or_default();
                    if !status.is_success() {
                        Err(anyhow!("iLink sendmessage HTTP {status}: {}", raw.chars().take(200).collect::<String>()))
                    } else {
                        match serde_json::from_str::<Value>(&raw) {
                            Ok(v) => {
                                let ret = v.get("ret").and_then(|x| x.as_i64()).unwrap_or(0);
                                let errmsg = v.get("errmsg").and_then(|x| x.as_str()).unwrap_or("");
                                let message_id = v.get("message_id").and_then(|x| x.as_str()).unwrap_or("");
                if ret != 0 {
                    // ret=-2：每回合 10 条上限或坏 token；错误串里的 rate=true 供 outbox 分类
                    let rate = ret == -2 || errmsg.to_lowercase().contains("rate");
                    Err(anyhow!("iLink sendmessage ret={ret} errmsg={errmsg} rate={rate}"))
                } else if message_id.is_empty() {
                    // ret=0 但没有 message_id 表示服务端静默丢弃了这条下行消息，按风控处理
                    Err(anyhow!("iLink sendmessage ret=0 无 message_id（下行静默丢弃/风控）"))
                } else {
                                    Ok(())
                                }
                            }
                            Err(e) => Err(anyhow!("解析 sendmessage 响应失败：{e}")),
                        }
                    }
                }
                Err(e) => Err(anyhow!("iLink sendmessage 网络失败：{e}")),
            };
            match result {
                Ok(()) => return Ok(()),
                Err(e) => {
                    // 只对网络抖动做最多 2 次短重试；ret=-2 / 静默丢弃直接上抛给 outbox，
                    // 原地退避硬重试既救不回旧 context_token 又会拖住消息链路。
                    let retryable = attempt < 3 && e.to_string().contains("网络失败");
                    last_err = Some(e);
                    if retryable {
                        tokio::time::sleep(Duration::from_millis(1000 * attempt as u64)).await;
                    } else {
                        break;
                    }
                }
            }
        }
        Err(last_err.unwrap_or_else(|| anyhow!("iLink sendmessage 失败")))
    }

    /// 取配置（含 `typing_ticket`）。
    pub async fn get_config(&self, ilink_user_id: &str, context_token: Option<&str>) -> Result<Value> {
        let mut body = json!({ "ilink_user_id": ilink_user_id, "base_info": build_base_info(&self.bot_agent) });
        if let Some(t) = context_token.filter(|t| !t.is_empty()) { body["context_token"] = json!(t); }
        self.post("ilink/bot/getconfig", &body, Duration::from_millis(API_TIMEOUT_MS)).await
    }

    /// 输入态：status 1=开始输入 2=取消。
    pub async fn send_typing(&self, to_user_id: &str, typing_ticket: &str, status: i32) -> Result<()> {
        let body = json!({
            "ilink_user_id": to_user_id,
            "typing_ticket": typing_ticket,
            "status": status,
            "base_info": build_base_info(&self.bot_agent),
        });
        self.post("ilink/bot/sendtyping", &body, Duration::from_millis(API_TIMEOUT_MS)).await?;
        Ok(())
    }

    /// 上线通知（失败可忽略）。
    pub async fn notify_start(&self) -> Result<()> {
        let body = json!({ "base_info": build_base_info(&self.bot_agent) });
        self.post("ilink/bot/msg/notifystart", &body, Duration::from_millis(API_TIMEOUT_MS)).await?;
        Ok(())
    }

    /// 下线通知（失败可忽略）。
    pub async fn notify_stop(&self) -> Result<()> {
        let body = json!({ "base_info": build_base_info(&self.bot_agent) });
        self.post("ilink/bot/msg/notifystop", &body, Duration::from_millis(API_TIMEOUT_MS)).await?;
        Ok(())
    }
}

// ---- 单测 ----

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn headers_and_uin_shape() {
        let h = build_headers(Some("tok"));
        let map: std::collections::HashMap<_, _> = h.into_iter().collect();
        assert_eq!(map.get("AuthorizationType").map(String::as_str), Some("ilink_bot_token"));
        assert_eq!(map.get("iLink-App-Id").map(String::as_str), Some("bot"));
        assert_eq!(map.get("iLink-App-ClientVersion").map(String::as_str), Some("132102"));
        assert_eq!(map.get("Authorization").map(String::as_str), Some("Bearer tok"));
        // X-WECHAT-UIN 是 uint32 十进制串的 base64
        let uin = map.get("X-WECHAT-UIN").unwrap();
        let decoded = String::from_utf8(base64::engine::general_purpose::STANDARD.decode(uin).unwrap()).unwrap();
        assert!(decoded.parse::<u32>().is_ok());
        // 不带 token 时没有 Authorization
        let h2 = build_headers(None);
        assert!(h2.iter().all(|(k, _)| *k != "Authorization"));
        // uuid 形式
        let id = random_uuid();
        assert_eq!(id.len(), 36);
        assert_eq!(id.as_bytes()[14], b'4');
    }

    #[test]
    fn normalize_inbound_text_voice_image_and_filter() {
        let resp = json!({
            "msgs": [
                { "from_user_id": "u1@im.wechat", "to_user_id": "bot@im.bot", "context_token": "CTX1",
                  "item_list": [{ "type": 1, "text_item": { "text": "你好" } }] },
                { "from_user_id": "u2@im.wechat", "to_user_id": "bot@im.bot",
                  "item_list": [{ "type": 3, "voice_item": { "text": "语音转写" } }] },
                { "from_user_id": "u3@im.wechat", "to_user_id": "bot@im.bot",
                  "item_list": [{ "type": 2, "image_item": { "aeskey": "00112233445566778899aabbccddeeff", "media": { "encrypt_query_param": "ENC", "full_url": "https://cdn.example/x" } } }] },
                { "from_user_id": "u4@im.wechat", "to_user_id": "bot@im.bot", "item_list": [] },
                { "from_user_id": "", "to_user_id": "bot@im.bot", "item_list": [{ "type": 1, "text_item": { "text": "x" } }] }
            ]
        });
        let list = normalize_inbound(&resp);
        assert_eq!(list.len(), 3);
        assert_eq!(list[0].body_text(), "你好");
        assert_eq!(list[0].context_token.as_deref(), Some("CTX1"));
        assert_eq!(list[1].body_text(), "语音转写");
        assert!(list[2].has_image);
        assert_eq!(list[2].body_text(), "");
        let img = list[2].image.as_ref().expect("应解析出图片下载信息");
        assert_eq!(img.encrypt_query_param, "ENC");
        assert_eq!(img.full_url, "https://cdn.example/x");
        // hex aeskey 转成 base64（16 字节）
        assert_eq!(base64::engine::general_purpose::STANDARD.decode(&img.aes_key).unwrap(), vec![0x00,0x11,0x22,0x33,0x44,0x55,0x66,0x77,0x88,0x99,0xaa,0xbb,0xcc,0xdd,0xee,0xff]);
    }

    #[test]
    fn chunk_text_by_chars_and_newline() {
        let text = "第一行\n第二行\n第三行";
        let parts = chunk_text(text, 6);
        assert!(parts.len() >= 2);
        assert_eq!(parts.concat(), text);
        for p in &parts { assert!(p.chars().count() <= 6, "{p} 超限"); }
        // 短文本原样
        assert_eq!(chunk_text("hi", 10), vec!["hi".to_string()]);
        // emoji 不劈开（Rust char 层面）
        let parts = chunk_text("😀😀😀😀😀", 2);
        assert_eq!(parts, vec!["😀😀".to_string(), "😀😀".to_string(), "😀".to_string()]);
    }

    #[test]
    fn extract_token_variants() {
        assert_eq!(extract_token(&json!({"bot_token": "a"})), Some("a".into()));
        assert_eq!(extract_token(&json!({"token": "b"})), Some("b".into()));
        assert_eq!(extract_token(&json!({"bot_token": "  "})), None);
    }

    /// mock iLink：getupdates 回一条消息并回传新游标；sendmessage 第一次 ret=-2（交 outbox 暂存），第二次带 message_id 成功。
    #[tokio::test]
    async fn getupdates_and_sendmessage_rate_limit_surfaces_error() {
        use axum::{routing::post, Json, Router};
        use std::sync::atomic::{AtomicUsize, Ordering};
        use std::sync::Arc;
        let sends = Arc::new(AtomicUsize::new(0));
        let sends2 = sends.clone();
        let app = Router::new()
            .route("/ilink/bot/getupdates", post(|Json(body): Json<Value>| async move {
                let buf = body.get("get_updates_buf").and_then(|v| v.as_str()).unwrap_or("");
                assert_eq!(body.pointer("/base_info/channel_version").and_then(|v| v.as_str()), Some("2.4.6"));
                Json(json!({
                    "ret": 0,
                    "msgs": [{ "from_user_id": "u1@im.wechat", "to_user_id": "bot@im.bot", "context_token": "CTX",
                               "item_list": [{ "type": 1, "text_item": { "text": format!("buf={buf}") } }] }],
                    "get_updates_buf": "BUF-NEXT"
                }))
            }))
            .route("/ilink/bot/sendmessage", post(move |Json(body): Json<Value>| {
                let sends = sends2.clone();
                async move {
                    // 校验请求结构与 context_token
                    assert_eq!(body.pointer("/msg/to_user_id").and_then(|v| v.as_str()), Some("u1@im.wechat"));
                    assert_eq!(body.pointer("/msg/message_state").and_then(|v| v.as_i64()), Some(2));
                    assert_eq!(body.pointer("/msg/context_token").and_then(|v| v.as_str()), Some("CTX"));
                    assert!(body.pointer("/msg/item_list/0/text_item/text").is_some());
                    let n = sends.fetch_add(1, Ordering::SeqCst) + 1;
                    if n == 1 { Json(json!({ "ret": -2, "errmsg": "rate limit" })) }
                    else { Json(json!({ "ret": 0, "message_id": "MSG-1" })) }
                }
            }));
        let listener = tokio::net::TcpListener::bind("127.0.0.1:0").await.unwrap();
        let addr = listener.local_addr().unwrap();
        tokio::spawn(async move { let _ = axum::serve(listener, app).await; });
        let api = WxApi::new(format!("http://{addr}"), "tok", "test-agent");
        let updates = api.get_updates("BUF-0", 2000).await.unwrap();
        let msgs = normalize_inbound(&updates);
        assert_eq!(msgs[0].body_text(), "buf=BUF-0");
        assert_eq!(updates["get_updates_buf"], "BUF-NEXT");

        let err = api.send_message("u1@im.wechat", "你好", Some("CTX")).await.unwrap_err();
        assert_eq!(sends.load(Ordering::SeqCst), 1, "ret=-2 不应原地硬重试，交给 outbox 暂存");
        assert!(crate::outbox::classify_wx_error(&format!("{err:#}")) == crate::outbox::FailureKind::RateLimited { cooldown_secs: 60, reason: "wx频控" });
        api.send_message("u1@im.wechat", "你好", Some("CTX")).await.unwrap();
        assert_eq!(sends.load(Ordering::SeqCst), 2, "风控过后带 message_id 应成功");
    }
}
