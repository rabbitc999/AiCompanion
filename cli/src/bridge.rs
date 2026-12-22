//! stdio JSON 帧桥（`--bridge`）：给非 Rust 宿主用的开放接口。
//!
//! 协议（换行分隔 JSON，UTF-8）：
//! 请求 `{"v":1,"id":"m-1","op":"turn|reset|abort|status|ping", "character":"小雪" | "peer":"c2c:<openid>", "text":"..."}`
//! 事件 `{"v":1,"id":"m-1","type":"turn.started|turn.delta|turn.final|turn.error|result", ...}`
//! stdout 只写协议帧；日志全部走 stderr。

use crate::service::{CompanionService, ServiceEvent};
use anyhow::Result;
use serde_json::{json, Value};
use std::sync::Arc;
use tokio::io::{AsyncBufReadExt, AsyncWriteExt, BufReader};
use tokio::sync::Mutex as AsyncMutex;

type Writer = Arc<AsyncMutex<tokio::io::Stdout>>;

async fn write_frame(writer: &Writer, frame: Value) {
    let mut w = writer.lock().await;
    let mut line = frame.to_string();
    line.push('\n');
    let _ = w.write_all(line.as_bytes()).await;
    let _ = w.flush().await;
}

/// 把请求里的目标解析成实例目录 id。
fn resolve_target(service: &CompanionService, req: &Value) -> Result<String> {
    if let Some(ch) = req.get("character").and_then(|v| v.as_str()) {
        if service.store.char_dir(ch).join("profile.json").exists() {
            return Ok(ch.to_string());
        }
        anyhow::bail!("角色「{ch}」不存在");
    }
    if let Some(peer) = req.get("peer").and_then(|v| v.as_str()) {
        let app_id = service.config.qq.app_id.as_str();
        if let Some(openid) = peer.strip_prefix("c2c:") {
            return service.ensure_qq_instance(app_id, "c2c", openid);
        }
        if let Some(gid) = peer.strip_prefix("group:") {
            return service.ensure_qq_instance(app_id, "group", gid);
        }
        // 也允许直接传实例目录名。
        if service.store.char_dir(peer).join("profile.json").exists() {
            return Ok(peer.to_string());
        }
        anyhow::bail!("无法解析 peer：{peer}");
    }
    anyhow::bail!("请求缺少 character 或 peer");
}

/// 运行 stdio 帧循环，直到 stdin EOF；EOF 后等待所有进行中的请求完成再退出
/// （否则管道一次性输入时，后台 turn 会被进程退出直接掐掉）。
pub async fn run(service: Arc<CompanionService>) -> Result<()> {
    let writer: Writer = Arc::new(AsyncMutex::new(tokio::io::stdout()));
    let mut lines = BufReader::new(tokio::io::stdin()).lines();
    let mut tasks = tokio::task::JoinSet::new();
    while let Some(line) = lines.next_line().await? {
        let line = line.trim();
        if line.is_empty() { continue; }
        let req: Value = match serde_json::from_str(line) {
            Ok(v) => v,
            Err(e) => {
                eprintln!("[bridge] 非法 JSON：{e}");
                continue;
            }
        };
        let id = req.get("id").and_then(|v| v.as_str()).unwrap_or("").to_string();
        let op = req.get("op").and_then(|v| v.as_str()).unwrap_or("").to_string();
        let svc = service.clone();
        let wr = writer.clone();
        tasks.spawn(async move {
            handle_request(svc, wr, id, op, req).await;
        });
        // 回收已完成任务，避免集合无限增长。
        while tasks.try_join_next().is_some() {}
    }
    while tasks.join_next().await.is_some() {}
    Ok(())
}

