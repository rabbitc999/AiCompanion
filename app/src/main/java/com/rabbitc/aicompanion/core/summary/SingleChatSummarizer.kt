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
 * - 压缩 / 改写以窗口内最近 [DshContext.MAX_TURNS] 轮原文为主要判据：相关信息多处出现时简单压缩合并，
 *   只有零星一两条且近期没再提时改写成抽象画像（性格 / 整体印象），而不是继续堆事件细节；
 * - 失败静默、游标不动，下次再试；成功后游标推进到「已经摘要到的用户发言数」。
 */
object SingleChatSummarizer {

    /** 摘要上限：最多 1000 字。 */
    const val SUMMARY_LIMIT = 1000

    /** 达到 800 字（上限的 80%）就进入「压缩模式」，下次更新必须压到原来的 60% 左右。 */
    const val COMPRESS_TRIGGER = 800

    /** 手动改写的最长目标；改写不受 800 字门槛限制，随时可以压得更短。 */
    const val REWRITE_LIMIT = 500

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

    /**
     * 窗口内最近 [DshContext.MAX_TURNS] 个完整轮的消息，作为压缩 / 改写的判据。
     *
     * 这里不是「本次要摘要的新消息」：只读最近窗口，不推进游标。半截轮和沉默占位都不算说过的话。
     */
    fun recentTurns(
        messages: List<MessageEntity>,
        turns: Int = DshContext.MAX_TURNS,
    ): List<MessageEntity> {
        val out = ArrayList<MessageEntity>()
        DshContext.completeTurns(messages, null).takeLast(turns).forEach { turn ->
            out += turn.user
            out += turn.replies
        }
        return out
    }

    /** 最近 [DshContext.MAX_TURNS] 轮的纯文本，喂给摘要模型判断哪些旧事还在被提起。 */
    fun recentTranscript(
        messages: List<MessageEntity>,
        turns: Int = DshContext.MAX_TURNS,
    ): String = transcript(recentTurns(messages, turns))

    /** 压缩 / 改写共用的口径：以最近窗口为主，再按摘要里相关信息的多寡分流。 */
    private fun appendAbstractionRule(sb: StringBuilder) {
        sb.append("压缩以窗口内最近 ${DshContext.MAX_TURNS} 轮原文为主要判据：")
        sb.append("最近 ${DshContext.MAX_TURNS} 轮还在聊、且摘要里有多处相关信息的内容，简单压缩合并即可，保留具体经过；")
        sb.append("摘要里只有零星一两条、最近 ${DshContext.MAX_TURNS} 轮也没再提的事件，")
        sb.append("不必继续堆事件细节，优先改写成抽象画像（人物性格、相处方式和整体印象）。")
    }

    /** 已有摘要达到 80%（800 字）就需要在这次更新里主动压缩。 */
    fun needsCompression(summary: String): Boolean = summary.length >= COMPRESS_TRIGGER

    /** 压缩模式的目标：约为原有摘要的 60%，给下一次滚动留出余量。 */
    fun compressTarget(length: Int): Int = (length * 3 / 5).coerceAtLeast(1)

    /** 手动压缩的目标：同样压到原文 60% 左右。 */
    fun manualTarget(length: Int): Int = compressTarget(length)

    /** 手动改写的目标：最多 500 字，约为原文的 60%，保证明显更短。 */
    fun rewriteTarget(length: Int): Int =
        minOf(REWRITE_LIMIT, (length * 3 / 5).coerceAtLeast(1))

