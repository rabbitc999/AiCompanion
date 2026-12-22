//! 插件管理器：发现 / 加载插件，调用 hook，执行工具，全部带错误隔离。
//!
//! 协议对齐 ai-companion：
//! - 工具：优先 `specs()`（JSON 数组）/ `spec()`（JSON 对象），调用优先
//!   `handle_tool(name,args)` / `handle(args)`；同时兼容 CLI 旧的 `<tool>_spec()` / `<tool>()`。
//! - 提示词：`on_prompt(ctx_json)` 返回 `{inject_skill,fragment}` JSON，兼容纯字符串；
//!   `inject_skill=true` 时追加插件包的 SKILL.md。
//! - 设置：manifest.settings 的 default 注入 host_setting，config.toml 的值覆盖。
//!
//! 单个插件脚本报错不能炸掉整个 CLI：hook 出错返回空 + stderr 提示，
//! 工具出错返回结构化错误 JSON 交给模型，让它能体面地告诉用户。

use crate::ai::ToolDef;
use crate::plugin::host;
use crate::plugin::manifest::{version_at_least, Manifest};
use anyhow::{Context, Result};
use mlua::{Function, Lua, Value};
use std::collections::{HashMap, HashSet, VecDeque};
use std::path::{Path, PathBuf};
use std::sync::{Arc, Mutex};

/// 事件队列容量与单次 drain 的最大投递条数：超限丢弃新事件，
/// 防止插件互相 emit 打死循环（与 Android 侧 PluginManager 同口径）。
/// 跨插件事件队列容量：超限丢弃新事件，防止插件互相 emit 打死循环。
const MAX_EVENT_QUEUE: usize = 128;
/// 单次 drain 最多投递的事件数，防止一次性投递过多。
const MAX_EVENTS_PER_DRAIN: usize = 32;

/// 一个已加载插件：清单 + 独立的 Lua 状态 + 解析好的工具规格。
struct LoadedPlugin {
    manifest: Manifest,
    lua: Lua,
    dir: PathBuf,
    specs: Vec<ParsedSpec>,
}

/// 工具调用结果：交给模型的一轮 tool 消息内容 + 是否成功。
#[derive(Debug, Clone)]
pub struct ToolResult {
    pub content: String,
    pub ok: bool,
}

/// 从 spec JSON 里解析出的工具定义（parameters 用 serde_json::Value，兼容对象与字符串）。
#[derive(Debug, Clone)]
struct ParsedSpec {
    name: String,
    description: String,
    #[allow(dead_code)]
    brief: String,
    parameters: serde_json::Value,
}

/// 插件管理器：发现/加载插件，分发 hook 与工具调用，隔离插件错误。
pub struct PluginManager {
    plugins: Vec<LoadedPlugin>,
    /// 工具名 → 插件 id，分发时用。
    tool_owners: HashMap<String, String>,
    /// 当前会话 id。host_chat_get/set 用它分区，保证不同角色的棋局/拳互不串。
    /// 用共享句柄是因为 host API 在 discover 阶段注册，那时还不知道当前角色。
    conversation: Arc<Mutex<String>>,
    /// 跨插件事件队列：emit 只入队，collect_prompt / call_tool 前 drain 投递给订阅者。
    events: Arc<Mutex<VecDeque<host::PluginEvent>>>,
}

/// 插件直接上屏的结果（绕过模型二次生成，避免工具回填后吐空白）。
#[derive(Debug, Clone)]
pub struct DirectReply {
    pub text: String,
    pub svg: Option<String>,
    /// 富组件（进度条 / 倒计时 / 表单），解析口径同 Android 侧 RichComponent。
    pub components: Vec<crate::plugin::rich_component::RichComponent>,
}

/// 从工具返回 JSON 里读 direct_reply。没有就返回 None。
pub fn direct_reply(content: &str) -> Option<DirectReply> {
    let v: serde_json::Value = serde_json::from_str(content).ok()?;
    let d = v.get("direct_reply")?.as_object()?;
    let text = d.get("text").and_then(|x| x.as_str()).unwrap_or("").to_string();
    let svg = d.get("svg").and_then(|x| x.as_str()).map(str::to_string);
    let components = crate::plugin::rich_component::parse_components(content);
    if text.trim().is_empty() && svg.as_deref().map(str::trim).unwrap_or("").is_empty()
        && components.is_empty() {
        return None;
    }
    Some(DirectReply { text, svg, components })
}

/// 插件包内可 require 的 .lua 相对路径：
/// - 包根目录的同级模块（`rps.lua` / `rules.lua`），require 名就是 `rps` / `rules`；
/// - modules/ 下的共享模块（只认一层），require 名是 `modules.xxx`。
/// 游戏插件把规则拆在同级文件里，手机端 LuaModuleLoader 也是这个口径。
fn module_files(dir: &Path) -> Vec<String> {
    let mut out = Vec::new();
    if let Ok(entries) = std::fs::read_dir(dir) {
        for entry in entries.flatten() {
            let path = entry.path();
            if path.extension().and_then(|x| x.to_str()) == Some("lua") {
                if let Some(name) = path.file_name().and_then(|x| x.to_str()) {
                    if name != "main.lua" { out.push(name.to_string()); }
                }
            }
        }
    }
    let modules = dir.join("modules");
    if let Ok(entries) = std::fs::read_dir(modules) {
        for entry in entries.flatten() {
            let path = entry.path();
            if path.extension().and_then(|x| x.to_str()) == Some("lua") {
                if let Some(name) = path.file_name().and_then(|x| x.to_str()) {
                    out.push(format!("modules/{name}"));
                }
            }
        }
    }
    out.sort();
    out
}

