//! 持久化：角色档案、会话、情绪事件、摘要游标、图片文件。
//!
//! 手机端用 Room，CLI 用「一个角色一个目录」的 JSON 文件：
//! ```text
//! <data_dir>/
//!   characters/
//!     <角色名>/
//!       profile.json           # name + personality.json（与手机端 CompanionEntity 同 schema）
//!       session.json           # 消息 + summary + summary_cursor
//!       mood_events.json       # append-only 情绪事件
//!       images/                # svg/html 图片（按消息落盘）
//!   settings.json              # 全局：昵称/性别/锁定/开关/自定义标签目录
//! ```
//!
//! 用 JSON 而非二进制，方便人肉查看 / git 管理，也方便和手机端备份互相对照。

use crate::reply::{ReplyFile, ReplyImage};
use anyhow::{Context, Result};
use serde::{Deserialize, Serialize};
use serde_json::{Map, Value};
use std::path::{Path, PathBuf};

// ---------- 角色档案 ----------

/// 角色档案：名称、人格 JSON、AI 参数覆盖开关与创建时间。
#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(default)]
pub struct CompanionProfile {
    pub name: String,
    /// 与手机端 CompanionEntity.personalityJson 同 schema 的对象
    pub personality: Map<String, Value>,
    /// 角色是否覆盖 AI 参数（对齐手机端 aiOverrideEnabled）
    pub ai_override_enabled: bool,
    pub ai_temperature: f64,
    pub created_at: String,
}

/// 角色档案的默认值实现。
impl Default for CompanionProfile {
    /// 用空人格与当前时间构造默认档案，ai_temperature 为 -1 表示未覆盖。
    fn default() -> Self {
        Self {
            name: String::new(), personality: Map::new(), ai_override_enabled: false,
            ai_temperature: -1.0, created_at: chrono::Local::now().to_rfc3339(),
        }
    }
}

// ---------- 会话 ----------

/// 会话数据：消息列表、滚动摘要及其游标。
#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(default)]
pub struct ChatSession {
    pub version: u32,
    pub model: String,
    /// 消息正文（JSON，复用 ai::Message 的 schema）
    pub messages: Vec<Value>,
    /// 滚动摘要（更早对话）
    pub summary: String,
    /// 已经摘要到的用户发言数
    pub summary_cursor: usize,
    pub created_at: String,
}

/// 会话数据的默认值实现。
impl Default for ChatSession {
    /// 用版本号 1、空消息与当前时间构造默认会话。
    fn default() -> Self {
        Self { version: 1, model: String::new(), messages: Vec::new(), summary: String::new(), summary_cursor: 0, created_at: chrono::Local::now().to_rfc3339() }
    }
}

// ---------- 全局设置 ----------

/// 全局设置：用户昵称性别、关系锁定、各类开关与自定义标签目录。
#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(default)]
pub struct GlobalSettings {
    pub user_nickname: String,
    pub user_gender: String,
    /// 关系锁定（连数值也不动）
    pub relation_locked: bool,
    /// 允许 AI 改关系类型（锁定为 false 时此开关也失效）
    pub allow_kind_change: bool,
    pub mood_enabled: bool,
    pub voice_enabled: bool,
    /// 减少关心频率：动态区注入「已关心多少次」，默认开启。
    pub reduce_care_frequency: bool,
    pub user_location: String,
    pub weather_context: String,
    /// 自定义标签目录
    pub custom_traits: Vec<crate::companion::CustomTraitDef>,
}

/// 全局设置的默认值实现。
impl Default for GlobalSettings {
    /// 默认允许改关系类型、开启情绪与摘要，语音关闭。
    fn default() -> Self {
        Self {
            user_nickname: String::new(), user_gender: String::new(), relation_locked: false,
            allow_kind_change: true, mood_enabled: true,
            voice_enabled: false, reduce_care_frequency: true,
            user_location: String::new(),
            weather_context: String::new(), custom_traits: Vec::new(),
        }
    }
}

// ---------- Store ----------

/// 基于文件系统的持久化存储，根目录下一个角色一个子目录。
pub struct Store {
    root: PathBuf,
}

impl Store {
    /// 以给定根目录构造存储。
    pub fn new(root: PathBuf) -> Self { Self { root } }

