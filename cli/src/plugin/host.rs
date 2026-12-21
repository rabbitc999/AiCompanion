//! Lua 侧宿主 API（`host_*`）与权限门控。
//!
//! 关键安全口径：权限对应的 host 函数只在 manifest 声明后才注册进 Lua 全局表，
//! 未声明的函数根本不存在，脚本调用直接 `attempt to call a nil value`。
//! 跨边界只传标量 / JSON 字符串——对齐原项目，插件用全局 `json` 模块拆包。
//!
//! API 命名与 ai-companion 的 HostApi 对齐：json / host_log + 分级 / host_now/millis/today/time /
//! host_setting / host_read_asset / host_kv_get/set / host_http。旧 `host_json_encode/decode` 保留兼容。

use crate::plugin::lua_json;
use crate::plugin::manifest::{host_allowed, network_hosts, Manifest};
use chrono::Local;
use mlua::{Lua, LuaSerdeExt, Result as LuaResult, Value};
use std::collections::HashMap;
use std::path::{Component, Path, PathBuf};
use std::sync::{Arc, Mutex};

/// 宿主环境：手机端由 Android bridge 提供的能力，CLI 用配置/环境变量降级。
///
/// PC 没有 GPS，位置改由配置里的经纬度提供（见 config.toml [host]）；
/// 密钥不进 Keystore，直接读环境变量；联网搜索走公共端点，无需额外 Key。
#[derive(Debug, Clone, Default)]
pub struct HostEnv {
    /// 经纬度与位置描述；lat/lon 为 0 表示未配置。
    pub latitude: f64,
    pub longitude: f64,
    pub location_description: String,
    /// 已缓存的天气渲染块（可选），为空时 host_weather 返回空串。
    pub weather: String,
    /// 密钥名 → 明文值（来自环境变量 AI_REPLY_SECRET_<KEY>）。
    pub secrets: HashMap<String, String>,
}

/// 插件私有 KV 存储：落盘到 <root>/.plugin-data/<id>.json，避免污染项目根。
#[derive(Debug, Clone)]
pub struct KvStore {
    root: PathBuf,
    plugin_id: String,
    data: Arc<Mutex<HashMap<String, String>>>,
}

impl KvStore {
    /// 以落盘根目录与插件 id 构造 KV 存储，并从磁盘载入已有数据。
    pub fn new(root: &Path, plugin_id: &str) -> Self {
        let file = root.join(".plugin-data").join(format!("{plugin_id}.json"));
        let data = std::fs::read_to_string(&file).ok()
            .and_then(|s| serde_json::from_str::<HashMap<String, String>>(&s).ok())
            .unwrap_or_default();
        Self { root: root.to_path_buf(), plugin_id: plugin_id.to_string(), data: Arc::new(Mutex::new(data)) }
    }

    /// 返回该插件 KV 落盘文件路径（<root>/.plugin-data/<id>.json）。
    fn file(&self) -> PathBuf {
        self.root.join(".plugin-data").join(format!("{}.json", self.plugin_id))
    }

    /// 读取一个 key 的值，不存在返回空串。
    pub fn get(&self, key: &str) -> String {
        self.data.lock().map(|d| d.get(key).cloned().unwrap_or_default()).unwrap_or_default()
    }

    /// 写入一个 key（值截断到 8000 字节）并立即落盘，失败返回 Lua 错误。
    pub fn set(&self, key: &str, value: String) -> LuaResult<()> {
        /// 单值最大字节数，防止插件写入过大内容。
        const MAX: usize = 8000;
        let value = if value.len() > MAX { value[..MAX].to_string() } else { value };
        {
            let mut d = self.data.lock().map_err(|e| mlua::Error::RuntimeError(e.to_string()))?;
            d.insert(key.to_string(), value);
        }
        // 立即落盘：CLI 进程短命，不能等退出才存。
        if let Some(parent) = self.file().parent() {
            let _ = std::fs::create_dir_all(parent);
        }
        let snapshot = self.data.lock().map(|d| d.clone()).unwrap_or_default();
        let _ = std::fs::write(self.file(), serde_json::to_string_pretty(&snapshot).unwrap_or_default());
        Ok(())
    }
}

