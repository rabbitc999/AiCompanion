//! Lua 插件系统。
//!
//! 借鉴 ai-companion 的插件口径：每个插件一个目录（manifest.json + main.lua），
//! manifest 只声明「能做什么」，权限门控在宿主 API 注册阶段生效——
//! 没声明的权限对应的 host_* 函数根本不进 Lua 全局表，调用即报错。

pub mod engine;
pub mod host;
pub mod lua_json;
pub mod manifest;
pub mod rich_component;

pub use engine::{direct_reply, DirectReply, PluginManager};
#[allow(unused_imports)]
pub use manifest::Manifest;
