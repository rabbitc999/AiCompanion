//! 本地 HTTP/WS API（`--serve`）：给本地 GUI / 脚本对接。
//!
//! - 默认只绑 `127.0.0.1`，除 `/api/v1/health` 外全部要求 `Authorization: Bearer <token>`
//!   （WebSocket 可用 `?token=`，因为没有浏览器自定义头）；校验 Host 防 DNS rebinding。
//! - 成功统一 `{"data": ...}`，失败 `{"error": {"code","message"}}`，错误码复用内核口径。
//! - 事件经服务广播总线转发到 `/api/v1/ws`，按 topic 订阅。

use crate::config::ServerConfig;
use crate::qqbot::bind::QqLoginManager;
use crate::qqbot::QqHandle;
use crate::service::CompanionService;
use crate::weixin::bind::WxLoginManager;
use crate::weixin::WxHandle;
use axum::extract::ws::{Message, WebSocket, WebSocketUpgrade};
use axum::extract::{Path, Query, Request, State};
use axum::http::{header, Method, StatusCode};
use axum::middleware::{self, Next};
use axum::response::{Html, IntoResponse, Response};
use axum::routing::{get, patch, post};
use axum::{Json, Router};
use anyhow::{anyhow, Result};
use futures::{SinkExt, StreamExt};
use rand::RngCore;
use serde_json::{json, Value};
use std::collections::{HashMap, HashSet};
use std::sync::{Arc, RwLock};
use std::time::Instant;
use tokio::sync::Mutex as AsyncMutex;

mod login_pages;

/// 本地 API 的应用状态（可 Clone，内部全是 Arc / 小配置）。
#[derive(Clone)]
pub struct AppState {
    pub service: Arc<CompanionService>,
    pub cfg: ServerConfig,
    pub token: String,
    /// QQ 通道句柄：启动时带入，或浏览器扫码绑定成功后热启动写入。
    pub qq: Arc<RwLock<Option<Arc<QqHandle>>>>,
    /// 微信通道句柄：同上。
    pub weixin: Arc<RwLock<Option<Arc<WxHandle>>>>,
    /// 当前浏览器 QQ 扫码绑定会话。
    pub qq_login: Arc<AsyncMutex<Option<QqLoginManager>>>,
    /// 当前浏览器微信扫码登录会话。
    pub wx_login: Arc<AsyncMutex<Option<WxLoginManager>>>,
    pub started: Instant,
    pub token_file: std::path::PathBuf,
}

impl AppState {
    fn qq_handle(&self) -> Option<Arc<QqHandle>> {
        self.qq.read().ok().and_then(|g| g.clone())
    }
    fn wx_handle(&self) -> Option<Arc<WxHandle>> {
        self.weixin.read().ok().and_then(|g| g.clone())
    }
    fn set_qq(&self, h: Arc<QqHandle>) {
        if let Ok(mut g) = self.qq.write() { *g = Some(h); }
    }
    fn set_wx(&self, h: Arc<WxHandle>) {
        if let Ok(mut g) = self.weixin.write() { *g = Some(h); }
    }
    fn clear_qq(&self) {
        if let Ok(mut g) = self.qq.write() { *g = None; }
    }
    fn clear_wx(&self) {
        if let Ok(mut g) = self.weixin.write() { *g = None; }
    }
}

/// 从配置 / 数据目录解析 token：配置给了就用；否则读 `data_dir/server_token`；没有就随机生成并写入。
pub fn resolve_token(service: &CompanionService, cfg: &ServerConfig) -> Result<(String, std::path::PathBuf)> {
    let path = service.data_dir().join("server_token");
    if !cfg.token.trim().is_empty() {
        return Ok((cfg.token.trim().to_string(), path));
    }
    if let Ok(existing) = std::fs::read_to_string(&path) {
        let t = existing.trim().to_string();
        if !t.is_empty() {
            return Ok((t, path));
        }
    }
    let mut bytes = [0u8; 24];
    rand::thread_rng().fill_bytes(&mut bytes);
    let token: String = bytes.iter().map(|b| format!("{b:02x}")).collect();
    std::fs::write(&path, &token)?;
    #[cfg(unix)]
    {
        use std::os::unix::fs::PermissionsExt;
        let _ = std::fs::set_permissions(&path, std::fs::Permissions::from_mode(0o600));
    }
    Ok((token, path))
}

fn ok(data: Value) -> Response {
    (StatusCode::OK, Json(json!({ "data": data }))).into_response()
}

fn ok_status(status: StatusCode, data: Value) -> Response {
    (status, Json(json!({ "data": data }))).into_response()
}

fn err(status: StatusCode, code: &str, message: impl Into<String>) -> Response {
    (status, Json(json!({ "error": { "code": code, "message": message.into() } }))).into_response()
}

fn internal(e: impl std::fmt::Display) -> Response {
    err(StatusCode::INTERNAL_SERVER_ERROR, "INTERNAL", e.to_string())
}

/// 路径参数里可能带 `@` / 中文；axum 已做 percent-decoding。
fn host_allowed(host: &str, st: &AppState) -> bool {
    let hostname = host.rsplit_once(':').map(|(h, _)| h).unwrap_or(host).trim_matches('[').trim_matches(']');
    if matches!(hostname, "127.0.0.1" | "localhost" | "::1") {
        return true;
    }
    let bind = st.cfg.bind.trim();
    !matches!(bind, "127.0.0.1" | "localhost" | "::1")
}

fn origin_allowed(origin: &str, st: &AppState) -> bool {
    let list = &st.cfg.cors_origins;
    if list.is_empty() {
        return origin.starts_with("http://localhost") || origin.starts_with("http://127.0.0.1")
            || origin == "tauri://localhost" || origin == "http://tauri.localhost";
    }
    list.iter().any(|o| o == "*" || o == origin)
}

/// 取 Origin 的 `host[:port]` 部分（小写，用于与 Host 头做同源比较）。
fn origin_authority(origin: &str) -> Option<String> {
    let rest = origin.strip_prefix("http://").or_else(|| origin.strip_prefix("https://"))?;
    let authority = rest.split('/').next().unwrap_or("");
    if authority.is_empty() { None } else { Some(authority.to_ascii_lowercase()) }
}

fn query_param(query: Option<&str>, key: &str) -> Option<String> {
    for pair in query?.split('&') {
        let (k, v) = pair.split_once('=').unwrap_or((pair, ""));
        if k == key {
            return Some(v.to_string());
        }
    }
    None
}

