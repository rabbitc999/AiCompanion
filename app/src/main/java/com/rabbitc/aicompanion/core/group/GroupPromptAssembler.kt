package com.rabbitc.aicompanion.core.group

import com.rabbitc.aicompanion.core.ai.ChatMessage
import com.rabbitc.aicompanion.core.context.QuoteNote
import com.rabbitc.aicompanion.core.prompt.template.PromptTemplates
import com.rabbitc.aicompanion.core.data.db.CompanionEntity
import com.rabbitc.aicompanion.core.data.db.GroupMemberEntity
import com.rabbitc.aicompanion.core.data.db.GroupRole
import com.rabbitc.aicompanion.core.data.db.MessageEntity
import com.rabbitc.aicompanion.core.data.db.MemoryEntity
import com.rabbitc.aicompanion.core.data.db.SoulInsightEntity
import com.rabbitc.aicompanion.core.prompt.PromptAssembler
import com.rabbitc.aicompanion.core.reply.DsmlToolCall

/**
 * 群聊上下文组装器。
 *
 * **不改** [PromptAssembler.buildMessages] 的语义（它是单聊唯一入口），这里内部复用
 * `buildSystemPrompt(companion)`，再追加「群档案」：身份、群名、成员与立场、群话题、本群规矩。
 *
 * 两个容易写错的地方：
 * 1. 历史消息映射——当前发言者自己的历史是 `assistant`，其他所有人（含人类）都是 `user` + `【名字】原文`；
 * 2. 配平——**必须保持 user/assistant 交替**，连续多条 user 要合并，部分中转站连发两条 user 会 400。
 */
object GroupPromptAssembler {

    /** 上下文预算：最近 30 条原文 + 一段群摘要。50 轮全塞进去必然爆 token。 */
    const val HISTORY_LIMIT = 30

    /** 一位成员在群档案里的描述上限。 */
    private const val MEMBER_LINE_LIMIT = 80
    private const val TOPIC_LIMIT = 200
    private const val SETTING_LIMIT = 1500

    /** 群档案需要的输入。 */
    data class GroupProfile(
        val title: String,
        val topic: String = "",
        val summary: String = "",
        val members: List<GroupMemberEntity> = emptyList(),
        val names: Map<Long, String> = emptyMap(),
        /** 群设定 / 角色扮演提示词：这个世界是什么样（场景、规矩、称呼）。 */
        val setting: String = "",
        /**
         * 成员 id → 这个人的**性格标签**（互动风格 + 情绪特征，最多 3 个）。
         *
         * 群聊里要给「别人是什么样的人」一点信息，否则模型不知道对方是谁，
         * 只能对着名字瞎猜。但**只给标签，不给扮演资料**——
         * 4 个成员每人几千字人设，每轮都带会把上下文挤爆（而且大部分与当前发言无关）。
         * 当前发言者自己的完整人设由 system prompt 开头提供。
         */
        val memberTags: Map<Long, String> = emptyMap(),
    )

    /** 成员列表里每人最多展示几个性格标签。 */
    const val MEMBER_TAG_LIMIT = 3

    /** 人类在群里的显示名。 */
    const val HUMAN_NAME = "我"

    fun displayName(senderId: Long, senderName: String): String =
        if (senderId != 0L) senderName.ifBlank { "成员" } else HUMAN_NAME

    fun stanceOrDefault(stance: String, personalityJson: String): String {
        if (stance.isNotBlank()) return stance.trim()
        val p = PromptAssembler.parsePersonality(personalityJson)
        val key = (p.styles + p.emotions).firstOrNull() ?: (p.dynamics.firstOrNull())
        return when (key) {
            null -> "我有自己的看法，不随便附和别人"
            "毒舌" -> "我负责挑刺，不轻易同意别人"
            "腹黑" -> "我表面顺着说，实际上一直在找漏洞"
            "傲娇" -> "我嘴上不饶人，但会被戳到就急"
            "高冷" -> "话少，只在被点名或觉得有道理时开口"
            "撒娇", "活泼", "黏人" -> "我喜欢插科打诨，把场面搅热"
            "温柔", "安慰型", "鼓励型" -> "我会接住大家的情绪，不跟着杠"
            "理性" -> "我只认逻辑，谁说得不对就直接指出"
            "直球" -> "我有话直说，不绕弯子"
            else -> "我的性格是$key，会带着这个偏讲话"
        }
    }