/// 本插件可 require 的模块 key 集合：自己的 modules/* + manifest 声明的跨插件模块。
fn module_whitelist(
    manifest: &Manifest,
    sources: &HashMap<String, String>,
    dir: &Path,
) -> Vec<String> {
    let mut allowed = Vec::new();
    let pid = &manifest.id;
    for rel in module_files(dir) {
        let name = rel.trim_end_matches(".lua").replace('/', ".");
        allowed.push(format!("{pid}:{name}"));
    }
    for dep in &manifest.module_dependencies {
        for rel in &dep.modules {
            let name = rel.trim_end_matches(".lua").replace('/', ".");
            let key = format!("{}:{}", dep.plugin, name);
            if sources.contains_key(&key) { allowed.push(key); }
            else { eprintln!("[plugin:{pid}] 依赖模块不存在：{rel}（插件 {}）", dep.plugin); }
        }
    }
    allowed
}

/// 注入受限 require：只认白名单 key。支持两种写法——
/// - `modules.common` → 本插件模块（自动补 `<id>:` 前缀）
/// - `other-plugin:modules.geo` → 显式跨插件模块
fn install_require(
    lua: &Lua,
    allowed: Vec<String>,
    sources: &HashMap<String, String>,
    plugin_id: &str,
) -> mlua::Result<()> {
    let allowed_set: std::collections::HashSet<String> = allowed.into_iter().collect();
    let cache: Arc<Mutex<HashMap<String, Value>>> = Arc::new(Mutex::new(HashMap::new()));
    let sources = sources.clone();
    let pid = plugin_id.to_string();
    lua.globals().set("require", lua.create_function(move |lua, name: String| {
        // modules.common → <pid>:modules.common；显式跨插件名保持原样
        let key = if name.contains(':') {
            name.clone()
        } else {
            // rps / rules / modules.common 都映射到本插件包内文件；白名单再挡越权访问。
            format!("{pid}:{name}")
        };
        if !allowed_set.contains(&key) {
            return Err(mlua::Error::RuntimeError(format!("模块不在白名单：{name}")));
        }
        if let Some(v) = cache.lock().map(|c| c.get(&key).cloned()).unwrap_or(None) {
            return Ok(v);
        }
        let src = sources.get(&key)
            .ok_or_else(|| mlua::Error::RuntimeError(format!("模块源码缺失：{key}")))?;
        let value: Value = lua.load(src).set_name(&key).call(())?;
        if let Ok(mut c) = cache.lock() { c.insert(key, value.clone()); }
        Ok(value)
    })?)?;
    Ok(())
}

/// 从 Lua 返回值里取字符串（JSON 文本）；非字符串返回 None。
fn lua_string(value: Value) -> Option<String> {
    match value {
        Value::String(s) => Some(s.to_str().map(|x| x.to_string()).unwrap_or_default()),
        _ => None,
    }
}

/// 调用无参导出函数，返回其字符串结果。
fn call_export(lua: &Lua, name: &str) -> Option<String> {
    let f: Function = lua.globals().get(name).ok()?;
    f.call::<Value>(()).ok().and_then(lua_string)
}

/// 解析 parameters：新协议是 JSON 对象，旧协议是 JSON Schema 字符串。
fn parse_parameters(v: Option<&serde_json::Value>) -> serde_json::Value {
    match v {
        Some(serde_json::Value::String(s)) => {
            serde_json::from_str(s).unwrap_or_else(|_| serde_json::json!({"type":"object","properties":{}}))
        }
        Some(v @ serde_json::Value::Object(_)) => v.clone(),
        _ => serde_json::json!({"type":"object","properties":{}}),
    }
}

/// 把一个 spec JSON 对象解析成 ParsedSpec；缺 name 返回 None。
fn spec_from_value(el: &serde_json::Value) -> Option<ParsedSpec> {
    let name = el.get("name")?.as_str()?.to_string();
    if name.is_empty() { return None; }
    let description = el.get("description").and_then(|v| v.as_str()).unwrap_or("").to_string();
    let brief = el.get("brief").and_then(|v| v.as_str()).unwrap_or("").to_string();
    let parameters = parse_parameters(el.get("parameters"));
    Some(ParsedSpec { name, description, brief, parameters })
}

/// 收集一个插件的工具规格。顺序：specs() → spec() → 旧 <tool>_spec()。
fn collect_specs(plugin: &LoadedPlugin) -> Vec<ParsedSpec> {
    // 多工具：specs() 返回 JSON 数组字符串。
    if let Some(raw) = call_export(&plugin.lua, "specs") {
        if let Ok(serde_json::Value::Array(arr)) = serde_json::from_str::<serde_json::Value>(&raw) {
            let specs: Vec<ParsedSpec> = arr.iter().filter_map(spec_from_value).collect();
            if !specs.is_empty() { return specs; }
        }
    }
    // 单工具新协议：spec() 返回 JSON 对象字符串。
    if let Some(raw) = call_export(&plugin.lua, "spec") {
        if let Ok(val) = serde_json::from_str::<serde_json::Value>(&raw) {
            if let Some(spec) = spec_from_value(&val) { return vec![spec]; }
        }
    }
    // 旧协议：manifest.tools 每个工具对应 <tool>_spec() 返回 Lua table。
    let mut specs = Vec::new();
    for name in &plugin.manifest.tools {
        let fn_name = format!("{name}_spec");
        let raw = call_export(&plugin.lua, &fn_name);
        let description = raw.as_deref().and_then(|s| {
            serde_json::from_str::<serde_json::Value>(s).ok()
                .and_then(|v| v.get("description").and_then(|d| d.as_str()).map(str::to_string))
        }).unwrap_or_else(|| format!("调用插件 {} 的工具 {name}", plugin.manifest.name));
        specs.push(ParsedSpec {
            name: name.clone(), description, brief: String::new(),
            parameters: parse_parameters(raw.as_deref().and_then(|s| {
                serde_json::from_str::<serde_json::Value>(s).ok()?.get("parameters").cloned()
            }).as_ref()),
        });
    }
    specs
}

impl PluginManager {
    /// 扫描单个插件目录。保留这个入口给旧调用方与单测。
    pub fn discover(
        root: &Path,
        enabled: &HashMap<String, bool>,
        settings: &HashMap<String, HashMap<String, String>>,
        host_env: Option<&host::HostEnv>,
    ) -> Result<Self> {
        Self::discover_many(&[root.to_path_buf()], enabled, settings, host_env, None)
    }

