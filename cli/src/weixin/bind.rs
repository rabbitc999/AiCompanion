//! 微信 ClawBot 扫码登录与状态文件（对照 `dsh-weixin` 的 `bin/login.mjs` + `src/creds.mjs`）。
//!
//! 流程：`get_bot_qrcode` 拿二维码 → 终端渲染二维码 / 打印链接 → 手机微信（设置 → 插件 → ClawBot）扫码
//! → `get_qrcode_status` 长轮询（可能要求输入手机上的数字验证码 / 节点重定向 / 二维码过期刷新）
//! → `confirmed` 拿到 `bot_token`、`baseurl`、`ilink_bot_id`、`ilink_user_id` → 写
//! `data_dir/weixin/credentials.json`（0600，不进仓库）。

use crate::cancel::CancelToken;
use super::protocol::{self, DEFAULT_BASE_URL, ILINK_APP_CLIENT_VERSION, ILINK_APP_ID};
use anyhow::{anyhow, Context, Result};
use serde::{Deserialize, Serialize};
use serde_json::{json, Value};
use std::io::{BufRead, Write};
use std::path::{Path, PathBuf};
use std::sync::Arc;
use std::time::{Duration, Instant};
use tokio::sync::Mutex as AsyncMutex;

const LOGIN_TIMEOUT: Duration = Duration::from_secs(5 * 60);
const MAX_QR_REFRESH: usize = 3;

/// 登录凭据（与 dsh-weixin credentials.json 同字段，便于互相复用状态目录文件）。
#[derive(Debug, Clone, Serialize, Deserialize, Default)]
pub struct WxCredentials {
    #[serde(default)]
    pub bot_token: String,
    #[serde(default)]
    pub baseurl: String,
    #[serde(default)]
    pub ilink_bot_id: String,
    #[serde(default)]
    pub ilink_user_id: String,
    #[serde(rename = "loggedInAt", alias = "logged_in_at", default)]
    pub logged_in_at: i64,
}

/// 微信通道状态目录：`<data_dir>/weixin`。
pub fn state_dir(data_dir: &Path) -> PathBuf { data_dir.join("weixin") }

/// 凭据路径。
pub fn credentials_path(data_dir: &Path) -> PathBuf { state_dir(data_dir).join("credentials.json") }

/// 读取凭据（不存在 / 坏文件 / 无 bot_token 返回 None）。
pub fn load_credentials(data_dir: &Path) -> Option<WxCredentials> {
    let text = std::fs::read_to_string(credentials_path(data_dir)).ok()?;
    let cred: WxCredentials = serde_json::from_str(&text).ok()?;
    if cred.bot_token.trim().is_empty() { return None; }
    Some(cred)
}

/// 原子写凭据（临时文件 + rename，unix 下 0600）。
pub fn save_credentials(data_dir: &Path, cred: &WxCredentials) -> Result<PathBuf> {
    let dir = state_dir(data_dir);
    std::fs::create_dir_all(&dir).ok();
    let path = dir.join("credentials.json");
    let tmp = dir.join("credentials.json.tmp");
    std::fs::write(&tmp, serde_json::to_string_pretty(cred)?)?;
    #[cfg(unix)]
    {
        use std::os::unix::fs::PermissionsExt;
        let _ = std::fs::set_permissions(&tmp, std::fs::Permissions::from_mode(0o600));
    }
    std::fs::rename(&tmp, &path)?;
    Ok(path)
}

/// 读取 getupdates 游标。
pub fn load_buf(data_dir: &Path) -> String {
    let path = state_dir(data_dir).join("updates-buf.json");
    let Ok(text) = std::fs::read_to_string(path) else { return String::new() };
    let Ok(v) = serde_json::from_str::<Value>(&text) else { return String::new() };
    v.get("buf").and_then(|b| b.as_str()).unwrap_or("").to_string()
}

/// 保存 getupdates 游标（原子写）。
pub fn save_buf(data_dir: &Path, buf: &str) {
    let dir = state_dir(data_dir);
    let _ = std::fs::create_dir_all(&dir);
    let path = dir.join("updates-buf.json");
    let tmp = dir.join("updates-buf.json.tmp");
    let body = json!({ "buf": buf, "savedAt": chrono::Local::now().timestamp_millis() });
    if std::fs::write(&tmp, body.to_string()).is_ok() {
        let _ = std::fs::rename(&tmp, &path);
    }
}

