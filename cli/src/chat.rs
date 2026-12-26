//! 单聊对话引擎：手机端完整单聊链路的 CLI 等价。
//!
//! 一次 turn 串起：
//! ```text
//! 用户输入
//!   → 组装 DSH 上下文（稳定 system + 完整轮历史 + 动态快照 + 时间块 + 当前）
//!   → 工具循环（OpenAI function calling + 手机端 JSON tool_calls，都桥接到 Lua 插件）
//!   → 解析 JSON 回复（text / image / file / relation / mood）
//!   → afterReply 演化：情绪落表 → 沉默判定 → 关系演化 → 滚动摘要 → 图片落盘
//!   → 写会话历史并保存
//! ```
//!
//! 工具轮不落库、不上屏（和手机端一致）；只有最后一轮正常回复交给 after_reply。

use crate::ai::{AiClient, Message, Reply, Role};
use crate::assembler::{self, PromptInput};
use crate::cancel::{CancelToken, CancelledError};
use crate::companion;
use crate::context::{self, AssembleInput};
use crate::mood;
use crate::persona::{self, PersonaSettings};
use crate::plugin::PluginManager;
use crate::reply::{self, ChatReply, ReplyFile, ReplyImage};
use crate::storage::{ChatSession, CompanionProfile, GlobalSettings, Store};
use crate::summary;
use anyhow::Result;
use std::sync::Arc;

/// 单轮内最多允许的工具调用轮数，防止工具互相触发导致死循环。
pub const MAX_TOOL_ROUNDS: usize = 8;

/// 流式回调里的轮次分隔信号：工具循环每进入一轮新的模型请求前回调一次，
/// 调用方据此清空原始流缓冲重新提取正文预览（否则上一轮的工具 JSON 会混进下一轮）。
pub const STREAM_ROUND_RESET: &str = "\u{1}__round_reset__";

/// 一次 turn 的结果，包含给 UI / QQ / 本地 API 展示所需的信息。
#[derive(Debug, Default, Clone, serde::Serialize)]
pub struct TurnOutcome {
    pub text: String,
    pub bubbles: Vec<String>,
    pub tool_rounds: usize,
    /// 本轮实际调用过的插件工具名，按首次出现顺序去重（给 UI 显示灰色工具提示）。
    pub tool_names: Vec<String>,
    pub relation_note: String,
    pub mood_label: String,
    pub summary_updated: bool,
    pub image_paths: Vec<std::path::PathBuf>,
    /// 模型产出的文档文件（file[]）与 image[type=html] 落盘后的路径。
    pub file_paths: Vec<std::path::PathBuf>,
    /// 思维链原文（可存 JSON，绝不进入聊天气泡与聊天展示）。
    pub reasoning: String,
}

/// 一轮对话的输入：用户打的字 + 当前轮文件正文 + 当前轮图片（data URL）+ 落库展示文本。
///
/// 与手机端 `DshContext.assemble(current, currentImages, currentFiles)` 对齐：
/// - 文件正文只追加到**当前轮** user 消息末尾，不进历史；
/// - 图片只挂到当前轮 user 消息（多模态 `image_url`），历史里只留 `[图片]` 占位；
/// - 落库正文用 `stored_text`（含 `[图片]` / `[文件: 名]` 占位），并把落盘图片路径写进消息的
///   `attachments` 字段（本地消息记录能看到用户发来的图）。
#[derive(Debug, Clone, Default)]
pub struct TurnInput {
    /// 用户打的字（模型正文主体；也用于情绪/关系评价、on_outbound、插件）。
    pub text: String,
    /// 当前轮文件正文块（`【文件: 名】\n正文\n【文件到此结束】`），只进当前轮，不落库。
    pub file_text: String,
    /// 当前轮图片 data URL（`data:image/...;base64,...`），只进当前轮，不落库。
    pub images: Vec<String>,
    /// 用户发来的图片落盘路径：写进该条用户消息的 `attachments`，供历史/本地 GUI 展示。
    pub image_paths: Vec<String>,
    /// 落库与历史展示文本（占位版）；空则用 `text`。
    pub stored_text: String,
    /// 合并批处理时，按顺序分别落库的多条用户消息原文（占位版）。
    /// 非空时替代 `stored_text` 逐条写入历史；模型请求仍只发一次合并后的 `text`，避免连发消息触发两轮请求。
    pub stored_texts: Vec<String>,
}