async fn handle_request(service: Arc<CompanionService>, writer: Writer, id: String, op: String, req: Value) {
    match op.as_str() {
        "ping" => {
            write_frame(&writer, json!({
                "v": 1, "id": id, "type": "result", "ok": true, "pong": true,
                "capabilities": ["turn", "reset", "abort", "status", "ping"]
            })).await;
        }
        "turn" => {
            let target = match resolve_target(&service, &req) {
                Ok(t) => t,
                Err(e) => {
                    write_frame(&writer, json!({"v":1,"id":id,"type":"turn.error","code":"INVALID","retryable":false,"message":e.to_string()})).await;
                    return;
                }
            };
            let text = req.get("text").and_then(|v| v.as_str()).unwrap_or("").to_string();
            let mut rx = service.subscribe();
            let svc = service.clone();
            let conv = target.clone();
            let mut task = tokio::spawn(async move { svc.turn(&conv, &text).await });
            let mut sent_error = false;
            loop {
                tokio::select! {
                    ev = rx.recv() => {
                        match ev {
                            Ok(e) => {
                                if event_conversation(&e).as_deref() != Some(target.as_str()) { continue; }
                                let mut v = e.to_json();
                                v["v"] = json!(1);
                                v["id"] = json!(id);
                                if v.get("type").and_then(|t| t.as_str()) == Some("turn.error") { sent_error = true; }
                                let terminal = matches!(v.get("type").and_then(|t| t.as_str()), Some("turn.final") | Some("turn.error"));
                                write_frame(&writer, v).await;
                                if terminal { break; }
                            }
                            Err(tokio::sync::broadcast::error::RecvError::Lagged(_)) => continue,
                            Err(_) => break,
                        }
                    }
                    res = &mut task => {
                        if let Err(e) = res {
                            eprintln!("[bridge] turn task panicked: {e}");
                        }
                        if !sent_error {
                            // 任务异常结束但没发事件（理论上不会走到）——补一个。
                            write_frame(&writer, json!({"v":1,"id":id,"type":"turn.error","code":"INTERNAL","retryable":false,"message":"turn ended without result"})).await;
                        }
                        break;
                    }
                    _ = tokio::time::sleep(std::time::Duration::from_secs(3600)) => break,
                }
            }
        }
        "reset" => match resolve_target(&service, &req) {
            Ok(t) => match service.reset(&t).await {
                Ok(()) => write_frame(&writer, json!({"v":1,"id":id,"type":"result","ok":true,"conversation":t})).await,
                Err(e) => write_frame(&writer, json!({"v":1,"id":id,"type":"result","ok":false,"code":"INVALID","message":e.to_string()})).await,
            },
            Err(e) => write_frame(&writer, json!({"v":1,"id":id,"type":"result","ok":false,"code":"INVALID","message":e.to_string()})).await,
        },
        "abort" => match resolve_target(&service, &req) {
            Ok(t) => {
                let busy = service.abort(&t).await;
                write_frame(&writer, json!({"v":1,"id":id,"type":"result","ok":true,"aborted":busy,"conversation":t})).await;
            }
            Err(e) => write_frame(&writer, json!({"v":1,"id":id,"type":"result","ok":false,"code":"INVALID","message":e.to_string()})).await,
        },
        "status" => match resolve_target(&service, &req) {
            Ok(t) => match service.status(&t).await {
                Ok(st) => write_frame(&writer, json!({"v":1,"id":id,"type":"result","ok":true,"status":st})).await,
                Err(e) => write_frame(&writer, json!({"v":1,"id":id,"type":"result","ok":false,"code":"INVALID","message":e.to_string()})).await,
            },
            Err(e) => write_frame(&writer, json!({"v":1,"id":id,"type":"result","ok":false,"code":"INVALID","message":e.to_string()})).await,
        },
        other => {
            write_frame(&writer, json!({"v":1,"id":id,"type":"result","ok":false,"code":"INVALID","message":format!("未知 op：{other}")})).await;
        }
    }
}

fn event_conversation(e: &ServiceEvent) -> Option<String> {
    match e {
        ServiceEvent::TurnStarted { conversation, .. }
        | ServiceEvent::TurnDelta { conversation, .. }
        | ServiceEvent::TurnFinal { conversation, .. }
        | ServiceEvent::TurnError { conversation, .. }
        | ServiceEvent::ConversationReset { conversation } => Some(conversation.clone()),
        _ => None,
    }
}
