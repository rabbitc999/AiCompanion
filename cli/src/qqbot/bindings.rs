//! QQ peer 绑定表与群设置（持久化到 `data_dir/qq_bindings.json`）。
//!
//! `peerKey = qqbot:${appId}:${scope}:${peerId}` → 实例目录 id + 别名 + 模板。
//! 原始 openid 只存在这里，不进 prompt / 不进实例 meta。

use anyhow::{anyhow, Result};
use serde::{Deserialize, Serialize};
use serde_json::{json, Value};
use std::collections::HashMap;
use std::path::PathBuf;
use std::sync::{Arc, RwLock};

/// 一个 peer 的绑定。
#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct Binding {
    pub instance_id: String,
    pub template_character: String,
    #[serde(default)]
    pub alias: Option<String>,
    #[serde(default = "default_true")]
    pub enabled: bool,
    #[serde(default)]
    pub created_at: String,
}

fn default_true() -> bool { true }

/// 单个群的行为设置。
#[derive(Debug, Clone, Serialize, Deserialize, Default)]
pub struct GroupSettings {
    /// 机器人在本群静默（仍记录群历史，不回复）。
    #[serde(default)]
    pub muted: bool,
    /// 群规（/rule 写入，注入群提示词）。
    #[serde(default)]
    pub rules: String,
}

#[derive(Debug, Clone, Serialize, Deserialize, Default)]
struct BindingsFile {
    #[serde(default)]
    bindings: HashMap<String, Binding>,
    #[serde(default)]
    groups: HashMap<String, GroupSettings>,
}

/// 绑定表内存 + 文件持久化。
pub struct Bindings {
    path: PathBuf,
    inner: RwLock<BindingsFile>,
}

impl Bindings {
    /// 读取（文件不存在则空表），出错时也用空表兜底并打印告警。
    pub fn load(path: impl Into<PathBuf>) -> Arc<Self> {
        let path = path.into();
        let file = std::fs::read_to_string(&path).ok()
            .and_then(|t| match serde_json::from_str::<BindingsFile>(&t) {
                Ok(f) => Some(f),
                Err(e) => { eprintln!("[qq] 解析绑定文件失败，按空表处理：{e}"); None }
            })
            .unwrap_or_default();
        Arc::new(Self { path, inner: RwLock::new(file) })
    }

    fn persist(&self) {
        let file = match self.inner.read() { Ok(g) => g.clone(), Err(_) => return };
        let Ok(text) = serde_json::to_string_pretty(&file) else { return };
        if let Some(parent) = self.path.parent() { let _ = std::fs::create_dir_all(parent); }
        let tmp = self.path.with_extension("json.tmp");
        if std::fs::write(&tmp, text).is_ok() {
            let _ = std::fs::rename(&tmp, &self.path);
        }
    }

    /// 构造 peerKey。
    pub fn peer_key(app_id: &str, scope: &str, peer_id: &str) -> String {
        format!("qqbot:{app_id}:{scope}:{peer_id}")
    }

    /// 查找绑定。
    pub fn get(&self, peer_key: &str) -> Option<Binding> {
        self.inner.read().ok().and_then(|g| g.bindings.get(peer_key).cloned())
    }

    /// 写入 / 更新绑定。
    pub fn insert(&self, peer_key: &str, binding: Binding) {
        if let Ok(mut g) = self.inner.write() {
            g.bindings.insert(peer_key.to_string(), binding);
        }
        self.persist();
    }

    /// 给 API 的列表（openid 脱敏），按 peer_key 排序。
    pub fn list_json(&self) -> Vec<Value> {
        let Ok(g) = self.inner.read() else { return Vec::new() };
        let mut out: Vec<Value> = g.bindings.iter().map(|(k, b)| {
            let parts: Vec<&str> = k.splitn(4, ':').collect();
            let scope = parts.get(2).copied().unwrap_or("");
            let peer = parts.get(3).copied().unwrap_or("");
            let masked = if peer.chars().count() > 10 {
                let chars: Vec<char> = peer.chars().collect();
                let head: String = chars[..4].iter().collect();
                let tail: String = chars[chars.len() - 4..].iter().collect();
                format!("{head}…{tail}")
            } else { "…".into() };
            json!({
                "peer_key": k,
                "scope": scope,
                "openid_masked": masked,
                "instance_id": b.instance_id,
                "template_character": b.template_character,
                "alias": b.alias,
                "enabled": b.enabled,
                "created_at": b.created_at,
            })
        }).collect();
        out.sort_by(|a, b| a["peer_key"].as_str().cmp(&b["peer_key"].as_str()));
        out
    }

