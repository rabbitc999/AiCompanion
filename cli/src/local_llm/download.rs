//! Hugging Face GGUF 权重下载、断点续传与 SHA-256 校验。
//!
//! 权重始终落到用户本机 `<data_dir>/models/<repo>/`，不随程序分发；
//! 下载先写 `.part` 临时文件，校验通过后再原子 rename，避免半成品被当成可用模型。

use anyhow::{anyhow, Context, Result};
use serde_json::Value;
use sha2::{Digest, Sha256};
use std::path::{Path, PathBuf};
use tokio::io::AsyncWriteExt;

// ---- 路径与校验 ----

/// 取 HF 端点，`HF_ENDPOINT` 可指向镜像；默认官方站点。
pub fn hf_endpoint() -> String {
    std::env::var("HF_ENDPOINT")
        .map(|s| s.trim().trim_end_matches('/').to_string())
        .unwrap_or_else(|_| "https://huggingface.co".into())
}

/// 拼出 HF 文件直链。
pub fn build_resolve_url(repo: &str, file: &str) -> String {
    format!("{}/{}/resolve/main/{}", hf_endpoint(), repo.trim_matches('/'), file)
}

/// 拼出 HF 文件树 API 地址（用于精确文件名回退查找）。
pub fn build_tree_url(repo: &str) -> String {
    format!("{}/api/models/{}/tree/main", hf_endpoint(), repo.trim_matches('/'))
}

/// 计算文件 SHA-256（十六进制小写），流式读取，不整文件入内存。
pub async fn sha256_file(path: &Path) -> Result<String> {
    let mut file = tokio::fs::File::open(path)
        .await.with_context(|| format!("打开文件失败：{}", path.display()))?;
    let mut hasher = Sha256::new();
    let mut buf = vec![0u8; 1024 * 1024];
    loop {
        let n = tokio::io::AsyncReadExt::read(&mut file, &mut buf).await?;
        if n == 0 { break; }
        hasher.update(&buf[..n]);
    }
    Ok(format!("{:x}", hasher.finalize()))
}

/// 解析 HF `/api/models/<repo>/tree/main` 响应，筛出 `.gguf` 文件名。
/// 返回按名称排序的列表，方便匹配量化档与分片。
pub fn parse_gguf_tree(json: &Value) -> Vec<String> {
    let Some(arr) = json.as_array() else { return Vec::new() };
    let mut files: Vec<String> = arr.iter()
        .filter_map(|item| item.get("path").and_then(|v| v.as_str()))
        .filter(|p| p.to_ascii_lowercase().ends_with(".gguf"))
        .map(|p| p.to_string())
        .collect();
    files.sort();
    files
}

/// 从文件树里挑出匹配量化档的文件（优先根目录、非分片）。
pub fn pick_quant_file(files: &[String], quant: &str) -> Option<String> {
    let upper = quant.to_ascii_uppercase();
    let matched: Vec<&String> = files.iter()
        .filter(|f| f.to_ascii_uppercase().contains(&upper))
        .collect();
    matched.iter()
        .copied()
        .min_by_key(|f| (f.contains('/'), f.len()))
        .cloned()
}

// ---- 下载 ----

/// 下载描述。
#[derive(Debug, Clone)]
pub struct DownloadTarget {
    /// HF 仓库，如 `Qwen/Qwen3-4B-GGUF`。
    pub repo: String,
    /// 仓库内文件路径，如 `Qwen3-4B-Q4_K_M.gguf`。
    pub file: String,
    /// 本机落盘路径。
    pub dest: PathBuf,
    /// 可选 SHA-256（小写十六进制）；提供时强制校验。
    pub expected_sha256: Option<String>,
}

/// 下载结果，供向导展示与落配置。
#[derive(Debug, Clone)]
pub struct DownloadOutcome {
    /// 最终权重路径。
    pub path: PathBuf,
    /// 实际字节数。
    pub bytes: u64,
    /// 实测 SHA-256。
    pub sha256: String,
    /// 是否命中已有文件（未重新下载）。
    pub reused: bool,
}

