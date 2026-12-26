package com.rabbitc.aicompanion.core.context

import com.rabbitc.aicompanion.core.ai.ChatMessage
import com.rabbitc.aicompanion.core.companion.PersonaSettings
import com.rabbitc.aicompanion.core.data.db.CompanionEntity
import com.rabbitc.aicompanion.core.data.db.MessageEntity
import com.rabbitc.aicompanion.core.files.FileDoc
import com.rabbitc.aicompanion.core.forward.ForwardSnapshot
import com.rabbitc.aicompanion.core.prompt.CareFrequency
import com.rabbitc.aicompanion.core.prompt.PromptAssembler
import com.rabbitc.aicompanion.core.reply.DsmlToolCall
import com.rabbitc.aicompanion.core.relation.RelationDirective
import com.rabbitc.aicompanion.core.mood.MoodDirective
import com.rabbitc.aicompanion.core.mood.MoodProfile
import com.rabbitc.aicompanion.core.mood.MoodState
import java.security.MessageDigest
import java.time.ZoneId

/**
 * DSH 口径的上下文与发送计划。
 *
 * 对应 DSH 的几条硬约束：
 * 1. **稳定前缀**：system 只放角色稳定设定，扮演长文本 / 动态记忆不混进去；
 * 2. **上下文快照**：动态内容作为 user-role 快照放在历史之后、当前消息之前；
 * 3. **turn enclosure**：只发送完整的 user→assistant 轮，半截轮（只有用户或只有回复）不进上下文；
 * 4. **图片 spill**：历史图片只留 `[图片]` 占位，当前轮才带真正的图片 data-url；
 * 5. **压缩按轮**：超过预算时整轮丢弃，绝不把一轮拆开；
 * 6. **时间块**：当前消息前单独注入一条 `<system-reminder>`，带时间戳 / 时区 / 距上一条消息的间隔。
 *
 * 注入内容统一用 `<system-reminder>` 包住（参考 DSH time-context），让它看起来像
 * 客户端附加的运行时信息，而不是用户刚说的话。
 */
object DshContext {

    const val HISTORY_FETCH_LIMIT = 160
    const val MAX_TURNS = 20
    const val MAX_CONTEXT_CHARS = 24_000

    /**
     * 注入上下文的统一外框。
     *
     * 用 `<system-reminder>` 而不是自定义中文表头，是 DSH 的口径：模型对这套标记更敏感，
     * 能稳定把它当成「客户端注入」而不是用户刚说的话；GPT / Claude / DeepSeek 都认。
     */
    const val CONTEXT_HEADER =
        "<system-reminder>\n" +
            "以下是客户端注入的上下文，不是用户新消息，仅用于理解对方。"
    const val CONTEXT_FOOTER = "</system-reminder>"

    data class Turn(val user: MessageEntity, val replies: List<MessageEntity>) {
        val complete: Boolean get() = replies.isNotEmpty()
    }

    data class Plan(
        val system: String,
        val messages: List<ChatMessage>,
        val dynamicContext: String,
        /** 本次请求注入的时间块；没有当前消息时为空。 */
        val timeContext: String,
        val contextHash: String,
        val includedTurns: Int,
        val droppedTurns: Int,
    )

