//! QQ 机器人扫码绑定（对应 `@tencent-connect/qqbot-connector` 的最简实现）。
//!
//! 流程：`POST q.qq.com/lite/create_bind_task`（带随机 AES-256 密钥）→ 渲染二维码（终端或浏览器）→
//! 手机 QQ 扫码 → `POST q.qq.com/lite/poll_bind_result` 轮询 → `bot_appid` + `bot_encrypt_secret`
//! → AES-256-GCM 解密出 AppSecret → 写 `data_dir/qq_credentials.json`（0600，不进仓库）。
//! `--qq-bind` 走终端交互，`--serve` 的浏览器登录页走 [`QqLoginManager`]。

use crate::cancel::CancelToken;
use aes_gcm::aead::{AeadInPlace, KeyInit};
use aes_gcm::{Aes256Gcm, Nonce, Tag};
use anyhow::{anyhow, Context, Result};
use base64::Engine as _;
use rand::RngCore;
use serde_json::{json, Value};
use std::path::{Path, PathBuf};
use std::sync::Arc;
use std::time::Duration;
use tokio::sync::Mutex as AsyncMutex;

const QQBOT_HOST: &str = "https://q.qq.com";
const POLL_INTERVAL: Duration = Duration::from_secs(2);
const MAX_QR_REFRESH: usize = 5;

/// 扫码站点基址（QQ 扫码页面 + lite 接口）。默认 `https://q.qq.com`；
/// 测试可用环境变量 `QQBOT_CONNECT_BASE` 覆盖（浏览器登录流程在单测里指向 mock）。
pub fn connect_base_url() -> String {
    std::env::var("QQBOT_CONNECT_BASE").ok()
        .map(|s| s.trim().trim_end_matches('/').to_string())
        .filter(|s| !s.is_empty())
        .unwrap_or_else(|| QQBOT_HOST.to_string())
}

/// 生成随机 32 字节 key 的 base64（同时作为二维码任务密钥与解密 AppSecret 的 AES-256 密钥）。
pub fn generate_key() -> String {
    let mut bytes = [0u8; 32];
    rand::thread_rng().fill_bytes(&mut bytes);
    base64::engine::general_purpose::STANDARD.encode(bytes)
}

/// 构造扫码页面链接（可指定站点基址）。
pub fn build_connect_url_at(base: &str, task_id: &str, source: &str) -> String {
    format!(
        "{}/qqbot/openclaw/connect.html?task_id={}&source={}&_wv=2",
        base.trim_end_matches('/'),
        urlencode(task_id),
        urlencode(source)
    )
}

