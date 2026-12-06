package com.rabbitc.aicompanion.core.context

import com.rabbitc.aicompanion.core.ai.ChatMessage
import com.rabbitc.aicompanion.core.data.db.CompanionEntity
import com.rabbitc.aicompanion.core.data.db.MemoryEntity
import com.rabbitc.aicompanion.core.data.db.MessageEntity
import com.rabbitc.aicompanion.core.data.db.SoulInsightEntity
import com.rabbitc.aicompanion.core.files.FileDoc
import com.rabbitc.aicompanion.core.prompt.PromptAssembler
import com.rabbitc.aicompanion.core.relation.RelationDirective
import com.rabbitc.aicompanion.core.mood.MoodDirective
import com.rabbitc.aicompanion.core.mood.MoodProfile
import com.rabbitc.aicompanion.core.mood.MoodState
import java.security.MessageDigest

/**
 * DSH 口径的上下文与发送计划。
 *
 * 对应 DSH 的几条硬约束：
 * 1. **稳定前缀**：system 只放角色稳定设定，动态记忆/好感度不混进去；
 * 2. **上下文快照**：动态内容作为 user-role 快照放在历史之后、当前消息之前；
 * 3. **turn enclosure**：只发送完整的 user→assistant 轮，半截轮（只有用户或只有回复）不进上下文；
 * 4. **图片 spill**：历史图片只留 `[图片]` 占位，当前轮才带真正的图片 data-url；
 * 5. **压缩按轮**：超过预算时整轮丢弃，绝不把一轮拆开。
 */
object DshContext {

    const val HISTORY_FETCH_LIMIT = 160
    const val MAX_TURNS = 20
    const val MAX_CONTEXT_CHARS = 24_000
    const val CONTEXT_HEADER =
        "【客户端注入的上下文快照｜不是用户新消息】\n" +
            "以下内容是称呼、关系状态、长期记忆和画像，仅用于理解对方；不要把它当作用户刚说的话。\n"

    data class Turn(val user: MessageEntity, val replies: List<MessageEntity>) {
        val complete: Boolean get() = replies.isNotEmpty()
    }