    /// 扫描多个插件根目录，前面的路径优先（同名 plugin id 只加载第一个）。
    /// `data_root` 给 KV 落盘用；不传时退回插件目录的父目录，兼容旧行为。
    pub fn discover_many(
        roots: &[PathBuf],
        enabled: &HashMap<String, bool>,
        settings: &HashMap<String, HashMap<String, String>>,
        host_env: Option<&host::HostEnv>,
        data_root: Option<&Path>,
    ) -> Result<Self> {
        let mut plugins = Vec::new();
        let mut tool_owners = HashMap::new();
        let conversation = Arc::new(Mutex::new(String::new()));
        // 事件总线：host_emit 只入队；drain_events 在 prompt / 出站 / 工具调用前投递。
        // 用 Arc<Mutex<VecDeque>> 让 Lua 闭包与 Manager 共享同一个队列。
        let events = Arc::new(Mutex::new(VecDeque::new()));
        let sink_target = events.clone();
        let event_sink: Arc<dyn Fn(host::PluginEvent) -> bool + Send + Sync> = Arc::new(move |event| {
            match sink_target.lock() {
                Ok(mut q) if q.len() < MAX_EVENT_QUEUE => { q.push_back(event); true }
                Ok(_) => {
                    eprintln!("[plugin:{}] event queue full, dropped: {}", event.source, event.topic);
                    false
                }
                Err(_) => false,
            }
        });

        let mut dirs: Vec<PathBuf> = Vec::new();
        let mut root_of: HashMap<PathBuf, PathBuf> = HashMap::new();
        for root in roots {
            if !root.exists() { continue; }
            for path in std::fs::read_dir(root)?
                .filter_map(|e| e.ok().map(|e| e.path()))
                .filter(|p| p.is_dir())
                // 跳过隐藏目录：.plugin-data 是 KV 存储，不是插件。
                .filter(|p| !p.file_name().and_then(|n| n.to_str()).unwrap_or("").starts_with('.'))
            {
                root_of.insert(path.clone(), root.clone());
                dirs.push(path);
            }
        }
        dirs.sort();

        // 预扫描所有插件的共享模块，供跨插件 require（内置插件如今都在包内 require，
        // 这里仍为用户自定义插件保留该能力）。key 形如 "other-plugin:modules.geo"。
        let mut module_sources: HashMap<String, String> = HashMap::new();
        let mut manifests: HashMap<PathBuf, Manifest> = HashMap::new();
        let mut seen_ids: HashSet<String> = HashSet::new();
        for dir in &dirs {
            let manifest = match Manifest::load(dir) {
                Ok(m) => m,
                Err(e) => { eprintln!("[plugin] 跳过 {:?}：{e}", dir.file_name()); continue; }
            };
            // 多路径扫描时同名插件静默跳过：前面的路径优先，启动日志不该被重复项刷屏。
            if !seen_ids.insert(manifest.id.clone()) { continue; }
            for rel in module_files(dir) {
                // 文件名 rps.lua → require('rps')；modules/common.lua → require('modules.common')。
                let require_name = rel.trim_end_matches(".lua").replace('/', ".");
                let key = format!("{}:{}", manifest.id, require_name);
                if let Ok(src) = std::fs::read_to_string(dir.join(&rel)) {
                    module_sources.insert(key, src);
                }
            }
            manifests.insert(dir.clone(), manifest);
        }

        // 依赖校验：按 id→版本建索引，剔除依赖缺失 / 版本不足 / API 不兼容的插件。
        // 必须在全部预扫描完成后做，依赖可能排在后面。
        let id_versions: HashMap<String, String> = manifests.values()
            .map(|m| (m.id.clone(), m.version.clone())).collect();
        manifests.retain(|_, m| {
            for dep in &m.depends_on {
                match id_versions.get(&dep.id) {
                    None => { eprintln!("[plugin] 跳过 {}：缺少依赖 {}", m.id, dep.id); return false; }
                    Some(v) if !version_at_least(v, &dep.min_version) => {
                        eprintln!("[plugin] 跳过 {}：依赖 {} 需要 >= {}，当前 {}", m.id, dep.id, dep.min_version, v);
                        return false;
                    }
                    _ => {}
                }
            }
            true
        });

        for dir in dirs {
            let manifest = match manifests.remove(&dir) {
                Some(m) => m,
                None => continue,
            };
            if enabled.get(&manifest.id).copied() == Some(false) {
                eprintln!("[plugin] {} 已在配置里禁用", manifest.id);
                continue;
            }
            let lua = Lua::new();
            // 合并设置：manifest 默认值打底，config.toml 覆盖。
            let mut merged = manifest.setting_defaults();
            if let Some(user) = settings.get(&manifest.id) {
                for (k, v) in user { merged.insert(k.clone(), v.clone()); }
            }
            // 先注册 host_*，再加载脚本：脚本顶层可能调用 host_log / json。
            // KV 落在统一 data_root，避免 assets 插件把 .plugin-data 写进源码目录。
            let fallback = root_of.get(&dir).map(|r| r.parent().unwrap_or(r).to_path_buf())
                .unwrap_or_else(|| dir.parent().unwrap_or(&dir).to_path_buf());
            let effective_root = data_root.unwrap_or(&fallback);
            let env = host_env.cloned().unwrap_or_default();
            host::register(&lua, &manifest, &dir, effective_root, &merged, &env,
                conversation.clone(), event_sink.clone())
                .map_err(|e| anyhow::anyhow!("插件 {} 注册宿主 API 失败：{e}", manifest.id))?;
            // require 白名单：本插件同级/ modules/* + manifest 声明的跨插件模块，其余拒绝。
            let allowed = module_whitelist(&manifest, &module_sources, &dir);
            install_require(&lua, allowed, &module_sources, &manifest.id)
                .map_err(|e| anyhow::anyhow!("插件 {} 注入 require 失败：{e}", manifest.id))?;
            let entry = dir.join(&manifest.entry);
            let code = std::fs::read_to_string(&entry)
                .with_context(|| format!("读取插件脚本失败：{}", entry.display()))?;
            if let Err(e) = lua.load(&code).set_name(&manifest.entry).exec() {
                eprintln!("[plugin:{}] 加载脚本失败（已跳过）：{e}", manifest.id);
                continue;
            }
            let mut loaded = LoadedPlugin { manifest, lua, dir, specs: Vec::new() };
            // on_load：脚本加载完成后触发一次，失败只提示不炸掉插件。
            if loaded.manifest.has_hook("on_load") {
                // 有些插件清单声明了 on_load 但未定义函数，静默跳过即可。
                let on_load_fn: Option<Function> = loaded.lua.globals().get("on_load").ok();
                if let Some(f) = on_load_fn {
                    if let Err(e) = f.call::<Value>(()) {
                        eprintln!("[plugin:{}] on_load 出错：{e}", loaded.manifest.id);
                    }
                }
            }
            loaded.specs = collect_specs(&loaded);
            for spec in &loaded.specs {
                if tool_owners.insert(spec.name.clone(), loaded.manifest.id.clone()).is_some() {
                    eprintln!("[plugin] 工具 {} 重复注册，后者覆盖", spec.name);
                }
            }
            plugins.push(loaded);
        }
        Ok(Self { plugins, tool_owners, conversation, events })
    }

