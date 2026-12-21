//! 单聊对话引擎：手机端完整单聊链路的 CLI 等价。
//!
//! 一次 turn 串起：
//! ```text
//! 用户输入
//!   → 组装 DSH 上下文（稳定 system + 完整轮历史 + 动态快照 + 时间块 + 当前）
//!   → 工具循环（OpenAI function calling + 手机端 JSON tool_calls，都桥接到 Lua 插件）
//!   → 解析 JSON 回复（text / silent / image / file / relation / mood）
//!   → afterReply 演化：情绪落表 → 沉默判定 → 关系演化 → 滚动摘要 → 图片落盘
//!   → 写会话历史并保存
//! ```
//!
//! 工具轮不落库、不上屏（和手机端一致）；只有最后一轮正常回复交给 after_reply。

use crate::ai::{AiClient, Message, Reply, Role};
use crate::assembler::{self, PromptInput};
use crate::companion;
use crate::context::{self, AssembleInput};
use crate::mood;
use crate::plugin::PluginManager;
use crate::reply::{self, ChatReply, ReplyImage};
use crate::storage::{ChatSession, CompanionProfile, GlobalSettings, RelationPoint, Store};
use crate::summary;
use anyhow::Result;

/// 单轮内最多允许的工具调用轮数，防止工具互相触发导致死循环。
pub const MAX_TOOL_ROUNDS: usize = 8;

/// 一次 turn 的结果，包含给 UI 展示所需的信息。
#[derive(Debug, Default)]
pub struct TurnOutcome {
    pub text: String,
    pub bubbles: Vec<String>,
    pub silent: bool,
    pub tool_rounds: usize,
    /// 本轮实际调用过的插件工具名，按首次出现顺序去重（给 UI 显示灰色工具提示）。
    pub tool_names: Vec<String>,
    pub relation_note: String,
    pub mood_label: String,
    pub summary_updated: bool,
    pub image_paths: Vec<std::path::PathBuf>,
}

/// 落库时给消息带上毫秒时间戳，UI 才能按 5 分钟分组显示时间分隔条；
/// `at` 是额外字段，`Message` 反序列化时会忽略，不影响手机端同 schema 的其它字段。
fn stored_message(message: Message, at: i64) -> Result<serde_json::Value> {
    let mut value = serde_json::to_value(message)?;
    value["at"] = serde_json::json!(at);
    Ok(value)
}

/// 把插件的 direct_reply 转成普通回复结构，后面的落盘 / 图片保存 / 摘要链路原样复用。
/// 参数 `d` 为插件直接回复；返回等价的 ChatReply。
fn direct_chat_reply(d: crate::plugin::DirectReply) -> ChatReply {
    ChatReply {
        text: d.text,
        images: d.svg.map(|svg| vec![ReplyImage { kind: "svg".into(), content: svg }])
            .unwrap_or_default(),
        ..Default::default()
    }
}

/// 单聊引擎。持有角色档案、会话、全局设置，一次一个角色（对应手机端单聊只有一个会话）。
pub struct CompanionEngine<'a> {
    pub ai: &'a AiClient,
    pub plugins: &'a PluginManager,
    pub store: &'a Store,
    pub companion: CompanionProfile,
    pub session: ChatSession,
    pub settings: crate::storage::GlobalSettings,
}

impl<'a> CompanionEngine<'a> {
    /// 构造引擎。每轮从 store 读会话，避免跨角色污染。
    /// `ai`/`plugins`/`store` 为共享依赖，`settings` 全局设置，`companion` 为当前角色档案。
    pub fn new(
        ai: &'a AiClient,
        plugins: &'a PluginManager,
        store: &'a Store,
        settings: &GlobalSettings,
        companion: CompanionProfile,
    ) -> Self {
        let session = store.load_session(&companion.name).unwrap_or_default();
        Self { ai, plugins, store, companion, session, settings: settings.clone() }
    }