fn login_client() -> reqwest::Client {
    reqwest::Client::builder().timeout(Duration::from_secs(15)).build().unwrap_or_else(|_| reqwest::Client::new())
}

/// 取登录二维码，返回 `(qrcode, qrcode_img_content)`。
pub async fn fetch_qr(client: &reqwest::Client, base_url: &str, local_tokens: &[String]) -> Result<(String, String)> {
    let url = format!("{}/ilink/bot/get_bot_qrcode?bot_type=3", base_url.trim_end_matches('/'));
    let mut req = client.post(&url);
    for (k, v) in protocol::build_headers(None) { req = req.header(k, v); }
    let resp = req.json(&json!({ "local_token_list": local_tokens })).send().await.context("请求 get_bot_qrcode 失败")?;
    let status = resp.status();
    let raw = resp.text().await.unwrap_or_default();
    if !status.is_success() {
        anyhow::bail!("get_bot_qrcode HTTP {status}: {}", raw.chars().take(200).collect::<String>());
    }
    let v: Value = serde_json::from_str(&raw).context("解析 get_bot_qrcode 响应失败")?;
    let ret = v.get("ret").and_then(|x| x.as_i64()).unwrap_or(0);
    if ret != 0 {
        anyhow::bail!("get_bot_qrcode ret={ret} errmsg={}", v.get("errmsg").and_then(|x| x.as_str()).unwrap_or(""));
    }
    let qrcode = v.get("qrcode").and_then(|x| x.as_str()).unwrap_or("").to_string();
    let img = v.get("qrcode_img_content").and_then(|x| x.as_str()).unwrap_or("").to_string();
    if qrcode.is_empty() || img.is_empty() {
        anyhow::bail!("get_bot_qrcode 响应缺少 qrcode / qrcode_img_content：{}", raw.chars().take(200).collect::<String>());
    }
    Ok((qrcode, img))
}

/// 轮询扫码状态（GET 长轮询；超时视为 `{"status":"wait"}`）。
pub async fn poll_qr_status(
    client: &reqwest::Client,
    base_url: &str,
    qrcode: &str,
    verify_code: Option<&str>,
    timeout_ms: u64,
) -> Result<Value> {
    let mut url = format!(
        "{}/ilink/bot/get_qrcode_status?qrcode={}",
        base_url.trim_end_matches('/'),
        urlencode(qrcode)
    );
    if let Some(code) = verify_code.filter(|c| !c.trim().is_empty()) {
        url.push_str(&format!("&verify_code={}", urlencode(code.trim())));
    }
    let req = client.get(&url)
        .timeout(Duration::from_millis(timeout_ms + 5000))
        .header("iLink-App-Id", ILINK_APP_ID)
        .header("iLink-App-ClientVersion", ILINK_APP_CLIENT_VERSION.to_string());
    match req.send().await {
        Ok(resp) => {
            let status = resp.status();
            let raw = resp.text().await.unwrap_or_default();
            if !status.is_success() {
                anyhow::bail!("get_qrcode_status HTTP {status}: {}", raw.chars().take(200).collect::<String>());
            }
            Ok(serde_json::from_str(&raw).context("解析 get_qrcode_status 响应失败")?)
        }
        Err(e) if e.is_timeout() => Ok(json!({ "status": "wait" })),
        Err(e) => Err(e).context("get_qrcode_status 网络失败"),
    }
}

fn urlencode(s: &str) -> String {
    let mut out = String::new();
    for b in s.bytes() {
        if b.is_ascii_alphanumeric() || matches!(b, b'-' | b'_' | b'.' | b'~') {
            out.push(b as char);
        } else {
            out.push_str(&format!("%{b:02X}"));
        }
    }
    out
}