/// 认证 + Host/Origin 校验 + CORS 响应头，统一在一层里做。
async fn guard(State(st): State<AppState>, req: Request, next: Next) -> Response {
    let origin = req.headers().get(header::ORIGIN).and_then(|v| v.to_str().ok()).map(|s| s.to_string());
    let host_header = req.headers().get(header::HOST).and_then(|v| v.to_str().ok()).map(|s| s.to_string());
    if let Some(o) = &origin {
        // 允许同源（Origin 的 host:port 与 Host 一致）：非回环绑定用局域网 IP 打开页面时，
        // 同源 POST 的 Origin 不在默认 CORS 白名单里，但显然应当允许。
        let same_origin = origin_authority(o)
            .map(|a| host_header.as_deref().map(|h| a.eq_ignore_ascii_case(h)).unwrap_or(false))
            .unwrap_or(false);
        if !origin_allowed(o, &st) && !same_origin {
            return err(StatusCode::FORBIDDEN, "ORIGIN_FORBIDDEN", "origin not allowed");
        }
    }
    // 浏览器预检：放行且带 CORS 头（不带 token）。
    if req.method() == Method::OPTIONS {
        let mut resp = StatusCode::NO_CONTENT.into_response();
        if let Some(o) = &origin {
            let h = resp.headers_mut();
            if let Ok(v) = o.parse() { h.insert(header::ACCESS_CONTROL_ALLOW_ORIGIN, v); }
            h.insert(header::ACCESS_CONTROL_ALLOW_METHODS, "GET,POST,PATCH,DELETE,OPTIONS".parse().unwrap());
            h.insert(header::ACCESS_CONTROL_ALLOW_HEADERS, "authorization,content-type".parse().unwrap());
            h.insert(header::VARY, "Origin".parse().unwrap());
        }
        return resp;
    }
    if let Some(host) = req.headers().get(header::HOST).and_then(|v| v.to_str().ok()) {
        if !host_allowed(host, &st) {
            return err(StatusCode::FORBIDDEN, "HOST_FORBIDDEN", "host not allowed");
        }
    }
    let path = req.uri().path().to_string();
    if path != "/api/v1/health" {
        let header_tok = req.headers().get(header::AUTHORIZATION).and_then(|v| v.to_str().ok())
            .and_then(|s| s.strip_prefix("Bearer "));
        let query_tok = query_param(req.uri().query(), "token");
        let loopback_bind = matches!(st.cfg.bind.trim(), "127.0.0.1" | "localhost" | "::1");
        // 合并后的登录页：/ 为主入口，/qq 与 /weixin 兼容旧地址（同一页面，前端按路径/哈希选 Tab）
        let page_path = path == "/" || path == "/qq" || path == "/weixin";
        // 静态资源不含密钥，GET 免 token（仍经过 Host/Origin 校验）
        let asset_path = path == "/assets/login.js" || path == "/assets/login.css";
        // 浏览器页面与 WS 不能带自定义头，允许 ?token=；本机绑定（默认 127.0.0.1）时
        // 扫码登录页可直接打开，服务端在 HTML 里注入本机 token（Host/Origin 已校验，防 DNS rebinding）。
        let query_ok = (path == "/api/v1/ws" || page_path) && query_tok.as_deref() == Some(st.token.as_str());
        let page_loopback_ok = page_path && loopback_bind && req.method() == Method::GET;
        let asset_ok = asset_path && req.method() == Method::GET;
        let token_ok = header_tok == Some(st.token.as_str()) || query_ok || page_loopback_ok || asset_ok;
        if !token_ok {
            return err(StatusCode::UNAUTHORIZED, "UNAUTHORIZED", "missing or invalid token");
        }
    }
    let mut resp = next.run(req).await;
    if let Some(o) = &origin {
        let h = resp.headers_mut();
        if let Ok(v) = o.parse() { h.insert(header::ACCESS_CONTROL_ALLOW_ORIGIN, v); }
        h.insert(header::ACCESS_CONTROL_ALLOW_CREDENTIALS, "true".parse().unwrap());
        h.insert(header::VARY, "Origin".parse().unwrap());
    }
    resp
}

/// 构造应用路由（测试可直接用 `tower::ServiceExt::oneshot` 或绑本地端口）。
pub fn router(state: AppState) -> Router {
    Router::new()
        .route("/api/v1/health", get(health))
        .route("/api/v1/capabilities", get(capabilities))
        .route("/api/v1/characters", get(list_characters).post(create_character))
        .route("/api/v1/characters/:id", get(get_character).patch(patch_character).delete(delete_character))
        .route("/api/v1/characters/:id/duplicate", post(duplicate_character))
        .route("/api/v1/characters/:id/export", get(export_character))
        .route("/api/v1/characters/import", post(import_character))
        .route("/api/v1/conversations", get(list_conversations))
        .route("/api/v1/conversations/:id/messages", get(conversation_messages))
        .route("/api/v1/conversations/:id/turns", post(post_turn))
        .route("/api/v1/conversations/:id/reset", post(reset_conversation))
        .route("/api/v1/conversations/:id/abort", post(abort_conversation))
        .route("/api/v1/settings", get(get_settings).patch(patch_settings))
        .route("/api/v1/plugins", get(list_plugins))
        .route("/api/v1/plugins/:id", patch(patch_plugin))
        .route("/api/v1/qq/status", get(qq_status))
        .route("/api/v1/qq/bindings", get(qq_bindings))
        .route("/api/v1/qq/bindings/:peer_key", patch(qq_binding_update))
        .route("/api/v1/qq/config", get(get_qq_config).patch(patch_qq_config))
        .route("/api/v1/qq/login/start", post(qq_login_start))
        .route("/api/v1/qq/login/status", get(qq_login_status))
        .route("/api/v1/qq/logout", post(qq_logout))
        .route("/api/v1/weixin/status", get(weixin_status))
        .route("/api/v1/weixin/login/start", post(wx_login_start))
        .route("/api/v1/weixin/login/status", get(wx_login_status))
        .route("/api/v1/weixin/login/verifycode", post(wx_login_verify))
        .route("/api/v1/weixin/logout", post(wx_logout))
        .route("/", get(login_page))
        .route("/qq", get(login_page))
        .route("/weixin", get(login_page))
        .route("/assets/login.js", get(login_js))
        .route("/assets/login.css", get(login_css))
        .route("/api/v1/ws", get(ws_handler))
        .layer(middleware::from_fn_with_state(state.clone(), guard))
        .with_state(state)
}