    /// 执行一轮用户输入（完整单聊链路）。
    /// 执行一轮用户输入（完整单聊链路）：组装上下文 → 工具循环 → 解析 → afterReply → 落库。
    /// `user_input` 为用户输入，`on_delta` 为流式文本回调；返回本轮展示所需的结果。
    pub async fn turn<F>(&mut self, user_input: &str, mut on_delta: F) -> Result<TurnOutcome>
    where
        F: FnMut(&str),
    {
        let now = chrono::Local::now().timestamp_millis();
        let name = self.companion.name.clone();
        // 会话隔离存储按角色分区；出站改写只影响发给模型的内容，原文仍进 DB / 气泡。
        self.plugins.set_conversation_id(&name);
        let outbound = self.plugins.on_outbound(user_input, &name);
        let (personality, mut relation, mood_profile) = assembler::parse_all(&self.companion.personality);

        // ---- 1. 情绪：读取当前状态（惰性衰减），评价用户输入伤害/道歉 ----
        let mut events = self.store.load_mood_events(&name)?;
        let mood_state = mood::state_at(&events, &mood_profile, now);

        // ---- 2. 组装稳定区 + 动态区 ----
        let tool_catalog = self.plugins.catalog_text();
        let prompt_input = PromptInput {
            name: &name,
            personality: &personality,
            relation: &relation,
            custom_traits: &self.settings.custom_traits,
            tool_catalog: tool_catalog.clone(),
            relation_locked: self.settings.relation_locked,
            user_nickname: self.settings.user_nickname.clone(),
            user_location: self.settings.user_location.clone(),
            weather_context: self.settings.weather_context.clone(),
            history_summary: self.session.summary.clone(),
            mood_state: Some(&mood_state),
            mood_profile: Some(&mood_profile),
            mood_enabled: self.settings.mood_enabled,
            voice_enabled: self.settings.voice_enabled,
        };
        let system = assembler::stable_system(&prompt_input);
        let volatile = assembler::volatile_context(&prompt_input);

        // 插件 on_prompt 注入（只进动态快照，不进稳定 system）
        let ctx = serde_json::json!({
            "input": outbound.clone(),
            "text": outbound,
            "conversation_id": name,
            "model": self.ai.model(),
            "messages": self.session.messages.len(),
            "companion": name,
            "affinity": relation.affinity,
        });
        let plugin_context = self.plugins.collect_prompt(&ctx);

        let history: Vec<Message> = self.session.messages.iter()
            .filter_map(|v| serde_json::from_value::<Message>(v.clone()).ok())
            .collect();
        let plan = context::assemble(&AssembleInput {
            system,
            volatile,
            plugin_context,
            user_nickname: String::new(), // 已进 volatile_single
            history: &history,
            current: &outbound,
            max_turns: crate::context::MAX_TURNS,
            max_context_chars: crate::context::MAX_CONTEXT_CHARS,
        });
        let mut working = plan.messages;

        // ---- 3. 工具循环 ----
        let tools = self.plugins.tool_defs();
        let mut outcome = TurnOutcome::default();
        let mut raw_reply = String::new();
        // 工具返回的 direct_reply 直接上屏，不再让模型二次生成（猜拳实测二次生成常吐空白）。
        let mut direct: Option<ChatReply> = None;
        'tool_loop: for round in 0..=MAX_TOOL_ROUNDS {
            let reply: Reply = if round == MAX_TOOL_ROUNDS {
                self.ai.chat(&working, &[], &mut on_delta).await?
            } else {
                self.ai.chat(&working, &tools, &mut on_delta).await?
            };
            raw_reply = reply.text.clone();

            // 3a. OpenAI function calling 工具（CLI 插件主路径）
            if !reply.tool_calls.is_empty() && round < MAX_TOOL_ROUNDS {
                working.push(Message {
                    role: Role::Assistant,
                    content: if reply.text.is_empty() { None } else { Some(reply.text.clone()) },
                    tool_calls: Some(reply.tool_calls.clone()),
                    tool_call_id: None,
                    name: None,
                });
                outcome.tool_rounds += 1;
                for call in &reply.tool_calls {
                    if !outcome.tool_names.contains(&call.function.name) {
                        outcome.tool_names.push(call.function.name.clone());
                    }
                    let tool_reply = self.plugins.call_tool(&call.function.name, &call.function.arguments);
                    if let Some(d) = crate::plugin::direct_reply(&tool_reply.content) {
                        direct = Some(direct_chat_reply(d));
                        break 'tool_loop;
                    }
                    working.push(Message::tool(&call.id, &tool_reply.content));
                    if !tool_reply.ok {
                        eprintln!("[tool:{}] 调用返回失败，已把错误交给模型", call.function.name);
                    }
                }
                continue;
            }

            // 3b. 手机端 JSON 协议 tool_calls（提示词一致时模型可能走这条）
            let parsed_probe = reply::parse(&raw_reply);
            if !parsed_probe.tool_calls.is_empty() && round < MAX_TOOL_ROUNDS {
                working.push(Message::assistant(&raw_reply));
                outcome.tool_rounds += 1;
                for intent in &parsed_probe.tool_calls {
                    if intent.is_invoke() {
                        if !outcome.tool_names.contains(&intent.name) {
                            outcome.tool_names.push(intent.name.clone());
                        }
                        let tool_reply = self.plugins.call_tool(&intent.name, &intent.arguments);
                        if let Some(d) = crate::plugin::direct_reply(&tool_reply.content) {
                            direct = Some(direct_chat_reply(d));
                            break 'tool_loop;
                        }
                        working.push(Message::user(&format!(
                            "<system-reminder>\n工具「{}」执行结果：{}\n</system-reminder>",
                            intent.name, tool_reply.content
                        )));
                    } else if intent.is_load_skill() {
                        working.push(Message::user(&format!(
                            "<system-reminder>\n工具「{}」的用法说明已加载，请按协议给出参数。\n</system-reminder>",
                            intent.name
                        )));
                    }
                }
                continue;
            }
            break;
        }