/// 会话隔离存储的落库 key：`chat.<conversationId>.<key>`。
/// 与手机端 `chatStorageKey` 同口径；空会话 id 用 `none` 分区，避免误写全局。
pub(crate) fn chat_storage_key(conversation_id: &str, key: &str) -> String {
    let scope = if conversation_id.trim().is_empty() { "none" } else { conversation_id };
    format!("chat.{scope}.{key}")
}

/// 拼日志参数：字符串原样，其它值用 Debug 展示。
fn format_log_args(args: &mlua::Variadic<Value>) -> String {
    args.iter().map(|v| match v {
        Value::String(s) => s.to_str().map(|x| x.to_string()).unwrap_or_default(),
        other => format!("{other:?}"),
    }).collect::<Vec<_>>().join(" ")
}

/// 只读插件包内文件：路径必须相对且不含 `..` / 绝对路径，防逃逸。
fn safe_asset_path(plugin_dir: &Path, rel: &str) -> Option<PathBuf> {
    let rel = Path::new(rel);
    if rel.is_absolute() { return None; }
    if rel.components().any(|c| matches!(c, Component::ParentDir | Component::RootDir | Component::Prefix(_))) {
        return None;
    }
    Some(plugin_dir.join(rel))
}

/// 一条跨插件事件：emit 只入队，Manager 在安全点 drain 投递给订阅者，绝不 Lua 内同步回调。
#[derive(Clone, Debug)]
pub struct PluginEvent {
    pub source: String,
    pub topic: String,
    pub payload: String,
    pub conversation: String,
}