    /// 把角色名清洗成安全的目录名：非字母数字与 -_@ 一律替换为下划线（`@` 用于 QQ 克隆目录）。
    fn chars(&self, name: &str) -> String {
        name.chars().map(|c| if c.is_alphanumeric() || "-_@".contains(c) { c } else { '_' }).collect()
    }

    /// 返回所有角色所在目录。
    pub fn characters_dir(&self) -> PathBuf { self.root.join("characters") }
    /// 返回指定角色的目录（角色名经清洗）。
    pub fn char_dir(&self, name: &str) -> PathBuf { self.characters_dir().join(self.chars(name)) }
    /// 返回指定角色的图片目录。
    pub fn image_dir(&self, name: &str) -> PathBuf { self.char_dir(name).join("images") }
    /// 图片目录的内部别名。
    fn images_dir(&self, name: &str) -> PathBuf { self.image_dir(name) }
    /// 返回指定角色的文件目录（模型产出的文档 / HTML 文件）。
    pub fn files_dir(&self, name: &str) -> PathBuf { self.char_dir(name).join("files") }
    /// 返回数据根目录。
    pub fn root(&self) -> &Path { &self.root }

    /// 读取 JSON 文件并反序列化；文件不存在时返回类型默认值。
    fn read_json<T: for<'de> Deserialize<'de> + Default>(path: &Path) -> Result<T> {
        if !path.exists() { return Ok(T::default()); }
        let text = std::fs::read_to_string(path).with_context(|| format!("读取失败：{}", path.display()))?;
        serde_json::from_str(&text).with_context(|| format!("解析失败：{}", path.display()))
    }

    /// 将值序列化为格式化 JSON 写入文件，自动创建父目录。
    fn write_json<T: Serialize>(path: &Path, value: &T) -> Result<()> {
        if let Some(parent) = path.parent() { std::fs::create_dir_all(parent)?; }
        let text = serde_json::to_string_pretty(value)?;
        std::fs::write(path, text).with_context(|| format!("写入失败：{}", path.display()))
    }

    // --- 角色 ---
    /// 列出所有已存在的角色目录名（目录名即实例 id；本地角色目录名 = 角色名），按名称排序。
    pub fn list_characters(&self) -> Result<Vec<String>> {
        let dir = self.characters_dir();
        if !dir.exists() { return Ok(Vec::new()); }
        let mut names = Vec::new();
        for entry in std::fs::read_dir(&dir)? {
            let entry = entry?;
            if !entry.path().is_dir() { continue; }
            if !entry.path().join("profile.json").exists() { continue; }
            if let Some(name) = entry.file_name().to_str() { names.push(name.to_string()); }
        }
        names.sort();
        Ok(names)
    }

    /// 列出“可见”的本地角色目录（排除模板 `qqBot`/`qqGroup` 与 QQ 克隆 `@qq-` 目录）。
    pub fn list_local_characters(&self) -> Result<Vec<String>> {
        Ok(self.list_characters()?.into_iter()
            .filter(|n| !is_special_character_dir(n))
            .collect())
    }

    /// 读取指定角色的档案；角色不存在时报错。
    pub fn load_companion(&self, name: &str) -> Result<CompanionProfile> {
        let path = self.char_dir(name).join("profile.json");
        let mut profile: CompanionProfile = Self::read_json(&path)?;
        if profile.name.is_empty() {
            anyhow::bail!("角色「{name}」不存在，请先用 /new 创建");
        }
        // 老角色档案载入时统一迁移：补充设定并入 longDoc、清理好感度键
        let stage = profile.personality.get("relationshipStage")
            .and_then(|v| v.as_str()).unwrap_or("").to_string();
        crate::companion::migrate_legacy_personality(&mut profile.personality, &stage);
        profile.personality.remove("relationshipStage");
        // 角色定位与角色级开关幂等补默认键：只补缺失键，绝不覆盖显式 false 或新字段，
        // 因此老角色无需数据库迁移也能安全获得「陪伴 + 情绪开 + 关系开」的默认行为。
        crate::persona::fill_defaults(&mut profile.personality);
        Ok(profile)
    }

    /// 保存角色档案到其目录的 profile.json。
    pub fn save_companion(&self, profile: &CompanionProfile) -> Result<()> {
        Self::write_json(&self.char_dir(&profile.name).join("profile.json"), profile)
    }

