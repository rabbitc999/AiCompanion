use std::env;
use std::fs::{self, File};
use std::io::{self, BufRead, BufReader, BufWriter, Read, Write};
use std::net::{TcpListener, TcpStream};
use std::path::{Path, PathBuf};
use std::thread;
use std::time::{Duration, SystemTime};

const DEFAULT_PORT: u16 = 28302;
const MAX_UPLOAD_BYTES: u64 = 4 * 1024 * 1024 * 1024;
const IO_TIMEOUT: Duration = Duration::from_secs(120);

struct Config {
    bind: String,
    port: u16,
    dir: PathBuf,
}

fn main() {
    if let Err(err) = run() {
        eprintln!("启动失败：{err}");
        std::process::exit(1);
    }
}

fn run() -> Result<(), Box<dyn std::error::Error>> {
    let config = parse_args()?;
    fs::create_dir_all(&config.dir)?;
    let dir = fs::canonicalize(&config.dir).unwrap_or(config.dir);

    let listener = TcpListener::bind((config.bind.as_str(), config.port))?;
    println!("AiCompanion 备份服务器");
    println!("监听：{}:{}", config.bind, config.port);
    println!("备份目录：{}", dir.display());
    println!("手机与电脑需在同一 Wi-Fi；Windows 首次运行请在防火墙放行该端口。");
    println!("协议：UPLOAD / DOWNLOAD，传输内容是已加密的 .aibackup，密码不会上网。");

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
    Ok(())
}

fn parse_args() -> Result<Config, String> {
    let mut bind = "0.0.0.0".to_string();
    let mut port = DEFAULT_PORT;
    let mut dir = PathBuf::from("backups");
    let mut args = env::args().skip(1);

    while let Some(arg) = args.next() {
        match arg.as_str() {
            "--port" => {
                port = args
                    .next()
                    .ok_or("--port 缺少数值")?
                    .parse::<u16>()
                    .map_err(|_| "--port 必须是 1-65535")?;
            }
            "--bind" => bind = args.next().ok_or("--bind 缺少地址")?,
            "--dir" => dir = PathBuf::from(args.next().ok_or("--dir 缺少目录")?),
            "-h" | "--help" => {
                print_help();
                std::process::exit(0);
            }
            other if other.starts_with("--port=") => {
                port = other[7..]
                    .parse::<u16>()
                    .map_err(|_| "--port 必须是 1-65535")?;
            }
            other if other.starts_with("--bind=") => bind = other[7..].to_string(),
            other if other.starts_with("--dir=") => dir = PathBuf::from(&other[6..]),
            other => return Err(format!("未知参数：{other}，可用 --help")),
        }
    }
    Ok(Config { bind, port, dir })
}

fn print_help() {
    println!(
        "用法：aicompanion-backup-server [选项]\n\
         \n\
         --port <端口>   监听端口，默认 {DEFAULT_PORT}\n\
         --bind <地址>   监听地址，默认 0.0.0.0（局域网可访问）\n\
         --dir <目录>    备份保存目录，默认 ./backups\n\
         -h, --help      显示帮助"
    );
}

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

    if line.starts_with("UPLOAD\t") {
        handle_upload(&mut reader, &mut stream, dir, line, &peer)?;
    } else if line == "DOWNLOAD" {
        handle_download(&mut stream, dir, &peer)?;
    } else {
        send_line(&mut stream, "ERR\t未知命令")?;
    }
    Ok(())
}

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
        .unwrap_or("backup.aibackup");
    send_line(stream, &format!("OK\t{saved}"))?;
    println!("[{peer}] 已保存 {saved}（{} KB）", size / 1024);
    Ok(())
}

fn handle_download(stream: &mut TcpStream, dir: &Path, peer: &str) -> io::Result<()> {
    let Some(path) = latest_backup(dir) else {
        send_line(stream, "ERR\t电脑上还没有 .aibackup 备份")?;
        return Ok(());
    };
    let size = fs::metadata(&path)?.len();
    let name = path
        .file_name()
        .and_then(|name| name.to_str())
        .unwrap_or("backup.aibackup");
    send_line(stream, &format!("OK\t{size}\t{name}"))?;
    let mut file = File::open(&path)?;
    io::copy(&mut file, stream)?;
    stream.flush()?;
    println!("[{peer}] 已发送 {name}（{} KB）", size / 1024);
    Ok(())
}

fn send_line(stream: &mut TcpStream, line: &str) -> io::Result<()> {
    stream.write_all(line.as_bytes())?;
    stream.write_all(b"\n")?;
    stream.flush()
}

fn clean_message(value: &str) -> String {
    value.replace(['\r', '\n', '\t'], " ")
}

fn safe_name(raw: &str) -> String {
    let base = Path::new(raw)
        .file_name()
        .and_then(|name| name.to_str())
        .unwrap_or("backup.aibackup");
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
        name = "backup.aibackup".to_string();
    }
    if !name.to_ascii_lowercase().ends_with(".aibackup") {
        name.push_str(".aibackup");
    }
    name
}

fn unique_path(dir: &Path, name: &str) -> PathBuf {
    let first = dir.join(name);
    if !first.exists() {
        return first;
    }
    let stem = name
        .strip_suffix(".aibackup")
        .or_else(|| name.strip_suffix(".AIBACKUP"))
        .unwrap_or(name);
    for index in 2..10_000 {
        let candidate = dir.join(format!("{stem}_{index}.aibackup"));
        if !candidate.exists() {
            return candidate;
        }
    }
    dir.join(format!(
        "{stem}_{}.aibackup",
        SystemTime::now()
            .duration_since(SystemTime::UNIX_EPOCH)
            .map(|value| value.as_secs())
            .unwrap_or(0)
    ))
}

fn latest_backup(dir: &Path) -> Option<PathBuf> {
    let mut best: Option<(SystemTime, PathBuf)> = None;
    for entry in fs::read_dir(dir).ok()?.flatten() {
        let path = entry.path();
        let is_backup = path
            .extension()
            .and_then(|ext| ext.to_str())
            .map(|ext| ext.eq_ignore_ascii_case("aibackup"))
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