fn print_wx_qr(qr_content: &str) {
    println!("请用手机微信扫码（微信 → 设置 → 插件 → ClawBot，iOS ≥ 8.0.70）：");
    println!("{qr_content}");
    match qrcode::QrCode::with_error_correction_level(qr_content.as_bytes(), qrcode::EcLevel::M) {
        Ok(code) => {
            let art = code.render::<qrcode::render::unicode::Dense1x2>()
                .dark_color(qrcode::render::unicode::Dense1x2::Light)
                .light_color(qrcode::render::unicode::Dense1x2::Dark)
                .build();
            println!("{art}");
        }
        Err(e) => eprintln!("（终端二维码生成失败，请直接用上面的内容：{e}）"),
    }
}

fn read_line_blocking(prompt: &str) -> Result<String> {
    print!("{prompt}");
    let _ = std::io::stdout().flush();
    let mut line = String::new();
    std::io::stdin().lock().read_line(&mut line).context("读取输入失败")?;
    Ok(line.trim().to_string())
}

/// 交互式扫码登录：打印二维码 + 处理等待 / 已扫码 / 数字验证码 / 过期刷新 / 节点重定向，
/// 成功后把凭据写入 `data_dir/weixin/credentials.json`（0600），返回凭据。
pub async fn run_bind(data_dir: &Path, base_url: &str) -> Result<WxCredentials> {
    let client = login_client();
    let base = if base_url.trim().is_empty() { DEFAULT_BASE_URL } else { base_url.trim() };
    let existing = load_credentials(data_dir);
    let local_tokens: Vec<String> = existing.as_ref().map(|c| vec![c.bot_token.clone()]).unwrap_or_default();

    let mut api_base = base.to_string();
    let (mut qrcode, mut qr_content) = fetch_qr(&client, &api_base, &local_tokens).await?;
    println!("🔑 已获取微信 ClawBot 登录二维码（{} 内有效，过期自动刷新）", "5 分钟");
    print_wx_qr(&qr_content);
    println!("⏳ 等待手机微信扫码确认…（Ctrl-C 取消）");

    let started = Instant::now();
    let mut pending_verify: Option<String> = None;
    let mut refresh_count = 0usize;
    let mut scanned_printed = false;
    let mut poll_failures = 0usize;

    loop {
        if started.elapsed() > LOGIN_TIMEOUT {
            anyhow::bail!("扫码登录超时（5 分钟），请重新运行 --wx-bind");
        }
        let status = match tokio::time::timeout(
            Duration::from_secs(45),
            poll_qr_status(&client, &api_base, &qrcode, pending_verify.as_deref(), 35_000),
        ).await {
            Ok(Ok(v)) => { poll_failures = 0; v }
            Ok(Err(_)) | Err(_) => {
                poll_failures += 1;
                if poll_failures >= 3 { return Err(anyhow!("二维码状态轮询连续失败，请检查网络后重试")); }
                eprintln!("⚠️ 轮询瞬时错误（{poll_failures}/3），稍后重试…");
                tokio::time::sleep(Duration::from_secs(poll_failures as u64)).await;
                continue;
            }
        };
        let st = status.get("status").and_then(|s| s.as_str()).unwrap_or("");
        match st {
            "wait" => {}
            "scaned" => {
                pending_verify = None;
                if !scanned_printed {
                    println!("🟡 已扫码，正在验证…");
                    scanned_printed = true;
                }
            }
            "need_verifycode" => {
                let prompt = if pending_verify.is_some() {
                    "❌ 验证码不匹配，请重新输入手机微信上显示的数字："
                } else {
                    "🔢 手机微信上显示了数字验证码，请在这里输入："
                };
                let code = tokio::task::spawn_blocking(move || read_line_blocking(prompt)).await??;
                pending_verify = Some(code);
            }
            "expired" => {
                refresh_count += 1;
                if refresh_count > MAX_QR_REFRESH { anyhow::bail!("二维码多次过期，请重新运行 --wx-bind"); }
                println!("🔄 二维码已过期，刷新中（{refresh_count}/{MAX_QR_REFRESH}）…");
                let (q, c) = fetch_qr(&client, &api_base, &local_tokens).await?;
                qrcode = q; qr_content = c;
                print_wx_qr(&qr_content);
                pending_verify = None; scanned_printed = false;
            }
            "verify_code_blocked" => {
                pending_verify = None;
                refresh_count += 1;
                if refresh_count > MAX_QR_REFRESH { anyhow::bail!("验证码错误次数过多且二维码刷新超限，请重新运行 --wx-bind"); }
                println!("⛔ 验证码多次错误，二维码已刷新（{refresh_count}/{MAX_QR_REFRESH}）");
                let (q, c) = fetch_qr(&client, &api_base, &local_tokens).await?;
                qrcode = q; qr_content = c;
                print_wx_qr(&qr_content);
                scanned_printed = false;
            }
            "binded_redirect" => {
                if let Some(prev) = existing.clone() {
                    println!("✅ 该微信已绑定现有机器人，沿用已有凭据");
                    return Ok(prev);
                }
                refresh_count += 1;
                if refresh_count > MAX_QR_REFRESH { anyhow::bail!("该微信已绑定其它机器人，无法获取新凭据；可先在旧机器人侧解绑后重试"); }
                println!("🔄 该微信已绑定其它机器人，刷新二维码（{refresh_count}/{MAX_QR_REFRESH}）…");
                let (q, c) = fetch_qr(&client, &api_base, &local_tokens).await?;
                qrcode = q; qr_content = c;
                print_wx_qr(&qr_content);
                pending_verify = None; scanned_printed = false;
            }
            "scaned_but_redirect" => {
                if let Some(host) = status.get("redirect_host").and_then(|h| h.as_str()).filter(|h| !h.trim().is_empty()) {
                    api_base = format!("https://{}", host.trim());
                    println!("🔄 服务器要求切换轮询节点：{api_base}");
                }
            }
            "confirmed" => {
                let token = protocol::extract_token(&status).ok_or_else(|| anyhow!("登录确认响应缺少 bot_token"))?;
                let baseurl = status.get("baseurl").and_then(|v| v.as_str()).filter(|s| !s.trim().is_empty())
                    .map(|s| s.trim().to_string()).unwrap_or_else(|| api_base.clone());
                let cred = WxCredentials {
                    bot_token: token,
                    baseurl,
                    ilink_bot_id: status.get("ilink_bot_id").and_then(|v| v.as_str()).unwrap_or("").to_string(),
                    ilink_user_id: status.get("ilink_user_id").and_then(|v| v.as_str()).unwrap_or("").to_string(),
                    logged_in_at: chrono::Local::now().timestamp_millis(),
                };
                let path = save_credentials(data_dir, &cred)?;
                println!("🎉 微信 ClawBot 登录成功！凭据已保存到 {}", path.display());
                println!("   重启/启动 `--weixin` 即可开始收发消息。");
                return Ok(cred);
            }
            other => {
                if !other.is_empty() && other != "wait" { println!("   当前状态：{other}"); }
            }
        }
        tokio::time::sleep(Duration::from_secs(1)).await;
    }
}

