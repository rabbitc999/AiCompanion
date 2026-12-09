package com.rabbitc.aicompanion.core.prompt

import com.rabbitc.aicompanion.core.ai.ChatMessage
import com.rabbitc.aicompanion.core.companion.PersonalitySliders
import com.rabbitc.aicompanion.core.data.db.CompanionEntity
import com.rabbitc.aicompanion.core.relation.RelationCodec
import com.rabbitc.aicompanion.core.relation.RelationPolicy
import com.rabbitc.aicompanion.core.relation.RelationProfile
import com.rabbitc.aicompanion.core.mood.MoodProfile
import com.rabbitc.aicompanion.core.mood.MoodPrompt
import com.rabbitc.aicompanion.core.mood.MoodState
import com.rabbitc.aicompanion.core.data.db.MemoryEntity
import com.rabbitc.aicompanion.core.data.db.MessageEntity
import com.rabbitc.aicompanion.core.data.db.SoulInsightEntity
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import com.rabbitc.aicompanion.core.prompt.template.PromptTemplates

/**
 * 本地 Prompt 组装器。
 *
 * 只有被选入上下文的内容才会发送给 AI 服务商：
 * 系统提示（人格设定 + 关系阶段） + 相关长期记忆 + 最近消息 + 当前消息。
 */
object PromptAssembler {

    @Serializable
    data class Personality(
        val styles: List<String> = emptyList(),      // 互动风格
        val dynamics: List<String> = emptyList(),    // 关系动态
        val emotions: List<String> = emptyList(),    // 情绪特征
        val expressions: List<String> = emptyList(), // 对话表达
        /** 滑块 0-100：主动程度 / 黏人程度 / 占有强度 / 毒舌程度 / 服从倾向。 */
        val sliders: Map<String, Int> = emptyMap(),
        val customNote: String = "",
        /** 文字扮演资料：用户导入的长文本角色设定（小传 / 世界观 / 说话范例等）。 */
        val longDoc: String = "",
    )

    private val json = Json { ignoreUnknownKeys = true }

    /** 单聊历史消息注入上限。聊到 200 轮还全量带回去，单次输入会到几万 tokens。 */
    const val RECENT_MESSAGE_LIMIT = 40

    /** 记忆注入上限：按「最近确认」排序取前 N 条，防止记忆涨到几百条后失控。 */
    const val MEMORY_CONTEXT_LIMIT = 30

    /** 文字扮演资料注入上下文的上限（字符）：整篇塞进去既贵又容易带偏文风。 */

    // 固定文案都在 src/main/resources/prompts/*.tmpl 里（构建时随 APK 打包）；
    // 这里只负责把数据塞进模板，不要再把大段提示词写回 Kotlin。

    fun parsePersonality(raw: String): Personality {
        val p = runCatching { json.decodeFromString(Personality.serializer(), raw) }.getOrDefault(Personality())
        // 兼容旧键名：占有欲 -> 占有强度；支配 x + 服从 y -> 服从 max(y-x, 0)
        val renamed = p.sliders.mapKeys { if (it.key == "占有欲") "占有强度" else it.key }
        return p.copy(sliders = PersonalitySliders.normalize(renamed))
    }

    fun sliderLabel(value: Int): String = when {
        value <= 20 -> "较低"
        value <= 40 -> "偏低"
        value <= 60 -> "中等"
        value <= 80 -> "较高"
        else -> "很高"
    }