/// 注册宿主函数。只注册 manifest 声明过的权限对应的 API。
///
/// `plugin_dir` 是插件自身目录（host_read_asset 用），`data_root` 是 KV 落盘根。
pub fn register(
    lua: &Lua,
    m: &Manifest,
    plugin_dir: &Path,
    data_root: &Path,
    settings: &HashMap<String, String>,
    env: &HostEnv,
    conversation: Arc<Mutex<String>>,
    event_sink: Arc<dyn Fn(PluginEvent) -> bool + Send + Sync>,
) -> LuaResult<()> {
    // JSON 模块必须在插件脚本之前注入：插件与宿主之间只传 JSON 字符串。
    lua.load(lua_json::SOURCE).set_name("=plugin_json_lib").exec()?;

    // —— 所有插件都有的基础能力 ——
    let id = m.id.clone();
    lua.globals().set("host_plugin_id", id.clone())?;

    // host_log：对齐原项目——首参数是级别名时按级别解析，否则整段按 INFO。
    let log_id = id.clone();
    lua.globals().set("host_log", lua.create_function(move |_, args: mlua::Variadic<Value>| {
        let parts: Vec<String> = args.iter().map(|v| match v {
            Value::String(s) => s.to_str().map(|x| x.to_string()).unwrap_or_default(),
            other => format!("{other:?}"),
        }).collect();
        let (level, body) = match parts.first().map(|s| s.as_str()) {
            Some(l @ ("debug" | "info" | "warn" | "error")) => (l, &parts[1..]),
            _ => ("info", parts.as_slice()),
        };
        eprintln!("[plugin:{} {}] {}", log_id, level.to_uppercase(), body.join(" "));
        Ok(())
    })?)?;

    // host_debug/info/warn/error：直接带级别，语义与原项目一致。
    for level in ["debug", "info", "warn", "error"] {
        let log_id = id.clone();
        let level_static: &'static str = match level {
            "debug" => "DEBUG", "info" => "INFO", "warn" => "WARN", _ => "ERROR",
        };
        lua.globals().set(format!("host_{level}"), lua.create_function(move |_, args: mlua::Variadic<Value>| {
            eprintln!("[plugin:{} {}] {}", log_id, level_static, format_log_args(&args));
            Ok(())
        })?)?;
    }

    lua.globals().set("host_now", lua.create_function(|_, ()| Ok(Local::now().to_rfc3339()))?)?;
    lua.globals().set("host_millis", lua.create_function(|_, ()| {
        Ok(chrono::Utc::now().timestamp_millis().to_string())
    })?)?;
    lua.globals().set("host_today", lua.create_function(|_, ()| Ok(Local::now().format("%Y-%m-%d").to_string()))?)?;
    lua.globals().set("host_time", lua.create_function(|_, ()| Ok(Local::now().format("%H:%M:%S").to_string()))?)?;

    // 旧 API 兼容：仍提供 host_json_encode/decode，但推荐插件用全局 json 模块。
    lua.globals().set("host_json_encode", lua.create_function(|lua, val: Value| {
        let json: serde_json::Value = lua.from_value(val)?;
        Ok(serde_json::to_string(&json).unwrap_or_else(|_| "null".into()))
    })?)?;
    lua.globals().set("host_json_decode", lua.create_function(|lua, text: String| {
        match serde_json::from_str::<serde_json::Value>(&text) {
            Ok(v) => lua.to_value(&v),
            Err(_) => Ok(Value::Nil),
        }
    })?)?;

    // 插件设置：manifest.settings 的 default 与 config.toml 的覆盖值已由 engine 合并。
    let settings_snapshot = settings.clone();
    lua.globals().set("host_setting", lua.create_function(move |_, key: String| {
        Ok(settings_snapshot.get(&key).cloned().unwrap_or_default())
    })?)?;

    // host_read_asset：只读插件包内文件（SKILL.md / styles 等），绑定 plugin_dir。
    let asset_root = plugin_dir.to_path_buf();
    let asset_pid = id.clone();
    lua.globals().set("host_read_asset", lua.create_function(move |_, rel: String| {
        match safe_asset_path(&asset_root, &rel) {
            Some(path) => Ok(std::fs::read_to_string(&path).unwrap_or_default()),
            None => {
                eprintln!("[plugin:{asset_pid}] read_asset denied: {rel}");
                Ok(String::new())
            }
        }
    })?)?;

    // —— storage 权限：插件私有 KV ——
    if m.has_permission("storage") {
        let kv = KvStore::new(data_root, &m.id);
        let kv_get = kv.clone();
        lua.globals().set("host_kv_get", lua.create_function(move |_, key: String| {
            Ok(kv_get.get(&key))
        })?)?;
        let kv_set = kv.clone();
        lua.globals().set("host_kv_set", lua.create_function(move |_, (key, value): (String, String)| {
            kv_set.set(&key, value)
        })?)?;
        // 会话隔离存储：棋局 / 猜拳这类「一会话一局」的状态按当前角色分区，
        // 不同角色互不串；插件只传业务 key，不自己拼 conversationId。
        let chat_get_kv = kv.clone();
        let chat_get_scope = conversation.clone();
        lua.globals().set("host_chat_get", lua.create_function(move |_, key: String| {
            let scope = chat_get_scope.lock().map(|s| s.clone()).unwrap_or_default();
            Ok(chat_get_kv.get(&chat_storage_key(&scope, &key)))
        })?)?;
        let chat_set_kv = kv;
        let chat_set_scope = conversation.clone();
        lua.globals().set("host_chat_set", lua.create_function(move |_, (key, value): (String, String)| {
            let scope = chat_set_scope.lock().map(|s| s.clone()).unwrap_or_default();
            chat_set_kv.set(&chat_storage_key(&scope, &key), value)
        })?)?;
    }

    // —— events 权限：跨插件事件总线，只入队不回调（避免 Lua 内重入）——
    if m.has_permission("events") {
        let emit_id = id.clone();
        let emit_scope = conversation.clone();
        let sink = event_sink.clone();
        lua.globals().set("host_emit", lua.create_function(move |_, (topic, payload): (String, String)| {
            let topic = topic.trim().to_string();
            if topic.is_empty() { return Ok(false); }
            let scope = emit_scope.lock().map(|s| s.clone()).unwrap_or_default();
            Ok(sink(PluginEvent {
                source: emit_id.clone(), topic,
                payload: payload.chars().take(4000).collect(), conversation: scope,
            }))
        })?)?;
    }

    // —— network 权限：HTTP 请求，域名白名单在 Rust 侧执行 ——
    if m.has_permission_prefix("network:") {
        let hosts = network_hosts(&m.permissions);
        let pid = m.id.clone();
        lua.globals().set("host_http", lua.create_function(move |lua, req: Value| {
            let table = match req { Value::Table(t) => t, _ => return Ok(lua.to_value(&serde_json::json!({"ok":false,"error":"req must be a table"}))?) };
            let url: String = table.get("url")?;
            let method: Option<String> = table.get("method")?;
            let method = method.unwrap_or_else(|| "GET".into());
            let body: Option<String> = table.get("body")?;
            let body = body.unwrap_or_default();
            let headers: Option<HashMap<String, String>> = table.get("headers")?;
            let headers = headers.unwrap_or_default();

            // 解析 host 并校验白名单。
            let host = match parse_host(&url) {
                Some(h) => h,
                None => return Ok(lua.to_value(&serde_json::json!({"ok":false,"error":"invalid url"}))?),
            };
            if !host_allowed(&hosts, &host) {
                eprintln!("[plugin:{pid}] network denied: {host}");
                return Ok(lua.to_value(&serde_json::json!({"ok":false,"error":"host not allowed"}))?);
            }

            let result = blocking_http(&method, &url, &body, &headers);
            Ok(lua.to_value(&result)?)
        })?)?;
    }

    // —— secret 权限：密钥从环境变量取，CLI 不做 Keystore ——
    if m.has_permission("secret") {
        let secrets = env.secrets.clone();
        let secrets_has = secrets.clone();
        lua.globals().set("host_secret_get", lua.create_function(move |_, key: String| {
            Ok(secrets.get(&key).cloned().unwrap_or_default())
        })?)?;
        lua.globals().set("host_secret_has", lua.create_function(move |_, key: String| {
            Ok(secrets_has.get(&key).map(|v| !v.is_empty()).unwrap_or(false))
        })?)?;
        // 写操作在 CLI 无持久化保险，返回 false 让插件走「未配置」兜底，不静默假装成功。
        lua.globals().set("host_secret_set", lua.create_function(|_, _: (String, String)| {
            Ok(false)
        })?)?;
    }

    // —— location 权限：PC 用配置里的经纬度替代 GPS ——
    if m.has_permission("location") {
        let lat = env.latitude;
        let lon = env.longitude;
        let desc = env.location_description.clone();
        let weather = env.weather.clone();
        let desc_for_fn = desc.clone();
        lua.globals().set("host_location", lua.create_function(move |_, ()| {
            Ok(desc_for_fn.clone())
        })?)?;
        let loc_json = serde_json::json!({
            "has_location": lat != 0.0 || lon != 0.0,
            "lat": lat, "lon": lon,
            "latitude": lat, "longitude": lon,
            "description": desc,
            "provider": "config",
        });
        let loc_val = lua.to_value(&loc_json)?;
        lua.globals().set("host_location_json", lua.create_function(move |_, ()| {
            Ok(loc_val.clone())
        })?)?;
        lua.globals().set("host_weather", lua.create_function(move |_, ()| {
            Ok(weather.clone())
        })?)?;
    }

    // —— open_uri 权限：PC 用系统默认程序打开；仅放行 manifest 声明的 scheme ——
    if m.has_permission_prefix("open_uri:") {
        let schemes: Vec<String> = m.permissions.iter()
            .filter_map(|p| p.strip_prefix("open_uri:"))
            .map(|s| s.trim().to_ascii_lowercase()).collect();
        let pid = m.id.clone();
        lua.globals().set("host_open_uri", lua.create_function(move |_, uri: String| {
            let lower = uri.to_ascii_lowercase();
            if !schemes.iter().any(|s| lower.starts_with(&format!("{}:", s))) {
                eprintln!("[plugin:{pid}] open_uri denied: {uri}");
                return Ok(false);
            }
            Ok(open_with_default(&uri))
        })?)?;
    }

    // —— 系统联网搜索：用 Bing 公共端点，结果口径对齐原项目 WebSearchClient ——
    if m.has_permission("system:web_search") {
        lua.globals().set("host_web_search", lua.create_function(move |_, req: String| {
            // 与原项目一致：入参是 JSON 字符串（json.encode），返回也是 JSON 字符串。
            let parsed: serde_json::Value = serde_json::from_str(&req)
                .unwrap_or(serde_json::Value::Null);
            let query = parsed.get("query").and_then(|v| v.as_str()).unwrap_or("");
            let limit = parsed.get("limit").and_then(|v| v.as_u64()).unwrap_or(5).min(8) as usize;
            if query.trim().is_empty() {
                return Ok(serde_json::json!({"ok":false,"error":"empty query"}).to_string());
            }
            let result = web_search_bing(query, limit);
            Ok(serde_json::to_string(&result).unwrap_or_else(|_| "{\"ok\":false,\"error\":\"serialize\"}".into()))
        })?)?;
    }

    Ok(())
}