        // ---- 4. 解析最终回复 ----
        let reply = direct.unwrap_or_else(|| reply::parse(&raw_reply));
        if reply.silent {
            outcome.silent = true;
            self.persist(&name)?;
            return Ok(outcome);
        }
        outcome.text = reply.text.clone();
        outcome.bubbles = reply::bubbles(&reply.text, 6);

        // ---- 5. 图片落盘到对应聊天的 images 目录 ----
        let saved_images = self.store.save_images(&name, &reply.images)?;
        outcome.image_paths = saved_images.clone();
        let mut display_parts = outcome.bubbles.clone();
        if !saved_images.is_empty() {
            let placeholders: Vec<String> = saved_images.iter()
                .map(|p| format!("[图片: {}]", p.file_name().unwrap_or_default().to_string_lossy()))
                .collect();
            if display_parts.is_empty() {
                display_parts.push(placeholders.join("\n"));
            } else {
                display_parts[0].push_str(&format!("\n{}", placeholders.join("\n")));
            }
        }

        // ---- 6. afterReply：情绪 → 沉默 → 关系 → 摘要 ----
        let mut mood_outcome = MoodOutcome::default();
        if self.settings.mood_enabled {
            // 客户端评价兜底优先，命中则跳过模型 directive 避免双计
            let appraised = mood::appraise_input(&mood_state, user_input, &mood_profile, now);
            let event = appraised.or_else(|| {
                reply.mood.as_ref().and_then(|d| mood::apply_directive(&mood_state, d, &mood_profile, now, &events))
            });
            if let Some(e) = event {
                events.push(e.clone());
                let after = mood::state_at(&events, &mood_profile, now);
                mood_outcome.label = mood::mood_label(after.v, after.a, after.tension).to_string();
                // 沉默判定
                if let Some(d) = reply.mood.as_ref() {
                    if mood::should_start_silence(&after, d, &mood_profile, &events, now, self.settings.silence_enabled) {
                        events.push(mood::start_silence(&after, now, mood::silence_severity(&after)));
                        mood_outcome.silent_started = true;
                    }
                }
            }
        }
        outcome.mood_label = mood_outcome.label.clone();
        self.store.save_mood_events(&name, &events)?;