/// 删除微信凭据（登出用）；游标保留不影响下次登录。
pub fn remove_credentials(data_dir: &Path) {
    let _ = std::fs::remove_file(credentials_path(data_dir));
}

// ---------------- 浏览器登录会话（--serve 的 /weixin 页面） ----------------

struct WxLoginState {
    status: String,
    message: String,
    qr_svg: Option<String>,
    qr_content: Option<String>,
    started_at: i64,
    finished: bool,
    verify_required: bool,
    api_base: String,
    qrcode: String,
    pending_verify: Option<String>,
    refresh_count: usize,
    bot_id: Option<String>,
}

/// 浏览器扫码登录会话：后台轮询 `get_qrcode_status` 更新状态机；页面通过 `view()` 轮询展示，
/// `submit_verify_code()` 提交手机上的数字验证码；`confirmed` 时已把凭据写入 `data_dir/weixin/credentials.json`。
#[derive(Clone)]
pub struct WxLoginManager {
    inner: Arc<AsyncMutex<WxLoginState>>,
    cancel: CancelToken,
}

const WX_MAX_QR_REFRESH: usize = 3;

impl WxLoginManager {
    /// 以默认轮询间隔（1 秒）启动登录会话。
    pub async fn start_new(data_dir: PathBuf, base_url: String) -> Result<Self> {
        Self::start_with_base(data_dir, base_url, Duration::from_secs(1)).await
    }