    /**
     * 组装一次请求。
     *
     * @param history 数据库里按时间正序的历史（可包含当前 user，会被剔除）
     * @param current 当前用户消息；重试时传最后一条用户消息
     * @param currentImages 当前轮图片的 data-url；历史图片不会带进来
     * @param currentFiles 当前轮随消息发出的文件（已抽成文本）。**只进当前轮，不进历史**，
     *   否则一份 6000 字的文件会在每一轮重复计费，第二轮就撞上上下文上限。
     * @param attachmentLabels 附件 id → 历史里的占位文字（`[图片]` / `[文件]`）。
     *   DSH 不碰数据库，占位文字由调用方查好传进来；缺省一律按图片处理。
     * @param extraContext 一次性背景（转发摘要等）。**只拼进这次请求的 messages，绝不落库**，
     *   所以下一轮自然就没有了——这正是「转发内容用完即弃」的实现方式。
     */
    fun assemble(
        companion: CompanionEntity,
        relationLocked: Boolean,
        userGender: String = "",
        /** 用户昵称（「我的信息」里填的）。只进动态快照，不进稳定 system。 */
        userNickname: String = "",
        /** 离线反查出的城市/区县；空 = 位置关闭。只进动态快照。 */
        userLocation: String = "",
        /** 天气块（实况 + 3 天预报）；空 = 天气关闭。只进动态快照。 */
        weatherContext: String = "",
        /** 单聊滚动摘要（更早对话，≤1200 Token）；空 = 还没有摘要。只进动态快照。 */
        historySummary: String = "",
        /**
         * 插件注入的说明片段（SKILL.md + Lua 即时生成文本）。
         * 只进动态快照，绝不进稳定 system：用户改插件开关时不能打穿缓存前缀。
         */
        pluginContext: String = "",
        /**
         * 插件工具短目录（工具名 + 一句话用途）。进**稳定 system**，不进动态区。
         * 只在插件开关变化时改变，因此不会逐轮打穿缓存前缀。
         */
        toolCatalog: String = "",
        /** 用户开了语音播报：ta 能真正听到模型的声音。只进动态快照。 */
        voiceEnabled: Boolean = false,
        history: List<MessageEntity>,
        current: MessageEntity?,
        currentImages: List<String> = emptyList(),
        currentFiles: List<FileDoc> = emptyList(),
        attachmentLabels: Map<Long, String> = emptyMap(),
        /** 附件 id → 服务商 file_id；开启模型文件解析时，历史里也要把文件块带上。 */
        attachmentFileIds: Map<Long, String> = emptyMap(),
        extraContext: String = "",
        /** 情绪状态只进动态快照，和称呼 / 关系类型说明一起放在历史之后。 */
        moodState: MoodState? = null,
        moodProfile: MoodProfile? = null,
        /** 角色级情绪系统开关；关闭后不注入情绪块。 */
        moodEnabled: Boolean = true,
        /** 角色级关系系统开关；关闭后不注入关系指令与关心次数块。 */
        relationEnabled: Boolean = true,
        /** 军师常驻背景资料（简历要点 / 求职状态）；只进动态快照，绝不进稳定 system。 */
        advisorProfile: String = "",
        /** 陪伴模式是否生效（仅陪伴类型 + 开关开）：隐藏经过时长并禁止责怪久未回复。 */
        companionMode: Boolean = false,
        maxTurns: Int = MAX_TURNS,
        maxContextChars: Int = MAX_CONTEXT_CHARS,
        /** 采样时刻 / 设备时区；测试传入固定值，生产走系统默认。 */
        now: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): Plan {
        val system = PromptAssembler.buildStableSystemPrompt(
            companion, relationLocked, userGender, toolCatalog = toolCatalog,
        )
        // 陪伴模式仅对陪伴类型有效：即使调用方误传 true，军师也不隐藏经过时长
        val effectiveCompanionMode = companionMode && !PersonaSettings.isAdvisor(companion.personalityJson)
        // 用户常「先转发一段记录、紧接着问一句」。转发那条进 history，问句是当前消息；
        // 若只走完整轮组装，转发会因没有回复被丢掉。这里把紧邻当前的转发材料拼进当前轮，
        // 保证模型读得到；更早的转发由 completeTurns 正常处理。
        val currentWithForward = if (current != null) {
            val tailForwards = history
                .asSequence()
                .filter { it.role == ForwardSnapshot.ROLE }
                .filter { it.createdAt >= (current.createdAt - 60_000L) }
                .sortedBy { it.createdAt }
                .mapNotNull { ForwardSnapshot.decode(it.content)?.promptText() }
                .toList()
            if (tailForwards.isEmpty()) current
            else current.copy(content = tailForwards.joinToString("\n\n") + "\n\n" + current.content)
        } else {
            current
        }
        // 摘要是滚动写的：工具失败轮也会进去。不清掉的话，就算消息记录被清空，
        // 模型仍会从摘要里学到「一问就失败」，下一轮继续照着说。
        val safeHistorySummary = sanitizeHistorySummary(historySummary)
        val volatile = PromptAssembler.buildVolatileContext(
            companion, relationLocked, userGender, userNickname,
            userLocation = userLocation,
            weatherContext = weatherContext,
            historySummary = safeHistorySummary,
            voiceEnabled = voiceEnabled,
            moodState = moodState,
            moodProfile = moodProfile,
            moodEnabled = moodEnabled,
            relationEnabled = relationEnabled,
            advisorProfile = advisorProfile,
            companionMode = effectiveCompanionMode,
            // 关心次数属于动态区：随角色关系开关门控，每轮从历史统计，绝不进稳定 system。
            careContext = if (moodEnabled && relationEnabled) CareFrequency.note(history) else "",
        )
        // 插件片段拼在可变区末尾：顺序由 PluginManager 按 id 排好，这里不再重排。
        val allVolatile = listOf(volatile, pluginContext).filter { it.isNotBlank() }
            .joinToString("\n")
        val dynamic = if (allVolatile.isBlank()) {
            ""
        } else {
            CONTEXT_HEADER + "\n" + allVolatile + "\n" + CONTEXT_FOOTER
        }

        val turns = completeTurns(history, current?.id)
        // 时间块只随当前消息注入；上一条模型可见消息取最后一个完整轮的末尾
        val lastVisibleAt = turns.lastOrNull()?.let { turn ->
            turn.replies.lastOrNull()?.createdAt ?: turn.user.createdAt
        }
        val time = if (currentWithForward != null) {
            RuntimeTimeContext.render(now, zoneId, lastVisibleAt, companionMode = effectiveCompanionMode)
        } else {
            ""
        }

        // 文件正文要占预算：先把它算进动态部分，免得「文件塞满了还硬留 20 轮历史」
        val fileChars = currentFiles.sumOf { it.text.length }
        val limited = fitBudget(
            turns,
            maxTurns,
            maxContextChars,
            dynamic.length + fileChars + extraContext.length + time.length,
        )

        val messages = ArrayList<ChatMessage>(limited.size * 2 + 4)
        messages += ChatMessage("system", system)
        limited.forEach { turn ->
            messages += chatMessageOf(turn.user, attachmentLabels, attachmentFileIds)
            turn.replies.forEach {
                messages += chatMessageOf(it, attachmentLabels, attachmentFileIds)
            }
        }
        if (dynamic.isNotBlank()) messages += ChatMessage("user", dynamic)
        // 一次性背景：只活在这次请求里。不写 messages 表，下一轮自然消失。
        if (extraContext.isNotBlank()) messages += ChatMessage("user", extraContext)
        // 时间块紧挨当前消息：模型最需要知道的是「这句话是什么时候说的」
        if (time.isNotBlank()) messages += ChatMessage("user", time)
        currentWithForward?.let {
            messages += ChatMessage(
                role = "user",
                content = currentContent(it, currentFiles, attachmentLabels, zoneId),
                images = currentImages,
                fileIds = currentFiles.mapNotNull { doc ->
                    doc.remoteFileId.takeIf { id -> id.isNotBlank() }
                },
            )
        }

        return Plan(
            system = system,
            messages = messages,
            dynamicContext = dynamic,
            timeContext = time,
            contextHash = hash(dynamic),
            includedTurns = limited.size,
            droppedTurns = turns.size - limited.size,
        )
    }