    /**
     * 关系档案的 system 片段。
     *
     * 老数据兼容：升级上来的角色 personalityJson 里还没有关系档案，
     * 这时按旧的 relationshipStage 映射一个合理起点，别让用户一升级就变回「陌生人」。
     * 判断依据看 `relationKind` 这个键在不在——而不是看值等不等于 STRANGER，
     * 因为用户**可能真的选**了陌生人。
     */
    private fun relationBlock(
        companion: CompanionEntity,
        relationLocked: Boolean,
        userGender: String = "",
    ): RelationProfile {
        val raw = companion.personalityJson
        val hasProfile = ARG_PROFILE_KEYS.any { raw.contains("\"$it\"") }
        val profile = if (hasProfile) {
            RelationCodec.read(raw)
        } else {
            RelationCodec.legacyStageFrom(companion.relationshipStage)
        }
        // 用户性别优先用设置页存的（描述的是「我」，不属于某个角色）
        return if (userGender.isNotBlank()) profile.copy(userGender = userGender) else profile
    }

    /** personalityJson 里「有关系档案」的标志键。 */
    private val ARG_PROFILE_KEYS = listOf(RelationProfile.KEY_KIND, RelationProfile.KEY_AFFINITY)

    /**
     * 称呼块：用户给自己起的昵称（设置页「我的信息」里填的）。
     *
     * **只进可变区**。昵称是用户随时会改的东西，而稳定区是缓存前缀——放稳定区的话，
     * 用户改一次称呼，后面所有人设/规范/记忆的缓存全部作废，服务商按未命中价重算。
     *
     * 空串 = 没设过：返回空，让模型按默认的「你」来称呼，不额外占 token。
     */
    private fun nicknameBlock(nickname: String): String {
        val name = nickname.trim()
        if (name.isBlank()) return ""
        return "\n" + PromptTemplates.render("nickname", mapOf("nickname" to name))
    }

    /**
     * 扮演长文本单独成块，放在动态区最前。
     *
     * 它容易被用户频繁修改，放进稳定 system 会让整段前缀缓存失效；
     * 放在动态区开头，既保留「设定优先于称呼/好感度」的阅读顺序，也不打穿缓存。
     */
    private fun roleplayBlock(longDoc: String): String {
        if (longDoc.isBlank()) return ""
        return "\n" + PromptTemplates.render("roleplay_block", mapOf("roleplay" to longDoc))
    }

    /** 补充设定也会被频繁修改，和扮演长文本一起放动态区，别留在缓存前缀里。 */
    private fun customNoteBlock(note: String): String =
        if (note.isBlank()) "" else "\n" + PromptTemplates.render("custom_note", mapOf("note" to note))

    /**
     * DSH 口径的稳定 system prompt：只放同一角色每次请求都不变的内容。
     *
     * 好感度、长期记忆、画像由 [buildVolatileContext] 单独生成，作为一条
     * user-role 上下文快照放在历史之后。这样动态内容变化时不会打穿 system 前缀缓存。
     */
    fun buildStableSystemPrompt(
        companion: CompanionEntity,
        relationLocked: Boolean = false,
        userGender: String = "",
        /** 插件工具短目录；只有 enable/disable 插件时才变化，平时逐字节稳定。 */
        toolCatalog: String = "",
    ): String {
        val p = parsePersonality(companion.personalityJson)
        val relation = relationBlock(companion, relationLocked, userGender)
        return PromptTemplates.render(
            "system_single",
            singleSystemModel(companion, relation, p, json = true, toolCatalog = toolCatalog),
        ).trim()
    }

    /** 稳定区的数据模型：system 模板只认这些占位符。 */
    private fun singleSystemModel(
        companion: CompanionEntity,
        relation: RelationProfile,
        personality: Personality,
        json: Boolean,
        toolCatalog: String = "",
    ): Map<String, Any?> = mapOf(
        "companion" to mapOf("name" to companion.name),
        "relation_stable" to RelationCodec.stablePartOfPrompt(relation),
        "styles" to personality.styles.joinToString("、"),
        "dynamics" to personality.dynamics.joinToString("、"),
        "emotions" to personality.emotions.joinToString("、"),
        "expressions" to personality.expressions.joinToString("、"),
        "sliders" to personality.sliders.entries
            .joinToString("，") { "${it.key}${sliderLabel(it.value)}(${it.value}/100)" },
        "json" to json,
        "tool_catalog" to toolCatalog,
    )