        // 关系演化
        if !self.settings.relation_locked {
            // 升格要有用户近期表态：必须包含当前这句（手机端在写入当前消息后才读近期文本）。
            // 否则「我们在一起吧」这类当场表态会因为不在历史里而被判为无表态、拒绝升格。
            let mut recent_user_texts: Vec<String> = history.iter()
                .filter(|m| m.role == Role::User)
                .rev()
                .take(7)
                .map(|m| m.text().to_string())
                .collect();
            recent_user_texts.insert(0, user_input.to_string());
            recent_user_texts.retain(|t| !t.starts_with("[[SILENCE]]"));
            let (updated, note) = relation.apply_relation(
                reply.relation.as_ref(),
                self.settings.relation_locked,
                self.settings.allow_kind_change,
                &recent_user_texts,
            );
            if updated.affinity != relation.affinity || updated.kind != relation.kind || updated.stability != relation.stability {
                let delta = updated.affinity - relation.affinity;
                if delta != 0 {
                    self.store.append_relation_point(&name, RelationPoint {
                        at: now, value: updated.affinity, delta, note: note.clone(),
                    })?;
                }
                companion::write_relation(&mut self.companion.personality, &updated);
                relation = updated;
                outcome.relation_note = note;
            }
        }

        // ---- 7. 落库：用户输入 + 助手回复（成功才落，失败输入不进历史）----
        self.session.messages.push(stored_message(Message::user(user_input), now)?);
        if mood_outcome.silent_started {
            // 沉默轮落已读占位，不显示气泡（手机端 [[SILENCE]]，不进模型上下文）
            self.session.messages.push(stored_message(Message::assistant(mood::SILENCE_MARKER), now)?);
            outcome.silent = true;
            outcome.bubbles.clear();
        } else {
            for part in &display_parts {
                self.session.messages.push(stored_message(Message::assistant(part), now)?);
            }
        }

        // 滚动摘要：基于已落库的完整历史判断（手机端 rollIfDue 在 persistReply 之后）
        let mut summary_updated = false;
        if self.settings.summary_enabled && !mood_outcome.silent_started {
            let user_count = self.session.messages.iter()
                .filter(|v| v.get("role").and_then(|r| r.as_str()) == Some("user")).count();
            if summary::should_roll(user_count, self.session.summary_cursor, summary::RECOMMENDED_STEP) {
                let cutoff = user_count.saturating_sub(crate::context::MAX_TURNS);
                let msgs: Vec<Message> = self.session.messages.iter()
                    .filter_map(|v| serde_json::from_value::<Message>(v.clone()).ok()).collect();
                let to_summarize = summary::slice_turns(&msgs, self.session.summary_cursor, cutoff);
                let transcript = summary::transcript(&to_summarize);
                if !transcript.is_empty() {
                    let recent = summary::recent_transcript(&msgs, crate::context::MAX_TURNS);
                    let summary_messages = summary::build_roll_messages(&self.session.summary, &transcript, &recent);
                    match self.ai.complete(&summary_messages, summary::SUMMARY_LIMIT as u32 * 2).await {
                        Ok(raw) => {
                            let new_summary = summary::sanitize(&raw);
                            if !new_summary.is_empty() {
                                self.session.summary = new_summary;
                                self.session.summary_cursor = cutoff;
                                summary_updated = true;
                            }
                        }
                        Err(e) => eprintln!("[summary] 滚动失败，下次再试：{e}"),
                    }
                }
            }
        }
        outcome.summary_updated = summary_updated;
        self.persist(&name)?;
        self.plugins.notify_message(&serde_json::json!({
            "input": user_input, "output": &reply.text,
            "tool_rounds": outcome.tool_rounds, "companion": &name,
            "affinity": relation.affinity,
        }));
        Ok(outcome)
    }

    /// 把角色档案与会话一起写回存储。
    fn persist(&self, name: &str) -> Result<()> {
        self.store.save_companion(&self.companion)?;
        self.store.save_session(name, &self.session)
    }
}

/// 本轮情绪演化的结果：情绪标签与是否触发沉默。
#[derive(Debug, Default)]
struct MoodOutcome {
    label: String,
    silent_started: bool,
}

#[cfg(test)]
mod tests {
    use super::*;

    /// 验证 TurnOutcome 的默认值符合预期。
    #[test]
    fn outcome_defaults() {
        let o = TurnOutcome::default();
        assert!(o.bubbles.is_empty());
        assert!(!o.silent);
    }
}