    /// 设置当前会话 id，供 host_chat_get/set 分区。每轮 turn 开始时调用。
    pub fn set_conversation_id(&self, id: &str) {
        if let Ok(mut c) = self.conversation.lock() { *c = id.to_string(); }
    }

    /// 读取当前会话 id。
    pub fn conversation_id(&self) -> String {
        self.conversation.lock().map(|c| c.clone()).unwrap_or_default()
    }

    /// 在安全点分发事件：从队列取出最多 [MAX_EVENTS_PER_DRAIN] 条，投递给订阅 `on_event` 的插件。
    ///
    /// 与 Android 侧 `PluginManager.drainEvents()` 同口径：
    /// - 防自环：跳过事件源插件自己；
    /// - 会话分区：投递期间把共享 conversation 切到事件来源会话，订阅者的
    ///   `host_chat_get/set` 读到的是同一分区，投递完恢复，不影响后续流程；
    /// - 不重入：投递期间订阅者若再次 emit 只入队，留到本次 drain 的下一轮或下次 drain，
    ///   不会在 Lua 调用栈里递归（每个插件是独立 Lua 状态，也不共享全局）。
    ///
    /// 订阅者签名：`on_event(topic, ctx_json)`，ctx 含 source/topic/payload/conversation_id。
    pub fn drain_events(&self) {
        for _ in 0..MAX_EVENTS_PER_DRAIN {
            let event = {
                let Ok(mut queue) = self.events.lock() else { break };
                match queue.pop_front() {
                    Some(e) => e,
                    None => break,
                }
            };
            let ctx = serde_json::json!({
                "source": event.source,
                "topic": event.topic,
                "payload": event.payload,
                "conversation_id": event.conversation,
            }).to_string();
            let previous_conversation = self.conversation_id();
            if let Ok(mut c) = self.conversation.lock() { *c = event.conversation.clone(); }
            for p in &self.plugins {
                if p.manifest.id == event.source || !p.manifest.has_hook("on_event") { continue; }
                if let Ok(f) = p.lua.globals().get::<Function>("on_event") {
                    if let Err(e) = f.call::<Value>((event.topic.clone(), ctx.clone())) {
                        eprintln!("[plugin:{}] hook on_event 出错：{e}", p.manifest.id);
                    }
                }
            }
            if let Ok(mut c) = self.conversation.lock() { *c = previous_conversation; }
        }
    }

    /// 列出已加载插件，用于 :plugins 命令。
    pub fn list(&self) -> Vec<(String, String, Vec<String>)> {
        self.plugins.iter().map(|p| {
            (p.manifest.id.clone(), p.manifest.name.clone(),
             p.specs.iter().map(|s| s.name.clone()).collect())
        }).collect()
    }

    /// 汇总所有 on_prompt hook 的注入文本。顺序按目录名排序，保证可复现。
    pub fn collect_prompt(&self, ctx: &serde_json::Value) -> String {
        self.drain_events();
        let ctx_json = serde_json::to_string(ctx).unwrap_or_else(|_| "{}".into());
        let mut parts = Vec::new();
        for p in &self.plugins {
            if !p.manifest.has_hook("on_prompt") && p.manifest.prompt_text.trim().is_empty() { continue; }
            // 声明式提示词在前，Lua 片段在后（对齐原项目 mergePromptFragment）。
            if !p.manifest.prompt_text.trim().is_empty() {
                parts.push(p.manifest.prompt_text.trim().to_string());
            }
            let raw = if p.manifest.has_hook("on_prompt") {
                self.call_hook(p, "on_prompt", &ctx_json)
            } else { None };
            if let Some(raw) = raw {
                let (inject_skill, fragment) = parse_prompt_fragment(&raw);
                if !fragment.trim().is_empty() { parts.push(fragment.trim().to_string()); }
                if inject_skill {
                    let skill_path = p.dir.join(if p.manifest.skill.is_empty() { "SKILL.md" } else { &p.manifest.skill });
                    if let Ok(skill) = std::fs::read_to_string(&skill_path) {
                        if !skill.trim().is_empty() { parts.push(skill.trim().to_string()); }
                    }
                }
            }
        }
        parts.join("\n\n")
    }

    /// 出站改写：用户消息发给模型前调用。返回空串表示「不接管」，宿主继续用原文。
    ///
    /// 与手机端 onOutbound 同口径：只取第一个非空改写；DB / 用户气泡仍保留原文，
    /// 只有进 Prompt 的当前消息被替换（猜拳靠这条隐藏用户出的拳）。
    pub fn on_outbound(&self, text: &str, conversation_id: &str) -> String {
        self.drain_events();
        self.set_conversation_id(conversation_id);
        let ctx = serde_json::json!({ "text": text, "conversation_id": conversation_id });
        let ctx_json = serde_json::to_string(&ctx).unwrap_or_else(|_| "{}".into());
        for p in &self.plugins {
            if !p.manifest.has_hook("on_outbound") { continue; }
            let Some(raw) = self.call_hook(p, "on_outbound", &ctx_json) else { continue };
            let rewritten = raw.trim().to_string();
            if !rewritten.is_empty() { return rewritten; }
        }
        text.to_string()
    }

