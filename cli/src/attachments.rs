//! 入站附件下载与图片编码（QQ / 微信通道共用）。
//!
//! 安全约束对齐 dsh-qqbot 的下载器：只允许 HTTPS（测试回环 HTTP 例外）、拒绝解析到
//! 私有 / 回环 / 链路本地地址的主机（SSRF 防护）、限制体积上限与超时。

use anyhow::{anyhow, Context, Result};
use base64::Engine as _;
use futures::StreamExt;
use std::net::IpAddr;
use std::time::Duration;

/// 单张入站图片下载上限（10MB）。
pub const MAX_IMAGE_BYTES: usize = 10 * 1024 * 1024;
/// 单个入站文件下载上限（20MB）。
pub const MAX_FILE_BYTES: usize = 20 * 1024 * 1024;

/// 按魔数识别图片 MIME（不信平台声明的 Content-Type）。
pub fn sniff_image_mime(bytes: &[u8]) -> &'static str {
    if bytes.len() >= 8 && bytes[0] == 0x89 && bytes[1] == b'P' && bytes[2] == b'N' && bytes[3] == b'G' { return "image/png"; }
    if bytes.len() >= 3 && bytes[0] == 0xFF && bytes[1] == 0xD8 && bytes[2] == 0xFF { return "image/jpeg"; }
    if bytes.len() >= 6 && (&bytes[..6] == b"GIF87a" || &bytes[..6] == b"GIF89a") { return "image/gif"; }
    if bytes.len() >= 12 && &bytes[..4] == b"RIFF" && &bytes[8..12] == b"WEBP" { return "image/webp"; }
    if bytes.len() >= 2 && &bytes[..2] == b"BM" { return "image/bmp"; }
    "application/octet-stream"
}

/// 图片 MIME → 落盘扩展名。
pub fn image_ext(bytes: &[u8]) -> &'static str {
    match sniff_image_mime(bytes) {
        "image/png" => "png",
        "image/jpeg" => "jpg",
        "image/gif" => "gif",
        "image/webp" => "webp",
        "image/bmp" => "bmp",
        _ => "bin",
    }
}

/// 字节 → `data:<mime>;base64,...`（OpenAI 兼容的多模态 image_url 用）。
pub fn image_data_url(bytes: &[u8]) -> String {
    format!("data:{};base64,{}", sniff_image_mime(bytes), base64::engine::general_purpose::STANDARD.encode(bytes))
}

/// 把 `//host/path` 补成 `https://host/path`。
pub fn normalize_url(url: &str) -> String {
    let u = url.trim();
    if u.starts_with("//") { format!("https:{u}") } else { u.to_string() }
}

fn is_private_ip(ip: IpAddr) -> bool {
    match ip {
        IpAddr::V4(v4) => {
            let o = v4.octets();
            v4.is_loopback() || v4.is_private() || v4.is_link_local() || v4.is_unspecified()
                || v4.is_multicast() || o[0] == 0
                || (o[0] == 100 && (o[1] & 0xC0) == 64) // 100.64.0.0/10
        }
        IpAddr::V6(v6) => {
            v6.is_loopback() || v6.is_unspecified() || v6.is_multicast()
                || (v6.segments()[0] & 0xfe00) == 0xfc00 // ULA
                || (v6.segments()[0] & 0xffc0) == 0xfe80 // link-local
        }
    }
}

/// 校验 URL 并解析地址：只允许 https（`allow_loopback` 时允许 http + 回环，供单测/本机调试）；
/// 拒绝私有 / 回环 / 链路本地地址（防 SSRF）。
pub async fn check_url(url: &str, allow_loopback: bool) -> Result<url::Url> {
    let parsed = url::Url::parse(url).with_context(|| format!("非法 URL：{url}"))?;
    let scheme = parsed.scheme();
    let host = parsed.host_str().ok_or_else(|| anyhow!("URL 缺少主机名"))?.to_string();
    let port = parsed.port_or_known_default().unwrap_or(if scheme == "https" { 443 } else { 80 });
    let is_loopback_host = matches!(host.as_str(), "127.0.0.1" | "localhost" | "::1");
    if scheme == "http" {
        if !(allow_loopback && is_loopback_host) {
            anyhow::bail!("仅允许 HTTPS 链接，拒绝：{scheme}");
        }
    } else if scheme != "https" {
        anyhow::bail!("仅允许 HTTPS 链接，拒绝：{scheme}");
    }
    // 解析所有地址并逐个检查（防 DNS rebinding 到内网）
    let addrs: Vec<IpAddr> = match tokio::net::lookup_host((host.as_str(), port)).await {
        Ok(iter) => iter.map(|a| a.ip()).collect(),
        Err(e) => anyhow::bail!("解析附件主机失败 {host}：{e}"),
    };
    if addrs.is_empty() {
        anyhow::bail!("附件主机无解析结果：{host}");
    }
    for ip in addrs {
        if allow_loopback && is_loopback_host && ip.is_loopback() { continue; }
        if is_private_ip(ip) {
            anyhow::bail!("拒绝访问内网地址：{host} -> {ip}");
        }
    }
    Ok(parsed)
}