/// 用系统默认程序打开 URL / scheme。Windows 用 rundll32 的 URL 打开，避免阻塞。
/// 用系统默认程序打开 URL / scheme（Windows 用 cmd start，避免阻塞）。
#[cfg(windows)]
fn open_with_default(uri: &str) -> bool {
    use std::process::Command;
    Command::new("cmd")
        .args(["/C", "start", "", uri])
        .spawn().is_ok()
}

/// 用系统默认程序打开 URL / scheme（非 Windows 用 xdg-open）。
#[cfg(not(windows))]
fn open_with_default(uri: &str) -> bool {
    use std::process::Command;
    Command::new("xdg-open").arg(uri).spawn().is_ok()
}

/// Bing 搜索结果页解析：只取标题/链接/摘要三元组，够模型阅读即可。
/// 走公共 HTML 端点，不依赖任何 Key；失败返回结构化错误交给插件兜底。
fn web_search_bing(query: &str, limit: usize) -> serde_json::Value {
    use serde_json::json;
    let q = url_encode(query);
    let url = format!("https://www.bing.com/search?q={q}&setlang=zh-hans");
    let env = match blocking_http("GET", &url, "", &HashMap::new()) {
        v if v.get("ok").and_then(|x| x.as_bool()) == Some(true) => v,
        other => return json!({"ok":false,"error":format!("search http failed: {}", other.get("error").and_then(|e| e.as_str()).unwrap_or("unknown"))}),
    };
    let body = env.get("body").and_then(|b| b.as_str()).unwrap_or("");
    let results = parse_bing_results(body, limit);
    json!({"ok":true,"backend":"bing","results":results})
}