    /// on_message：每条消息后触发。返回值写 stderr，不打扰对话。
    pub fn notify_message(&self, ctx: &serde_json::Value) {
        let ctx_json = serde_json::to_string(ctx).unwrap_or_else(|_| "{}".into());
        for p in &self.plugins {
            if !p.manifest.has_hook("on_message") { continue; }
            if let Some(text) = self.call_hook(p, "on_message", &ctx_json) {
                if !text.trim().is_empty() { eprintln!("[plugin:{}] {text}", p.manifest.id); }
            }
        }
    }

    /// 调用插件的指定 hook 并取字符串返回值；未定义或出错返回 None。
    fn call_hook(&self, plugin: &LoadedPlugin, hook: &str, arg: &str) -> Option<String> {
        let f: Function = plugin.lua.globals().get(hook).ok()?;
        match f.call::<Value>(arg) {
            Ok(v) => lua_string(v),
            Err(e) => { eprintln!("[plugin:{}] hook {hook} 出错：{e}", plugin.manifest.id); None }
        }
    }

    /// 汇总给模型的工具定义。
    /// 多插件重复声明同名工具时只保留最后注册的那份（与 `tool_owners` 的覆盖语义一致）：
    /// 服务商的 function calling 接口要求工具名全局唯一，重复会被直接 400 拒绝。
    pub fn tool_defs(&self) -> Vec<ToolDef> {
        let mut seen: HashSet<String> = HashSet::new();
        let mut picked: Vec<&ParsedSpec> = Vec::new();
        for p in self.plugins.iter().rev() {
            for spec in &p.specs {
                if seen.insert(spec.name.clone()) {
                    picked.push(spec);
                }
            }
        }
        picked.reverse();
        picked.into_iter()
            .map(|spec| ToolDef::new(spec.name.clone(), spec.description.clone(), spec.parameters.clone()))
            .collect()
    }

    /// 手机端口径的工具简表：每行「工具名：一句话用途」，进稳定 system 的 rules_tool_catalog。
    /// 只在插件开关变化时改变，平时逐字节稳定，不打穿缓存前缀。同名工具同样只留最后注册的一份。
    pub fn catalog_text(&self) -> String {
        let mut seen: HashSet<String> = HashSet::new();
        let mut lines = Vec::new();
        for p in self.plugins.iter().rev() {
            for spec in &p.specs {
                if !seen.insert(spec.name.clone()) { continue; }
                let brief = if spec.brief.trim().is_empty() { spec.description.trim() } else { spec.brief.trim() };
                lines.push(format!("{}：{}", spec.name, brief));
            }
        }
        lines.sort();
        lines.join("\n")
    }

    /// 执行工具。优先 handle_tool(name,args) → handle(args) → 旧 <tool>(args)。
    /// 错误不会 panic，只会变成 ok=false 的 JSON。
    pub fn call_tool(&self, name: &str, args_json: &str) -> ToolResult {
        self.drain_events();
        let Some(pid) = self.tool_owners.get(name) else {
            return ToolResult { content: serde_json::json!({"ok":false,"error":format!("未知工具：{name}")}).to_string(), ok: false };
        };
        let Some(p) = self.plugins.iter().find(|p| &p.manifest.id == pid) else {
            return ToolResult { content: serde_json::json!({"ok":false,"error":"插件已卸载"}).to_string(), ok: false };
        };

        let raw = self.dispatch_tool(p, name, args_json);
        let text = match raw {
            Some(t) if !t.trim().is_empty() => t,
            _ => return ToolResult {
                content: serde_json::json!({"ok":false,"error":format!("工具 {name} 没有返回结果")}).to_string(),
                ok: false,
            },
        };
        let ok = parse_ok(&text);
        ToolResult { content: text, ok }
    }

    /// 按新→旧协议顺序分发工具调用：handle_tool → handle → <tool>，取首个非空字符串结果。
    fn dispatch_tool(&self, p: &LoadedPlugin, name: &str, args_json: &str) -> Option<String> {
        // 多工具插件：handle_tool(name, args_json)
        if let Ok(f) = p.lua.globals().get::<Function>("handle_tool") {
            if let Ok(v) = f.call::<Value>((name.to_string(), args_json.to_string())) {
                if let Some(text) = lua_string(v) { return Some(text); }
            }
        }
        // 单工具新协议：handle(args_json)
        if let Ok(f) = p.lua.globals().get::<Function>("handle") {
            if let Ok(v) = f.call::<Value>(args_json) {
                if let Some(text) = lua_string(v) { return Some(text); }
            }
        }
        // 旧协议：<tool>(args_json)
        if let Ok(f) = p.lua.globals().get::<Function>(name) {
            if let Ok(v) = f.call::<Value>(args_json) {
                if let Some(text) = lua_string(v) { return Some(text); }
            }
        }
        None
    }
}

/// 解析 on_prompt 返回值：JSON 对象取 inject_skill/fragment，其它当纯文本（兼容旧插件）。
pub(crate) fn parse_prompt_fragment(raw: &str) -> (bool, String) {
    let trimmed = raw.trim();
    if trimmed.starts_with('{') {
        if let Ok(v) = serde_json::from_str::<serde_json::Value>(trimmed) {
            let inject = v.get("inject_skill").and_then(|x| x.as_bool()).unwrap_or(false);
            let fragment = v.get("fragment").and_then(|x| x.as_str()).unwrap_or("").to_string();
            return (inject, fragment);
        }
    }
    (false, raw.to_string())
}

