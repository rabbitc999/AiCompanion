package com.rabbitc.aicompanion.core.prompt

import com.rabbitc.aicompanion.core.ai.ChatMessage
import com.rabbitc.aicompanion.core.companion.PersonalitySliders
import com.rabbitc.aicompanion.core.companion.Mbti
import com.rabbitc.aicompanion.core.companion.CustomTraits
import com.rabbitc.aicompanion.core.companion.CustomTraitsStore
import com.rabbitc.aicompanion.core.data.db.CompanionEntity
import com.rabbitc.aicompanion.core.relation.RelationCodec
import com.rabbitc.aicompanion.core.relation.RelationPolicy
import com.rabbitc.aicompanion.core.relation.RelationProfile
import com.rabbitc.aicompanion.core.mood.MoodProfile
import com.rabbitc.aicompanion.core.mood.MoodPrompt
import com.rabbitc.aicompanion.core.mood.MoodState
import com.rabbitc.aicompanion.core.data.db.MessageEntity
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import com.rabbitc.aicompanion.core.prompt.template.PromptTemplates

/**
 * 本地 Prompt 组装器。
 *
 * 只有被选入上下文的内容才会发送给 AI 服务商：
 * 系统提示（人格设定 + 关系阶段） + 聊天记忆 + 最近消息 + 当前消息。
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
        /** MBTI 人格类型：空 = 「无」不注入；标准型 / `CUSTOM:xxx` 进稳定区。 */
        val mbti: String = "",
        /** 文字扮演资料：用户导入的长文本角色设定（小传 / 世界观 / 说话范例等）。 */
        val longDoc: String = "",
    )

    private val json = Json { ignoreUnknownKeys = true }

    /** 单聊历史消息注入上限。聊到 200 轮还全量带回去，单次输入会到几万 tokens。 */
    const val RECENT_MESSAGE_LIMIT = 40

    /** 文字扮演资料注入上下文的上限（字符）：整篇塞进去既贵又容易带偏文风。 */

    // 固定文案都在 src/main/resources/prompts/*.tmpl 里（构建时随 APK 打包）；
    // 这里只负责把数据塞进模板，不要再把大段提示词写回 Kotlin。

    /**
     * 解析人设 JSON。
     * @param raw 原始输入
     */
    fun parsePersonality(raw: String): Personality {
        val p = runCatching { json.decodeFromString(Personality.serializer(), raw) }.getOrDefault(Personality())
        // 兼容旧键名：占有欲 -> 占有强度；支配 x + 服从 y -> 服从 max(y-x, 0)
        val renamed = p.sliders.mapKeys { if (it.key == "占有欲") "占有强度" else it.key }
        return p.copy(sliders = PersonalitySliders.normalize(renamed))
    }

    /**
     * 生成滑杆档位文案。
     * @param value 值
     */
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
     * 好感度、画像、聊天记忆由 [buildVolatileContext] 单独生成，作为一条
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
        // 人格类型是角色的稳定设定：「无」时为空串，模板整行略过，不多花 token。
        "mbti" to Mbti.promptValue(personality.mbti),
        // 自定义标签的解释 / 示例：只对当前角色真正选中的词生效，没选就整块略过。
        "trait_guide" to traitGuideOf(personality),
        "json" to json,
        "tool_catalog" to toolCatalog,
    )

    /**
     * 把角色选中的自定义标签的解释与示例折成稳定区的一段说明。
     *
     * 自定义标签名本身已经跟着 styles / sliders 进了 prompt，这里补的是「这个词是什么意思」——
     * 否则像「佛系咸鱼」这类自造词模型只能靠字面猜，行为会和用户的预期对不上。
     * 读进程内缓存而不是 Context：PromptAssembler 也在 JVM 单测里跑，冷启动时由 CompanionApp 灌入。
     */
    private fun traitGuideOf(personality: Personality): String {
        val selected = personality.styles + personality.dynamics + personality.emotions +
            personality.expressions + personality.sliders.keys
        return CustomTraits.guide(selected, CustomTraitsStore.current())
    }

    /**
     * DSH 口径的动态上下文：扮演资料 / 称呼 / 好感度 / 情绪 / 聊天记忆。
     *
     * 由 [com.rabbitc.aicompanion.core.context.DshContext] 放到历史之后、
     * 当前用户消息之前，不再混进 system prompt。长期记忆功能已删除，
     * 这里不再收 memories 参数，调用方也别再用空列表占位。
     */
    fun buildVolatileContext(
        companion: CompanionEntity,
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
        /** 动态区的「关心次数」块（由 [CareFrequency.note] 渲染）；空 = 关闭该功能。 */
        careContext: String = "",
    ): String {
        val relation = relationBlock(companion, relationLocked, userGender)
        val personality = parsePersonality(companion.personalityJson)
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
            "care" to careContext,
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
     *   9. 聊天记忆                 ← 归纳更新或用户改写时才变
     * ```
     *
     * 原来的写法把「好感度」放在第 2 段，AI 每改一次分，后面全部重算。
     * 实测一天的用量里，3,550 万「缓存未命中」tokens 花了 64% 的钱。
     */
    fun buildSystemPrompt(
        companion: CompanionEntity,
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
     * **只有可变区**：称呼 + 好感度 + 聊天记忆。
     *
     * 必须排在所有稳定内容之后。
     */
    fun buildVolatilePrompt(
        companion: CompanionEntity,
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
                "care" to "",
                "voice" to false,
            ),
        ).trim()
    }

    /** 组装 AI 消息列表。 */
    fun buildMessages(
        companion: CompanionEntity,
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
                buildSystemPrompt(companion, relationLocked = relationLocked, userGender = userGender),
            ),
        )
        // 只带最近 RECENT_MESSAGE_LIMIT 条：更早的内容靠聊天记忆和「画像」兜，
        // 而不是每次请求都把 200 轮对话重新算一遍钱。
        val recent = recentMessages.takeLast(RECENT_MESSAGE_LIMIT)
        recent.forEach { messages.add(ChatMessage(it.role, it.content)) }
        messages.add(ChatMessage("user", currentInput))
        return messages
    }
}