/// 下载 URL 内容（带 SSRF 校验、体积上限、30 秒超时）。通道生产路径 `allow_loopback=false`。
pub async fn download_url(url: &str, max_bytes: usize, allow_loopback: bool) -> Result<Vec<u8>> {
    let normalized = normalize_url(url);
    let _checked = check_url(&normalized, allow_loopback).await?;
    let client = reqwest::Client::builder()
        .timeout(Duration::from_secs(30))
        .redirect(reqwest::redirect::Policy::limited(3))
        .build()
        .context("构造附件下载客户端失败")?;
    let resp = client.get(&normalized).send().await.context("下载附件失败")?;
    let status = resp.status();
    if !status.is_success() {
        anyhow::bail!("附件下载 HTTP {status}");
    }
    if let Some(len) = resp.content_length() {
        if len as usize > max_bytes {
            anyhow::bail!("附件超过大小上限（{} > {} 字节）", len, max_bytes);
        }
    }
    let mut out: Vec<u8> = Vec::new();
    let mut stream = resp.bytes_stream();
    while let Some(chunk) = stream.next().await {
        let chunk = chunk.context("读取附件数据失败")?;
        if out.len() + chunk.len() > max_bytes {
            anyhow::bail!("附件超过大小上限（>{max_bytes} 字节）");
        }
        out.extend_from_slice(&chunk);
    }
    if out.is_empty() { anyhow::bail!("附件内容为空"); }
    Ok(out)
}

/// 解析微信 CDN 的 `aes_key`（两种编码：base64(16 字节) 或 base64(32 位 hex 字符串)）。
pub fn parse_wx_aes_key(aes_key_b64: &str) -> Result<[u8; 16]> {
    let decoded = base64::engine::general_purpose::STANDARD
        .decode(aes_key_b64.trim())
        .map_err(|_| anyhow!("aes_key 不是合法 base64"))?;
    if decoded.len() == 16 {
        let mut out = [0u8; 16];
        out.copy_from_slice(&decoded);
        return Ok(out);
    }
    if decoded.len() == 32 && decoded.iter().all(|b| b.is_ascii_hexdigit()) {
        let s = std::str::from_utf8(&decoded).map_err(|_| anyhow!("aes_key 非法"))?;
        let mut out = [0u8; 16];
        for i in 0..16 {
            out[i] = u8::from_str_radix(&s[i * 2..i * 2 + 2], 16).map_err(|_| anyhow!("aes_key 非法 hex"))?;
        }
        return Ok(out);
    }
    anyhow::bail!("aes_key 无法解析为 16 字节密钥（解码长度={}）", decoded.len());
}

/// 微信 CDN 图片的 AES-128-ECB（PKCS7）解密。`key_b64` 来自 `parse` 前的原始 base64 串。
pub fn decrypt_wx_image(ciphertext: &[u8], aes_key_b64: &str) -> Result<Vec<u8>> {
    use aes::cipher::{BlockDecrypt, KeyInit};
    let key = parse_wx_aes_key(aes_key_b64)?;
    if ciphertext.is_empty() || ciphertext.len() % 16 != 0 {
        anyhow::bail!("密文长度不是 16 的倍数");
    }
    let cipher = aes::Aes128::new_from_slice(&key).map_err(|_| anyhow!("AES-128 key 初始化失败"))?;
    let mut out = ciphertext.to_vec();
    for block in out.chunks_exact_mut(16) {
        cipher.decrypt_block(aes::cipher::generic_array::GenericArray::from_mut_slice(block));
    }
    // 去 PKCS7 padding
    let Some(&pad_byte) = out.last() else {
        anyhow::bail!("PKCS7 padding 非法：密文为空");
    };
    let pad = pad_byte as usize;
    if pad == 0 || pad > 16 || pad > out.len() || out[out.len() - pad..].iter().any(|b| *b as usize != pad) {
        anyhow::bail!("PKCS7 padding 非法");
    }
    out.truncate(out.len() - pad);
    Ok(out)
}