/// 启动本地 API 服务，直到进程退出。`qq` 可为 `None`（只开 GUI API 不连机器人）。
pub async fn serve(service: Arc<CompanionService>, cfg: ServerConfig, qq: Option<Arc<QqHandle>>, weixin: Option<Arc<WxHandle>>) -> Result<()> {
    let (token, token_file) = resolve_token(&service, &cfg)?;
    let addr = format!("{}:{}", cfg.bind, cfg.port);
    let listener = tokio::net::TcpListener::bind(&addr).await
        .map_err(|e| anyhow!("本地 API 绑定 {addr} 失败：{e}"))?;
    let local = listener.local_addr()?;
    eprintln!("[api] listening on http://{local}");
    eprintln!("[api] token file: {}", token_file.display());
    if matches!(cfg.bind.trim(), "127.0.0.1" | "localhost" | "::1") {
        eprintln!("[api] 浏览器扫码登录页: http://{local}/");
    }
    let state = AppState {
        service,
        cfg,
        token,
        qq: Arc::new(RwLock::new(qq)),
        weixin: Arc::new(RwLock::new(weixin)),
        qq_login: Arc::new(AsyncMutex::new(None)),
        wx_login: Arc::new(AsyncMutex::new(None)),
        started: Instant::now(),
        token_file,
    };
    axum::serve(listener, router(state)).await?;
    Ok(())
}

// ---------------- handlers ----------------

async fn health(State(st): State<AppState>) -> Response {
    let qq_connected = st.qq_handle().map(|h| h.is_connected()).unwrap_or(false);
    let weixin_connected = st.wx_handle().map(|h| h.is_connected()).unwrap_or(false);
    ok(json!({
        "ok": true,
        "version": env!("CARGO_PKG_VERSION"),
        "uptime_secs": st.started.elapsed().as_secs(),
        "qq_connected": qq_connected,
        "weixin_connected": weixin_connected,
    }))
}

async fn capabilities(State(st): State<AppState>) -> Response {
    let display = st.service.display();
    ok(json!({
        "api_version": 1,
        "features": ["characters", "conversations", "settings", "plugins", "qq", "weixin", "ws_events", "images", "files"],
        "image_resolution": display.image_resolution,
        "max_bubbles": display.max_bubbles,
        "qq_enabled": st.qq_handle().is_some(),
        "weixin_enabled": st.wx_handle().is_some(),
    }))
}

async fn list_characters(State(st): State<AppState>, Query(q): Query<HashMap<String, String>>) -> Response {
    let include = q.get("include_qq").map(|v| v == "1" || v == "true").unwrap_or(false);
    match st.service.list_characters(include) {
        Ok(list) => ok(Value::Array(list)),
        Err(e) => internal(e),
    }
}

async fn create_character(State(st): State<AppState>, Json(body): Json<Value>) -> Response {
    let name = body.get("name").and_then(|v| v.as_str()).unwrap_or("").trim();
    let personality = body.get("personality").and_then(|v| v.as_object()).cloned();
    match st.service.create_character(name, personality) {
        Ok(v) => ok_status(StatusCode::CREATED, v),
        Err(e) => err(StatusCode::BAD_REQUEST, "INVALID", e.to_string()),
    }
}

async fn get_character(State(st): State<AppState>, Path(id): Path<String>) -> Response {
    match st.service.get_character(&id) {
        Ok(v) => ok(v),
        Err(e) => err(StatusCode::NOT_FOUND, "NOT_FOUND", e.to_string()),
    }
}

async fn patch_character(State(st): State<AppState>, Path(id): Path<String>, Json(body): Json<Value>) -> Response {
    match st.service.patch_character(&id, &body) {
        Ok(v) => ok(v),
        Err(e) => err(StatusCode::BAD_REQUEST, "INVALID", e.to_string()),
    }
}

async fn delete_character(State(st): State<AppState>, Path(id): Path<String>) -> Response {
    match st.service.delete_character(&id) {
        Ok(()) => ok(json!({ "deleted": id })),
        Err(e) => err(StatusCode::BAD_REQUEST, "INVALID", e.to_string()),
    }
}

async fn duplicate_character(State(st): State<AppState>, Path(id): Path<String>, Json(body): Json<Value>) -> Response {
    let new_name = body.get("name").and_then(|v| v.as_str()).unwrap_or("").trim();
    if new_name.is_empty() {
        return err(StatusCode::BAD_REQUEST, "INVALID", "缺少新角色名 name");
    }
    match st.service.duplicate_character(&id, new_name) {
        Ok(v) => ok_status(StatusCode::CREATED, v),
        Err(e) => err(StatusCode::BAD_REQUEST, "INVALID", e.to_string()),
    }
}

/// 角色导出：返回统一角色 JSON 文件（查询参数 memory / relation / name 控制选项，默认不带记忆）。
async fn export_character(
    State(st): State<AppState>,
    Path(id): Path<String>,
    Query(q): Query<HashMap<String, String>>,
) -> Response {
    let flag = |key: &str, default: bool| q.get(key).map(|v| v == "1" || v == "true").unwrap_or(default);
    let opts = crate::transfer::ExportOptions {
        include_memory: flag("memory", false),
        include_relation: flag("relation", true),
        include_name: flag("name", true),
    };
    match st.service.export_character(&id, &opts) {
        Ok(text) => {
            let mut headers = axum::http::HeaderMap::new();
            headers.insert(header::CONTENT_TYPE, axum::http::HeaderValue::from_static("application/json; charset=utf-8"));
            headers.insert(header::CONTENT_DISPOSITION, axum::http::HeaderValue::from_static("attachment; filename=\"character.character.json\""));
            (StatusCode::OK, headers, text).into_response()
        }
        Err(e) => err(StatusCode::NOT_FOUND, "NOT_FOUND", e.to_string()),
    }
}

/// 角色导入：请求体是导出的角色 JSON 文本；可选查询参数 `name` 覆盖角色名。
async fn import_character(
    State(st): State<AppState>,
    Query(q): Query<HashMap<String, String>>,
    body: String,
) -> Response {
    let name_override = q.get("name").map(|s| s.trim()).filter(|s| !s.is_empty());
    match st.service.import_character(&body, name_override) {
        Ok(v) => ok_status(StatusCode::CREATED, v),
        Err(e) => err(StatusCode::BAD_REQUEST, "INVALID", e.to_string()),
    }
}