    /** 「群里其他人」的一段描述（名字 —— 人设（群角色） + 立场卡）。 */
    /**
     * 从 personalityJson 里取出**性格标签**，给群成员列表用。
     *
     * 只取标签（互动风格 + 情绪特征），**绝不取 longDoc（扮演资料）**：
     * 4 个成员各带几千字人设，每轮每个成员都要看一遍，上下文瞬间爆掉，
     * 而且大部分内容与当前这一轮谁说话无关。
     *
     * 最多 3 个，太多标签反而模糊（"温柔活泼理性高冷"等于没有性格）。
     */
    fun memberTagsOf(personalityJson: String): String {
        val p = PromptAssembler.parsePersonality(personalityJson)
        val tags = (p.styles + p.emotions).distinct().take(MEMBER_TAG_LIMIT).toMutableList()
        // 实测坑：复制出来的角色人设标签一字不差（都是「黏人、傲娇、慢热」），
        // 群里谁是谁完全分不清，只能两两对刷。滑块往往差异很大（占有强度 75 vs 0、
        // 服从倾向 0 vs 100），挑最突出的一个补成相处标签，让同款人设也能被模型区分。
        val standout = p.sliders.maxByOrNull { kotlin.math.abs(it.value - 50) }
        if (standout != null && kotlin.math.abs(standout.value - 50) >= 25) {
            sliderTag(standout.key, standout.value)?.let { tag ->
                if (tags.size >= MEMBER_TAG_LIMIT) tags[MEMBER_TAG_LIMIT - 1] = tag else tags += tag
            }
        }
        return tags.joinToString("、")
    }

    /** 把最突出的滑块翻成一句「相处倾向」，让同款人设在群里能被区分。 */
    private fun sliderTag(name: String, value: Int): String? {
        val high = value >= 75
        val low = value <= 25
        if (!high && !low) return null
        return when (name) {
            "占有强度" -> if (high) "爱较真" else "不吃醋"
            "服从倾向" -> if (high) "随和" else "有主见"
            "毒舌程度" -> if (high) "爱抬杠" else "嘴下留情"
            "主动程度" -> if (high) "话多" else "慢热少言"
            "黏人程度" -> if (high) "黏人" else "独来独往"
            else -> null
        }
    }

    fun describeMembers(profile: GroupProfile, selfId: Long?): String {
        val lines = profile.members
            .filter { GroupRole.joinsContext(it.role) || it.companionId == selfId }
            .map { m ->
                val name = profile.names[m.companionId] ?: "成员"
                val stance = m.stance.take(MEMBER_LINE_LIMIT)
                // 标签只给「别人是怎么样的人」，用来判断该跟谁抬杠、该接谁的话
                val tags = profile.memberTags[m.companionId].orEmpty()
                val tagPart = if (tags.isBlank()) "" else "[$tags] "
                "- $name（${GroupRole.label(m.role)}）$tagPart$stance"
            }
        if (lines.isEmpty()) return "（群里暂时只有你和用户）"
        return lines.joinToString("\n")
    }