    /// 保存角色档案到指定实例目录（实例目录名可能不等于显示名，如 `qqBot@hash`）。
    pub fn save_companion_at(&self, instance: &str, profile: &CompanionProfile) -> Result<()> {
        Self::write_json(&self.char_dir(instance).join("profile.json"), profile)
    }

    /// 删除整个角色目录（含会话、情绪、图片等所有数据）。
    pub fn delete_character(&self, name: &str) -> Result<()> {
        let dir = self.char_dir(name);
        if dir.exists() { std::fs::remove_dir_all(&dir)?; }
        Ok(())
    }

    // --- 会话 ---
    /// 读取指定角色的会话数据。
    pub fn load_session(&self, name: &str) -> Result<ChatSession> {
        Self::read_json(&self.char_dir(name).join("session.json"))
    }
    /// 保存指定角色的会话数据。
    pub fn save_session(&self, name: &str, session: &ChatSession) -> Result<()> {
        Self::write_json(&self.char_dir(name).join("session.json"), session)
    }

    // --- 情绪事件 ---
    /// 读取指定角色的情绪事件列表。
    pub fn load_mood_events(&self, name: &str) -> Result<Vec<crate::mood::MoodEvent>> {
        Self::read_json(&self.char_dir(name).join("mood_events.json"))
    }
    /// 覆盖保存指定角色的情绪事件列表。
    pub fn save_mood_events(&self, name: &str, events: &[crate::mood::MoodEvent]) -> Result<()> {
        Self::write_json(&self.char_dir(name).join("mood_events.json"), &events.to_vec())
    }

    // --- 全局设置 ---
    /// 读取根目录 settings.json 中的全局设置。
    pub fn load_settings(&self) -> Result<GlobalSettings> {
        Self::read_json(&self.root.join("settings.json"))
    }
    /// 保存全局设置到根目录 settings.json。
    pub fn save_settings(&self, settings: &GlobalSettings) -> Result<()> {
        Self::write_json(&self.root.join("settings.json"), settings)
    }

    /// 把模型返回的 svg/html 图片保存到该聊天的 images 目录，返回保存路径列表。
    /// 文件名用毫秒时间戳 + 序号，转账/覆盖都不冲突；正文里只留占位，源码不进上下文。
    pub fn save_images(&self, name: &str, images: &[ReplyImage]) -> Result<Vec<PathBuf>> {
        if images.is_empty() { return Ok(Vec::new()); }
        let dir = self.images_dir(name);
        std::fs::create_dir_all(&dir).with_context(|| format!("创建图片目录失败：{}", dir.display()))?;
        let stamp = chrono::Local::now().format("%Y%m%d-%H%M%S").to_string();
        let mut saved = Vec::new();
        for (i, image) in images.iter().enumerate() {
            let ext = image.kind.to_lowercase();
            let path = dir.join(format!("{stamp}-{i}.{ext}"));
            std::fs::write(&path, image.clean_content())
                .with_context(|| format!("写入图片失败：{}", path.display()))?;
            saved.push(path);
        }
        Ok(saved)
    }

    /// 把用户发来的图片字节写入实例 `attachments/` 目录，返回落盘路径（用于消息记录展示）。
    pub fn save_user_images(&self, name: &str, images: &[(String, Vec<u8>)]) -> Result<Vec<PathBuf>> {
        if images.is_empty() { return Ok(Vec::new()); }
        let dir = self.char_dir(name).join("attachments");
        std::fs::create_dir_all(&dir).with_context(|| format!("创建附件目录失败：{}", dir.display()))?;
        let stamp = chrono::Local::now().format("%Y%m%d-%H%M%S").to_string();
        let mut saved = Vec::new();
        for (i, (ext, bytes)) in images.iter().enumerate() {
            let ext = ext.trim_start_matches('.').to_ascii_lowercase();
            let ext = if ext.is_empty() || ext.len() > 8 || !ext.chars().all(|c| c.is_ascii_alphanumeric()) { "bin".to_string() } else { ext };
            let path = dir.join(format!("{stamp}-{i}.{ext}"));
            std::fs::write(&path, bytes).with_context(|| format!("写入用户图片失败：{}", path.display()))?;
            saved.push(path);
        }
        Ok(saved)
    }

