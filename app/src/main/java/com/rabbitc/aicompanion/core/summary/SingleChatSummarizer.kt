package com.rabbitc.aicompanion.core.summary

import com.rabbitc.aicompanion.core.ai.AiClient
import com.rabbitc.aicompanion.core.ai.AiServiceResolver
import com.rabbitc.aicompanion.core.ai.ChatMessage
import com.rabbitc.aicompanion.core.context.DshContext
import com.rabbitc.aicompanion.core.data.db.AppDatabase
import com.rabbitc.aicompanion.core.data.db.CompanionEntity
import com.rabbitc.aicompanion.core.data.db.MessageEntity
import com.rabbitc.aicompanion.core.prompt.template.PromptTemplates
import com.rabbitc.aicompanion.core.relation.RelationDirective
import com.rabbitc.aicompanion.core.voice.SpeechText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 单聊滚动摘要。
 *
 * 上下文只带最近 [DshContext.MAX_TURNS] 轮；更早的内容会被丢掉，模型就「忘了」之前聊过什么。
 * 这里每 [RECOMMENDED_STEP] 轮人类发言（溢出窗口的那部分），把已经掉出窗口的对话压成不超过
 * [SUMMARY_LIMIT] Token 的摘要，写进 `conversations.summary`，由 [DshContext] 作为动态上下文注入——
 * **最近 20 轮原文 + 更早摘要**一起构成会话的前述内容。
 *
 * 硬约束：
 * - 只处理单聊；
 * - 摘要只进动态区，不进稳定 system，避免打穿缓存前缀；
 * - 压缩 / 改写以窗口内最近 [DshContext.MAX_TURNS] 轮原文为主要判据：相关信息多处出现时简单压缩合并，
 *   只有零星一两条且近期没再提时改写成抽象画像（性格 / 整体印象），而不是继续堆事件细节；
 * - 重复轮两端折叠：[RepeatFolder] 在输入（[transcript]）和输出（[sanitize]）各压一次，
 *   把「同一件事说了 N 遍」并成一条，避免摘要堆重复、角色下一轮又照着重演；
 * - 失败静默、游标不动，下次再试；成功后游标推进到「已经摘要到的用户发言数」。
 */
object SingleChatSummarizer {

    /**
     * 摘要上限：最多 1200 Token（不是字数）。
     *
     * 用 Token 而非字符计数，和模型计费 / 上下文占用同一口径；本地用 [TokenEstimator]
     * 估算，真实值以接口 usage 为准。中文为主时 1 字≈0.6 token，1200 token 约合
     * 1900～2000 汉字，比旧的 1000 字上限更贴近实际预算。
     */
    const val SUMMARY_LIMIT = 1200

    /** 压缩阈值：上限的 80%（960 Token）就进入压缩模式，下次更新压到原来的 60%。 */
    const val COMPRESS_TRIGGER = (SUMMARY_LIMIT * 80 / 100)

    /** 手动改写的最长目标 Token；改写不受压缩门槛限制，随时可以压得更短。 */
    const val REWRITE_LIMIT = 600