/// 极简 HTML 抽取：<li class="b_algo"> 里的 <h2><a href=...> 与 <p> 摘要。
fn parse_bing_results(html: &str, limit: usize) -> Vec<serde_json::Value> {
    let mut out = Vec::new();
    let mut rest = html;
    while let Some(pos) = rest.find("class=\"b_algo\"") {
        rest = &rest[pos..];
        let Some(h2) = rest.find("<h2") else { break };
        let Some(a) = rest[h2..].find("<a ") else { break };
        let a_start = h2 + a;
        let Some(href_start) = rest[a_start..].find("href=\"") else { break };
        let href_start = a_start + href_start + 6;
        let Some(href_end) = rest[href_start..].find('"') else { break };
        let url = rest[href_start..href_start + href_end].to_string();
        let Some(p) = rest[href_start + href_end..].find("<p") else { break };
        let p_start = href_start + href_end + p;
        let Some(gt) = rest[p_start..].find('>') else { break };
        let text_start = p_start + gt + 1;
        let Some(close) = rest[text_start..].find("</p>") else { break };
        let snippet = strip_tags(&rest[text_start..text_start + close]).trim().to_string();
        let title_start = a_start;
        let Some(title_gt) = rest[title_start..].find('>') else { break };
        let title_body = title_start + title_gt + 1;
        let Some(title_close) = rest[title_body..].find("</a>") else { break };
        let title = strip_tags(&rest[title_body..title_body + title_close]).trim().to_string();
        if !url.is_empty() {
            out.push(serde_json::json!({"title":title,"url":decode_bing_url(&url),"snippet":snippet}));
        }
        if out.len() >= limit { break; }
        rest = &rest[text_start + close..];
    }
    out
}

