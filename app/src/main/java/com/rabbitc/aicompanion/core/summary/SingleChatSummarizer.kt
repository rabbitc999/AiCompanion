package com.rabbitc.aicompanion.core.summary

import com.rabbitc.aicompanion.core.ai.AiClient
import com.rabbitc.aicompanion.core.ai.AiServiceResolver
import com.rabbitc.aicompanion.core.ai.ChatMessage
import com.rabbitc.aicompanion.core.context.DshContext
import com.rabbitc.aicompanion.core.data.db.AppDatabase
import com.rabbitc.aicompanion.core.data.db.CompanionEntity
import com.rabbitc.aicompanion.core.data.db.MessageEntity
import com.rabbitc.aicompanion.core.relation.RelationDirective
import com.rabbitc.aicompanion.core.voice.SpeechText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 单聊滚动摘要。
 *
 * 上下文只带最近 [DshContext.MAX_TURNS] 轮；更早的内容会被丢掉，模型就「忘了」之前聊过什么。
 * 这里每 [RECOMMENDED_STEP] 轮人类发言（溢出窗口的那部分），把已经掉出窗口的对话压成不超过
 * [SUMMARY_LIMIT] 字的摘要，写进 `conversations.summary`，由 [DshContext] 作为动态上下文注入——
 * **最近 20 轮原文 + 更早摘要**一起构成会话的前述内容。
 *
 * 硬约束：
 * - 只处理单聊（群聊有自己的 200 字群摘要）；
 * - 摘要只进动态区，不进稳定 system，避免打穿缓存前缀；
 * - 失败静默、游标不动，下次再试；成功后游标推进到「已经摘要到的用户发言数」。
 */
object SingleChatSummarizer {

    /** 需求明确：最多 800 字。 */
    const val SUMMARY_LIMIT = 800

    /** 推荐更新步长：每溢出 8 轮合并一次（20 轮窗口之外再累积 8 轮就滚）。 */
    const val RECOMMENDED_STEP = 8

    /** 一次喂给摘要模型的原文上限，防止摘要调用本身比聊天还贵。 */
    private const val TRANSCRIPT_LIMIT = 6000

    /** 单条消息最多带进摘要 200 字。 */
    private const val PER_MESSAGE_LIMIT = 200

    /**
     * 是否该滚动了：只统计**已经掉出最近窗口**的那部分用户发言。
     *
     * 例：窗口 20 轮、游标 0、当前 30 轮 → 溢出 10 轮，该滚动；
     * 当前 25 轮 → 只溢出 5 轮，还不到 [CURSOR_STEP]，先不动。
     */
    fun shouldRoll(userCount: Int, cursor: Int, step: Int = RECOMMENDED_STEP): Boolean {
        val cutoff = userCount - DshContext.MAX_TURNS
        return cutoff > cursor && cutoff - cursor >= step
    }

    /**
     * 把原文压成一段摘要：去换行、去列表、去「摘要：」前缀，最多 [SUMMARY_LIMIT] 字。
     *
     * 模型偶尔会输出多段 / Markdown 列表，这里强制收成一段，避免动态区被撑开。
     */
    fun sanitize(raw: String): String {
        var text = raw.trim()
        text = text.removePrefix("摘要：").removePrefix("摘要:").trim()
        text = text.replace(Regex("[\\r\\n]+"), " ")
        // 模型偶尔还是会用「- 」「* 」开列表：把行首符号收掉，保持一整段
        text = text.replace(Regex("\\s+[-*]\\s+"), " ")
        text = text.replace(Regex("[ \\t]{2,}"), " ")
        text = text.replace(Regex("^[#>*\\-\\s]+"), "")
        return text.trim().take(SUMMARY_LIMIT)
    }

    /**
     * 取出本轮要摘要的消息：用户发言轮次落在 [cursor, cutoff) 的整轮（user + 后续 assistant）。
     *
     * 按「轮到下一句用户发言」为边界，半截轮不会进摘要。
     */
    fun slice(messages: List<MessageEntity>, cursor: Int, cutoff: Int): List<MessageEntity> {
        if (cutoff <= cursor) return emptyList()
        val out = ArrayList<MessageEntity>()
        var userIndex = 0
        var includeTurn = false
        messages.forEach { message ->
            when (message.role) {
                "user" -> {
                    includeTurn = userIndex in cursor until cutoff
                    if (includeTurn) out += message
                    userIndex++
                }
                "assistant" -> if (includeTurn) out += message
                else -> Unit
            }
        }
        return out
    }

    /** 把整轮消息拼成「用户：… / 你：…」的纯文本，单条截断、总长封顶。 */
    fun transcript(messages: List<MessageEntity>): String {
        val sb = StringBuilder()
        messages.forEach { message ->
            if (message.role != "user" && message.role != "assistant") return@forEach
            val text = SpeechText.clean(RelationDirective.parseAndStrip(message.content).first)
                .replace(Regex("\\s+"), " ")
                .trim()
            if (text.isBlank()) return@forEach
            val who = if (message.role == "user") "用户" else "你"
            val line = "$who：${text.take(PER_MESSAGE_LIMIT)}\n"
            if (sb.length + line.length > TRANSCRIPT_LIMIT) return@forEach
            sb.append(line)
        }
        return sb.toString().trim()
    }

    /** 摘要调用的 system / user 消息，单独抽出来方便单测约束字数与口吻。 */
    fun buildMessages(existingSummary: String, transcript: String): List<ChatMessage> {
        val system = "你在帮用户整理一段单聊的滚动摘要。用「用户」指代用户、用「你」指代角色，只写事实：" +
            "聊了什么、关系或情绪有什么变化、有没有说定的事。不要评价、不要分段、不要列表、不要引号。" +
            "输出一段不超过 $SUMMARY_LIMIT 字的中文摘要。"
        val user = buildString {
            append("已有摘要：\n")
            append(existingSummary.ifBlank { "（还没有）" })
            append("\n\n最近的对话：\n")
            append(transcript)
            append("\n\n请把它合并成一段新的摘要，不要超过 $SUMMARY_LIMIT 字。")
        }
        return listOf(ChatMessage("system", system), ChatMessage("user", user))
    }

    /**
     * 到点了就滚一次；返回是否真的写入了新摘要。
     *
     * 用角色自己的服务（摘要属于这段关系，不用默认服务错配模型）；失败由调用方静默。
     */
    suspend fun rollIfDue(
        db: AppDatabase,
        resolver: AiServiceResolver,
        companion: CompanionEntity,
        conversationId: Long,
    ): Boolean {
        val conversation = db.conversationDao().getById(conversationId) ?: return false
        if (conversation.isGroup) return false
        val userCount = db.messageDao().countUserMessages(conversationId)
        if (!shouldRoll(userCount, conversation.summaryCursor)) return false

        val cutoff = (userCount - DshContext.MAX_TURNS).coerceAtLeast(0)
        val messages = db.messageDao().getByConversation(conversationId)
        val transcript = transcript(slice(messages, conversation.summaryCursor, cutoff))
        if (transcript.isBlank()) return false

        val endpoint = resolver.resolve(companion)
        val client = AiClient(AiClient.Lane.AUX)
        val raw = withContext(Dispatchers.IO) {
            client.completeChat(
                endpoint.copy(streaming = false, maxOutputTokens = SUMMARY_LIMIT * 2),
                buildMessages(conversation.summary, transcript),
            )
        }
        val summary = sanitize(raw)
        if (summary.isBlank()) return false
        db.conversationDao().setSummary(conversationId, summary, cutoff)
        return true
    }
}