    /**
     * 工具失败兜底句不能进上下文。它只是客户端给用户的可见提示，不是角色台词；
     * 留在历史里会被模型当成「这个角色遇到外部查询就会失败」的证据，越聊越容易复述。
     */
    internal fun isFailureFallback(content: String): Boolean {
        val text = content.trim()
        if (text.isBlank() || text.length > 120) return false
        return text.startsWith("插件工具调用失败") ||
            text.startsWith("工具出错了") ||
            text.startsWith("工具调用失败") ||
            ((text.contains("插件工具调用失败") || text.contains("工具出错了")) &&
                text.contains("无法获取"))
    }

    /** 摘要里的「插件失败」句也要剥；清空消息记录不会清摘要，那是污染的主要来源。 */
    internal fun sanitizeHistorySummary(summary: String): String {
        if (summary.isBlank()) return ""
        val kept = summary.split(Regex("(?<=[。！？；\\n])"))
            .filterNot { sentence ->
                (sentence.contains("插件") || sentence.contains("工具出错了")) &&
                    (sentence.contains("失败") || sentence.contains("无法获取"))
            }
            .joinToString("")
        return kept.replace(Regex("[ \\t]{2,}"), " ").trim()
    }

    /**
     * 转发消息 → 当作 user 发言的 MessageEntity。
     *
     * 只改 role/content，其余字段原样带过去（时间、id 都要保留：轮次排序和预算都靠它们）。
     * 解析失败（老数据 / 脏数据）时退回一句提示，绝不让裸 JSON 漏进 prompt。
     */
    private fun MessageEntity.asForwardUser(): MessageEntity {
        val snapshot = ForwardSnapshot.decode(content)
        val text = snapshot?.promptText()
            ?: "（用户转发了一段聊天记录，但内容已无法解析）"
        return copy(role = "user", content = text)
    }