    /// 可注入轮询间隔（单测用）。
    pub async fn start_with_base(data_dir: PathBuf, base_url: String, poll_interval: Duration) -> Result<Self> {
        let client = login_client();
        let api_base = if base_url.trim().is_empty() { DEFAULT_BASE_URL.to_string() } else { base_url.trim().to_string() };
        let existing = load_credentials(&data_dir);
        let local_tokens: Vec<String> = existing.as_ref().map(|c| vec![c.bot_token.clone()]).unwrap_or_default();
        let (qrcode, qr_content) = fetch_qr(&client, &api_base, &local_tokens).await?;
        let qr_svg = crate::qr::qr_svg(&qr_content, 4).ok();
        let cancel = CancelToken::new();
        let mgr = Self {
            cancel: cancel.clone(),
            inner: Arc::new(AsyncMutex::new(WxLoginState {
                status: "wait".into(),
                message: "请用手机微信扫码登录 ClawBot".into(),
                qr_svg,
                qr_content: Some(qr_content.clone()),
                started_at: chrono::Local::now().timestamp_millis(),
                finished: false,
                verify_required: false,
                api_base: api_base.clone(),
                qrcode: qrcode.clone(),
                pending_verify: None,
                refresh_count: 0,
                bot_id: existing.as_ref().and_then(|c| Some(c.ilink_bot_id.clone()).filter(|s| !s.is_empty())),
            })),
        };
        let mgr2 = mgr.clone();
        tokio::spawn(async move {
            let started = Instant::now();
            let mut failures = 0usize;
            loop {
                if cancel.is_cancelled() { break; }
                {
                    let st = mgr2.inner.lock().await;
                    if st.finished { break; }
                    // 等待用户输入验证码期间不发轮询请求（避免反复拿同一个 need_verifycode）。
                    if st.status == "need_verifycode" && st.pending_verify.is_none() {
                        drop(st);
                        tokio::select! {
                            _ = cancel.cancelled() => break,
                            _ = tokio::time::sleep(poll_interval) => {}
                        }
                        continue;
                    }
                }
                if cancel.is_cancelled() { break; }
                if started.elapsed() > LOGIN_TIMEOUT {
                    let mut st = mgr2.inner.lock().await;
                    if !st.finished {
                        st.status = "expired".into();
                        st.message = "登录超时（5 分钟），请重新发起".into();
                        st.finished = true;
                        st.qr_svg = None;
                    }
                    break;
                }
                let (api_base, qrcode, verify) = {
                    let st = mgr2.inner.lock().await;
                    (st.api_base.clone(), st.qrcode.clone(), st.pending_verify.clone())
                };
                let polled = tokio::select! {
                    _ = cancel.cancelled() => break,
                    r = tokio::time::timeout(
                        Duration::from_secs(45),
                        poll_qr_status(&client, &api_base, &qrcode, verify.as_deref(), 35_000),
                    ) => r,
                };
                if cancel.is_cancelled() { break; }
                let status_val = match polled {
                    Ok(Ok(v)) => { failures = 0; v }
                    Ok(Err(_)) | Err(_) => {
                        failures += 1;
                        if failures >= 3 {
                            let mut st = mgr2.inner.lock().await;
                            st.status = "error".into();
                            st.message = "状态轮询连续失败，请检查网络后重新发起".into();
                            st.finished = true;
                            st.qr_svg = None;
                            break;
                        }
                        tokio::time::sleep(poll_interval).await;
                        continue;
                    }
                };
                let kind = status_val.get("status").and_then(|s| s.as_str()).unwrap_or("").to_string();
                let mut need_refresh: Option<String> = None;
                match kind.as_str() {
                    "wait" => {}
                    "scaned" => {
                        let mut st = mgr2.inner.lock().await;
                        st.pending_verify = None;
                        st.verify_required = false;
                        st.status = "scaned".into();
                        st.message = "已扫码，正在验证…".into();
                    }
                    "need_verifycode" => {
                        let mut st = mgr2.inner.lock().await;
                        let had_code = st.pending_verify.take().is_some();
                        st.status = "need_verifycode".into();
                        st.verify_required = true;
                        st.message = if had_code {
                            "验证码不匹配，请重新输入手机微信上显示的数字".into()
                        } else {
                            "手机微信上显示了数字验证码，请在这里输入".into()
                        };
                    }
                    "expired" => {
                        let mut st = mgr2.inner.lock().await;
                        st.refresh_count += 1;
                        if st.refresh_count > WX_MAX_QR_REFRESH {
                            st.status = "expired".into();
                            st.message = "二维码多次过期，请重新发起登录".into();
                            st.finished = true;
                            st.qr_svg = None;
                        } else {
                            st.message = format!("二维码已过期，正在刷新（{}/{}）…", st.refresh_count, WX_MAX_QR_REFRESH);
                            need_refresh = Some("二维码已刷新，请重新扫码".into());
                        }
                    }
                    "verify_code_blocked" => {
                        let mut st = mgr2.inner.lock().await;
                        st.pending_verify = None;
                        st.refresh_count += 1;
                        if st.refresh_count > WX_MAX_QR_REFRESH {
                            st.status = "expired".into();
                            st.message = "验证码错误次数过多且二维码刷新超限，请重新发起".into();
                            st.finished = true;
                            st.qr_svg = None;
                        } else {
                            st.message = "验证码错误次数过多，二维码已刷新".into();
                            need_refresh = Some("二维码已刷新，请重新扫码".into());
                        }
                    }
                    "binded_redirect" => {
                        let existing = load_credentials(&data_dir);
                        if let Some(prev) = existing {
                            let mut st = mgr2.inner.lock().await;
                            st.status = "confirmed".into();
                            st.message = "登录完成".into();
                            st.finished = true;
                            st.qr_svg = None;
                            st.bot_id = Some(prev.ilink_bot_id.clone()).filter(|s| !s.is_empty());
                            break;
                        }
                        let mut st = mgr2.inner.lock().await;
                        st.refresh_count += 1;
                        if st.refresh_count > WX_MAX_QR_REFRESH {
                            st.status = "error".into();
                            st.message = "该微信已绑定其它机器人，无法获取新凭据（可先在旧机器人侧解绑）".into();
                            st.finished = true;
                            st.qr_svg = None;
                        } else {
                            need_refresh = Some("该微信已绑定其它机器人，二维码已刷新".into());
                        }
                    }
                    "scaned_but_redirect" => {
                        if let Some(host) = status_val.get("redirect_host").and_then(|h| h.as_str()).filter(|h| !h.trim().is_empty()) {
                            let mut st = mgr2.inner.lock().await;
                            st.api_base = format!("https://{}", host.trim());
                            st.message = "服务器要求切换轮询节点，继续验证…".into();
                        }
                    }
                    "confirmed" => {
                        let token = protocol::extract_token(&status_val);
                        let saved = match token {
                            None => Err(anyhow!("登录确认响应缺少 bot_token")),
                            Some(token) => {
                                let baseurl = status_val.get("baseurl").and_then(|v| v.as_str())
                                    .filter(|s| !s.trim().is_empty()).map(|s| s.trim().to_string())
                                    .unwrap_or_else(|| api_base.clone());
                                let cred = WxCredentials {
                                    bot_token: token,
                                    baseurl,
                                    ilink_bot_id: status_val.get("ilink_bot_id").and_then(|v| v.as_str()).unwrap_or("").to_string(),
                                    ilink_user_id: status_val.get("ilink_user_id").and_then(|v| v.as_str()).unwrap_or("").to_string(),
                                    logged_in_at: chrono::Local::now().timestamp_millis(),
                                };
                                save_credentials(&data_dir, &cred).map(|_| cred)
                            }
                        };
                        let mut st = mgr2.inner.lock().await;
                        st.qr_svg = None;
                        match saved {
                            Ok(cred) => {
                                st.status = "confirmed".into();
                                st.message = "登录完成".into();
                                st.bot_id = Some(cred.ilink_bot_id.clone()).filter(|s| !s.is_empty());
                                st.finished = true;
                                break;
                            }
                            Err(e) => {
                                st.status = "error".into();
                                st.message = format!("登录失败：{e:#}");
                                st.finished = true;
                                break;
                            }
                        }
                    }
                    other => {
                        let mut st = mgr2.inner.lock().await;
                        if !other.is_empty() { st.message = format!("当前状态：{other}"); }
                    }
                }
                if let Some(msg) = need_refresh {
                    match fetch_qr(&client, &api_base, &local_tokens).await {
                        Ok((q, content)) => {
                            let svg = crate::qr::qr_svg(&content, 4).ok();
                            let mut st = mgr2.inner.lock().await;
                            st.qrcode = q;
                            st.qr_content = Some(content);
                            st.qr_svg = svg;
                            st.status = "wait".into();
                            st.verify_required = false;
                            st.pending_verify = None;
                            st.message = msg;
                        }
                        Err(e) => {
                            let mut st = mgr2.inner.lock().await;
                            st.status = "error".into();
                            st.message = format!("刷新二维码失败：{e:#}");
                            st.finished = true;
                            st.qr_svg = None;
                            break;
                        }
                    }
                }
                tokio::select! {
                    _ = cancel.cancelled() => break,
                    _ = tokio::time::sleep(poll_interval) => {}
                }
            }
        });
        Ok(mgr)
    }

