//! 持久化：角色档案、会话、情绪事件、关系历史、摘要游标、图片文件。
//!
//! 手机端用 Room，CLI 用「一个角色一个目录」的 JSON 文件：
//! ```text
//! <data_dir>/
//!   characters/
//!     <角色名>/
//!       profile.json           # name + personality.json（与手机端 CompanionEntity 同 schema）
//!       session.json           # 消息 + summary + summary_cursor
//!       mood_events.json       # append-only 情绪事件
//!       relation_history.json  # 好感度变化曲线
//!       images/                # svg/html 图片（按消息落盘）
//!   settings.json              # 全局：昵称/性别/锁定/开关/自定义标签目录
//! ```
//!
//! 用 JSON 而非二进制，方便人肉查看 / git 管理，也方便和手机端备份互相对照。

use crate::reply::ReplyImage;
use anyhow::{Context, Result};
use serde::{Deserialize, Serialize};
use serde_json::{Map, Value};
use std::path::{Path, PathBuf};

// ---------- 角色档案 ----------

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

impl Default for CompanionProfile {
    fn default() -> Self {
        Self {
            name: String::new(), personality: Map::new(), ai_override_enabled: false,
            ai_temperature: -1.0, created_at: chrono::Local::now().to_rfc3339(),
        }
    }
}

// ---------- 会话 ----------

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

impl Default for ChatSession {
    fn default() -> Self {
        Self { version: 1, model: String::new(), messages: Vec::new(), summary: String::new(), summary_cursor: 0, created_at: chrono::Local::now().to_rfc3339() }
    }
}

// ---------- 全局设置 ----------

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
    pub silence_enabled: bool,
    pub summary_enabled: bool,
    pub voice_enabled: bool,
    pub user_location: String,
    pub weather_context: String,
    /// 自定义标签目录
    pub custom_traits: Vec<crate::companion::CustomTraitDef>,
}

impl Default for GlobalSettings {
    fn default() -> Self {
        Self {
            user_nickname: String::new(), user_gender: String::new(), relation_locked: false,
            allow_kind_change: true, mood_enabled: true, silence_enabled: false,
            summary_enabled: true, voice_enabled: false, user_location: String::new(),
            weather_context: String::new(), custom_traits: Vec::new(),
        }
    }
}

// ---------- 关系历史点 ----------

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct RelationPoint {
    pub at: i64,
    pub value: i32,
    pub delta: i32,
    #[serde(default)]
    pub note: String,
}

// ---------- Store ----------

pub struct Store {
    root: PathBuf,
}

impl Store {
    pub fn new(root: PathBuf) -> Self { Self { root } }

    fn chars(&self, name: &str) -> String {
        name.chars().map(|c| if c.is_alphanumeric() || "-_".contains(c) { c } else { '_' }).collect()
    }

    pub fn characters_dir(&self) -> PathBuf { self.root.join("characters") }
    pub fn char_dir(&self, name: &str) -> PathBuf { self.characters_dir().join(self.chars(name)) }
    pub fn image_dir(&self, name: &str) -> PathBuf { self.char_dir(name).join("images") }
    fn images_dir(&self, name: &str) -> PathBuf { self.image_dir(name) }

    fn read_json<T: for<'de> Deserialize<'de> + Default>(path: &Path) -> Result<T> {
        if !path.exists() { return Ok(T::default()); }
        let text = std::fs::read_to_string(path).with_context(|| format!("读取失败：{}", path.display()))?;
        serde_json::from_str(&text).with_context(|| format!("解析失败：{}", path.display()))
    }

    fn write_json<T: Serialize>(path: &Path, value: &T) -> Result<()> {
        if let Some(parent) = path.parent() { std::fs::create_dir_all(parent)?; }
        let text = serde_json::to_string_pretty(value)?;
        std::fs::write(path, text).with_context(|| format!("写入失败：{}", path.display()))
    }

    // --- 角色 ---
    pub fn list_characters(&self) -> Result<Vec<String>> {
        let dir = self.characters_dir();
        if !dir.exists() { return Ok(Vec::new()); }
        let mut names = Vec::new();
        for entry in std::fs::read_dir(&dir)? {
            let entry = entry?;
            if !entry.path().is_dir() { continue; }
            let profile_path = entry.path().join("profile.json");
            if !profile_path.exists() { continue; }
            let profile: CompanionProfile = Self::read_json(&profile_path)?;
            if !profile.name.is_empty() { names.push(profile.name); }
        }
        names.sort();
        Ok(names)
    }

    pub fn load_companion(&self, name: &str) -> Result<CompanionProfile> {
        let path = self.char_dir(name).join("profile.json");
        let profile: CompanionProfile = Self::read_json(&path)?;
        if profile.name.is_empty() {
            anyhow::bail!("角色「{name}」不存在，请先用 /new 创建");
        }
        Ok(profile)
    }

    pub fn save_companion(&self, profile: &CompanionProfile) -> Result<()> {
        Self::write_json(&self.char_dir(&profile.name).join("profile.json"), profile)
    }

    pub fn delete_character(&self, name: &str) -> Result<()> {
        let dir = self.char_dir(name);
        if dir.exists() { std::fs::remove_dir_all(&dir)?; }
        Ok(())
    }

    // --- 会话 ---
    pub fn load_session(&self, name: &str) -> Result<ChatSession> {
        Self::read_json(&self.char_dir(name).join("session.json"))
    }
    pub fn save_session(&self, name: &str, session: &ChatSession) -> Result<()> {
        Self::write_json(&self.char_dir(name).join("session.json"), session)
    }

    // --- 情绪事件 ---
    pub fn load_mood_events(&self, name: &str) -> Result<Vec<crate::mood::MoodEvent>> {
        Self::read_json(&self.char_dir(name).join("mood_events.json"))
    }
    pub fn save_mood_events(&self, name: &str, events: &[crate::mood::MoodEvent]) -> Result<()> {
        Self::write_json(&self.char_dir(name).join("mood_events.json"), &events.to_vec())
    }

    // --- 关系历史 ---
    pub fn load_relation_history(&self, name: &str) -> Result<Vec<RelationPoint>> {
        Self::read_json(&self.char_dir(name).join("relation_history.json"))
    }
    pub fn append_relation_point(&self, name: &str, point: RelationPoint) -> Result<()> {
        let mut history = self.load_relation_history(name)?;
        history.push(point);
        Self::write_json(&self.char_dir(name).join("relation_history.json"), &history)
    }

    // --- 全局设置 ---
    pub fn load_settings(&self) -> Result<GlobalSettings> {
        Self::read_json(&self.root.join("settings.json"))
    }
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
}

#[cfg(test)]
mod tests {
    use super::*;
    use serde_json::json;

    #[test]
    fn companion_roundtrip() {
        let dir = tempfile::tempdir().unwrap();
        let store = Store::new(dir.path().to_path_buf());
        let mut profile = CompanionProfile::default();
        profile.name = "小雪".to_string();
        profile.personality.insert("affinity".into(), json!(45));
        store.save_companion(&profile).unwrap();
        let loaded = store.load_companion("小雪").unwrap();
        assert_eq!(loaded.name, "小雪");
        assert_eq!(loaded.personality["affinity"], 45);
        assert_eq!(store.list_characters().unwrap(), vec!["小雪"]);
    }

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
}