    /**
     * 给 [speaker] 组装完整的 system 提示。
     *
     * @param forceSpeak 全员沉默兜底时二次请求：要求这一轮必须说话
     * @param conflictHint 防互刷闸：点名的「换个角度」提示
     */
    /**
     * 群聊 system prompt。
     *
     * **段序是按缓存前缀刻意排的，不要随意调整**（DeepSeek 命中价 = 未命中的 1/50）：
     *
     * ```
     * 稳定区（同一成员每次请求都一致）
     *   ① 身份 + 性格信息 + 表达规范 + 画图 + 边界   ← PromptAssembler 的稳定区
     *   ② 群聊信息：群名 / 世界观 / 成员名单 / 每个人立场 /
     *              群话题 / 群摘要 / 群聊规矩 / 输出格式
     * 可变区（放最后）
     *   ⑤ 好感度 + 记忆 + 画像   ← 由 PromptAssembler 的可变区提供
     *   ④ 这一轮的任务提示（冲突提示 / 强制发言）← 紧贴消息，最容易被遵守
     * ```
     *
     * 改造前的写法是 `buildSystemPrompt()` 整段拼完再追加群聊信息，
     * 于是好感度夹在中间、群聊信息堆在最后——好感度一变，群聊信息全部重算。
     *
     * 现在把 PromptAssembler 的两半拆开取：
     * 稳定区（含群档案）在前，可变区（好感度）+ 本轮任务在后。
     */
    fun buildSystemPrompt(
        speaker: CompanionEntity,
        members: List<GroupMemberEntity>,
        names: Map<Long, String>,
        profile: GroupProfile,
        forceSpeak: Boolean = false,
        conflictHint: String = "",
        memories: List<MemoryEntity> = emptyList(),
        insights: List<SoulInsightEntity> = emptyList(),
        /** 用户昵称：群里叫用户的方式，只进可变区。 */
        userNickname: String = "",
        /** 插件工具短目录：进稳定区，插件开关不变时逐字节稳定。 */
        toolCatalog: String = "",
        /** 用户当前位置：只进可变区。空 = 位置关闭。 */
        userLocation: String = "",
        /** 天气块：只进可变区。空 = 没取到。 */
        weatherContext: String = "",
    ): String {
        // ① 身份 + 性格 + 规范 + 画图 + 边界（稳定）
        val stable = PromptAssembler.buildGroupStablePrompt(speaker, toolCatalog)
        // ⑤ 称呼 + 好感度（可变）
        val volatile = PromptAssembler.buildGroupVolatilePrompt(speaker, memories, insights, userNickname)

        val me = members.firstOrNull { it.companionId == speaker.id }
        // ② 群聊信息（固定文案在 prompts/group_profile.tmpl，模型里只放当次数据）
        val groupProfile = PromptTemplates.render(
            "group_profile",
            mapOf(
                "identity" to "${speaker.name}（在群里，${GroupRole.label(me?.role ?: GroupRole.MEMBER)}）",
                "selfName" to speaker.name,
                "title" to profile.title,
                "setting_block" to if (profile.setting.isNotBlank()) {
                    PromptTemplates.render(
                        "group_setting_block",
                        mapOf("setting" to profile.setting.take(SETTING_LIMIT)),
                    )
                } else {
                    ""
                },
                "others" to names.filterKeys { it != speaker.id }.values
                    .joinToString("、").ifBlank { "（暂时只有你）" },
                "topic_block" to if (profile.topic.isNotBlank()) {
                    PromptTemplates.render(
                        "group_topic_block",
                        mapOf("topic" to profile.topic.take(TOPIC_LIMIT)),
                    )
                } else {
                    ""
                },
                "members" to describeMembers(profile, selfId = speaker.id),
                "stance_block" to (me?.stance ?: "").takeIf { it.isNotBlank() }?.let {
                    PromptTemplates.render(
                        "group_stance_block",
                        mapOf("stance" to it.take(MEMBER_LINE_LIMIT)),
                    )
                }.orEmpty(),
                "summary_block" to if (profile.summary.isNotBlank()) {
                    PromptTemplates.render(
                        "group_summary_block",
                        mapOf("summary" to profile.summary.take(1200)),
                    )
                } else {
                    ""
                },
            ),
        )
        val sb = StringBuilder(stable)
        sb.append("\n\n").append(groupProfile)

        // ⑤ 好感度 / 记忆 / 画像（可变区，排在群聊信息之后）
        sb.append(volatile)

        // ④ 这一轮的任务提示（最靠近消息，最容易被遵守）
        if (conflictHint.isNotBlank()) {
            sb.append(PromptTemplates.render("group_turn_hint", mapOf("hint" to conflictHint)))
        }
        if (forceSpeak) {
            sb.append(PromptTemplates.render("group_force_speak", emptyMap()))
        }
        // 位置 / 天气只在可变区末尾：与单聊同一口径，群成员也能知道用户在哪、天气如何。
        // 用 system-reminder 包住，明确是客户端注入而非用户台词。
        val place = buildString {
            if (userLocation.isNotBlank()) append("用户当前所在位置：$userLocation")
            if (weatherContext.isNotBlank()) {
                if (isNotBlank()) append('\n')
                append(weatherContext.trim())
            }
        }
        if (place.isNotBlank()) {
            sb.append("\n\n<system-reminder>\n").append(place).append("\n</system-reminder>")
        }
        return sb.toString().trim()
    }