async fn list_conversations(State(st): State<AppState>) -> Response {
    let mut out = Vec::new();
    let dirs = match st.service.store.list_characters() {
        Ok(d) => d,
        Err(e) => return internal(e),
    };
    for id in dirs {
        if id == "qqBot" || id == "qqGroup" { continue; }
        let profile = match st.service.store.load_companion(&id) { Ok(p) => p, Err(_) => continue };
        let session = st.service.store.load_session(&id).unwrap_or_default();
        let meta = st.service.instance_meta(&id);
        let channel = meta.as_ref().and_then(|m| m.get("channel")).and_then(|c| c.as_str()).unwrap_or("local");
        let summary_preview: String = session.summary.chars().take(80).collect();
        let updated_at = session.messages.last().and_then(|m| m.get("at")).and_then(|v| v.as_i64());
        out.push(json!({
            "id": id,
            "channel": channel,
            "character": profile.name,
            "template": meta.as_ref().and_then(|m| m.get("template")),
            "peer_hash": meta.as_ref().and_then(|m| m.get("peer_hash")),
            "summary_preview": summary_preview,
            "message_count": session.messages.len(),
            "updated_at": updated_at,
        }));
    }
    ok(Value::Array(out))
}

async fn conversation_messages(
    State(st): State<AppState>,
    Path(id): Path<String>,
    Query(q): Query<HashMap<String, String>>,
) -> Response {
    let before = q.get("before").and_then(|v| v.parse::<usize>().ok());
    let limit = q.get("limit").and_then(|v| v.parse::<usize>().ok()).unwrap_or(40);
    match st.service.messages_page(&id, before, limit) {
        Ok(v) => ok(v),
        Err(e) => err(StatusCode::NOT_FOUND, "NOT_FOUND", e.to_string()),
    }
}

async fn post_turn(State(st): State<AppState>, Path(id): Path<String>, Json(body): Json<Value>) -> Response {
    // QQ 克隆实例带 meta（只读）；本地基础角色才允许从 GUI 本地发。
    if st.service.instance_meta(&id).is_some() {
        return err(StatusCode::CONFLICT, "READ_ONLY_CHANNEL", "QQ 会话首版只读，不能从本地代发");
    }
    let text = body.get("text").and_then(|v| v.as_str()).unwrap_or("").trim().to_string();
    if text.is_empty() {
        return err(StatusCode::BAD_REQUEST, "INVALID", "text 不能为空");
    }
    match st.service.start_turn(&id, text).await {
        Ok(turn_id) => ok_status(StatusCode::ACCEPTED, json!({
            "accepted": true, "conversation": id, "turn_id": turn_id
        })),
        Err(e) => err(StatusCode::NOT_FOUND, "NOT_FOUND", e.to_string()),
    }
}

async fn reset_conversation(State(st): State<AppState>, Path(id): Path<String>) -> Response {
    match st.service.reset(&id).await {
        Ok(()) => ok(json!({ "reset": true, "conversation": id })),
        Err(e) => err(StatusCode::NOT_FOUND, "NOT_FOUND", e.to_string()),
    }
}

async fn abort_conversation(State(st): State<AppState>, Path(id): Path<String>) -> Response {
    let busy = st.service.abort(&id).await;
    ok(json!({ "aborted": busy, "conversation": id }))
}

async fn get_settings(State(st): State<AppState>) -> Response {
    match serde_json::to_value(st.service.settings()) {
        Ok(v) => ok(v),
        Err(e) => internal(e),
    }
}

async fn patch_settings(State(st): State<AppState>, Json(body): Json<Value>) -> Response {
    if !body.is_object() {
        return err(StatusCode::BAD_REQUEST, "INVALID", "body 必须是 JSON 对象");
    }
    match st.service.patch_settings(&body).await {
        Ok(v) => match serde_json::to_value(v) { Ok(v) => ok(v), Err(e) => internal(e) },
        Err(e) => err(StatusCode::BAD_REQUEST, "INVALID", e.to_string()),
    }
}

async fn list_plugins(State(st): State<AppState>) -> Response {
    match st.service.list_plugins() {
        Ok(list) => ok(Value::Array(list)),
        Err(e) => internal(e),
    }
}

async fn patch_plugin(State(st): State<AppState>, Path(id): Path<String>, Json(body): Json<Value>) -> Response {
    let enabled = match body.get("enabled").and_then(|v| v.as_bool()) {
        Some(b) => b,
        None => return err(StatusCode::BAD_REQUEST, "INVALID", "缺少布尔字段 enabled"),
    };
    match st.service.set_plugin_enabled(&id, enabled) {
        Ok(()) => ok(json!({ "id": id, "enabled": enabled })),
        Err(e) => internal(e),
    }
}

async fn qq_status(State(st): State<AppState>) -> Response {
    match st.qq_handle() {
        Some(h) => ok(h.status_json()),
        None => ok(json!({
            "enabled": false, "connected": false, "app_id_masked": "",
            "bindings": 0, "notice": "QQ 机器人未启动：可打开 /qq?token=... 扫码绑定"
        })),
    }
}

async fn qq_bindings(State(st): State<AppState>) -> Response {
    match st.qq_handle() {
        Some(h) => ok(Value::Array(h.bindings_list())),
        None => ok(Value::Array(vec![])),
    }
}

async fn qq_binding_update(State(st): State<AppState>, Path(peer_key): Path<String>, Json(body): Json<Value>) -> Response {
    match st.qq_handle() {
        Some(h) => match h.bindings_update(&peer_key, &body) {
            Ok(v) => ok(v),
            Err(e) => err(StatusCode::BAD_REQUEST, "INVALID", e.to_string()),
        },
        None => err(StatusCode::CONFLICT, "QQ_DISABLED", "QQ 机器人未启动"),
    }
}

async fn get_qq_config(State(st): State<AppState>) -> Response {
    match serde_json::to_value(st.service.display()) {
        Ok(v) => ok(v),
        Err(e) => internal(e),
    }
}

async fn weixin_status(State(st): State<AppState>) -> Response {
    match st.wx_handle() {
        Some(h) => ok(h.status_json()),
        None => ok(json!({
            "enabled": false, "connected": false,
            "notice": "微信通道未启动：先 --wx-bind 扫码登录，或打开 /weixin?token=... 浏览器扫码登录"
        })),
    }
}

