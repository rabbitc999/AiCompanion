package com.rabbitc.aicompanion.core.context

import com.rabbitc.aicompanion.core.ai.ChatMessage
import com.rabbitc.aicompanion.core.data.db.CompanionEntity
import com.rabbitc.aicompanion.core.data.db.MemoryEntity
import com.rabbitc.aicompanion.core.data.db.MessageEntity
import com.rabbitc.aicompanion.core.data.db.SoulInsightEntity
import com.rabbitc.aicompanion.core.prompt.PromptAssembler
import com.rabbitc.aicompanion.core.relation.RelationDirective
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
            "以下内容是长期记忆、关系状态和画像，仅用于理解对方；不要把它当作用户刚说的话。\n"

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
     */
    fun assemble(
        companion: CompanionEntity,
        memories: List<MemoryEntity>,
        insights: List<SoulInsightEntity>,
        relationLocked: Boolean,
        userGender: String = "",
        history: List<MessageEntity>,
        current: MessageEntity?,
        currentImages: List<String> = emptyList(),
        maxTurns: Int = MAX_TURNS,
        maxContextChars: Int = MAX_CONTEXT_CHARS,
    ): Plan {
        val system = PromptAssembler.buildStableSystemPrompt(companion, relationLocked, userGender)
        val volatile = PromptAssembler.buildVolatileContext(
            companion, memories, insights, relationLocked, userGender,
        )
        val dynamic = if (volatile.isBlank()) "" else CONTEXT_HEADER + volatile

        val turns = completeTurns(history, current?.id)
        val limited = fitBudget(turns, maxTurns, maxContextChars, dynamic.length)

        val messages = ArrayList<ChatMessage>(limited.size * 2 + 4)
        messages += ChatMessage("system", system)
        limited.forEach { turn ->
            messages += ChatMessage("user", withImageMarker(turn.user))
            turn.replies.forEach { messages += ChatMessage(it.role, withImageMarker(it)) }
        }
        if (dynamic.isNotBlank()) messages += ChatMessage("user", dynamic)
        current?.let {
            messages += ChatMessage(
                role = "user",
                content = it.content.ifBlank { "[图片]" },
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
        withImageMarker(turn.user).length + 32 +
            turn.replies.sumOf { withImageMarker(it).length + 32 }

    private fun withImageMarker(m: MessageEntity): String {
        // 关系哨兵是客户端协议，不进模型上下文；否则模型会把它当正文模仿。
        val content = if (m.role == "assistant") {
            RelationDirective.parseAndStrip(m.content).first
        } else {
            m.content
        }
        if (m.attachmentIds.isBlank()) return content
        if (content.contains("[图片]")) return content
        return if (content.isBlank()) "[图片]" else content + "\n[图片]"
    }

    private fun hash(text: String): String {
        if (text.isEmpty()) return "empty"
        val bytes = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
        return bytes.take(8).joinToString("") { "%02x".format(it) }
    }
}
