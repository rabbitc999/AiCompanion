//! 配置加载：TOML 文件为基底，环境变量覆盖敏感/常用项。
//!
//! 之所以支持环境变量覆盖，是因为 API Key 不该写进会被 git 跟踪的文件；
//! CI / 临时换模型时也只改环境变量，不动配置文件。

use anyhow::{Context, Result};
use serde::Deserialize;
use std::collections::HashMap;
use std::path::{Path, PathBuf};

/// 根配置：聚合 API、应用、宿主桥、同步与插件设置。
#[derive(Debug, Clone, Deserialize)]
pub struct Config {
    #[serde(default)]
    pub api: ApiConfig,
    #[serde(default)]
    pub app: AppConfig,
    /// 宿主环境：手机端 bridge 能力的 PC 降级（坐标 / 天气 / 密钥 / 搜索）。
    #[serde(default)]
    pub host: HostConfig,
    /// 手机备份同步服务（--sync 模式），与手机「备份到电脑 / 从电脑加载」对接。
    #[serde(default)]
    pub sync: SyncConfig,
    /// plugin id → 插件配置（enabled + 自定义 settings）。
    #[serde(default)]
    pub plugins: HashMap<String, PluginConfig>,
}

/// PC 没有 GPS / Keystore / 系统搜索桥，统一用配置替代。
#[derive(Debug, Clone, Deserialize, Default)]
pub struct HostConfig {
    /// 纬度，0 表示未配置。
    #[serde(default)]
    pub latitude: f64,
    /// 经度，0 表示未配置。
    #[serde(default)]
    pub longitude: f64,
    /// 位置描述，如「北京市海淀区」，注入提示词用。
    #[serde(default)]
    pub location_description: String,
    /// 预置天气渲染块，可选；为空时插件不注入天气。
    #[serde(default)]
    pub weather: String,
    /// 密钥名 → 环境变量名；插件 host_secret_get 按密钥名查这里的环境变量。
    #[serde(default)]
    pub secrets: HashMap<String, String>,
}

/// 手机备份同步服务的可选配置。`--sync` 模式下生效；命令行参数优先于这里。
#[derive(Debug, Clone, Deserialize)]
pub struct SyncConfig {
    #[serde(default = "default_sync_bind")]
    pub bind: String,
    #[serde(default = "default_sync_port")]
    pub port: u16,
    #[serde(default = "default_sync_dir")]
    pub dir: String,
}

/// 同步配置的默认值实现。
impl Default for SyncConfig {
    /// 用各字段的默认函数填充同步配置。
    fn default() -> Self {
        Self { bind: default_sync_bind(), port: default_sync_port(), dir: default_sync_dir() }
    }
}

impl HostConfig {
    /// 转成插件宿主环境；密钥只从环境变量读，不进配置文件。
    pub fn to_env(&self) -> crate::plugin::host::HostEnv {
        let mut secrets = HashMap::new();
        for (name, var) in &self.secrets {
            if let Ok(v) = std::env::var(var) {
                if !v.trim().is_empty() { secrets.insert(name.clone(), v); }
            }
        }
        crate::plugin::host::HostEnv {
            latitude: self.latitude,
            longitude: self.longitude,
            location_description: self.location_description.clone(),
            weather: self.weather.clone(),
            secrets,
        }
    }
}

/// AI 接口配置：端点、密钥、模型、采样参数与超时。
#[derive(Debug, Clone, Deserialize)]
pub struct ApiConfig {
    #[serde(default = "default_base_url")]
    pub base_url: String,
    #[serde(default)]
    pub api_key: String,
    #[serde(default = "default_model")]
    pub model: String,
    #[serde(default = "default_temperature")]
    pub temperature: f32,
    #[serde(default)]
    pub max_tokens: u32,
    #[serde(default = "default_stream")]
    pub stream: bool,
    #[serde(default = "default_timeout")]
    pub timeout_secs: u64,
}

/// 应用行为配置：系统提示词、历史上限、会话与插件目录。
#[derive(Debug, Clone, Deserialize)]
pub struct AppConfig {
    #[serde(default = "default_system_prompt")]
    pub system_prompt: String,
    #[serde(default = "default_history_limit")]
    pub history_limit: usize,
    #[serde(default = "default_sessions_dir")]
    pub sessions_dir: String,
    #[serde(default = "default_plugins_dir")]
    pub plugins_dir: String,
    /// 额外的插件根目录，按数组顺序扫描；为空时退回 plugins_dir。
    ///
    /// 为什么要支持多个：插件源码真相源是项目根 `plugins/`（[`plugins_dir`] 默认值即为它）。
    /// `app/src/main/assets/plugins/` 是构建脚本产物，虽然现在与 CLI 同为 Lua 5.4 字节码，
    /// 但 CLI 仍一律读源码真相源 `plugins/`，避免依赖构建产物是否生成。
    /// 额外的 plugin_paths 只用于挂载本地自定义插件目录。
    /// 同名插件以先出现的路径为准，避免两份实现互相覆盖。
    #[serde(default)]
    pub plugin_paths: Vec<String>,
    /// 单聊伴侣数据目录（角色档案 / 会话 / 情绪 / 图片）。默认 .data。
    #[serde(default = "default_data_dir")]
    pub data_dir: String,
}