// ---------------- 浏览器扫码登录（QQ / 微信） ----------------

fn render_login_page(template: &str, st: &AppState) -> Html<String> {
    // 只在默认回环绑定时把本机 token 内联进页面（供扫码页直接使用）；非回环绑定要求 ?token=。
    let loopback_bind = matches!(st.cfg.bind.trim(), "127.0.0.1" | "localhost" | "::1");
    let token_js = if loopback_bind {
        // 转义 < > &，防止自定义 token 里出现 </script> 提前闭合内联脚本
        serde_json::to_string(&st.token).unwrap_or_else(|_| "\"\"".into())
            .replace('<', "\\u003c").replace('>', "\\u003e").replace('&', "\\u0026")
    } else {
        "\"\"".into()
    };
    Html(template.replace("__TOKEN_JSON__", &token_js))
}
async fn login_page(State(st): State<AppState>) -> Html<String> { render_login_page(login_pages::LOGIN_HTML, &st) }

/// `/assets/login.js`：由 `cli/web/login.ts` 构建出的静态脚本（免 token，内容固定）。
async fn login_js() -> Response {
    (
        [
            (header::CONTENT_TYPE, "application/javascript; charset=utf-8"),
            (header::CACHE_CONTROL, "no-store"),
        ],
        login_pages::LOGIN_JS,
    ).into_response()
}

/// `/assets/login.css`：由 `cli/web/login.css` 构建出的静态样式（免 token，内容固定）。
async fn login_css() -> Response {
    (
        [
            (header::CONTENT_TYPE, "text/css; charset=utf-8"),
            (header::CACHE_CONTROL, "no-store"),
        ],
        login_pages::LOGIN_CSS,
    ).into_response()
}

async fn qq_login_start(State(st): State<AppState>, Query(q): Query<HashMap<String, String>>) -> Response {
    let force = q.get("force").map(|v| v == "1" || v == "true").unwrap_or(false);
    {
        let guard = st.qq_login.lock().await;
        if let Some(mgr) = guard.as_ref() {
            let v = mgr.view().await;
            if v.get("finished").and_then(|x| x.as_bool()) == Some(false) && !force {
                return ok(v);
            }
            // 重新生成 / 旧会话已结束：先取消后台轮询，避免旧任务事后写凭据
            mgr.cancel();
        }
    }
    match QqLoginManager::start_new(st.service.data_dir().to_path_buf(), "AiCompanion".into()).await {
        Ok(mgr) => {
            let v = mgr.view().await;
            let mut guard = st.qq_login.lock().await;
            if let Some(old) = guard.take() { old.cancel(); }
            *guard = Some(mgr);
            ok(v)
        }
        Err(e) => err(StatusCode::BAD_GATEWAY, "QQ_LOGIN_START", format!("申请 QQ 登录二维码失败：{e:#}")),
    }
}

/// 把视图改成「登录完成」终态（不再携带二维码）。
fn mark_login_confirmed(view: &mut Value) {
    view["active"] = json!(false);
    view["finished"] = json!(true);
    view["status"] = json!("confirmed");
    view["message"] = json!("登录完成");
    view["has_qr"] = json!(false);
    view["qr_svg"] = Value::Null;
    view["qr_url"] = Value::Null;
    view["verify_required"] = json!(false);
}

async fn qq_login_status(State(st): State<AppState>) -> Response {
    let view_opt = {
        let guard = st.qq_login.lock().await;
        match guard.as_ref() {
            Some(m) => Some(m.view().await),
            None => None,
        }
    };
    let mut view = view_opt.unwrap_or_else(|| json!({
        "active": false, "finished": true, "status": "idle", "message": "尚未发起扫码绑定"
    }));
    // 正在走新的扫码流程（例如已登录后点「重新登录」）：保持二维码视图，不抢改成登录完成
    let login_active = view.get("active").and_then(|v| v.as_bool()).unwrap_or(false);
    if login_active {
        if let Some(h) = st.qq_handle() {
            view["channel_started"] = json!(true);
            view["connected"] = json!(h.is_connected());
        }
        return ok(view);
    }
    let manager_confirmed = view.get("status").and_then(|s| s.as_str()) == Some("confirmed");
    let eff = st.service.effective_qq_config();
    let has_creds = !eff.app_id.trim().is_empty() && !eff.app_secret.trim().is_empty();
    // 已登录后重新扫码换了机器人：停掉旧通道，按新凭据重启
    if manager_confirmed {
        if let Some(old) = st.qq_handle() {
            if old.app_id() != eff.app_id {
                old.shutdown().await;
                st.clear_qq();
            }
        }
    }
    match st.qq_handle() {
        Some(h) => {
            if manager_confirmed || has_creds {
                mark_login_confirmed(&mut view);
            }
            view["channel_started"] = json!(true);
            view["connected"] = json!(h.is_connected());
        }
        None => {
            if manager_confirmed || has_creds {
                match crate::qqbot::start(st.service.clone()).await {
                    Ok(h) => {
                        let connected = h.is_connected();
                        st.set_qq(h);
                        mark_login_confirmed(&mut view);
                        view["channel_started"] = json!(true);
                        view["connected"] = json!(connected);
                    }
                    Err(e) => {
                        if manager_confirmed {
                            mark_login_confirmed(&mut view);
                            view["channel_started"] = json!(false);
                            view["channel_error"] = json!(format!("{e:#}"));
                        } else {
                            view["status"] = json!("error");
                            view["finished"] = json!(true);
                            view["message"] = json!(format!("已有凭据但通道启动失败：{e:#}"));
                            view["qr_svg"] = Value::Null;
                        }
                    }
                }
            }
        }
    }
    ok(view)
}

async fn qq_logout(State(st): State<AppState>) -> Response {
    {
        let mut guard = st.qq_login.lock().await;
        if let Some(mgr) = guard.take() { mgr.cancel(); }
    }
    if let Some(h) = st.qq_handle() {
        h.shutdown().await;
        st.clear_qq();
    }
    crate::qqbot::bind::remove_credentials(st.service.data_dir());
    ok(json!({ "logged_out": true }))
}

