//! companion_core — 陪伴Ta 的对话内核库。
//!
//! 手机端单聊链路的 Rust 等价实现（角色 / DSH 上下文 / 工具循环 / 关系与情绪 / 滚动摘要 / Lua 插件），
//! 供命令行 REPL、QQ 机器人（`--qq`）与本地 GUI API（`--serve`）共用。
//! 手机端仍是移动端真相源；本库只对齐提示词、存储 schema 与插件协议。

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
pub mod mood;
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