    /// 把模型产出的文件（`file[]` 与 `image[type=html]`）写入实例 `files/` 目录。
    /// 文件名只取 basename 并清掉非法字符（防目录穿越），返回落盘路径。
    pub fn save_files(&self, name: &str, files: &[ReplyFile]) -> Result<Vec<PathBuf>> {
        if files.is_empty() { return Ok(Vec::new()); }
        let dir = self.files_dir(name);
        std::fs::create_dir_all(&dir).with_context(|| format!("创建文件目录失败：{}", dir.display()))?;
        let stamp = chrono::Local::now().format("%Y%m%d-%H%M%S").to_string();
        let mut saved = Vec::new();
        for (i, file) in files.iter().enumerate() {
            let safe = sanitize_file_name(&file.name, i);
            let mut path = dir.join(&safe);
            if path.exists() {
                // 同一秒重名：加序号避免覆盖。
                let stem = path.file_stem().and_then(|s| s.to_str()).unwrap_or("file").to_string();
                let ext = path.extension().and_then(|s| s.to_str()).unwrap_or("").to_string();
                let alt = if ext.is_empty() { format!("{stem}-{i}") } else { format!("{stem}-{i}.{ext}") };
                path = dir.join(alt);
            }
            std::fs::write(&path, &file.content)
                .with_context(|| format!("写入文件失败：{}", path.display()))?;
            let _ = stamp;
            saved.push(path);
        }
        Ok(saved)
    }
}

/// 模板 / QQ / 微信克隆目录判定：本地角色列表里要隐藏的目录。
/// 模板：`qqBot`、`qqGroup`、`wxBot`；克隆：`<模板>@<hash>`（兼容旧的 `@qq-` 形式）。
pub fn is_special_character_dir(name: &str) -> bool {
    name == "qqBot" || name == "qqGroup" || name == "wxBot"
        || name.starts_with("qqBot@") || name.starts_with("qqGroup@") || name.starts_with("wxBot@")
        || name.contains("@qq-")
}

