//! 手机备份同步服务（由已删除的独立 `aicompanion-backup-server` 二进制焊入）。
//!
//! 手机 App 的「备份到电脑 / 从电脑加载」需要一个局域网 TCP 中转端。
//! 现在 `reply-cli --sync` 自带该能力，减少一个要维护的二进制。
//! 用法见 CLI README 的「手机备份同步」一节。
//!
//! 服务端只经手已加密的 `.bak`，不接触聊天明文，也不需要知道备份密码；
//! 密码只在手机端解密时输入。无登录、无 TLS，仅适合可信局域网，切勿暴露到公网。

use anyhow::{Context, Result};
use std::fs::{self, File};
use std::io::{self, BufRead, BufReader, BufWriter, Read, Write};
use std::net::{TcpListener, TcpStream};
use std::path::{Path, PathBuf};
use std::thread;
use std::time::{Duration, SystemTime};

/// 同步服务默认监听端口。
const DEFAULT_PORT: u16 = 28302;
/// 单次上传大小上限：4 GiB。
const MAX_UPLOAD_BYTES: u64 = 4 * 1024 * 1024 * 1024;
/// Socket 读写超时：2 分钟，防止半开连接长期占用线程。
const IO_TIMEOUT: Duration = Duration::from_secs(120);

// ---- 服务配置与启动 ----

/// 同步服务配置。默认绑所有网卡、端口 28302、备份落在当前目录 `backups/`。
#[derive(Debug, Clone)]
pub struct BackupConfig {
    /// 监听地址；默认 `0.0.0.0`（仅可信局域网，勿暴露公网）。
    pub bind: String,
    /// 监听端口，默认 28302。
    pub port: u16,
    /// 存放加密 `.bak` 的目录，相对路径按启动时工作目录解析。
    pub dir: PathBuf,
}

/// 同步服务配置的默认值实现。
impl Default for BackupConfig {
    /// 默认绑所有网卡、端口 28302、备份落在当前目录 backups/。
    fn default() -> Self {
        Self {
            bind: "0.0.0.0".into(),
            port: DEFAULT_PORT,
            dir: PathBuf::from("backups"),
        }
    }
}

/// 准备备份目录并绑定 TCP 监听端口；失败原因：目录创建失败或端口绑定失败。
fn bind_listener(config: &BackupConfig) -> Result<(TcpListener, PathBuf)> {
    fs::create_dir_all(&config.dir)
        .with_context(|| format!("无法创建备份目录：{}", config.dir.display()))?;
    let dir = fs::canonicalize(&config.dir).unwrap_or_else(|_| config.dir.clone());
    let listener = TcpListener::bind((config.bind.as_str(), config.port))
        .with_context(|| format!("无法监听 {}:{}", config.bind, config.port))?;
    println!("手机备份同步服务已启动");
    println!("监听：{}:{}", config.bind, config.port);
    println!("备份目录：{}", dir.display());
    println!("手机与电脑需在同一 Wi-Fi；Windows 首次运行请在防火墙放行该端口。");
    println!("协议：UPLOAD / DOWNLOAD，传输内容是已加密的 .bak，密码不会上网。");
    Ok((listener, dir))
}

/// 监听循环：每个连接交给独立线程处理（阻塞直到 listener 关闭）。
fn accept_loop(listener: TcpListener, dir: PathBuf) {
    for incoming in listener.incoming() {
        match incoming {
            Ok(stream) => {
                let dir = dir.clone();
                thread::spawn(move || {
                    if let Err(err) = handle_client(stream, &dir) {
                        eprintln!("连接处理失败：{err}");
                    }
                });
            }
            Err(err) => eprintln!("接受连接失败：{err}"),
        }
    }
}

/// 启动同步服务并阻塞处理连接，直到进程结束。
/// 参数 `config` 为监听与目录配置；失败原因：目录创建或端口绑定失败。
pub fn run(config: &BackupConfig) -> Result<()> {
    let (listener, dir) = bind_listener(config)?;
    accept_loop(listener, dir);
    Ok(())
}

/// 后台启动同步服务（供 `--serve` 与本地 API / 机器人通道同开）：
/// 只做绑定与起线程，立即返回；绑定失败返回错误，由调用方决定是否只告警。
pub fn start(config: &BackupConfig) -> Result<()> {
    let (listener, dir) = bind_listener(config)?;
    thread::spawn(move || accept_loop(listener, dir));
    Ok(())
}