/// 执行下载（支持断点续传与 SHA-256 校验）。
///
/// `on_progress(done_bytes, total_bytes)` 在每批数据到达后回调；`total_bytes` 未知时为 0。
pub async fn download<F>(target: &DownloadTarget, mut on_progress: F) -> Result<DownloadOutcome>
where
    F: FnMut(u64, u64),
{
    let parent = target.dest.parent().ok_or_else(|| anyhow!("目标路径缺少父目录"))?;
    tokio::fs::create_dir_all(parent).await
        .with_context(|| format!("创建模型目录失败：{}", parent.display()))?;
    let part = target.dest.with_extension("gguf.part");
    let mut done: u64 = 0;

    if target.dest.is_file() {
        let meta = tokio::fs::metadata(&target.dest).await?;
        if meta.len() > 0 {
            let sha = sha256_file(&target.dest).await?;
            if target.expected_sha256.as_deref().map(|e| e.eq_ignore_ascii_case(&sha)).unwrap_or(true) {
                on_progress(meta.len(), meta.len());
                return Ok(DownloadOutcome { path: target.dest.clone(), bytes: meta.len(), sha256: sha, reused: true });
            }
        }
        let _ = tokio::fs::remove_file(&target.dest).await;
    }
    if part.is_file() {
        done = tokio::fs::metadata(&part).await?.len();
    }

    let client = reqwest::Client::builder()
        .timeout(std::time::Duration::from_secs(600))
        .build()?;
    let url = build_resolve_url(&target.repo, &target.file);
    let mut req = client.get(&url);
    if done > 0 { req = req.header("Range", format!("bytes={done}-")); }
    let mut resp = req.send().await.with_context(|| format!("请求权重失败：{url}"))?;
    // 服务器不支持 Range 时返回 200，从头重写。
    if resp.status() == reqwest::StatusCode::OK && done > 0 {
        done = 0;
    } else if !resp.status().is_success() && resp.status() != reqwest::StatusCode::PARTIAL_CONTENT {
        return Err(anyhow!("下载权重失败：HTTP {}（{url}）", resp.status()));
    }
    let total = resp.content_length().unwrap_or(0).saturating_add(done);
    let append = done > 0;
    let mut out = tokio::fs::OpenOptions::new()
        .create(true).write(true).append(append).truncate(!append)
        .open(&part).await?;
    if !append {
        on_progress(0, total);
    }
    while let Some(chunk) = resp.chunk().await.context("读取下载流失败")? {
        out.write_all(&chunk).await?;
        done += chunk.len() as u64;
        on_progress(done, total);
    }
    out.flush().await?;
    drop(out);

    let sha = sha256_file(&part).await?;
    if let Some(expected) = &target.expected_sha256 {
        if !expected.eq_ignore_ascii_case(&sha) {
            let _ = tokio::fs::remove_file(&part).await;
            return Err(anyhow!("SHA-256 校验失败：期望 {expected}，实际 {sha}"));
        }
    }
    tokio::fs::rename(&part, &target.dest).await
        .with_context(|| format!("原子落盘失败：{}", target.dest.display()))?;
    Ok(DownloadOutcome { path: target.dest.clone(), bytes: done, sha256: sha, reused: false })
}

/// 当预设文件名 404 时，查询 HF 文件树并按量化档精确查找。
pub async fn resolve_remote_file(repo: &str, quant: &str, fallback: &str) -> Result<String> {
    let url = build_tree_url(repo);
    let resp = reqwest::Client::new().get(&url).send().await
        .with_context(|| format!("查询模型文件树失败：{url}"))?;
    if !resp.status().is_success() {
        return Ok(fallback.to_string());
    }
    let json: Value = resp.json().await?;
    let files = parse_gguf_tree(&json);
    if let Some(picked) = pick_quant_file(&files, quant) {
        return Ok(picked);
    }
    // 多分片模型：返回 `-00001-of-` 分片首文件，由调用方顺序下载同名分片。
    if let Some(first) = files.iter().find(|f| f.contains("-00001-of-")) {
        return Ok(first.clone());
    }
    Ok(fallback.to_string())
}

/// 根据首分片路径推导同一模型的全部分片路径（如 `-00001-of-00003.gguf`）。
pub fn shards_for_first(first: &str) -> Vec<String> {
    let Some((prefix, tail)) = first.split_once("-00001-of-") else {
        return vec![first.to_string()];
    };
    let Some((count_str, ext)) = tail.split_once('.') else {
        return vec![first.to_string()];
    };
    let Ok(count) = count_str.parse::<usize>() else {
        return vec![first.to_string()];
    };
    (1..=count).map(|i| format!("{prefix}-{i:05}-of-{count_str}.{ext}")).collect()
}

// ---- 单元测试 ----

#[cfg(test)]
mod tests {
    use super::*;
    /// 串行化 HF_ENDPOINT 环境变量的读写，避免并行测试互相干扰。
    static HF_ENV_LOCK: std::sync::Mutex<()> = std::sync::Mutex::new(());