async fn wx_login_start(State(st): State<AppState>, Query(q): Query<HashMap<String, String>>) -> Response {
    let force = q.get("force").map(|v| v == "1" || v == "true").unwrap_or(false);
    {
        let guard = st.wx_login.lock().await;
        if let Some(mgr) = guard.as_ref() {
            let v = mgr.view().await;
            if v.get("finished").and_then(|x| x.as_bool()) == Some(false) && !force {
                return ok(v);
            }
            mgr.cancel();
        }
    }
    match WxLoginManager::start_new(st.service.data_dir().to_path_buf(), st.service.config.weixin.base_url.clone()).await {
        Ok(mgr) => {
            let v = mgr.view().await;
            let mut guard = st.wx_login.lock().await;
            if let Some(old) = guard.take() { old.cancel(); }
            *guard = Some(mgr);
            ok(v)
        }
        Err(e) => err(StatusCode::BAD_GATEWAY, "WX_LOGIN_START", format!("申请微信登录二维码失败：{e:#}")),
    }
}

async fn wx_login_status(State(st): State<AppState>) -> Response {
    let view_opt = {
        let guard = st.wx_login.lock().await;
        match guard.as_ref() {
            Some(m) => Some(m.view().await),
            None => None,
        }
    };
    let mut view = view_opt.unwrap_or_else(|| json!({
        "active": false, "finished": true, "status": "idle", "message": "尚未发起微信扫码登录"
    }));
    let login_active = view.get("active").and_then(|v| v.as_bool()).unwrap_or(false);
    if login_active {
        if let Some(h) = st.wx_handle() {
            view["channel_started"] = json!(true);
            view["connected"] = json!(h.is_connected());
        }
        return ok(view);
    }
    let manager_confirmed = view.get("status").and_then(|s| s.as_str()) == Some("confirmed");
    let creds = crate::weixin::bind::load_credentials(st.service.data_dir());
    let has_creds = creds.is_some() || std::env::var("WEIXIN_BOT_TOKEN").map(|v| !v.trim().is_empty()).unwrap_or(false);
    if manager_confirmed {
        if let Some(new_creds) = &creds {
            if let Some(old) = st.wx_handle() {
                if !old.uses_token(&new_creds.bot_token) {
                    old.shutdown().await;
                    st.clear_wx();
                }
            }
        }
    }
    match st.wx_handle() {
        Some(h) => {
            if manager_confirmed || has_creds {
                mark_login_confirmed(&mut view);
            }
            view["channel_started"] = json!(true);
            view["connected"] = json!(h.is_connected());
        }
        None => {
            if manager_confirmed || has_creds {
                match crate::weixin::start(st.service.clone()).await {
                    Ok(h) => {
                        let connected = h.is_connected();
                        st.set_wx(h);
                        mark_login_confirmed(&mut view);
                        view["channel_started"] = json!(true);
                        view["connected"] = json!(connected);
                    }
                    Err(e) => {
                        if manager_confirmed {
                            mark_login_confirmed(&mut view);
                            view["channel_started"] = json!(false);
                            view["channel_error"] = json!(format!("{e:#}"));
                        } else {
                            view["status"] = json!("error");
                            view["finished"] = json!(true);
                            view["message"] = json!(format!("已有凭据但通道启动失败：{e:#}"));
                            view["qr_svg"] = Value::Null;
                        }
                    }
                }
            }
        }
    }
    ok(view)
}

async fn wx_login_verify(State(st): State<AppState>, Json(body): Json<Value>) -> Response {
    let code = body.get("code").and_then(|v| v.as_str()).unwrap_or("");
    let mgr = { st.wx_login.lock().await.clone() };
    let Some(mgr) = mgr else {
        return err(StatusCode::CONFLICT, "WX_LOGIN_NONE", "没有进行中的微信登录");
    };
    match mgr.submit_verify_code(code).await {
        Ok(v) => ok(v),
        Err(e) => err(StatusCode::BAD_REQUEST, "INVALID", e.to_string()),
    }
}

async fn wx_logout(State(st): State<AppState>) -> Response {
    {
        let mut guard = st.wx_login.lock().await;
        if let Some(mgr) = guard.take() { mgr.cancel(); }
    }
    if let Some(h) = st.wx_handle() {
        h.shutdown().await;
        st.clear_wx();
    }
    let data_dir = st.service.data_dir();
    crate::weixin::bind::remove_credentials(data_dir);
    // 同时清掉 getupdates 游标：换绑微信账号时不沿用旧账号的轮询位置
    let _ = std::fs::remove_file(data_dir.join("weixin").join("updates-buf.json"));
    ok(json!({ "logged_out": true }))
}

async fn patch_qq_config(State(st): State<AppState>, Json(body): Json<Value>) -> Response {
    match st.service.patch_display(&body) {
        Ok(cfg) => match serde_json::to_value(cfg) { Ok(v) => ok(v), Err(e) => internal(e) },
        Err(e) => err(StatusCode::BAD_REQUEST, "INVALID", e.to_string()),
    }
}

async fn ws_handler(State(st): State<AppState>, ws: WebSocketUpgrade) -> Response {
    ws.on_upgrade(move |socket| ws_loop(socket, st))
}