/// 单个插件的启用开关与键值设置；Lua 侧通过 host_setting 读取。
#[derive(Debug, Clone, Deserialize, Default)]
pub struct PluginConfig {
    #[serde(default = "default_enabled")]
    pub enabled: bool,
    #[serde(default)]
    pub settings: HashMap<String, String>,
}

/// 默认 API 端点。
fn default_base_url() -> String { "https://api.openai.com/v1".into() }
/// 默认模型名。
fn default_model() -> String { "gpt-4o-mini".into() }
/// 默认采样温度。
fn default_temperature() -> f32 { 0.7 }
/// 默认开启流式输出。
fn default_stream() -> bool { true }
/// 默认请求超时（秒）。
fn default_timeout() -> u64 { 120 }
/// 默认系统提示词。
fn default_system_prompt() -> String { "你是一个简洁、友善的助手。".into() }
/// 默认历史上限条数。
fn default_history_limit() -> usize { 40 }
/// 默认会话目录。
fn default_sessions_dir() -> String { ".sessions".into() }
/// 默认插件目录（项目根 plugins/）。
fn default_plugins_dir() -> String { "plugins".into() }
/// 默认伴侣数据目录。
fn default_data_dir() -> String { ".data".into() }
/// 插件默认启用。
fn default_enabled() -> bool { true }
/// 同步服务默认监听地址。
fn default_sync_bind() -> String { "0.0.0.0".into() }
/// 同步服务默认端口。
fn default_sync_port() -> u16 { 28302 }
/// 同步默认备份目录。
fn default_sync_dir() -> String { "backups".into() }

/// 根配置的默认值实现。
impl Default for Config {
    /// 用各子配置的默认值构造完整配置。
    fn default() -> Self {
        Self {
            api: ApiConfig {
                base_url: default_base_url(), api_key: String::new(), model: default_model(),
                temperature: default_temperature(), max_tokens: 0, stream: default_stream(),
                timeout_secs: default_timeout(),
            },
            app: AppConfig::default(),
            host: HostConfig::default(),
            sync: SyncConfig::default(),
            plugins: HashMap::new(),
        }
    }
}

/// 应用配置的默认值实现。
impl Default for AppConfig {
    /// 用默认提示词、目录等填充应用配置。
    fn default() -> Self {
        Self {
            system_prompt: default_system_prompt(),
            history_limit: default_history_limit(),
            sessions_dir: default_sessions_dir(),
            plugins_dir: default_plugins_dir(),
            plugin_paths: Vec::new(),
            data_dir: default_data_dir(),
        }
    }
}

/// API 配置的默认值实现。
impl Default for ApiConfig {
    /// 用默认端点、模型与采样参数填充 API 配置。
    fn default() -> Self {
        Self {
            base_url: default_base_url(), api_key: String::new(), model: default_model(),
            temperature: default_temperature(), max_tokens: 0, stream: default_stream(),
            timeout_secs: default_timeout(),
        }
    }
}

impl Config {
    /// 从路径加载；文件不存在时用全默认值（配合纯环境变量运行）。
    pub fn load(path: &Path) -> Result<Self> {
        let cfg = Self::parse(path)?;
        cfg.validate()?;
        Ok(cfg)
    }

    /// 只解析配置、不校验 API Key / 端点。`--sync` 模式不用 AI，避免被 Key 缺失拦住。
    pub fn parse(path: &Path) -> Result<Self> {
        let mut cfg = if path.exists() {
            let text = std::fs::read_to_string(path)
                .with_context(|| format!("读取配置失败：{}", path.display()))?;
            toml::from_str(&text)
                .with_context(|| format!("解析配置失败：{}", path.display()))?
        } else {
            Config::default()
        };
        cfg.apply_env();
        Ok(cfg)
    }

