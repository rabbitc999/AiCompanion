//! 插件清单（manifest.json）解析与权限判定。纯逻辑，可单测。

use anyhow::{Context, Result};
use serde::{Deserialize, Serialize};
use std::collections::HashMap;
use std::path::Path;

/// 插件清单。宽松解析：作者多写字段不该让插件加载失败。
/// 字段口径对齐 ai-companion 的 PluginManifest，同一份 manifest 两边都能读。
#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(default)]
pub struct Manifest {
    pub id: String,
    pub name: String,
    pub author: String,
    #[serde(rename = "authorId")]
    pub author_id: String,
    pub version: String,
    #[serde(rename = "apiVersion")]
    pub api_version: u32,
    /// 宿主 API 兼容区间；缺省 0 表示不限（对齐 Kotlin 侧 PluginManifest）。
    #[serde(rename = "apiVersionMin", default)]
    pub api_version_min: u32,
    #[serde(rename = "apiVersionMax", default)]
    pub api_version_max: u32,
    /// 依赖的插件（id + 最低版本）。
    #[serde(rename = "dependsOn", default)]
    pub depends_on: Vec<Dependency>,
    /// "prompt" = 只注入上下文；"tool" = 注册函数调用；可同时具备。
    #[serde(rename = "kind")]
    pub kinds: Vec<String>,
    /// 实现的 hook：on_prompt / on_outbound / on_message / on_load / on_settings_changed。
    pub hooks: Vec<String>,
    /// 工具名列表；main.lua 里要有同名全局函数，或用 spec()/handle() 单工具协议。
    pub tools: Vec<String>,
    /// 权限声明：storage / network:<host> / secret / system:web_search / location / open_url / open_uri:<scheme>。
    pub permissions: Vec<String>,
    /// 入口脚本，默认 main.lua。
    pub entry: String,
    /// 提示词增强说明文件（SKILL.md）；注入由 on_prompt 的 inject_skill 决定。
    pub skill: String,
    /// 插件介绍页文件名。
    pub readme: String,
    /// 声明式提示词片段：无需写 on_prompt 也能注入的静态文本。
    #[serde(rename = "promptText")]
    pub prompt_text: String,
    /// 插件自定义设置项，支持 section/items 嵌套（对齐原项目）。
    pub settings: Vec<SettingDef>,
    /// 声明可 require 的跨插件共享模块，如 other-plugin 的 modules/geo.lua。
    #[serde(rename = "moduleDependencies", default)]
    pub module_dependencies: Vec<ModuleDependency>,
}

/// 跨插件模块依赖：允许本插件 require `<plugin>:<module>`。
#[derive(Debug, Clone, Serialize, Deserialize, Default)]
pub struct ModuleDependency {
    pub plugin: String,
    pub modules: Vec<String>,
}

/// 插件依赖声明：按 id 依赖另一插件，min_version 为空表示不限版本。
#[derive(Debug, Clone, Serialize, Deserialize, Default)]
pub struct Dependency {
    pub id: String,
    #[serde(rename = "minVersion", default)]
    pub min_version: String,
}

/// 当前 CLI 宿主实现的插件 API 版本。
pub const HOST_API_VERSION: u32 = 1;

/// 语义化版本比较：只比数字段，忽略 v 前缀与预发布后缀。无法解析返回 false（保守）。
/// `actual` 为实际版本，`required` 为最低要求；返回实际版本是否 ≥ 要求。
pub fn version_at_least(actual: &str, required: &str) -> bool {
    if required.trim().is_empty() { return true; }
    /// 解析版本号为数字段数组，去 v 前缀与 -/+ 后缀，任一段非数字返回 None。
    fn parse(v: &str) -> Option<Vec<u64>> {
        let core = v.trim().to_ascii_lowercase();
        let core = core.trim_start_matches('v');
        let core = core.split(['-', '+']).next().unwrap_or("");
        if core.is_empty() { return None; }
        core.split('.').map(|p| p.parse::<u64>().ok()).collect()
    }
    let (a, b) = match (parse(actual), parse(required)) {
        (Some(a), Some(b)) => (a, b),
        _ => return false,
    };
    for i in 0..a.len().max(b.len()) {
        let ai = *a.get(i).unwrap_or(&0);
        let bi = *b.get(i).unwrap_or(&0);
        if ai > bi { return true; }
        if ai < bi { return false; }
    }
    true
}

impl Manifest {
    /// API 兼容区间是否覆盖当前宿主版本；0 表示该侧不限。
    pub fn api_compatible(&self) -> bool {
        (self.api_version_min == 0 || HOST_API_VERSION >= self.api_version_min)
            && (self.api_version_max == 0 || HOST_API_VERSION <= self.api_version_max)
    }
}