    /**
     * 历史消息 → OpenAI messages，并做配平。
     *
     * 触发句（「现在轮到你说话了」这类系统托词）不发给模型：它会让模型以为「对方又在催我说」，
     * 从而把触发句当成上下文重复输出。历史只保留真实发言。
     *
     * @param selfId 当前发言者
     */
    fun buildHistory(
        selfId: Long,
        history: List<MessageEntity>,
        imageResolver: (String) -> List<String> = { emptyList() },
    ): List<ChatMessage> {
        val mapped = history.filterNot {
            it.role == "system" ||
                (it.role == "assistant" && DsmlToolCall.isToolIntentOnly(it.content))
        }.mapNotNull { m ->
            val images = if (m.attachmentIds.isBlank()) emptyList() else imageResolver(m.attachmentIds)
            // 转发记录：还原成可读文本，模型才知道群里有人转了一段聊天记录进来。
            // [[FORWARD]]JSON 绝不直接进 prompt。
            val bodyText = when {
                m.role == com.rabbitc.aicompanion.core.forward.ForwardSnapshot.ROLE ->
                    com.rabbitc.aicompanion.core.forward.ForwardSnapshot.decode(m.content)
                        ?.promptText() ?: "（转发了一段聊天记录，内容已无法解析）"
                m.role == "assistant" && DsmlToolCall.contains(m.content) -> DsmlToolCall.strip(m.content)
                else -> m.content
            }
            when {
                // 纯图片消息：正文为空但带了图，也要发出去（否则群里「看不见」这张图）
                bodyText.isBlank() && images.isEmpty() -> null
                m.senderId == selfId && m.role == "assistant" -> ChatMessage("assistant", bodyText, images)
                else -> {
                    val name = displayName(m.senderId, m.senderName)
                    val body = bodyText.ifBlank { "（发了一张图）" }
                    // 引用块跟着那条消息一起给模型看：群里的引用同样是「他在接哪句话」的线索
                    val quoted = if (m.role == "user") {
                        QuoteNote.render(m.quoteSender, m.quoteTime, m.quoteContent)
                    } else {
                        ""
                    }
                    val text = if (quoted.isEmpty()) body else quoted + "\n" + body
                    ChatMessage("user", "【$name】$text", images)
                }
            }
        }
        return balance(mapped)
    }

    /**
     * user/assistant 交替配平：
     * - 连续多条 user 合并成一条（用换行分隔，`【名字】` 前缀保留，读起来仍是谁说的）；
     * - 连续多条 assistant 只保留最后一条（同一个模型自己连着说两句，保留最后一句更接近「刚刚接的话」）；
     * - 开头不是 user 时插一条空的 user 占位（罕见，但有的中转站要求首条是 user）。
     */
    fun balance(messages: List<ChatMessage>): List<ChatMessage> {
        val out = mutableListOf<ChatMessage>()
        var lastChatIdx = -1
        messages.forEach { m ->
            when {
                m.role == "system" -> out += m
                else -> {
                    if (lastChatIdx < 0) {
                        if (m.role == "assistant") out += ChatMessage("user", "（群聊开始）")
                    } else {
                        val lastChat = out[lastChatIdx]
                        if (lastChat.role == m.role) {
                            if (m.role == "user") {
                                out[lastChatIdx] = lastChat.copy(
                                    content = lastChat.content + "\n" + m.content,
                                    images = lastChat.images + m.images,
                                )
                            } else {
                                out[lastChatIdx] = m
                            }
                            return@forEach
                        }
                    }
                    out += m
                    lastChatIdx = out.lastIndex
                }
            }
        }
        return out
    }

    /**
     * 最终请求体：第一条 system（人格 + 群档案 + 规矩）→ 配平后的历史 → **触发句 system** → 最后一句 user。
     *
     * 触发句不放进历史（历史里的 system 会被整段丢掉），也不直接当 user 发：
     * 当 user 发的话模型会把它当成「有人在群里说这个」，然后原样复述出来。
     * 最后那句 user 只给模型一个接收者（「回我」），保证最后一条不是 system。
     */
    fun buildMessages(
        speaker: CompanionEntity,
        members: List<GroupMemberEntity>,
        names: Map<Long, String>,
        profile: GroupProfile,
        history: List<MessageEntity>,
        trigger: String,
        forceSpeak: Boolean = false,
        conflictHint: String = "",
        memories: List<MemoryEntity> = emptyList(),
        insights: List<SoulInsightEntity> = emptyList(),
        imageResolver: (String) -> List<String> = { emptyList() },
        userNickname: String = "",
        toolCatalog: String = "",
        userLocation: String = "",
        weatherContext: String = "",
    ): List<ChatMessage> {
        val messages = mutableListOf<ChatMessage>()
        messages += ChatMessage(
            "system",
            buildSystemPrompt(
                speaker, members, names, profile, forceSpeak, conflictHint,
                memories, insights, userNickname, toolCatalog, userLocation, weatherContext,
            ),
        )
        messages += buildHistory(speaker.id, history.takeLast(HISTORY_LIMIT), imageResolver)
        messages += ChatMessage("system", trigger)
        messages += ChatMessage("user", "（回我）")
        return messages
    }

    /** 「现在轮到你」的触发句；被 @ 时点名要求接话。 */
    fun triggerText(speakerName: String, mentioned: Boolean, turnIndex: Int): String =
        if (mentioned) {
            "（前面有人点了「$speakerName」的名字。按上面的格式输出 JSON，接一句。）"
        } else {
            "（按上面的格式输出 JSON，接一句。不想说就 speak=false。）"
        }
}