    /**
     * 手动改写专用的 prompt：换更紧凑的说法，不引入新内容。
     *
     * @param recentTranscript 最近 [DshContext.MAX_TURNS] 轮原文；空 = 没有可参考的近期对话。
     */
    fun buildRewriteMessages(
        existingSummary: String,
        target: Int,
        recentTranscript: String = "",
    ): List<ChatMessage> {
        val system = buildString {
            append("你在改写一段单聊的既有滚动摘要。用更短、更紧凑的表达保留人物关系、重要约定、")
            append("关键事件和情绪转折；可以合并重复信息，删除没有必要的细节（寒暄、重复的情绪、已经过时的细节），")
            append("调整语序。不要引入摘要里没有的新内容，不要评价、不要分段、不要列表。")
            if (recentTranscript.isNotBlank()) appendAbstractionRule(this)
            append("只输出一段不超过 $target 字的中文摘要，必须比原文短。")
        }
        val user = buildString {
            append("已有摘要：\n")
            append(existingSummary)
            if (recentTranscript.isNotBlank()) {
                append("\n\n最近 ${DshContext.MAX_TURNS} 轮原文（压缩判据，不是新增内容）：\n")
                append(recentTranscript)
            }
            append("\n\n请把它改写得更短，不超过 $target 字。")
        }
        return listOf(ChatMessage("system", system), ChatMessage("user", user))
    }

    /**
     * 手动压缩专用的 prompt：只压已有摘要，不引入新内容。
     *
     * @param recentTranscript 最近 [DshContext.MAX_TURNS] 轮原文；空 = 没有可参考的近期对话。
     */
    fun buildCompressMessages(
        existingSummary: String,
        target: Int,
        recentTranscript: String = "",
    ): List<ChatMessage> {
        val system = buildString {
            append("你在压缩一段单聊的既有滚动摘要。只保留人物关系、重要约定、关键事件和情绪转折，")
            append("合并重复、删掉次要细节。不要引入摘要里没有的新内容，不要评价、不要分段、不要列表。")
            if (recentTranscript.isNotBlank()) appendAbstractionRule(this)
            append("只输出一段不超过 $target 字的中文摘要（约为原文的 60%）。")
        }
        val user = buildString {
            append("已有摘要：\n")
            append(existingSummary)
            if (recentTranscript.isNotBlank()) {
                append("\n\n最近 ${DshContext.MAX_TURNS} 轮原文（压缩判据，不是新增内容）：\n")
                append(recentTranscript)
            }
            append("\n\n请把它压缩到 $target 字以内（约为原文的 60%），必须比原文短。")
        }
        return listOf(ChatMessage("system", system), ChatMessage("user", user))
    }

    /**
     * 摘要调用的 system / user 消息，单独抽出来方便单测约束字数与口吻。
     *
     * @param transcript 本次新增、已掉出窗口的对话；不是最近 20 轮。
     * @param recentTranscript 最近 [DshContext.MAX_TURNS] 轮原文，作为压缩判据。
     */
    fun buildMessages(
        existingSummary: String,
        transcript: String,
        recentTranscript: String = "",
    ): List<ChatMessage> {
        val compress = needsCompression(existingSummary)
        val target = compressTarget(existingSummary.length)
        val system = buildString {
            append("你在帮用户整理一段单聊的滚动摘要。用「用户」指代用户、用「你」指代角色，只写事实：")
            append("聊了什么、关系或情绪有什么变化、有没有说定的事。不要评价、不要分段、不要列表、不要引号。")
            if (recentTranscript.isNotBlank()) appendAbstractionRule(this)
            if (compress) {
                append("已有摘要已经达到 $COMPRESS_TRIGGER 字（上限 $SUMMARY_LIMIT 字的 80%），这次必须压缩：合并重复信息，")
                append("删掉次要细节和已经过时的情绪，保留人物关系、重要约定和关键事件。")
                append("输出一段不超过 $target 字的中文摘要（约为原文的 60%）。")
            } else {
                append("输出一段不超过 $SUMMARY_LIMIT 字的中文摘要。")
            }
        }
        val user = buildString {
            append("已有摘要：\n")
            append(existingSummary.ifBlank { "（还没有）" })
            append("\n\n最近的对话：\n")
            append(transcript)
            if (recentTranscript.isNotBlank()) {
                append("\n\n最近 ${DshContext.MAX_TURNS} 轮原文（压缩判据，不是新增内容）：\n")
                append(recentTranscript)
            }
            if (compress) {
                append("\n\n已有摘要达到 $COMPRESS_TRIGGER 字，请压缩合并：删掉次要细节，保留关系、约定和关键事件，")
                append("不要超过 $target 字（约为原文的 60%）。")
            } else {
                append("\n\n请把它合并成一段新的摘要，不要超过 $SUMMARY_LIMIT 字。")
            }
        }
        return listOf(ChatMessage("system", system), ChatMessage("user", user))
    }

