//! companion_core — 陪伴Ta 的对话内核库。
//!
//! 手机端单聊链路的 Rust 等价实现（角色 / DSH 上下文 / 工具循环 / 关系与情绪 / 滚动摘要 / Lua 插件），
//! 供命令行 REPL、QQ / 微信机器人与本地 API / 浏览器管理台（`--serve` 全量服务）共用。
//! 手机端仍是移动端真相源；本库只对齐提示词、存储 schema 与插件协议。
//!
//! 通道与运维模块的分工：
//! - [`qqbot`] / [`weixin`]：两个机器人通道共用同一个 [`service::CompanionService`]；
//!   `--serve` 全量服务不再需要 `--qq` / `--robot` / `--weixin` 开关，也不再看旧配置里的
//!   `[qq].enabled` / `[weixin].enabled`（只要凭证齐全就尝试启动，失败只告警不阻塞本地 API）。
//! - [`outbox`]：QQ / 微信共用的持久化限流待发队列，进程重启后自动续发。
//! - [`autostart`] / [`backup`]：开机自启动与手机备份同步；`installed` / `latest_backup`
//!   公开为只读查询，供管理台回显状态，不修改系统或文件。

pub mod ai;
pub mod api;
pub mod assembler;
pub mod attachments;
pub mod autostart;
pub mod backup;
pub mod bridge;
pub mod builtin_traits;
pub mod cancel;
pub mod care;
pub mod chat;
pub mod companion;
pub mod config;
pub mod context;
pub mod files;
pub mod intent;
pub mod local_llm;
pub mod mood;
pub mod outbox;
pub mod persona;
pub mod plugin;
pub mod qqbot;
pub mod qr;
pub mod reply;
pub mod service;
pub mod storage;
pub mod summary;
pub mod template;
pub mod transfer;
pub mod weixin;