/// 从工具返回的 JSON 里读 ok 字段；非 JSON 视为成功（Lua 可能返回纯文本）。
fn parse_ok(text: &str) -> bool {
    match serde_json::from_str::<serde_json::Value>(text) {
        Ok(v) => v.get("ok").and_then(|x| x.as_bool()).unwrap_or(true),
        Err(_) => true,
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    /// 验证 ok 字段解析：纯文本与缺省为成功，显式 false 为失败。
    #[test]
    fn parse_ok_variants() {
        assert!(parse_ok("plain text"));
        assert!(parse_ok(r#"{"ok":true}"#));
        assert!(!parse_ok(r#"{"ok":false,"error":"x"}"#));
    }

    /// 验证 on_prompt 返回值对 JSON 与纯文本两种形态的解析。
    #[test]
    fn parse_prompt_json_and_plain() {
        let (inject, frag) = parse_prompt_fragment(r#"{"inject_skill":true,"fragment":"你好"}"#);
        assert!(inject);
        assert_eq!(frag, "你好");
        let (inject, frag) = parse_prompt_fragment("纯文本提示");
        assert!(!inject);
        assert_eq!(frag, "纯文本提示");
    }

    /// 验证发现插件并能调用 on_prompt hook 注入片段。
    #[test]
    fn discover_and_call_prompt_hook() -> Result<()> {
        let dir = tempfile::tempdir()?;
        let plugin = dir.path().join("hello");
        std::fs::create_dir_all(&plugin)?;
        std::fs::write(plugin.join("manifest.json"), r#"{
            "id":"hello","name":"Hello","kind":["prompt"],
            "hooks":["on_prompt"]
        }"#)?;
        std::fs::write(plugin.join("main.lua"), r#"
            function on_prompt(ctx)
                return json.encode({ inject_skill = false, fragment = "当前时间：" .. host_now() })
            end
        "#)?;
        let mgr = PluginManager::discover(dir.path(), &HashMap::new(), &HashMap::new(), None)?;
        assert_eq!(mgr.list().len(), 1);
        let frag = mgr.collect_prompt(&serde_json::json!({}));
        assert!(frag.contains("当前时间"), "{frag}");
        Ok(())
    }

    /// 两个插件都声明同名工具：`tool_defs()` / `catalog_text()` 只保留最后注册的一份，
    /// 避免服务端因 “Tool names must be unique” 直接 400。
    #[test]
    fn duplicate_tool_names_are_deduped_last_wins() -> Result<()> {
        // 插件目录按全路径排序加载：用 a/b 两个子目录保证 b 在后注册。
        let base = tempfile::tempdir()?;
        let d1 = base.path().join("a").join("r1");
        let d2 = base.path().join("b").join("r2");
        for (root, id, desc) in [(&d1, "dup-a", "旧描述"), (&d2, "dup-b", "新描述")] {
            let p = root.join(id);
            std::fs::create_dir_all(&p)?;
            std::fs::write(p.join("manifest.json"), format!(r#"{{"id":"{id}","name":"重复{id}","kind":["tool"],"tools":["dup_tool"]}}"#))?;
            std::fs::write(p.join("main.lua"), format!(r#"
                function spec()
                    return json.encode({{ name = 'dup_tool', description = '{desc}', parameters = {{ type = 'object' }} }})
                end
                function handle(args) return json.encode({{ ok = true }}) end
            "#))?;
        }
        let roots = vec![d1, d2];
        let mgr = PluginManager::discover_many(&roots, &HashMap::new(), &HashMap::new(), None, None)?;
        let defs = mgr.tool_defs();
        assert_eq!(defs.len(), 1, "同名工具只应发给模型一份");
        assert_eq!(defs[0].function.name, "dup_tool");
        assert_eq!(defs[0].function.description, "新描述", "后注册的覆盖前者");
        let catalog = mgr.catalog_text();
        assert_eq!(catalog.lines().filter(|l| l.starts_with("dup_tool：")).count(), 1);
        Ok(())
    }

    /// 验证单工具新协议 spec()/handle() 能被正确发现并调用。
    #[test]
    fn new_tool_protocol_spec_and_handle() -> Result<()> {
        let dir = tempfile::tempdir()?;
        let plugin = dir.path().join("calc");
        std::fs::create_dir_all(&plugin)?;
        std::fs::write(plugin.join("manifest.json"), r#"{
            "id":"calc","name":"计算","kind":["tool"],"tools":["add"]
        }"#)?;
        std::fs::write(plugin.join("main.lua"), r#"
            function spec()
                return json.encode({
                    name = 'add', description = '把两个数相加', brief = '加法',
                    parameters = { type = 'object', properties = { a = {type='number'}, b = {type='number'} } }
                })
            end
            function handle(args_json)
                local a = json.decode(args_json)
                return json.encode({ ok = true, sum = (a.a or 0) + (a.b or 0) })
            end
        "#)?;
        let mgr = PluginManager::discover(dir.path(), &HashMap::new(), &HashMap::new(), None)?;
        let defs = mgr.tool_defs();
        assert_eq!(defs.len(), 1);
        assert_eq!(defs[0].function.description, "把两个数相加");
        let r = mgr.call_tool("add", r#"{"a":2,"b":3}"#);
        assert!(r.ok, "{}", r.content);
        assert!(r.content.contains("5"), "{}", r.content);
        Ok(())
    }

    /// 验证多工具协议 specs()/handle_tool() 能被正确发现并分发。
    #[test]
    fn multi_tool_protocol_specs_and_handle_tool() -> Result<()> {
        let dir = tempfile::tempdir()?;
        let plugin = dir.path().join("math");
        std::fs::create_dir_all(&plugin)?;
        std::fs::write(plugin.join("manifest.json"), r#"{
            "id":"math","name":"数学","kind":["tool"],"tools":["plus","minus"]
        }"#)?;
        std::fs::write(plugin.join("main.lua"), r#"
            function specs()
                return json.encode({
                    { name='plus', description='加', parameters={type='object',properties={}} },
                    { name='minus', description='减', parameters={type='object',properties={}} }
                })
            end
            function handle_tool(name, args_json)
                local a = json.decode(args_json)
                if name == 'plus' then
                    return json.encode({ok=true, r=(a.x or 0)+(a.y or 0)})
                end
                return json.encode({ok=true, r=(a.x or 0)-(a.y or 0)})
            end
        "#)?;
        let mgr = PluginManager::discover(dir.path(), &HashMap::new(), &HashMap::new(), None)?;
        assert_eq!(mgr.tool_defs().len(), 2);
        assert!(mgr.call_tool("plus", r#"{"x":7,"y":2}"#).content.contains("9"));
        assert!(mgr.call_tool("minus", r#"{"x":7,"y":2}"#).content.contains("5"));
        Ok(())
    }

    /// 验证加载失败的插件被隔离，不影响管理器与其它插件。
    #[test]
    fn broken_plugin_is_isolated() -> Result<()> {
        let dir = tempfile::tempdir()?;
        let plugin = dir.path().join("broken");
        std::fs::create_dir_all(&plugin)?;
        std::fs::write(plugin.join("manifest.json"), r#"{"id":"broken","name":"坏插件","kind":["tool"],"tools":["boom"]}"#)?;
        std::fs::write(plugin.join("main.lua"), "error('load failed')")?;
        let mgr = PluginManager::discover(dir.path(), &HashMap::new(), &HashMap::new(), None)?;
        assert!(mgr.list().is_empty(), "加载失败的插件不该被列出来");
        assert!(mgr.call_tool("boom", "{}").content.contains("未知工具"));
        Ok(())
    }

    /// 插件源码真相源是项目根 plugins/；CLI 用 Lua 5.4 读不了 release 的 5.5 字节码，
    /// 所以测试和运行时一样读源码，这里验证同目录 require 可用。
    fn source_manager(data_root: &Path) -> Result<PluginManager> {
        let root = Path::new(env!("CARGO_MANIFEST_DIR")).join("../plugins");
        PluginManager::discover_many(&[root], &HashMap::new(), &HashMap::new(), None, Some(data_root))
    }

    /// 验证真相源 plugins/ 下的游戏插件能被加载，且显式开局意图被识别。
    #[test]
    fn game_plugins_load_from_app_assets() -> Result<()> {
        let tmp = tempfile::tempdir()?;
        let mgr = source_manager(tmp.path())?;
        let ids: Vec<String> = mgr.list().into_iter().map(|x| x.0).collect();
        for id in ["rps", "gomoku", "xiangqi"] {
            assert!(ids.iter().any(|x| x == id), "缺少游戏插件 {id}：{ids:?}");
        }
        let tools: Vec<String> = mgr.tool_defs().into_iter().map(|t| t.function.name).collect();
        for tool in ["rps_start", "rps_play", "rps_stop", "gomoku", "xiangqi"] {
            assert!(tools.iter().any(|x| x == tool), "缺少工具 {tool}：{tools:?}");
        }
        // idle 普通聊天静默；明确想玩才加载 SKILL 并提示开局。
        assert_eq!(mgr.on_outbound("我今天被石头绊倒了", "alice"), "我今天被石头绊倒了");
        let ctx = serde_json::json!({"text": "我想和你玩猜拳游戏", "conversation_id": "alice"});
        let frag = mgr.collect_prompt(&ctx);
        assert!(frag.contains("rps_start"), "显式开局意图应提示调 rps_start：{frag}");
        Ok(())
    }

    /// 验证 metro_info 工具能回答线路/站点/线网详情且输出不含链接。
    #[test]
    fn metro_info_answers_line_details_without_links() -> Result<()> {
        let tmp = tempfile::tempdir()?;
        let mgr = source_manager(tmp.path())?;
        let tools: Vec<String> = mgr.tool_defs().into_iter().map(|t| t.function.name).collect();
        assert!(tools.iter().any(|x| x == "metro_info"), "缺少 metro_info 工具：{tools:?}");

        // 13 号线：编组 8A、2017 年开通、端点含真实的鸦岗、输出不含网页链接。
        let line = mgr.call_tool("metro_info", r#"{"city":"广州","kind":"line","query":"13号线"}"#);
        assert!(line.ok, "metro_info 线路查询失败：{}", line.content);
        assert!(line.content.contains("8A"), "13号线编组应为 8A：{}", line.content);
        assert!(line.content.contains("2017"), "13号线开通年份应为 2017：{}", line.content);
        assert!(line.content.contains("鸦岗"), "13号线端点应含鸦岗：{}", line.content);
        assert!(!line.content.contains("朝阳"), "不应出现旧站名朝阳：{}", line.content);
        assert!(!line.content.contains("http"), "信息输出不应含链接：{}", line.content);

        // 站点查询给出换乘信息，线网概览给出线路清单，均不返回链接。
        let station = mgr.call_tool("metro_info", r#"{"city":"广州","kind":"station","query":"客村"}"#);
        assert!(station.ok && station.content.contains("客村"), "站点查询失败：{}", station.content);
        assert!(!station.content.contains("http"), "站点输出不应含链接");
        let network = mgr.call_tool("metro_info", r#"{"city":"广州","kind":"network"}"#);
        assert!(network.ok && network.content.contains("线"), "线网概览失败：{}", network.content);
        assert!(!network.content.contains("http"), "概览输出不应含链接");
        Ok(())
    }

    /// 验证猜拳插件脱敏用户出拳，并按会话隔离对局状态。
    #[test]
    fn rps_masks_move_and_isolates_conversation() -> Result<()> {
        let tmp = tempfile::tempdir()?;
        let mgr = source_manager(tmp.path())?;
        mgr.set_conversation_id("alice");
        let start = mgr.call_tool("rps_start", "{}");
        assert!(start.ok && direct_reply(&start.content).is_some(), "{:?}", start);

        // await_user：用户拳名必须被脱敏，原文只留在宿主 DB / 气泡。
        let masked = mgr.on_outbound("我出剪刀", "alice");
        assert!(!masked.contains("剪刀"), "发给模型的内容不能带拳名：{masked}");

        // alice 已出拳、处于 await_ai；换角色后不应看到她暂存的对局。
        mgr.set_conversation_id("bob");
        let bob_play = mgr.call_tool("rps_play", r#"{"ai":"rock"}"#);
        assert!(!bob_play.ok, "bob 未开局不该判负：{:?}", bob_play);

        mgr.set_conversation_id("alice");
        let own = mgr.call_tool("rps_play", r#"{"ai":"rock"}"#);
        assert!(own.ok && direct_reply(&own.content).is_some(), "alice 应能判负：{:?}", own);
        let stop = mgr.call_tool("rps_stop", "{}");
        assert!(stop.ok, "{:?}", stop);
        assert_eq!(mgr.on_outbound("我出布", "alice"), "我出布", "结束后应原文照发");
        Ok(())
    }

    /// 验证棋类插件开局返回 SVG 直接回复，并能结束与查询状态。
    #[test]
    fn board_games_return_svg_direct_reply_and_stop() -> Result<()> {
        let tmp = tempfile::tempdir()?;
        let mgr = source_manager(tmp.path())?;
        mgr.set_conversation_id("alice");
        for tool in ["gomoku", "xiangqi"] {
            let new = mgr.call_tool(tool, r#"{"action":"new"}"#);
            assert!(new.ok, "{tool} 开局失败：{:?}", new);
            let d = direct_reply(&new.content).expect("开局应直接上屏");
            assert!(d.svg.unwrap_or_default().contains("<svg"), "{tool} 应返回 SVG");
            assert!(!d.text.trim().is_empty(), "{tool} 应附带棋况文案");
            let stop = mgr.call_tool(tool, r#"{"action":"stop"}"#);
            assert!(stop.ok, "{tool} 结束失败：{:?}", stop);
            let status = mgr.call_tool(tool, r#"{"action":"status"}"#);
            assert!(!status.ok, "{tool} 结束后查状态应失败");
        }
        Ok(())
    }

    /// 事件总线：emit 只入队，安全点 drain 投递；跳过源插件、支持链式 emit、
    /// 订阅者 ctx 带 source/topic/payload/conversation_id。
    #[test]
    fn event_bus_delivers_to_subscribers_and_skips_source() -> Result<()> {
        let dir = tempfile::tempdir()?;
        let emitter = dir.path().join("emitter");
        let listener = dir.path().join("listener");
        std::fs::create_dir_all(&emitter)?;
        std::fs::create_dir_all(&listener)?;
        std::fs::write(emitter.join("manifest.json"), r#"{
            "id":"emitter","name":"Emitter","kind":["tool"],
            "tools":["emit_event","source_seen"],
            "permissions":["events","storage"],"hooks":["on_event"]
        }"#)?;
        // 源插件订阅 pong（listener 在收到 ping 后 emit），但不该收到自己发的 ping。
        std::fs::write(emitter.join("main.lua"), r#"
            function on_event(topic, ctx)
                host_kv_set('source_seen', topic)
            end
            function handle_tool(name, args_json)
                if name == 'emit_event' then
                    host_emit('ping', 'hello')
                    return json.encode({ok=true, sent=true})
                end
                return json.encode({ok=true, seen=host_kv_get('source_seen')})
            end
        "#)?;
        std::fs::write(listener.join("manifest.json"), r#"{
            "id":"listener","name":"Listener","kind":["tool"],
            "tools":["read_event"],"permissions":["events","storage"],"hooks":["on_event"]
        }"#)?;
        std::fs::write(listener.join("main.lua"), r#"
            function on_event(topic, ctx)
                local c = json.decode(ctx)
                host_kv_set('last', topic .. ':' .. (c.payload or ''))
                if c.source and c.conversation_id ~= nil then host_emit('pong', 'world') end
            end
            function handle(args_json)
                return json.encode({ok=true, last=host_kv_get('last')})
            end
        "#)?;
        let mgr = PluginManager::discover(dir.path(), &HashMap::new(), &HashMap::new(), None)?;

        // emit_event 前 drain 空队列；handle 内 emit ping 入队，尚未投递。
        let emitted = mgr.call_tool("emit_event", "{}");
        assert!(emitted.ok, "emit 失败：{:?}", emitted);
        // read_event 前 drain：ping 投给 listener（跳过 emitter），listener 再 emit pong。
        let read = mgr.call_tool("read_event", "{}");
        assert!(read.ok && read.content.contains("ping:hello"), "订阅者未收到事件：{:?}", read);
        // source_seen 前 drain：pong 投给 emitter（listener 是源被跳过）。
        let seen = mgr.call_tool("source_seen", "{}");
        assert!(seen.ok && seen.content.contains("\"seen\":\"pong\""),
            "链式事件应投给源插件的另一轮，且不能收到自己发的 ping：{:?}", seen);
        Ok(())
    }

    /// 验证 direct_reply 能解析出正文与 SVG。
    #[test]
    fn direct_reply_extracts_text_and_svg() {
        let raw = r#"{"ok":true,"direct_reply":{"text":"我出剪刀，你出布，我赢了","svg":"<svg/>"}}"#;
        let d = direct_reply(raw).expect("应解析 direct_reply");
        assert!(d.text.contains("我赢了"));
        assert_eq!(d.svg.as_deref(), Some("<svg/>"));
        assert!(direct_reply(r#"{"ok":true}"#).is_none());
    }

    /// 验证 direct_reply 能解析出富组件（含只有组件无文字的情况）。
    #[test]
    fn direct_reply_extracts_rich_components() {
        let raw = r#"{"ok":true,"direct_reply":{"text":"","components":[
            {"type":"progress","label":"进度","value":3,"max":5},
            {"type":"form","action":"order","fields":[{"key":"drink","type":"text"}]}
        ]}}"#;
        let d = direct_reply(raw).expect("带富组件也应解析");
        assert_eq!(d.components.len(), 2);
        assert!(matches!(d.components[0], crate::plugin::rich_component::RichComponent::Progress { .. }));
        assert!(matches!(d.components[1], crate::plugin::rich_component::RichComponent::Form { .. }));
        // 只有组件、没有文字也要上屏
        assert!(direct_reply(r#"{"ok":true,"direct_reply":{"components":[{"type":"progress","label":"x"}]}}"#).is_some());
    }
}