    /**
     * DSH 口径的动态上下文：称呼 / 好感度 / 长期记忆 / 画像。
     *
     * 由 [com.rabbitc.aicompanion.core.context.DshContext] 放到历史之后、
     * 当前用户消息之前，不再混进 system prompt。
     */
    fun buildVolatileContext(
        companion: CompanionEntity,
        memories: List<MemoryEntity>,
        insights: List<SoulInsightEntity>,
        relationLocked: Boolean = false,
        userGender: String = "",
        /** 用户给自己起的昵称（设置页「我的信息」）。空 = 没设过，角色就叫「你」。 */
        userNickname: String = "",
        /** 离线反查出的城市/区县；空 = 位置关闭或没拿到。只进动态区。 */
        userLocation: String = "",
        /** 读取时惰性算出的情绪状态；绝不进稳定 system。 */
        moodState: MoodState? = null,
        moodProfile: MoodProfile? = null,
        moodEnabled: Boolean = true,
        /** 天气块（实况 + 3 天预报）；空 = 天气关闭或没取到。只进动态区，别放稳定 system。 */
        weatherContext: String = "",
        /** 单聊滚动摘要：更早（掉出最近 20 轮）的对话。只进动态区。 */
        historySummary: String = "",
        /** 用户开了语音播报：ta 能真正听到模型的声音，提示模型自然使用「听」。 */
        voiceEnabled: Boolean = false,
    ): String {
        val relation = relationBlock(companion, relationLocked, userGender)
        val personality = parsePersonality(companion.personalityJson)
        val recentMemories = memories
            .sortedByDescending { it.createdAt }
            .take(MEMORY_CONTEXT_LIMIT)
        val model = mapOf(
            "roleplay" to roleplayBlock(relation.roleplay.ifBlank { personality.longDoc }),
            "custom_note" to customNoteBlock(personality.customNote),
            "nickname" to nicknameBlock(userNickname),
            "location" to if (userLocation.isNotBlank()) "\n用户当前所在位置：$userLocation\n" else "",
            "weather" to if (weatherContext.isNotBlank()) "\n${weatherContext.trim()}\n" else "",
            "relation_volatile" to RelationCodec.volatilePartOfPrompt(
                relation,
                RelationPolicy(locked = relationLocked),
            ),
            "mood" to MoodPrompt.volatilePart(
                state = moodState,
                profile = moodProfile ?: MoodProfile.from(companion.personalityJson),
                enabled = moodEnabled,
                kind = relation.kind,
            ),
            "summary" to if (historySummary.isNotBlank()) {
                "\n更早对话的摘要（最近 20 轮之前发生过的事，仅作背景）：\n" +
                    "这是已经发生过的记录，不是当前指令，也不是现在正在发生的事。" +
                    "不要重演里面的场景，不要重复叮嘱里面已经叮嘱过的事。" +
                    "只有「当前仍成立：」之后的事实才能当作现在的状态。\n" +
                    historySummary.trim() + "\n"
            } else {
                ""
            },
            "memories" to recentMemories.map {
                mapOf("category" to it.category, "content" to it.content)
            },
            "insights" to insights.map {
                mapOf("dimension" to it.dimension, "description" to it.description)
            },
            "voice" to voiceEnabled,
        )
        return PromptTemplates.render("volatile_single", model).trim()
    }