#[cfg(test)]
mod tests {
    use super::*;
    use aes::cipher::{BlockEncrypt, KeyInit};

    #[test]
    fn sniff_mime_and_data_url() {
        let png = [0x89, b'P', b'N', b'G', 0x0D, 0x0A, 0x1A, 0x0A, 1, 2];
        assert_eq!(sniff_image_mime(&png), "image/png");
        assert_eq!(image_ext(&png), "png");
        assert!(image_data_url(&png).starts_with("data:image/png;base64,"));
        assert_eq!(sniff_image_mime(&[0xFF, 0xD8, 0xFF, 0xE0]), "image/jpeg");
        assert_eq!(sniff_image_mime(b"GIF89a...."), "image/gif");
        assert_eq!(sniff_image_mime(b"RIFF\0\0\0\0WEBP"), "image/webp");
        assert_eq!(sniff_image_mime(b"plain bytes"), "application/octet-stream");
        assert_eq!(normalize_url("//cdn.example/a"), "https://cdn.example/a");
    }

    #[tokio::test]
    async fn ssrf_blocks_private_and_plain_http() {
        // 生产模式（不允许回环）拒绝 localhost / 127.0.0.1 与 http
        assert!(check_url("http://127.0.0.1:8080/a", false).await.is_err());
        assert!(check_url("https://127.0.0.1/a", false).await.is_err());
        assert!(check_url("https://10.0.0.1/a", false).await.is_err());
        assert!(check_url("https://169.254.169.254/latest/meta-data", false).await.is_err());
        assert!(check_url("https://[::1]/a", false).await.is_err());
        assert!(check_url("file:///etc/passwd", false).await.is_err());
        // 测试回环模式允许 http://127.0.0.1
        assert!(check_url("http://127.0.0.1:8080/a", true).await.is_ok());
    }

    fn encrypt_wx(plain: &[u8], key_b64: &str) -> Vec<u8> {
        let key = parse_wx_aes_key(key_b64).unwrap();
        let cipher = aes::Aes128::new_from_slice(&key).unwrap();
        let pad = 16 - (plain.len() % 16);
        let mut data = plain.to_vec();
        for _ in 0..pad { data.push(pad as u8); }
        for block in data.chunks_exact_mut(16) {
            cipher.encrypt_block(aes::cipher::generic_array::GenericArray::from_mut_slice(block));
        }
        data
    }

    #[test]
    fn wx_aes_key_forms_and_ecb_decrypt() {
        let key_bytes = [7u8; 16];
        let b64 = base64::engine::general_purpose::STANDARD.encode(key_bytes);
        // 形式 1：base64(16 字节)
        let ct = encrypt_wx(b"hello wx image", &b64);
        assert_eq!(decrypt_wx_image(&ct, &b64).unwrap(), b"hello wx image");
        // 形式 2：base64(32 位 hex 字符串)
        let hex_str: String = key_bytes.iter().map(|b| format!("{b:02x}")).collect();
        let b64_hex = base64::engine::general_purpose::STANDARD.encode(hex_str.as_bytes());
        let ct2 = encrypt_wx(b"another image", &b64_hex);
        assert_eq!(decrypt_wx_image(&ct2, &b64_hex).unwrap(), b"another image");
        // 错 key / 坏数据
        let wrong = base64::engine::general_purpose::STANDARD.encode([9u8; 16]);
        assert!(decrypt_wx_image(&ct, &wrong).is_err());
        assert!(decrypt_wx_image(b"short", &b64).is_err());
    }

    #[tokio::test]
    async fn download_loopback_mock_and_limit() {
        use axum::{routing::get, Router};
        let app = Router::new()
            .route("/img", get(|| async { vec![0x89u8, b'P', b'N', b'G', 0x0D, 0x0A, 0x1A, 0x0A, 1, 2, 3] }))
            .route("/big", get(|| async { vec![1u8; 4096] }));
        let listener = tokio::net::TcpListener::bind("127.0.0.1:0").await.unwrap();
        let addr = listener.local_addr().unwrap();
        tokio::spawn(async move { let _ = axum::serve(listener, app).await; });
        let data = download_url(&format!("http://{addr}/img"), 1024, true).await.unwrap();
        assert_eq!(sniff_image_mime(&data), "image/png");
        // 超过上限
        assert!(download_url(&format!("http://{addr}/big"), 100, true).await.is_err());
        // 生产模式不允许回环
        assert!(download_url(&format!("http://{addr}/img"), 1024, false).await.is_err());
    }
}
