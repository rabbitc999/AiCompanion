# 电脑备份服务器（Rust）

给「陪伴Ta」数据中心的「备份到电脑 / 从电脑加载」用的局域网 TCP 服务端。

- 手机 → 电脑：接收手机上传的加密 `.aibackup`，原样保存。
- 电脑 → 手机：把备份目录里**最新**的一份 `.aibackup` 发给手机。
- 服务端不接触聊天明文，也不需要知道备份密码；密码只在手机端解密时输入。

## 运行

需要 Rust 1.70+。

```bash
cd tools/backup_server
cargo run --release -- --port 28302 --dir backups
```

也可以先构建再运行：

```bash
cargo build --release
./target/release/aicompanion-backup-server --port 28302 --dir backups
```

Windows 下二进制是 `target\release\aicompanion-backup-server.exe`。

启动后：

1. 手机和电脑连同一个 Wi-Fi。
2. 用 `ipconfig`（Windows）或 `ifconfig`（macOS / Linux）查看电脑局域网 IP。
3. 在手机「设置 → 数据中心 → 电脑备份」填电脑的**局域网 IPv4**（如 `192.168.1.5`，不要填 `127.0.0.1`），端口默认 `28302`。
4. 点「备份到电脑」上传；或点「从电脑加载最新备份」拉取。

Windows 首次运行如果弹防火墙提示，需要允许专用网络访问；否则手机连不上。

## 协议

一行文本头 + 原始文件字节，均为大端无关的十进制长度：

```text
手机 -> 电脑（上传）
UPLOAD\t<文件字节数>\t<文件名>\n
<文件字节>

电脑 -> 手机
OK\t<保存后的文件名>\n
或
ERR\t<原因>\n
```

```text
手机 -> 电脑（下载最新备份）
DOWNLOAD\n

电脑 -> 手机
OK\t<文件字节数>\t<文件名>\n
<文件字节>
或
ERR\t<原因>\n
```

约束：

- 单个上传最大 4 GB；没有断点续传。
- 上传先写 `.incoming.tmp`，完整收到后才重命名，避免半截文件被当成最新备份。
- 文件名只保留字母、数字、`.`、`_`、`-`，并强制 `.aibackup` 后缀；同名自动加 `_2`。
- `DOWNLOAD` 按修改时间选最新 `.aibackup`。
- 无登录、无 TLS，只适合可信局域网；不要把端口暴露到公网。

## 参数

| 参数 | 默认值 | 说明 |
|:---|:---|:---|
| `--port` | `28302` | 监听端口 |
| `--bind` | `0.0.0.0` | 监听地址 |
| `--dir` | `backups` | 备份保存目录 |
| `-h` / `--help` | - | 帮助 |

备份目录默认在启动命令的当前目录下；用 `--dir` 指定绝对路径即可放到任意位置。