    /// 取消进行中的轮询任务（重新获取二维码 / 登出时调用），避免旧任务事后写凭据。
    pub fn cancel(&self) { self.cancel.cancel(); }

    /// 提交手机微信上显示的数字验证码（仅 `need_verifycode` 状态可提交）。
    pub async fn submit_verify_code(&self, code: &str) -> Result<Value> {
        let code = code.trim();
        if code.is_empty() {
            anyhow::bail!("验证码不能为空");
        }
        {
            let mut st = self.inner.lock().await;
            if st.finished {
                anyhow::bail!("登录流程已结束");
            }
            if st.status != "need_verifycode" {
                anyhow::bail!("当前状态 {} 无需验证码", st.status);
            }
            st.pending_verify = Some(code.to_string());
            st.status = "wait".into();
            st.verify_required = false;
            st.message = "已提交验证码，继续验证…".into();
        }
        Ok(self.view().await)
    }

    /// 登录页轮询视图（QR SVG 内联；不返回 bot_token）。
    pub async fn view(&self) -> Value {
        let st = self.inner.lock().await;
        serde_json::json!({
            "active": !st.finished,
            "finished": st.finished,
            "status": st.status,
            "message": st.message,
            "has_qr": st.qr_svg.is_some() && !st.finished,
            "qr_svg": st.qr_svg,
            "qr_content": st.qr_content,
            "verify_required": st.verify_required,
            "bot_id_masked": st.bot_id.as_ref().map(|s| mask_bot_id(s)),
            "started_at": st.started_at,
        })
    }
}