async fn ws_loop(socket: WebSocket, st: AppState) {
    let (mut sink, mut stream) = socket.split();
    let hello = json!({ "type": "hello", "server_version": env!("CARGO_PKG_VERSION"), "token_ok": true });
    if sink.send(Message::Text(hello.to_string())).await.is_err() { return; }
    let mut rx = st.service.subscribe();
    let mut topics: HashSet<String> = HashSet::new();

    loop {
        tokio::select! {
            incoming = stream.next() => {
                match incoming {
                    Some(Ok(Message::Text(txt))) => {
                        if let Ok(v) = serde_json::from_str::<Value>(&txt) {
                            match v.get("op").and_then(|o| o.as_str()) {
                                Some("subscribe") => {
                                    topics.clear();
                                    if let Some(arr) = v.get("topics").and_then(|t| t.as_array()) {
                                        for t in arr.iter().filter_map(|x| x.as_str()) {
                                            topics.insert(t.to_string());
                                        }
                                    }
                                    let reply = json!({ "type": "subscribed", "topics": topics.iter().cloned().collect::<Vec<_>>() });
                                    if sink.send(Message::Text(reply.to_string())).await.is_err() { break; }
                                }
                                Some("unsubscribe") => {
                                    topics.clear();
                                }
                                Some("ping") => {
                                    let reply = json!({ "type": "pong" });
                                    if sink.send(Message::Text(reply.to_string())).await.is_err() { break; }
                                }
                                _ => {}
                            }
                        }
                    }
                    Some(Ok(Message::Close(_))) | None => break,
                    Some(Ok(_)) => {}
                    Some(Err(_)) => break,
                }
            }
            ev = rx.recv() => {
                match ev {
                    Ok(e) => {
                        let topic = e.topic();
                        let matched = topics.iter().any(|t| {
                            t == "*" || *t == topic
                                || (t.ends_with(":*") && topic.starts_with(&t[..t.len() - 1]))
                        });
                        if matched {
                            let mut v = e.to_json();
                            v["v"] = json!(1);
                            if sink.send(Message::Text(v.to_string())).await.is_err() { break; }
                        }
                    }
                    Err(tokio::sync::broadcast::error::RecvError::Lagged(_)) => continue,
                    Err(_) => break,
                }
            }
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::config::Config;

    fn test_service() -> (Arc<CompanionService>, tempfile::TempDir) {
        let dir = tempfile::tempdir().unwrap();
        let mut cfg = Config::default();
        cfg.app.data_dir = dir.path().to_string_lossy().to_string();
        cfg.api.api_key = "sk-test".into();
        cfg.server.bind = "127.0.0.1".into();
        cfg.server.port = 0;
        let service = CompanionService::new(cfg).unwrap();
        (service, dir)
    }

    async fn spawn_api(service: Arc<CompanionService>, cfg: ServerConfig) -> String {
        let (token, token_file) = resolve_token(&service, &cfg).unwrap();
        let state = AppState {
            service,
            cfg,
            token,
            qq: Arc::new(RwLock::new(None)),
            weixin: Arc::new(RwLock::new(None)),
            qq_login: Arc::new(AsyncMutex::new(None)),
            wx_login: Arc::new(AsyncMutex::new(None)),
            started: Instant::now(),
            token_file,
        };
        let listener = tokio::net::TcpListener::bind("127.0.0.1:0").await.unwrap();
        let addr = listener.local_addr().unwrap();
        let app = router(state);
        tokio::spawn(async move { let _ = axum::serve(listener, app).await; });
        format!("http://{addr}")
    }

    #[tokio::test]
    async fn health_is_public_but_other_routes_need_token() {
        let (svc, _dir) = test_service();
        let mut cfg = ServerConfig::default();
        cfg.token = "tok-test".into();
        let base = spawn_api(svc.clone(), cfg.clone()).await;
        let client = reqwest::Client::new();
        let r = client.get(format!("{base}/api/v1/health")).send().await.unwrap();
        assert_eq!(r.status(), 200);
        // 无 token → 401
        let r = client.get(format!("{base}/api/v1/characters")).send().await.unwrap();
        assert_eq!(r.status(), 401);
        // 错 token → 401
        let r = client.get(format!("{base}/api/v1/characters"))
            .header("Authorization", "Bearer wrong").send().await.unwrap();
        assert_eq!(r.status(), 401);
        // 正确 token → 200
        let r = client.get(format!("{base}/api/v1/characters"))
            .header("Authorization", "Bearer tok-test").send().await.unwrap();
        assert_eq!(r.status(), 200);
        // 伪造 Host → 403
        let r = client.get(format!("{base}/api/v1/characters"))
            .header("Host", "evil.example")
            .header("Authorization", "Bearer tok-test").send().await.unwrap();
        assert_eq!(r.status(), 403);
    }

    #[tokio::test]
    async fn character_crud_and_patch_flow() {
        let (svc, _dir) = test_service();
        let mut cfg = ServerConfig::default();
        cfg.token = "tok-test".into();
        let base = spawn_api(svc, cfg).await;
        let client = reqwest::Client::new();
        let auth = "Bearer tok-test";

        let r = client.post(format!("{base}/api/v1/characters"))
            .header("Authorization", auth)
            .json(&json!({"name":"测试角色","personality":{"styles":["温柔"],"affinity":20}}))
            .send().await.unwrap();
        assert_eq!(r.status(), 201);
        let body: Value = r.json().await.unwrap();
        assert_eq!(body["data"]["name"], "测试角色");

        // 重名 → 400
        let r = client.post(format!("{base}/api/v1/characters"))
            .header("Authorization", auth).json(&json!({"name":"测试角色"})).send().await.unwrap();
        assert_eq!(r.status(), 400);

        // patch personality 合并写回
        let r = client.patch(format!("{base}/api/v1/characters/测试角色"))
            .header("Authorization", auth)
            .json(&json!({"personality":{"affinity":66}})).send().await.unwrap();
        assert_eq!(r.status(), 200);
        let body: Value = r.json().await.unwrap();
        assert_eq!(body["data"]["personality"]["affinity"], 66);
        assert_eq!(body["data"]["personality"]["styles"][0], "温柔");

        // 复制角色：人设照搬、消息不复制
        let r = client.post(format!("{base}/api/v1/characters/测试角色/duplicate"))
            .header("Authorization", auth).json(&json!({"name":"测试角色2"})).send().await.unwrap();
        assert_eq!(r.status(), 201);

        // 列表
        let r = client.get(format!("{base}/api/v1/characters"))
            .header("Authorization", auth).send().await.unwrap();
        let body: Value = r.json().await.unwrap();
        assert!(body["data"].as_array().unwrap().len() >= 2);

        // 删除
        let r = client.delete(format!("{base}/api/v1/characters/测试角色2"))
            .header("Authorization", auth).send().await.unwrap();
        assert_eq!(r.status(), 200);
    }

    #[tokio::test]
    async fn qq_config_patch_and_validation() {
        let (svc, _dir) = test_service();
        let mut cfg = ServerConfig::default();
        cfg.token = "tok-test".into();
        let base = spawn_api(svc, cfg).await;
        let client = reqwest::Client::new();
        let auth = "Bearer tok-test";

        let r = client.patch(format!("{base}/api/v1/qq/config"))
            .header("Authorization", auth)
            .json(&json!({"strip_trailing_punctuation":false,"max_bubbles":6,"image_resolution":"2k"}))
            .send().await.unwrap();
        assert_eq!(r.status(), 200);
        let body: Value = r.json().await.unwrap();
        assert_eq!(body["data"]["strip_trailing_punctuation"], false);
        assert_eq!(body["data"]["max_bubbles"], 6);
        assert_eq!(body["data"]["image_resolution"], "2K");

        // 非法分辨率 → 400
        let r = client.patch(format!("{base}/api/v1/qq/config"))
            .header("Authorization", auth)
            .json(&json!({"image_resolution":"8K"})).send().await.unwrap();
        assert_eq!(r.status(), 400);
    }

    #[tokio::test]
    async fn browser_login_pages_embed_token_and_idle_status() {
        let (svc, _dir) = test_service();
        let mut cfg = ServerConfig::default();
        cfg.token = "tok-test".into();
        let base = spawn_api(svc, cfg).await;
        let client = reqwest::Client::new();

        // 本机回环绑定：合并后的根页面可直接打开，token 内联在页面里（API 仍要求 Bearer）
        let r = client.get(format!("{base}/")).send().await.unwrap();
        assert_eq!(r.status(), 200);
        let html = r.text().await.unwrap();
        assert!(html.contains("QQ 机器人") && html.contains("微信 ClawBot") && html.contains("tok-test"));
        assert!(html.contains("/assets/login.js") && html.contains("/assets/login.css"));
        // 旧地址 /qq /weixin 仍然返回同一页（前端按路径选 Tab）
        let r = client.get(format!("{base}/qq")).send().await.unwrap();
        assert_eq!(r.status(), 200);
        assert!(r.text().await.unwrap().contains("扫码登录"));
        let r = client.get(format!("{base}/weixin")).send().await.unwrap();
        assert_eq!(r.status(), 200);
        // 静态 JS / CSS 独立文件（免 token）
        let r = client.get(format!("{base}/assets/login.js")).send().await.unwrap();
        assert_eq!(r.status(), 200);
        assert!(r.headers().get("content-type").unwrap().to_str().unwrap().contains("javascript"));
        let js = r.text().await.unwrap();
        assert!(js.contains("/api/v1/qq/login/status") && js.contains("/api/v1/weixin/login/status"));
        let r = client.get(format!("{base}/assets/login.css")).send().await.unwrap();
        assert_eq!(r.status(), 200);
        assert!(r.headers().get("content-type").unwrap().to_str().unwrap().contains("text/css"));
        // 伪造 Host 的页面请求被拒绝（防 DNS rebinding）
        let r = client.get(format!("{base}/")).header("Host", "evil.example").send().await.unwrap();
        assert_eq!(r.status(), 403);
        // 登录状态接口（idle）与无会话提交验证码
        let r = client.get(format!("{base}/api/v1/qq/login/status"))
            .header("Authorization", "Bearer tok-test").send().await.unwrap();
        let v: Value = r.json().await.unwrap();
        assert_eq!(v["data"]["status"], "idle");
        let r = client.get(format!("{base}/api/v1/weixin/login/status"))
            .header("Authorization", "Bearer tok-test").send().await.unwrap();
        let v: Value = r.json().await.unwrap();
        assert_eq!(v["data"]["status"], "idle");
        let r = client.post(format!("{base}/api/v1/weixin/login/verifycode"))
            .header("Authorization", "Bearer tok-test")
            .json(&json!({"code": "123456"})).send().await.unwrap();
        assert_eq!(r.status(), 409);
        let v: Value = r.json().await.unwrap();
        assert_eq!(v["error"]["code"], "WX_LOGIN_NONE");
        // 页面免 token 不代表 API 免 token
        let r = client.get(format!("{base}/api/v1/qq/login/status")).send().await.unwrap();
        assert_eq!(r.status(), 401);
    }

    #[tokio::test]
    async fn ws_hello_subscribe_and_event_delivery() {
        use tokio_tungstenite::tungstenite::Message as WsMsg;
        let (svc, _dir) = test_service();
        let mut cfg = ServerConfig::default();
        cfg.token = "tok-test".into();
        let base = spawn_api(svc.clone(), cfg).await;
        let ws_url = format!("{}/api/v1/ws?token=tok-test", base.replacen("http://", "ws://", 1));
        let (mut ws, _) = tokio_tungstenite::connect_async(&ws_url).await.unwrap();
        let hello = ws.next().await.unwrap().unwrap().into_text().unwrap();
        let v: Value = serde_json::from_str(&hello).unwrap();
        assert_eq!(v["type"], "hello");

        ws.send(WsMsg::Text(r#"{"op":"subscribe","topics":["settings","*"]}"#.into())).await.unwrap();
        let sub = ws.next().await.unwrap().unwrap().into_text().unwrap();
        let v: Value = serde_json::from_str(&sub).unwrap();
        assert_eq!(v["type"], "subscribed");

        ws.send(WsMsg::Text(r#"{"op":"ping"}"#.into())).await.unwrap();
        let pong = ws.next().await.unwrap().unwrap().into_text().unwrap();
        assert!(pong.contains("pong"));

        // 通过 HTTP 改设置，WS 应收到 settings.changed 事件
        let client = reqwest::Client::new();
        let r = client.patch(format!("{base}/api/v1/settings"))
            .header("Authorization", "Bearer tok-test")
            .json(&json!({"user_nickname":"小明"}))
            .send().await.unwrap();
        assert_eq!(r.status(), 200);
        let ev_text = tokio::time::timeout(std::time::Duration::from_secs(3), ws.next()).await.unwrap().unwrap().unwrap().into_text().unwrap();
        let ev: Value = serde_json::from_str(&ev_text).unwrap();
        assert_eq!(ev["type"], "settings.changed");
        assert_eq!(ev["keys"][0], "user_nickname");
    }

    #[tokio::test]
    async fn qq_clone_is_read_only_channel() {
        let (svc, _dir) = test_service();
        let mut cfg = ServerConfig::default();
        cfg.token = "tok-test".into();
        let base = spawn_api(svc.clone(), cfg).await;
        let instance = svc.ensure_qq_instance("app-test", "c2c", "user-openid-1").unwrap();
        assert!(instance.starts_with("qqBot@"));
        let client = reqwest::Client::new();
        let r = client.post(format!("{base}/api/v1/conversations/{instance}/turns"))
            .header("Authorization", "Bearer tok-test")
            .json(&json!({"text":"hi"})).send().await.unwrap();
        assert_eq!(r.status(), 409);
        let body: Value = r.json().await.unwrap();
        assert_eq!(body["error"]["code"], "READ_ONLY_CHANNEL");
        // include_qq=1 能看到克隆与模板；默认列表看不到
        let r = client.get(format!("{base}/api/v1/characters"))
            .header("Authorization", "Bearer tok-test").send().await.unwrap();
        let body: Value = r.json().await.unwrap();
        assert!(body["data"].as_array().unwrap().iter().all(|c| c["id"] != instance.as_str()));
    }
}