impl TurnInput {
    /// 纯文本输入（REPL / 本地 API 的普通一轮）。
    pub fn from_text(text: impl Into<String>) -> Self {
        Self { text: text.into(), ..Default::default() }
    }
    /// 落库展示文本：优先 stored_text，否则用原始文字。
    pub fn display_text(&self) -> &str {
        if self.stored_text.trim().is_empty() { &self.text } else { &self.stored_text }
    }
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

/// 单聊引擎。持有角色档案、会话、全局设置与共享依赖（Arc），一次一个实例。
/// `instance_id` 是存储目录名与插件隔离键；`companion.name` 是给模型看的显示名，
/// QQ 克隆场景下二者不同（目录 `qqBot@hash`，显示名仍是模板里的名字）。
pub struct CompanionEngine {
    pub ai: Arc<AiClient>,
    pub plugins: Arc<PluginManager>,
    pub store: Arc<Store>,
    pub companion: CompanionProfile,
    pub session: ChatSession,
    pub settings: GlobalSettings,
    pub instance_id: String,
    /// 本轮取消令牌，服务层每次 turn 时替换；默认未取消。
    pub cancel: CancelToken,
}

impl CompanionEngine {
    /// 为本地角色构造引擎：实例目录名 = 角色显示名。
    pub fn new(
        ai: Arc<AiClient>,
        plugins: Arc<PluginManager>,
        store: Arc<Store>,
        settings: &GlobalSettings,
        companion: CompanionProfile,
    ) -> Self {
        let instance_id = companion.name.clone();
        Self::open(instance_id, ai, plugins, store, settings, companion)
    }

    /// 按指定实例目录名打开引擎（QQ 克隆 / 模板克隆用）。
    /// 每轮开始时从 store 读会话，避免跨实例污染。
    pub fn open(
        instance_id: impl Into<String>,
        ai: Arc<AiClient>,
        plugins: Arc<PluginManager>,
        store: Arc<Store>,
        settings: &GlobalSettings,
        companion: CompanionProfile,
    ) -> Self {
        let instance_id = instance_id.into();
        let session = store.load_session(&instance_id).unwrap_or_default();
        Self { ai, plugins, store, companion, session, settings: settings.clone(), instance_id, cancel: CancelToken::new() }
    }

    /// 更换本轮取消令牌（服务层 / QQ `/stop` 用）。
    pub fn set_cancel(&mut self, cancel: CancelToken) { self.cancel = cancel; }

    /// 执行一轮用户输入（完整单聊链路），使用引擎当前的取消令牌。
    pub async fn turn<F>(&mut self, user_input: &str, on_delta: F) -> Result<TurnOutcome>
    where
        F: FnMut(&str),
    {
        let cancel = self.cancel.clone();
        self.turn_with_cancel(user_input, on_delta, cancel).await
    }

    /// 执行一轮纯文本用户输入。`user_input` 为用户输入，`on_delta` 为流式文本回调；
    /// `cancel` 触发时返回 [`CancelledError`]。
    pub async fn turn_with_cancel<F>(&mut self, user_input: &str, on_delta: F, cancel: CancelToken) -> Result<TurnOutcome>
    where
        F: FnMut(&str),
    {
        self.turn_input_with_cancel(&TurnInput::from_text(user_input), on_delta, cancel).await
    }