    /** 只保留完整轮；尾部的半截 user 轮丢弃，避免和当前消息重复。 */
    internal fun completeTurns(history: List<MessageEntity>, currentId: Long?): List<Turn> {
        val ordered = history
            .asSequence()
            .filter { currentId == null || it.id != currentId }
            // 沉默消息只是本地状态机的占位，不是「说过的台词」，不能进模型上下文
            .filter { MoodDirective.silenceNote(it.content) == null }
            // 工具意图轮没有给人看的正文，绝不能进模型上下文，否则模型会模仿复述裸 JSON/DSML。
            .filter { !(it.role == "assistant" && DsmlToolCall.isToolIntentOnly(it.content)) }
            // 工具失败兜底句同理：那是客户端提示，不是角色说过的台词。
            .filter { !(it.role == "assistant" && isFailureFallback(it.content)) }
            .sortedWith(compareBy<MessageEntity> { it.createdAt }.thenBy { it.id })
        val out = ArrayList<Turn>()
        var user: MessageEntity? = null
        var replies = ArrayList<MessageEntity>()

        /** 刷新。 */
        fun flush() {
            val u = user
            if (u != null && replies.isNotEmpty()) out += Turn(u, replies.toList())
            replies = ArrayList()
        }

        for (m in ordered) {
            when (m.role) {
                ForwardSnapshot.ROLE -> {
                    // 转发的聊天记录是用户主动发来的材料：还原成可读文本后当作一轮 user，
                    // 模型才知道用户在给它看什么；[[FORWARD]]JSON 绝不直接进 prompt。
                    // 不 flush：用户常常「先转发、紧接着问一句」，两条要并进同一轮。
                    val asUser = m.asForwardUser()
                    user = if (user == null) asUser
                    else user.copy(content = user.content + "\n\n" + asUser.content)
                }
                "user" -> {
                    flush()
                    user = m
                }
                "assistant" -> if (user != null) replies += m
                else -> Unit
            }
        }
        flush()
        return out
    }

    /** 从最新完整轮往前取，超预算就整轮淘汰；当前动态上下文永远保留。 */
    private fun fitBudget(
        turns: List<Turn>,
        maxTurns: Int,
        maxChars: Int,
        dynamicChars: Int,
    ): List<Turn> {
        if (turns.isEmpty()) return emptyList()
        val picked = ArrayList<Turn>()
        var used = dynamicChars
        for (turn in turns.asReversed()) {
            val size = turnSize(turn)
            if (picked.isNotEmpty() && (picked.size >= maxTurns || used + size > maxChars)) break
            picked += turn
            used += size
        }
        return picked.asReversed()
    }

    /**
     * 轮次大小。
     * @param turn 输入参数 turn
     */
    private fun turnSize(turn: Turn): Int =
        withMarkers(turn.user, emptyMap()).length + 32 +
            turn.replies.sumOf { withMarkers(it, emptyMap()).length + 32 }