fn mask_bot_id(id: &str) -> String {
    let chars: Vec<char> = id.chars().collect();
    if chars.len() <= 8 { return "…".into(); }
    format!("{}…{}", chars[..4].iter().collect::<String>(), chars[chars.len() - 4..].iter().collect::<String>())
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn credentials_and_buf_roundtrip() {
        let dir = tempfile::tempdir().unwrap();
        assert!(load_credentials(dir.path()).is_none());
        let cred = WxCredentials {
            bot_token: "tok-wx".into(), baseurl: "https://ilinkai.weixin.qq.com".into(),
            ilink_bot_id: "bot-1".into(), ilink_user_id: "u-1".into(), logged_in_at: 123,
        };
        let path = save_credentials(dir.path(), &cred).unwrap();
        assert!(path.ends_with("weixin/credentials.json"));
        let loaded = load_credentials(dir.path()).unwrap();
        assert_eq!(loaded.bot_token, "tok-wx");
        assert_eq!(loaded.logged_in_at, 123);
        // 空 token 不算已登录
        save_credentials(dir.path(), &WxCredentials::default()).unwrap();
        assert!(load_credentials(dir.path()).is_none());

        save_buf(dir.path(), "BUF-1");
        assert_eq!(load_buf(dir.path()), "BUF-1");
        let raw = std::fs::read_to_string(state_dir(dir.path()).join("updates-buf.json")).unwrap();
        assert!(raw.contains("savedAt"));
    }

    /// 浏览器登录会话：二维码 → need_verifycode → 提交数字验证码 → confirmed 并落盘。
    #[tokio::test]
    async fn login_manager_verify_code_flow() {
        use axum::{routing::get, Router};
        async fn mock_qr() -> axum::Json<Value> {
            axum::Json(json!({ "ret": 0, "qrcode": "QR-1", "qrcode_img_content": "https://example.invalid/wx-qr" }))
        }
        async fn mock_status(axum::extract::Query(q): axum::extract::Query<std::collections::HashMap<String, String>>) -> axum::Json<Value> {
            if q.get("verify_code").map(String::as_str) == Some("123456") {
                axum::Json(json!({
                    "status": "confirmed",
                    "bot_token": "tok-wx-panel",
                    "ilink_bot_id": "bot-wx-1234567890",
                    "ilink_user_id": "owner-wx-1"
                }))
            } else {
                axum::Json(json!({ "status": "need_verifycode" }))
            }
        }
        let app = Router::new()
            .route("/ilink/bot/get_bot_qrcode", axum::routing::post(mock_qr))
            .route("/ilink/bot/get_qrcode_status", get(mock_status));
        let listener = tokio::net::TcpListener::bind("127.0.0.1:0").await.unwrap();
        let addr = listener.local_addr().unwrap();
        tokio::spawn(async move { let _ = axum::serve(listener, app).await; });

        let dir = tempfile::tempdir().unwrap();
        let mgr = WxLoginManager::start_with_base(
            dir.path().to_path_buf(), format!("http://{addr}"), Duration::from_millis(20),
        ).await.unwrap();
        let mut need_code = false;
        for _ in 0..100 {
            let v = mgr.view().await;
            if v["status"] == "need_verifycode" {
                assert_eq!(v["verify_required"], true);
                assert!(v["qr_svg"].as_str().unwrap().starts_with("<svg"));
                need_code = true;
                break;
            }
            tokio::time::sleep(Duration::from_millis(20)).await;
        }
        assert!(need_code, "应进入 need_verifycode 状态：{}", mgr.view().await);

        // 提交验证码 → confirmed + 凭据落盘
        mgr.submit_verify_code("123456").await.unwrap();
        let mut confirmed = false;
        for _ in 0..100 {
            let v = mgr.view().await;
            if v["status"] == "confirmed" { confirmed = true; break; }
            tokio::time::sleep(Duration::from_millis(20)).await;
        }
        assert!(confirmed, "提交验证码后应 confirmed：{}", mgr.view().await);
        let cred = load_credentials(dir.path()).expect("应保存凭据");
        assert_eq!(cred.bot_token, "tok-wx-panel");
        assert_eq!(cred.ilink_bot_id, "bot-wx-1234567890");
        assert_eq!(cred.baseurl, format!("http://{addr}"));
        // 已结束的会话不能再提交验证码
        assert!(mgr.submit_verify_code("123456").await.is_err());
    }

    #[tokio::test]
    async fn qr_fetch_and_status_shapes_against_mock() {
        use axum::{routing::{get, post}, Router};
        async fn mock_qr() -> axum::Json<Value> {
            axum::Json(json!({ "ret": 0, "qrcode": "QR-CODE-1", "qrcode_img_content": "https://example.invalid/qr" }))
        }
        async fn mock_status() -> axum::Json<Value> {
            axum::Json(json!({ "status": "need_verifycode" }))
        }
        let app = Router::new()
            .route("/ilink/bot/get_bot_qrcode", post(mock_qr))
            .route("/ilink/bot/get_qrcode_status", get(mock_status));
        let listener = tokio::net::TcpListener::bind("127.0.0.1:0").await.unwrap();
        let addr = listener.local_addr().unwrap();
        tokio::spawn(async move { let _ = axum::serve(listener, app).await; });
        let base = format!("http://{addr}");
        let client = login_client();
        let (q, img) = fetch_qr(&client, &base, &[]).await.unwrap();
        assert_eq!(q, "QR-CODE-1");
        assert_eq!(img, "https://example.invalid/qr");
        let st = poll_qr_status(&client, &base, "QR-CODE-1", Some("123456"), 2000).await.unwrap();
        assert_eq!(st["status"], "need_verifycode");
    }
}