/// Bing 的跳转链接把真实地址 base64 后放在 u=a1<...> 参数里；解不出来就原样返回。
fn decode_bing_url(url: &str) -> String {
    let Some(u) = url.split('&').find_map(|p| p.strip_prefix("u=a1")) else { return url.to_string() };
    let padded = format!("{u}{}", "=".repeat((4 - u.len() % 4) % 4));
    // 简易 base64 解码（Bing 用标准字母表）。
    const TABLE: &[u8; 64] = b"ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
    let mut bits = 0u32;
    let mut count = 0;
    let mut out = Vec::new();
    for ch in padded.bytes() {
        if ch == b'=' { break; }
        let Some(v) = TABLE.iter().position(|&c| c == ch) else { return url.to_string() };
        bits = (bits << 6) | v as u32;
        count += 6;
        if count >= 8 {
            count -= 8;
            out.push((bits >> count) as u8);
            bits &= (1 << count) - 1;
        }
    }
    String::from_utf8(out).unwrap_or_else(|_| url.to_string())
}

/// 剥掉 HTML 标签并还原常见实体（&amp; &quot; 等）。
fn strip_tags(s: &str) -> String {
    let mut out = String::new();
    let mut inside = false;
    for ch in s.chars() {
        match ch {
            '<' => inside = true,
            '>' => inside = false,
            _ if !inside => out.push(ch),
            _ => {}
        }
    }
    out.replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'").replace("&lt;", "<").replace("&gt;", ">")
}

/// URL 百分号编码：仅保留字母数字与 -_.~，其余按字节转 %XX。
fn url_encode(s: &str) -> String {
    let mut out = String::new();
    for b in s.as_bytes() {
        match b {
            b'A'..=b'Z' | b'a'..=b'z' | b'0'..=b'9' | b'-' | b'_' | b'.' | b'~' => out.push(*b as char),
            _ => out.push_str(&format!("%{b:02X}")),
        }
    }
    out
}

/// 从 URL 里取 host，不依赖 reqwest::Url。
fn parse_host(url: &str) -> Option<String> {
    let rest = url.split_once("://")?.1;
    let authority = rest.split('/').next()?;
    let authority = authority.split('@').last()?;
    let host = authority.split(':').next()?;
    if host.is_empty() { None } else { Some(host.to_string()) }
}

/// 同步执行 HTTP 请求（在独立线程建 runtime，避免与主 tokio runtime 冲突）。
/// 返回 {ok,status,body} 或 {ok:false,error} 的 JSON。
fn blocking_http(method: &str, url: &str, body: &str, headers: &HashMap<String, String>) -> serde_json::Value {
    // mlua 的回调是同步的；在独立线程上建 runtime，避免和主 tokio runtime 冲突。
    let method = method.to_string(); let url = url.to_string(); let body = body.to_string();
    let headers = headers.clone();
    let handle = std::thread::spawn(move || {
        let rt = match tokio::runtime::Builder::new_current_thread().enable_all().build() {
            Ok(rt) => rt,
            Err(e) => return serde_json::json!({"ok":false,"error":format!("runtime: {e}")}),
        };
        rt.block_on(async {
            let client = match reqwest::Client::builder().timeout(std::time::Duration::from_secs(20)).build() {
                Ok(c) => c, Err(e) => return serde_json::json!({"ok":false,"error":format!("client: {e}")}),
            };
            let mut req = match method.to_uppercase().as_str() {
                "POST" => client.post(&url),
                "PUT" => client.put(&url),
                "DELETE" => client.delete(&url),
                _ => client.get(&url),
            };
            for (k, v) in &headers { req = req.header(k, v); }
            if !body.is_empty() { req = req.body(body.clone()); }
            match req.send().await {
                Ok(resp) => {
                    let status = resp.status().as_u16();
                    match resp.text().await {
                        Ok(text) => serde_json::json!({"ok": status < 400, "status": status, "body": text}),
                        Err(e) => serde_json::json!({"ok":false,"error":format!("read: {e}")}),
                    }
                }
                Err(e) => serde_json::json!({"ok":false,"error":format!("send: {e}")}),
            }
        })
    });
    handle.join().unwrap_or_else(|_| serde_json::json!({"ok":false,"error":"http thread panicked"}))
}