/// 清单的默认值实现：作者、版本、入口等采用通用缺省。
impl Default for Manifest {
    /// 用默认作者/版本 1.0.0/入口 main.lua 等填充清单。
    fn default() -> Self {
        Self {
            id: String::new(), name: String::new(), author: "小兔糖糖_OvO".into(),
            author_id: "rabbitc".into(), version: "1.0.0".into(), api_version: 1,
            api_version_min: 0, api_version_max: 0, depends_on: Vec::new(),
            kinds: vec!["tool".into()],
            hooks: Vec::new(), tools: Vec::new(), permissions: Vec::new(),
            entry: "main.lua".into(), skill: String::new(), readme: "README.md".into(),
            prompt_text: String::new(), settings: Vec::new(),
            module_dependencies: Vec::new(),
        }
    }
}

/// 设置项定义。section/group 是标题节点（key 为空、items 非空），
/// 扁平项用 key + default；CLI 把 default 注入 host_setting，config.toml 的值覆盖。
#[derive(Debug, Clone, Serialize, Deserialize, Default)]
pub struct SettingDef {
    #[serde(default)]
    pub key: String,
    #[serde(rename = "type", default = "default_setting_type")]
    pub kind: String,
    #[serde(default)]
    pub default: String,
    #[serde(default)]
    pub label: String,
    #[serde(default)]
    pub section: String,
    #[serde(default)]
    pub group: String,
    #[serde(default)]
    pub items: Vec<SettingDef>,
    #[serde(default)]
    pub options: Vec<String>,
    #[serde(default)]
    pub multiple: bool,
}
/// serde 默认值：设置项类型缺省为 string。
fn default_setting_type() -> String { "string".into() }

/// 清单的加载与校验相关方法。
impl Manifest {
    /// 从插件目录读取并解析 manifest.json，随后校验字段合法性。
    pub fn load(dir: &Path) -> Result<Self> {
        let path = dir.join("manifest.json");
        let text = std::fs::read_to_string(&path)
            .with_context(|| format!("读取插件清单失败：{}", path.display()))?;
        let m: Manifest = serde_json::from_str(&text).map_err(|e| {
            anyhow::anyhow!("解析插件清单失败：{}：{e}", path.display())
        })?;
        m.validate()?;
        Ok(m)
    }

    /// 校验 id 合法（字母数字/-/_）、entry 为包内单文件名、API 版本兼容。
    pub fn validate(&self) -> Result<()> {
        if self.id.trim().is_empty() { anyhow::bail!("插件 id 不能为空"); }
        if !self.id.chars().all(|c| c.is_ascii_alphanumeric() || c == '-' || c == '_') {
            anyhow::bail!("插件 id 只能含字母数字、-、_：{}", self.id);
        }
        if self.entry.trim().is_empty() { anyhow::bail!("插件 {} 的 entry 不能为空", self.id); }
        let path = Path::new(&self.entry);
        if path.is_absolute() || path.components().count() != 1 {
            anyhow::bail!("插件 {} 的 entry 必须是包内相对单文件名：{}", self.id, self.entry);
        }
        if !self.api_compatible() {
            anyhow::bail!(
                "插件 {} 要求宿主 API 版本在 [{},{}]，当前为 {}",
                self.id, self.api_version_min, self.api_version_max, HOST_API_VERSION,
            );
        }
        Ok(())
    }

    /// 是否实现了指定 hook。
    pub fn has_hook(&self, name: &str) -> bool { self.hooks.iter().any(|h| h == name) }
    /// 是否为工具型插件（注册函数调用）。
    #[allow(dead_code)]
    pub fn is_tool(&self) -> bool { self.kinds.iter().any(|k| k == "tool") }
    /// 是否为提示词型插件（只注入上下文）。
    #[allow(dead_code)]
    pub fn is_prompt(&self) -> bool { self.kinds.iter().any(|k| k == "prompt") }
    /// 是否声明了指定权限。
    pub fn has_permission(&self, p: &str) -> bool { self.permissions.iter().any(|x| x == p) }

    /// 把嵌套 settings（section/items）扁平化成 key → default，供 host_setting 读取。
    /// 与 ai-companion 的扁平设置视图一致：标题节点没有 key，只有 items 里的叶子才是设置。
    pub fn setting_defaults(&self) -> HashMap<String, String> {
        /// 递归遍历设置树，把每个有 key 的叶子默认值写入 out（标题节点无 key 自动跳过）。
        fn walk(defs: &[SettingDef], out: &mut HashMap<String, String>) {
            for d in defs {
                if !d.key.is_empty() {
                    out.entry(d.key.clone()).or_insert_with(|| d.default.clone());
                }
                walk(&d.items, out);
            }
        }
        let mut out = HashMap::new();
        walk(&self.settings, &mut out);
        out
    }

    /// 是否有以 prefix 开头的权限（如 network:example.com）。
    pub fn has_permission_prefix(&self, prefix: &str) -> bool {
        self.permissions.iter().any(|x| x.starts_with(prefix))
    }
}

/// 从权限串里取 network 允许的域名；`network:*` 表示全放行（不推荐）。
pub fn network_hosts(permissions: &[String]) -> Vec<String> {
    permissions.iter()
        .filter_map(|p| p.strip_prefix("network:"))
        .map(|h| h.trim().to_ascii_lowercase())
        .collect()
}