// ---- 连接处理与命令分派 ----

/// 处理单个手机连接：读一行请求头并按命令分派到上传/下载处理。
/// `stream` 为已接入的 TCP 连接，`dir` 为备份根目录。
fn handle_client(mut stream: TcpStream, dir: &Path) -> io::Result<()> {
    stream.set_read_timeout(Some(IO_TIMEOUT))?;
    stream.set_write_timeout(Some(IO_TIMEOUT))?;
    let peer = stream
        .peer_addr()
        .map(|addr| addr.to_string())
        .unwrap_or_else(|_| "未知设备".to_string());
    let mut reader = BufReader::new(stream.try_clone()?);
    let mut header = String::new();
    let read = reader.read_line(&mut header)?;
    if read == 0 {
        return Ok(());
    }
    if header.len() > 4096 {
        send_line(&mut stream, "ERR\t请求头过长")?;
        return Ok(());
    }
    let line = header.trim_end_matches(['\r', '\n']);
    println!("[{peer}] {line}");

    // 命令分派：UPLOAD 后跟大小与文件名；DOWNLOAD 无参数；其余一律回错误。
    if line.starts_with("UPLOAD\t") {
        handle_upload(&mut reader, &mut stream, dir, line, &peer)?;
    } else if line == "DOWNLOAD" {
        handle_download(&mut stream, dir, &peer)?;
    } else {
        send_line(&mut stream, "ERR\t未知命令")?;
    }
    Ok(())
}

// ---- 上传与下载 ----

/// 处理 UPLOAD：校验大小后写入临时文件，收齐后原子改名到唯一目标路径。
/// `header` 形如 "UPLOAD\t大小\t文件名"；`peer` 仅用于日志。
fn handle_upload<R: BufRead>(
    reader: &mut R,
    stream: &mut TcpStream,
    dir: &Path,
    header: &str,
    peer: &str,
) -> io::Result<()> {
    let rest = &header["UPLOAD\t".len()..];
    let mut parts = rest.splitn(2, '\t');
    let size_text = parts.next().unwrap_or_default();
    let raw_name = parts.next().unwrap_or_default();
    let size = match size_text.parse::<u64>() {
        Ok(value) => value,
        Err(_) => {
            send_line(stream, "ERR\t文件大小格式错误")?;
            return Ok(());
        }
    };
    if size == 0 || size > MAX_UPLOAD_BYTES {
        send_line(stream, "ERR\t文件大小超出范围")?;
        return Ok(());
    }

    // 先写临时文件再 rename：中途断线不会留下半截备份，也不会覆盖已有文件。
    let name = safe_name(raw_name);
    let temp = dir.join(".incoming.tmp");
    let file = File::create(&temp)?;
    let mut writer = BufWriter::new(file);
    let mut limited = reader.take(size);
    let copied = match io::copy(&mut limited, &mut writer) {
        Ok(value) => value,
        Err(err) => {
            drop(writer);
            let _ = fs::remove_file(&temp);
            send_line(
                stream,
                &format!("ERR\t接收中断：{}", clean_message(&err.to_string())),
            )?;
            return Ok(());
        }
    };
    if copied != size {
        drop(writer);
        let _ = fs::remove_file(&temp);
        send_line(stream, "ERR\t备份文件不完整")?;
        return Ok(());
    }
    if let Err(err) = writer.flush() {
        drop(writer);
        let _ = fs::remove_file(&temp);
        send_line(
            stream,
            &format!("ERR\t写入失败：{}", clean_message(&err.to_string())),
        )?;
        return Ok(());
    }
    drop(writer);

    let target = unique_path(dir, &name);
    if let Err(err) = fs::rename(&temp, &target) {
        let _ = fs::remove_file(&temp);
        send_line(
            stream,
            &format!("ERR\t保存失败：{}", clean_message(&err.to_string())),
        )?;
        return Ok(());
    }
    let saved = target
        .file_name()
        .and_then(|name| name.to_str())
        .unwrap_or("backup.bak");
    send_line(stream, &format!("OK\t{saved}"))?;
    println!("[{peer}] 已保存 {saved}（{} KB）", size / 1024);
    Ok(())
}