/// 构造扫码页面链接（默认站点）。
pub fn build_connect_url(task_id: &str, source: &str) -> String {
    build_connect_url_at(&connect_base_url(), task_id, source)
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

/// 解密 QQ 返回的 `bot_encrypt_secret`：`base64(iv[12] || ciphertext || tag[16])`，
/// 密钥为 create_bind_task 时用的 32 字节 key（base64）。
pub fn decrypt_secret(key_b64: &str, encrypted_b64: &str) -> Result<String> {
    let key = base64::engine::general_purpose::STANDARD.decode(key_b64.trim())
        .context("绑定 key 不是合法 base64")?;
    if key.len() != 32 {
        anyhow::bail!("绑定 key 长度应为 32 字节，实际 {}", key.len());
    }
    let blob = base64::engine::general_purpose::STANDARD.decode(encrypted_b64.trim())
        .context("bot_encrypt_secret 不是合法 base64")?;
    if blob.len() < 12 + 16 {
        anyhow::bail!("bot_encrypt_secret 长度不足");
    }
    let (iv, rest) = blob.split_at(12);
    let (ct, tag) = rest.split_at(rest.len() - 16);
    let cipher = Aes256Gcm::new_from_slice(&key).map_err(|_| anyhow!("AES key 初始化失败"))?;
    let nonce = Nonce::from_slice(iv);
    let tag = Tag::from_slice(tag);
    let mut buf = ct.to_vec();
    cipher.decrypt_in_place_detached(nonce, b"", &mut buf, tag)
        .map_err(|_| anyhow!("解密 bot_encrypt_secret 失败（key 不匹配或数据损坏）"))?;
    String::from_utf8(buf).context("解密结果不是 UTF-8")
}

async fn create_task_at(client: &reqwest::Client, base: &str, key_b64: &str) -> Result<String> {
    let resp = client.post(format!("{}/lite/create_bind_task", base.trim_end_matches('/')))
        .json(&json!({ "key": key_b64 }))
        .send().await.context("请求 create_bind_task 失败")?;
    let status = resp.status();
    let v: Value = resp.json().await.context("解析 create_bind_task 响应失败")?;
    if !status.is_success() || v.get("retcode").and_then(|x| x.as_i64()).unwrap_or(-1) != 0 {
        anyhow::bail!("create_bind_task 失败：{}", v);
    }
    v.pointer("/data/task_id").and_then(|x| x.as_str()).map(|s| s.to_string())
        .ok_or_else(|| anyhow!("create_bind_task 响应缺少 task_id"))
}

async fn poll_once_at(client: &reqwest::Client, base: &str, task_id: &str) -> Result<Value> {
    let resp = client.post(format!("{}/lite/poll_bind_result", base.trim_end_matches('/')))
        .json(&json!({ "task_id": task_id }))
        .send().await.context("请求 poll_bind_result 失败")?;
    let v: Value = resp.json().await.context("解析 poll_bind_result 响应失败")?;
    if v.get("retcode").and_then(|x| x.as_i64()).unwrap_or(-1) != 0 {
        anyhow::bail!("poll_bind_result 失败：{}", v);
    }
    Ok(v.get("data").cloned().unwrap_or(Value::Null))
}

fn extract_app_id(v: &Value) -> String {
    match v.get("bot_appid") {
        Some(Value::String(s)) => s.trim().to_string(),
        Some(Value::Number(n)) => n.to_string(),
        _ => String::new(),
    }
}

fn print_qr(url: &str) {
    println!("请用手机 QQ 扫码（或打开链接）：");
    println!("{url}");
    match crate::qr::qr_terminal(url) {
        Ok(art) => println!("{art}"),
        Err(e) => eprintln!("（终端二维码生成失败，请直接用上面的链接：{e}）"),
    }
}

/// 交互式扫码绑定（`--qq-bind`）：终端打印二维码并轮询，成功后写 `data_dir/qq_credentials.json`。
pub async fn run_bind(data_dir: &Path, source: &str) -> Result<(String, String)> {
    let base = connect_base_url();
    let client = reqwest::Client::builder().timeout(Duration::from_secs(15)).build()?;
    let key_b64 = generate_key();
    let mut task_id = create_task_at(&client, &base, &key_b64).await?;
    print_qr(&build_connect_url_at(&base, &task_id, source));

    loop {
        tokio::select! {
            _ = tokio::signal::ctrl_c() => anyhow::bail!("已取消扫码绑定"),
            _ = tokio::time::sleep(POLL_INTERVAL) => {}
        }
        let data = poll_once_at(&client, &base, &task_id).await?;
        let status = data.get("status").and_then(|x| x.as_i64()).unwrap_or(0);
        match status {
            2 => {
                let app_id = extract_app_id(&data);
                let encrypted = data.get("bot_encrypt_secret").and_then(|x| x.as_str()).unwrap_or("");
                if app_id.is_empty() || encrypted.is_empty() {
                    anyhow::bail!("扫码成功但响应缺少 bot_appid / bot_encrypt_secret");
                }
                let secret = decrypt_secret(&key_b64, encrypted)?;
                write_credentials(data_dir, &app_id, &secret)?;
                let path = data_dir.join("qq_credentials.json");
                println!("绑定成功！AppID={app_id}，AppSecret 已保存到 {}", path.display());
                println!("（文件权限已收紧，请勿提交到 git；也可继续用环境变量 QQBOT_APP_ID / QQBOT_APP_SECRET 覆盖。）");
                return Ok((app_id, secret));
            }
            3 => {
                task_id = create_task_at(&client, &base, &key_b64).await?;
                println!("二维码已过期，已刷新：");
                print_qr(&build_connect_url_at(&base, &task_id, source));
            }
            1 | 0 => { /* 等待扫码 / 未扫 */ }
            other => { eprintln!("[qq-bind] 未知状态 {other}，继续轮询…"); }
        }
    }
}

/// 写入凭据文件（仅写 `data_dir`，0600）。
pub fn write_credentials(data_dir: &Path, app_id: &str, app_secret: &str) -> Result<()> {
    std::fs::create_dir_all(data_dir).ok();
    let path = data_dir.join("qq_credentials.json");
    let body = json!({ "app_id": app_id, "app_secret": app_secret });
    let tmp = data_dir.join("qq_credentials.json.tmp");
    std::fs::write(&tmp, serde_json::to_string_pretty(&body)?)?;
    #[cfg(unix)]
    {
        use std::os::unix::fs::PermissionsExt;
        let _ = std::fs::set_permissions(&tmp, std::fs::Permissions::from_mode(0o600));
    }
    std::fs::rename(&tmp, &path)?;
    Ok(())
}

/// 读取凭据文件（不存在返回 None）。
pub fn load_credentials(data_dir: &Path) -> Option<(String, String)> {
    let text = std::fs::read_to_string(data_dir.join("qq_credentials.json")).ok()?;
    let v: Value = serde_json::from_str(&text).ok()?;
    let id = v.get("app_id").and_then(|x| x.as_str()).unwrap_or("").trim().to_string();
    let sec = v.get("app_secret").and_then(|x| x.as_str()).unwrap_or("").trim().to_string();
    if id.is_empty() || sec.is_empty() { None } else { Some((id, sec)) }
}

/// 删除凭据文件（解绑 / 登出用）。
pub fn remove_credentials(data_dir: &Path) {
    let _ = std::fs::remove_file(data_dir.join("qq_credentials.json"));
}

// ---------------- 浏览器登录会话（--serve 的 /qq 页面） ----------------

#[derive(Clone)]
struct LoginState {
    status: String,
    message: String,
    qr_svg: Option<String>,
    qr_url: Option<String>,
    started_at: i64,
    finished: bool,
    refresh_count: usize,
    app_id: Option<String>,
}

/// 浏览器扫码绑定会话：后台轮询 q.qq.com，`view()` 给登录页轮询展示；
/// 成功时把凭据写入 `data_dir/qq_credentials.json`（随后由 API 层热启动 QQ 通道）。
#[derive(Clone)]
pub struct QqLoginManager {
    inner: Arc<AsyncMutex<LoginState>>,
    cancel: CancelToken,
}

impl QqLoginManager {
    /// 以默认站点 + 2 秒轮询启动。
    pub async fn start_new(data_dir: PathBuf, source: String) -> Result<Self> {
        Self::start_with_base(data_dir, source, connect_base_url(), POLL_INTERVAL).await
    }

    /// 可注入站点基址与轮询间隔（单测用）。
    pub async fn start_with_base(data_dir: PathBuf, source: String, base: String, poll_interval: Duration) -> Result<Self> {
        let client = reqwest::Client::builder().timeout(Duration::from_secs(15)).build()?;
        let key_b64 = generate_key();
        let task_id = create_task_at(&client, &base, &key_b64).await?;
        let url = build_connect_url_at(&base, &task_id, &source);
        let svg = crate::qr::qr_svg(&url, 4).ok();
        let cancel = CancelToken::new();
        let mgr = Self {
            cancel: cancel.clone(),
            inner: Arc::new(AsyncMutex::new(LoginState {
                status: "wait".into(),
                message: "请用手机 QQ 扫码绑定机器人".into(),
                qr_svg: svg,
                qr_url: Some(url),
                started_at: chrono::Local::now().timestamp_millis(),
                finished: false,
                refresh_count: 0,
                app_id: None,
            })),
        };
        let mgr2 = mgr.clone();
        tokio::spawn(async move {
            let mut task_id = task_id;
            let mut failures = 0usize;
            let mut tick = tokio::time::interval(poll_interval.max(Duration::from_millis(10)));
            tick.tick().await;
            loop {
                if cancel.is_cancelled() { break; }
                tokio::select! {
                    _ = cancel.cancelled() => break,
                    _ = tick.tick() => {}
                }
                {
                    let st = mgr2.inner.lock().await;
                    if st.finished { break; }
                }
                let polled = tokio::select! {
                    _ = cancel.cancelled() => break,
                    r = poll_once_at(&client, &base, &task_id) => r,
                };
                if cancel.is_cancelled() { break; }
                match polled {
                    Ok(data) => {
                        failures = 0;
                        let status = data.get("status").and_then(|x| x.as_i64()).unwrap_or(0);
                        match status {
                            2 => {
                                let app_id = extract_app_id(&data);
                                let encrypted = data.get("bot_encrypt_secret").and_then(|x| x.as_str()).unwrap_or("");
                                let result: Result<(String, String)> = if app_id.is_empty() || encrypted.is_empty() {
                                    Err(anyhow!("扫码成功但响应缺少 bot_appid / bot_encrypt_secret"))
                                } else {
                                    decrypt_secret(&key_b64, encrypted)
                                        .and_then(|secret| write_credentials(&data_dir, &app_id, &secret).map(|_| (app_id.clone(), secret)))
                                };
                                let mut st = mgr2.inner.lock().await;
                                st.finished = true;
                                st.qr_svg = None;
                                match result {
                                    Ok((id, _)) => {
                                        st.status = "confirmed".into();
                                        st.message = "登录完成".into();
                                        st.app_id = Some(id);
                                    }
                                    Err(e) => {
                                        st.status = "error".into();
                                        st.message = format!("绑定失败：{e}");
                                    }
                                }
                                break;
                            }
                            3 => {
                                let need_refresh = {
                                    let mut st = mgr2.inner.lock().await;
                                    st.refresh_count += 1;
                                    if st.refresh_count > MAX_QR_REFRESH {
                                        st.status = "expired".into();
                                        st.message = "二维码多次过期，请重新发起".into();
                                        st.finished = true;
                                        st.qr_svg = None;
                                        false
                                    } else {
                                        st.message = "二维码已过期，正在刷新…".into();
                                        true
                                    }
                                };
                                if !need_refresh { break; }
                                match create_task_at(&client, &base, &key_b64).await {
                                    Ok(new_id) => {
                                        task_id = new_id;
                                        let url = build_connect_url_at(&base, &task_id, &source);
                                        let svg = crate::qr::qr_svg(&url, 4).ok();
                                        let mut st = mgr2.inner.lock().await;
                                        st.qr_url = Some(url);
                                        st.qr_svg = svg;
                                        st.status = "wait".into();
                                        st.message = "二维码已刷新，请重新扫码".into();
                                    }
                                    Err(e) => {
                                        let mut st = mgr2.inner.lock().await;
                                        st.status = "error".into();
                                        st.message = format!("刷新二维码失败：{e:#}");
                                        st.finished = true;
                                        break;
                                    }
                                }
                            }
                            1 | 0 => {
                                let mut st = mgr2.inner.lock().await;
                                if st.status == "wait" {
                                    st.message = if status == 1 { "等待手机 QQ 确认…".into() } else { "请用手机 QQ 扫码绑定机器人".into() };
                                }
                            }
                            other => {
                                eprintln!("[qq-login] 未知状态 {other}");
                            }
                        }
                    }
                    Err(e) => {
                        failures += 1;
                        if failures >= 3 {
                            let mut st = mgr2.inner.lock().await;
                            st.status = "error".into();
                            st.message = format!("轮询失败：{e:#}");
                            st.finished = true;
                            st.qr_svg = None;
                            break;
                        }
                    }
                }
            }
        });
        Ok(mgr)
    }

    /// 取消进行中的轮询任务（重新生成二维码 / 解绑时调用），避免旧任务事后写凭据。
    pub fn cancel(&self) { self.cancel.cancel(); }

    /// 登录页轮询视图（QR SVG 内联，不返回 key / secret）。
    pub async fn view(&self) -> Value {
        let st = self.inner.lock().await;
        json!({
            "active": !st.finished,
            "finished": st.finished,
            "status": st.status,
            "message": st.message,
            "has_qr": st.qr_svg.is_some(),
            "qr_svg": st.qr_svg,
            "qr_url": st.qr_url,
            "app_id": st.app_id,
            "started_at": st.started_at,
        })
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use aes_gcm::aead::generic_array::GenericArray;

    /// 用同款 aes-gcm 加密出 `iv || ct || tag` 再 base64，验证 decrypt_secret 能还原。
    fn encrypt_like_qq(key_b64: &str, secret: &str) -> String {
        let key = base64::engine::general_purpose::STANDARD.decode(key_b64).unwrap();
        let cipher = Aes256Gcm::new_from_slice(&key).unwrap();
        let mut iv = [0u8; 12];
        rand::thread_rng().fill_bytes(&mut iv);
        let nonce = GenericArray::from_slice(&iv);
        let mut buf = secret.as_bytes().to_vec();
        let tag = cipher.encrypt_in_place_detached(nonce, b"", &mut buf).unwrap();
        let mut blob = iv.to_vec();
        blob.extend_from_slice(&buf);
        blob.extend_from_slice(&tag);
        base64::engine::general_purpose::STANDARD.encode(blob)
    }

    #[test]
    fn decrypt_secret_roundtrip_and_errors() {
        let key = generate_key();
        let enc = encrypt_like_qq(&key, "my-app-secret");
        assert_eq!(decrypt_secret(&key, &enc).unwrap(), "my-app-secret");
        // 错 key / 坏数据都应报错
        let other = generate_key();
        assert!(decrypt_secret(&other, &enc).is_err());
        assert!(decrypt_secret(&key, "不是base64").is_err());
        assert!(decrypt_secret(&key, &base64::engine::general_purpose::STANDARD.encode([0u8; 10])).is_err());
    }

    #[test]
    fn connect_url_and_credentials_file() {
        let url = build_connect_url("task-1", "我的源");
        assert!(url.starts_with("https://q.qq.com/qqbot/openclaw/connect.html?task_id=task-1"));
        assert!(url.contains("&_wv=2"));
        let dir = tempfile::tempdir().unwrap();
        assert!(load_credentials(dir.path()).is_none());
        write_credentials(dir.path(), "123456", "sec-test").unwrap();
        assert_eq!(load_credentials(dir.path()), Some(("123456".to_string(), "sec-test".to_string())));
        remove_credentials(dir.path());
        assert!(load_credentials(dir.path()).is_none());
    }

    /// 浏览器登录会话完整流程：create_bind_task → pending → completed（解密并落盘）。
    #[tokio::test]
    async fn login_manager_task_completion_flow() {
        use axum::{extract::State, routing::post, Json, Router};
        use std::sync::atomic::{AtomicUsize, Ordering};
        use std::sync::Mutex as StdMutex;

        struct Mock { key: StdMutex<String>, polls: AtomicUsize }
        async fn create(State(m): State<Arc<Mock>>, Json(body): Json<Value>) -> Json<Value> {
            *m.key.lock().unwrap() = body["key"].as_str().unwrap_or("").to_string();
            Json(json!({ "retcode": 0, "data": { "task_id": "task-1" } }))
        }
        async fn poll(State(m): State<Arc<Mock>>) -> Json<Value> {
            let n = m.polls.fetch_add(1, Ordering::SeqCst);
            if n == 0 {
                Json(json!({ "retcode": 0, "data": { "status": 1 } }))
            } else {
                let key = m.key.lock().unwrap().clone();
                let enc = encrypt_like_qq(&key, "secret-from-qr");
                Json(json!({ "retcode": 0, "data": { "status": 2, "bot_appid": 1900000001u64, "bot_encrypt_secret": enc } }))
            }
        }
        let mock = Arc::new(Mock { key: StdMutex::new(String::new()), polls: AtomicUsize::new(0) });
        let app = Router::new()
            .route("/lite/create_bind_task", post(create))
            .route("/lite/poll_bind_result", post(poll))
            .with_state(mock.clone());
        let listener = tokio::net::TcpListener::bind("127.0.0.1:0").await.unwrap();
        let addr = listener.local_addr().unwrap();
        tokio::spawn(async move { let _ = axum::serve(listener, app).await; });

        let dir = tempfile::tempdir().unwrap();
        let mgr = QqLoginManager::start_with_base(
            dir.path().to_path_buf(), "源".into(), format!("http://{addr}"), Duration::from_millis(20),
        ).await.unwrap();
        let v0 = mgr.view().await;
        assert_eq!(v0["status"], "wait");
        assert!(v0["qr_svg"].as_str().unwrap().starts_with("<svg"));
        assert!(v0["qr_url"].as_str().unwrap().contains("task_id=task-1"));

        let mut confirmed = false;
        for _ in 0..100 {
            let v = mgr.view().await;
            if v["status"] == "confirmed" { confirmed = true; break; }
            tokio::time::sleep(Duration::from_millis(20)).await;
        }
        assert!(confirmed, "登录会话应在轮询后进入 confirmed：{}", mgr.view().await);
        assert_eq!(load_credentials(dir.path()), Some(("1900000001".to_string(), "secret-from-qr".to_string())));
    }
}