    /// 执行一轮带附件（文件正文 / 图片 / 用户图片落盘路径）的输入。
    /// 链路与纯文本相同：组装上下文 → 工具循环 → 解析 → afterReply → 落库。
    pub async fn turn_input_with_cancel<F>(&mut self, input: &TurnInput, mut on_delta: F, cancel: CancelToken) -> Result<TurnOutcome>
    where
        F: FnMut(&str),
    {
        let now = chrono::Local::now().timestamp_millis();
        let name = self.companion.name.clone();
        let dir = self.instance_id.clone();
        // 会话隔离存储按实例分区；出站改写只影响发给模型的内容，原文仍进 DB / 气泡。
        self.plugins.set_conversation_id(&dir);
        let outbound = self.plugins.on_outbound(&input.text, &dir);
        // 当前轮模型正文 = 用户文字（经 on_outbound）+ 文件正文块；只发图无文字时用占位文本当正文。
        let mut current_text = outbound.clone();
        if !input.file_text.trim().is_empty() {
            if current_text.trim().is_empty() {
                current_text = input.file_text.clone();
            } else {
                current_text.push_str("\n\n");
                current_text.push_str(&input.file_text);
            }
        }
        if current_text.trim().is_empty() {
            current_text = input.display_text().to_string();
        }
        let (personality, mut relation, mood_profile) = assembler::parse_all(&self.companion.personality);
        // 角色定位与角色级开关：与手机端 PersonaSettings 同键同默认值（缺键 -> 陪伴 + 双开）。
        // 情绪开关收敛到角色级：只认角色键，老角色缺省 true；旧全局 settings.mood_enabled 不再参与本轮判定。
        let persona: PersonaSettings = persona::parse_persona(&self.companion.personality);

        // ---- 1. 情绪：读取当前状态（惰性衰减）；角色级关闭时不注入与演化 ----
        let mut events = self.store.load_mood_events(&dir)?;
        let mood_state = mood::state_at(&events, &mood_profile, now);

        // ---- 2. 组装稳定区 + 动态区 ----
        let tool_catalog = self.plugins.catalog_text();
        // 关心次数（动态区）：从历史消息统计；按角色级情绪/关系开关门控，
        // 任一关闭就不算也不注入，与手机端 DshContext 的 careContext 口径一致。
        let care_note = if persona.mood_enabled && persona.relation_enabled {
            let history_for_care: Vec<Message> = self.session.messages.iter()
                .filter_map(|v| serde_json::from_value::<Message>(v.clone()).ok())
                .collect();
            crate::care::note(
                &crate::care::stats_from_messages(&history_for_care),
                self.settings.reduce_care_frequency,
            )
        } else {
            String::new()
        };
        let prompt_input = PromptInput {
            name: &name,
            personality: &personality,
            relation: &relation,
            custom_traits: &self.settings.custom_traits,
            tool_catalog: tool_catalog.clone(),
            relation_locked: persona.relation_lock_applies(),
            user_nickname: self.settings.user_nickname.clone(),
            user_location: self.settings.user_location.clone(),
            weather_context: self.settings.weather_context.clone(),
            history_summary: self.session.summary.clone(),
            mood_state: Some(&mood_state),
            mood_profile: Some(&mood_profile),
            mood_enabled: persona.mood_enabled,
            persona_kind: persona.kind,
            relation_enabled: persona.relation_enabled,
            advisor_scene: persona.advisor_scene.clone(),
            advisor_tone: persona.advisor_tone.clone(),
            advisor_profile: persona.advisor_profile.clone(),
            companion_mode: persona.companion_mode_applies(),
            voice_enabled: self.settings.voice_enabled,
            care: care_note,
        };
        let system = assembler::stable_system(&prompt_input);
        let volatile = assembler::volatile_context(&prompt_input);

        // 插件 on_prompt 注入（只进动态快照，不进稳定 system）
        let ctx = serde_json::json!({
            "input": outbound.clone(),
            "text": outbound,
            "conversation_id": dir,
            "model": self.ai.model(),
            "messages": self.session.messages.len(),
            "companion": name,
            "relation": relation.display_kind_label(),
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
            current: &current_text,
            current_images: &input.images,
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
            if cancel.is_cancelled() { return Err(CancelledError.into()); }
            on_delta(STREAM_ROUND_RESET);
            let reply: Reply = if round == MAX_TOOL_ROUNDS {
                self.ai.chat_cancellable(&working, &[], &mut on_delta, &cancel).await?
            } else {
                self.ai.chat_cancellable(&working, &tools, &mut on_delta, &cancel).await?
            };
            raw_reply = reply.text.clone();
            // 思维链随 ai::Reply 一起带出，仅落 JSON，不进气泡。
            if !reply.reasoning.is_empty() {
                outcome.reasoning = reply.reasoning.clone();
            }
            if std::env::var("AI_REPLY_DEBUG_RAW").map(|v| v == "1").unwrap_or(false) {
                eprintln!("[debug] round={round} text_len={} tool_calls={} head={:?}",
                    reply.text.len(), reply.tool_calls.len(),
                    reply.text.chars().take(160).collect::<String>());
            }

            // 3a. OpenAI function calling 工具（CLI 插件主路径）
            if !reply.tool_calls.is_empty() && round < MAX_TOOL_ROUNDS {
                working.push(Message {
                    role: Role::Assistant,
                    content: if reply.text.is_empty() { None } else { Some(reply.text.clone()) },
                    tool_calls: Some(reply.tool_calls.clone()),
                    tool_call_id: None,
                    name: None,
                    images: Vec::new(),
                    attachments: Vec::new(),
                    reasoning_content: None,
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
        // 思维链只留 JSON（`reasoning_content`），不参与气泡拆分与上屏。
        let (raw_think, display_raw) = reply::split_thinking(&raw_reply);
        let reply = direct.unwrap_or_else(|| reply::parse(&display_raw));
        if !raw_think.is_empty() {
            if !outcome.reasoning.is_empty() { outcome.reasoning.push('\n'); }
            outcome.reasoning.push_str(&raw_think);
        }
        outcome.text = reply.text.clone();
        outcome.bubbles = reply::bubbles(&reply.text, 6);

        // ---- 5. 图片与文件落盘：svg 图进 images/；html 图与 file[] 进 files/ ----
        let mut raster_images: Vec<ReplyImage> = Vec::new();
        let mut generated_files: Vec<ReplyFile> = Vec::new();
        for (i, image) in reply.images.iter().enumerate() {
            if image.kind.eq_ignore_ascii_case("html") {
                generated_files.push(ReplyFile {
                    name: format!("image-{i}.html"),
                    content: image.clean_content(),
                });
            } else {
                raster_images.push(image.clone());
            }
        }
        generated_files.extend(reply.files.iter().cloned());
        let saved_images = self.store.save_images(&dir, &raster_images)?;
        outcome.image_paths = saved_images.clone();
        let saved_files = self.store.save_files(&dir, &generated_files)?;
        outcome.file_paths = saved_files.clone();
        let mut display_parts = outcome.bubbles.clone();
        if !saved_images.is_empty() || !saved_files.is_empty() {
            let mut placeholders: Vec<String> = saved_images.iter()
                .map(|p| format!("[图片: {}]", p.file_name().unwrap_or_default().to_string_lossy()))
                .collect();
            placeholders.extend(saved_files.iter()
                .map(|p| format!("[文件: {}]", p.file_name().unwrap_or_default().to_string_lossy())));
            if display_parts.is_empty() {
                display_parts.push(placeholders.join("\n"));
            } else {
                display_parts[0].push_str(&format!("\n{}", placeholders.join("\n")));
            }
        }

        // ---- 6. afterReply：情绪 → 关系 → 摘要 ----
        // 角色级 moodEnabled 关闭时既不演化也不落 mood_events，避免冷数据继续堆积；
        // 全局 settings.mood_enabled 不再参与本轮判定（老角色缺省 true，行为不变）。
        if persona.mood_enabled {
            // 客户端评价兜底优先，命中则跳过模型 directive 避免双计
            let appraised = mood::appraise_input(&mood_state, &input.text, &mood_profile, now, "");
            let event = appraised.or_else(|| {
                reply.mood.as_ref().and_then(|d| mood::apply_directive(&mood_state, d, &mood_profile, now, &events))
            });
            if let Some(e) = event {
                events.push(e);
                let after = mood::state_at(&events, &mood_profile, now);
                outcome.mood_label = mood::mood_label(after.v, after.a, after.tension).to_string();
            }
            self.store.save_mood_events(&dir, &events)?;
        }

        // 关系演化：角色级 relationEnabled 关闭或「不让 Ta 修改关系」打开时完全跳过
        if persona.relation_enabled && !persona.relation_lock_applies() {
            // 升格要有用户近期表态：必须包含当前这句（手机端在写入当前消息后才读近期文本）。
            // 否则「我们在一起吧」这类当场表态会因为不在历史里而被判为无表态、拒绝升格。
            let mut recent_user_texts: Vec<String> = history.iter()
                .filter(|m| m.role == Role::User)
                .rev()
                .take(7)
                .map(|m| m.text().to_string())
                .collect();
            recent_user_texts.insert(0, input.text.clone());
            recent_user_texts.retain(|t| !t.starts_with("[[SILENCE]]"));
            let (updated, note) = relation.apply_relation(
                reply.relation.as_ref(),
                persona.relation_lock_applies(),
                self.settings.allow_kind_change,
                &recent_user_texts,
            );
            if updated.kind != relation.kind {
                companion::write_relation(&mut self.companion.personality, &updated);
                relation = updated;
                outcome.relation_note = note;
            }
        }

        // ---- 7. 落库：用户输入 + 助手回复（成功才落，失败输入不进历史）----
        // 连续多条用户消息合成一轮时，历史里逐条落库（不丢用户消息），但模型只请求/回复一次。
        let stored_users: Vec<String> = if input.stored_texts.is_empty() {
            vec![input.display_text().to_string()]
        } else {
            input.stored_texts.clone()
        };
        for part in &stored_users {
            self.session.messages.push(stored_message(Message::user(part), now)?);
        }
        if !input.image_paths.is_empty() {
            // 把用户发来的图片落盘路径写进刚落的一条用户消息（attachments 字段），本地历史/API 可读取；
            // 不进 prompt（context 组历史时只读 content，request JSON 也不带 attachments）。
            if let Some(last) = self.session.messages.last_mut() {
                if let Some(obj) = last.as_object_mut() {
                    obj.insert("attachments".into(), serde_json::json!(input.image_paths));
                }
            }
        }
        for (i, part) in display_parts.iter().enumerate() {
            let mut stored = stored_message(Message::assistant(part), now)?;
            // 思维链只写进 session.json 的 reasoning_content 字段；不进 content，
            // 因此既不会显示到 QQ / 微信，也不会在下一轮被拼进模型上下文。
            if i == 0 && !outcome.reasoning.is_empty() {
                stored["reasoning_content"] = serde_json::json!(outcome.reasoning);
            }
            self.session.messages.push(stored);
        }

        // 滚动摘要固定全局启用（与手机端一致）：基于已落库的完整历史判断（rollIfDue 在 persistReply 之后）
        // 思考模式按本角色档案里的 summaryThinking 决定，只影响摘要、不进聊天请求。
        let mut summary_updated = false;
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
                let thinking_mode = summary::thinking_mode(
                    summary::thinking_of(&self.companion.personality),
                );
                match self.ai.complete(&summary_messages, summary::SUMMARY_LIMIT as u32 * 2, thinking_mode).await {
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
        outcome.summary_updated = summary_updated;
        self.persist()?;
        self.plugins.notify_message(&serde_json::json!({
            "input": input.text, "output": &reply.text,
            "tool_rounds": outcome.tool_rounds, "companion": &name,
            "relation": relation.display_kind_label(),
        }));
        Ok(outcome)
    }

    /// 把角色档案与会话一起写回存储（实例目录与显示名分离）。
    fn persist(&self) -> Result<()> {
        self.store.save_companion_at(&self.instance_id, &self.companion)?;
        self.store.save_session(&self.instance_id, &self.session)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    /// 验证 TurnOutcome 的默认值符合预期。
    #[test]
    fn outcome_defaults() {
        let o = TurnOutcome::default();
        assert!(o.bubbles.is_empty());
        assert!(o.text.is_empty());
    }
}