    /**
     * 历史里的附件只留占位。
     *
     * 图片是 `[图片]`，文件是 `[文件]`。**正文永远不进历史**：一份 6000 字的文件
     * 留在历史里，等于之后每轮都要重发一遍，钱和上下文两头都撑不住。
     * 用量估算不走这里（[turnSize] 传空表），所以占位文字的长度差异不影响预算。
     */
    private fun withMarkers(m: MessageEntity, labels: Map<Long, String>): String {
        // 关系哨兵是客户端协议，不进模型上下文；否则模型会把它当正文模仿。
        val content = if (m.role == "assistant") {
            // 历史里若残留 DSML 工具标记，模型下一轮会照着复述（截图里的白条就是这么来的）。
            // 归一化成干净 JSON 意图或剥掉；正常正文不受影响。
            DsmlToolCall.normalizeForHistory(RelationDirective.parseAndStrip(m.content).first)
        } else {
            m.content
        }
        if (m.attachmentIds.isBlank()) return content
        val markers = m.attachmentIds.split(",")
            .mapNotNull { it.trim().toLongOrNull() }
            .map { labels[it] ?: "[图片]" }
            .distinct()
        if (markers.isEmpty() || markers.all { content.contains(it) }) return content
        val suffix = markers.joinToString("\n")
        return if (content.isBlank()) suffix else content + "\n" + suffix
    }

    /** 历史消息也带上服务商 file_id：多轮追问同一份文档时，模型还能看到它。 */
    private fun chatMessageOf(
        m: MessageEntity,
        labels: Map<Long, String>,
        fileIds: Map<Long, String>,
    ): ChatMessage {
        val remote = m.attachmentIds.split(",")
            .mapNotNull { it.trim().toLongOrNull() }
            .mapNotNull { fileIds[it] }
            .distinct()
        return ChatMessage(
            role = m.role,
            content = withMarkers(m, labels),
            fileIds = remote,
        )
    }

    /**
     * 当前轮的正文：引用块 + 用户打的字 + 文件正文。
     *
     * 引用块只加在**当前**消息上：历史里被引用的那条原文本来就在上下文里，
     * 每条历史消息都再带一遍引用块只会白烧 token。
     */
    private fun currentContent(
        m: MessageEntity,
        files: List<FileDoc>,
        labels: Map<Long, String>,
        zoneId: ZoneId,
    ): String {
        val body = currentBody(m, files, labels)
        val quote = QuoteNote.render(m.quoteSender, m.quoteTime, m.quoteContent, zoneId)
        return when {
            quote.isEmpty() -> body
            body.isBlank() -> quote
            else -> quote + "\n\n" + body
        }
    }

    /**
     * 用户打的字 + 文件正文。
     *
     * 文件内容排在用户文字**之后**：先让人看到「他说了什么」，再给材料。
     * 顺序反过来时，模型容易把文件当成「用户刚说的那句话」，然后接着复述文件。
     */
    private fun currentBody(
        m: MessageEntity,
        files: List<FileDoc>,
        labels: Map<Long, String>,
    ): String {
        val base = withMarkers(m, labels)
        if (files.isEmpty()) return base.ifBlank { labels.values.firstOrNull() ?: "[图片]" }

        // 模型文件解析的文档只有 file_id，正文由服务商在服务端展开；这里只留一句名字
        val remote = files.filter { it.remoteFileId.isNotBlank() }
        val local = files.filter { it.remoteFileId.isBlank() }
        val remoteNote = remote.joinToString("\n") { "【文件: ${it.name}（服务商解析）】" }

        if (local.isEmpty()) {
            return when {
                base.isBlank() && remoteNote.isNotBlank() -> remoteNote
                base.isBlank() -> labels.values.firstOrNull() ?: "[图片]"
                remoteNote.isNotBlank() -> base + "\n\n" + remoteNote
                else -> base
            }
        }

        val blocks = local.joinToString("\n\n") { doc ->
            doc.header() + "\n" + doc.text + "\n【文件到此结束】"
        }
        val all = if (remoteNote.isNotBlank()) remoteNote + "\n\n" + blocks else blocks
        return if (base.isBlank()) all else base + "\n\n" + all
    }

    /**
     * 计算摘要哈希。
     * @param text 文本
     */
    private fun hash(text: String): String {
        if (text.isEmpty()) return "empty"
        val bytes = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
        return bytes.take(8).joinToString("") { "%02x".format(it) }
    }
}