    #[test]
    fn resolve_url_and_tree_url() {
        let _guard = HF_ENV_LOCK.lock().unwrap();
        assert_eq!(build_resolve_url("Qwen/Qwen3-4B-GGUF", "Qwen3-4B-Q4_K_M.gguf"),
            "https://huggingface.co/Qwen/Qwen3-4B-GGUF/resolve/main/Qwen3-4B-Q4_K_M.gguf");
        assert_eq!(build_tree_url("Qwen/Qwen3-4B-GGUF"),
            "https://huggingface.co/api/models/Qwen/Qwen3-4B-GGUF/tree/main");
    }

    #[test]
    fn parse_tree_and_pick_quant() {
        let json = serde_json::json!([
            {"path": "README.md"},
            {"path": "Qwen3-4B-Q4_K_M.gguf"},
            {"path": "Qwen3-4B-Q8_0.gguf"},
            {"path": "sub/Qwen3-4B-Q4_K_M.gguf"}
        ]);
        let files = parse_gguf_tree(&json);
        assert_eq!(files.len(), 3);
        assert_eq!(pick_quant_file(&files, "Q8_0").as_deref(), Some("Qwen3-4B-Q8_0.gguf"));
        assert_eq!(pick_quant_file(&files, "Q4_K_M").as_deref(), Some("Qwen3-4B-Q4_K_M.gguf"));
    }

    #[test]
    fn shards_expand_from_first() {
        let shards = shards_for_first("Qwen3-32B-Q4_K_M-00001-of-00003.gguf");
        assert_eq!(shards.len(), 3);
        assert_eq!(shards[2], "Qwen3-32B-Q4_K_M-00003-of-00003.gguf");
        assert_eq!(shards_for_first("single.gguf"), vec!["single.gguf"]);
    }

    #[tokio::test]
    async fn sha256_of_known_bytes() {
        let dir = tempfile::tempdir().unwrap();
        let p = dir.path().join("a.bin");
        tokio::fs::write(&p, b"abc").await.unwrap();
        assert_eq!(sha256_file(&p).await.unwrap(),
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
    }

    /// 用本机 mock HTTP 服务验证下载落盘、SHA-256 校验、复用与失败清理。
    #[tokio::test]
    async fn download_verifies_sha_and_reuses_existing_file() {
        use axum::{body::Body, routing::get, Router};
        let payload = b"fake-gguf-bytes".to_vec();
        let expected = {
            use sha2::Digest;
            format!("{:x}", sha2::Sha256::digest(&payload))
        };
        let data = payload.clone();
        let app = Router::new().route("/owner/repo/resolve/main/test.gguf", get(move || {
            let data = data.clone();
            async move { Body::from(data) }
        }));
        let listener = tokio::net::TcpListener::bind("127.0.0.1:0").await.unwrap();
        let port = listener.local_addr().unwrap().port();
        let handle = tokio::spawn(async move { axum::serve(listener, app).await.unwrap() });

        let dir = tempfile::tempdir().unwrap();
        let dest = dir.path().join("test.gguf");
        let mut target = DownloadTarget {
            repo: "owner/repo".into(), file: "test.gguf".into(),
            dest: dest.clone(), expected_sha256: Some(expected.clone()),
        };
        // HF_ENDPOINT 由进程环境变量决定，这里临时设为本机 mock 并在测试结束后恢复。
        let _guard = HF_ENV_LOCK.lock().unwrap();
        let prev = std::env::var("HF_ENDPOINT").ok();
        std::env::set_var("HF_ENDPOINT", format!("http://127.0.0.1:{port}"));
        let mut progress = Vec::new();
        let out = download(&target, |done, total| progress.push((done, total))).await.unwrap();
        assert_eq!(out.bytes, payload.len() as u64);
        assert_eq!(out.sha256, expected);
        assert!(!out.reused);
        assert_eq!(std::fs::read(&dest).unwrap(), payload);
        assert!(!progress.is_empty());

        let reused = download(&target, |_, _| {}).await.unwrap();
        assert!(reused.reused);

        target.expected_sha256 = Some("0000".into());
        let _ = tokio::fs::remove_file(&dest).await;
        assert!(download(&target, |_, _| {}).await.is_err());
        assert!(!dest.with_extension("gguf.part").exists());

        match prev { Some(v) => std::env::set_var("HF_ENDPOINT", v), None => std::env::remove_var("HF_ENDPOINT") }
        handle.abort();
    }
}