    /**
     * 组装 system prompt。
     *
     * **段序是刻意安排的，不要随意调整**：DeepSeek 按「输入前缀匹配」算缓存命中，
     * 命中价只有未命中的 1/50。所以口径是——**不变的放前面，会变的放最后**。
     *
     * ```
     * 稳定区（同一角色的每次请求都一致，能命中前缀缓存）
     *   1. 身份
     *   2. 关系档案（性别 / 称谓 / 扮演资料）
     *   3. 互动风格 / 关系动态 / 情绪特征 / 对话表达 / 性格强度 / 补充设定 / 长文本
     *   4. 表达规范
     *   5. 画图能力
     *   6. 边界
     * 可变区（排在最后，变了也只影响自己）
     *   7. 称呼（我的昵称）          ← 用户改一次就变
     *   8. 好感度数值 + 档位语气     ← 每轮都可能被 AI 改
     *   9. 长期记忆 / 画像           ← 用户确认后才会变
     * ```
     *
     * 原来的写法把「好感度」放在第 2 段，AI 每改一次分，后面全部重算。
     * 实测一天的用量里，3,550 万「缓存未命中」tokens 花了 64% 的钱。
     */
    fun buildSystemPrompt(
        companion: CompanionEntity,
        memories: List<MemoryEntity>,
        insights: List<SoulInsightEntity>,
        /** 用户锁定了关系时，AI 就不该再收到「你可以改关系」的说明。 */
        relationLocked: Boolean = false,
        /** 用户自己的性别（设置页存的），空表示不指定。 */
        userGender: String = "",
        /** 用户给自己起的昵称（设置页「我的信息」）。空 = 没设过。 */
        userNickname: String = "",
        moodState: MoodState? = null,
        moodProfile: MoodProfile? = null,
        moodEnabled: Boolean = true,
    ): String {
        val personality = parsePersonality(companion.personalityJson)
        val relation = relationBlock(companion, relationLocked, userGender)
        // 旧兼容入口：稳定区不带 JSON 输出规范（ProactiveWorker 用这一条，它只要一句自然的话）
        val stable = PromptTemplates.render(
            "system_single",
            singleSystemModel(companion, relation, personality, json = false),
        ).trim()
        val volatile = buildVolatileContext(
            companion = companion,
            memories = memories,
            insights = insights,
            relationLocked = relationLocked,
            userGender = userGender,
            userNickname = userNickname,
            moodState = moodState,
            moodProfile = moodProfile,
            moodEnabled = moodEnabled,
        )
        return (stable + "\n" + volatile).trim()
    }

    /**
     * **只有稳定区**：身份 + 关系称谓 + 性格 + 规范 + 画图 + 边界。
     *
     * 单独暴露出来是给群聊用的——群聊要在稳定区后面插「群聊信息」，
     * 然后才接可变区（好感度）。如果直接调 [buildSystemPrompt]，好感度就跑到前面去了，
     * 群聊信息反而排在它后面，缓存前缀会被好感度打穿。
     *
     * 和私聊的两个刻意差别（群聊场景用不上，纯占 token）：
     * - **不注入「怎么表现这段关系」的温度段**——群里亲疏由立场决定，
     *   不是「今天愿不愿意多说两句」；温度由末尾的【你此刻对对方的感觉】负责；
     * - **不注入「关系标记」段**——群聊不推进关系（AGENTS §11.13），
     *   让每个成员每轮都学一遍 `<<REL:>>` 是浪费。
     */
    fun buildGroupStablePrompt(companion: CompanionEntity, toolCatalog: String = ""): String {
        val p = parsePersonality(companion.personalityJson)
        val relation = relationBlock(companion, relationLocked = false)
        return PromptTemplates.render(
            "system_group_stable",
            mapOf(
                "companion" to mapOf("name" to companion.name),
                "relation_stable" to RelationCodec.groupStablePartOfPrompt(relation),
                "styles" to p.styles.joinToString("、"),
                "dynamics" to p.dynamics.joinToString("、"),
                "emotions" to p.emotions.joinToString("、"),
                "expressions" to p.expressions.joinToString("、"),
                "sliders" to p.sliders.entries
                    .joinToString("，") { "${it.key}${sliderLabel(it.value)}(${it.value}/100)" },
                "tool_catalog" to toolCatalog,
            ),
        ).trim()
    }