#[cfg(test)]
mod tests {
    use super::*;

    /// 验证从 URL 解析 host 的各种形态。
    #[test]
    fn parse_host_variants() {
        assert_eq!(parse_host("https://api.openai.com/v1/chat"), Some("api.openai.com".into()));
        assert_eq!(parse_host("http://localhost:8080/x"), Some("localhost".into()));
        assert_eq!(parse_host("not a url"), None);
    }

    /// 验证插件资源路径拒绝 .. 与绝对路径，防止越权读取。
    #[test]
    fn safe_asset_rejects_escape() {
        let dir = Path::new("/plugins/demo");
        assert!(safe_asset_path(dir, "styles/gentle.md").is_some());
        assert!(safe_asset_path(dir, "../secret.lua").is_none());
        assert!(safe_asset_path(dir, "/etc/passwd").is_none());
        assert!(safe_asset_path(dir, "a/../../b").is_none());
    }

    /// 验证会话隔离 KV key 的拼装规则。
    #[test]
    fn chat_storage_key_isolates_conversations() {
        assert_eq!(chat_storage_key("12", "rps.state"), "chat.12.rps.state");
        assert_eq!(chat_storage_key("", "rps.state"), "chat.none.rps.state");
    }

    /// 验证 host_chat_get/set 按会话分区，不同角色互不串。
    #[test]
    fn host_chat_storage_is_session_scoped() -> LuaResult<()> {
        let lua = Lua::new();
        let m = Manifest {
            id: "game".into(),
            permissions: vec!["storage".into()],
            ..Default::default()
        };
        let scope = Arc::new(Mutex::new("alice".to_string()));
        register(&lua, &m, Path::new("."), Path::new("."), &HashMap::new(), &HostEnv::default(),
            scope.clone(), Arc::new(|_| true))?;
        let set: mlua::Function = lua.globals().get("host_chat_set")?;
        let get: mlua::Function = lua.globals().get("host_chat_get")?;
        set.call::<()>(("state", "A".to_string()))?;
        let read: String = get.call("state")?;
        assert_eq!(read, "A");
        *scope.lock().unwrap() = "bob".to_string();
        let other: String = get.call("state")?;
        assert_eq!(other, "", "换会话不该读到别人的棋局");
        *scope.lock().unwrap() = "alice".to_string();
        let again: String = get.call("state")?;
        assert_eq!(again, "A");
        Ok(())
    }

    /// 验证 KV 存储的写入、读取与重新载入往返一致。
    #[test]
    fn kv_roundtrip() {
        let dir = tempfile::tempdir().unwrap();
        let kv = KvStore::new(dir.path(), "demo");
        assert_eq!(kv.get("k"), "");
        kv.set("k", "v".into()).unwrap();
        assert_eq!(kv.get("k"), "v");
        let reloaded = KvStore::new(dir.path(), "demo");
        assert_eq!(reloaded.get("k"), "v");
    }

    /// 验证 Bing 结果解析与 URL 编码。
    #[test]
    fn bing_result_parse_and_url_encode() {
        let html = r#"<li class="b_algo"><h2><a href="https://example.com/a">标题 <b>加粗</b></a></h2><p>摘要 &amp; 更多</p></li>"#;
        let rows = parse_bing_results(html, 5);
        assert_eq!(rows.len(), 1);
        assert_eq!(rows[0]["title"], "标题 加粗");
        assert_eq!(rows[0]["url"], "https://example.com/a");
        assert_eq!(rows[0]["snippet"], "摘要 & 更多");
        assert_eq!(url_encode("a b&c"), "a%20b%26c");
    }