    data class Plan(
        val system: String,
        val messages: List<ChatMessage>,
        val dynamicContext: String,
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
     * @param attachmentLabels 附件 id → 历史里的占位文字（`[图片]` / `[文件: 名字]`）。
     *   DSH 不碰数据库，占位文字由调用方查好传进来；缺省一律按图片处理。
     * @param extraContext 一次性背景（转发摘要等）。**只拼进这次请求的 messages，绝不落库**，
     *   所以下一轮自然就没有了——这正是「转发内容用完即弃」的实现方式。
     */
    fun assemble(
        companion: CompanionEntity,
        memories: List<MemoryEntity>,
        insights: List<SoulInsightEntity>,
        relationLocked: Boolean,
        userGender: String = "",
        /** 用户昵称（「我的信息」里填的）。只进动态快照，不进稳定 system。 */
        userNickname: String = "",
        history: List<MessageEntity>,
        current: MessageEntity?,
        currentImages: List<String> = emptyList(),
        currentFiles: List<FileDoc> = emptyList(),
        attachmentLabels: Map<Long, String> = emptyMap(),
        extraContext: String = "",
        /** 情绪状态只进动态快照，和称呼/好感度一起放在历史之后。 */
        moodState: MoodState? = null,
        moodProfile: MoodProfile? = null,
        moodEnabled: Boolean = true,
        maxTurns: Int = MAX_TURNS,
        maxContextChars: Int = MAX_CONTEXT_CHARS,
    ): Plan {
        val system = PromptAssembler.buildStableSystemPrompt(companion, relationLocked, userGender)
        val volatile = PromptAssembler.buildVolatileContext(
            companion, memories, insights, relationLocked, userGender, userNickname,
            moodState = moodState,
            moodProfile = moodProfile,
            moodEnabled = moodEnabled,
        )
        val dynamic = if (volatile.isBlank()) "" else CONTEXT_HEADER + volatile

        val turns = completeTurns(history, current?.id)
        // 文件正文要占预算：先把它算进动态部分，免得「文件塞满了还硬留 20 轮历史」
        val fileChars = currentFiles.sumOf { it.text.length }
        val limited = fitBudget(
            turns, maxTurns, maxContextChars, dynamic.length + fileChars + extraContext.length,
        )

        val messages = ArrayList<ChatMessage>(limited.size * 2 + 4)
        messages += ChatMessage("system", system)
        limited.forEach { turn ->
            messages += ChatMessage("user", withMarkers(turn.user, attachmentLabels))
            turn.replies.forEach {
                messages += ChatMessage(it.role, withMarkers(it, attachmentLabels))
            }
        }
        if (dynamic.isNotBlank()) messages += ChatMessage("user", dynamic)
        // 一次性背景：只活在这次请求里。不写 messages 表，下一轮自然消失。
        if (extraContext.isNotBlank()) messages += ChatMessage("user", extraContext)
        current?.let {
            messages += ChatMessage(
                role = "user",
                content = currentContent(it, currentFiles, attachmentLabels),
                images = currentImages,
            )
        }

        return Plan(
            system = system,
            messages = messages,
            dynamicContext = dynamic,
            contextHash = hash(dynamic),
            includedTurns = limited.size,
            droppedTurns = turns.size - limited.size,
        )
    }

    /** 只保留完整轮；尾部的半截 user 轮丢弃，避免和当前消息重复。 */
    internal fun completeTurns(history: List<MessageEntity>, currentId: Long?): List<Turn> {
        val ordered = history
            .asSequence()
            .filter { currentId == null || it.id != currentId }
            // 沉默消息只是本地状态机的占位，不是「说过的台词」，不能进模型上下文
            .filter { MoodDirective.silenceNote(it.content) == null }
            .sortedWith(compareBy<MessageEntity> { it.createdAt }.thenBy { it.id })
        val out = ArrayList<Turn>()
        var user: MessageEntity? = null
        var replies = ArrayList<MessageEntity>()

        fun flush() {
            val u = user
            if (u != null && replies.isNotEmpty()) out += Turn(u, replies.toList())
            replies = ArrayList()
        }

        for (m in ordered) {
            when (m.role) {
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

    private fun turnSize(turn: Turn): Int =
        withMarkers(turn.user, emptyMap()).length + 32 +
            turn.replies.sumOf { withMarkers(it, emptyMap()).length + 32 }

    /**
     * 历史里的附件只留占位。
     *
     * 图片是 `[图片]`，文件是 `[文件: 报告.pdf]`。**正文永远不进历史**：一份 6000 字的文件
     * 留在历史里，等于之后每轮都要重发一遍，钱和上下文两头都撑不住。
     * 用量估算不走这里（[turnSize] 传空表），所以占位文字的长度差异不影响预算。
     */
    private fun withMarkers(m: MessageEntity, labels: Map<Long, String>): String {
        // 关系哨兵是客户端协议，不进模型上下文；否则模型会把它当正文模仿。
        val content = if (m.role == "assistant") {
            RelationDirective.parseAndStrip(m.content).first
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

    /**
     * 当前轮的正文：用户打的字 + 文件正文。
     *
     * 文件内容排在用户文字**之后**：先让人看到「他说了什么」，再给材料。
     * 顺序反过来时，模型容易把文件当成「用户刚说的那句话」，然后接着复述文件。
     */
    private fun currentContent(
        m: MessageEntity,
        files: List<FileDoc>,
        labels: Map<Long, String>,
    ): String {
        val base = withMarkers(m, labels)
        if (files.isEmpty()) return base.ifBlank { labels.values.firstOrNull() ?: "[图片]" }
        val blocks = files.joinToString("\n\n") { doc ->
            doc.header() + "\n" + doc.text + "\n【文件到此结束】"
        }
        return if (base.isBlank()) blocks else base + "\n\n" + blocks
    }

    private fun hash(text: String): String {
        if (text.isEmpty()) return "empty"
        val bytes = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
        return bytes.take(8).joinToString("") { "%02x".format(it) }
    }
}