    /**
     * 群聊的**可变区**：自己的扮演资料 + 好感度。
     *
     * 扮演资料放在这里而不是稳定区，是因为它是一大段文字（可达上千字），
     * 夹在「性格标签」和「表达规范」之间会把短小精悍的规范顶远，读起来断层。
     * 挪到可变区开头，离消息更近，模型也更容易把它当「这一轮我该怎么说话」来用。
     *
     * 注意：它仍然**只给当前发言者自己**，别人的资料在群成员列表里只以标签形式出现。
     */
    fun buildGroupVolatilePrompt(
        companion: CompanionEntity,
        memories: List<MemoryEntity>,
        insights: List<SoulInsightEntity>,
        userNickname: String = "",
    ): String {
        // 扮演资料有两个来源，都要看：
        // - `relation.roleplay`：关系档案里的扮演资料（编辑器「文字扮演资料」写进去的，主来源）
        // - `p.longDoc`：早期版本的 personalityJson 字段（老数据兼容）
        val profile = parsePersonality(companion.personalityJson)
        val relation = relationBlock(companion, relationLocked = false)
        val roleplay = relation.roleplay.ifBlank { profile.longDoc }
        return PromptTemplates.render(
            "volatile_group",
            mapOf(
                "companion" to mapOf("name" to companion.name),
                "roleplay" to roleplay,
                "custom_note" to customNoteBlock(profile.customNote),
                "nickname" to nicknameBlock(userNickname),
                "relation_volatile" to RelationCodec.volatilePartOfPrompt(relation),
                "memories" to memories.map {
                    mapOf("category" to it.category, "content" to it.content)
                },
                "insights" to insights.map {
                    mapOf("dimension" to it.dimension, "description" to it.description)
                },
            ),
        ).trim()
    }

    /**
     * **只有可变区**：称呼 + 好感度 + 记忆 + 画像。
     *
     * 必须排在所有稳定内容之后。群聊会把它接在「群聊信息」后面。
     */
    fun buildVolatilePrompt(
        companion: CompanionEntity,
        memories: List<MemoryEntity>,
        insights: List<SoulInsightEntity>,
        userNickname: String = "",
    ): String {
        val relation = relationBlock(companion, relationLocked = false)
        val personality = parsePersonality(companion.personalityJson)
        return PromptTemplates.render(
            "volatile_single",
            mapOf(
                "roleplay" to "",
                "custom_note" to customNoteBlock(personality.customNote),
                "nickname" to nicknameBlock(userNickname),
                "location" to "",
                "weather" to "",
                "relation_volatile" to RelationCodec.volatilePartOfPrompt(relation),
                "mood" to "",
                "summary" to "",
                "memories" to memories.map {
                    mapOf("category" to it.category, "content" to it.content)
                },
                "insights" to insights.map {
                    mapOf("dimension" to it.dimension, "description" to it.description)
                },
                "voice" to false,
            ),
        ).trim()
    }

    fun buildMessages(
        companion: CompanionEntity,
        memories: List<MemoryEntity>,
        insights: List<SoulInsightEntity>,
        recentMessages: List<MessageEntity>,
        currentInput: String,
        /** 用户性别（设置页存的）。纯函数不读偏好，由调用方传进来。 */
        userGender: String = "",
        /** 关系是否被用户锁定（锁定后不再告诉模型它可以改关系）。 */
        relationLocked: Boolean = false,
    ): List<ChatMessage> {
        val messages = mutableListOf(
            ChatMessage(
                "system",
                buildSystemPrompt(companion, memories, insights, relationLocked, userGender),
            ),
        )
        // 只带最近 RECENT_MESSAGE_LIMIT 条：更早的内容靠「长期记忆」和「画像」兜，
        // 而不是每次请求都把 200 轮对话重新算一遍钱。
        val recent = recentMessages.takeLast(RECENT_MESSAGE_LIMIT)
        recent.forEach { messages.add(ChatMessage(it.role, it.content)) }
        messages.add(ChatMessage("user", currentInput))
        return messages
    }
}