/// 域名白名单判定：精确匹配或 `*.example.com` 后缀匹配。
pub fn host_allowed(patterns: &[String], host: &str) -> bool {
    let lower = host.to_ascii_lowercase();
    patterns.iter().any(|p| {
        let p = p.as_str();
        if p == "*" { return true; }
        if p == lower { return true; }
        if let Some(suffix) = p.strip_prefix("*.") {
            // 只匹配一级子域：sub.example.com 可以，a.b.example.com 不行。
            if lower == suffix { return true; }
            let dotted = format!(".{suffix}");
            if let Some(head) = lower.strip_suffix(&dotted) {
                return !head.is_empty() && !head.contains('.');
            }
        }
        false
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    /// 由 JSON 文本构造清单，供测试使用。
    fn manifest(json: &str) -> Manifest { serde_json::from_str(json).unwrap() }

    /// 验证完整清单能被解析出 hook/工具/权限/设置等字段。
    #[test]
    fn parse_full_manifest() {
        let m = manifest(r#"{
            "id":"clock","name":"时钟","kind":["prompt","tool"],
            "hooks":["on_prompt"],"tools":["now"],"permissions":["clock"],
            "settings":[{"key":"tz","default":"UTC"}]
        }"#);
        assert!(m.has_hook("on_prompt"));
        assert!(m.is_tool());
        assert!(m.is_prompt());
        assert!(m.has_permission("clock"));
        assert_eq!(m.settings[0].default, "UTC");
        assert_eq!(m.author, "小兔糖糖_OvO");
        assert_eq!(m.author_id, "rabbitc");
        assert_eq!(m.api_version, 1);
    }

    /// 验证嵌套 section/items 设置被扁平化为 key → default。
    #[test]
    fn nested_setting_defaults_are_flattened() {
        let m = manifest(r#"{
            "id":"lb","name":"语言增强","kind":["prompt"],
            "settings":[
              {"section":"风格","items":[
                {"key":"enabled","type":"bool","default":"true","label":"启用"},
                {"key":"style","type":"choice","default":"温柔","options":["温柔","简洁"]}
              ]},
              {"section":"自定义","items":[
                {"key":"extra","type":"text","default":"保持简洁"}
              ]}
            ]
        }"#);
        let defaults = m.setting_defaults();
        assert_eq!(defaults.get("enabled").map(String::as_str), Some("true"));
        assert_eq!(defaults.get("style").map(String::as_str), Some("温柔"));
        assert_eq!(defaults.get("extra").map(String::as_str), Some("保持简洁"));
        assert!(defaults.get("风格").is_none(), "标题节点不该成为设置");
    }

    /// 验证缺省字段被默认值填充。
    #[test]
    fn defaults_fill_when_fields_missing() {
        let m = manifest(r#"{"id":"x","name":"X"}"#);
        assert_eq!(m.version, "1.0.0");
        assert_eq!(m.entry, "main.lua");
        assert!(m.hooks.is_empty());
    }

    /// 验证非法 id 与越界 entry 被拒绝。
    #[test]
    fn reject_bad_id_and_entry() {
        let mut m = manifest(r#"{"id":"bad id"}"#);
        assert!(m.validate().is_err());
        m.id = "ok".into();
        m.entry = "../evil.lua".into();
        assert!(m.validate().is_err());
        m.entry = "main.lua".into();
        assert!(m.validate().is_ok());
    }

    /// 验证版本比较与 API 兼容区间判定。
    #[test]
    fn version_at_least_and_api_compatibility() {
        assert!(version_at_least("1.10.0", "1.9.0"));
        assert!(version_at_least("2.0.0", "1.99.99"));
        assert!(version_at_least("v1.3.0", "1.2.9"));
        assert!(version_at_least("1.2.0-beta", "1.2.0"));
        assert!(version_at_least("1.0.0", ""));
        assert!(!version_at_least("1.9.0", "1.10.0"));
        assert!(!version_at_least("garbage", "1.0.0"));

        let plain = manifest(r#"{"id":"x","name":"X"}"#);
        assert!(plain.api_compatible());
        let bounded = manifest(r#"{"id":"y","name":"Y","apiVersionMin":2,"apiVersionMax":3}"#);
        assert!(!bounded.api_compatible());
        assert!(bounded.validate().is_err(), "不兼容的 API 区间应拒绝加载");

        let with_dep = manifest(r#"{"id":"z","dependsOn":[{"id":"base","minVersion":"1.2.0"}]}"#);
        assert_eq!(with_dep.depends_on[0].id, "base");
        assert_eq!(with_dep.depends_on[0].min_version, "1.2.0");
    }

    /// 验证域名白名单的精确与一级子域通配符匹配。
    #[test]
    fn host_whitelist() {
        let p = vec!["api.openai.com".into(), "*.example.com".into()];
        assert!(host_allowed(&p, "api.openai.com"));
        assert!(host_allowed(&p, "sub.example.com"));
        assert!(!host_allowed(&p, "evil.com"));
        assert!(!host_allowed(&p, "a.b.example.com"), "通配符只匹配一级子域");
        assert!(host_allowed(&["*".into()], "anything.com"));
    }
}