    /// PATCH 绑定：`alias`（字符串或 null）、`enabled`（bool）、`template_character`（仅影响后续说明，
    /// 不移动已有实例目录）。返回更新后的 JSON。
    pub fn update(&self, peer_key: &str, patch: &Value) -> Result<Value> {
        {
            let mut g = self.inner.write().map_err(|_| anyhow!("绑定表锁失败"))?;
            let b = g.bindings.get_mut(peer_key).ok_or_else(|| anyhow!("未找到绑定：{peer_key}"))?;
            if let Some(v) = patch.get("alias") {
                b.alias = v.as_str().map(|s| s.trim().to_string()).filter(|s| !s.is_empty());
            }
            if let Some(v) = patch.get("enabled").and_then(|v| v.as_bool()) {
                b.enabled = v;
            }
            if let Some(v) = patch.get("template_character").and_then(|v| v.as_str()) {
                if v == "qqBot" || v == "qqGroup" {
                    b.template_character = v.to_string();
                } else {
                    return Err(anyhow!("template_character 只能是 qqBot 或 qqGroup"));
                }
            }
        }
        self.persist();
        Ok(self.list_json().into_iter().find(|b| b["peer_key"] == peer_key).unwrap_or(Value::Null))
    }

    /// 群设置（默认未静默、无群规）。
    pub fn group(&self, group_id: &str) -> GroupSettings {
        self.inner.read().ok().and_then(|g| g.groups.get(group_id).cloned()).unwrap_or_default()
    }

    /// 改群静默状态。
    pub fn set_group_muted(&self, group_id: &str, muted: bool) {
        if let Ok(mut g) = self.inner.write() {
            g.groups.entry(group_id.to_string()).or_default().muted = muted;
        }
        self.persist();
    }

    /// 改群规。
    pub fn set_group_rules(&self, group_id: &str, rules: &str) {
        if let Ok(mut g) = self.inner.write() {
            g.groups.entry(group_id.to_string()).or_default().rules = rules.to_string();
        }
        self.persist();
    }

    /// 移除绑定（删实例时顺带清理）。
    pub fn remove(&self, peer_key: &str) {
        if let Ok(mut g) = self.inner.write() { g.bindings.remove(peer_key); }
        self.persist();
    }

    /// 机器人被移出群（GROUP_DEL_ROBOT）：把该群对应绑定标为停用，返回影响的条数。
    pub fn disable_group(&self, group_id: &str) -> usize {
        let suffix = format!(":group:{group_id}");
        let mut n = 0;
        if let Ok(mut g) = self.inner.write() {
            for (k, b) in g.bindings.iter_mut() {
                if k.ends_with(&suffix) && b.enabled {
                    b.enabled = false;
                    n += 1;
                }
            }
        }
        if n > 0 { self.persist(); }
        n
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn disable_group_only_touches_that_group() {
        let dir = tempfile::tempdir().unwrap();
        let b = Bindings::load(dir.path().join("b.json"));
        let k1 = Bindings::peer_key("app", "group", "G1");
        let k2 = Bindings::peer_key("app", "group", "G2");
        let k3 = Bindings::peer_key("app", "c2c", "U1");
        for k in [&k1, &k2, &k3] {
            b.insert(k, Binding { instance_id: "i".into(), template_character: "qqGroup".into(), alias: None, enabled: true, created_at: "t".into() });
        }
        assert_eq!(b.disable_group("G1"), 1);
        assert!(!b.get(&k1).unwrap().enabled);
        assert!(b.get(&k2).unwrap().enabled);
        assert!(b.get(&k3).unwrap().enabled);
        assert_eq!(b.disable_group("G1"), 0, "已停用的不重复计数");
    }

    #[test]
    fn binding_roundtrip_masks_openid_and_persists() {
        let dir = tempfile::tempdir().unwrap();
        let path = dir.path().join("qq_bindings.json");
        let b = Bindings::load(&path);
        let key = Bindings::peer_key("app1", "c2c", "OPENID-1234567890");
        assert!(key.starts_with("qqbot:app1:c2c:"));
        b.insert(&key, Binding {
            instance_id: "qqBot@abc12345".into(), template_character: "qqBot".into(),
            alias: None, enabled: true, created_at: "t".into(),
        });
        let list = b.list_json();
        assert_eq!(list.len(), 1);
        assert_eq!(list[0]["openid_masked"], "OPEN…7890");
        // 重新加载后仍在
        let b2 = Bindings::load(&path);
        assert!(b2.get(&key).is_some());
        // 更新别名 / 停用
        b2.update(&key, &serde_json::json!({"alias":"小明","enabled":false})).unwrap();
        let list = b2.list_json();
        assert_eq!(list[0]["alias"], "小明");
        assert_eq!(list[0]["enabled"], false);
        assert!(b2.update(&key, &serde_json::json!({"template_character":"bad"})).is_err());
    }
}