    /// 环境变量优先级高于配置文件，只覆盖显式设置的项。
    fn apply_env(&mut self) {
        if let Ok(v) = std::env::var("AI_REPLY_API_KEY") { self.api.api_key = v; }
        if let Ok(v) = std::env::var("AI_REPLY_BASE_URL") { self.api.base_url = v; }
        if let Ok(v) = std::env::var("AI_REPLY_MODEL") { self.api.model = v; }
        if let Ok(v) = std::env::var("AI_REPLY_TEMPERATURE") {
            if let Ok(n) = v.parse() { self.api.temperature = n; }
        }
        if let Ok(v) = std::env::var("AI_REPLY_STREAM") {
            self.api.stream = matches!(v.to_lowercase().as_str(), "1" | "true" | "yes");
        }
        if let Ok(v) = std::env::var("AI_REPLY_NO_STREAM") {
            if matches!(v.to_lowercase().as_str(), "1" | "true" | "yes") { self.api.stream = false; }
        }
        // 插件路径可用环境变量整体覆盖（逗号分隔），方便从任意目录启动 CLI 复刻。
        if let Ok(v) = std::env::var("AI_REPLY_PLUGIN_PATHS") {
            let paths: Vec<String> = v.split(',').map(|p| p.trim().to_string())
                .filter(|p| !p.is_empty()).collect();
            if !paths.is_empty() { self.app.plugin_paths = paths; }
        }
        // 通用前缀覆盖任意插件设置：AI_REPLY_PLUGIN_<ID>_<KEY>。
        const PREFIX: &str = "AI_REPLY_PLUGIN_";
        for (key, val) in std::env::vars() {
            if let Some(rest) = key.strip_prefix(PREFIX) {
                let mut parts = rest.splitn(2, '_');
                if let (Some(id), Some(setting)) = (parts.next(), parts.next()) {
                    self.plugins.entry(id.to_lowercase()).or_default()
                        .settings.insert(setting.to_lowercase(), val);
                }
            }
        }
    }

    /// 缺 Key / 端点非法时给出可操作报错，而不是等到第一次请求才失败。
    pub fn validate(&self) -> Result<()> {
        if self.api.api_key.trim().is_empty() {
            anyhow::bail!("缺少 API Key：在 config.toml 的 [api].api_key 填写，或设置环境变量 AI_REPLY_API_KEY");
        }
        if !(self.api.base_url.starts_with("https://") || self.api.base_url.starts_with("http://")) {
            anyhow::bail!("api.base_url 必须以 http:// 或 https:// 开头");
        }
        if !(0.0..=2.0).contains(&self.api.temperature) {
            anyhow::bail!("api.temperature 必须在 0.0..=2.0 之间");
        }
        Ok(())
    }

    /// 把相对路径解析到项目根（可执行文件所在目录的上一级 target 目录上一级）。
    pub fn resolve_path(&self, rel: &str) -> PathBuf {
        let p = Path::new(rel);
        if p.is_absolute() { return p.to_path_buf(); }
        std::env::current_dir().unwrap_or_else(|_| PathBuf::from(".")).join(p)
    }

    /// 实际要扫描的插件根目录。配置里写了 plugin_paths 就以它为准，
    /// 否则退回旧的单目录 plugins_dir，保证老 config.toml 不用改也能跑。
    pub fn plugin_roots(&self) -> Vec<PathBuf> {
        let rels = if self.app.plugin_paths.is_empty() {
            vec![self.app.plugins_dir.clone()]
        } else {
            self.app.plugin_paths.clone()
        };
        rels.iter().map(|r| self.resolve_path(r)).collect()
    }

    /// 取指定插件的配置，未配置时返回默认（启用且无自定义设置）。
    pub fn plugin_config(&self, id: &str) -> PluginConfig {
        self.plugins.get(id).cloned().unwrap_or_default()
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    /// 验证默认配置各字段齐全且合理。
    #[test]
    fn default_config_is_complete() {
        let c = Config::default();
        assert_eq!(c.api.base_url, "https://api.openai.com/v1");
        assert!(c.api.stream);
        assert_eq!(c.app.history_limit, 40);
    }

    /// 验证最小 TOML 能解析且缺省字段走默认值。
    #[test]
    fn parse_minimal_toml() {
        let c: Config = toml::from_str(r#"
            [api]
            api_key = "sk-test"
            model = "deepseek-chat"

            [app]
            history_limit = 10
        "#).unwrap();
        assert_eq!(c.api.api_key, "sk-test");
        assert_eq!(c.api.model, "deepseek-chat");
        assert_eq!(c.app.history_limit, 10);
        // 未写的字段走默认值，不能是 0 / 空。
        assert!(c.api.stream);
        assert!(!c.app.plugins_dir.is_empty());
    }

    /// 验证缺少 API Key 时校验失败。
    #[test]
    fn validate_requires_key() {
        let c = Config::default();
        assert!(c.validate().is_err());
    }

    /// 验证 plugin_paths 会覆盖旧的 plugins_dir 单目录配置。
    #[test]
    fn plugin_paths_override_legacy_dir() {
        let c: Config = toml::from_str(r#"
            [api]
            api_key = "sk-test"
            [app]
            plugins_dir = "plugins"
            plugin_paths = ["plugins", "my-custom-plugins"]
        "#).unwrap();
        assert_eq!(c.app.plugin_paths.len(), 2);
        let roots = c.plugin_roots();
        assert_eq!(roots.len(), 2);
        assert!(roots[0].ends_with("plugins"));
        assert!(roots[1].ends_with("my-custom-plugins"));
    }

    /// 验证插件的启用开关与自定义设置能被解析。
    #[test]
    fn plugin_settings_parse() {
        let c: Config = toml::from_str(r#"
            [plugins.hello]
            enabled = true
            [plugins.hello.settings]
            style = "自然"
        "#).unwrap();
        assert_eq!(c.plugin_config("hello").settings.get("style").unwrap(), "自然");
    }
}