    /**
     * 摘要里「核心信息点」的标记。
     *
     * 参考输出样例：正文一段保留情感起伏，结尾单独一句列最关键的事实。
     * 用冒号而不是列表符号，是为了让 [sanitize] 把整段压成一行后仍然认得出这块；
     * 注入 prompt 时也是一段，不会撑开动态区。
     */
    const val CORE_LABEL = "核心信息点："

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
     * 把原文压成一段摘要：去换行、去列表、去「摘要：」前缀，最多 [SUMMARY_LIMIT] Token。
     *
     * 模型偶尔会输出多段 / Markdown 列表，这里强制收成一段，避免动态区被撑开。
     * 截断按 Token 预算而非字符数，和滚动 / 压缩判断同一口径。
     */
    fun sanitize(raw: String): String {
        var text = raw.trim()
        text = text.removePrefix("摘要：").removePrefix("摘要:").trim()
        text = text.replace(Regex("[\\r\\n]+"), " ")
        // 模型偶尔还是会用「- 」「* 」开列表：把行首符号收掉，保持一整段
        text = text.replace(Regex("\\s+[-*]\\s+"), " ")
        text = text.replace(Regex("[ \\t]{2,}"), " ")
        text = text.replace(Regex("^[#>*\\-\\s]+"), "")
        // 输出侧折叠：模型没听劝、仍把同一句事实复述多次时，本地再并成一条，
        // 防止重复桥段既占预算、又进 prompt 让角色下一轮继续重演。
        text = RepeatFolder.foldSentences(text.trim()).text
        return TokenEstimator.truncate(text, SUMMARY_LIMIT)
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

    /** 把整轮消息拼成「Ta：… / 你：…」的纯文本，单条截断、总长封顶。 */
    fun transcript(messages: List<MessageEntity>): String {
        val sb = StringBuilder()
        messages.forEach { message ->
            if (message.role != "user" && message.role != "assistant") return@forEach
            val text = SpeechText.clean(RelationDirective.parseAndStrip(message.content).first)
                .replace(Regex("\\s+"), " ")
                .trim()
            if (text.isBlank()) return@forEach
            // 单字代称 Ta：DeepSeek 词表里「用户」是 2 个 token、「Ta」是 1 个；
            // 更重要的是让摘要模型从输入就习惯这个称呼，输出才不会又写回「用户」。
            val who = if (message.role == "user") "Ta" else "你"
            val line = "$who：${text.take(PER_MESSAGE_LIMIT)}\n"
            if (sb.length + line.length > TRANSCRIPT_LIMIT) return@forEach
            sb.append(line)
        }
        // 输入侧折叠：用户常把同一件事反复说 / 反复转发，先把重复轮并掉再喂模型，
        // 模型就不必从 N 条近似发言里猜「这是一件事」，摘要也不会逐轮复述。
        return RepeatFolder.foldTranscript(sb.toString().trim()).text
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

    /**
     * 三套 prompt 共用的模板变量：输出结构、抽象化口径、近期窗口判据。
     *
     * 固定文案都在 `summary_*.tmpl` 里（输出结构见 doc：一段有起伏的叙述 + 一行
     * [CORE_LABEL] 信息点），这里只负责把「有没有近期原文」和档位数值喂给模板。
     */
    private fun commonModel(recentTranscript: String) = mapOf(
        "coreLabel" to CORE_LABEL,
        "turns" to DshContext.MAX_TURNS,
        "hasRecent" to recentTranscript.isNotBlank(),
    )

    /** 已有摘要达到压缩阈值（[COMPRESS_TRIGGER] Token，上限的 80%）就主动压缩。 */
    fun needsCompression(summary: String): Boolean = TokenEstimator.count(summary) >= COMPRESS_TRIGGER

    /** 摘要当前的 Token 数，供 UI 展示。 */
    fun tokenCount(summary: String): Int = TokenEstimator.count(summary)

    /** 压缩模式的目标 Token：约为原有摘要的 60%，给下一次滚动留出余量。 */
    fun compressTarget(tokens: Int): Int = (tokens * 3 / 5).coerceAtLeast(1)

    /** 手动压缩的目标：同样压到原文 60% 左右。 */
    fun manualTarget(tokens: Int): Int = compressTarget(tokens)

    /** 手动改写的目标 Token：最多 [REWRITE_LIMIT]，约为原文的 60%，保证明显更短。 */
    fun rewriteTarget(tokens: Int): Int =
        minOf(REWRITE_LIMIT, (tokens * 3 / 5).coerceAtLeast(1))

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
        val system = PromptTemplates.render(
            "summary_rewrite_system",
            commonModel(recentTranscript) + mapOf("target" to target),
        ).trim()
        val user = PromptTemplates.render(
            "summary_rewrite_user",
            commonModel(recentTranscript) + mapOf(
                "existing" to existingSummary,
                "recent" to recentTranscript,
                "target" to target,
            ),
        ).trim()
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
        val system = PromptTemplates.render(
            "summary_compress_system",
            commonModel(recentTranscript) + mapOf("target" to target),
        ).trim()
        val user = PromptTemplates.render(
            "summary_compress_user",
            commonModel(recentTranscript) + mapOf(
                "existing" to existingSummary,
                "recent" to recentTranscript,
                "target" to target,
            ),
        ).trim()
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
        val target = compressTarget(tokenCount(existingSummary))
        val model = commonModel(recentTranscript) + mapOf(
            "compress" to compress,
            "target" to target,
            "trigger" to COMPRESS_TRIGGER,
            "limit" to SUMMARY_LIMIT,
        )
        val system = PromptTemplates.render("summary_roll_system", model).trim()
        val user = PromptTemplates.render(
            "summary_roll_user",
            model + mapOf(
                "existing" to existingSummary.ifBlank { "（还没有）" },
                "transcript" to transcript,
                "recent" to recentTranscript,
            ),
        ).trim()
        return listOf(ChatMessage("system", system), ChatMessage("user", user))
    }

    /**
     * 手动压缩一次；返回压缩后的摘要，失败 / 没有摘要返回 null。
     *
     * 和自动滚动分开：这里不并入新消息、不推进游标，只读最近 20 轮作为压缩判据。
     */
    suspend fun compressNow(
        db: AppDatabase,
        resolver: AiServiceResolver,
        companion: CompanionEntity,
        conversationId: Long,
        /** 思考模式：1 = 关、2 = 开；默认按本角色档案里的「压缩时开启思考」推导。 */
        thinkingMode: Int = ChatSummarySettings.thinkingMode(
            ChatSummarySettings.thinkingOf(companion.personalityJson),
        ),
    ): String? {
        val conversation = db.conversationDao().getById(conversationId) ?: return null
        val existing = conversation.summary.trim()
        if (existing.isBlank()) return null
        // 没到压缩阈值不需要压缩；入口在页面上也会先提示
        if (!needsCompression(existing)) return null

        val existingTokens = tokenCount(existing)
        val target = compressTarget(existingTokens)
        val recent = recentTranscript(db.messageDao().getByConversation(conversationId))
        val endpoint = resolver.resolve(companion)
        val client = AiClient()
        val raw = withContext(Dispatchers.IO) {
            client.completeChat(
                endpoint.copy(
                    streaming = false,
                    maxOutputTokens = target * 2,
                    thinkingMode = thinkingMode,
                ),
                buildCompressMessages(existing, target, recent),
            )
        }
        var summary = sanitize(raw)
        if (summary.isBlank()) return null
        // 模型没压短就按目标 Token 硬收一次，保证「手动压缩」一定变短
        if (tokenCount(summary) >= existingTokens) summary = TokenEstimator.truncate(summary, target)
        if (summary.isBlank() || tokenCount(summary) >= existingTokens) return null

        db.conversationDao().setSummary(conversationId, summary, conversation.summaryCursor)
        return summary
    }

    /**
     * 手动改写一次；返回改写后的摘要，失败或没有摘要时返回 null。
     *
     * 和「压缩」分开：改写不受压缩门槛限制，不并入新消息、不推进游标；
     * 和压缩一样带最近 20 轮原文作判据，只把已有摘要换一种更短的说法。
     */
    suspend fun rewriteNow(
        db: AppDatabase,
        resolver: AiServiceResolver,
        companion: CompanionEntity,
        conversationId: Long,
        /** 思考模式：1 = 关、2 = 开；默认按本角色档案里的「压缩时开启思考」推导。 */
        thinkingMode: Int = ChatSummarySettings.thinkingMode(
            ChatSummarySettings.thinkingOf(companion.personalityJson),
        ),
    ): String? {
        val conversation = db.conversationDao().getById(conversationId) ?: return null
        val existing = conversation.summary.trim()
        if (existing.length < 2) return null

        val existingTokens = tokenCount(existing)
        val target = rewriteTarget(existingTokens)
        val recent = recentTranscript(db.messageDao().getByConversation(conversationId))
        val endpoint = resolver.resolve(companion)
        val client = AiClient()
        val raw = withContext(Dispatchers.IO) {
            client.completeChat(
                endpoint.copy(
                    streaming = false,
                    maxOutputTokens = target * 2,
                    thinkingMode = thinkingMode,
                ),
                buildRewriteMessages(existing, target, recent),
            )
        }
        var summary = sanitize(raw)
        if (summary.isBlank()) return null
        if (tokenCount(summary) >= existingTokens) summary = TokenEstimator.truncate(summary, target)
        if (summary.isBlank() || tokenCount(summary) >= existingTokens) return null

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
        /** 思考模式：1 = 关、2 = 开；默认按本角色档案里的「压缩时开启思考」推导。 */
        thinkingMode: Int = ChatSummarySettings.thinkingMode(
            ChatSummarySettings.thinkingOf(companion.personalityJson),
        ),
    ): Boolean {
        val conversation = db.conversationDao().getById(conversationId) ?: return false
        val userCount = db.messageDao().countUserMessages(conversationId)
        if (!shouldRoll(userCount, conversation.summaryCursor)) return false

        val cutoff = (userCount - DshContext.MAX_TURNS).coerceAtLeast(0)
        val messages = db.messageDao().getByConversation(conversationId)
        val transcript = transcript(slice(messages, conversation.summaryCursor, cutoff))
        if (transcript.isBlank()) return false
        val recent = recentTranscript(messages)

        val endpoint = resolver.resolve(companion)
        val client = AiClient()
        val raw = withContext(Dispatchers.IO) {
            client.completeChat(
                endpoint.copy(
                    streaming = false,
                    maxOutputTokens = SUMMARY_LIMIT * 2,
                    thinkingMode = thinkingMode,
                ),
                buildMessages(conversation.summary, transcript, recent),
            )
        }
        val summary = sanitize(raw)
        if (summary.isBlank()) return false
        db.conversationDao().setSummary(conversationId, summary, cutoff)
        return true
    }
}