    /// 验证 location/secret 权限对应的 API 按声明注册，未声明的 web_search 不存在。
    #[test]
    fn location_and_secret_api_by_permission() -> LuaResult<()> {
        let lua = Lua::new();
        let m = Manifest {
            id: "x".into(),
            permissions: vec!["location".into(), "secret".into()],
            ..Default::default()
        };
        let mut secrets = HashMap::new();
        secrets.insert("amap_key".into(), "k123".into());
        let env = HostEnv {
            latitude: 39.9, longitude: 116.4,
            location_description: "北京市".into(),
            secrets, ..Default::default()
        };
        register(&lua, &m, Path::new("."), Path::new("."), &HashMap::new(), &env,
            Arc::new(Mutex::new(String::new())), Arc::new(|_| true))?;
        let loc_fn: mlua::Function = lua.globals().get("host_location")?;
        let loc: String = loc_fn.call(())?;
        assert_eq!(loc, "北京市");
        let secret_fn: mlua::Function = lua.globals().get("host_secret_get")?;
        let secret: String = secret_fn.call("amap_key")?;
        assert_eq!(secret, "k123");
        let absent: Value = lua.globals().get("host_web_search")?;
        assert!(absent == Value::Nil);
        Ok(())
    }

    /// 验证 host_emit 受 events 权限门控，且空 topic 被拒、payload 被截断。
    #[test]
    fn host_emit_gated_by_events_permission() -> LuaResult<()> {
        // 未声明 events：host_emit 根本不存在，脚本调用直接 nil。
        let lua = Lua::new();
        let no_events = Manifest { id: "x".into(), ..Default::default() };
        register(&lua, &no_events, Path::new("."), Path::new("."), &HashMap::new(),
            &HostEnv::default(), Arc::new(Mutex::new(String::new())), Arc::new(|_| true))?;
        assert!(lua.globals().get::<Value>("host_emit")? == Value::Nil);

        // 声明 events：emit 走 sink；空 topic 直接拒绝，payload 截断到 4000 字符。
        let lua = Lua::new();
        let with_events = Manifest {
            id: "y".into(), permissions: vec!["events".into()], ..Default::default()
        };
        let seen = Arc::new(Mutex::new(Vec::new()));
        let sink_seen = seen.clone();
        let sink: Arc<dyn Fn(PluginEvent) -> bool + Send + Sync> = Arc::new(move |e| {
            sink_seen.lock().unwrap().push(e);
            true
        });
        register(&lua, &with_events, Path::new("."), Path::new("."), &HashMap::new(),
            &HostEnv::default(), Arc::new(Mutex::new("alice".into())), sink)?;
        let emit: mlua::Function = lua.globals().get("host_emit")?;
        let ok: bool = emit.call(("ping", "hello"))?;
        assert!(ok);
        let rejected: bool = emit.call(("", "nope"))?;
        assert!(!rejected);
        let big: String = "x".repeat(5000);
        emit.call::<()>(("big", big))?;
        let events = seen.lock().unwrap();
        assert_eq!(events.len(), 2, "空 topic 不该入队");
        assert_eq!(events[0].source, "y");
        assert_eq!(events[0].topic, "ping");
        assert_eq!(events[0].payload, "hello");
        assert_eq!(events[0].conversation, "alice");
        assert_eq!(events[1].payload.chars().count(), 4000);
        Ok(())
    }

    /// 验证无权限时对应 API 不存在，而基础 API 与 json 模块无条件可用。
    #[test]
    fn unregistered_api_absent_without_permission() -> LuaResult<()> {
        let lua = Lua::new();
        let m = Manifest { id: "x".into(), ..Default::default() };
        register(&lua, &m, Path::new("."), Path::new("."), &HashMap::new(), &HostEnv::default(),
            Arc::new(Mutex::new(String::new())), Arc::new(|_| true))?;
        let http: Value = lua.globals().get("host_http")?;
        let log: Value = lua.globals().get("host_log")?;
        let today: Value = lua.globals().get("host_today")?;
        assert!(http == Value::Nil);
        assert!(log != Value::Nil);
        assert!(today != Value::Nil);
        // json 模块无条件注入
        let json: Value = lua.globals().get("json")?;
        assert!(json != Value::Nil);
        Ok(())
    }
}