    /**
     * 手动压缩一次；返回压缩后的摘要，失败 / 没有摘要 / 群聊返回 null。
     *
     * 和自动滚动分开：这里不并入新消息、不推进游标，只读最近 20 轮作为压缩判据。
     */
    suspend fun compressNow(
        db: AppDatabase,
        resolver: AiServiceResolver,
        companion: CompanionEntity,
        conversationId: Long,
    ): String? {
        val conversation = db.conversationDao().getById(conversationId) ?: return null
        if (conversation.isGroup) return null
        val existing = conversation.summary.trim()
        if (existing.isBlank()) return null
        // 没到 800 字不需要压缩；入口在页面上也会先提示
        if (!needsCompression(existing)) return null

        val target = compressTarget(existing.length)
        val recent = recentTranscript(db.messageDao().getByConversation(conversationId))
        val endpoint = resolver.resolve(companion)
        val client = AiClient(AiClient.Lane.AUX)
        val raw = withContext(Dispatchers.IO) {
            client.completeChat(
                endpoint.copy(streaming = false, maxOutputTokens = target * 2),
                buildCompressMessages(existing, target, recent),
            )
        }
        var summary = sanitize(raw)
        if (summary.isBlank()) return null
        // 模型没压短就按目标硬收一次，保证「手动压缩」一定变短
        if (summary.length >= existing.length) summary = summary.take(target)
        if (summary.isBlank() || summary.length >= existing.length) return null

        db.conversationDao().setSummary(conversationId, summary, conversation.summaryCursor)
        return summary
    }

    /**
     * 手动改写一次；返回改写后的摘要，失败 / 没有摘要 / 群聊返回 null。
     *
     * 和「压缩」分开：改写不受 800 字门槛限制，不并入新消息、不推进游标；
     * 和压缩一样带最近 20 轮原文作判据，只把已有摘要换一种更短的说法。
     */
    suspend fun rewriteNow(
        db: AppDatabase,
        resolver: AiServiceResolver,
        companion: CompanionEntity,
        conversationId: Long,
    ): String? {
        val conversation = db.conversationDao().getById(conversationId) ?: return null
        if (conversation.isGroup) return null
        val existing = conversation.summary.trim()
        if (existing.length < 2) return null

        val target = rewriteTarget(existing.length)
        val recent = recentTranscript(db.messageDao().getByConversation(conversationId))
        val endpoint = resolver.resolve(companion)
        val client = AiClient(AiClient.Lane.AUX)
        val raw = withContext(Dispatchers.IO) {
            client.completeChat(
                endpoint.copy(streaming = false, maxOutputTokens = target * 2),
                buildRewriteMessages(existing, target, recent),
            )
        }
        var summary = sanitize(raw)
        if (summary.isBlank()) return null
        if (summary.length >= existing.length) summary = summary.take(target)
        if (summary.isBlank() || summary.length >= existing.length) return null

        db.conversationDao().setSummary(conversationId, summary, conversation.summaryCursor)
        return summary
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
        val recent = recentTranscript(messages)

        val endpoint = resolver.resolve(companion)
        val client = AiClient(AiClient.Lane.AUX)
        val raw = withContext(Dispatchers.IO) {
            client.completeChat(
                endpoint.copy(streaming = false, maxOutputTokens = SUMMARY_LIMIT * 2),
                buildMessages(conversation.summary, transcript, recent),
            )
        }
        val summary = sanitize(raw)
        if (summary.isBlank()) return false
        db.conversationDao().setSummary(conversationId, summary, cutoff)
        return true
    }
}