/// 处理 DOWNLOAD：挑最新 .bak，先回 OK 头再原样发送文件字节。
fn handle_download(stream: &mut TcpStream, dir: &Path, peer: &str) -> io::Result<()> {
    let Some(path) = latest_backup(dir) else {
        send_line(stream, "ERR\t电脑上还没有 .bak 备份")?;
        return Ok(());
    };
    let size = fs::metadata(&path)?.len();
    let name = path
        .file_name()
        .and_then(|name| name.to_str())
        .unwrap_or("backup.bak");
    send_line(stream, &format!("OK\t{size}\t{name}"))?;
    let mut file = File::open(&path)?;
    io::copy(&mut file, stream)?;
    stream.flush()?;
    println!("[{peer}] 已发送 {name}（{} KB）", size / 1024);
    Ok(())
}

/// 按行协议发送一条响应（内容 + 换行 + 刷新）。
fn send_line(stream: &mut TcpStream, line: &str) -> io::Result<()> {
    stream.write_all(line.as_bytes())?;
    stream.write_all(b"\n")?;
    stream.flush()
}

// ---- 文件名清洗与只读查询 ----

/// 抹掉错误文本里的控制字符，避免污染单行协议响应。
fn clean_message(value: &str) -> String {
    value.replace(['\r', '\n', '\t'], " ")
}

/// 只保留安全字符并强制 `.bak` 后缀，防止路径穿越与任意文件写入。
fn safe_name(raw: &str) -> String {
    let base = Path::new(raw)
        .file_name()
        .and_then(|name| name.to_str())
        .unwrap_or("backup.bak");
    let mut name: String = base
        .chars()
        .map(|ch| {
            if ch.is_ascii_alphanumeric() || matches!(ch, '.' | '_' | '-') {
                ch
            } else {
                '_'
            }
        })
        .collect();
    if name.is_empty() || name == "." || name == ".." {
        name = "backup.bak".to_string();
    }
    if !name.to_ascii_lowercase().ends_with(".bak") {
        name.push_str(".bak");
    }
    name
}

/// 同名文件自动加 `_2`、`_3`，避免覆盖用户已有备份。
fn unique_path(dir: &Path, name: &str) -> PathBuf {
    let first = dir.join(name);
    if !first.exists() {
        return first;
    }
    let stem = if name.to_ascii_lowercase().ends_with(".bak") {
        &name[..name.len() - ".bak".len()]
    } else {
        name
    };
    for index in 2..10_000 {
        let candidate = dir.join(format!("{stem}_{index}.bak"));
        if !candidate.exists() {
            return candidate;
        }
    }
    dir.join(format!(
        "{stem}_{}.bak",
        SystemTime::now()
            .duration_since(SystemTime::UNIX_EPOCH)
            .map(|value| value.as_secs())
            .unwrap_or(0)
    ))
}

/// 按修改时间挑最新的 `.bak` 供手机下载（管理台也用只读查询最近备份）。
///
/// 公开为只读 API，只扫描目录、不创建或改动文件；目录不存在 / 无 `.bak` 时返回 `None`。
pub fn latest_backup(dir: &Path) -> Option<PathBuf> {
    let mut best: Option<(SystemTime, PathBuf)> = None;
    for entry in fs::read_dir(dir).ok()?.flatten() {
        let path = entry.path();
        let is_backup = path
            .extension()
            .and_then(|ext| ext.to_str())
            .map(|ext| ext.eq_ignore_ascii_case("bak"))
            .unwrap_or(false);
        if !path.is_file() || !is_backup {
            continue;
        }
        let modified = entry
            .metadata()
            .and_then(|meta| meta.modified())
            .unwrap_or(SystemTime::UNIX_EPOCH);
        if best
            .as_ref()
            .map(|(time, _)| modified > *time)
            .unwrap_or(true)
        {
            best = Some((modified, path));
        }
    }
    best.map(|(_, path)| path)
}

// ---- 单测 ----

#[cfg(test)]
mod tests {
    use super::*;
    use std::io::{Read, Write};
    use std::net::TcpStream;
    use std::time::Duration;