/// 清理模型给的文件名：只取 basename、移除路径分隔与控制字符、限长 80 字符。
/// 保留扩展名，空的或非法名退回 `file-<i>.txt`。
pub fn sanitize_file_name(raw: &str, index: usize) -> String {
    let base = raw.replace('\\', "/");
    let base = base.rsplit('/').next().unwrap_or("").trim();
    if base.is_empty() || base == "." || base == ".." {
        return format!("file-{index}.txt");
    }
    let cleaned: String = base.chars()
        .map(|c| if c.is_control() || "/\\:*?\"<>|".contains(c) { '_' } else { c })
        .collect();
    let cleaned = cleaned.trim_matches('.').trim();
    if cleaned.is_empty() { return format!("file-{index}.txt"); }
    let (stem, ext) = match cleaned.rfind('.') {
        Some(p) if p > 0 => (&cleaned[..p], &cleaned[p..]),
        _ => (cleaned, ""),
    };
    let stem: String = stem.chars().take(64).collect();
    let ext: String = ext.chars().take(12).collect();
    format!("{stem}{ext}")
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;

    /// 验证角色档案的保存与读取往返一致。
    #[test]
    fn companion_roundtrip() {
        let dir = tempfile::tempdir().unwrap();
        let store = Store::new(dir.path().to_path_buf());
        let mut profile = CompanionProfile::default();
        profile.name = "小雪".to_string();
        profile.personality.insert("customNote".into(), json!("补充设定内容"));
        profile.personality.insert("affinity".into(), json!(45));
        store.save_companion(&profile).unwrap();
        let loaded = store.load_companion("小雪").unwrap();
        assert_eq!(loaded.name, "小雪");
        assert_eq!(loaded.personality["longDoc"], "补充设定内容");
        assert!(loaded.personality.get("customNote").is_none());
        assert!(loaded.personality.get("affinity").is_none());
        assert_eq!(store.list_characters().unwrap(), vec!["小雪"]);
    }

    // ---- 角色定位开关的幂等补齐 ----

    /// 验证 load_companion 幂等补 6 个默认键，不覆盖显式 false / ADVISOR / 未知键。
    #[test]
    fn load_companion_fills_persona_defaults_idempotently() {
        let dir = tempfile::tempdir().unwrap();
        let store = Store::new(dir.path().to_path_buf());
        let mut profile = CompanionProfile::default();
        profile.name = "小雪".to_string();
        profile.personality.insert("personaKind".into(), json!("ADVISOR"));
        profile.personality.insert("moodEnabled".into(), json!(false));
        profile.personality.insert("relationEnabled".into(), json!(false));
        profile.personality.insert("advisorScene".into(), json!("回 HR"));
        profile.personality.insert("futureKey".into(), json!("保留"));
        store.save_companion(&profile).unwrap();

        let first = store.load_companion("小雪").unwrap();
        let second = store.load_companion("小雪").unwrap();
        assert_eq!(first.personality, second.personality, "重复载入应幂等");
        assert_eq!(first.personality["personaKind"], json!("ADVISOR"));
        assert_eq!(first.personality["moodEnabled"], json!(false));
        assert_eq!(first.personality["relationEnabled"], json!(false));
        assert_eq!(first.personality["advisorScene"], json!("回 HR"));
        assert_eq!(first.personality["advisorTone"], json!(""));
        assert_eq!(first.personality["advisorProfile"], json!(""));
        assert_eq!(first.personality["futureKey"], json!("保留"));
        // 磁盘上的原档未被改写：补默认键只发生在载入返回的内存对象里
        let on_disk = std::fs::read_to_string(dir.path().join("characters").join("小雪").join("profile.json")).unwrap();
        assert!(!on_disk.contains("advisorTone"));
    }

    /// 验证老角色缺 personaKind 时自动选陪伴并锁定，而新建角色显式空串保留一次选择机会。
    #[test]
    fn load_companion_defaults_legacy_persona_kind_to_companion() {
        let dir = tempfile::tempdir().unwrap();
        let store = Store::new(dir.path().to_path_buf());
        let mut legacy = CompanionProfile::default();
        legacy.name = "老角色".into();
        store.save_companion(&legacy).unwrap();
        let loaded = store.load_companion("老角色").unwrap();
        assert_eq!(loaded.personality["personaKind"], json!("COMPANION"));
        assert_eq!(crate::persona::selected_kind_of(&loaded.personality),
            Some(crate::persona::PersonaKind::Companion));

        let mut fresh = CompanionProfile::default();
        fresh.name = "新角色".into();
        fresh.personality.insert("personaKind".into(), json!(""));
        store.save_companion(&fresh).unwrap();
        let loaded = store.load_companion("新角色").unwrap();
        assert_eq!(loaded.personality["personaKind"], json!(""));
        assert_eq!(crate::persona::selected_kind_of(&loaded.personality), None);
    }

    /// 验证会话数据的保存与读取往返一致。
    #[test]
    fn session_roundtrip() {
        let dir = tempfile::tempdir().unwrap();
        let store = Store::new(dir.path().to_path_buf());
        let mut session = ChatSession::default();
        session.summary = "核心信息点：喜欢猫".to_string();
        session.summary_cursor = 8;
        store.save_session("小雪", &session).unwrap();
        let loaded = store.load_session("小雪").unwrap();
        assert_eq!(loaded.summary, "核心信息点：喜欢猫");
        assert_eq!(loaded.summary_cursor, 8);
    }

    /// 验证图片被保存到角色目录且围栏被剥除。
    #[test]
    fn saves_images_to_char_dir() {
        let dir = tempfile::tempdir().unwrap();
        let store = Store::new(dir.path().to_path_buf());
        let images = vec![ReplyImage { kind: "svg".into(), content: "```svg\n<svg viewBox='0 0 10 10'/>\n```".into() }];
        let paths = store.save_images("小雪", &images).unwrap();
        assert_eq!(paths.len(), 1);
        assert!(paths[0].extension().unwrap() == "svg");
        let content = std::fs::read_to_string(&paths[0]).unwrap();
        assert!(content.starts_with("<svg"));
    }

    /// 旧 settings.json 没有 reduce_care_frequency 字段时默认开启（true），不能悄悄变成关闭。
    #[test]
    fn settings_default_reduce_care_frequency_to_true() {
        let dir = tempfile::tempdir().unwrap();
        let store = Store::new(dir.path().to_path_buf());
        std::fs::write(dir.path().join("settings.json"), r#"{"mood_enabled":true}"#).unwrap();
        let loaded = store.load_settings().unwrap();
        assert!(loaded.reduce_care_frequency);

        std::fs::write(dir.path().join("settings.json"), r#"{"reduce_care_frequency":false}"#).unwrap();
        let loaded = store.load_settings().unwrap();
        assert!(!loaded.reduce_care_frequency);
    }
}
