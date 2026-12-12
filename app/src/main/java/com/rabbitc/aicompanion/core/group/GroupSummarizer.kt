package com.rabbitc.aicompanion.core.group

import com.rabbitc.aicompanion.core.ai.AiServiceResolver
import com.rabbitc.aicompanion.core.ai.ChatMessage
import com.rabbitc.aicompanion.core.ai.AiClient
import com.rabbitc.aicompanion.core.data.db.AppDatabase
import com.rabbitc.aicompanion.core.prompt.template.PromptTemplates
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 群摘要滚动（AGENTS.md §11.6 / M4）。
 *
 * 50 轮全塞上下文必然爆 token，所以每 **6 轮人类发言** 用默认服务把「上一段没摘要过的对话」
 * 压成一段 200 字以内的群摘要，写进 `conversations.summary`，并把游标推进到当前人类发言条数。
 * 从 10 轮收紧到 6 轮：摘要进动态区，越早把旧梗压成摘要，越不容易让整段原文反复把旧话题带回新话题。
 *
 * - 失败静默（不阻断聊天），游标不动，下次再试；
 * - 只用默认服务，不挑某个成员——摘要不属于任何角色。
 */
object GroupSummarizer {

    const val CURSOR_STEP = 6
    private const val SUMMARY_LIMIT = 200
    private const val TAIL_LIMIT = 60

    /** 到了 6 轮就更新一次；没到直接返回 false。 */
    suspend fun rollIfDue(db: AppDatabase, resolver: AiServiceResolver, conversationId: Long): Boolean {
        val conversation = db.conversationDao().getById(conversationId) ?: return false
        if (!conversation.isGroup) return false
        val userCount = db.messageDao().countUserMessages(conversationId)
        if (userCount < conversation.summaryCursor + CURSOR_STEP) return false

        val endpoint = resolver.resolveDefault()
        val tail = db.messageDao().getRecentChatter(conversationId, TAIL_LIMIT).reversed()
        if (tail.isEmpty()) return false
        val transcript = tail.filterNot {
            it.role == com.rabbitc.aicompanion.core.forward.ForwardSnapshot.ROLE
        }.joinToString("\n") { m ->
            val name = if (m.senderId == 0L) GroupPromptAssembler.HUMAN_NAME else m.senderName.ifBlank { "成员" }
            "【$name】${m.content.take(120)}"
        }
        val system = PromptTemplates.render("group_summary_system", mapOf("limit" to SUMMARY_LIMIT))
        val prompt = PromptTemplates.render(
            "group_summary_user",
            mapOf(
                "existing" to conversation.summary.ifBlank { "（还没有）" },
                "transcript" to transcript,
            ),
        )
        val client = AiClient()
        val raw = withContext(Dispatchers.IO) {
            client.completeChat(endpoint.copy(streaming = false, maxOutputTokens = 400), listOf(ChatMessage("system", system), ChatMessage("user", prompt)))
        }.trim()
        if (raw.isBlank()) return false
        db.conversationDao().setSummary(conversationId, raw.take(SUMMARY_LIMIT * 2), userCount)
        return true
    }
}