    /// 验证文件名清洗会过滤危险字符并强制 .bak 后缀。
    #[test]
    fn safe_name_sanitizes_and_forces_bak() {
        assert_eq!(safe_name("../../etc/passwd"), "passwd.bak");
        assert_eq!(safe_name("my backup.BAK"), "my_backup.BAK");
        assert_eq!(safe_name(".."), "backup.bak");
        assert_eq!(safe_name("中文名"), "___.bak");
    }

    /// 验证同名备份会自动加序号，避免覆盖已有文件。
    #[test]
    fn unique_path_avoids_overwrite() {
        let tmp = tempfile::tempdir().unwrap();
        let dir = tmp.path();
        fs::write(dir.join("a.bak"), b"old").unwrap();
        assert_eq!(unique_path(dir, "a.bak").file_name().unwrap(), "a_2.bak");
        fs::write(dir.join("a_2.bak"), b"old2").unwrap();
        assert_eq!(unique_path(dir, "a.bak").file_name().unwrap(), "a_3.bak");
        assert_eq!(unique_path(dir, "b.bak").file_name().unwrap(), "b.bak");
    }

    /// 验证只挑最新的 .bak，忽略非备份文件。
    #[test]
    fn latest_backup_picks_newest_bak_only() {
        let tmp = tempfile::tempdir().unwrap();
        let dir = tmp.path();
        fs::write(dir.join("old.bak"), b"1").unwrap();
        fs::write(dir.join("notes.txt"), b"2").unwrap();
        std::thread::sleep(Duration::from_millis(20));
        fs::write(dir.join("new.bak"), b"3").unwrap();
        assert_eq!(latest_backup(dir).unwrap().file_name().unwrap(), "new.bak");
    }

    /// 真实 TCP 往返：起服务（随机端口）→ UPLOAD → DOWNLOAD，验证协议与文件一致。
    #[test]
    fn upload_then_download_roundtrip() {
        let tmp = tempfile::tempdir().unwrap();
        let dir = tmp.path().to_path_buf();
        let listener = TcpListener::bind(("127.0.0.1", 0)).unwrap();
        let port = listener.local_addr().unwrap().port();
        let server = thread::spawn(move || {
            let (stream, _) = listener.accept().unwrap();
            handle_client(stream, &dir).unwrap();
        });

        let payload = b"encrypted-backup-bytes";
        let mut client = TcpStream::connect(("127.0.0.1", port)).unwrap();
        client.set_read_timeout(Some(Duration::from_secs(5))).unwrap();
        write!(
            client,
            "UPLOAD\t{}\t{}\n",
            payload.len(),
            "../fake.bak"
        )
        .unwrap();
        client.write_all(payload).unwrap();
        client.flush().unwrap();
        let mut resp = String::new();
        BufReader::new(client.try_clone().unwrap())
            .read_line(&mut resp)
            .unwrap();
        assert!(resp.starts_with("OK\t"), "上传响应：{resp}");
        let saved = resp.trim_end().split_once('\t').unwrap().1.to_string();
        assert_eq!(saved, "fake.bak");
        server.join().unwrap();
        assert_eq!(fs::read(tmp.path().join("fake.bak")).unwrap(), payload);

        // 再起一次服务做 DOWNLOAD（handle_client 一连接一处理）。
        let listener2 = TcpListener::bind(("127.0.0.1", 0)).unwrap();
        let port2 = listener2.local_addr().unwrap().port();
        let dir2 = tmp.path().to_path_buf();
        let server2 = thread::spawn(move || {
            let (stream, _) = listener2.accept().unwrap();
            handle_client(stream, &dir2).unwrap();
        });
        let mut client2 = TcpStream::connect(("127.0.0.1", port2)).unwrap();
        client2.set_read_timeout(Some(Duration::from_secs(5))).unwrap();
        client2.write_all(b"DOWNLOAD\n").unwrap();
        client2.flush().unwrap();
        let mut header = String::new();
        let mut reader = BufReader::new(client2.try_clone().unwrap());
        reader.read_line(&mut header).unwrap();
        let parts: Vec<&str> = header.trim_end().split('\t').collect();
        assert_eq!(parts[0], "OK");
        let size: usize = parts[1].parse().unwrap();
        let mut body = vec![0u8; size];
        reader.read_exact(&mut body).unwrap();
        assert_eq!(body, payload);
        server2.join().unwrap();
    }
}
